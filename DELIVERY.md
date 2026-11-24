# 倾城（Qingcheng Mask）交付说明

## 产物

- APK：`qingcheng-mask-v1.0.1.apk`
- 包名：`com.qingcheng.mask`（与旧「倾城一键隐藏」`com.qingcheng.assistant` 可共存）
- 版本：`1.0.1`（versionCode 2），minSdk 24 / targetSdk 34
- SHA-256：`CC6319AD1D411C72CBB45BD05787272E019EBCBBB483CD1A1961B50C9FFE812E`
- 签名证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`
- 签名方案：V1 + V2 + V3 均已验证通过，证书与旧项目一致

---

## 本轮变更摘要

1. **删除拨号盘密令**：`SecretCodeReceiver.java`、`AndroidManifest.xml` 中的 `android.provider.Telephony.SECRET_CODE` 过滤器和 `POST_NOTIFICATIONS` 权限全部移除；仅保留密码解锁。
2. **四个主页面**：`首页/模块/隐藏/检测/刷机/设置` 改为 `面具 / 模块 / 功能 / 设置`。
3. **KSU 风格面具首页**：`MaskPage.java` 顶部「未安装」卡片点击进入三项操作（选择并修补 / 直接安装 / 安装到其他槽位）；删除 7KSU 修补入口。
4. **四种自动检测模式**：未安装（默认）、寄生模式（外部管理器给 Root）、工作中（刷入镜像后的内核级 Root）、越狱模式（无已知管理器，由外部提权工具提供临时 Root，不创造漏洞）。模式不可手动切换，Root 状态变化后自动刷新并跳转到面具页。
5. **修补分流**：4 系及以下走 FP 修补；5/6 系走倾城独家补丁（KMI LKM 优先，无匹配 `.ko` 时回退 Boot 注入并附完整校验）。
6. **设置页**：隐藏 SL（SELinux hide）改为 KSU 风格真实 Switch；不支持的内核会提示跳过，不误报成功。
7. **面具页背景图**：使用用户提供的 JPG 作为「面具」页背景（仅该页，加暗色遮罩保证可读性）；不改图标、不改全局主题。
8. **临时 Root 快捷区**：把原「倾城一键隐藏」的「临时 root 隐藏」路线移植到面具页：云端下载并依次刷入 Zygisk Next → HMA-OSS → FuseHide；同时提供一键配置隐藏、环境自查和打开功能页入口。
9. **文档/文案**：清理 `*#*#9527#*#*`、`*#*#70707#*#*`、7KSU 修补入口等旧描述。
10. **分离越狱与伪装**：「越狱模式」是由 Root 状态自动检测的真实模式；「应用未安装」伪装页由设置页独立开关控制，不再互相触发。
11. **默认未安装**：首次进入且未检测到 Root 时显示「未安装」，不再默认显示寄生模式。
12. **提权后自动响应**：前台每 4 秒观察 Root 状态；外部提权工具拿到 Root 后自动识别越狱模式、刷新界面并跳转到面具页。
13. **不可手动切换模式**：面具页模式卡片只读，模式完全由 Root 状态、已刷入标记和已知管理器判定。
14. **更新可推送**：版本提升到 `1.0.1`（versionCode 2），Gitee Release `v1.0.1` 写入新 APK 哈希，应用内更新检查可识别新版本。
15. **文案修正**：模块页「超级用户」改为「内核级」。

---

## 已实现功能

### 四个主页面

1. **面具**：专属背景图 + 未安装状态卡 + 机型信息 + 四种自动检测模式 + 修补/直刷入口 + 临时 Root 快捷区；修补结果保留路径、分区、内核与 SHA-256，可查看日志。
2. **模块 / 内核级**：扫描 `/data/adb/modules`，解析 `module.prop`，支持启用/禁用、标记卸载、Action、详情、自定义图标；ZIP 安装前离线检查 `.ko` / KMI / WebUI / Zygisk；内核级页展示后端、SU 路径、原生管理器、Magisk 授权记录与内核能力。
3. **功能**：子标签「一键隐藏」与「环境自查」。一键隐藏配置 6 步链路：FuseHide、Zygisk Next、HMA-OSS、内核级隐藏、TrickyStore、隐藏 BL；每步可单独配置，缺失模块会明确提示。环境自查覆盖 Root、内核、KMI、SELinux、启动状态、分区与槽位、后端路径、模块数、隐藏链路和 20 个检测目标。
4. **设置**：隐藏 SL 开关、其他内核特性、云端地址、Root Shell、日志、版本检查与更新、密码修改、关于与能力边界。

