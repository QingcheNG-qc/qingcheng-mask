# QingcheNG / qc-hide 隐藏能力加强方案与报告

- 日期：2026-12-16
- 目标内核：Linux 4.19（Android 10/11 常见），兼顾 4.x–6.x
- 当前版本：QingcheNG v1.0.40 / qc-hide 0.2.0
- 对比对象：QingcheNG v1.0.38/39/40、SukiSU Nova v3.0.0

---

## 0. 结论摘要

1. **v1.0.40 的实际隐藏能力与 v1.0.39 完全相同**。唯一变化是管理器新增了 `CONFIG_KALLSYMS_ALL` 预检与 `WARN:path partial` 提示。qc-hide KPM、kpimg、ksud、全部 `.so` 哈希都没变。
2. qc-hide 0.2.0 已经把文件层补得比较完整：`stat/lstat/fstatat/statx`、`open/openat`、`access/faccessat`、`statfs`、`getdents64` 都有 per-UID 过滤。
3. **继续堆 VFS syscall hook 的边际收益已经很小**。下一阶段真正的短板是：
   - `/proc` 接口面：`mounts`、`fd` 的 readlink、`maps/smaps`、`net/unix`
   - UID 覆盖：最多 8 个，漏 isolated / 工作资料 / 改名检测器
   - 路径表：缺系统 `su` 和 `/data/local/tmp` 下的常见痕迹
   - 自身痕迹：日志、符号、ctl 设备
4. **如果只做三件事，优先级是：`show_vfsmnt` → `/proc/self/fd` readlink → UID 默认隐藏加白名单。**
5. 4.19 上 qc-hide 0.2.0 全开的前提是内核 **`CONFIG_KALLSYMS_ALL=y`**。没开时 `do_filp_open`、`do_faccessat`、`show_mountinfo` 这些 static 符号解析不到，会静默退化。

---

## 1. 当前状态

### 1.1 版本事实

| 版本 | qc-hide | 实质变化 |
|---|---|---|
| v1.0.38 | 0.1.0（20,208 B） | 包名/类名清理、原生库随机命名；KPM 为 `per-UID statx/getdents64/mountinfo view fusion (4.x)` |
| v1.0.39 | 0.2.0（29,376 B） | KPM 升级为 `per-UID path/stat/open/access view fusion (4.x-6.x)`，新增 getattr/open/access/statfs 四层 |
| v1.0.40 | 0.2.0（同哈希） | 只改 dex/manifest/baseline，新增 `CONFIG_KALLSYMS_ALL` 预检和 UI 提示；KPM 未动 |

v1.0.40 相比 v1.0.39 只变 5 项：`AndroidManifest.xml`、`baseline.prof`、`baseline.profm`、`classes.dex`、`classes2.dex`。`qc-hide.kpm`、`kpimg`、全部 `.so`、`main.jar` 哈希完全一致。

### 1.2 qc-hide 0.2.0 已有能力

- 按 UID 过滤，最多 8 个 UID。
- 路径表：`/data/adb`、`/data/adb/modules`、`/data/adb/ksu`、`/data/adb/ap`、`/data/adb/magisk`、`/data/adb/fp`、`/data/adb/kpm`、`/data/local/tmp/qc-fuse`。
- Hook 层：
  - `vfs_getattr` → stat/lstat/fstatat
  - `do_filp_open` → open/openat（含 O_PATH）
  - `do_faccessat` → access/faccessat
  - `vfs_statfs` → statfs/fstatfs
  - `statx`、`getdents64`、`compat_*`（沿用 0.1.0）
  - `show_mountinfo` → `/proc/self/mountinfo`，**仅 4.x**
- 状态计数：`statx/getdents/compat_*/mountinfo/filter_err/getattr/open/access/statfs`
- 安全机制：符号解析失败拒绝安装、安装失败整体回滚、KPM 嵌入回读校验、SHA-256 校验。

### 1.3 4.19 上的依赖

理想状态行：

```text
statx=1 getdents=1 compat_statx=1 compat_getdents=1 mountinfo=1
getattr=1 open=1 access=1 statfs=1
```

