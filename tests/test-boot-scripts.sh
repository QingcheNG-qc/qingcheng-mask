#!/bin/sh
# Host-side simulation of the generated boot scripts (service.sh / post-fs-data.sh / hidebl.sh).
# Rewrites the Android paths to a temp dir and stubs qc-kpmctl / resetprop, then checks the
# exact commands the scripts would issue. Run from Git Bash / any POSIX sh on the host.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
BOOT="$HERE/../manager/app/src/main/assets/boot"
TMP=$(mktemp -d)
if command -v cygpath >/dev/null 2>&1; then TMP=$(cygpath -m "$TMP"); fi
trap 'rm -rf "$TMP"' EXIT
FAIL=0
ok()   { echo "PASS: $1"; }
bad()  { echo "FAIL: $1"; FAIL=1; }

sed -e "s#/data/adb/qingcheng#$TMP/qc#g" \
    -e "s#/data/data/com.qingcheng.mask#$TMP/manager#g" \
    -e "s#/data/user/0/com.qingcheng.mask#$TMP/manager#g" \
    -e "s#/proc/sys/kernel/dmesg_restrict#$TMP/dmesg#g" \
    -e "s#/proc/sys/kernel/kptr_restrict#$TMP/kptr#g" \
    "$BOOT/service.sh" > "$TMP/service.sh"
mkdir -p "$TMP/qc" "$TMP/manager"
echo 0 > "$TMP/dmesg"; echo 0 > "$TMP/kptr"

# stub qc-kpmctl: mirrors the real CLI surface (hello | ctl0 <kpm> <ctl-args...>)
cat > "$TMP/qc/qc-kpmctl" <<'STUB'
#!/bin/sh
# $0=binary $1=key $2=cmd $3=kpm-name $4=ctl-args...
if [ "$2" = "hello" ]; then exit 0; fi
if [ "$2" = "ctl0" ]; then
    echo "$3 $4" >> "$CALLS"
    if [ -f "$ERR_CTL" ] && [ "$3 $4" = "$(cat "$ERR_CTL")" ]; then
        echo "ret=0"; echo "err:simulated failure"; exit 0
    fi
    echo "ret=0"; exit 0
fi
echo "$@" >> "$CALLS"
exit 0
STUB
chmod 755 "$TMP/qc/qc-kpmctl"
echo "testkey12345678" > "$TMP/qc/superkey"

run_case() {
    : > "$TMP/calls.log"
    CALLS="$TMP/calls.log" ERR_CTL="$TMP/err_ctl" sh "$TMP/service.sh" "$1"
}

# --- case A: list mode with avc + uname, CRLF line endings ---
printf 'mode=list\r\nuids=10001,10002\r\nwl=\r\navc=off\r\nuname=4.19.157-test|#1 SMP TEST\r\n' > "$TMP/qc/policy.conf"
: > "$TMP/qc/boot.log"
run_case service; RC=$?
[ "$RC" = "0" ] && ok "A: list mode exit 0" || bad "A: exit=$RC"
grep -q "^qc-hide set_uids 10001,10002$" "$TMP/calls.log" && ok "A: set_uids issued via ctl0 qc-hide" || bad "A: set_uids missing ($(cat "$TMP/calls.log"))"
grep -q "^qc-hide set_avc off$" "$TMP/calls.log" && ok "A: set_avc off" || bad "A: set_avc missing"
grep -q "^qc-hide set_uname 4.19.157-test|#1 SMP TEST$" "$TMP/calls.log" && ok "A: set_uname applied" || bad "A: set_uname missing"
[ "$(cat "$TMP/dmesg")" = "1" ] && [ "$(cat "$TMP/kptr")" = "1" ] && ok "A: sysctls set to 1" || bad "A: sysctls not set"
grep -q "^dmesg_restrict=0$" "$TMP/qc/sysctl.prev" && grep -q "^kptr_restrict=0$" "$TMP/qc/sysctl.prev" && ok "A: sysctl.prev saved originals" || bad "A: sysctl.prev wrong"

