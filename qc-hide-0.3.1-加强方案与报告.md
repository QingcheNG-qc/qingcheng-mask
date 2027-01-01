# QingcheNG v1.0.41 隐藏能力评估与 qc-hide 0.3.1 加强报告

- 日期：2026-12-17
- 目标内核：Linux 4.19（Android 10/11）
- 当前版本：QingcheNG v1.0.41 / qc-hide 0.3.0
- 上一版报告：`qc-hide-0.3.0-加强方案与报告.md`（历史存档）

---

## 0. 结论摘要

1. **v1.0.41 是实质升级**：qc-hide 从 0.2.0 升到 0.3.0，上一轮 P0 建议基本落地。
2. 已落地：
   - `show_vfsmnt` → 补 `/proc/self/mounts`
   - `do_readlinkat` → 补 readlink 路径泄漏
   - UID 上限 8 → 64，新增 32 个白名单，新增 `set_all` / `set_wl`
   - 路径表补系统 `su`、`/data/local/tmp` 痕迹、`/dev/qc-`
   - KALLSYMS_ALL 预检同步加入 `show_vfsmnt`、`do_readlinkat`
3. **当前最大的短板已经从 KPM 转到管理器**：
   - `set_all` / `set_wl` 只在高级 raw 子命令里可用
   - 没有独立的“隐藏所有 app”开关
   - 没有白名单管理 UI
   - 普通 UID 按钮仍只调用 `set_uids`，上限 64
4. KPM 下一步是 0.3.1：
   - `maps/smaps`
   - `/proc/net/unix`
   - `vfs_getxattr`
   - 日志/符号/ctl 自身痕迹清理
5. 4.19 上 qc-hide 0.3.0 全开仍依赖 **`CONFIG_KALLSYMS_ALL=y`**；没开时 `open/access/mountinfo/mounts/readlink` 都会退化。
6. 与 SukiSU Nova v3.0.0 相比：4.19 无 SUSFS 时，QingcheNG 文件隐藏更强；Nova 仍胜在 SUSFS 配置完整度、内置 Zygisk、VersionSpoof/CpuSpoof 等综合功能。

---

## 1. v1.0.41 实际变化

### 1.1 文件级差异

v1.0.41 universal：18,860,060 B  
SHA256：`65A78E2E62552E203C3047618ACB9A523031520F6B44E6050C14DB7D8666A79A`

对比 v1.0.40：

- 406 项相同，6 项变化，0 新增/删除。
- 变化项：
  - `AndroidManifest.xml`（大小相同，仅版本号 v1.0.40 → v1.0.41）
  - `assets/dexopt/baseline.prof`
  - `assets/patch/qc-hide.kpm`
  - `classes.dex`
  - `classes2.dex`
  - `resources.arsc`
- **未变**：全部 `.so`、`assets/patch/kpimg`、`assets/main.jar`、`libmzqk.so`（ksud 7,059,584 B）等哈希完全一致。

### 1.2 qc-hide 0.3.0

- 大小：29,376 B → **36,840 B**
- 版本：0.2.0 → **0.3.0**
- 描述：
  - 旧：`per-UID path/stat/open/access view fusion (4.x-6.x)`
  - 新：`per-UID path/stat/open/access/mounts/readlink view fusion (4.x-6.x)`

新增 hook：

- `show_vfsmnt`（`before_show_vfsmnt`、`hook_mounts_ok`、`qc-hide: show_vfsmnt chained`）
  - 作用：过滤 `/proc/self/mounts`
- `do_readlinkat`（`before_do_readlinkat`、`hook_readlink_ok`、`qc-hide: do_readlinkat hooked`）
  - 作用：过滤 readlink，防 `/proc/self/fd/N` 路径泄漏

UID 模型：

- 最多 **64 个 UID**，`WARN:max 64 uids, extras ignored`
- 最多 **32 个白名单**，`WARN:max 32 wl, extras ignored`
- 新命令：`set_all`、`set_wl`
- 新模式字符串：`mode=all>=10000 wl=%d`
- 新字段：`qc_wl_uids`、`qc_hidden_paths`、`qc_uid_count`、`qc_uid_overflow`
- 没有目标 UID 时：从“hooks not installed”改为“hooks installed, waiting for ctl (set_uids/set_all)”

路径表新增：

