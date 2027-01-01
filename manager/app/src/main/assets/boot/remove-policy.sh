#!/system/bin/sh
# Remove the boot-policy files and the generated module (installed by the manager).
# If hide_bl is currently enabled, restore the original properties first (best effort);
# a failed restore is reported to boot.log and to stdout instead of being swallowed.
# Keeps: qcapd, backup/, hidebl.sh, hidebl.prev, sysctl.prev, boot.log.
# Note: dmesg_restrict / kptr_restrict are NOT reverted here; the manager's
# "restore system sysctl" action handles them from sysctl.prev.
QCDIR=/data/adb/qingcheng
if [ -f "$QCDIR/hide_bl.enabled" ] && [ -x "$QCDIR/hidebl.sh" ]; then
    RB=$(sh "$QCDIR/hidebl.sh" restore 2>&1)
    case "$RB" in
        *err=*)
            MSG="hide_bl restore failed: $(printf '%s' "$RB" | tr '\n' ' ')"
            echo "$MSG"
            printf '%s %s\n' "$(date '+%m-%d %H:%M:%S')" "$MSG" >> "$QCDIR/boot.log" 2>/dev/null
            # Keep hide_bl.enabled so the UI still shows hide_bl as enabled and the user
            # can retry; do not report this uninstall as fully successful.
            echo "err=hide_bl_restore_failed"
            exit 1
            ;;
    esac
fi
rm -rf /data/adb/modules/qingcheng-kpm
rm -f "$QCDIR/qc-kpmctl" "$QCDIR/superkey" "$QCDIR/policy.conf" "$QCDIR/hide_bl.enabled"
exit 0
