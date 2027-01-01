#!/system/bin/sh
# QingcheNG qc-hide 0.5.1 on-device probe harness (F1-F17 skeleton).
# Run as root on the device:  sh device-probes.sh [target-uid]
#
# Hidden path probes PASS only when the error is ENOENT ("No such file"/"not found").
# EACCES ("Permission denied") is a FAIL: the path exists but is denied, which is
# distinguishable from a missing path and therefore leaks its existence.
# Without a target uid only status counters, non-target (root) visibility and hide_bl
# properties are checked. With a target uid the probes run through `su <uid> -c`.
# This script never claims success without printing the actual output.
KEYFILE=/data/adb/qingcheng/superkey
BIN=/data/adb/qingcheng/qc-kpmctl
TARGET_UID="${1:-}"
PASS=0; FAIL=0; SKIP=0
ok()   { PASS=$((PASS+1)); echo "PASS: $1"; }
bad()  { FAIL=$((FAIL+1)); echo "FAIL: $1"; }
skip() { SKIP=$((SKIP+1)); echo "SKIP: $1"; }

if [ ! -x "$BIN" ] || [ ! -r "$KEYFILE" ]; then
    echo "qc-kpmctl or superkey missing; install the boot policy from the manager first"
    exit 1
fi
KEY=$(cat "$KEYFILE")

echo "== status =="
ST=$("$BIN" "$KEY" status 2>&1)
echo "$ST"
field() { printf '%s\n' "$ST" | tr ' ' '\n' | sed -n "s/^$1=//p" | head -1; }
REQUIRED="statx getdents compat_statx compat_getdents mountinfo mounts vfsstat mountconsist getattr open access statfs readlink xattr listxattr seqpath filename maps unix pid kallsyms modules config cmdline"
for k in $REQUIRED; do
    v=$(field "$k")
    if [ "$v" = "1" ]; then ok "status $k=1"; else bad "status $k=${v:-missing} (expected 1)"; fi
done
AVC=$(field avc)
case "$AVC" in
    on\(hook\)|on*) ok "status avc=$AVC" ;;
    *) bad "status avc=${AVC:-missing} (expected on(hook); off(unavailable)=symbols/SID unresolved, off(disabled)=turned off)" ;;
esac
UNAME_STATE=$(field uname)
case "$UNAME_STATE" in
    on) ok "status uname=on" ;;
    *) skip "uname spoof not enabled (status uname=${UNAME_STATE:-missing})" ;;
esac
if printf '%s' "$ST" | grep -q 'WARN:path partial'; then
    bad "WARN:path partial present: $(printf '%s' "$ST" | sed 's/.*WARN:path partial/WARN:path partial/')"
else
    ok "no WARN:path partial"
fi
if printf '%s' "$ST" | grep -q 'WARN:filter fail'; then bad "WARN:filter fail present"; else ok "no WARN:filter fail"; fi

RUN_AS=""
if [ -n "$TARGET_UID" ]; then
    if su "$TARGET_UID" -c 'id -u' >/dev/null 2>&1; then
        RUN_AS="$TARGET_UID"
    else
        skip "su <uid> -c unsupported on this device; run probes from a test app under uid $TARGET_UID"
    fi
fi
run_as() {
    if [ -n "$RUN_AS" ]; then su "$RUN_AS" -c "$1" 2>&1; else sh -c "$1" 2>&1; fi
}