```text
/system/bin/su
/system/xbin/su
/sbin/su
/su/bin/su
/debug_ramdisk/su
/vendor/bin/su
/apex/com.android.runtime/bin/su
/data/local/tmp/ksud
/data/local/tmp/susfs
/data/local/tmp/qc-
/dev/qc-
```

同时移除了单独的 `/data/adb/ap`、`/data/adb/fp`、`/data/adb/kpm`、`/data/adb/ksu`、`/data/adb/magisk`、`/data/adb/modules`，保留 `/data/adb` 前缀覆盖。

诊断更新：

- `do_readlinkat not found` / `do_readlinkat hook failed`
- `show_vfsmnt not found` / `show_vfsmnt hook failed`
- `d_path not resolvable; mount/readlink path filtering limited`
- `show_mountinfo` 仍仅 4.x
- `WARN:path partial` 仍在

### 1.3 管理器层变化

dex 1040 → 1041：

- 新增 11 条，删除 9 条。
- 实质新增：`set_all`、`set_wl`、新 qc-hide SHA（`da83992f...`）、版本号、R8 map id、更新后的 KALLSYMS_ALL 提示。
- `resources.arsc` 仅 6 条增/6 条删：UID 上限提示从 8 改成 64，没有新增“白名单/隐藏所有 app”UI 文案。
- `AndroidManifest.xml` 只改版本名，无新组件/权限。

源码核对：

- `KpmControlScreen.kt` 的 raw 子命令白名单已包含 `set_all`、`set_wl`。
- `KpmControlRepository.kt`：`MAX_UIDS=64`，`setUids()` 仍调用 `set_uids`，`raw()` 可透传合法子命令。
- 普通 UID 按钮仍是 resolve + `set_uids`。
- 没有独立白名单 UI，也没有自动调用 `set_all` 的新逻辑。
- strings.xml 的 raw 摘要仍写只放行到 `set_uids`，文案没有同步。

结论：

> KPM 已经支持 64 UID + 32 白名单 + 全量模式，但普通用户只能通过 raw 输入框手动执行 `set_all` / `set_wl`。

---

## 2. 当前覆盖矩阵

| 检测面 | v1.0.40 | v1.0.41 | 说明 |
|---|---|---|---|
| stat/lstat/fstatat | 已覆盖 | 已覆盖 | `vfs_getattr` |
| statx | 已覆盖 | 已覆盖 | 4.11+ |
| open/openat/O_PATH | 已覆盖 | 已覆盖 | `do_filp_open` |
| access/faccessat | 已覆盖 | 已覆盖 | `do_faccessat` |
| statfs/fstatfs | 已覆盖 | 已覆盖 | `vfs_statfs` |
| getdents64 | 已覆盖 | 已覆盖 | 目录枚举报 |
| `/proc/self/mountinfo` | 仅 4.x | 仅 4.x | `show_mountinfo` |
| `/proc/self/mounts` | 未覆盖 | **已覆盖** | `show_vfsmnt` |
| `/proc/self/fd/N` readlink | 未覆盖 | **已覆盖** | `do_readlinkat` |
| 系统 su 路径 | 未覆盖 | **已覆盖** | `/system/bin/su` 等 |
| `/data/local/tmp` 痕迹 | 部分 | **已补充** | `ksud`、`susfs`、`qc-` |
| UID 覆盖 | 8 个 | **64 + 32 白名单** | 全量模式需 raw 命令 |
| `/proc/self/maps` / `smaps` | 未覆盖 | 未覆盖 | 下一阶段 |
| `/proc/net/unix` | 未覆盖 | 未覆盖 | 下一阶段 |
| SELinux xattr | 未覆盖 | 未覆盖 | `vfs_getxattr` |
| 自身日志/符号 | 未清理 | 未清理 | 仍有 `qc-hide alive` 等 |
| PackageManager | 未覆盖 | 未覆盖 | 需 Zygisk/binder |
| 进程 cmdline/comm/exe | 未覆盖 | 未覆盖 | proc hook 或 SUSFS |
| uname/boot props | 未覆盖 | 未覆盖 | SUSFS/resetprop |
| Play Integrity | 不覆盖 | 不覆盖 | keybox/PIF，非 hook 范围 |

---

## 3. 加强方案

### P0：v1.0.42 管理器易用性（低风险，优先做）

#### 3.1 “隐藏所有 app”开关

