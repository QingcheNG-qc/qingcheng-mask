#!/system/bin/sh
# Magic-mount merge of module files over a partition, tested in a private
# mount namespace first. Needs root.
#
#   unshare -m sh qc_mount_test.sh            # build view, list, clean up
#   unshare -m sh qc_mount_test.sh --shell    # shell inside the merged view
#
# The same merge_dir logic is what qcapd will run at post-fs-data.
set -u

PART=${1:-system}
BASE=/data/local/tmp/qc-overlay
MODDIR=/data/adb/modules

# merge_dir <orig-dir> <module-dir> <dst-dir>
# Mirrors orig entries as symlinks, then applies module files (module wins).
merge_dir() {
    _orig=$1; _mod=$2; _dst=$3
    mkdir -p "$_dst"
    for e in "$_orig"/* "$_orig"/.[!.]*; do
        { [ -e "$e" ] || [ -L "$e" ]; } || continue
        n=${e##*/}
        { [ -e "$_dst/$n" ] || [ -L "$_dst/$n" ]; } && continue
        ln -s "$e" "$_dst/$n"
    done
    for e in "$_mod"/* "$_mod"/.[!.]*; do
        { [ -e "$e" ] || [ -L "$e" ]; } || continue
        n=${e##*/}
        if [ -d "$e" ] && [ ! -L "$e" ]; then
            o="$_orig/$n"
            [ -e "$o" ] || o=/dev/null
            merge_dir "$o" "$e" "$_dst/$n"
        else
            rm -f "$_dst/$n"
            ln -s "$e" "$_dst/$n"
        fi
    done
}

rm -rf "$BASE"
mkdir -p "$BASE"

MP="/$PART"
[ -d "$MP" ] || { echo "NO_PARTITION $MP"; exit 1; }

# collect enabled modules with content for this partition
mods=""
for m in "$MODDIR"/*/; do
    id=${m%/}; id=${id##*/}
    [ -e "$MODDIR/$id/disable" ] && continue
    [ -e "$MODDIR/$id/remove" ] && continue
    [ -d "$m$PART" ] && mods="$mods $m$PART"
done
if [ -z "$mods" ]; then echo "NO_MODULE_CONTENT $PART"; exit 0; fi

mkdir -p "$BASE/orig"
mount --bind "$MP" "$BASE/orig" || { echo "BIND_ORIG_FAILED"; exit 1; }

mkdir -p "$BASE/merged"
mount -t tmpfs -o mode=0755 tmpfs "$BASE/merged" || { echo "TMPFS_FAILED"; exit 1; }

# mirror the real partition, then merge each module in order
merge_dir "$BASE/orig" /dev/null "$BASE/merged"
for modpart in $mods; do
    merge_dir "$BASE/orig" "$modpart" "$BASE/merged"
done

echo "MERGED_OK part=$PART"
if [ "${2:-}" = "--shell" ]; then
    cd "$BASE/merged"
    exec sh
fi
ls "$BASE/merged" | head -30
umount "$BASE/merged" 2>/dev/null
echo "CLEAN"