# --- case B: all mode, whitelist merge with dupes/invalid + manager uid first ---
MYUID=$(stat -c %u "$TMP/manager")
printf 'mode=all\nuids=\nwl=10002, 10002 ,bad,10003,10004,10005\n' > "$TMP/qc/policy.conf"
run_case service; RC=$?
[ "$RC" = "0" ] && ok "B: all mode exit 0" || bad "B: exit=$RC"
WL_LINE=$(grep " set_wl " "$TMP/calls.log" | head -1)
EXPECT_WL="qc-hide set_wl $MYUID,10002,10003,10004,10005"
[ "$WL_LINE" = "$EXPECT_WL" ] && ok "B: whitelist merged ($EXPECT_WL)" || bad "B: wl line='$WL_LINE' expected '$EXPECT_WL'"
SETWL_N=$(grep -n " set_wl " "$TMP/calls.log" | cut -d: -f1 | head -1)
SETALL_N=$(grep -n " set_all$" "$TMP/calls.log" | cut -d: -f1 | head -1)
[ -n "$SETWL_N" ] && [ -n "$SETALL_N" ] && [ "$SETWL_N" -lt "$SETALL_N" ] && ok "B: set_wl before set_all" || bad "B: order wrong"

# --- case C: 32-entry whitelist cap keeps manager first ---
W32="10002"
i=0; while [ $i -lt 40 ]; do W32="$W32,$((20000+i))"; i=$((i+1)); done
printf 'mode=all\nuids=\nwl=%s\n' "$W32" > "$TMP/qc/policy.conf"
run_case service
WL_CSV=$(grep " set_wl " "$TMP/calls.log" | head -1 | sed 's/^[^ ]* set_wl //')
WL_N=$(printf '%s' "$WL_CSV" | tr ',' '\n' | grep -c .)
WL_FIRST=$(printf '%s' "$WL_CSV" | cut -d, -f1)
[ "$WL_N" -le 32 ] && [ "$WL_FIRST" = "$MYUID" ] && ok "C: whitelist capped at $WL_N with manager first" || bad "C: cap/first wrong n=$WL_N first=$WL_FIRST"

# --- case D: early stage still works when KPM is ready; missing policy fails loudly ---
run_case early; [ $? = "0" ] && ok "D: early stage exit 0" || bad "D: early stage failed"
rm -f "$TMP/qc/policy.conf"
run_case service; [ $? = "1" ] && ok "D: missing policy exits 1" || bad "D: missing policy should exit 1"
grep -q "missing policy" "$TMP/qc/boot.log" && ok "D: boot.log records missing policy" || bad "D: boot.log missing reason"

# --- case E: manager UID unresolved in all mode must fail closed (no set_wl/set_all) ---
printf 'mode=all\nuids=\nwl=10002\n' > "$TMP/qc/policy.conf"
mv "$TMP/manager" "$TMP/manager.off"
run_case service; RC=$?
[ "$RC" = "1" ] && ok "E: all mode without manager uid exits 1" || bad "E: exit=$RC (expected 1)"
grep -q " set_all" "$TMP/calls.log" && bad "E: set_all was issued without manager whitelist" || ok "E: set_all not issued"
grep -q " set_wl" "$TMP/calls.log" && bad "E: set_wl was issued" || ok "E: set_wl not issued"
grep -q "manager uid unresolved" "$TMP/qc/boot.log" && ok "E: boot.log records manager uid failure" || bad "E: boot.log missing manager uid reason"
mv "$TMP/manager.off" "$TMP/manager"

# --- case F: ctl0 prints err: with exit 0 -> must be treated as failure ---
printf 'mode=list\nuids=10001\navc=on\n' > "$TMP/qc/policy.conf"
echo "qc-hide set_uids 10001" > "$TMP/err_ctl"
run_case service; RC=$?
[ "$RC" = "1" ] && ok "F: set_uids err: output -> exit 1" || bad "F: exit=$RC (expected 1)"
grep -q "set_uids failed" "$TMP/qc/boot.log" && ok "F: boot.log records set_uids failure" || bad "F: set_uids failure not logged"
rm -f "$TMP/err_ctl"
echo "qc-hide set_avc on" > "$TMP/err_ctl"
run_case service; RC=$?
[ "$RC" = "0" ] && ok "F: avc failure does not abort boot policy" || bad "F: exit=$RC (expected 0)"
grep -q "set_avc on failed" "$TMP/qc/boot.log" && ok "F: boot.log records set_avc failure (no fake success)" || bad "F: set_avc failure not logged ($(tail -3 "$TMP/qc/boot.log"))"
rm -f "$TMP/err_ctl"