管理器加一个开关，调用：

```text
set_all
```

状态显示：

```text
mode=all>=10000 wl=N
```

说明文案：默认隐藏所有普通 app（UID ≥ 10000），root/system/manager 可见。

#### 3.2 白名单管理 UI

管理器加一个白名单列表，调用：

```text
set_wl <uid1,uid2,...>
```

- 最多 32 个，超限提示
- 白名单 app 能正常访问 `/data/adb`
- 支持从已安装 app 选择，显示包名/UID
- 提供“清空白名单”

#### 3.3 文案和状态修正

- raw 摘要字符串同步到 `set_all` / `set_wl`
- 高级输入框保留，但不再是唯一入口
- 状态页显示当前模式：UID 列表 / all + 白名单
- 显示 KPM 返回的 `uids=%d`、`wl=%d`、`mode=...`

#### 3.4 自动刷新

- 监听 app 安装/卸载/UID 变化
- 重装后 UID 变化时刷新白名单/目标列表
- 自动识别检测器/游戏继续保留，但仅作为默认值
- 覆盖工作资料、多用户、isolated UID（全量模式天然覆盖 isolated）

#### 3.5 诊断页

分层显示：

```text
stat/getattr
open
access
statfs
mountinfo (4.x)
mounts
readlink
maps/smaps (未实现)
unix (未实现)
xattr (未实现)
```

加上：

- `CONFIG_KALLSYMS_ALL` 状态
- `WARN:path partial` 具体缺失层
- 一键导出 dmesg、状态行、内核 config 关键项

---

### P1：qc-hide 0.3.1（KPM 本体）

#### 3.6 `/proc/self/maps` / `smaps`

- Hook `show_map_vma`
- `smaps` 还需看 `show_smap`
- 检查 `vma->vm_file->f_path`，命中敏感路径则不输出该行
- 目标：藏 Zygisk、LSPosed、KPM 映射的 so

#### 3.7 `/proc/net/unix`

- Hook `unix_seq_show`
- 过滤路径含 `/data/adb`、socket 名含 `ksud`、`susfsd`、`magiskd`、`kpm`
- 注意：不同内核 `struct unix_sock` 布局不同，需按版本适配；必要时只对目标 UID 返回空

#### 3.8 `vfs_getxattr`

- 过滤敏感路径上的 `security.selinux`
- 防止 `getxattr("/data/adb/...", "security.selinux")` 读到 `u:object_r:ksu_file:s0`
- `vfs_getxattr` 通常导出，不依赖 KALLSYMS_ALL

#### 3.9 自身痕迹清理

- 去掉 `qc-hide alive`、`init event` 等 `pr_info`
- 改成默认关闭的 debug 开关
- `dmesg_restrict=1`
- KPM ctl 设备名、ioctl key、符号名随机化
- 开 `hide_ksu_susfs_symbols`
- 避免 `qc_*` 符号出现在 `/proc/kallsyms`

#### 3.10 状态行补全

- 给新 hook 增加明确计数：`mounts=%d`、`readlink=%d`
- 若完整状态行还没有，统一成一行方便 manager 解析
- `WARN:path partial` 输出缺失层列表

---

### P2：非文件面 / 更彻底方案

#### 3.11 PackageManager / binder

检测器调用 `getInstalledPackages()` 能看到 `com.qingcheng.mask`、LSPosed、Zygisk 模块。KPM 管不了，需要：

- Zygisk 模块 hook binder
- LSPosed 模块
- 或随机化包名（影响更新，不推荐单独用）

#### 3.12 进程与属性

- `cmdline/comm/exe`：hidepid=2 或 proc hook
- 属性：`ro.boot.verifiedbootstate`、`ro.boot.flash.locked`、`ro.debuggable`、`ro.secure` 用 resetprop
- `uname` / bootconfig：SUSFS `spoof_uname`、`spoof_cmdline_or_bootconfig`

#### 3.13 mount namespace

对目标 app 的 zygote 子进程：

```text
unshare(CLONE_NEWNS)
把空 tmpfs bind 到 /data/adb、/data/local/tmp
exec
```

最彻底，但实现重、只对注入进程有效，mount namespace 差异本身也可能被检测。

#### 3.14 Play Integrity

不归 KPM 管。需要 keybox/PIF，硬件级 verdict 不能靠 hook 解决。

---

