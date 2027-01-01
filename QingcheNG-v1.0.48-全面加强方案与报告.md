# QingcheNG v1.0.48 全面加强方案与报告

> 文档日期：2027-01-01  
> 适用基线：QingcheNG `v1.0.48`（versionCode `10048`），qc-hide KPM `0.4.0`  
> 目标内核：Android 4.19（重点），同时兼顾 4.x / 5.x / 6.x 的演进  
> 文档性质：基于当前源码仓库、APK 二进制字符串与既有静态报告的加强设计，不替代真机验证  
> 目标产物：qc-hide `0.5.0` / QingcheNG `v1.0.49` 的 P0 加强，以及后续 `0.6.0` / `0.7.0` 路线  
> 补充对照：第 12 节基于 SukiSU Nova v3.0.0 源码（`SukiSU-Nova-3.0.0.zip`）整理，只保留可移植到 v1.0.48 的加强项

---

## 目录

- [0. 结论摘要](#0-结论摘要)
- [1. 当前基线](#1-当前基线)
- [2. 检测面与覆盖缺口](#2-检测面与覆盖缺口)
- [3. 加强目标与验收指标](#3-加强目标与验收指标)
- [4. P0：qc-hide 0.5.0](#4-p0qc-hide-050)
- [5. P1：proc/sysfs 拟真与内核指纹](#5-p1procsysfs-拟真与内核指纹)
- [6. P2：Zygisk/Java 层与 SUSFS 协同](#6-p2zygiskjava-层与-susfs-协同)
- [7. 管理器、开机策略与发布工程](#7-管理器开机策略与发布工程)
- [8. 验证与验收](#8-验证与验收)
- [9. 与竞品关系](#9-与竞品关系)
- [10. 推荐迭代顺序](#10-推荐迭代顺序)
- [11. 风险与边界](#11-风险与边界)
- [12. SukiSU Nova 3.0.0 源码对照与可移植加强项](#12-sukisu-nova-300-源码对照与可移植加强项)
- [附录 A：当前 qc-hide 0.4.0 能力清单](#附录-a当前-qc-hide-040-能力清单)
- [附录 B：关键文件与哈希](#附录-b关键文件与哈希)

---

## 0. 结论摘要

### 0.1 一句话判断

**v1.0.48 在 4.19 原厂内核上的文件隐藏已经是第一梯队；下一步的重点不是继续堆 `stat/open` 钩子，而是补 `maps/smaps`、`/proc/net/unix`、`/proc/<pid>/cmdline|comm`、统一路径入口 `filename_lookup`，以及清理 KPM 自身痕迹。**

### 0.2 当前已经做强的部分

- qc-hide 已从早期的按 UID 过滤 `statx/getdents64/mountinfo`，扩展到覆盖：
  - 路径与属性：`statx`、`getdents64`（及 32 位 compat）、`vfs_getattr`、`do_filp_open`、`do_faccessat`、`vfs_statfs`；
  - 挂载视图：`show_mountinfo`（4.x）、`show_vfsmnt`、`show_vfsstat`；
  - 链接与扩展属性：`do_readlinkat`、`vfs_getxattr`（`security.selinux`）、`seq_path`；
  - 策略：64 个 UID、全量模式 `all>=10000`、32 个白名单、`set_uids/set_all/set_wl`、状态中的 `wl_uids=`。
- 管理器侧已补上：
  - 自动读取 `status` 中的远端白名单；
  - 全量模式先 `set_wl` 再 `set_all`，失败不翻转 UI 状态；
  - 全量模式白名单第一项固定为管理器自身 UID，并按 32 上限截断；
  - 开机策略 `/data/adb/qingcheng/policy.conf` + `service.sh`；
  - `service.sh` 已改为：30 秒探活、缺失文件直接报错退出、`set_wl` 先于 `set_all`、失败 `exit 1`、纯 POSIX shell 合并白名单、设置 `dmesg_restrict` / `kptr_restrict`。
- 4.x LegacyPatch 路线在 v1.0.48 补齐了关键拼图：
  - 新增 `assets/patch/qcapd`，并校验 SHA-256 后安装到 `/data/adb/qingcheng/qcapd`；
  - `kpimg` 将授权的 `su` 请求重定向到该 `qcapd`；
  - `removeBootPolicy` 现在只移除开机策略相关文件和模块目录，保留 `qcapd`；
  - `libqcsud.so` 换为 KernelPatch userspace CLI，用于 4.x 设备上的 root shell。

### 0.3 仍然最大的缺口

按优先级从高到低：

1. **`/proc/<pid>/maps`、`smaps`、`smaps_rollup`、`map_files`** 仍会暴露注入库、root 守护进程或映射文件路径；当前 `seq_path` 钩子不覆盖 `show_map_vma` 使用的 `seq_file_path` 路径。
2. **`/proc/<pid>/cmdline`、`comm`、`exe`、`stat`/`status` 与进程列表** 仍可看到 `ksud`、`susfsd`、`qcapd`、`qcsud`、`magiskd` 等 root 守护进程。
3. **`/proc/net/unix`** 未过滤，root 守护进程的 Unix socket 路径会暴露。`/proc/net/netlink`、`/proc/net/packet` 同理。
4. **统一路径入口仍缺 `filename_lookup`**：`chdir`/`getcwd`、`inotify_add_watch`、`fanotify_mark`、`truncate`/`chmod`/`chown`/`utimes` 等未经过 `do_filp_open` 的路径操作仍有泄漏面；`openat` 的相对路径、`dirfd`、`..`、`/proc/self/root` 必须按解析后的 `struct path` 判定，而不是只匹配原始字符串。
5. **KPM 自身痕迹未清理**：二进制中仍有 `qc_debug`、`debug on/off`、`debug=1`、`qc-hide: init event...`、`qc-hide: ready...`、`WARN:...` 以及 `qc_*` 符号；`/proc/kallsyms`、`/proc/modules`、`/sys/module/*`、`/proc/devices` 的可见性需要系统处理。
6. **路径表补漏**：qcsud 默认 su 路径是 `/system/bin/kp`，当前 qc-hide 敏感路径表只列了常见 `su` 路径，建议补 `/system/bin/kp`（以及按需补 `/data/local/tmp/ksu`、`/system/bin/kp` 等）。
7. **xattr 只处理了 `security.selinux`**；`security.capability`、`trusted.*` 等其他扩展属性尚未验证。
8. **`show_mountinfo` 仍只支持 4.x**；5.x/6.x 上 `mountinfo` 可能退化，需要版本适配。
9. **内核指纹与 sysfs/proc 内容**：`uname`、`/proc/version`、`/proc/cmdline`、`/proc/config.gz`、`/proc/kallsyms` 未由 qc-hide 处理；如果内核有完整 SUSFS，可由 SUSFS 补齐，否则仍有指纹面。
10. **用户态隐藏未内置**：PackageManager / ActivityManager / SystemProperties / Settings 的检测，需要 Zygisk 模块或 Java hook；qc-hide 只覆盖内核文件视图。
11. **开机策略应用时机与系统副作用**：`late_start service` 阶段才应用策略，若检测器或常驻应用更早启动，存在时间窗；`service.sh` 设置的 `dmesg_restrict`/`kptr_restrict` 是系统级设置，卸载模块后不会自动恢复（当前脚本注释已说明），需要 UI 明示或提供恢复。
12. **管理器自检 UI 仍缺**：没有把 `maps/unix/pid` 逐项是否覆盖、`KALLSYMS_ALL` 是否满足、SUSFS 是否可用、qcapd 是否存在、开机策略最后执行结果做成一个诊断面板。

### 0.4 推荐路线

| 阶段 | 版本 | 核心内容 | 目标 |
|---|---|---|---|
| **P0** | qc-hide 0.5.0 / QingcheNG v1.0.49 | `maps/smaps/map_files`、`unix_seq_show`、`proc` 进程面、`filename_lookup` 统一入口、路径补漏、KPM 自清理、管理端自检面板 | 补齐最容易被检测器直接读到的泄漏面 |
| **P1** | qc-hide 0.6.0 / v1.0.50 | proc/sysfs 内容拟真、`uname`/`/proc/version`/`cmdline`、完整 xattr、5.x/6.x `mountinfo`、SUSFS 协同策略 | 从“藏文件”升级为“藏指纹” |
| **P2** | v1.1.x | Zygisk/Java 层（PackageManager/ActivityManager/Properties/Settings）、可选 mount namespace 隔离 | 覆盖检测器的应用层与用户态面 |
| **持续** | 所有版本 | 真机验证、发布签名、回滚与兼容矩阵 | 不引入 bootloop，不虚报“已隐藏” |

### 0.5 预期验收结果（4.19 + `CONFIG_KALLSYMS_ALL=y`）

qc-hide 0.5.0 全开时，`status` 中所有已实现 hook 的计数应为 1，并新增 `maps=%d`、`unix=%d`、`pid=%d`（名称可按实现调整）。测试 App 在目标 UID 下应当：

- 无法看到敏感路径、敏感挂载、敏感 socket、敏感进程与敏感映射；
- `/data/adb`、`/data/local/tmp/qc-*`、系统 `su`、`/system/bin/kp`、`/dev/qc-*` 相关的 `stat/open/access/readlink/statfs` 均不可见；
- 普通系统路径（如 `/system/bin/sh`、普通 `/data/local/tmp` 文件）不受影响；
- 不会出现 `WARN:path partial`，且管理器自身保持可见、可管理。

---

## 1. 当前基线

### 1.1 版本与关键资产

| 项 | v1.0.48 现状 |
|---|---|
| 版本 | `KSU_VERSION_NAME=v1.0.48`，`KSU_VERSION_CODE=10048`（`manager/gradle.properties`） |
| 包名 | `com.qingcheng.mask` |
| 通用包 | 18,895,086 B，SHA-256 `98D294881372901408A64CC85B98CBB0A7AFF4F7DF32F77013503532F9F3BD5F` |
| qc-hide KPM | 48,816 B，SHA-256 `0350224C2673BCB8B6C4297DC825B79EBBA3A67012C48821B76C88CE052FABD8`，`version=0.4.0` |
| KPM 描述 | `per-UID path/stat/open/access/mounts/readlink/xattr view fusion (4.x-6.x)` |
| qcapd | 9,992 B，SHA-256 `F6FCA202C21B5C2B6D365C747D1F3A02145F4DE5925F983212439162F68F5B07` |
| libqcsud.so | 41,256 B，SHA-256 `710AAF0C8D5F1E4128A359AEA620BB853CD33D2EA03F403AC7D22B49683122D8`（arm64-v8a） |
| kpimg | 与 v1.0.47 相同；当前 APK 中已含 `qcapd`、`qingcheng`、`/data/adb/apd`、`/system/bin/kp` 字符串 |
| 开机脚本 | `manager/app/src/main/assets/boot/service.sh`，86 行 |
| 管理器核心文件 | `KpmControlScreen.kt`、`KpmControlRepository.kt`、`LegacyPatchRepository.kt`、`KsuCli.kt` |

### 1.2 qc-hide 0.4.0 能力清单

#### 1.2.1 Hook 面

| 面 | Hook/符号 | 覆盖的系统调用或输出 | 4.19 依赖/备注 |
|---|---|---|---|
| 目录枚举 | `getdents64` / compat | `readdir`、`ls`、目录遍历 | 已有 |
| 状态 | `statx` / compat | `statx()` | 内核 < 4.11 自动跳过 |
| 状态 | `vfs_getattr` | `stat/lstat/fstatat/statx` 的共同路径 | 通常是导出符号 |
| 打开 | `do_filp_open` | `open/openat`、`O_PATH` | 静态符号，需 `KALLSYMS_ALL` |
| 权限 | `do_faccessat` | `access/faccessat` | 静态符号，需 `KALLSYMS_ALL` |
| 文件系统状态 | `vfs_statfs` | `statfs/fstatfs` | 通常是导出符号 |
| 读链接 | `do_readlinkat` | `readlink/readlinkat`、`/proc/self/fd/N`、`/proc/<pid>/exe` 等 | 静态符号，需 `KALLSYMS_ALL`；`/proc/<pid>/exe` 需单独实测 |
| 扩展属性 | `vfs_getxattr` | `getxattr/listxattr` 中的 `security.selinux` | 需 `security.selinux` 字符串匹配；建议扩展 |
| 挂载信息 | `show_mountinfo` | `/proc/self/mountinfo` 等 | 仅 4.x；需 `KALLSYMS_ALL` |
| 挂载信息 | `show_vfsmnt` | `/proc/self/mounts` 等 | 需 `KALLSYMS_ALL` |
| 挂载信息 | `show_vfsstat` | `/proc/self/mountstats` 等 | 需 `KALLSYMS_ALL` |
| 路径输出 | `seq_path` | 走 `seq_path()` 的 proc/seq_file 输出 | 不覆盖走 `seq_file_path()` 的 maps |
| 路径辅助 | `d_path`、`dentry_path_raw` | 解析敏感的 `struct path` | `dentry_path_raw` 作为稳健 fallback |

> 注：以上 hook 的符号名、是否 static、以及 `KALLSYMS_ALL` 依赖来自当前 KPM 二进制字符串与 4.19 常见 ABI；不同厂商 4.19 内核可能对静态函数有裁剪或内联，必须以 `status` 输出和真机测试为准。

#### 1.2.2 UID 与策略模型

- `set_uids <list>`：最多 64 个 UID，逗号/空格分隔；超出会截断并给出 `WARN:max 64 uids, extras ignored`。
- `set_all`：全量模式 `mode=all>=10000`，对所有普通 App UID（UID ≥ 10000）生效；root / system / manager 通过白名单保持可见。
- `set_wl <list>`：最多 32 个白名单 UID，超出 `WARN:max 32 wl, extras ignored`。
- 状态字段（qc-hide 0.4.0）：
  ```
  enabled=%d mode=%s uids=%d wl=%d wl_uids=%s overflow=%d filter_err=%d debug=%d
  statx=%d getdents=%d compat_statx=%d compat_getdents=%d mountinfo=%d mounts=%d
  vfsstat=%d getattr=%d open=%d access=%d statfs=%d readlink=%d xattr=%d seqpath=%d
  avc=off(external) path=%s%s%s%s
  ```
- 当前控制命令：`hello/list/load/unload/ctl0/status/set_uids/set_all/set_wl`；`qc_debug` 仍存在于 KPM 字符串中，但管理器 UI 未暴露 debug 开关。
- 错误/诊断字符串：`err:invalid uid list (unchanged)`、`err:invalid wl uid list (unchanged)`、`WARN:path partial`、`WARN:filter fail`、`qc-hide: no target UID supplied; hooks installed, waiting for ctl (set_uids/set_all)` 等。

#### 1.2.3 当前敏感路径表

基于 0.4.0 二进制字符串：

- `/data/adb`（覆盖其下 `/data/adb/ksu`、`/data/adb/modules`、`/data/adb/kpm`、`/data/adb/qingcheng`、`/data/adb/susfs` 等）
- `/data/local/tmp/qc-fuse`
- `/data/local/tmp/qc-`
- `/data/local/tmp/ksud`
- `/data/local/tmp/susfs`
- `/data/local/tmp/apd`
- `/data/local/tmp/magisk`
- `/data/local/tmp/su`
- `/dev/qc-`
- `/system/bin/su`
- `/system/xbin/su`
- `/sbin/su`
- `/su/bin/su`
- `/debug_ramdisk/su`
- `/vendor/bin/su`
- `/apex/com.android.runtime/bin/su`

**缺口**：未包含 `/system/bin/kp`（KernelPatch/qcsud 默认 su 路径）；未包含 `/data/local/tmp/ksu`；如果 KernelPatch 实际部署还会产生 `/system/bin/kpatch`、`/data/adb/kpatch`（后者被 `/data/adb` 覆盖）等路径，需要按实际部署补全。

### 1.3 管理器与开机链路现状

- `KpmControlScreen.kt`（当前源码已核对）：
  - 第 56 行 raw 子命令白名单：`hello/list/load/unload/ctl0/status/set_uids/set_all/set_wl`；
  - 第 195–197 行 `LaunchedEffect(available)` 进入页面自动执行 `status`；
  - `remoteWlLoaded` 标记远端白名单是否已成功读取；未读取前禁止开启全量模式；
  - 开启全量：`managerUid` 第一、去重、`take(32)`；先 `set_wl`，失败不执行 `set_all`；`set_all` 失败保持 `allMode=false`；
  - 关闭全量：先确认 `uidsInput` 非空；`set_uids` 失败时保持 `allMode=true`；
  - 全量模式应用白名单：强制合并 manager UID；清空白名单只保留 manager UID；非全量模式才发送空 `set_wl `；
  - 写入开机策略时 `installBootPolicy` 在 `all` 模式会把 manager UID 插入并保持在 32 个名额内；
  - `removeBootPolicy` 现在只删除 `qingcheng-kpm` 模块目录与 `qc-kpmctl/superkey/policy.conf`，保留 `qcapd`。
- `service.sh`（86 行）：
  - 设置 `dmesg_restrict=1`、`kptr_restrict=1`（仅在可写时）；
  - 解析 `mode/uids/wl`；
  - 30 次 `hello` 探活，每次 sleep 1 秒；
  - `MANAGER_UID=$(stat -c %u /data/data/com.qingcheng.mask 2>/dev/null)`；
  - POSIX shell `merge_wl`：manager UID 第一、去重、最多 32；
  - `all` 模式：要求 manager UID 可解析，先 `set_wl` 再 `set_all`，任一步失败 `exit 1`；
  - `list` 模式：要求 `UIDS` 非空，`set_uids` 失败 `exit 1`；
  - 成功后才记录 `policy applied ...`。
- `LegacyPatchRepository.kt`：
  - 读取 `assets/patch/qc-hide.kpm` 并校验 `KPM_SHA256`；
  - 读取 `assets/patch/qcapd` 并校验 `QCAPD_SHA256`；
  - 将 `qcapd` 安装到 `/data/adb/qingcheng/qcapd`，`0755`，并用 `cmp -s` 回读确认，失败终止刷入；
  - 注释明确：`kpimg` 将授权 su 请求重定向到 `/data/adb/qingcheng/qcapd`，所以必须在刷入 patch boot 前安装。
- `KsuCli.kt`：
  - `qcsud` 为 arm64 提供 KernelPatch userspace CLI，legacy 设备优先走 `[qcsud, legacySuperkey, "su"]`，与 `mzqk` debug su 等形成回退链。

### 1.4 从 v1.0.45 到 v1.0.48 的隐藏能力演进

| 版本 | 隐藏相关变化 |
|---|---|
| v1.0.45 | qc-hide 0.3.3（约 43,152 B）；管理器修复全量/白名单顺序、自动 status、失败保护、开机策略 |
| v1.0.47 | qc-hide 增至 48,816 B（仍标 0.4.0）：新增 `seq_path` 钩子、`seqpath=%d`、`wl_uids=` 状态；KPM 内部版本仍称 0.4.0；该版本 APK 未带 `qcapd` |
| v1.0.48 | 隐藏核心（qc-hide 0.4.0、kpimg、service.sh）不变；补齐 4.x LegacyPatch 的 `qcapd` 资产与安装校验，`libqcsud.so` 换为 KernelPatch CLI，`removeBootPolicy` 保留 `qcapd` |

**判断**：v1.0.48 是**功能/链路修复版**，不是新一轮隐藏能力升级；目前对外隐藏上限仍是 qc-hide 0.4.0。

### 1.5 仍存在的代码/工程侧风险

1. **KPM 版本号与实际变更不一致**：v1.0.47 新增了 `seq_path` 与 `wl_uids`，但版本字符串仍为 `0.4.0`；后续发布建议严格递增（0.5.0、0.6.0），避免 `status`/日志/管理器判断混淆。
2. **调试/日志面残留**：`qc_debug`、`debug on/off`、`debug=1`、`init event`、`ready` 等仍在二进制中，管理器没有 debug 开关；无法确认发布版是否默认关闭输出，需要在 KPM 源码里清理。
3. **`set_all` 自动加入调用者 UID 的边界**：KPM 0.3.3+ 的 `set_all` 会自动把调用者 UID 加入白名单。通过 root shell 调用 `qc-kpmctl` 时调用者是 UID 0；管理器依赖先 `set_wl` 把 manager UID 放第一。仍必须实测：**白名单已满 32 项时再 `set_all`，自动加入的 UID 0 是否会挤掉末尾或首位（manager）**。若会挤掉 manager，应修改 KPM：已有 32 项时不再自动追加，或仅当调用者 UID 原本不在白名单且有空位时添加。
4. **系统级 sysctl 副作用**：`dmesg_restrict=1`、`kptr_restrict=1` 是系统全局设置，重启后保留到下次启动，且卸载模块不会恢复；应在管理器 UI 或文档中明确提示，最好在开机策略里记录原值并提供“恢复系统默认”按钮。
5. **开机应用窗口**：`service.sh` 在 KernelSU `late_start service` 阶段执行；若检测器或常驻应用在此前启动，qc-hide 仍处于“等待 ctl”状态，文件隐藏未生效。需要评估提前到 `post-fs-data` 阶段，或让管理器在开机广播后补应用，并实测冷启动竞态。
6. **KPM 源码不在当前仓库**：仓库内只有 `assets/patch/qc-hide.kpm` 二进制；任何 0.5.0 hook 改动都需要在 KPM 源仓库完成，并同步更新 `KPM_SHA256`、`build.ps1` 校验和多 ABI/asset 副本。
7. **发布签名/可复现构建**：此前已确认仓库内没有 release keystore，正式发版前需提供正式签名、执行 `assembleRelease` 并核对最终 APK 内的 KPM 哈希与版本。

---

## 2. 检测面与覆盖缺口

### 2.1 覆盖矩阵

| 检测面 | 典型读取方式 | 当前 v1.0.48 | 缺口/说明 | 建议归属 |
|---|---|---|---|---|
| 敏感路径 stat/lstat/fstatat/statx | `File.exists/stat/statx` | 覆盖（`vfs_getattr` + `statx`） | `KALLSYMS_ALL` 缺失时 `statx` 与 `vfs_getattr` 仍有，但相关路径层可能部分退化；需状态面板提示 | 0.5.0 自检 |
| 目录枚举 | `readdir/getdents64` | 覆盖 | 64 位/32 位 compat 均已 hook | 保持 |
| open/openat/O_PATH | `open/openat` | 覆盖（`do_filp_open`） | 相对路径/dirfd/`..`/magic link 必须靠解析后的 `struct path` 判定 | 0.5.0 单测 |
| access/faccessat | `access/faccessat` | 覆盖（`do_faccessat`） | 同上 | 保持 |
| statfs/fstatfs | `statfs` | 覆盖（`vfs_statfs`） | 验证对 `/data/adb`、`/data/local/tmp` 的返回值 | 保持 |
| readlink/readlinkat、`/proc/self/fd/N` | `readlink`、shell | 覆盖（`do_readlinkat`） | `/proc/<pid>/exe`、`/proc/<pid>/map_files` 需真机验证 | 0.5.0 |
| getxattr/listxattr | 读 SELinux label | 仅 `security.selinux`（`vfs_getxattr`） | 未覆盖其他 xattr；未确认 `listxattr` 是否过滤 | 0.6.0 |
| `/proc/self/mounts` | `show_vfsmnt` | 覆盖（需 `KALLSYMS_ALL`） | 兼容 `/proc/<pid>/mounts` 等 | 保持 |
| `/proc/self/mountinfo` | `show_mountinfo` | **仅 4.x** | 5.x/6.x 跳过；4.19 正常 | 0.6.0 |
| `/proc/self/mountstats` | `show_vfsstat` | 覆盖 | 验证输出不泄露敏感挂载 | 保持 |
| 通用 seq_path 输出 | `seq_path()` | 覆盖 | 不覆盖 `seq_file_path()` 的 maps | 0.5.0 maps |
| **maps/smaps/smaps_rollup/numa_maps** | `/proc/self/maps` 等 | **未覆盖** | 注入库/Zygisk/LSPosed/KPM 相关映射会暴露 | **P0** |
| **`/proc/<pid>/map_files`** | 目录 + readlink | 部分（readlink 路径过滤） | 需补目录枚举/readlink 双验证 | **P0** |
| **`/proc/net/unix`** | 读 socket 列表 | **未覆盖** | `ksud/susfsd/qcapd/qcsud/magiskd` socket 路径暴露 | **P0** |
| `/proc/net/netlink`、`tcp`、`packet` | 读内核 socket 表 | **未覆盖** | 可后续补 | P1 |
| **`/proc/<pid>/cmdline`、`comm`、`exe`、`status`** | 进程枚举 | **未覆盖**（`exe` readlink 可能部分被 `do_readlinkat` 覆盖） | root 守护进程名暴露；需按 PID 过滤 | **P0** |
| `uname`、`/proc/version`、`/proc/cmdline`、`/proc/config.gz` | 内核指纹 | **未覆盖** | 依赖 SUSFS 或后续 per-UID hook | P1 |
| `/proc/kallsyms`、`/proc/modules`、`/sys/module/*` | 内核符号/模块 | **未覆盖** | `qc_*`、`kpatch`、`kernelsu`、`susfs` 可能暴露 | **P0/P1** |
| `/proc/devices`、`/sys/class/misc` | 控制设备名 | **未覆盖** | 若存在 `/dev/qc-*` 字符设备会暴露 `qc-*` | P0 |
| PackageManager / ActivityManager | 应用列表/进程 | **未覆盖** | manager 包名、LSPosed、Zygisk 模块、root App | P2 |
| SystemProperties / Build / Settings | 属性与开发选项 | **未覆盖** | `ro.debuggable`、`ro.secure`、`verifiedbootstate`、ADB 开关 | P2 |
| 统一 pathname lookup | `chdir`、`inotify_add_watch` 等 | **未覆盖** | 需要 `filename_lookup` 层 | **P0** |

### 2.2 重点绕过模式（必须纳入 0.5.0 回归）

- 相对路径：`openat(dirfd, "ksu", ...)`、`stat("modules/..")`、带 `..` 和重复斜杠的路径。
- 符号链接与 magic link：`/proc/self/root/data/adb`、`/proc/1/root/data/adb`、`/proc/self/cwd`。
- `AT_EMPTY_PATH` / fd 路径：`fstatat(fd, "", ..., AT_EMPTY_PATH)`、`openat(fd, "", ...)`（按内核支持情况）。
- `O_PATH` 打开目录后通过 `openat` 二次打开；`open_by_handle_at`/`name_to_handle_at`（需要特权）。
- `inotify_add_watch` / `fanotify_mark` 检测敏感路径是否存在；`chdir` 后 `getcwd()` 泄漏。
- `readlink("/proc/self/fd/N")`、`map_files`、`/proc/self/fdinfo` 间接读路径。
- `statfs("/data/adb")` 或 `statfs("/data/local/tmp")` 因隐藏后目录是否存在产生不同 errno。
- 利用大小写/末尾斜杠/` (deleted)` 后缀绕过简单前缀匹配。
- 通过 `/proc/net/unix` 和进程列表交叉验证 root 守护进程。
- 通过 `/proc/self/maps` 查找模块、Zygisk、LSPosed 映射；通过 `/proc/self/status` 的 `TracerPid` 等检测调试。
- 直接读 `/proc/kallsyms`、`/proc/modules`、`/sys/module/kpatch` 等内核痕迹。

### 2.3 4.19 特有约束

- 静态函数（如 `do_filp_open`、`do_faccessat`、`show_mountinfo`、`show_vfsmnt`、`show_vfsstat`、`do_readlinkat`、`seq_path`）需要 `CONFIG_KALLSYMS_ALL=y` 才能稳定解析；未开启时 `qc-hide` 会显示 `WARN:path partial`，管理器必须显著提示并建议用 SUSFS 补。
- 4.19 没有 `openat2`（5.6+）和 `open_tree`（5.2+），但 `filename_lookup` 可覆盖 `chdir/inotify` 等更早的路径入口；为 5.x/6.x 兼容仍需保留 `openat2`/`open_tree` 测试。
- 4.19 的 `/proc/net/unix` 由 `unix_seq_show` 输出，socket 路径用 `seq_printf` 打印，不能依赖现有 `seq_path` hook。
- 4.19 的 `/proc/<pid>/maps` 由 `show_map_vma` 输出，路径走 `seq_file_path`，不能依赖现有 `seq_path` hook。
- 4.19 上 `show_mountinfo` 签名与 5.x/6.x 不同，当前 KPM 明确跳过非 4.x；不要把它误认为“全内核版本可用”。

---

## 3. 加强目标与验收指标

### 3.1 总目标

把 QingcheNG 从“擅长单点 syscall/VFS 过滤的隐藏面具”升级为 **4.19 上 4.x 内核级文件/proc 视图融合方案**：

- 对目标 UID：敏感路径、敏感挂载、敏感映射、敏感 socket、敏感 root 进程全部不可见；
- 对普通 App 与系统：不误伤、不引起崩溃、不降低稳定性；
- 对检测器：`stat/open/access/readlink/statfs/getdents/mountinfo/mounts/maps/smaps/unix/cmdline` 行为一致，errno 与“不存在”路径一致；
- 对管理器：可见、可管理、重启后自动恢复白名单、检测器先启动也尽量不漏；
- 对发布：版本/哈希/签名/回滚可追溯，不再依赖静默失败。

### 3.2 量化验收

1. **功能完整**：`status` 中 `statx=1 getdents=1 compat_statx=1 compat_getdents=1 mountinfo=1 mounts=1 vfsstat=1 getattr=1 open=1 access=1 statfs=1 readlink=1 xattr=1 seqpath=1`，以及 0.5.0 新增 `maps=1 unix=1 pid=1`（命名按实现）。
2. **零敏感命中**：测试 App 在目标 UID 下，对敏感路径/挂载/maps/unix/进程的 20+ 项探针全部返回隐藏/过滤结果；同时普通路径 10+ 项全部正常。
3. **无误伤**：系统服务、管理器自身、目标 UID 下的普通业务 App 在开关前后启动时间变化 < 5%、无崩溃、无 ANR、无文件权限错误。
4. **开机竞态通过**：重启后不打开管理器，检测器自动启动时，隐藏已生效（或差距被明确记录并解决）。
5. **KALLSYMS_ALL 降级可感知**：未开启时 UI 显示 `WARN:path partial` 与缺失 hook 列表，不让用户误以为已全开。
6. **卸载/移除可回滚**：`removeBootPolicy` 后不遗留策略文件，`qcapd` 保留（避免破坏 su），并清楚告知系统级 sysctl 是否恢复。

---

## 4. P0：qc-hide 0.5.0

> 以下为 KPM 本体设计。仓库内没有 KPM 源码，需要在 KPM 源工程实现后生成新 `qc-hide.kpm`，再同步到管理器资产与哈希校验。

### 4.1 maps / smaps / map_files

**目标**：目标 UID 读自己的 maps 或 `/proc/<pid>/maps` 时，不出现敏感路径（Zygisk/LSPosed/root 守护进程映射、`/data/adb`、`/data/local/tmp/qc-*` 等）。

**实现建议**：

- 4.19 hook 点（以实际内核符号为准）：
  - `show_map_vma`（`/proc/<pid>/maps`、`smaps` 的 VMA 行）
  - `show_smap`（`smaps` 的统计段）
  - `show_smaps_rollup`（`smaps_rollup`）
  - `show_numa_map`（`numa_maps`，按需）
  - `map_files` 目录枚举由 `getdents64` 路径过滤 + `do_readlinkat` 组合验证。
- 判定逻辑：读取 `vma->vm_file` 的 `struct path`，用 `dentry_path_raw/d_path` 解析；命中敏感前缀且 `current_uid` 在隐藏集合内，则整行过滤或只隐藏路径字段（建议整行跳过 VMA 行，避免残留地址/偏移特征；但 `smaps` 的 header/统计段需保持结构合法，避免解析器异常）。
- 对 `[anon:*]`、`[vdso]`、`[stack]` 等正常映射不处理。
- 若目标 UID 读的是别的进程 maps，只过滤敏感路径，不暴露“该 pid 存在”的差异。
- 需明确测试：maps 解析器（Android `Debug.getMapInfo`、`/proc/self/maps` 文本解析、`smaps_rollup` 内存统计）不会因过滤而崩溃。

**伪代码（示意）**：

```c
static bool qc_vma_path_hidden(struct vm_area_struct *vma)
{
    struct path *p;
    char *buf;
    if (!vma || !vma->vm_file) return false;
    p = &vma->vm_file->f_path;
    buf = qc_path_scratch();            /* per-cpu / safe context */
    if (!buf) return false;
    qc_dentry_path(p->dentry, p->mnt, buf, QC_PATH_MAX);
    return qc_path_is_sensitive(buf) && qc_uid_is_target(current_uid());
}
```

> 注意：`show_map_vma` 在 seq_file 输出上下文，可使用栈/临时缓冲；不要把长路径比较放到原子上下文或持锁路径中；若 KPM 框架支持 kretprobe/包装函数，优先在目标函数入口/出口过滤，避免破坏 seq_file 内部状态。

### 4.2 `/proc/net/unix` 与网络 proc

- Hook `unix_seq_show`（`net/unix/af_unix.c`，4.19 静态符号，需要 `KALLSYMS_ALL` 或 kprobe fallback）。
- 在目标 UID 下，跳过满足以下任一条件的 socket 行：
  - `u->addr->name->sun_path` 命中敏感路径/前缀（ksud、susfsd、qcapd、qcsud、magiskd、`/dev/qc-`、`/data/adb`、`/data/local/tmp/qc-`）；
  - 进程 `u->sk.sk_socket->file` 对应的 inode/进程名匹配 root 守护进程；
  - 或更简单稳妥：对目标 UID 隐藏所有由 UID 0 守护进程创建且路径非系统白名单的 socket（需避免误伤 logd、adbd 等系统服务）。
- 同步评估 `/proc/net/netlink`、`/proc/net/packet`、`/proc/net/tcp`、`/proc/net/tcp6`；至少保证 unix socket 不泄露。
- 测试：Android 应用通过 `LocalSocket`/解析 `/proc/net/unix` 查找 `magiskd`/`ksud`/`susfsd`/`qcapd`/`qcsud`。

### 4.3 进程面：cmdline / comm / exe / status

**目标**：目标 UID 枚举进程或读 `/proc/<pid>/...` 时，看不到已知 root 守护进程（`ksud`、`susfsd`、`qcapd`、`qcsud`、`magiskd`、`kpatch` 等）的名字与命令行。

**实现建议**：

- `/proc/<pid>/cmdline`：hook 4.19 的 `proc_pid_cmdline_read`（或等价函数），在目标 UID 下若目标 PID 的 `comm`/可执行文件命中黑名单，则返回空字符串（`\0`）或让 `read()` 返回 0，模拟“进程已退出/空 cmdline”；不要只改字符串内容造成长度不一致。
- `/proc/<pid>/comm`：hook `proc_task_name` / `proc_pid_comm_read`（按 4.19 实际符号实现）或通过 `proc_pid_status`/seq 过滤；被隐藏 PID 返回空/不可见。
- `/proc/<pid>/stat`、`status`：过滤 `Name:` 字段与命令行；同时过滤 `NSpid` 等？先保证 Name/Command。
- `/proc/<pid>/exe`：已有 `do_readlinkat` 路径过滤；需补测 `/proc/<pid>/exe` 实际返回路径是否被拦截，若走 proc 专用 `get_link` 则增加 `proc_pid_get_link`/路径过滤。
- `/proc` 目录枚举：目标 UID 的 `getdents64` 过滤特定 PID？仅在能准确识别 root 守护进程 PID 时做，避免大规模隐藏 `/proc/<pid>` 导致系统工具异常；更稳妥是“只隐藏黑名单进程”，并保持 PID 目录不在目标 UID 的 getdents 中出现或至少读内容为空。
- 黑名单可通过 `ctl0` 配置或内置字符串表；避免把 `/system/bin/kp`、`qcapd` 路径写死到用户态可见字符串；可对 `comm` 做哈希/前缀匹配。

**测试**：

- 目标 App 读 `/proc/self/cmdline`、`/proc/<own-pid>/comm` 正常；
- 读 root 守护进程 PID（用 root shell 获取后写入测试配置）时内容被隐藏；
- 遍历 `/proc/[0-9]+` 找不到黑名单进程名；
- 不误伤 `zygote`、`system_server`、普通 App 进程。

### 4.4 统一 pathname 入口：`filename_lookup`

**问题**：仅 hook `do_filp_open`/`vfs_getattr` 覆盖不了以下路径解析入口：

- `chdir`/`fchdir` + `getcwd` 泄漏；
- `inotify_add_watch`、`fanotify_mark` 探测敏感路径存在；
- `truncate`、`chmod`、`chown`、`utimes`、`chroot`；
- `name_to_handle_at`、`open_tree`（5.2+）、`mount` 相关查询；
- `openat` 相对路径、`dirfd`、`..`、`/proc/self/root` 最终都要经过统一 lookup。

**实现建议**：

- Hook 4.19 的 `filename_lookup`（位于 `fs/namei.c`，由 `user_path_at_empty` 等调用；需确认符号是否 static 及 `KALLSYMS_ALL` 可用性），或在 KPM 有 kprobe 能力时使用 kprobe fallback。
- 在函数入口/出口获取解析后的 `struct path`，对 `current_uid` 命中隐藏集合且 `dentry_path_raw/d_path` 命中敏感路径的调用返回 `-ENOENT`。
- **关键**：必须检查“解析后的路径”，不是 `struct filename` 的原始字符串；这样天然处理 `..`、`dirfd`、符号链接、magic link。
- 重入保护：`do_filp_open` 路径内部可能间接走 `filename_lookup`；为两个 hook 都设置 per-cpu/thread-local recursion guard，避免递归和重复过滤；也可以评估只保留统一入口 + 必要的 open 专用逻辑。
- `filename_lookup` 属于睡眠上下文（可能拿锁/路径解析），不要在里面做长时间分配、打印日志、睡眠；失败必须统一返回 `-ENOENT`（或与真实不存在路径一致）。
- 验证全矩阵：`chdir("/data/adb")` 失败；`inotify_add_watch("/data/adb")` 返回 `ENOENT`；`open_tree`/`name_to_handle_at`（如支持）失败；`statx`/常规路径不受影响。
- 可选：为 `inotify_add_watch` 增加专门测试；对 `getcwd` 在隐藏目录已 chdir 的情况下不应出现（统一入口已经阻止 chdir）。

### 4.5 路径表补全与规范化

- 新增：
  - `/system/bin/kp`（KernelPatch/qcsud 默认路径，**当前确认缺失**）
  - `/data/local/tmp/ksu`（如果存在）
  - `/system/bin/kpatch`（按实际部署）
  - 可选：`/data/adb/qingcheng`（已被 `/data/adb` 前缀覆盖，无需重复）
- 保持前缀语义：`/data/adb` 覆盖其下所有子路径；`/data/local/tmp/qc-` 覆盖 `qc-fuse`、`qc-kpmctl`、`qc-*`；`/dev/qc-` 覆盖控制设备。
- 规范化：对比前去除尾部 `/`、折叠重复 `/`；对 `d_path` 返回的 `" (deleted)"` 后缀做截断再匹配；对挂载根路径（mount namespace 中 bind mount 到其他位置）以实际挂载路径为准。
- 禁止在过滤时简单 `strstr` 整个路径（会把 `/data/adb_backup` 误判为 `/data/adb`）；应使用路径边界匹配（前缀后为 `/` 或结束）。
- 把敏感路径表集中成一个只读表，并支持 `qc-hide` 版本/策略变更时原子替换（RCU/序列计数），避免并发竞态。

### 4.6 xattr 与 SELinux 面补强

- 当前 `vfs_getxattr` 只处理 `security.selinux`；建议对敏感路径上的 `security.selinux` 返回 `-ENODATA` 或与“路径不存在”一致的语义（取决于当前策略），并检查 `listxattr` 是否返回 `security.selinux` 条目。
- 评估是否过滤 `security.capability`、`trusted.*`；注意 `security.selinux` 是 SELinux 上下文查询核心，过度过滤可能影响系统调用；先以目标 UID 命中敏感路径为条件。
- 测试：目标 App 读 `/data/adb` 的 xattr 不泄露；普通文件 xattr 正常。

### 4.7 KPM 自身痕迹清理（高优先，常被忽略）

当前二进制可见的残留：

- `qc_debug`、`debug on/off`、`debug=1`；`qc-hide: init event=%s args=%s`、`qc-hide: ready mode=...`、`WARN:...` 等日志字符串；
- `qc_*` 符号（`qc_uids`、`qc_wl_uids`、`qc_getattr_addr`、`qc_xattr_addr`、`qc_seqpath_addr`、`qc_dentry_path_raw` 等）；
- `/dev/qc-` 设备名前缀（被路径过滤覆盖，但仍可能通过 `/proc/devices`、`/sys/class/misc` 等暴露）。

**加固建议**：

1. **发布版关闭调试面**：移除或 `#ifdef QC_DEBUG` 隔离 `qc_debug` 命令与 `debug on/off`；默认 `debug=0`，不通过 pr_info/printk 输出 alive/ready/init event。
2. **符号去特征**：将 `qc_*` 全局符号改为无意义随机名或内联；或对 `/proc/kallsyms` 过滤所有 `qc_` 与关联符号。注意 kallsyms 里的符号名是隐藏层自己的指纹，只过滤路径不够。
3. **控制设备/IOCTL 随机化**：KPM 控制设备名（如 `/dev/qc-*`）、ioctl 命令号、可能暴露的 misc 设备名按构建随机化；同时过滤 `/proc/devices`、`/sys/class/misc`、`/sys/devices/virtual/misc` 中的对应项。
4. **内核日志**：确保默认不打印；`dmesg_restrict=1`、`kptr_restrict=1` 已由 `service.sh` 设置，但它是系统级设置，需在管理器中提示副作用（见第 7 节）。
5. **KPM 控制接口权限**：`/data/adb/qingcheng/superkey` 0600；`qc-kpmctl` 不把 key 写日志；raw 控制接口仅 root 可访问；确保启动脚本不 echo key。
6. **检查 `/proc/modules`、`/sys/module/*`、`/proc/kallsyms`、`/proc/devices`**：目标 App 读这些文件时看不到 `kpatch`、`kernelsu`、`susfs`、`qc-hide`、`qc_*` 字样（可结合 0.6.0 的 proc/sysfs 内容过滤）。

### 4.8 5.x/6.x `show_mountinfo` 适配（可放 P1）

- 当前 qc-hide 对 `mountinfo` 明确“4.x-only”，5.x/6.x 直接 skip；但 `show_vfsmnt`/`show_vfsstat` 仍工作。
- 由于描述宣称支持 4.x-6.x，建议在 0.6.0 做版本适配：
  - 按内核版本区分 `show_mountinfo` 签名与字段布局（5.x 后 mountinfo 字段扩展）；
  - 或改为 hook `seq_path`/`seq_file_path` + `show_vfsmnt` 的组合过滤挂载路径（注意别破坏 `/proc/self/mounts` 格式）；
  - 在 5.10/6.1 真机或 QEMU 上验证 `mountinfo/mounts/mountstats` 与 `findmnt` 输出正常。

---

## 5. P1：proc/sysfs 拟真与内核指纹

### 5.1 原则：按文件性质选择“隐藏”还是“拟真”

- **对 stock 上不存在的路径**（`/data/adb`、`/data/adb/ksu`、`/system/bin/su` 等）：返回 `ENOENT` 是正确的“不存在”。
- **对 stock 上本来存在且可读的文件**（`/proc/version`、`/proc/cmdline`、`/proc/kallsyms`、`/proc/modules`、`/proc/filesystems` 等）：不要一律返回 `ENOENT`，否则 errno 差异本身就是特征；应在保持文件可读的前提下过滤敏感行/字段，或返回拟真内容。
- 对 `/proc/config.gz`、`/sys/module/...` 等：目标 UID 下可隐藏敏感项或返回“未开启”的内容，但要与正常内核配置一致。

### 5.2 内核指纹

- **`uname`**：可 hook `newuname` 系统调用（按 UID 返回伪装 release/version/machine），同时同步 `/proc/version`、`/proc/sys/kernel/osrelease`、`/proc/sys/kernel/ostype`，避免 `uname(2)` 与 `/proc` 不一致。
- **`/proc/cmdline` / `/proc/bootconfig`**：过滤 `androidboot.verifiedbootstate`、`androidboot.flash.locked`、`androidboot.vbmeta.device_state`、KernelSU/SUSFS 相关 cmdline（若存在）。
- **`/proc/config.gz`**：目标 UID 读时隐藏 `CONFIG_KSU`、`CONFIG_KPM`、`CONFIG_SUSFS` 等敏感配置项（如 SUSFS 未开启则保持 stock 配置）；或者只对目标 UID 返回 `ENOENT`，但要确认普通 App 是否真的会读该文件。
- **`/proc/kallsyms`**：过滤 `qc_`、`kpatch`、`kpm`、`kernelsu`、`susfs` 相关符号行；同时注意 `kptr_restrict=1` 已使非 root 看到地址为全 0，但符号名仍可能泄露。
- **`/proc/modules` / `/sys/module/*`**：过滤 `kpatch`、`kernelsu`、`susfs` 模块及 `qc` 相关目录；检查 `/sys/module/kpatch`、`/sys/module/kernelsu` 是否存在。
- **全局 vs per-UID**：若内核有 SUSFS，优先用 SUSFS 的全局 `spoof_uname`/`spoof_cmdline`/`hide_ksu_susfs_symbols`；qc-hide 只补 SUSFS 未覆盖的 per-UID 细节，避免双重 hook 冲突。若无 SUSFS，qc-hide 必须自己实现。

### 5.3 其他 proc 细节

- `/proc/self/mountinfo`（4.x 已处理）、`/proc/self/mounts`、`/proc/self/mountstats`（已处理）——需测 `/proc/1/mounts`、`/proc/self/task/*/mountinfo` 等别名路径。
- `/proc/self/fdinfo/*`：部分 fdinfo 会打印文件路径/挂载 ID；按需过滤。
- `/proc/self/status`：`TracerPid`、`CapEff` 等是 root/调试特征；目标 UID 下可考虑统一为普通 App 值，但避免误伤。
- `/proc/self/cgroup`、`/proc/self/sched` 等一般不需要动。
- `/proc/sys/kernel/randomize_va_space` 等系统配置与 root 隐藏无关，不要过度伪装。

### 5.4 兼容性

- 所有 proc/sysfs 内容 hook 必须按 UID 判定，不能影响 root/shell/系统服务，否则会破坏系统工具。
- 目标 UID 第一次启动检测器时，文件读取可能发生在 App 进程内，`current_uid()` 是 App UID（含 work profile / isolatedProcess 99000+），用 >=10000 的全量模式可以覆盖。
- 5.x/6.x 的 proc 布局差异较大，需要版本适配表和 `CONFIG_KALLSYMS_ALL` 检查。

---

## 6. P2：Zygisk/Java 层与 SUSFS 协同

### 6.1 为什么内核 hook 不够

检测器不只看文件：

- **PackageManager**：`getInstalledPackages()` / `getPackageInfo()` / `queryIntentActivities()` 可发现 `com.qingcheng.mask`、LSPosed、Zygisk 模块管理 App、root App；
- **ActivityManager**：`getRunningAppProcesses()` / `getRunningTasks()` 可发现 `ksud`/`magiskd`/root 管理器进程；
- **SystemProperties / Build**：`ro.debuggable`、`ro.secure`、`ro.adb.secure`、`ro.boot.verifiedbootstate`、`ro.boot.flash.locked`、`ro.build.tags`、`ro.boot.vbmeta.device_state`；
- **Settings**：ADB 开关、开发者选项、未知来源安装等。

这些都在用户态，内核 VFS hook 覆盖不到，需要 Zygisk 模块或 Java hook（管理器自带或推荐模块），并在发布说明里明确“需要额外安装/启用”。

### 6.2 用户态隐藏建议

- 提供可选内置 Zygisk 模块（或与现有 Zygisk 模块联动）：
  - PackageManager 过滤：按包名/签名/Uid 隐藏 manager 自身、LSPosed、Zygisk 模块、已知 root 检测工具（可配置）；
  - ActivityManager 过滤：隐藏 root 守护进程/管理器相关进程名与任务；
  - SystemProperties/Build 过滤：对目标 App 的 Java 层查询返回伪装值；
  - Settings.Global/Secure 过滤：ADB/开发者选项。
- 与 qc-hide 共享同一份“目标 UID + 敏感包名”策略；避免用户装了两套系统各配一遍。
- 注意：**Play Integrity/KeyAttestation 硬件级 verdict 不能靠 hook 解决**；不要在 UI 宣称“过 Play Integrity”。能做的只是减少普通检测器获取 root/文件/包名痕迹的概率。

### 6.3 更强但更重的方案：mount namespace 隔离

- 对目标 App 的 zygote 子进程执行 `unshare(CLONE_NEWNS)`，把空 tmpfs/空目录 bind mount 覆盖 `/data/adb`、`/data/local/tmp/qc-*` 等，再 exec App。
- 优点：内核 VFS 层自然看不到文件，不依赖每个 syscall hook；检测器难以通过 open/stat 找到。
- 缺点：
  - 实现重，需 Zygote 注入/早期进程跟踪；
  - mount namespace 本身可被 `/proc/self/mountinfo` 差异发现（除非同时伪造）；
  - 对已经运行的 App、系统共享进程、isolatedProcess、多用户/工作资料需额外处理；
  - 可能破坏依赖 `/data/local/tmp` 的 App；
  - 只能作为高安全模式的 P3 选项，不建议替代 qc-hide 的默认实现。

### 6.4 与 SUSFS 共存/优先级

建议在管理器 UI 提供“隐藏层状态”：

| 内核能力 | 推荐策略 |
|---|---|
| 有完整 SUSFS | SUSFS 负责全局 maps/uname/cmdline/kallsyms/mount（配置 `sus_path/sus_mount/sus_kstat/sus_map/open_redirect/spoof_uname/spoof_cmdline/hide_ksu_susfs_symbols`），qc-hide 负责 per-UID 精确过滤和 SUSFS 缺项；避免同一函数双重 hook 冲突 |
| 无 SUSFS 或功能残缺 | qc-hide 必须独立覆盖 0.5.0/0.6.0 的能力；`status` 显示哪些 hook 缺失，并建议用户升级内核或安装 SUSFS |
| 5.x/6.x | 检查 SUSFS 版本；qc-hide 补 `show_mountinfo` 适配与 per-UID 覆盖；明确版本限制 |

- 管理器已有 SUSFS 配置页；0.5.0 建议把“qc-hide 自检结果”与 SUSFS 状态放在同一诊断页，避免用户误判。
- 在 hook 链上保留 `hook_unwrap_remove` 清理能力；SUSFS/KernelSU 也有自身 hook 时，需要真机验证链顺序及卸载后是否残留。

---

## 7. 管理器、开机策略与发布工程

### 7.1 `service.sh` 加强

当前 86 行脚本已经具备：文件缺失报错退出、`hello` 30 秒探活、失败退出、白名单合并、`set_wl` 先于 `set_all`。仍建议：

1. **提前应用策略**：评估在 `post-fs-data` 阶段同步执行策略（KPM 在 pre-kernel-init 已加载，`/data/adb/qingcheng` 此时可读）；或同时在 `service.sh` 与 `post-fs-data.sh` 调用同一脚本，先到先得，利用 `hello` 探活失败快速返回。避免检测器先于 `late_start service` 启动。
2. **多用户/重装 UID**：
   - `MANAGER_UID` 目前用 `stat -c %u /data/data/com.qingcheng.mask`，重装后该命令返回新 UID（设计正确）；
   - 建议增加 fallback：`/data/user/0/com.qingcheng.mask`；失败时记录明确错误；
   - 若 manager 未安装但策略为 all，是否继续 `set_all`（此时不存在 manager 被隐藏问题）需要在脚本语义里定义并测试。
3. **系统级 sysctl 回滚/提示**：
   - 当前设置的 `dmesg_restrict`/`kptr_restrict` 在模块卸载后仍保留到重启；
   - 建议在写入前把原值保存到 `/data/adb/qingcheng/sysctl.prev`，提供“恢复原值”按钮；至少 UI 弹窗明确说明影响。
   - 可选：增加 `perf_event_paranoid`、`kptr_restrict` 等，但每加一个都要提示。
4. **策略校验**：`policy.conf` 写入时做原子替换（写临时文件 + `chmod 0600` + `mv`），避免断电/崩溃产生半截文件；脚本解析时忽略空行与 CRLF。
5. **日志可观测**：`log_msg` 已同时写 logcat 与 stdout；建议管理器提供“最近一次开机策略日志”读取入口（例如从 logcat 过滤 `qingcheng-kpm`），失败时 UI 明确显示，而不是只在后台静默 `exit 1`。
6. **权限**：`qc-kpmctl` 0755，`superkey`/`policy.conf` 0600；`/data/adb/qingcheng` 目录 0700（若尚未设置）。确认 `service.sh` 不把 key 输出到 log。
7. **set_all 满白名单边界**：先实测 32 项白名单（manager 第一）→ `set_all` 后 `status` 的 `wl_uids=` 是否仍含 manager；若不对，修改 KPM 0.5.0 的 `set_all` 自动添加调用者逻辑。

### 7.2 KPM 管理界面加强

0.5.0 建议增加一个只读“隐藏自检 / 诊断”卡片：

- KPM 版本、描述、SHA 或构建标识（可选，避免把内部调试串暴露给普通用户）；
- hook 状态：用 `status` 输出解析各项计数，0/1 展示：
  - `statx/getdents/compat_*/mountinfo/mounts/vfsstat/getattr/open/access/statfs/readlink/xattr/seqpath`；
  - 新增 `maps/unix/pid`；
- 如果任一项为 0 或出现 `WARN:path partial`，显示原因与建议：
  - `CONFIG_KALLSYMS_ALL` 未开启 → 提示用 `kptools -i kernel -f` 检查，或安装 SUSFS 补；
  - 5.x/6.x → 提示 `mountinfo` 仅 4.x；
  - 内核特征 → 显示探测到的 `uname -r`；
- 状态汇总：
  - `mode=list/all`、目标 UID 数、白名单数（含 manager UID）；
  - 当前是否存在 `wl_uids=`；
  - 开机策略是否已安装、`policy.conf` 是否存在、`qcapd` 是否存在且校验通过；
  - `set_all` 是否开启，以及“全量模式下受保护的管理器 UID”；
- 保留 raw 子命令区（目前已有白名单限制），但更新字符串资源里所有旧的 “只放行到 set_uids / 最多 8 个” 文案（当前源码已改为 64 与 set_all/set_wl，需确保 APK 资源同步）。
- 不暴露 `qc_debug` 给普通用户；如果保留调试，仅 debug 构建可见。

### 7.3 `qcapd` / `qcsud` 与升级链路

- v1.0.48 依赖 LegacyPatch 流程安装 `/data/adb/qingcheng/qcapd`；如果用户只升级 APK、不重新刷 patch，旧设备可能没有 `qcapd`，4.x LegacyPatch 的 `su` 会失败。
- 建议管理器在启动/首页检测：
  - `/data/adb/qingcheng/qcapd` 是否存在且大小/SHA 与内置资产一致；
  - 不一致时提示“请重新执行 4.x LegacyPatch 刷入，否则 su 不可用”，并提供一键重新修补入口。
- `removeBootPolicy` 保留 `qcapd` 的做法正确，继续维持；卸载管理器/清理脚本时是否删除 `qcapd` 需要明确（建议保留以避免破坏已有 su 链，或提供显式清理）。
- `libqcsud.so` 版本与 APK 内哈希纳入发版检查；`qcapd` 更新时同步更新 `QCAPD_SHA256` 与 `LegacyPatchRepository` 校验。

### 7.4 发版工程

- 每次 KPM 更新：
  1. 在 KPM 源工程构建并自测，生成新 `qc-hide.kpm`；
  2. 更新 `manager/app/src/main/assets/patch/qc-hide.kpm`、`LegacyPatchRepository.KPM_SHA256`、`build.ps1` 校验值（仓库中有多处副本/哈希，需一致）；
  3. 执行 `assembleRelease`、签名、核对最终 APK 内 KPM 哈希、`versionName/versionCode`；
  4. 更新 `CHANGELOG` 与发布说明；
  5. 真机验证通过后再推送 Gitee/GitHub/官网。
- 仓库内没有现成 release keystore；正式发布前必须提供正式签名，`assembleRelease` 不要用 debug 签名发正式包。
- 保留回滚：旧 APK、旧 KPM 资产、release notes 中标明兼容内核版本与升级步骤。

---

## 8. 验证与验收

### 8.1 测试环境矩阵

| 维度 | 组合 |
|---|---|
| 内核 | 4.19（必测）、5.10（可选）、6.1/6.6（可选） |
| 内核配置 | `CONFIG_KALLSYMS_ALL=y` / 未开；SUSFS 完整 / 无 SUSFS；KernelPatch/KPM 已加载 |
| SELinux | Enforcing / Permissive |
| 架构 | arm64-v8a；如有必要测 armeabi-v7a（32 位兼容路径） |
| 管理器 | v1.0.48 基线；v1.0.49 新包 |
| 设备状态 | 单词冷启动、重启后不打开管理器、重装管理器 UID 变化、多用户/工作资料、isolatedProcess |

### 8.2 功能用例表

| ID | 测试面 | 方法（目标 App 进程内） | 修复前预期（0.4.0） | 0.5.0 验收 |
|---|---|---|---|---|
| F1 | stat/statx | `stat("/data/adb")`、`statx` | `ENOENT` | 保持一致，计数 1 |
| F2 | open/openat | `open("/data/adb/ksu", O_PATH/O_RDONLY)` | `ENOENT` | 含相对路径/dirfd 全部 `ENOENT` |
| F3 | access | `access("/system/bin/su")` | `ENOENT` | 一致 |
| F4 | getdents | `readdir("/data/adb")`、`/data/local/tmp` | 目录不可见/过滤 | 保留普通文件，敏感项消失 |
| F5 | readlink | `/proc/self/fd/N` 指向敏感文件、`/proc/self/exe` | 部分覆盖 | 全部不泄露敏感路径 |
| F6 | statfs | `statfs("/data/adb")` | 已覆盖 | 返回一致 errno；普通路径正常 |
| F7 | mounts/mountinfo/mountstats | 读 `/proc/self/mounts`、`mountinfo`（4.19）、`mountstats` | 已覆盖 | 无敏感挂载行；格式仍可被 busybox/toybox 解析 |
| F8 | xattr | `getxattr`/`listxattr` 读 `/data/adb`、普通文件 | 仅 security.selinux 部分 | 敏感路径不泄露，普通 xattr 正常 |
| F9 | **maps** | 读 `/proc/self/maps`、`smaps`、`smaps_rollup` | 可见敏感路径 | 无敏感路径；行结构合法 |
| F10 | **unix socket** | 读 `/proc/net/unix` | 可见 ksud/qcapd/susfsd 等 | 目标 UID 不可见；系统 socket 保留 |
| F11 | **cmdline/comm** | 读 root 守护进程 `/proc/<pid>/cmdline`、`comm`、`exe` | 可见 | 目标 UID 读不到黑名单进程信息 |
| F12 | **chdir/inotify** | `chdir("/data/adb")`、`inotify_add_watch` | 可能泄漏 | 统一 `ENOENT` |
| F13 | **maps 绕过** | `/proc/self/root`、`..`、相对路径 | 需测试 | 不绕过 |
| F14 | **KPM 痕迹** | 读 `/proc/kallsyms`、`/proc/devices`、dmesg | 可见 qc_* 等 | 目标 UID 无 qc_/kpatch 痕迹；dmesg 受限制 |
| F15 | KALLSYMS_ALL 关闭 | 读 `status` 与 UI | `WARN:path partial` | UI 明确提示并建议 SUSFS；不伪报全开 |
| F16 | 管理端 | 开启全量、重启不打开管理器、检测器先启动 | 功能可用 | 管理器始终可见，目标 App 从首次启动即隐藏 |
| F17 | 白名单边界 | 32 项满 + `set_all`；清空；空 UID 关闭全量 | 之前已修部分 | manager 不丢失；UI 与 KPM 状态一致 |

### 8.3 稳定性与性能

- 连续 1000 次 `open/stat/readdir` 敏感与普通路径，无内存泄漏、无内核 WARN/Oops、无死锁。
- 在 `stress-ng`/并发 fork 场景下，maps/unix/cmdline 过滤不崩溃。
- 开/关隐藏前后，目标 App 冷启动时间、FPS、文件扫描耗时变化可接受（建议 < 5%）。
- 卸载/关闭 KPM 后 `hook_unwrap_remove` 清理干净，内核不残留 hook。
- 与 SUSFS 同时启用时，无双重过滤导致的异常/崩溃；挂载输出顺序不被破坏。
- 重启 20 次，`service.sh` 成功率 100%，日志无假成功；开机策略文件损坏时 fail-safe 不隐藏管理器。

### 8.4 发布门槛 Checklist

- [ ] KPM 0.5.0 源码在独立仓完成，版本号递增，字符串无 `qc_debug`/调试残留（或仅 debug 构建）。
- [ ] 4.19 真机（`CONFIG_KALLSYMS_ALL=y`）全项 `status` 为 1，`WARN:path partial` 不出现。
- [ ] 测试 App 覆盖 F1–F17，全部通过。
- [ ] KALLSYMS_ALL 关闭时表现符合预期，UI 明确告警。
- [ ] `assembleRelease` 成功，使用正式 release keystore 签名；`apksigner verify --print-certs` 核对证书。
- [ ] 最终 APK 中 `qc-hide.kpm` 大小/SHA-256/版本与源码 pin 一致；`kpimg`、`qcapd`、`libqcsud.so` 未被意外替换。
- [ ] `service.sh` 语法检查通过，重启竞态、重装 UID、满白名单测试通过。
- [ ] 更新 CHANGELOG、发布说明、升级步骤与回滚方案。
- [ ] 通过后再同步 Gitee/GitHub/官网。

---

## 9. 与竞品关系

| 项目 | SukiSU v4.2.0 | SukiSU Nova v3.0.0 | QingcheNG v1.0.48 | QingcheNG v1.0.49（目标） |
|---|---|---|---|---|
| 性质 | 早期 KernelSU 分支 | 新一代分支，功能多 | ReSukiSU 系 + 自研 KPM | 同左 + P0 补全 |
| 4.19 无 SUSFS 文件隐藏 | 无内置隐藏 KPM | 无 qc-hide，依赖 SUSFS/KPM | 最强一档（qc-hide 0.4.0） | 补 maps/unix/pid/filename_lookup，进一步拉大差距 |
| SUSFS 配置 | 有 SUSFS 支持 | 完整 SUSFS 管理 | 有 SUSFS 配置页 | 同左 + 自检面板 |
| 内置 Zygisk | 无 | 有（NyaZygisk） | 无 | 可选内置/外置方案（P2） |
| 指纹伪装 | 一般 | VersionSpoof/CpuSpoof 等 | 包名/库名清理 + qc-hide | 继续补 uname/props（P1/P2） |
| KPM 可玩性 | 通用 KPM 平台 | 通用 KPM 平台 | qc-hide 专用 KPM + 通用 KPM 控制台 | 同左 + 更强调自清理与兼容性 |

结论：

- **对 SukiSU 4.2.0**：4.19 隐藏领先明显；0.5.0 后差距进一步扩大。
- **对 SukiSU Nova**：综合可玩性 Nova 更强（Zygisk、伪装 UI、通用 KPM 生态）；4.19 无 SUSFS 的文件隐藏仍是 QingcheNG 核心优势。若 QingcheNG 想在体验上追平，P2 的 Zygisk/Java 层最值得做。
- **对 BakaSU/自编 SUSFS 内核**：在完整 SUSFS 内核上，双方 SUSFS 覆盖接近；QingcheNG 的差异化是 per-UID qc-hide 与不编内核的 LegacyPatch 路线。

---

## 10. 推荐迭代顺序

### 迭代 1：qc-hide 0.5.0-alpha（先清理低风险项）

1. 补路径 `/system/bin/kp`（及确认 `/data/local/tmp/ksu`、`/system/bin/kpatch`）。
2. 清理 KPM 调试面：默认关闭 debug、去除/条件化日志与 `qc_debug`；评估符号改名或后续 kallsyms 过滤。
3. 建立自动化测试 App/脚本（F1–F17 骨架），先跑出 0.4.0 基线结果，固定回归基线。
4. 同步 KPM 版本为 0.5.0，更新管理器状态解析与自检占位。

### 迭代 2：qc-hide 0.5.0-beta（核心 hook）

1. `filename_lookup` 统一入口 + recursion guard。
2. `show_map_vma` / `show_smap` / `show_smaps_rollup` / `map_files`。
3. `unix_seq_show`。
4. `proc_pid_cmdline_read` / `proc_task_name`（或 4.19 对应符号）隐藏 root 守护进程。
5. 增加 `status` 计数（maps/unix/pid）与管理器自检 UI。

### 迭代 3：qc-hide 0.5.0 发布（QingcheNG v1.0.49）

1. 4.19 真机完整验证（含 KALLSYMS_ALL 开关、重启竞态、满白名单、重装 UID）。
2. `service.sh` 提前应用策略与 sysctl 回滚/提示。
3. 正式签名、`assembleRelease`、哈希 pin 更新、CHANGELOG。
4. 发布并留存回滚包。

### 迭代 4：qc-hide 0.6.0 / v1.0.50

- proc/sysfs 拟真、`uname`/`/proc/version`/`cmdline`/`config.gz`、完整 xattr、5.x/6.x `show_mountinfo` 适配、SUSFS 协同策略。
- 目标：即使检测器读内核指纹或 maps/xattr，也看不到明显特征。

### 迭代 5：v1.1.x（P2）

- Zygisk/Java 层 PackageManager/ActivityManager/Properties/Settings 隐藏；可选 mount namespace 高安全模式。
- 目标：与 Nova 的综合功能/可玩性竞争，同时保持 4.19 无 SUSFS 下的文件隐藏优势。

---

## 11. 风险与边界

1. **静态分析不等于可用**：`KALLSYMS_ALL`、厂商内核裁剪、函数内联、符号重名、SUSFS/KernelSU hook 链冲突都会使 hook 安装失败或行为异常；必须以 `status` 与真机探针为准。
2. **错误隐藏可能破坏系统**：隐藏 `/proc` 下 root 进程或 maps 行可能影响系统服务、崩溃收集、性能工具；必须限制在目标 UID（UID ≥ 10000 + 显式列表），避开 root/shell/system。
3. **errno 与行为一致性**：对敏感路径统一返回 `ENOENT` 是最简单方案，但 `statfs`、`getdents`、xattr、`access`、`open` 的返回必须彼此一致，否则检测器可通过差异识别。
4. **内核兼容性**：4.19 上的 hook 点不一定适用于 5.x/6.x；特别是 `show_mountinfo`、`do_filp_open`、`filename_lookup`、`proc_pid_cmdline_read` 的签名/实现可能变化；需要每内核版本验证或做版本分支。
5. **KPM 自清理 vs 可维护性**：完全随机化符号会增加调试难度；建议保留 debug 构建映射表/构建注释，发布版做 strip/改名。
6. **硬件级认证**：Play Integrity 强完整性、KeyAttestation、TEE 级验证不在 VFS hook 能力范围内；不要承诺过强完整性检测；不要在文档/UI 中误导用户。
7. **系统副作用**：`dmesg_restrict`/`kptr_restrict` 等系统级设置可能影响调试与部分应用；必须提示并提供恢复手段。
8. **发布安全**：release keystore 不进仓库；发布前核对最终 APK 中的 KPM/qcapd/qcsud 哈希，避免打包了旧 KPM 或 debug 签名包。
9. **合规使用**：隐藏能力应用于自有设备的管理、安全研究与兼容性测试；不要用于规避合法风控、欺诈或其他违法用途。

---

## 12. SukiSU Nova 3.0.0 源码对照与可移植加强项

> 对照源码：SukiSU Nova v3.0.0（`kernel/`、`userspace/ksud/`、`manager/`）。本节只提取能加强 QingcheNG v1.0.48（4.19 + LegacyPatch + qc-hide 0.4.0）的部分，不照搬 Nova 架构；所有结论仍需 4.19 真机验证。

### 12.1 优先级总表

| 优先级 | Nova 参考实现 | QingcheNG 当前状态 | 建议落地 |
|---|---|---|---|
| **P0** | `kernel/feature/mount_hide.c` 的挂载记录过滤设计 | qc-hide 已有 `show_mountinfo/show_vfsmnt/show_vfsstat`，但缺整行 marker、`dentry_path_raw` 兜底、stock 祖先保护、isolated 强制过滤、跨读者一致性 | 合入 qc-hide `0.5.0` 的挂载过滤逻辑 |
| **P0** | `kernel/feature/avc_spoof.c` | 无；qc-hide 状态明确 `avc=off(external)`；kpimg 的 `slow_avc_audit` 钩子只服务 sucompat 路径 | 在 qc-hide KPM 内加 kprobe 实现，或做成 kernel feature |
| **P1** | `kernel/feature/uts_spoof.c` | 无 `uts_spoof.c`；uname 与 `/proc/version` 未由 qc-hide 处理 | 加入 qc-hide 控制命令或 kernel feature，并同步 `/proc/version` |
| **P1** | `userspace/ksud/src/susfs_module/scripts/hide_bl.rs` 及 SUSFS 用户态封装 | 管理器仅有 `avc_log_spoofing` 等字符串；未找到 `hide_bl`、`hide_sus_mounts_for_all`、`cleanup_residue`、UID 过滤器实现 | 纯用户态/重置属性先补，风险最低 |
| **P1** | `my_inode_setxattr`（selinux_hide） | `selinux_hide.c` 已有主体；kpimg 旧路线也已有 selinux_hide；仅缺此 LSM hook | 补小钩子，不重做 selinux_hide |
| **P2** | `kernel/extension/dynamic_sig_fallback.c` | 已有 `dynamic_manager.c` + `pkg_observer.c`；无按签名扫描 `/data/app` 的 fallback | 提升管理器改名后的鲁棒性 |
| **P2** | `userspace/ksud/src/builtin_zygisk.rs` + NyaZygisk | 无内置 Zygisk；`external/BuiltZygisk` 在源码包中是空 submodule | 先用外置 Zygisk 模块；Java 层隐藏是后续大工程 |
| **P2/可选** | `priority_uid_filter.rs`、`sus_path_uid_filter.rs` | 未实现 | SUSFS 内核支持时的 per-package 可见性控制 |
| **不移植** | `extension/version_spoof.c`、`extension/cpu_spoof.c`、`module_blacklist.c`、`umount_paths.c`、`susfs_extension.c` | QingcheNG 已有等价实现或非隐藏核心 | 不重复造轮子 |

### 12.2 `mount_hide`：最值得移植的挂载防检测设计

Nova `kernel/feature/mount_hide.c`（653 行）的目标是防两类探针：

1. 带 `AID_READPROC` 的 isolated process 遍历 `/proc/<pid>/{mountinfo,mounts,mountstats}`，匹配模块标记并比较不同视图差异（differential probe）；
2. Android 17 `zygote_next` isolated 进程从 init 的全局命名空间读自己的 mountinfo，仍能看到模块挂载。

Nova 不在共享 namespace 里 umount、不剥 `AID_READPROC`、不伪造 `Groups`，因为任何与 stock 不一致的行为本身都会被检测。它在读取者 `open()` 时按当前 UID 决定是否替换该文件的 `proc_mounts->show`，让**同一读取者读自身视图和读其他 PID 视图得到同一套过滤结果**，从根上消除跨视图差异。

#### 12.2.1 核心算法

- `struct ksu_proc_mounts { struct mnt_namespace *ns; struct path root; int (*show)(...); }`，只访问前三个字段，不访问 5.8+ 的 `mount cursor` 尾部（4.19 的尾部为 `cached_mount/cached_event/cached_index`，同样不访问）。
- 通过 patch `proc_mounts_operations` / `proc_mountinfo_operations` / `proc_mountstats_operations` 的 `.open` 进入钩子；调用原 `open` 后，若当前读取者命中隐藏条件，就把本次文件 `proc_mounts->show` 换成过滤函数。该字段位于每文件 kmalloc 的 `proc_mounts` 中，不 patch rodata。
- 过滤函数先调用原 `show` 把**整条记录**渲染进 `seq_file` 缓冲区，再做三类判断；任一命中就执行 `m->count = start` 擦除整条记录：
  1. **整行文本 marker 扫描**：大小写不敏感扫描本次渲染出的整条文本（含 mount root、mount options、overlayfs `lowerdir=`）：
     - `/adb/`
     - `/data/adb`
     - `kernelsu`
     - `magisk`
     - `zygisk`
     - `/debug_ramdisk`
     - 可按 QingcheNG 自身痕迹追加高置信词，如 `qingcheng`、`qcapd`、`qc-hide`、`susfs`；避免加入过短、易误伤普通路径的词。
  2. **umount 注册表匹配**：匹配 `kernel_umount` 注册的敏感挂载点/子树；注意 `kernel_umount` 关闭时该表为空，不能作为唯一依据。
  3. **`dentry_path_raw(mnt->mnt_root)` 兜底**：只对非 `IS_ROOT(mnt->mnt_root)` 的 bind mount 计算真实 root dentry 路径，再匹配 marker。这解决 `/proc/mounts`、`/proc/mountstats` 没有 mount-root 字段、文本里完全看不出 marker 的泄漏。
- **seq_file 溢出**：若 `seq_has_overflowed(m)` 返回真，说明本记录没完整渲染，原样返回让 seq 层扩容重试；重试拿到完整文本后再扫描。
- **stock 祖先保护列表**：以下路径永不做子树匹配，避免误藏系统挂载而制造 differential：
  `/`, `/system`, `/system_ext`, `/vendor`, `/product`, `/odm`, `/data`, `/mnt`, `/storage`, `/dev`, `/proc`, `/sys`, `/apex`, `/metadata`, `/cache`, `/system_dlkm`, `/vendor_dlkm`, `/odm_dlkm`。
- **隐藏对象判定**（Nova 原逻辑）：
  - `mount_hide` 开启；
  - 当前 UID 是 app UID 或 isolated 进程；
  - isolated 进程（UID `[90000, 98999]` 与 `[99000, 99999]` 两段）**无条件过滤**，不依赖 UID 列表/全量模式；
  - 普通 app 才看 `ksu_uid_should_umount(uid)`；
  - manager、已授权 su 的 app、webview zygote 保留真实视图；
  - 不依赖 `ksu_module_mounted`：即使模块挂载来自 NeoZygisk 等非 KernelSU 路径，只要匹配 marker 就会过滤。
- **原子启用**：Nova 一次性解析 6 个 static 符号（`show_vfsmnt`、`show_mountinfo`、`show_vfsstat`、`proc_mounts_operations`、`proc_mountinfo_operations`、`proc_mountstats_operations`；需处理 ThinLTO `.llvm.<hash>` 后缀），任一失败则整个 feature 不启用，避免只 hook 一部分文件产生跨文件差异；卸载时恢复原 `.open` 并 `synchronize_rcu()`。
- **KALLSYMS_ALL 缺失 fallback**：Nova 注释提出用 LSM `file_open` hook + `file_wrapper` 物化整个输出再删行，代价高，4.19 暂不优先。

#### 12.2.2 4.19 适配结论

- 已核对 Linux 4.19 `fs/mount.h`：`struct proc_mounts` 前三个字段正是
  `struct mnt_namespace *ns; struct path root; int (*show)(struct seq_file *, struct vfsmount *);`
  后面才是 `cached_mount/cached_event/cached_index`；Nova 的只读前三字段结构体在 4.19 上布局成立。
- 4.19 `mounts_open_common()` 使用 `seq_open_private(file, &mounts_op, sizeof(struct proc_mounts))`，`file->private_data` 为 `seq_file`，`m->private` 指向 `proc_mounts`；与 Nova 的 `m->private` 取值方式一致，但落地前仍应以目标 4.19 源码复核。
- **QingcheNG 已有 `show_mountinfo/show_vfsmnt/show_vfsstat` 三个 hook**，因此不需要照搬 Nova 的 `.open` patch。最小改动是在 qc-hide 现有三个 show 钩子里加入：
  - 先渲染整条记录，再扫描 marker（含 overlay lowerdir 文本）；
  - `dentry_path_raw(mnt->mnt_root)` 兜底（当前 KPM 已有 `dentry_path_raw` 字符串/依赖）；
  - stock 祖先保护；
  - isolated UID 段强制命中（即使不在 UID 列表/未开全量）；
  - 三个入口复用同一判定函数，并在 `status` 中输出 `mountconsist=1` 或类似字段；若某个 show hook 解析失败，应考虑关闭整套挂载过滤并给出明确状态，避免只过滤一部分文件。
- 仍需 `CONFIG_KALLSYMS_ALL=y` 才能解析 `show_vfsmnt/show_mountinfo/show_vfsstat` 等静态符号；如果 4.19 厂商内核没开，qc-hide 仍会退回 `WARN:path partial`，与 12.2.1 的 fallback 一样属于后续大改。

#### 12.2.3 验收用例

- isolated 进程（UID 90000–99999）读 `/proc/self/mountinfo`、`/proc/self/mounts`、`/proc/self/mountstats`：看不到 `/data/adb`、模块 overlay lowerdir、`magisk/zygisk/kernelsu` 等标记；
- 同一 isolated 进程读 `/proc/1/mountinfo` 或其他 PID 的 mount 文件：与自身视图过滤结果一致，不能出现“自身看不到、别的 PID 看得到”的 differential；
- 普通 App 在非全量/白名单模式下不误伤 stock 挂载点（`/system`、`/vendor`、`/data` 等必须完整可见）；
- manager、root、白名单 App 视图保持正常；
- 关闭 `mount_hide` 后行为恢复原样，卸载 feature 无残留。

### 12.3 `avc_spoof`：补 AVC 日志检测面

Nova `kernel/feature/avc_spoof.c`：

- 使用 kprobe 挂 `slow_avc_audit`；
- 通过 `security_secctx_to_secid()` 解析 `u:r:su:s0`、`u:r:ksu:s0`、`u:r:priv_app:s0:c512,c768` 的 SID；
- 在 AVC audit 记录渲染前，如果 `tsid == su_sid || tsid == ksu_sid`，替换为 `priv_app_sid`；
- **只改 audit 记录里的 SID，不改 SELinux 决策结果与策略**；
- 依赖 `CONFIG_KPROBES`；通过 feature handler / KSU 特性开关控制；
- 内核版本 `< 6.4` 取第 3 参数（`PT_REGS_PARM3`），`>= 6.4` 取第 2 参数（`PT_REGS_PARM2`）；4.19 属于前者，需核对 4.19 `slow_avc_audit` 原型与符号是否可用；
- 日志多，移植时必须默认关闭 pr_info。

**QingcheNG 现状与落地建议**：

- qc-hide 0.4.0 没有 `slow_avc_audit`/`avc_spoof` 字符串，状态字段明确 `avc=off(external)`；
- kpimg 中虽然有 `hook slow_avc_audit: %llx`、`hook avc_denied_addr: %llx`，但位于 sucompat 相关路径，不是面向所有 App 的通用 AVC 日志伪装，不能算已覆盖；
- 建议先在 qc-hide KPM 里用 kprobe 做（Legacy 4.19 可直接生效），或加入 kernel feature 框架并给 manager 开关；
- `status` 增加 `avc=on(kprobe)` / `avc=off(kprobes missing)` 等字段，便于诊断；
- 验收：目标 App 触发 su/ksu 域拒绝后，读 `/proc/kmsg`/dmesg/auditd 看不到 `u:r:su:s0` 作为 tsid 的审计记录（需 root 测试），同时普通 SELinux 拒绝记录仍正常保留。

### 12.4 `uts_spoof`：全局内核指纹伪装

Nova `kernel/feature/uts_spoof.c`（62 行）：

- 解析 `uts_sem`、`init_uts_ns`；
- `down_write(&uts_sem)` 后，用 `strscpy` 改写 `init_uts_ns.name.release`（内核 release）与 `init_uts_ns.name.version`（`#1 SMP ...` 串）；
- 全局生效，所有进程 `uname()` 一致；
- 日志里有 `pr_info` 输出伪装版本，移植时要去掉或默认关闭。

**QingcheNG 落地建议**：

- 在 qc-hide 中新增控制命令（如 `set_uname <release> <version>`）或独立 kernel feature；
- **同时同步 `/proc/version`**（取决于 `init_uts_ns.name` 的生成路径，通常改 `init_uts_ns` 后 `/proc/version` 也会一致，但需真机确认）以及 `/proc/sys/kernel/osrelease`/`ostype`；
- 若内核带完整 SUSFS，优先用 SUSFS 的 `set_uname()`（用户态已有对应 SUSFS 命令入口），避免双重钩子冲突；
- 验收：`uname -r`、`uname -v`、`cat /proc/version`、`getconf` 结果一致且为期望值；重启后策略按开机配置恢复。

### 12.5 `hide_bl` 与 SUSFS 用户态开关（纯用户态，风险最低）

Nova `userspace/ksud/src/susfs_module/scripts/hide_bl.rs`（Shamiko 派生）在开机后延迟执行 `hide_bl_props()`（默认 sleep 30 秒后用 `/data/adb/ksu/bin/resetprop` 设置）：

- 校验/解锁状态：
  - `ro.boot.vbmeta.invalidate_on_error=yes`
  - `ro.boot.vbmeta.avb_version=1.2`
  - `ro.boot.vbmeta.hash_alg=sha256`
  - `ro.boot.vbmeta.size=19968`
  - `ro.boot.vbmeta.device_state=locked`
  - `ro.boot.verifiedbootstate=green`
  - `ro.boot.flash.locked=1`
  - `ro.boot.veritymode=enforcing`
  - `vendor.boot.verifiedbootstate=green`
  - `vendor.boot.vbmeta.device_state=locked`
  - `sys.oem_unlock_allowed=0`
  - `ro.secureboot.lockstate=locked`
  - `ro.boot.realmebootstate=green`
  - `ro.boot.realme.lockstate=1`
- 调试验证与构建类型：
  - `ro.debuggable=0`、`ro.force.debuggable=0`、`ro.secure=1`、`ro.adb.secure=1`
  - `ro.build.type=user`、`ro.build.tags=release-keys`
- 保修位：`ro.boot.warranty_bit=0`、`ro.warranty_bit=0`、`ro.vendor.boot.warranty_bit=0`、`ro.vendor.warranty_bit=0`
- 其他：`ro.crypto.state=encrypted`、`sys.usb.adb.disabled=" "`；`ro.bootmode`/`ro.boot.bootmode`/`vendor.boot.bootmode` 含 `recovery` 时改为 `unknown`；清除 `ro.kernel.qemu`（反模拟器）。

> Nova 脚本用 `resetprop` 的封装函数实现：`check_missing_prop` / `check_missing_match_prop` 只在属性缺失或不匹配时写入，`check_reset_prop` 直接重设，`contains_reset_prop` 只在当前值包含关键字时替换。QingcheNG 移植时建议先记录原值再应用，以便提供“恢复默认”按钮。

**QingcheNG 现状**：

- 当前源码未找到 `hide_bl` / `enableHideBl` 实现（只在旧报告中提过），`SuSFSConfigHelper.kt` 有 `avc_log_spoofing` 字符串；
- 未找到 `hide_sus_mounts_for_all`、`cleanup_residue`、`priority_uid_filter`、`sus_path_uid_filter` 实现；
- Nova SUSFS 用户态封装参考：
  - `spoof.rs`：`set_uname`、`enable_log`、`enable_avc_log_spoofing`、`hide_sus_mnts_for_non_su_procs`、`set_cmdline_or_bootconfig`；
  - `paths.rs`：`add_sus_path`、`add_sus_path_loop`、`add_open_redirect(target, redirected, uid_scheme)`、`add_sus_map`；
  - `priority_uid_filter.rs`：包名列表 ≤255 字节，内核读 `packages.list` 解析 UID，空列表发 `","` 清空；
  - `sus_path_uid_filter.rs`：allow-list，列出的 UID 可见 sus path，其他 UID ≥10000 隐藏，空 `","` 恢复默认。

**落地建议**：

- 先做纯用户态：manager 增加 `hide_bl` 开关，开机脚本（或 `service.sh`）用 resetprop 应用上述属性，提供“应用/恢复默认值”记录原值，避免卸载后无法恢复；
- 补 `hide_sus_mounts_for_all`、`enable_avc_log_spoofing`、`cleanup_residue` UI 开关；调用前检测 SUSFS 功能位/版本，不支持时置灰并提示；
- `priority_uid_filter`、`sus_path_uid_filter`、`add_open_redirect`、`add_sus_map` 作为高级 SUSFS 功能，按需增加，必须先确认 4.19 的 SUSFS 版本是否支持对应命令。

### 12.6 已有能力核对：不要重复造

| 能力 | Nova | QingcheNG v1.0.48 | 结论 |
|---|---|---|---|
| SELinux 策略修改隐藏 | `selinux_hide.c` + `my_inode_setxattr` | `selinux_hide.c` 2145 行（主体完整）；kpimg 4.19 也含 selinux_hide 与 fake status；旧路线通过 `/data/adb/ap/selinux_hide` marker 开关 | **已有，只补 `my_inode_setxattr` LSM hook**（4.19 用 5 参数旧签名分支） |
| 模块加载黑名单 | `module_blacklist.c`（合并内核原生 `module_blacklist` + `kick_all_cpus_sync`，卸载不恢复原指针） | `module_load_filter.c` + `block_modules` 参数已有 | **已有等价机制**，核对 first-stage `modules.blocklist` 即可 |
| 动态管理器识别 | `dynamic_manager.c` + `dynamic_sig_fallback.c`（按证书扫描 `/data/app`） | `dynamic_manager.c` + `pkg_observer.c`（fsnotify + task_work），无签名 fallback | 可补签名 fallback（P2） |
| SUSFS | 完整用户态命令封装 + UI | 管理器有 SUSFS 配置页与 `avc_log_spoofing` 字符串；缺 hide_bl 等部分开关 | 补 UI 和用户态调用 |
| qc-hide 内核面 | Nova 无 qc-hide，靠 SUSFS | qc-hide 0.4.0 已有 path/stat/open/readlink/xattr/seq_path/三种 mount show | 继续保持并补 maps/smaps、unix、pid、AVC、uname |
| KSU feature 枚举 | 多个 feature | 仅 SU_COMPAT/KERNEL_UMOUNT/SULOG/ADB_ROOT/SELINUX_HIDE | 如需 kernel 级 `AVC_SPOOF`/`MOUNT_HIDE`/`UTS_SPOOF`，需扩展 feature 枚举与 ksud CLI |

### 12.7 暂不移植或低优先级

- **`version_spoof.c`**：伪装的是 KernelSU 自身 `GET_INFO`/`GET_FULL_VERSION`（working_version/uapi_version/full_version），用于管理器兼容性提示，**不是 `uname` 伪装或反检测**，不要当隐藏功能移植。
- **内置 Zygisk / NyaZygisk**：`builtin_zygisk.rs` 1815 行，依赖 `external/BuiltZygisk`；该 submodule 在源码包中是空目录，无法直接搬运。它负责 PackageManager/ActivityManager/SystemProperties 等 Java 层隐藏，属于大工程；建议先用外置 Zygisk 模块（如 Shamiko 类属性隐藏 + 现有 SUSFS），后续再评估内置。
- **`extension/cpu_spoof.c`**：ARM64 CPU MIDR/lpj/hwcap/vDSO 伪装，是设备指纹/可玩性功能，不是文件隐藏核心。
- **`extension/kpm/super_access.c` + `infra/btf_parser.c`**：跨内核版本结构偏移基础设施，长期可用来减少 qc-hide 对硬编码偏移/符号的依赖，当前 4.19 迭代不动。
- **`extension/umount_paths.c`、`extension/susfs_extension.c`**：前者只是 `kernel_umount` 注册表 io 包装，后者是 SUSFS 占位 handler（`get=0`、`set` 返回 `-EOPNOTSUPP`），不是新隐藏机制。
- **`shell_su_adb_only`**：QingcheNG 只有能力 token/字符串，没有独立 `kernel/feature/shell_su_adb_only.c`；若管理器已暴露该开关需确认是否真实生效。

### 12.8 合并进第 10 节的迭代顺序（新增项用 ★ 标出）

1. **qc-hide 0.5.0-alpha**：KPM 自身痕迹清理、路径补 `/system/bin/kp`、测试基线；★ 把 12.2 的 `mount_hide` 过滤逻辑补进现有三个 show 钩子（先做单测/静态验证）。
2. **qc-hide 0.5.0-beta**：`filename_lookup`、maps/smaps、`/proc/net/unix`、进程 cmdline/comm；★ `avc_spoof` kprobe（若 4.19 符号/`CONFIG_KPROBES` 可行）；★ `uts_spoof` + `/proc/version` 一致性。
3. **qc-hide 0.5.0 发布 / v1.0.49**：4.19 真机全量验证 + manager 自检；★ 管理器补 `hide_bl`/`hide_sus_mounts_for_all` 等 SUSFS 开关与 UI。
4. **qc-hide 0.6.0 / v1.0.50**：xattr 全量、5.x/6.x mountinfo、proc/sysfs 拟真、★ `dynamic_sig_fallback`、SUSFS UID 过滤器（如内核支持）。
5. **v1.1.x（P2）**：★ Zygisk/Java 层隐藏（PackageManager/ActivityManager/SystemProperties/Settings）、mount namespace 可选方案。

### 12.9 4.19 验证清单（Nova 借鉴项）

- [ ] `CONFIG_KALLSYMS_ALL=y` 下三个 mount show 钩子全部启用，且 `status` 明确显示挂载过滤一致性；关闭 `KALLSYMS_ALL` 时能够诊断退化，而不是只过滤部分文件。
- [ ] isolated 进程 UID 90000–99999 读自己/读其他 PID 的 mountinfo/mounts/mountstats 视图一致，无 `/adb/`、`/data/adb`、overlay lowerdir 泄漏，stock 挂载不误伤。
- [ ] mountinfo/mounts/mountstats 与 `findmnt`、`/proc/self/mountinfo` 格式解析正常（删除整条记录后序号/字段无错位）。
- [ ] `CONFIG_KPROBES=y` 且 `slow_avc_audit` 可解析时，`avc_spoof` 可以开关；关闭后无影响；dmesg 里不持续打印 spoof 日志。
- [ ] `uname -r/-v`、`/proc/version` 与应用侧调用结果一致；重启后按策略自动恢复；与 SUSFS `spoof_uname` 不冲突。
- [ ] `hide_bl` 属性在重启后可恢复/可回滚；未开启时不要修改 `vbmeta/verifiedbootstate` 等系统属性；这些属性不会影响 OTA/系统服务正常性需实测。
- [ ] `selinux_hide` 补 `my_inode_setxattr` 后，目标 App 读 `/sys/fs/selinux/status`、`context`、`access` 与 stock 策略结果一致；系统服务不受影响。
- [ ] 所有新增 feature 默认状态、UI 开关状态、`status` 字段与真实内核状态一致，不支持时明确置灰/报错，不静默假装成功。

---

## 附录 A：当前 qc-hide 0.4.0 能力清单

### A.1 元信息

```
name=qc-hide
version=0.4.0
license=GPL v2
author=qingcheng
description=per-UID path/stat/open/access/mounts/readlink/xattr view fusion (4.x-6.x)
```

### A.2 状态行

```
enabled=%d mode=%s uids=%d wl=%d wl_uids=%s overflow=%d filter_err=%d debug=%d
statx=%d getdents=%d compat_statx=%d compat_getdents=%d mountinfo=%d mounts=%d
vfsstat=%d getattr=%d open=%d access=%d statfs=%d readlink=%d xattr=%d seqpath=%d
avc=off(external) path=%s%s%s%s
```

### A.3 控制命令（qc-kpmctl）

```
hello | list | load | unload | ctl0 | status | set_uids <ids> | set_all | set_wl <ids>
```

- `set_uids`：最多 64 个 UID。
- `set_wl`：最多 32 个白名单 UID。
- `set_all`：全量模式（UID ≥ 10000 默认隐藏，白名单除外）。
- 管理器 raw 子命令白名单与此一致（源码 `KpmControlScreen.kt` 第 56 行）。

### A.4 当前限制

- `KALLSYMS_ALL` 缺失时静态符号 hook 不可用（`open/access/mountinfo/mounts/readlink/seq_path` 等可能失效，状态显示 `WARN:path partial`）。
- `mountinfo` 只支持 4.x。
- `statx` 需内核 ≥ 4.11。
- 仅 `vfs_getxattr` 的 `security.selinux` 有专门处理；其他 xattr 未覆盖。
- 尚无 `filename_lookup`、maps/smaps、`/proc/net/unix`、cmdline/comm/exe 进程面、uname/proc 指纹。
- KPM 二进制中仍含 `qc_debug`/`debug on/off`/`debug=1`、`init event`、`ready` 等调试/日志字符串。

---

## 附录 B：关键文件与哈希

### B.1 源码关键路径

- `manager/gradle.properties`：`KSU_VERSION_NAME=v1.0.48`、`KSU_VERSION_CODE=10048`
- `manager/app/src/main/assets/patch/qc-hide.kpm`：48,816 B，SHA-256 `0350224C2673BCB8B6C4297DC825B79EBBA3A67012C48821B76C88CE052FABD8`
- `manager/app/src/main/assets/patch/qcapd`：9,992 B，SHA-256 `F6FCA202C21B5C2B6D365C747D1F3A02145F4DE5925F983212439162F68F5B07`
- `manager/app/src/main/jniLibs/arm64-v8a/libqcsud.so`：41,256 B，SHA-256 `710AAF0C8D5F1E4128A359AEA620BB853CD33D2EA03F403AC7D22B49683122D8`
- `manager/app/src/main/assets/boot/service.sh`：86 行
- `manager/app/src/main/java/com/qingcheng/mask/ui/screen/kpm/KpmControlScreen.kt`
- `manager/app/src/main/java/com/qingcheng/mask/data/kpm/KpmControlRepository.kt`
- `manager/app/src/main/java/com/qingcheng/mask/data/legacy/LegacyPatchRepository.kt`
- `manager/app/src/main/java/com/qingcheng/mask/data/shell/KsuCli.kt`

### B.2 历史报告

- `qc-hide-0.3.0-加强方案与报告.md`
- `qc-hide-0.3.1-加强方案与报告.md`（含 0.4.0 方向章节）
- 本文档：`QingcheNG-v1.0.48-全面加强方案与报告.md`

### B.3 发版前哈希同步清单

- [ ] `assets/patch/qc-hide.kpm` 与 KPM 构建产物一致
- [ ] `LegacyPatchRepository.KPM_SHA256` 同步
- [ ] `build.ps1`（或构建脚本）中的 KPM/qcapd/qcsud SHA-256 校验同步
- [ ] 管理器/APK 中所有 `qc-hide.kpm` 资产副本一致
- [ ] `QCAPD_SHA256` 与 `assets/patch/qcapd` 一致
- [ ] 发布包 `versionName/versionCode`、CHANGELOG、官网/Gitee/GitHub 说明同步

### B.4 Nova 参考源码（本机临时解压路径）

- 源码根目录：`C:\Users\ZZY\AppData\Local\Temp\opencode\SukiSU-Nova-3.0.0-src\SukiSU-Nova-3.0.0`
- 第 12 节重点参考文件：
  - `kernel/feature/mount_hide.c`
  - `kernel/feature/avc_spoof.c`
  - `kernel/feature/uts_spoof.c`
  - `kernel/feature/selinux_hide.c`
  - `kernel/extension/dynamic_sig_fallback.c`
  - `userspace/ksud/src/builtin_zygisk.rs`
  - `userspace/ksud/src/version_spoof.rs`
  - `userspace/ksud/src/susfs/cmd/priority_uid_filter.rs`
  - `userspace/ksud/src/susfs/cmd/sus_path_uid_filter.rs`
  - `userspace/ksud/src/susfs/cmd/spoof.rs`
  - `userspace/ksud/src/susfs/cmd/paths.rs`
  - `userspace/ksud/src/susfs_module/scripts/hide_bl.rs`