- `vfs_getattr`、`vfs_statfs` 通常是导出符号，不依赖 `KALLSYMS_ALL`。
- `do_filp_open`、`do_faccessat`、`show_mountinfo` 是 static 符号，需要 `CONFIG_KALLSYMS_ALL=y`。
- 没开时会出现 `WARN:path partial`，并表现为 `open=0/access=0/mountinfo=0`。

---

## 2. 检测面覆盖矩阵

| 检测面 | 现状 | 说明 |
|---|---|---|
| stat/lstat/fstatat | 已覆盖 | `vfs_getattr` |
| statx | 已覆盖 | 4.11+ |
| open/openat/O_PATH | 已覆盖 | `do_filp_open` |
| access/faccessat | 已覆盖 | `do_faccessat` |
| statfs/fstatfs | 已覆盖 | `vfs_statfs` |
| getdents64 | 已覆盖 | 目录枚举过滤 |
| `/proc/self/mountinfo` | 部分覆盖 | 仅 4.x |
| `/proc/self/mounts` | **未覆盖** | 4.19 走 `show_vfsmnt`，qc-hide 没挂 |
| `/proc/<pid>/fd/N` readlink | **未覆盖** | open 挡住但路径仍可读出 |
| `/proc/self/maps` / `smaps` | **未覆盖** | Zygisk/LSPosed/KPM 的 so 会暴露 |
| `/proc/net/unix` | **未覆盖** | 不受 hidepid 影响 |
| SELinux xattr | **未覆盖** | `getxattr(..., "security.selinux")` |
| 系统 su 路径 | **未覆盖** | `/system/bin/su` 等不在路径表 |
| `/data/local/tmp` 痕迹 | 部分覆盖 | 只藏 `qc-fuse` |
| UID 覆盖 | 弱 | 最多 8 个，漏 isolated/工作资料/改名 |
| PackageManager | 未覆盖 | 内核 hook 管不了，需 Zygisk/binder |
| 进程 cmdline/comm/exe | 未覆盖 | 需 proc hook 或 SUSFS |
| uname / bootloader props | 未覆盖 | 需 SUSFS / resetprop |
| KPM 日志与符号 | 未覆盖 | dmesg / kallsyms 自身痕迹 |
| Play Integrity / KeyAttestation | 不覆盖 | 需 keybox/PIF，硬件 verdict 无法靠 hook |

---

## 3. 加强方案

### P0：下一版必须做（KPM 0.3.0）

#### 3.1 补 `/proc/self/mounts`

qc-hide 0.2.0 只 hook 了 `show_mountinfo`，所以 `/proc/self/mounts` 仍能看到模块挂载。4.19 里它走 **`show_vfsmnt`**。

- 新增 hook：`show_vfsmnt` → `/proc/self/mounts`
- 可选：`show_vfsstat` → `/proc/self/mountstats`
- 复用现有 `path_is_sensitive()` 过滤逻辑
- 状态行新增 `mounts=%d`
- 注意：`show_vfsmnt` 是 static 符号，需要 `KALLSYMS_ALL`
- 额外收益：`show_vfsmnt` 在 5.x/6.x 也存在，能部分弥补 5.x/6.x 上 mountinfo 缺失的问题

#### 3.2 补 `/proc/self/fd/N` 的 readlink

检测器可以先打开 fd，再用 readlink 读取目标路径，绕开 open 的状态。

- 新增 hook：`do_readlinkat` 和 `proc_pid_readlink`
- 解析 fd 指向的文件，用 `d_path` 得到真实路径
- 命中敏感路径返回 `-ENOENT`
- 兼容 `/proc/self/root`、`/proc/<pid>/fd/N`、`dirfd`、`AT_EMPTY_PATH`
- 状态行新增 `readlink=%d`

#### 3.3 UID 模型：默认隐藏 + 白名单

8 个 UID 太死，无法覆盖 isolated 进程、工作资料、多用户、改名检测器和重装后 UID 变化。

推荐模型：

