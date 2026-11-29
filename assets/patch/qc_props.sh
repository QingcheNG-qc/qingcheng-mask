#!/system/bin/sh
# qc_props.sh - conservative property hygiene for environment-view consistency.
# Installed to /data/adb/service.d/qc_props.sh by one-click hide.
#
# NEVER touch the 4 boot-verification props handled by applyKeyMint(), and
# NEVER try to zero "holes" in the property area: resetprop leaves allocator
# residue that an App cannot safely sanitise. Only restore the small allowlist
# below from a stock build.prop value, or delete ro.magisk.version when the
# local resetprop supports -d. If no stock value exists, leave it alone.

LOG=/data/adb/qc_props_last.log
: > "$LOG" 2>/dev/null || exit 1
exec 2>>"$LOG"

RP=''
for x in /data/adb/magisk/resetprop /data/adb/ksu/bin/resetprop \
         /data/adb/ap/bin/resetprop /data/adb/apatch/bin/resetprop \
         /data/adb/fp/bin/resetprop; do
  [ -x "$x" ] && RP="$x" && break
done
[ -z "$RP" ] && RP=$(command -v resetprop 2>/dev/null)
if [ -z "$RP" ]; then
  echo '未找到 resetprop，属性卫生跳过'
  exit 2
fi

STOCK_SOURCES='/system/build.prop /system/system/build.prop /vendor/build.prop /product/build.prop /odm/build.prop /vendor/odm/etc/build.prop'

# Read the stock value with the LAST match winning: overlays are more specific
# than the generic system prop. An empty stock value is never applied.
stock_value() {
  grep -h "^$1=" $STOCK_SOURCES 2>/dev/null | tail -n 1 | cut -d= -f2-
}

FAIL=0
for p in persist.logd.size persist.logd.size.main persist.logd.size.system \
         persist.logd.size.crash persist.logd.size.kernel \
         dalvik.vm.dex2oat-flags \
         persist.sys.vold_app_data_isolation_enabled; do
  S=$(stock_value "$p")
  [ -n "$S" ] || { echo "$p: 未找到出厂值，跳过"; continue; }
  C=$(getprop "$p" 2>/dev/null)
  if [ "$C" = "$S" ]; then
    echo "$p: 与出厂值一致"
    continue
  fi
  if "$RP" "$p" "$S"; then
    echo "$p: 已恢复出厂值"
  else
    echo "$p: resetprop 失败，保留原值"
    FAIL=1
  fi
done

# ro.magisk.version is a residueprop, not a boot-verification prop. Delete it
# only when this resetprop advertises -d; setting it to an invented value would
# be more detectable than leaving it alone.
CUR=$(getprop ro.magisk.version 2>/dev/null)
if [ -n "$CUR" ]; then
  if "$RP" --help 2>&1 | grep -Eq -- '(^|[[:space:]])-d([[:space:]]|,)'; then
    "$RP" -d ro.magisk.version && echo 'ro.magisk.version: 已删除'
  else
    echo 'ro.magisk.version: 当前 resetprop 不支持 -d，跳过'
  fi
else
  echo 'ro.magisk.version: 不存在'
fi

if [ "$FAIL" -ne 0 ]; then
  echo '属性卫生存在写入失败，不能算达标；未修改 ro.boot.* 启动证明属性'
  exit 1
fi
echo '属性卫生完成；未修改 ro.boot.* 启动证明属性，未清理属性区空洞'
exit 0
