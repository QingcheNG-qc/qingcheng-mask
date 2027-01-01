#!/system/bin/sh
# KernelSU module post-fs-data hook: apply the qc-hide policy as early as possible
# so detectors that start before late_start service still see the hidden view.
DIR="${0%/*}"
[ -x "$DIR/service.sh" ] || exit 0
exec sh "$DIR/service.sh" early