# --- hidebl.sh simulation ---
mkdir -p "$TMP/bin"
cat > "$TMP/bin/resetprop" <<'STUB'
#!/bin/sh
S="$RP_STATE"
if [ "$1" = "-w" ]; then exit 0; fi
if [ "$1" = "-d" ]; then echo "-d $2" >> "$RP_LOG"; rm -f "$S.$2"; exit 0; fi
if [ $# -eq 1 ]; then
    if [ -n "$FAIL_READ_PROP" ] && [ "$1" = "$FAIL_READ_PROP" ]; then exit 1; fi
    if [ -f "$S.$1" ]; then cat "$S.$1"; exit 0; fi
    case "$1" in
        ro.boot.verifiedbootstate) echo orange ;;
        ro.boot.flash.locked) echo 0 ;;
        ro.bootmode) echo recovery ;;
        *) echo "" ;;
    esac
    exit 0
fi
echo "$@" >> "$RP_LOG"
if [ -n "$FAIL_WRITE_PROP" ] && [ "$1" = "$FAIL_WRITE_PROP" ]; then exit 1; fi
printf '%s' "$2" > "$S.$1"
exit 0
STUB
mkdir -p "$TMP/rpstate"
chmod 755 "$TMP/bin/resetprop"
TMPBIN=$(cygpath -u "$TMP/bin" 2>/dev/null || echo "$TMP/bin")
sed -e "s#/data/adb/qingcheng#$TMP/qc#g" "$BOOT/hidebl.sh" > "$TMP/hidebl.sh"
: > "$TMP/rp.log"
PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/hidebl.sh" apply > "$TMP/hidebl.out" 2>&1
grep -q "ok hide_bl applied" "$TMP/hidebl.out" && ok "G: hidebl apply ok" || bad "G: hidebl apply ($(cat "$TMP/hidebl.out"))"
[ -f "$TMP/qc/hide_bl.enabled" ] && ok "G: hide_bl marker created" || bad "G: marker missing"
grep -q "^ro.boot.verifiedbootstate=orange$" "$TMP/qc/hidebl.prev" && ok "G: original value recorded" || bad "G: prev wrong"
grep -q "^sys.usb.adb.disabled=$" "$TMP/qc/hidebl.prev" && ok "G: sys.usb.adb.disabled original recorded" || bad "G: sys.usb.adb.disabled not recorded"
grep -q "^ro.boot.verifiedbootstate green$" "$TMP/rp.log" && ok "G: verifiedbootstate spoofed" || bad "G: spoof missing"
grep -q "^ro.boot.flash.locked 1$" "$TMP/rp.log" && ok "G: flash.locked spoofed" || bad "G: flash.locked missing"
grep -q "^ro.bootmode unknown$" "$TMP/rp.log" && ok "G: recovery bootmode replaced" || bad "G: bootmode not replaced"
: > "$TMP/rp.log"
PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/hidebl.sh" restore > "$TMP/hidebl.out" 2>&1
[ ! -f "$TMP/qc/hide_bl.enabled" ] && ok "G: marker removed on restore" || bad "G: marker still there"
grep -q "^ro.boot.verifiedbootstate orange$" "$TMP/rp.log" && ok "G: original value restored" || bad "G: restore missing"
grep -q "^-d sys.usb.adb.disabled$" "$TMP/rp.log" && ok "G: unset extra property deleted on restore" || bad "G: sys.usb.adb.disabled not deleted ($(grep usb "$TMP/rp.log" | head -2))"
[ ! -f "$TMP/qc/hidebl.prev" ] && ok "G: hidebl.prev removed after successful restore" || bad "G: stale hidebl.prev kept after restore"

# --- post-fs-data.sh delegates to service.sh early ---
grep -q 'exec sh "$DIR/service.sh" early' "$BOOT/post-fs-data.sh" && ok "H: post-fs-data delegates to early" || bad "H: post-fs-data content"

