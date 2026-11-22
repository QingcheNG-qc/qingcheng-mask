# 倾城（Qingcheng Mask）交付说明

## 产物

- APK：`qingcheng-mask-v1.0.0.apk`
- 包名：`com.qingcheng.mask`（与旧「倾城一键隐藏」`com.qingcheng.assistant` 可共存）
- 版本：`1.0.0`（versionCode 1），minSdk 24 / targetSdk 34
- SHA-256：`224FF1854DCABD33A8FAB58E43A84BDA383235B40410884D07F1E8DB396057B6`
- 签名证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`
- 签名方案：V1 + V2 + V3 均已验证通过，证书与旧项目一致

## 已实现功能

### 六个主页面

1. **首页**：设备状态、Root 后端、内核 KMI、模块/检测统计、快捷入口、云端仓库精选、5/6 系内核说明。
2. **模块中心**：扫描 `/data/adb/modules`，解析 `module.prop`，支持启用/禁用、标记卸载、Action、详情、自定义图标；ZIP 安装前离线检查 `.ko` / KMI / WebUI / Zygisk；安装自动在 Magisk / KernelSU / APatch 三后端间回退。
3. **隐藏中心**：一键配置 6 步链路：FuseHide、Zygisk Next、HMA-OSS、内核级隐藏、TrickyStore、隐藏 BL；每步可单独配置；检测模块缺失并引导云端安装。
4. **环境自查**：Root、内核 3.18-6.12、KMI、SELinux、启动状态、启动分区（boot/boot_a/boot_b/init_boot/vendor_boot + 当前槽位）、后端路径、模块数、内核级/SELinux 隐藏状态、20 个检测应用覆盖；可复制完整报告。
5. **刷机向导 + 三套内核补丁引擎**：读取机型、Android 版本、内核、A/B 槽位、动态分区、Bootloader 状态；内置 KernelPatch 官方工具链与从 7kimisu APK 提取的 7KSU `libksud.so`，提供三条真正生成 Root 的路线：
   - **智能修补（自动选引擎）**：选任意 `boot` / `init_boot` / `vendor_boot` 镜像，先用 `kptools unpack` 探测是否含 Linux 内核：
     - 含内核且 `CONFIG_KALLSYMS=y` → kptools 现场 `unpack → -p -S superkey -k kpimg → repack`，生成带用户 SuperKey 的专属镜像。单个 kpimg 适配 **3.18-6.12 全系**（含 4.x）。
     - 含内核但无 kallsyms，或纯 ramdisk（典型 `init_boot`）→ 自动改用 7KSU 注入器注入倾城 `kernelpatch.ko`（LKM 路线），避免无谓失败。
     - 文件名可信时按文件名识别分区；**文件选择器返回 opaque ID、无法判断分区时强制弹窗让用户选择 boot / init_boot / vendor_boot**，禁止静默默认为 boot（避免刷错分区变砖）。`fastboot flash` 命令刷回同一分区并带 A/B 当前槽位；结果附镜像 SHA-256 与备份提醒。
     - 注：LKM 回退路线的 SuperKey 由预编译 ko 决定，非界面输入值（界面会明确标注）。
   - **7KSU LKM 修补**：调用 7KSU `libksud.so kernel boot-patch -b <img> -o <out> --partition <boot|init_boot|vendor_boot> [--kmi]`，按文件名自动选分区，可修补 boot / init_boot / vendor_boot（7KSU 的 Rust android-bootimg/cpio 注入器）。该模式由 7KSU 内置 `sevenk.ko` 提供内核级 Root，授权归 7KSU 管理器。
   - **倾城专属补丁（实验）**：同一注入器通过 `--lkm` 换成倾城自带的 KMI 匹配 `kernelpatch.ko`，目标是让 Root 由倾城自己的 SuperKey 控制；日志会原样显示注入器输出，便于确认模块是否被成功加载。
   - **LKM 模块模式（需现有 Root）**：按当前 KMI 选择匹配的 `kernelpatch.ko`，打包成 Magisk/KernelSU/APatch 兼容模块，开机 `post-fs-data` 阶段 `insmod`。**仅打包 5.10 / 5.15 / 6.1 / 6.6 / 6.12；4.x / 3.18 无预编译 LKM，界面提示改用 Boot 修补。**
   - 修补完成后按检测到的 A/B 布局与槽位生成 `fastboot flash boot` / `fastboot flash boot_a` 命令；`init_boot` 仅在 7KSU 路线中按同分区刷回。BL 锁定时无法直接刷写。
6. **设置**：伪 KSU 越狱模式、密码修改、KSU `feature check/set/get/save`、APatch 标记、Magisk DenyList、云端地址、Root Shell、日志、关于与能力边界。

### 隐藏与伪装

- 隐藏目标固定为给定的 20 个检测应用包名，FuseHide / HMA / TrickyStore / DenyList 全部写入完整名单。
- FuseHide 配置脚本保留原 v14 逻辑：主配置 + device-protected 快照、属主/SELinux 修复、RELOAD 广播、损坏时拒绝覆盖。
- 内核级隐藏按后端能力下发：
  - KernelSU / Next / SukiSU / 7kimisu 等：`ksud feature set selinux_hide / kernel_umount` + `save`。
  - APatch / FolkPatch：`/data/adb/ap/selinux_hide` 标记。
  - Magisk：DenyList 启用并加入 20 个包名。
- 伪 KSU 越狱模式（参考 7kimisu 语义）：打开后管理器显示「应用未安装」伪装页，超级用户/模块/隐藏/检测页全部不可见，桌面图标保持可见；密令 `*#*#9527#*#*` / `*#*#70707#*#*` 或伪装页连点 7 次 + 密码恢复。