```text
UID >= 10000 且不在白名单 → 隐藏
UID 0/1000/2000 + manager 自己 → 可见
白名单：文件管理器、Termux、ADB 工具等需要访问 /data/adb 的 app
```

实现选项：

- 首选：`qc_hide_all_apps` 开关 + 少量白名单 UID（8–16 个），不需要大数组
- 备用：把 8 扩到 64/256 个 UID
- manager 自动识别检测器/游戏保留，但只作为默认填充，不作为唯一来源
- app 安装/卸载/UID 变化时更新白名单

#### 3.4 路径表补充

新增：

```text
/system/bin/su
/system/xbin/su
/sbin/su
/su/bin/su
/debug_ramdisk/su
/data/local/tmp/ksud
/data/local/tmp/susfs
/data/local/tmp/qc-*
/dev/qc-*
```

匹配时必须做边界判断，例如 `/data/adb` 不能误伤 `/data/adbfoo`：

```c
path == p || (strncmp(path, p, len) == 0 && path[len] == '/')
```

`/data/adb` 本身已覆盖 `lspd`、`zygisksu`、模块目录等子路径，不需要逐项加。

---

### P1：补 proc 与自身痕迹

#### 3.5 `/proc/self/maps` / `smaps`

- Hook `show_map_vma`（`smaps` 还需看 `show_smap`）
- 检查 `vma->vm_file->f_path`，命中敏感路径则不输出该行
- 目的：藏 Zygisk、LSPosed、KPM 映射的 so

#### 3.6 `/proc/net/unix`

- Hook `unix_seq_show`
- 过滤路径含 `/data/adb`、socket 名含 `ksud`、`susfsd`、`magiskd`、`kpm` 的条目
- 注意：该接口不受 `hidepid` 影响，是独立检测面
- 实现需处理不同内核的 `struct unix_sock` 布局，风险较高；必要时可只对目标 UID 返回空

#### 3.7 `vfs_getxattr`

- 过滤敏感路径上的 `security.selinux` xattr
- 防止 `getxattr("/data/adb/...", "security.selinux")` 读到 `u:object_r:ksu_file:s0`
- `vfs_getxattr` 通常导出，不依赖 `KALLSYMS_ALL`

#### 3.8 自身痕迹清理

- 去掉 `qc-hide alive` / `qc-hide ready` 的 `pr_info`，改为默认关闭的 debug 开关
- 设置 `dmesg_restrict=1`
- KPM ctl 设备名、ioctl key、符号名随机化
- 开 `hide_ksu_susfs_symbols`
- 避免 `qc_*` 符号出现在 `/proc/kallsyms`

---

### P2：非文件面与更彻底方案

#### 3.9 PackageManager / binder

检测器调用 `getInstalledPackages()` 能看到 `com.qingcheng.mask`、LSPosed、Zygisk 模块。KPM 管不了这一层，需要：

- Zygisk 模块 hook binder
- 或 LSPosed 模块
- 或每次发布随机化包名（会影响更新和签名，不推荐作为唯一手段）

#### 3.10 进程与属性

- 进程 `cmdline/comm/exe`：`hidepid=2` 或 proc hook
- 属性：`ro.boot.verifiedbootstate`、`ro.boot.flash.locked`、`ro.debuggable`、`ro.secure` 用 resetprop
- `uname` / `cmdline` / bootconfig：SUSFS 的 `spoof_uname`、`spoof_cmdline_or_bootconfig`

#### 3.11 mount namespace（最彻底但最重）

对目标 app 的 zygote 子进程：

```text
unshare(CLONE_NEWNS)
把空 tmpfs bind 到 /data/adb、/data/local/tmp
exec
```

这样 `open/stat/getdents/mountinfo/maps` 全部自然消失，不依赖逐个 hook。代价：

- 实现复杂度高
- 只对经过 Zygisk 注入的进程有效
- mount namespace 差异本身可能被检测

#### 3.12 SUSFS 优先，qc-hide 兜底

4.19 内核如果带 SUSFS，优先开：