# --- remove-policy.sh: restores hide_bl props before clearing marker, keeps qcapd/backup/prev ---
mkdir -p "$TMP/qc/backup" "$TMP/modules/qingcheng-kpm"
sed -e "s#/data/adb/qingcheng#$TMP/qc#g" -e "s#/data/adb/modules/qingcheng-kpm#$TMP/modules/qingcheng-kpm#g" "$BOOT/remove-policy.sh" > "$TMP/remove-policy.sh"
printf 'ro.boot.verifiedbootstate=orange\nsys.usb.adb.disabled=\n' > "$TMP/qc/hidebl.prev"
touch "$TMP/qc/hide_bl.enabled" "$TMP/qc/qc-kpmctl" "$TMP/qc/superkey" "$TMP/qc/policy.conf" "$TMP/qc/qcapd"
echo keep > "$TMP/qc/backup/boot.img"
cp "$TMP/hidebl.sh" "$TMP/qc/hidebl.sh"; chmod 755 "$TMP/qc/hidebl.sh"
: > "$TMP/rp.log"
PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/remove-policy.sh" > "$TMP/remove.out" 2>&1; RC=$?
[ "$RC" = "0" ] && ok "I: remove-policy exit 0" || bad "I: exit=$RC"
grep -q "^ro.boot.verifiedbootstate orange$" "$TMP/rp.log" && ok "I: hide_bl properties restored before removal" || bad "I: restore not run on removal ($(cat "$TMP/rp.log" | head -3))"
[ ! -f "$TMP/qc/hide_bl.enabled" ] && ok "I: hide_bl marker removed" || bad "I: marker left"
[ ! -f "$TMP/qc/policy.conf" ] && [ ! -f "$TMP/qc/qc-kpmctl" ] && [ ! -f "$TMP/qc/superkey" ] && ok "I: policy files removed" || bad "I: policy files left"
[ ! -d "$TMP/modules/qingcheng-kpm" ] && ok "I: module dir removed" || bad "I: module dir left"
[ -f "$TMP/qc/qcapd" ] && [ -f "$TMP/qc/backup/boot.img" ] && ok "I: qcapd/backup preserved" || bad "I: preserved files missing"
[ ! -f "$TMP/qc/hidebl.prev" ] && ok "I: hidebl.prev cleared after successful restore" || bad "I: stale hidebl.prev kept"

# --- G2: resetprop exists but a write is refused -> apply must fail, no marker ---
rm -f "$TMP/qc/hide_bl.enabled"
FAIL_WRITE_PROP="ro.boot.verifiedbootstate" PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/hidebl.sh" apply > "$TMP/hidebl.out" 2>&1; RC=$?
[ "$RC" = "1" ] && ok "G2: refused resetprop write -> exit 1" || bad "G2: exit=$RC (expected 1)"
grep -q "err=apply_failed" "$TMP/hidebl.out" && ok "G2: apply_failed reported" || bad "G2: apply_failed not reported ($(cat "$TMP/hidebl.out"))"
[ ! -f "$TMP/qc/hide_bl.enabled" ] && ok "G2: no marker on failed apply" || bad "G2: marker created despite failure"

# --- I2: remove-policy when hide_bl restore fails -> marker kept, exit 1, nothing removed ---
printf 'ro.boot.verifiedbootstate=orange\n' > "$TMP/qc/hidebl.prev"
touch "$TMP/qc/hide_bl.enabled" "$TMP/qc/qc-kpmctl" "$TMP/qc/superkey" "$TMP/qc/policy.conf"
mkdir -p "$TMP/modules/qingcheng-kpm"
: > "$TMP/qc/boot.log"
FAIL_WRITE_PROP="ro.boot.verifiedbootstate" PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/remove-policy.sh" > "$TMP/remove2.out" 2>&1; RC=$?
[ "$RC" = "1" ] && ok "I2: restore failure -> remove-policy exits 1" || bad "I2: exit=$RC (expected 1)"
grep -q "hide_bl restore failed" "$TMP/remove2.out" && ok "I2: restore failure reported on stdout" || bad "I2: restore failure not reported"
grep -q "hide_bl restore failed" "$TMP/qc/boot.log" && ok "I2: restore failure recorded in boot.log" || bad "I2: boot.log missing restore failure"
[ -f "$TMP/qc/hide_bl.enabled" ] && ok "I2: marker kept on failed restore" || bad "I2: marker removed despite failed restore"
[ -f "$TMP/qc/policy.conf" ] && [ -f "$TMP/qc/qc-kpmctl" ] && [ -d "$TMP/modules/qingcheng-kpm" ] && ok "I2: policy files/module kept for retry" || bad "I2: files removed despite failed restore"
grep -q "err=hide_bl_restore_failed" "$TMP/remove2.out" && ok "I2: err= reported" || bad "I2: err= not reported"