### 修补与直刷

- **4.x 及以下**：`PatchEngine.fpPatch()` → `kptools unpack → -p -S superkey -k kpimg → repack`。
- **5.x / 6.x**：`PatchEngine.exclusivePatch()`（倾城独家补丁【进行大升级】）：
  - 有匹配预编译 `.ko`：`LkmPatchEngine.patchWithOwnKo()` 经 ARM64 ramdisk 注入器写入镜像，SuperKey 来自倾城自己的 `.ko`。
  - 无匹配 `.ko`：回退 Boot 注入，不加载不匹配模块，日志明确标注路线。
  - 两种路线都校验输出魔数、大小和 SHA-256，失败禁止用于刷入。
- **KBR/启动分区**：用户必须显式确认 `boot / init_boot / vendor_boot`，文件名不可信时绝不静默默认为 `boot`。
- **直刷安全**（`FlashManager.java`）：
  1. 二次确认，明确镜像、分区与目标槽位。
  2. 校验镜像魔数必须为 `ANDROID!` / `VENDORBOOT`。
  3. 写入前完整备份原分区到 `/data/adb/qingcheng/backup/<分区><槽位>_<时间戳>.img`，备份失败立即中止。
  4. `dd` 写入后 `sync` 并回读魔数校验，失败提示「勿重启，用备份恢复」。
  5. 不自动重启、不自动切换活动槽；写另一槽后提示用户自行 `fastboot set_active`。
- 已修补镜像检测保持 fail-closed：扫描 `sevenk.ko` / `kernelsu.ko` / `init.real` / `kernelpatch` 标记，读取异常时一律拒绝继续，避免叠加导致无法开机。

### 隐藏与伪装

- 隐藏目标固定为 `DetectCatalog.APPS` 的 20 个检测包名，FuseHide / HMA / TrickyStore / DenyList 全部写入完整名单。
- FuseHide 配置脚本保留原 v14 逻辑：主配置 + device-protected 快照、属主/SELinux 修复、RELOAD 广播、损坏时拒绝覆盖。
- 内核级隐藏按后端能力下发：
  - KernelSU / Next / SukiSU 等：`ksud feature set selinux_hide / kernel_umount` + `save`。
  - APatch / FolkPatch：`/data/adb/ap/selinux_hide` 标记。
  - Magisk：DenyList 启用并加入 20 个包名。
- **临时 root 隐藏（移植自原倾城一键隐藏）**：面具页「临时 root 隐藏」按钮依次下载并刷入 `temp_1_zygisk.zip`、`temp_2_hma.zip`、`temp_3_fusehide.zip`（Zygisk Next / HMA-OSS / FuseHide）；自动回退 Magisk / KernelSU / APatch 安装命令；要求 Android 10+ 和已授权 Root；完成后可选择重启，删除这三个模块即可恢复。该路线不创建 Root，只使用外部工具已经给出的临时 Root。
- 伪装模式（应用未安装）：由设置页独立开关控制，显示「应用未安装」，模块/功能页不可见，桌面图标保持可见；**仅**在伪装页连点 7 次后输入密码恢复。默认密码 `qingcheng`，可修改。它与自动检测的「越狱模式」互不触发。
- 隐身模式下不检查/不提示更新，不安装 APK；切换隐身会清理弹窗并作废在飞下载。

---

## 能力边界（重要）