## 4. 4.19 运行条件

全开需要：

```text
CONFIG_KALLSYMS_ALL=y
```

静态符号 hook：

- `show_mountinfo`
- `show_vfsmnt`
- `do_readlinkat`
- `do_filp_open`
- `do_faccessat`

导出符号 hook：

- `vfs_getattr`
- `vfs_statfs`

没开 `KALLSYMS_ALL` 时：

- 仍可用：`vfs_getattr`、`vfs_statfs`、`statx`、`getdents64`
- 失效：`open/access/mountinfo/mounts/readlink`
- UI 会显示 `WARN:path partial`，并提示 `open/access/mounts/readlink` 可能失效

建议在管理器里直接显示一行：

```text
KALLSYMS_ALL=y | path hooks: full
KALLSYMS_ALL=not set | path hooks: partial (open/access/mountinfo/mounts/readlink unavailable)
```

---

## 5. 验证清单

### 5.1 功能

```text
stat / lstat / fstatat / statx（含 AT_EMPTY_PATH）
open / openat / openat2 / O_PATH
access / faccessat / faccessat2
statfs / fstatfs
readlink / readlinkat
getdents64
getxattr / lgetxattr
```

### 5.2 新增必测

```text
/proc/self/mounts             → 应隐藏敏感挂载
/proc/self/fd/N → 敏感文件    → readlink 应失败
set_all                       → 普通 app 全部隐藏
set_wl                        → 白名单 app 可见
第 65 个 UID                  → 被截断并提示
第 33 个白名单 UID            → 被截断并提示
/system/bin/su                → access/stat 应失败
/data/local/tmp/ksud          → 应隐藏
/dev/qc-*                     → 应隐藏
```

### 5.3 绕过

```text
/data/adbfoo                  → 不误伤
/data/adb/../adb              → 隐藏
/proc/self/root/data/adb      → 隐藏
符号链接指向 /data/adb        → 隐藏
dirfd + 相对路径              → 隐藏
O_PATH fd + fstat             → 隐藏
32 位 compat 调用             → 覆盖
```

### 5.4 环境矩阵

- 4.19：KALLSYMS_ALL=y / 未开，各跑一遍
- 5.10、6.1：mountinfo 预期跳过，新增 getattr/open/access/statfs 可用
- 32/64 位 app
- isolatedProcess
- 工作资料 / 多用户
- 重装导致 UID 变化
- 白名单 app 正常访问 `/data/adb`
- 普通 app 看不到 `/data/adb`

### 5.5 验收标准

- 目标层状态全部为 1
- 上述绕过测试全部返回 `-ENOENT` 或无输出
- `set_all` / `set_wl` 在 UI 可点，不再依赖 raw
- dmesg 无 `qc-hide alive` / `init event` 日志
- `/proc/kallsyms` 无明显 `qc_*` 符号
- 开机、模块安装、OTA、卸载不回滚失败
- 目标 app 启动耗时无明显增加

---

## 6. 与 SukiSU Nova v3.0.0 对比

| 维度 | QingcheNG v1.0.41 | SukiSU Nova v3.0.0 |
|---|---|---|
| 4.19 文件隐藏 | qc-hide 0.3.0，per-UID，mounts/readlink 已补，强 | 无 qc-hide，依赖 SUSFS；无 SUSFS 时基本空转 |
| SUSFS UI | 有配置页，但 guard LKM 无 4.19 条目 | 更全：sus_path/sus_mount/sus_kstat/open_redirect/uname 等 |
| Zygisk | 痕迹较浅 | BuiltinZygisk / Nyazygisk，更强 |
| 伪装 | avc_spoof/selinux_hide/resetprop | 另有 VersionSpoof/CpuSpoof |
| KPM | 专用 qc-hide + 通用平台 | 通用 KPM 平台，无 qc-hide |
| 综合可玩性 | 较弱 | 更强 |
| 4.19 开箱隐藏 | 更强 | 较弱 |

v1.0.41 之后，QingcheNG 在 4.19 的文件隐藏已覆盖：

```text
stat/open/access/statfs/getdents/mountinfo(4.x)/mounts/readlink
```

Nova 仍胜在综合功能，但如果目标是“4.19 上不让检测器读到 `/data/adb`”，QingcheNG 更强。

---

## 7. 风险与边界