# Path probe: hidden requires ENOENT. EACCES is a FAIL (path exists, denied).
probe_path() {
    desc="$1"; exp="$2"; cmd="$3"
    if [ -n "$TARGET_UID" ] && [ -z "$RUN_AS" ]; then skip "$desc (no uid switch)"; return; fi
    out=$(run_as "$cmd")
    if [ "$exp" = "hidden" ]; then
        if printf '%s' "$out" | grep -qi 'Permission denied'; then
            bad "$desc -> EACCES (path exists but denied, not ENOENT): $out"
        elif printf '%s' "$out" | grep -qiE 'No such file|not found|ENOENT'; then
            ok "$desc"
        elif [ -z "$out" ]; then
            bad "$desc -> empty output (cannot confirm ENOENT)"
        else
            bad "$desc -> $out"
        fi
    else
        if [ -n "$out" ] && ! printf '%s' "$out" | grep -qiE 'No such file|not found|Permission denied'; then
            ok "$desc"
        else
            bad "$desc -> $out"
        fi
    fi
}
# Text probe: sensitive markers must be absent (empty output = PASS).
probe_empty() {
    desc="$1"; cmd="$2"
    if [ -n "$TARGET_UID" ] && [ -z "$RUN_AS" ]; then skip "$desc (no uid switch)"; return; fi
    out=$(run_as "$cmd")
    if [ -z "$out" ]; then ok "$desc"; else bad "$desc -> $out"; fi
}
# Text probe: a marker must be present.
probe_has() {
    desc="$1"; want="$2"; cmd="$3"
    if [ -n "$TARGET_UID" ] && [ -z "$RUN_AS" ]; then skip "$desc (no uid switch)"; return; fi
    out=$(run_as "$cmd")
    if printf '%s' "$out" | grep -q "$want"; then ok "$desc"; else bad "$desc -> $out"; fi
}

if [ -z "$RUN_AS" ]; then
    echo "== non-target (root) visibility & hide_bl properties =="
    probe_path "non-target root still sees /data/adb (no over-hide)" visible "ls -d /data/adb"
    probe_path "non-target root still sees /system/bin/sh" visible "ls /system/bin/sh"
    probe_empty "non-target root maps not filtered" "cat /proc/self/maps | grep -E '/data/adb|kernelsu|magisk|kpatch'"
    probe_has "non-target root mountinfo still has root mount" " / " "cat /proc/self/mountinfo | grep -m1 ' / '"
    if [ -f /data/adb/qingcheng/hide_bl.enabled ]; then
        [ "$(getprop ro.boot.verifiedbootstate 2>/dev/null)" = "green" ] && ok "hide_bl ro.boot.verifiedbootstate=green" || bad "hide_bl ro.boot.verifiedbootstate=$(getprop ro.boot.verifiedbootstate 2>/dev/null) (expected green)"
        [ "$(getprop ro.boot.flash.locked 2>/dev/null)" = "1" ] && ok "hide_bl ro.boot.flash.locked=1" || bad "hide_bl ro.boot.flash.locked=$(getprop ro.boot.flash.locked 2>/dev/null) (expected 1)"
        [ "$(getprop ro.debuggable 2>/dev/null)" = "0" ] && ok "hide_bl ro.debuggable=0" || bad "hide_bl ro.debuggable=$(getprop ro.debuggable 2>/dev/null) (expected 0)"
    else
        skip "hide_bl not enabled (marker /data/adb/qingcheng/hide_bl.enabled absent)"
    fi