- `sus_path` → `/data/adb`、`/data/local/tmp/qc-fuse`、`/data/adb/kpm`
- `sus_mount` → 模块挂载
- `sus_kstat` → stat 层
- `open_redirect` → open 层
- `spoof_uname` / `spoof_cmdline_or_bootconfig` → 内核指纹
- `hide_ksu_susfs_symbols` → 符号

qc-hide 保留 per-UID 的 stat/open/access/mountinfo 作为补充。两者思路不同：SUSFS 是内核级、覆盖面广；qc-hide 是 per-UID、粒度细。

#### 3.13 Play Integrity

文件隐藏对 Play Integrity / KeyAttestation 无效。需要 keybox/PIF，且硬件级 verdict 不能靠 hook 解决。不要把它列入 KPM 目标。

---

## 4. KPM 实现要点

### 4.1 统一 hook 流程

```text
1. current_uid() 不在隐藏集合 → 原样返回
2. 用 d_path / 文件结构解析出规范绝对路径
3. path_is_sensitive() 做带边界的 prefix 匹配
4. open/access/stat → 返回 -ENOENT
   seq_file 输出 → 跳过该行
   xattr → 隐藏或返回 -ENODATA
```

UID 判断必须放在最前面，避免全局性能损耗。

### 4.2 符号与版本

- `show_vfsmnt`、`do_readlinkat`、`proc_pid_readlink`、`show_map_vma`、`unix_seq_show` 都是 static 符号，依赖 `CONFIG_KALLSYMS_ALL=y`
- 4.19 上 `do_filp_open`、`do_faccessat` 签名稳定；5.x/6.x 需要逐版本核对
- `show_mountinfo` 仅 4.x；`show_vfsmnt` 可跨版本
- 如果内核不能开 `KALLSYMS_ALL`，可考虑 LSM fallback：`security_file_open` / `security_inode_getattr` 覆盖 open/stat；access 缺 path，需 SUSFS 兜底

### 4.3 安全与稳定

- UID 集合更新用 RCU 或原子替换，避免 ctl0 修改时竞争
- `d_path` 在进程上下文可睡眠，但需处理 `PATH_MAX`、`(deleted)`、符号链接、`O_PATH`、`dirfd`
- 防止递归：`show_vfsmnt` 过滤中调用 `d_path` 不会再触发 `vfs_getattr`
- 保持现有“全部 hook 安装成功才启用，失败整体回滚”的策略
- 新 hook 失败时只降级对应层，不让整个 KPM 失效

---

## 5. 管理器侧改动

v1.0.40 已完成：

- `kptools -i kernel -f (check CONFIG_KALLSYMS / CONFIG_KALLSYMS_ALL / IKCONFIG)`
- 识别 `# CONFIG_KALLSYMS_ALL is not set`
- `WARN:path partial` 进入 UI

建议继续加：

1. 分层状态页：`getattr/open/access/statfs/mounts/readlink/maps/unix/xattr` 各自显示是否启用。
2. UID 白名单 UI：一键“隐藏所有 app”，并支持添加例外。
3. app 安装/卸载/UID 变化监听，自动刷新检测器目标列表。
4. 一键诊断导出：内核 config 关键项、qc-hide 状态行、dmesg 里 qc 相关日志、SUSFS 版本。
5. 静态 hook 不可用时，UI 明确建议 SUSFS 兜底，而不是让用户猜。

---

## 6. 验证方案

### 6.1 功能测试

逐项 native 测试：

```text
stat / lstat / fstatat / statx（含 AT_EMPTY_PATH）
open / openat / openat2 / O_PATH
access / faccessat / faccessat2
statfs / fstatfs
readlink / readlinkat
getdents64
getxattr / lgetxattr
```

### 6.2 路径绕过测试

```text
/data/adbfoo             → 不应误伤
/data/adb/../adb         → 应隐藏
/proc/self/root/data/adb → 应隐藏
/proc/self/fd/N → 敏感文件 → readlink 应失败
符号链接指向 /data/adb   → 应隐藏
dirfd + 相对路径         → 应隐藏
O_PATH fd + fstat        → 应隐藏
32 位 compat 调用        → 应覆盖
```