# --- G4: resetprop read failure -> save_prev aborts, no writes, no marker ---
rm -f "$TMP/qc/hide_bl.enabled" "$TMP/qc/hidebl.prev"
: > "$TMP/rp.log"
FAIL_READ_PROP="ro.boot.verifiedbootstate" PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/hidebl.sh" apply > "$TMP/hidebl.out" 2>&1; RC=$?
[ "$RC" = "1" ] && ok "G4: read failure -> exit 1" || bad "G4: exit=$RC (expected 1)"
grep -q "err=save_prev_failed" "$TMP/hidebl.out" && ok "G4: save_prev_failed reported" || bad "G4: save_prev_failed not reported ($(cat "$TMP/hidebl.out"))"
[ ! -f "$TMP/qc/hide_bl.enabled" ] && ok "G4: no marker after read failure" || bad "G4: marker created after read failure"
grep -q "^ro.boot.verifiedbootstate green$" "$TMP/rp.log" && bad "G4: wrote spoofed value despite read failure" || ok "G4: no spoof write after read failure"

# --- G5: mid-apply write failure -> rollback of earlier changes, no marker ---
rm -f "$TMP/qc/hide_bl.enabled" "$TMP/qc/hidebl.prev"
rm -rf "$TMP/rpstate"; mkdir -p "$TMP/rpstate"
: > "$TMP/rp.log"
FAIL_WRITE_PROP="ro.boot.flash.locked" PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/hidebl.sh" apply > "$TMP/hidebl.out" 2>&1; RC=$?
[ "$RC" = "1" ] && ok "G5: mid-apply failure -> exit 1" || bad "G5: exit=$RC (expected 1)"
grep -q "err=apply_failed" "$TMP/hidebl.out" && ok "G5: apply_failed reported" || bad "G5: apply_failed not reported ($(cat "$TMP/hidebl.out"))"
[ ! -f "$TMP/qc/hide_bl.enabled" ] && ok "G5: no marker after rolled-back apply" || bad "G5: marker created despite rollback"
grep -q "^ro.boot.verifiedbootstate orange$" "$TMP/rp.log" && ok "G5: earlier spoof rolled back to original" || bad "G5: no rollback write for verifiedbootstate ($(grep verified "$TMP/rp.log" | tail -2))"
[ "$(cat "$TMP/rpstate.ro.boot.verifiedbootstate" 2>/dev/null)" = "orange" ] && ok "G5: state restored to orange" || bad "G5: state not restored ($(cat "$TMP/rpstate.ro.boot.verifiedbootstate" 2>/dev/null))"

# --- G6: second apply refreshes backup (no stale hidebl.prev reuse) ---
rm -f "$TMP/qc/hide_bl.enabled" "$TMP/qc/hidebl.prev"
rm -rf "$TMP/rpstate"; mkdir -p "$TMP/rpstate"
printf 'orange' > "$TMP/rpstate.ro.boot.verifiedbootstate"
: > "$TMP/rp.log"
PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/hidebl.sh" apply > "$TMP/hidebl.out" 2>&1
PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/hidebl.sh" restore > "$TMP/hidebl.out" 2>&1
printf 'yellow' > "$TMP/rpstate.ro.boot.verifiedbootstate"
PATH="$TMPBIN:$PATH" RP_LOG="$TMP/rp.log" RP_STATE="$TMP/rpstate" sh "$TMP/hidebl.sh" apply > "$TMP/hidebl.out" 2>&1
grep -q "^ro.boot.verifiedbootstate=yellow$" "$TMP/qc/hidebl.prev" && ok "G6: second apply records fresh original (yellow)" || bad "G6: stale backup reused ($(grep verified "$TMP/qc/hidebl.prev" | head -1))"

if [ "$FAIL" = "0" ]; then echo "ALL BOOT-SCRIPT TESTS PASSED"; else echo "SOME TESTS FAILED"; fi
exit $FAIL
