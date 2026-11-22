#!/system/bin/sh
# v14 一键配置模块环境：把 20 个检测应用加入 FuseHide 隐藏列表
# 基于 FuseHide 1.x 内部格式逆向：SharedPreferences 主配置 + device-protected 快照 + RELOAD 广播
set -e

PKG=io.github.xiaotong6666.fusehide
MAIN=/data/user/0/$PKG/shared_prefs/hide_config.xml
SNAP=/data/user_de/0/$PKG/shared_prefs/hide_config_snapshot.xml
TMP=/data/local/tmp/qc_fuse_edit.$$
TMP2=/data/local/tmp/qc_fuse_edit2.$$

umask 077

# 必须已安装 FuseHide：如果在这里预创建 /data/user/0/$PKG，目录会属于 root，
# 之后安装的 FuseHide 可能一直读不到配置，直到卸载重装。直接拒绝更安全。
if [ ! -d /data/user/0/$PKG ]; then
  echo '未检测到 FuseHide（io.github.xiaotong6666.fusehide），请先刷入并启动一次 FuseHide 模块' >&2
  exit 1
fi

# 防止管理器内存中的 SharedPreferences 缓存覆盖我们写入的磁盘文件
am force-stop "$PKG" 2>/dev/null || true

TOKEN=$(cat /proc/sys/kernel/random/uuid)

NEW_PKGS='
com.anycheck.app
icu.nullptr.applistdetector
com.youhu.laifu
me.garfieldhan.holmes
com.zhenxi.hunter
luna.safe.luna
io.github.vvb2060.magiskdetector
com.maple.detect
io.github.huskydg.memorydetector
io.github.vvb2060.mahoshojo
com.reveny.nativecheck
icu.nullptr.nativetest
gr.nikolasspyr.integritycheck
com.byxiaorun.detector
com.henrikherzig.playintegritychecker
rikka.safetynetchecker
com.chunqiunativecheck
org.akanework.checker
com.tsng.applistdetector
com.example.myapplication
'

# 读取现有隐藏列表，把 &#10; 还原为换行
CUR=''
if [ -f "$MAIN" ]; then
  CUR=$(sed -n 's/.*<string name="hidden_packages">\([^<]*\)<\/string>.*/\1/p' "$MAIN" | head -n 1)
  CUR=$(printf '%s' "$CUR" | sed 's/&#10;/\n/g')
fi
# 主配置缺失但 device-protected 快照存在时，从快照继承，避免丢失已有配置
if [ -z "$CUR" ] && [ -f "$SNAP" ]; then
  CUR=$(sed -n 's/.*<string name="hidden_packages">\([^<]*\)<\/string>.*/\1/p' "$SNAP" | head -n 1)
  CUR=$(printf '%s' "$CUR" | sed 's/&#10;/\n/g')
fi

# 合并去重（纯 shell，不依赖 awk）
ALL=''
for p in $CUR $NEW_PKGS; do
  [ -n "$p" ] || continue
  case " $ALL " in
    *" $p "*) ;;
    *) ALL="$ALL $p" ;;
  esac
done
ALL=$(printf '%s' "$ALL" | sed 's/^ //')

# 生成 &#10; 分隔的 XML 字符串值
VALUE=''
for p in $ALL; do
  [ -n "$VALUE" ] && VALUE="$VALUE&#10;"
  VALUE="$VALUE$p"
done
# sed 替换里 '&' 有特殊含义，必须转义
SED_VALUE=$(printf '%s' "$VALUE" | sed 's/&/\\&/g')

mkdir -p /data/user/0/$PKG/shared_prefs /data/user_de/0/$PKG/shared_prefs

