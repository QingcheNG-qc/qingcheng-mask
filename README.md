**简体中文** | [English](README_EN.md)

# QingcheNG

<img src="https://raw.githubusercontent.com/QingcheNG-qc/qingcheng-mask/main/assets/app-icon.png" style="width: 96px;" alt="logo">

> 戴上面具，乖乖掌控你的 Root。

QingcheNG（原「倾城面具」，包名 `com.qingcheng.mask`）是基于 ReSukiSU / KernelSU 生态二次开发的 Android Root 管理器，提供 5.x / 6.x LKM 修补、3.x / 4.x 内核修补、KPM 控制台、开机屏蔽模块与 Gitee 同源更新。

可爱是表象，底层是认真。

[![Latest release](https://img.shields.io/github/v/release/QingcheNG-qc/qingcheng-mask?label=Release&logo=github)](https://github.com/QingcheNG-qc/qingcheng-mask/releases/latest)
[![Version](https://img.shields.io/badge/version-v1.0.48%20%2F%2010048-ff69b4)](https://github.com/QingcheNG-qc/qingcheng-mask/releases/tag/v1.0.48)
[![Android](https://img.shields.io/badge/Android-3.x%20~%206.x-3ddc84?logo=android&logoColor=white)](#兼容性)
[![Gitee](https://img.shields.io/badge/Gitee-z20121226%2Fqingcheng--mask-c71d23?logo=gitee)](https://gitee.com/z20121226/qingcheng-mask)

## 特性

1. **内核路线分流**：5.x / 6.x 走 LKM 修补，3.x / 4.x 走 4 系内核修补。管理器先看内核版本，再给出对应的修补入口；其他版本以应用识别结果为准，不跨路线硬套。
2. **KPM 控制台**：`hello` / `list` / `load` / `unload` / `ctl` / `status` / `set_uids` 集中在一屏。装载、卸载有确认弹窗；超过 8 个 UID 提前预警；显式 UID 上限 64，白名单上限 32；全量模式与 UID 列表 / 白名单互斥，避免互相覆盖。
3. **开机屏蔽模块**：安装页填写屏蔽模块名（逗号分隔、实时校验），运行时探测 ksud 支持的参数名，避免参数不兼容导致整次刷写失败。
4. **qc-hide KPM**：内核层路径视图隐藏，覆盖 `vfs_getattr` / `do_filp_open` / `do_faccessat` / `vfs_statfs` / `show_vfsmnt` / `do_readlinkat` / `vfs_getxattr` / `seq_path` 等 hook；`status` 回读各层状态，缺失时显式 `WARN`，不再误报全绿。
5. **自带 su 客户端 qcsud**：基于 KernelPatch 上游 GPL 源码的用户态 su，3.x / 4.x 优先使用，5.x / 6.x 仍走 KernelSU-Next `ksud`；严格解析 UID/GID、清理附加组与环境、缓冲区强制 NUL；SuperKey 首次运行随机生成并持久化，不再使用公开默认值。
6. **状态一眼可见**：未安装 / 工作中 / 不支持 / 修补引导四种状态，状态卡会直接告诉你下一步该做什么。
7. **Gitee 同源更新**：固定使用 Gitee latest 作为更新源，保留手动检查更新；不依赖 GitHub 发布，也不走第三方商店。
8. **安全与身份收敛**：`allowBackup=false` 且备份规则全排除、导出组件收敛、R8 混淆与混淆词典、本地库改名；WebUI 外部链接改由系统浏览器打开，本地白名单按 Uri 精确匹配 host（大小写不敏感）。

## 组件

| 组件 | 位置 | 说明 |
|---|---|---|
| 管理器（Manager） | APK | Root 状态、内核路线识别、修补引导、KPM 控制台、开机屏蔽模块与更新 |
| `qc-hide` KPM | 内核模块 | 内核层隐藏模块，收敛挂载、路径、xattr、seq_path 等视图痕迹 |
| `qcapd` | `assets/patch/qcapd` | su 守护进程；4 系修补时由 root shell 安装到 `/data/adb/qingcheng/qcapd`（0755，`cmp` 回读校验，失败中止修补），固定 SHA-256 校验 |
| `qcsud` | 用户态 su 客户端 | 3.x / 4.x 优先使用；5.x / 6.x 仍走 KernelSU-Next `ksud` |
| `kpimg` | 内核镜像 | `da101e67`（SukiSU 0.14 + sucompat，含 qcapd 优先重定向） |

## 兼容性

| 内核版本 | 修补路线 | 镜像分区 |
|---|---|---|
| Android 5.x / 6.x | LKM 修补 | `boot` / `init_boot` |
| Android 3.x / 4.x | 4 系内核修补 | `boot` / `init_boot` |
| 其他版本 | 以应用识别结果为准，拿不准就先别刷 | — |

- 设置 → 关于手机可查看当前内核版本；**不要只凭机型名称判断，先看内核**。
- Release 提供 4 种 ABI 可选；不确定设备 ABI 时选 universal（含多架构，体积略大），确定架构时选对应包更小。
- 无论选哪个包，都建议先校验 SHA256。

> [!CAUTION]
> 刷写 `boot` / `init_boot` 可能导致设备无法启动。操作前请自行备份原厂镜像，并准备好对应机型的救砖方案；第一次尝试不要使用主力机。

## 使用

- [下载最新版本（GitHub Releases）](https://github.com/QingcheNG-qc/qingcheng-mask/releases/latest)
- [下载最新版本（Gitee Releases，国内备用）](https://gitee.com/z20121226/qingcheng-mask/releases)
- [校验清单 SHA256SUMS.txt](https://github.com/QingcheNG-qc/qingcheng-mask/releases/download/v1.0.48/SHA256SUMS.txt)
- [更新日志](https://gitee.com/z20121226/qingcheng-mask/releases)

### 四步流程

1. **识别**：检查内核版本与 KernelPatch / LKM / 管理器状态。5.x / 6.x 走 LKM；3.x / 4.x 显示 4 系内核修补入口。首页会显示当前 Root 状态与内核版本。
2. **备份**：刷写前自行备份原厂 `boot` / `init_boot`；确认电脑、数据线与对应机型的救砖方案都可用，电量充足，不要赶时间。
3. **修补**：确认镜像与当前内核、机型、分区完全对应后，按对应路线修补。修补过程不要中断，不要拔线；不确定时先停下来，别硬着头皮点下一步。
4. **刷入**：刷入前再次核对机型与分区。刷入失败可能导致无法开机；出问题先冷静救砖，不要连续盲刷。

### 校验 SHA256

下载 `SHA256SUMS.txt` 后：

```bash
# Linux / macOS
sha256sum -c SHA256SUMS.txt

# Windows PowerShell
Get-FileHash -Algorithm SHA256 .\QingcheNG.apk
```

再与清单比对；不一致就重新下载。

## 更新机制

- 只从 **Gitee Releases** 发布；应用内更新固定使用 Gitee latest，并保留手动检查更新。
- 没有 GitHub 发布渠道，也不通过第三方应用商店分发。
- 不提供任何第三方分发 / 网盘镜像，请勿安装来路不明的同名包。

## 更新记录

| 版本 | 日期 | 摘要 |
|---|---|---|
| v1.0.48 / 10048 | 2026-12-26 | 4 系修补修复：root shell 继承应用 umask 0077，kptools 产物 `new-boot.img` 变成 `root:root 0600` 导致应用回读 EACCES，`qcsud` 与 `qcapd` 启动 shell 前统一 `umask(0022)`；管理器内置 `qcapd`（固定 SHA-256 校验）；KPM 引导策略移除策略时保留 `qcapd` 与 `backup/`；`kpimg`：`da101e67` |
| v1.0.47 / 10047 | 2026-12-20 | `qc-hide` 新增 `seq_path` hook（`/proc/<pid>/maps`、`smaps`、`mountinfo` 中指向敏感路径的映射不再输出）；SuperKey 随机生成并持久化；WebUI 本地白名单精确匹配 host；KPM 控制台全量模式与 UID 列表 / 白名单互斥 |
| v1.0.46 / 10046 | 2026-12-20 | `qc-hide` 路径与名称表扩展（`/data/local/tmp` 下 apd / magisk / su，`/sys/module/kernelsu`、`kpatch`，以及 zygisk / shamiko / lsposed / susfsd / kpm 等）；WebUI 外部链接改由系统浏览器打开；4 系 Android 12 悬浮底栏回退；越狱 / 外部提权模式下 root 状态可被识别 |
| v1.0.45 / 10045 | 2026-12-19 | 新增用户态 su `qcsud`（基于 KernelPatch 上游 GPL 源码）；冲突检查统一根 shell 候选顺序（`qcsud` → 嵌套 su → sh），校验 APK 内 `libqcsud.so` 与构建产物哈希一致 |
| v1.0.44 / 10044 | 2026-12-18 | `qc-hide` v0.4.0：`show_mountinfo` 不再在 5.x / 6.x 跳过，新增 `show_vfsstat` 过滤 `/proc/self/mountstats`；自身日志默认静默；开机脚本设置 `dmesg_restrict=1` 与 `kptr_restrict=1` |

完整记录见 [Releases](https://gitee.com/z20121226/qingcheng-mask/releases)。

## 安全设计

- `allowBackup=false`，备份规则全排除。
- 收敛导出组件，减少外部拉起面。
- R8 混淆与混淆词典，本地库改名。
- SuperKey 首次运行随机生成并持久化。
- WebUI 本地白名单按 Uri 精确匹配 host，远程页面接触不到 ksu root 接口；外部链接交给系统浏览器。
- KPM 状态回读：`getattr` / `open` / `access` / `statfs` / `mounts` / `readlink` / `xattr` / `seqpath` 各层缺失时显式 `WARN`。

## 风险与边界

- **变砖风险**：刷写 `boot` / `init_boot` 可能导致设备无法启动。5.x / 6.x 请按 LKM 修补，3.x / 4.x 请使用 4 系内核修补，走错路径可能导致启动失败。
- **KPM / 内核修补**：装载、卸载、修改内核参数均属高风险操作，可能导致系统不稳定或数据丢失。请确认你已理解操作含义。
- **反作弊边界**：本项目改善 Android 环境视图一致性，**不保证**通过腾讯 ACE、FairGuard、NProtect、Maple 等任何具体反作弊系统；不覆盖 PC 端 Vanguard / EAC / BattlEye。
- **非官方分支**：QingcheNG 基于 ReSukiSU / KernelSU 生态二次开发，**非上游官方版本**。请勿向上游提交本项目相关 Bug。
- **验证边界**：5.x / 6.x LKM、3.x / 4.x 与 KPM 相关流程仍建议先在可救砖设备上验证；部分 LKM / 4.x / KPM 能力仍处于持续验证阶段。本项目不承诺所有机型可用，不宣称全机型实机验证，也不宣称绝对安全或不会变砖。

## FAQ

**“未安装 / 不支持”是什么意思？**

- **未安装**：设备上没有检测到可配合的 Root 管理器或内核后端。
- **不支持**：检测到了，但当前内核 / 管理器与 QingcheNG 不兼容。

首页会给出对应提示；需要修补的设备会显示修补引导。

**5.x / 6.x、3.x / 4.x 怎么选？**

5.x / 6.x 走 LKM 修补；3.x / 4.x 走 4 系内核修补。设置 → 关于手机可以查看内核版本。其他版本以应用识别结果为准，拿不准就先别刷。

**更新从哪里来？**

只从 Gitee Releases 发布。应用内更新固定使用 Gitee latest，并保留手动检查更新；没有 GitHub 发布渠道，也不通过第三方应用商店分发。

**怎么校验 SHA256？**

下载 `SHA256SUMS.txt`。Linux / macOS 用 `sha256sum -c SHA256SUMS.txt`；Windows PowerShell 用 `Get-FileHash -Algorithm SHA256 文件名.apk`，再与清单比对。不一致就重新下载。

**为什么推荐 universal？**

universal 含多架构，适合不确定设备 ABI 的情况，体积略大；确定架构时选对应包更小。无论选哪个，都建议先校验 SHA256。

## 讨论

- [GitHub Issues](https://github.com/QingcheNG-qc/qingcheng-mask/issues)
- [Gitee Issues](https://gitee.com/z20121226/qingcheng-mask/issues)

## 致谢

- [ReSukiSU](https://github.com/ReSukiSU/ReSukiSU)：本项目所基于的生态与上游分支
- [KernelSU](https://github.com/tiann/KernelSU)：内核级 Root 方案与生态基础
- [KernelPatch](https://github.com/bmax121/KernelPatch)：`kptools` / `kpimg` 与用户态 su 的上游实现
- [KernelSU-Next](https://github.com/KernelSU-Next/KernelSU-Next)：`ksud` 的上游实现

## 许可

- 本仓库当前未附带 LICENSE 文件，默认保留所有权利。
- 项目基于 ReSukiSU / KernelSU 生态二次开发，涉及上游代码的部分遵循其原有许可（以各上游仓库为准，例如 KernelSU 的 `kernel`、`uapi` 目录为 GPL-2.0-only，其余为 GPL-3.0-or-later）。