1. **static hook 越多，跨内核越脆弱**：`show_vfsmnt`、`do_readlinkat`、`show_mountinfo` 等都要做版本/签名检查，失败时只降级该层。
2. **全量隐藏可能影响 root 工具**：必须配白名单 UI，否则文件管理器、Termux 会出问题。
3. **日志/符号是独立检测面**：qc-hide 自身不清理，SUSFS 开再多也补不了 dmesg 里的 `qc-hide alive`。
4. **静态字符串只能证明有实现痕迹**，最终要真机 4.19 上开/关 KALLSYMS_ALL 各测一遍。
5. **Play Integrity 不在范围**。
6. **qc-hide 源码不在 qc-resukisu 仓库**，只有二进制；KPM 0.3.1 需要源码和构建链。

---

## 8. 推荐路线

```text
v1.0.41 / qc-hide 0.3.0（当前）
  ├─ show_vfsmnt
  ├─ do_readlinkat
  ├─ 64 UID + 32 白名单（KPM 支持，UI 未暴露）
  ├─ 系统 su / tmp 路径
  └─ KALLSYMS_ALL 预检更新

v1.0.42（管理器，建议先做）
  ├─ “隐藏所有 app”开关 → set_all
  ├─ 白名单管理 UI → set_wl
  ├─ 修正 raw 摘要文案
  ├─ 自动刷新 UID / 工作资料 / 重装
  └─ 分层诊断 + KALLSYMS_ALL 状态

qc-hide 0.3.1（KPM）
  ├─ maps/smaps
  ├─ /proc/net/unix
  ├─ vfs_getxattr
  ├─ 日志/符号/ctl 清理
  └─ 补全状态计数

后续
  ├─ PackageManager（Zygisk/binder）
  ├─ uname/props（SUSFS）
  └─ 评估 mount namespace
```

**一句话验收**：4.19 + `CONFIG_KALLSYMS_ALL=y` 下，状态层全为 1，`/proc/self/mounts` 和 `/proc/self/fd` readlink 被过滤，UI 能直接开 `set_all` 和配白名单，dmesg/kallsyms 看不到 qc-hide 自身痕迹。

---

## 9. 再加强：0.4.0 方向（在 0.3.1 之后）

前面 0.3.1 的方案是补检测面；这一节是更上一层：补**路径入口、策略持久化、返回语义和跨层伪装**。

### 9.1 统一 pathname 入口：hook `filename_lookup` / `user_path_at`

qc-hide 0.3.0 的 `do_filp_open` + `vfs_getattr` 覆盖了 open/stat，但有些路径类 syscall 不走这两条路：

```text
chdir / fchdir → getcwd 泄漏路径
inotify_add_watch / fanotify_mark
truncate / chmod / chown / utimes / chroot
open_tree / name_to_handle_at（较新内核）
```

推荐挂 **`filename_lookup`**（4.19 上 `user_path_at` 最终走它；它不走 `do_filp_open`，不会递归）：

```text
current_uid 命中 → 解析 path → path_is_sensitive → 返回 -ENOENT
```

现有 `do_filp_open` 和 `vfs_getattr` 保留，继续处理 fd、`AT_EMPTY_PATH`、O_PATH 这些不走 filename_lookup 的情况。这一层比再加一个独立 syscall 更值。

注意：

- 必须先判断 `current_uid`，避免影响 root/系统。
- 处理 atomic/RCU 上下文，不能睡眠时不要调 `d_path`。
- 与 SUSFS/KSU 的 hook 链顺序要测。

### 9.2 策略持久化 + 开机自动生效（运营层最大缺口）

qc-hide 0.3.0 的提示是：

```text
no target UID supplied; hooks installed, waiting for ctl (set_uids/set_all)
```

这意味着：**重启后 KPM 内存清空，UID/白名单不会自动恢复**。如果管理器没有随开机启动，或者检测器比管理器先跑，隐藏就是空的。

建议加一个 KernelSU 模块 `service.sh` / `post-fs-data.sh`（root）或 init service：

1. 读取 root-only 的 `/data/adb/qc-hide/policy.conf`（0600）
2. 等 `qc-kpmctl` 可用后执行 `set_all` / `set_wl`
3. 自动把 manager UID 加进白名单
4. 失败重试，最长 10–30 秒

管理器每次改策略时同步写 `policy.conf`；app 安装/卸载/重装 UID 变化时更新。执行时机要在用户 app 启动之前（`late_start service` 足够早）。