### 5 / 6 系内核兼容

- 自动识别内核版本与 KMI：`android11-5.4`、`android12-5.10`、`android13-5.15`、`android14-6.1`、`android15-6.6`、`android16-6.12`。
- 安装模块前读取 ZIP 内路径的 KMI 标记与 `.ko`，不匹配时先警告，不强行安装。
- FuseHide / HMA-OSS / Zygisk Next / TrickyStore 属于用户态或 Zygisk 模块，不直接绑定内核小版本；真正 LKM 由 KernelSU / APatch 后端匹配。

### 云端仓库

默认地址：`https://gitee.com/z20121226/zzh/releases/download/v2.0/`

内置 9 个可安装模块入口：Zygisk Next、HMA-OSS、FuseHide、TrickyStore++、隐藏 BL/KeyMint、腾讯游戏清理、永久 Zygisk、永久 HMA-OSS、WebUI X v608。支持在设置页改地址，无需重装 APK。

## 能力边界（重要）

- APK 不能绕过 Bootloader 锁定；BL 锁定的设备仍必须先解锁并通过电脑 fastboot 刷入修补镜像。
- 倾城内置的是 KernelPatch **官方开源工具链**（来自你提供的 APatch / FolkPatch，与 bmax121/KernelPatch 上游一致），不是来源不明的二进制。
- Boot 修补需要机型固件中对应的 boot.img（与当前系统版本完全一致）和 `CONFIG_KALLSYMS=y`；修补失败不会写坏设备，原 boot 始终在电脑端保留。
- LKM 模式需要内核允许 `insmod` 且 KMI 精确匹配；回退匹配时会明确警告。LKM 重启后需由模块重新加载。
- APatch Boot 修补与「倾城专属补丁」得到的是 KernelPatch Root，由倾城 SuperKey 接管；「7KSU LKM 修补」得到的是七公里苏 Root，授权归 7KSU 管理器，倾城仍可管理模块与隐藏配置。
- 两条 Boot/LKM 注入路线不能叠加：已 patched boot 再次注入前需恢复 stock 镜像，避免 `init.real` / 内核 hook 冲突导致无法开机。
- 隐藏效果依赖真实安装的 Zygisk / FuseHide / HMA / TrickyStore / KeyMint 模块；缺失时界面会明确提示，安装后通常需要重启。