else
    echo "== target uid $RUN_AS probes =="
    # F1-F3 / F6 / F12: path layer; hidden must be ENOENT, never EACCES
    probe_path "F1 stat /data/adb hidden (ENOENT)" hidden "ls -d /data/adb"
    probe_path "F2 open /data/adb/ksu hidden (ENOENT)" hidden "ls /data/adb/ksu"
    probe_path "F3 access /system/bin/su hidden (ENOENT)" hidden "ls /system/bin/su"
    probe_path "F3b access /system/bin/kp hidden (ENOENT)" hidden "ls /system/bin/kp"
    probe_path "F6 statfs /data/adb hidden (ENOENT)" hidden "df /data/adb 2>&1 | tail -1"
    probe_path "F14 /proc/config.gz hidden (ENOENT)" hidden "cat /proc/config.gz >/dev/null"
    probe_empty "F12 chdir /data/adb blocked" "cd /data/adb 2>/dev/null && echo CD_OK"
    probe_path "normal /system/bin/sh stays visible" visible "ls /system/bin/sh"
    # F4 getdents
    probe_empty "F4 getdents hides qc-*/ksud/susfs/apd/magisk/su in /data/local/tmp" "ls /data/local/tmp 2>/dev/null | grep -E '^(qc-|ksud|susfs|apd|magisk|su)$'"
    # F9 maps/smaps
    probe_empty "F9 /proc/self/maps has no sensitive paths" "cat /proc/self/maps | grep -E '/data/adb|kernelsu|magisk|zygisk|lsposed|kpatch|qc-hide|kpimg|qingcheng'"
    probe_empty "F9 /proc/self/smaps has no sensitive paths" "cat /proc/self/smaps | grep -E '/data/adb|kernelsu|magisk|zygisk|lsposed|kpatch|qc-hide|kpimg|qingcheng'"
    probe_has "F9 /proc/self/smaps_rollup still readable" "Rss" "cat /proc/self/smaps_rollup"
    # F10 unix sockets
    probe_empty "F10 /proc/net/unix has no sensitive sockets" "cat /proc/net/unix | grep -E 'ksud|qcapd|qcsud|magisk|susfs|kpatch|/data/adb'"
    # F7 mounts consistency across files and readers
    MOUNT_RE='/data/adb|kernelsu|magisk|zygisk|kpatch|susfs|qc-hide|qingcheng'
    probe_empty "F7 /proc/self/mounts filtered" "cat /proc/self/mounts | grep -E '$MOUNT_RE'"
    probe_empty "F7 /proc/self/mountinfo filtered" "cat /proc/self/mountinfo | grep -E '$MOUNT_RE'"
    probe_empty "F7 /proc/self/mountstats filtered" "cat /proc/self/mountstats | grep -E '$MOUNT_RE'"
    probe_empty "F7 /proc/1/mountinfo same filtered view (no cross-pid differential)" "cat /proc/1/mountinfo | grep -E '$MOUNT_RE'"
    # F11 process face
    probe_empty "F11 no root daemon comm visible in /proc" "for f in /proc/[0-9]*/comm; do cat \$f 2>/dev/null; done | grep -E '^(ksud|magiskd|susfsd|qcapd|qcsud|kpatch|apd|kp)$'"
    # F14 kernel traces
    probe_empty "F14 /proc/kallsyms has no qc_/vf_/kpatch/kernelsu/susfs" "cat /proc/kallsyms | grep -E 'qc_|vf_|kpatch|kernelsu|susfs'"
    probe_empty "F14 /proc/modules has no kpatch/kernelsu/susfs" "cat /proc/modules | grep -E 'kpatch|kernelsu|susfs'"
    probe_empty "F13 /proc/cmdline hides verifiedbootstate" "cat /proc/cmdline | grep -o 'androidboot.verifiedbootstate=[a-z]*'"
    # uname consistency when spoof is on
    if [ "$UNAME_STATE" = "on" ]; then
        probe_has "uname -r matches /proc/version release" "UNAME_MATCH" "R=\$(uname -r); grep -q \"\$R\" /proc/version && echo UNAME_MATCH"
        probe_has "/proc/sys/kernel/osrelease matches uname -r" "OSREL_MATCH" "R=\$(uname -r); [ \"\$(cat /proc/sys/kernel/osrelease)\" = \"\$R\" ] && echo OSREL_MATCH"
    fi
    # AVC audit record content cannot be triggered reliably from a shell probe; status avc=on(hook)
    # above is the gate. Manual check after triggering a denial: dmesg | grep 'avc:.*tsid=.*u:r:su'
    skip "AVC audit record content: trigger a denial from su domain then check dmesg manually (status avc checked above)"
fi

echo "== summary: PASS=$PASS FAIL=$FAIL SKIP=$SKIP =="
[ "$FAIL" = "0" ] || exit 1
exit 0