### 6.3 proc 面测试

```text
/proc/self/mountinfo
/proc/self/mounts
/proc/self/mountstats
/proc/self/fd/*
/proc/self/maps
/proc/self/smaps
/proc/net/unix
/proc/modules
/proc/kallsyms
/proc/<pid>/cmdline
dmesg | grep qc
```

### 6.4 环境与矩阵

- 4.19：`CONFIG_KALLSYMS_ALL=y` / 未开，各跑一遍
- 5.10、6.1：验证新增 4.x–6.x 层，`mountinfo` 预期跳过
- 32/64 位 app
- isolatedProcess、工作资料、多用户、重装导致 UID 变化
- 检测器/game 改名、未识别场景
- 白名单 app 仍能正常访问 `/data/adb`

### 6.5 验收标准

- 状态行目标层全部为 1
- 上述绕过测试全部返回 `-ENOENT` 或无输出
- dmesg 无 `qc-hide alive/ready` 日志
- `/proc/kallsyms` 无明显 `qc_*` 符号
- 开机、模块安装、OTA、卸载不回滚失败
- 目标 app 启动耗时无显著增加（UID 判断前置）

---

## 7. 与 SukiSU Nova v3.0.0 的对比

| 维度 | QingcheNG v1.0.40 | SukiSU Nova v3.0.0 |
|---|---|---|
| 4.19 文件隐藏 | qc-hide 0.2.0，per-UID VFS 过滤，强 | 无 qc-hide；依赖 SUSFS，无 SUSFS 时基本空转 |
| SUSFS UI | 有配置页，但 guard LKM 无 4.19 条目 | 更全：sus_path/sus_mount/sus_kstat/open_redirect/uname 等 |
| Zygisk | 有痕迹但较浅 | BuiltinZygisk / Nyazygisk，更深 |
| 伪装 | avc_spoof/selinux_hide/resetprop | 另有 VersionSpoof/CpuSpoof |
| KPM | 专用 qc-hide + 通用平台 | 通用 KPM 平台，无 qc-hide |
| 综合可玩性 | 较弱 | 更强 |
| 4.19 开箱隐藏 | 更强 | 较弱 |

做完 0.3.0 后，QingcheNG 在 `/proc` 面上的差距会明显缩小；但 uname、boot props、PackageManager 仍需 SUSFS/Zygisk 补。

---

## 8. 风险与边界

1. **static hook 越多，跨内核版本越脆弱**。每个 hook 都要做版本/签名检查，失败时只降级该层。
2. **默认隐藏所有 app 可能影响正常 root 应用**，必须配白名单。
3. **符号隐藏不能只靠 qc-hide**，KernelPatch/SUSFS 的符号也要处理。
4. **静态证据不能证明过检测**，必须在同机型、同内核、同模块组合实测。
5. **Play Integrity 不在本方案范围内**。
6. KPM 源码目前不在 `qc-resukisu` 仓库里，只有二进制资产；要落地 0.3.0 需要 qc-hide 的源码与构建链。

---

## 9. 推荐路线

```text
v1.0.40（现状）
  └─ 诊断/预检已补
v1.0.41 / KPM 0.3.0（P0）
  ├─ show_vfsmnt
  ├─ /proc/self/fd readlink
  ├─ UID 默认隐藏 + 白名单
  └─ 系统 su / tmp 路径
v1.0.42 / KPM 0.3.1（P1）
  ├─ maps/smaps
  ├─ /proc/net/unix
  ├─ vfs_getxattr
  └─ 日志/符号/ctl 清理
后续（P2）
  ├─ Zygisk 处理 PackageManager
  ├─ SUSFS 处理 uname/props
  └─ 评估 mount namespace 方案
```

**验收标准一句话**：4.19 + `CONFIG_KALLSYMS_ALL=y` 下，状态行目标层全为 1，常见绕过测试全部失败，且 dmesg/kallsyms 看不到 qc-hide 自身痕迹。