## 构建与复查

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

构建链：`aapt2 compile/link → javac → d8 → zipalign → apksigner`，复用 `modtool\sdk` 工具链与固定签名证书。

已完成的静态复查：

- Manifest 包名 / versionCode / 组件与源码一致，无旧包名泄漏。
- 全部 22 个 Java 类与内部类已进入 `classes.dex`（含新增 `FlashManager` 一键刷入引擎）。
- `res/raw/fusehide_config.sh`、`res/raw/hma_config.json`、自适应图标、所有 mipmap 均已打包。
- V1/V2/V3 签名验证通过，证书 SHA-256 与要求一致。
- 修复项：伪装页移除应用名字样；自查报告查看按钮接入；模块详情弹窗关闭逻辑；云端补齐永久模块入口。
- 内核补丁引擎：`kptools` 以 ARM64 ELF（machine=183）未压缩打包进 `lib/arm64-v8a/`，Manifest 设 `extractNativeLibs=true`；7 个 `.ko` 与 `kpimg` 以正斜杠路径打包，规避 Windows 下 aapt2 写反斜杠导致 AssetManager 无法读取的问题。
- 新增 `PatchEngine.java`、`LkmPatchEngine.java`、`Shell.execAt`（带工作目录执行）、MainActivity 的 boot.img 选择器（REQ_BOOT，回传来源文件名）、FlashPage 的三引擎修补卡片。
- 7KSU `libksud.so` 与 `libkptools.so` 均以 ARM64 ELF（machine=183）未压缩打包进 `lib/arm64-v8a/`；`assets/patch/**` 保持正斜杠路径，无 backslash entry。
- 自检报告新增启动分区/槽位与 SELinux 隐藏开关；修补页改为 7KSU 风格状态卡 + 扁平按钮。
- 修复：DenyList 返回 `0` 时内核级隐藏误判为已配置；7KSU 自定义 `.ko` 路线不再强行传 `--kmi`（避免格式不兼容中止）；ksud 输出目录按 `.img` 优先挑选修补产物；修补结果与 fastboot 命令附带镜像 SHA-256 与「先备份原分区」提示。
- 安全：7KSU 注入前扫描镜像中的 `sevenk.ko` / `kernelsu.ko` / `init.real` / `kernelpatch` 标记，已修补镜像直接拒绝，防止叠加导致无法开机。
- 智能适配：新增 `PatchEngine.inspect` 探测镜像是否携带内核与 kallsyms；「修补」按钮不再按文件名硬阻止 init_boot / vendor_boot，而是按探测结果自动在 kptools 内核注入与倾城 LKM 注入间路由，输出镜像按源分区命名、刷回命令用源分区 + 槽位。

### 一键刷入（Root 直刷，本轮新增）

修补成功的结果弹窗新增两个危险操作按钮（均需设备**已 Root 且 BL 已解锁**；未 Root 时只显示 fastboot 命令提示）：

- **一键刷入当前槽**：以 Root 权限 `dd` 写入当前活动槽的 `boot` / `init_boot` / `vendor_boot` 块设备。
- **安装到另一个槽位**（A/B 设备）：写入非活动槽（`_a`↔`_b`），当前运行槽不变，出问题可切回，风险更低。

两者共同的强制安全措施（`FlashManager.java`）：

1. 二次确认弹窗，明确目标分区/槽位与风险。
2. 校验镜像头部魔数必须为 `ANDROID!` / `VENDORBOOT`，拒绝把非 boot 镜像写入。
3. **写入前自动完整备份原分区**到 `/data/adb/qingcheng/backup/<分区><槽位>_<时间戳>.img`，备份失败立即中止写入。
4. 写入后 `sync` 并回读魔数校验，失败时明确提示「勿重启，用备份恢复」。
5. **不自动重启、不自动切槽**；写另一槽后提示用户在电脑上执行 `fastboot set_active <槽>` 自行决定。

适用场景：已有 Root、想切换 Root 方案或更新修补镜像。全新未 Root 设备仍必须用电脑 fastboot（APK 无法在系统内与 Bootloader 通信）。

