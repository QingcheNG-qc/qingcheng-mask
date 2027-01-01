#!/system/bin/sh
# QingcheNG hide_bl helper (Shamiko-derived property spoofing, user-space only).
# Usage: hidebl.sh apply|restore|status
# Requires a resetprop binary (KernelSU / APatch / Magisk). Original values are
# recorded to /data/adb/qingcheng/hidebl.prev before every change so restore is exact.
QCDIR=/data/adb/qingcheng
PREV="$QCDIR/hidebl.prev"
MARK="$QCDIR/hide_bl.enabled"
RP=""
for c in /data/adb/ksu/bin/resetprop /data/adb/ap/bin/resetprop /data/adb/magisk/resetprop /system/bin/resetprop /vendor/bin/resetprop; do
    if [ -x "$c" ]; then RP="$c"; break; fi
done
[ -n "$RP" ] || RP=$(command -v resetprop 2>/dev/null)
[ -n "$RP" ] || { echo "err=no_resetprop"; exit 1; }

PROPS="ro.boot.vbmeta.invalidate_on_error=yes
ro.boot.vbmeta.avb_version=1.2
ro.boot.vbmeta.hash_alg=sha256
ro.boot.vbmeta.size=19968
ro.boot.vbmeta.device_state=locked
ro.boot.verifiedbootstate=green
ro.boot.flash.locked=1
ro.boot.veritymode=enforcing
vendor.boot.verifiedbootstate=green
vendor.boot.vbmeta.device_state=locked
sys.oem_unlock_allowed=0
ro.secureboot.lockstate=locked
ro.boot.realmebootstate=green
ro.boot.realme.lockstate=1
ro.debuggable=0
ro.force.debuggable=0
ro.secure=1
ro.adb.secure=1
ro.build.type=user
ro.build.tags=release-keys
ro.boot.warranty_bit=0
ro.warranty_bit=0
ro.vendor.boot.warranty_bit=0
ro.vendor.warranty_bit=0
ro.crypto.state=encrypted"

# Extra properties touched by apply: save their original value too so restore is exact.
EXTRA_NAMES="sys.usb.adb.disabled ro.kernel.qemu"

# Write every original value into PREV, overwriting any previous backup.
# Abort (return 1) if any read fails, so we never back up empty/unreadable values.
save_prev() {
    : > "$PREV.tmp" 2>/dev/null || return 1
    printf '%s\n' "$PROPS" > "$QCDIR/hidebl.props.tmp" 2>/dev/null || return 1
    while IFS='=' read -r n _v; do
        [ -n "$n" ] || continue
        if ! cur=$("$RP" "$n" 2>/dev/null); then
            rm -f "$PREV.tmp" "$QCDIR/hidebl.props.tmp" 2>/dev/null
            return 1
        fi
        printf '%s=%s\n' "$n" "$cur" >> "$PREV.tmp"
    done < "$QCDIR/hidebl.props.tmp"
    rm -f "$QCDIR/hidebl.props.tmp" 2>/dev/null
    for n in $EXTRA_NAMES; do
        if ! cur=$("$RP" "$n" 2>/dev/null); then
            rm -f "$PREV.tmp" 2>/dev/null
            return 1
        fi
        printf '%s=%s\n' "$n" "$cur" >> "$PREV.tmp"
    done
    if ! mv -f "$PREV.tmp" "$PREV" 2>/dev/null; then
        rm -f "$PREV.tmp" 2>/dev/null
        return 1
    fi
    chmod 0600 "$PREV" 2>/dev/null
    return 0
}

# Roll back every property recorded in PREV to its original value.
rollback_from_prev() {
    if [ -f "$PREV" ]; then
        while IFS='=' read -r n v; do
            [ -n "$n" ] || continue
            if [ -z "$v" ]; then
                "$RP" -d "$n" >/dev/null 2>&1 || true
            else
                "$RP" "$n" "$v" >/dev/null 2>&1 || true
            fi
        done < "$PREV"
    fi
}

apply_all() {
    save_prev || { echo "err=save_prev_failed"; return 1; }
    CHANGES="$QCDIR/hidebl.changes.tmp"
    : > "$CHANGES" 2>/dev/null || return 1
    for kv in $PROPS; do
        printf '%s\n' "$kv" >> "$CHANGES"
    done
    # Hide adb debugging traces
    printf '%s=%s\n' 'sys.usb.adb.disabled' ' ' >> "$CHANGES"
    # Hide recovery boot mode
    for n in ro.bootmode ro.boot.bootmode vendor.boot.bootmode; do
        cur=$("$RP" "$n" 2>/dev/null)
        case "$cur" in
            *recovery*) printf '%s=%s\n' "$n" unknown >> "$CHANGES" ;;
        esac
    done
    # Hide cloudphone / emulator marker
    if [ -n "$("$RP" ro.kernel.qemu 2>/dev/null)" ]; then
        printf '%s=\n' 'ro.kernel.qemu' >> "$CHANGES"
    fi

    # Apply each change; on first failure, roll back all previously applied changes.
    while IFS='=' read -r n v; do
        [ -n "$n" ] || continue
        if ! "$RP" "$n" "$v" >/dev/null 2>&1; then
            rollback_from_prev
            rm -f "$CHANGES" 2>/dev/null
            echo "err=apply_failed at $n (rolled back)"
            return 1
        fi
    done < "$CHANGES"
    rm -f "$CHANGES" 2>/dev/null

    # Spot-check: a resetprop binary can exist but silently refuse to write.
    if [ "$("$RP" ro.boot.verifiedbootstate 2>/dev/null)" != "green" ]; then
        rollback_from_prev
        echo "err=apply_failed (verify ro.boot.verifiedbootstate != green)"
        return 1
    fi

    if ! touch "$MARK" 2>/dev/null; then
        rollback_from_prev
        echo "err=marker_failed"
        return 1
    fi
    echo "ok hide_bl applied"
    return 0
}

restore_all() {
    fail=0
    if [ -f "$PREV" ]; then
        while IFS='=' read -r n v; do
            [ -n "$n" ] || continue
            if [ -z "$v" ]; then
                # Property was unset originally: try to delete it, fall back to empty value.
                if ! "$RP" -d "$n" >/dev/null 2>&1; then
                    "$RP" "$n" "" >/dev/null 2>&1 || fail=$((fail + 1))
                fi
            else
                "$RP" "$n" "$v" >/dev/null 2>&1 || fail=$((fail + 1))
            fi
        done < "$PREV"
    fi
    if [ "$fail" -ne 0 ]; then
        # Keep the marker so the UI still shows hide_bl as enabled and the user can retry.
        echo "err=restore_failed ($fail write failures)"
        return 1
    fi
    rm -f "$MARK" "$PREV" 2>/dev/null
    echo "ok hide_bl restored"
    return 0
}

case "${1:-status}" in
    apply) apply_all ;;
    restore) restore_all ;;
    status)
        if [ -f "$MARK" ]; then echo "enabled"; else echo "disabled"; fi
        echo "resetprop=$RP"
        ;;
    *) echo "err=usage: hidebl.sh apply|restore|status"; exit 2 ;;
esac