### 9.3 `set_all` 的自我白名单

`mode=all>=10000` 会把 manager（`com.qingcheng.mask`，UID ≥ 10000）也隐藏，管理器自己访问 `/data/adb` 会失败。

- manager 调 `set_all` 时必须自动把自身 UID 放进 `set_wl`
- 白名单 UI 里显示“管理器（自动）”，不可删除
- 32 个白名单上限偏紧，建议扩到 64，或至少保证 manager + 常用 root 工具够用
- UID 0/1000/2000 不被 all 模式隐藏，不要误伤

### 9.4 proc/sysfs 内容拟真，不要一律 ENOENT

对 stock 上本来就不存在的路径（`/data/adb`、`/data/adb/ksu`、`/system/bin/su`）返回 ENOENT 是自然的。

但对 stock 上存在且可读的 proc/sysfs 文件，直接 ENOENT 反而制造了新的 errno 特征。应该过滤内容或返回拟真内容：

```text
/proc/modules     过滤 kernelsu/kpatch/susfs/qc 行
/proc/kallsyms    过滤 qc_/kpatch/ksu/susfs 符号
/proc/version     返回原始/拟真字符串
/proc/cmdline     过滤 verifiedbootstate/flash.locked/kpatch 等 token
/proc/config.gz   对 target UID 隐藏或返回空（很多设备没有，ENOENT 可接受）
/sys/module/kernelsu、/sys/fs/selinux   隐藏或拟真
```

原则：**只在“正常设备也不存在”的路径用 ENOENT；proc 用 content filter。**

### 9.5 更多 proc 面

- `show_map_vma` + `show_smap` → maps/smaps
- `show_smaps_rollup`（有路径时可选）
- `show_numa_map`（若 `CONFIG_NUMA`）
- `show_vfsstat` → mountstats
- `/proc/self/map_files` readlink（需要 CAP_SYS_ADMIN 时顺手覆盖）
- `/proc/net/unix`、可选 `/proc/net/netlink`
- `/proc/<pid>/cmdline`、`comm` 过滤 root 进程名（或 `hidepid=2`）
- `/sys/module/*` 遍历

### 9.6 Zygisk / SUSFS 层

KPM 之外最大的检测面：

- PackageManager：`getInstalledPackages` / `getPackageInfo` / `queryIntentActivities` 隐藏 manager、LSPosed、Zygisk 模块、root app
- ActivityManager：`getRunningAppProcesses` / `getRunningServices` / `getRunningTasks` 隐藏 `ksud`、`magiskd`
- `Build.TAGS` / `Build.TYPE` / SystemProperties：`ro.debuggable`、`ro.secure`、`verifiedbootstate`、`flash.locked`、`test-keys`
- `Settings.Global.ADB_ENABLED` / `DEVELOPMENT_SETTINGS_ENABLED`
- SUSFS：`spoof_uname`、`spoof_cmdline`、`hide_ksu_susfs_symbols`、`sus_kstat`、`open_redirect`

### 9.7 KPM 自身防护

- 去掉所有 `pr_info`（alive/ready/init event）
- `dmesg_restrict=1`
- 符号随机化 + 过滤 kallsyms 中 `qc_*` / `kpatch` / `ksu` / `susfs`
- KPM ctl 设备名、ioctl key、路径随机化
- 检查 KernelPatch 是否在 `/sys/module` 或 kallsyms 留名
- 与 SUSFS/KSU 共用同一函数时的 hook 链兼容性测试

### 9.8 可选：per-UID uname / 属性伪造

- hook `newuname` syscall 对 target UID 返回清理后的 release/version
- `/proc/version` 同步内容
- SUSFS 全局 spoof 更简单；per-UID KPM 版本复杂、收益有限，除非 4.19 内核没有 SUSFS

### 9.9 0.4.0 验收

- `chdir("/data/adb")`、`inotify_add_watch("/data/adb")` 失败
- 重启后不打开 manager，检测器仍被隐藏（boot service 生效）
- `set_all` 后 manager 仍能正常管理
- `/proc/modules`、`/proc/kallsyms`、`/proc/version` 不泄露 root 痕迹，且 errno 自然
- maps/smaps/unix/xattr 覆盖
- dmesg/kallsyms 无 qc 痕迹
