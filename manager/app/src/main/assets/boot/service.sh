#!/system/bin/sh
# QingcheNG KPM boot policy (installed by the manager).
# Re-applies the saved hide mode after reboot; fails loudly, never reports a fake success.
# Usage: service.sh [early|service]
#   early   : called by post-fs-data.sh (max 5s KPM probe, failure is not fatal)
#   service : called by KernelSU late_start service (30s probe, failure exits 1)
QCDIR=/data/adb/qingcheng
BIN="$QCDIR/qc-kpmctl"
KEYFILE="$QCDIR/superkey"
POLICY="$QCDIR/policy.conf"
LOG="$QCDIR/boot.log"
STAGE="${1:-service}"

log_msg() {
    log -t qingcheng-kpm "$*" 2>/dev/null
    echo "$*"
    if [ -d "$QCDIR" ]; then
        printf '%s %s\n' "$(date '+%m-%d %H:%M:%S')" "$*" >> "$LOG" 2>/dev/null
    fi
}

# Keep the boot log bounded so repeated boots cannot grow it without limit.
if [ -f "$LOG" ]; then
    LOGSZ=$(wc -c < "$LOG" 2>/dev/null)
    case "$LOGSZ" in
        ''|*[!0-9]*) ;;
        *) if [ "$LOGSZ" -gt 16384 ]; then tail -c 8192 "$LOG" > "$LOG.tmp" && mv -f "$LOG.tmp" "$LOG" 2>/dev/null; fi ;;
    esac
fi

[ -x "$BIN" ] || { log_msg "missing bin: $BIN"; exit 1; }
[ -r "$KEYFILE" ] || { log_msg "missing superkey: $KEYFILE"; exit 1; }
[ -r "$POLICY" ] || { log_msg "missing policy: $POLICY"; exit 1; }

# Save the original dmesg_restrict / kptr_restrict once so the manager can
# offer "restore system default". System-wide sysctls survive module removal
# until reboot, so the previous values must be recorded before we touch them.
if [ ! -f "$QCDIR/sysctl.prev" ]; then
    {
        echo "dmesg_restrict=$(cat /proc/sys/kernel/dmesg_restrict 2>/dev/null)"
        echo "kptr_restrict=$(cat /proc/sys/kernel/kptr_restrict 2>/dev/null)"
    } > "$QCDIR/sysctl.prev" 2>/dev/null
    chmod 0600 "$QCDIR/sysctl.prev" 2>/dev/null
fi

# Kernel-side visibility for unprivileged users. These are system-wide settings:
# they persist until reboot and are NOT reverted by uninstalling the module.
[ -w /proc/sys/kernel/dmesg_restrict ] && echo 1 > /proc/sys/kernel/dmesg_restrict
[ -w /proc/sys/kernel/kptr_restrict ] && echo 1 > /proc/sys/kernel/kptr_restrict

KEY=$(cat "$KEYFILE")
# Parse policy.conf: ignore blank lines and CRLF; keys: mode/uids/wl/avc/uname.
MODE=""
UIDS=""
WL=""
AVC=""
UNAME=""
while IFS='=' read -r k v; do
    v=$(printf '%s' "$v" | tr -d '\r')
    case "$k" in
        mode) MODE="$v" ;;
        uids) UIDS="$v" ;;
        wl) WL="$v" ;;
        avc) AVC="$v" ;;
        uname) UNAME="$v" ;;
    esac
done < "$POLICY"

TRIES=30
[ "$STAGE" = "early" ] && TRIES=5
READY=0
i=0
while [ $i -lt $TRIES ]; do
    if "$BIN" "$KEY" hello >/dev/null 2>&1; then READY=1; break; fi
    i=$((i+1))
    sleep 1
done
if [ "$READY" != "1" ]; then
    if [ "$STAGE" = "early" ]; then
        log_msg "qc-kpmctl not ready in early stage; deferred to service stage"
        exit 0
    fi
    log_msg "qc-kpmctl not ready after 30s"
    exit 1
fi