### 全面 Bug 检测与修复（本轮）

两路独立只读审查 + 自查，共修复 30+ 处真实问题，重点：

- **刷机安全**：文件名不可信时不再默认值 `boot`，强制用户显式选择分区；ksud 修补必须先检查退出码，且产物必须通过 `ANDROID!`/`VENDORBOOT` 魔数校验（不再把日志当镜像）；已修补检测改为 fail-closed（读取异常一律拒绝继续）；输出目录递归清理，避免残留产物/探测误判。
- **KMI 匹配**：`matchKo` 只在相同内核小版本的 ko 中挑不超过当前 Android 大版本的最近项；内核版本未知或无匹配时直接阻断 LKM 路线，不再回退到无关 ko；`koMatchesKernel` 同时校验 Android+内核版本；模块 KMI 兼容判断去掉双向 `contains`，避免 6.1/6.12 误判安装。
- **隐藏链路**：Zygisk/TrickyStore/KeyMint 未安装改为专用退出码 2 标记「跳过」，不再计入「完成」，总判定基于真实执行结果；「已配置」阈值从写死 20 个改为本机已安装检测目标数；SELinux hide 状态检测补齐 7KSU `/data/adb/sevenk/ksud` 路径；状态读取失败显示「读取失败」而非「未安装」。
- **UI/生命周期**：修复 `AppUi.margins(w,h,l,t,r,b)` 首参误传 `0` 导致 14 处控件宽度为 0 不可见（标题、多个按钮、链接等）；进度对话框改为每个 handle 独立持有，避免并发串台；`showText/confirm` 与异步回调查 `alive()` 防止 Activity 销毁后弹窗崩溃；文件选择取消时清空回调；模块图标流空值 NPE、Root 未就绪时模块列表锁死、日志误记成功等均已修复。
- 已修复死代码与误判：`Shell.hasRoot()` uid 用 `contains("0")` 误判、`RootManager` 中恒不匹配的 `@@DETECT` 死脚本、`copyUri`/资源流异常路径未关闭、`secret_toggle` 死 extra 等。
- 密令接收器加 `android_secret_code` host 白名单二次校验（防显式伪造广播触发隐身切换）；Root Shell 执行期间禁用按钮防重复提交，异步回调查 `alive()`；云端下载失败复位 `installingCloud` 标志（原会永久卡死无法重试）。

复查结果：V1/V2/V3 通过；证书 SHA-256 未变；`lib/arm64-v8a/libkptools.so` 与 `libksud.so` 均为 ELF machine=183；backslash entry=0；无旧包名；双密令与 21 个类全部在 dex 中。

### 真机镜像实测（K40 / MIUI 13.0.7.0 stock boot.img）

用户提供 `boot.img`（128MB）做了本地结构性验证，结果：
- `magic=ANDROID!`、`header_version=3`、`kernel_size=48.24MB`、`ramdisk_size=18.85MB` → 标准且含内核的 boot.img。
- 从内核内嵌 `IKCFG_ST` 解压出完整 config，确认 `CONFIG_KALLSYMS=y`、`CONFIG_KALLSYMS_ALL=y`、`CONFIG_MODULES=y` → 满足 kptools 内核注入的硬条件。
- 无 `sevenk.ko` / `kernelsu.ko` / `init.real` / `kernelpatch` 标记 → stock 原版，`looksPatched` 不会误拒。
- 结论：智能路由对此镜像判定为 `hasKernel=true && kallsyms=true` → 走 kptools 内核注入，行为正确。
- 注意：该镜像开了 `CONFIG_KALLSYMS_ALL=y`，APatch 上游标注为 initial support；若真机修补日志报错需据此排查。kptools 为 ARM64 二进制，Windows 本地无法执行实际注入/重打包，最终注入结果仍需回设备验证。

真机安装、Root 授权弹窗、模块刷入、重启挂载与各检测软件的实测隐藏效果，需在可用设备上进一步验证。