- APK 不能绕过 Bootloader 锁定；BL 锁定的设备仍必须先解锁并通过电脑 fastboot 刷入修补镜像。
- 内置的是 KernelPatch **官方开源工具链**（`kptools` / `kpimg` / `.ko`）与 ARM64 ramdisk 注入器，不是来源不明的提权漏洞。
- Boot 修补需要机型固件中对应的 boot.img（与当前系统版本完全一致）；`CONFIG_KALLSYMS=y` 是 kptools 内核注入的硬条件，缺失时 5/6 系会走 LKM/Boot 回退路线。
- LKM 模式需要内核允许 `insmod` 且 KMI 精确匹配；回退匹配时会明确警告。LKM 重启后需由模块重新加载。
- 两条注入路线不能叠加：已修补 boot 再次注入前需恢复 stock 镜像。
- 隐藏效果依赖真实安装的 Zygisk / FuseHide / HMA / TrickyStore / KeyMint 模块；缺失时界面会明确提示，安装后通常需要重启。
- 真正的 Root 授权列表由原生管理器维护；第三方 App 不能安全地直接改写 KernelSU / APatch 内核 allowlist。

---

## 构建与复查

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

构建链：`aapt2 compile/link → javac → d8 → zipalign → apksigner`，复用 `modtool\sdk` 工具链与固定签名证书。

构建后静态复查结果：

- Manifest 包名 / versionCode / 组件与源码一致，无旧包名泄漏；无 `SecretCodeReceiver`、无 `SECRET_CODE` 过滤器、无 `POST_NOTIFICATIONS`。
- 24 个 Java 类进入 `classes.dex`（新增 `MaskPage.java`、`FunctionsPage.java`、`TempRootManager.java`，删除 `HomePage.java`、`FlashPage.java`、`SecretCodeReceiver.java`）。
- `res/raw/fusehide_config.sh`、`res/raw/hma_config.json`、面具背景图（APK 条目 `res/drawable-nodpi-v4/mask_page_bg.jpg`）、自适应图标、所有 mipmap 均已打包；背景图仅用于面具页。
- V1/V2/V3 签名验证通过，证书 SHA-256 与要求一致。
- `lib/arm64-v8a/libkptools.so` 与 `libksud.so` 均为 ELF machine=183、未压缩打包；`assets/patch/**` 保持正斜杠路径，无 backslash entry。
- 源码/文档中已无拨号密令字符串；设置页「隐藏 SL」为真实 Switch，且遇 `unsupported` / `managed` 会跳过而不是误报成功。
- Root Shell 执行期间禁用按钮防重复提交；异步回调查 `alive()`；云端下载失败复位 `installingCloud`；文件选择取消时清空回调。
- 进度对话框逐 handle 隔离，隐身切换会清理弹窗并作废更新下载。
- 普通弹窗统一登记，隐身切换时不会残留在伪装页之上；密码解锁窗除外且仍会被后续路由清理。
- 一键隐藏与逐条隐藏共用 busy 标志，避免并发改写同一批隐藏配置。
- 更新检查强制要求 Release 说明提供合法 `SHA-256`，缺失时拒绝下载；下载后仍会按发布说明校验 APK 哈希。
- 面具页模式卡片只读，不再调用手动切换；默认状态为「未安装」，`StealthManager` 不再持久化用户选择的模式。
- 前台 Root 状态轮询只在未拿到 Root 或模式未知时重复执行 shell 检测，避免常驻耗电。

### 真机镜像结构性验证（K40 / MIUI 13.0.7.0 stock boot.img）

- `magic=ANDROID!`、`header_version=3`、`kernel_size=48.24MB`、`ramdisk_size=18.85MB` → 标准且含内核的 boot.img。
- 从内核内嵌 `IKCFG_ST` 解压出完整 config，确认 `CONFIG_KALLSYMS=y`、`CONFIG_KALLSYMS_ALL=y`、`CONFIG_MODULES=y`。
- 无 `sevenk.ko` / `kernelsu.ko` / `init.real` / `kernelpatch` 标记 → stock 原版，不会被 `looksPatched` 误拒。
- 结论：此镜像满足 kptools 内核注入条件；`CONFIG_KALLSYMS_ALL=y` 属 APatch 上游 initial support 范围，若真机报错需据此排查。

> Windows 主机无法执行 ARM64 原生工具，真实注入、重打包、刷回、Root 授权、模块挂载与隐藏效果仍需在 arm64 Android 真机验证。