# Run one qc-hide control string through `qc-kpmctl <key> ctl0 qc-hide "<ctl>"`.
# qc-kpmctl exits 0 even when the KPM reply contains err:..., so both the exit
# code and the output text are checked; a bare exit-code check would log fake success.
kpm_ctl() {
    _out=$("$BIN" "$KEY" ctl0 qc-hide "$1" 2>&1)
    _rc=$?
    if [ "$_rc" -ne 0 ] || printf '%s\n' "$_out" | grep -qE 'err[:=]'; then
        printf '%s' "$_out"
        return 1
    fi
    printf '%s' "$_out"
    return 0
}

# Resolve the manager UID (reinstall changes it): /data/data first, then /data/user/0.
resolve_manager_uid() {
    for _p in /data/data/com.qingcheng.mask /data/user/0/com.qingcheng.mask; do
        _u=$(stat -c %u "$_p" 2>/dev/null)
        case "$_u" in
            ''|*[!0-9]*) ;;
            *) printf '%s' "$_u"; return 0 ;;
        esac
    done
    return 1
}

# De-duplicate a UID list, keep order, cap at the KPM whitelist limit (32).
# Pure POSIX sh so the boot script does not depend on awk being present.
merge_wl() {
    _saveifs=$IFS
    _raw=$(printf '%s' "$1" | tr ',\t;\r\n' '     ')
    IFS=' '
    set -f
    set -- $_raw
    set +f
    IFS=$_saveifs
    _out=""
    _count=0
    for _u in "$@"; do
        case "$_u" in
            ''|*[!0-9]*) continue ;;
        esac
        case ",$_out," in
            *",$_u,"*) continue ;;
        esac
        if [ -z "$_out" ]; then _out="$_u"; else _out="$_out,$_u"; fi
        _count=$((_count + 1))
        [ "$_count" -ge 32 ] && break
    done
    printf '%s' "$_out"
}

if [ "$MODE" = "all" ]; then
    MANAGER_UID=$(resolve_manager_uid)
    if [ -z "$MANAGER_UID" ]; then
        # Fail closed: without the manager UID in the whitelist, set_all would hide the
        # manager itself after a reinstall. Never enable all mode in that state.
        log_msg "manager uid unresolved; refusing to enable all mode"
        exit 1
    fi
    WL=$(merge_wl "$MANAGER_UID $WL")
    [ -n "$WL" ] || { log_msg "empty wl"; exit 1; }
    # Whitelist first (manager UID at the front), then enable all mode. KPM set_all keeps
    # the existing whitelist, so a failed set_all cannot hide the manager.
    if ! OUT=$(kpm_ctl "set_wl $WL"); then
        log_msg "set_wl failed: $(printf '%s' "$OUT" | tr '\n' ' ')"
        exit 1
    fi
    if ! OUT=$(kpm_ctl "set_all"); then
        log_msg "set_all failed: $(printf '%s' "$OUT" | tr '\n' ' ')"
        exit 1
    fi
    log_msg "policy applied stage=$STAGE mode=all wl=$WL"
else
    [ -n "$UIDS" ] || { log_msg "empty uids"; exit 1; }
    if ! OUT=$(kpm_ctl "set_uids $UIDS"); then
        log_msg "set_uids failed: $(printf '%s' "$OUT" | tr '\n' ' ')"
        exit 1
    fi
    log_msg "policy applied stage=$STAGE mode=list uids=$UIDS"
fi

if [ -n "$AVC" ]; then
    case "$AVC" in
        on|off)
            if OUT=$(kpm_ctl "set_avc $AVC"); then
                log_msg "avc=$AVC"
            else
                log_msg "set_avc $AVC failed: $(printf '%s' "$OUT" | tr '\n' ' ')"
            fi
            ;;
    esac
fi
if [ -n "$UNAME" ]; then
    if OUT=$(kpm_ctl "set_uname $UNAME"); then
        log_msg "uname spoof applied"
    else
        log_msg "set_uname failed: $(printf '%s' "$OUT" | tr '\n' ' ')"
    fi
fi

# hide_bl property spoofing runs late (30s) and only when enabled by the manager.
if [ "$STAGE" = "service" ] && [ -x "$QCDIR/hidebl.sh" ] && [ -f "$QCDIR/hide_bl.enabled" ]; then
    ( sleep 30; "$QCDIR/hidebl.sh" apply >/dev/null 2>&1 ) &
fi
exit 0