write_cfg() {
  f=$1
  if [ -f "$f" ]; then
    if grep -q 'name="hidden_packages"' "$f"; then
      sed "s|<string name=\"hidden_packages\">[^<]*</string>|<string name=\"hidden_packages\">$SED_VALUE</string>|" "$f" > "$TMP"
    else
      sed "s|</map>|<string name=\"hidden_packages\">$SED_VALUE</string></map>|" "$f" > "$TMP"
    fi
  else
    printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>\n</map>\n' > "$TMP"
    sed "s|</map>|<string name=\"hidden_packages\">$SED_VALUE</string></map>|" "$TMP" > "$TMP2"
    cp "$TMP2" "$TMP"
  fi
  if grep -q 'name="reload_token"' "$TMP"; then
    sed "s|<string name=\"reload_token\">[^<]*</string>|<string name=\"reload_token\">$TOKEN</string>|" "$TMP" > "$TMP2"
  else
    sed "s|</map>|<string name=\"reload_token\">$TOKEN</string></map>|" "$TMP" > "$TMP2"
  fi
  # 生成结果必须仍是完整 map 且包含 hidden_packages，否则放弃替换，
  # 避免原 XML 损坏或格式变化时把配置覆盖成空文件。
  if ! grep -q '</map>' "$TMP2" || ! grep -q 'name="hidden_packages"' "$TMP2"; then
    echo "FuseHide 配置生成失败（$f 未改动）" >&2
    rm -f "$TMP" "$TMP2"
    exit 1
  fi
  # 同目录临时文件 + mv 原子替换，避免中途失败留下损坏的 XML
  DEST_TMP="$f.tmp.$$"
  cat "$TMP2" > "$DEST_TMP"
  chmod 600 "$DEST_TMP"
  mv -f "$DEST_TMP" "$f"
}

write_cfg "$MAIN"
write_cfg "$SNAP"

# 快照必须标记 snapshot_version=1
if grep -q 'name="snapshot_version"' "$SNAP"; then
  sed 's|<int name="snapshot_version" value="[^"]*"[^>]*/>|<int name="snapshot_version" value="1" />|' "$SNAP" > "$TMP"
else
  sed 's|</map>|<int name="snapshot_version" value="1" /></map>|' "$SNAP" > "$TMP"
fi
SNAP_TMP="$SNAP.tmp.$$"
cat "$TMP" > "$SNAP_TMP"
chmod 600 "$SNAP_TMP"
mv -f "$SNAP_TMP" "$SNAP"

# 关键：若 prefix 目录或 xml 是本次由 root 新建的，属主会是 root，App 无法读取。
# 以已安装 App 自身目录的属主为准，统一修正两个 shared_prefs 目录。
OWN=''
for d in /data/user/0/$PKG /data/user_de/0/$PKG; do
  if [ -d "$d" ]; then
    o=$(stat -c '%u:%g' "$d" 2>/dev/null || true)
    if [ -n "$o" ] && [ "$o" != '0:0' ]; then OWN="$o"; break; fi
  fi
done
if [ -n "$OWN" ]; then
  chown -R "$OWN" /data/user/0/$PKG/shared_prefs /data/user_de/0/$PKG/shared_prefs 2>/dev/null || true
fi
chmod 600 "$MAIN" "$SNAP" 2>/dev/null || true
# 关键：root/su 新建的文件会带 app_data_file 但缺该 App 的 MCS category，
# enforcing 下 App 仍读不到。恢复目录/文件的 SELinux 上下文（有 restorecon 时才执行）。
if command -v restorecon >/dev/null 2>&1; then
  restorecon -R /data/user/0/$PKG/shared_prefs /data/user_de/0/$PKG/shared_prefs 2>/dev/null || true
fi

sync
rm -f "$TMP" "$TMP2" "$MAIN.tmp.$$" "$SNAP.tmp.$$"

# 通知两个可能的 MediaProvider 重载（只有一个会真正存在/接收）
for mp in com.android.providers.media.module com.google.android.providers.media.module; do
  am broadcast -a io.github.xiaotong6666.fusehide.RELOAD_HIDE_CONFIG -p "$mp" --es reload_token "$TOKEN" 2>/dev/null || true
done

set -- $ALL
COUNT=$#
echo "FuseHide 隐藏应用已配置：$COUNT 个"
