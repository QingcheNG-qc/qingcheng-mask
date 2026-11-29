#!/system/bin/sh
# v15 一键配置模块环境：20 个固定检测应用 + 倾城运行时注入的游戏/自定义目标
# 基于 FuseHide 1.x 内部格式逆向：SharedPreferences 主配置 + device-protected 快照 + RELOAD 广播
set -e

PKG=io.github.xiaotong6666.fusehide
MAIN=/data/user/0/$PKG/shared_prefs/hide_config.xml
SNAP=/data/user_de/0/$PKG/shared_prefs/hide_config_snapshot.xml
# /data/local/tmp is world-writable and $$ is predictable: a local app could pre-plant a
# symlink and make this root script overwrite an arbitrary file. Keep temps inside the
# already-installed app's private shared_prefs, with a kernel-random suffix, and refuse symlinks.
umask 077

# 必须已安装 FuseHide：如果在这里预创建 /data/user/0/$PKG，目录会属于 root，
# 之后安装的 FuseHide 可能一直读不到配置，直到卸载重装。直接拒绝更安全。
if [ ! -d /data/user/0/$PKG ]; then
  echo '未检测到 FuseHide（io.github.xiaotong6666.fusehide），请先刷入并启动一次 FuseHide 模块' >&2
  exit 1
fi

# 防止管理器内存中的 SharedPreferences 缓存覆盖我们写入的磁盘文件。
# force-stop 失败会让旧内存配置在原子写入后再刷回磁盘，必须中止而不是继续报成功。
if ! am force-stop "$PKG" 2>/dev/null; then
  echo "FuseHide 强制停止失败，拒绝写入（内存缓存可能覆盖磁盘配置）" >&2
  exit 1
fi

RND=$(cat /proc/sys/kernel/random/uuid 2>/dev/null || echo "$$")
TOKEN=$(cat /proc/sys/kernel/random/uuid 2>/dev/null || echo "qc-$$")
TDIR=/data/user/0/$PKG/shared_prefs
mkdir -p "$TDIR" /data/user_de/0/$PKG/shared_prefs
TMP="$TDIR/.qc_fuse_edit.$RND"
TMP2="$TDIR/.qc_fuse_edit2.$RND"
DEST_TMP="$TMP2.qc.dest"
SNAP_TMP="${SNAP}.qc.$RND"
for t in "$TMP" "$TMP2" "$DEST_TMP" "$SNAP_TMP"; do
  [ -L "$t" ] && rm -f "$t"
done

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
io.github.vvb2060.keyattestation
com.henrikherzig.playintegritychecker
rikka.safetynetchecker
com.chunqiunativecheck
org.akanework.checker
com.tsng.applistdetector
com.example.myapplication
'

# 游戏与本地自定义目标由倾城在运行时从 DetectCatalog.allPackages() 注入。
# 这里只做合并去重；脚本自身不保存也未注入任何云同步数据。
for p in ${QC_EXTRA_PKGS:-}; do
  [ -n "$p" ] || continue
  case " $NEW_PKGS " in
    *" $p "*) ;;
    *) NEW_PKGS="$NEW_PKGS
$p" ;;
  esac
done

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
  [ -L "$DEST_TMP" ] && rm -f "$DEST_TMP"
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
[ -L "$SNAP_TMP" ] && rm -f "$SNAP_TMP"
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
FIXFAIL=0
if [ -n "$OWN" ]; then
  chown -R "$OWN" /data/user/0/$PKG/shared_prefs /data/user_de/0/$PKG/shared_prefs 2>/dev/null || FIXFAIL=1
else
  FIXFAIL=1
fi
chmod 600 "$MAIN" "$SNAP" 2>/dev/null || FIXFAIL=1
# 关键：root/su 新建的文件会带 app_data_file 但缺该 App 的 MCS category，
# enforcing 下 App 仍读不到。恢复目录/文件的 SELinux 上下文（有 restorecon 时才执行）。
if command -v restorecon >/dev/null 2>&1; then
  restorecon -R /data/user/0/$PKG/shared_prefs /data/user_de/0/$PKG/shared_prefs 2>/dev/null || FIXFAIL=1
fi

sync
rm -f "$TMP" "$TMP2" "$DEST_TMP" "$SNAP_TMP"
if [ "$FIXFAIL" -ne 0 ]; then
  echo "配置已写入，但属主/SELinux 修复失败，FuseHide 可能读不到；本次不算达标" >&2
  exit 1
fi

# 通知两个可能的 MediaProvider 重载（只有一个会真正存在/接收）
for mp in com.android.providers.media.module com.google.android.providers.media.module; do
  am broadcast -a io.github.xiaotong6666.fusehide.RELOAD_HIDE_CONFIG -p "$mp" --es reload_token "$TOKEN" 2>/dev/null || true
done

set -- $ALL
COUNT=$#
echo "FuseHide 隐藏应用已配置：$COUNT 个"
