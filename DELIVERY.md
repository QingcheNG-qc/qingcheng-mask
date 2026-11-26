# 倾城（Qingcheng Mask）交付说明

## 产物

- APK：`qingcheng-mask-v1.0.5.apk`
- 包名：`com.qingcheng.mask`（与旧「倾城一键隐藏」`com.qingcheng.assistant` 可共存）
- 版本：`1.0.5`（versionCode 6），minSdk 24 / targetSdk 34
- SHA-256：`4E72C29B81F9525673BCC0ADE6071304E121033D74F810342A93981C9BC6F012`
- 大小：`6,654,624` 字节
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
12. **提权信号改为事件驱动**：删除 4 秒前台轮询，改为 `RootSignalReceiver` + `RootSignalBus`：外部工具可发送 `com.qingcheng.mask.action.ROOT_GRANTED` 显式广播，另有 `USER_PRESENT` / `BOOT_COMPLETED` 兜底；收到信号立即刷新并跳转到面具页，未在前台时静默检测并缓存结果供下次启动使用。
13. **越狱模式判定修正**：后端归属只认本次 su 会话的真实证据（`magisk -v` / `ksud -V` / `apd -V` 成功输出或 su 路径），不再因为设备上「安装了某个管理器」或残留文件就把临时 Root 误判为寄生模式；「工作中」还需要本应用刷入标记与 ksud 证据同时成立。
14. **不可手动切换模式**：面具页模式卡片只读；首页大字状态随自动检测结果变化，不再硬编码「未安装」。
15. **KSU 风格重启菜单**：面具页右上角 ⋮ 打开软重启（libksud.so）/ 重启 / 用户空间重启（设备支持时显示）/ Recovery / Bootloader / Download / EDL，与 KSU 当前菜单一致、无 Fastboot 条目；每项二次确认、执行前复检 su、带防抖与执行中保护，越狱模式普通重启附 KSU 同款失根警告。
16. **更新加固**：版本提升到 `1.0.2`（versionCode 3）；Gitee Release 说明写入新 APK 哈希；更新下载强制校验 SHA-256，并拦截 HTTPS 被降级重定向；正则兼容全角/半角冒号。
17. **文案与一致性修正**：模块页「超级用户」改为「内核级」；设置页关于版本随版本更新；构建脚本增加版本与 V1/V2/V3 断言；更新说明文件不再把临时 Root 描述成仅限三大管理器。
18. **独立提权工具 Root 识别修复（1.0.3）**：`Shell.run()` 不再盲目执行 PATH 里的 `su`，而是先探测实际可用的 su 路径（`/data/local/tmp/su`、`/data/adb/su`、`/system/bin/su` 等）并用 `id -u` 验证；兼容不支持 `-c`、改从 stdin 读命令的极简 su；探测结果写入 Root 检测日志。此前独立工具推入的非 PATH su 会因 `EXEC_ERROR` 导致整个脚本不执行，界面永远停在「未安装」，现在可正确进入越狱模式。

19. **月虹 / Stellar 兼容（1.0.4）**：新增标准 Shizuku/Stellar Binder 客户端（`ShizukuProvider` + `ShizukuBridge`）。月虹通过 `ksud late-load --allow-shell` 把 Root 留在 shell 进程，普通 App 直接执行 su 会失败；现在通过 Binder 借用该已提权的 shell，用 `id -u` 实证后进入越狱模式。后端归属标记为「外部提权工具」，不会被误判成寄生或工作中。保留直接 su 通道作为首选/回退。
20. **v1.0.5 协议修正**：按月虹 v1.7.1 重写双通道 attach：`moe.shizuku.server.IShizukuService`（API 13 / 回退 14）与 `com.stellar.server.IStellarService`（API 103，callback `com.stellar.server.IStellarApplication`）；两个 exported provider authority `com.qingcheng.mask.shizuku` / `com.qingcheng.mask.stellar`；兼容 `moe.shizuku.api.BinderContainer.binder` 与 `com.stellar.api.BinderContainer.e`；`IRemoteProcess` 按可注入 descriptor 兼容两套 wire layout。修复 `getBinder` 空 Bundle 导致 provider 直接返回 null 的问题；transact 112 使用正确参数 `stellar`。
21. **附件对标修复**：HMA 配置改为只以 `DetectCatalog.APPS` 20 个固定包名为目标源，`configVersion` 从内置配置读取（不再硬编码 93），写入后回读模板与 scope 覆盖 20/20；隐藏状态新增 applied / failed / reboot_required / unsupported / managed 表达；「规则完整性」与「已安装 n/20」分开显示；伪装密码强制 A-Z / a-z（UI 过滤 + 存储校验），默认仍是 `qingcheng`。未移植 CPU/MIDR、uname/build time、cmdline/bootconfig、AVC、maps、SUS mount、Kprobe hook 等高侵入反检测能力。

---

## 已实现功能

### 四个主页面

1. **面具**：专属背景图 + 状态卡（随模式变化）+ 右上角 KSU 风格重启菜单 + 机型信息 + 四种自动检测模式 + 修补/直刷入口 + 临时 Root 快捷区；修补结果保留路径、分区、内核与 SHA-256，可查看日志。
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
- 35 个 Java 类进入 `classes.dex`（其中 `com/qingcheng/mask` 29 个；本轮新增 `ShizukuBridge.java`、`ShizukuProvider.java`、`BinderContainer.java` 等协议类，删除 `HomePage.java`、`FlashPage.java`、`SecretCodeReceiver.java`）。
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
- Root 状态不再轮询：`RootSignalBus` 以事件驱动刷新，带 5 秒去重、动作白名单、60 秒缓存有效期和伪装态短路；`onResume` 仅在未拿到 Root 时兜底检测一次。
- Manifest 已声明 `RECEIVE_BOOT_COMPLETED` 且 `RootSignalReceiver` 类随源码打包；新增类均已加入 git 跟踪。
- 后端归属改为「本次 su 会话实证」：`@@END` 结束标记 + 锚定 `uid=0(` + 版本探测；仅安装管理器或残留文件不会再把越狱 Root 变成寄生模式。
- 面具首页大字状态改为随 `modeName(mode)` 变化；「应用未安装」只属于伪装页。
- 开启伪装改为统一走 `route()`，清理可能浮在伪装页上的弹窗；`toast` / `showText` / `confirm` 均增加伪装态短路。
- 重启菜单每项二次确认、执行前 `id -u` 复检、全局防抖；软重启 / 重启 / Recovery / Bootloader / Download / EDL 共 6 项，用户空间重启仅在设备支持时额外显示（无 Fastboot）。
- 更新下载强制哈希校验并拦截 HTTPS→HTTP 降级；发布说明中的 `SHA-256` 冒号兼容全角与半角。
- v1.0.5 双通道协议：`getBinder` 传入非 null Bundle；容器类型决定 attach 协议，不靠包名猜测；transact 112 参数修正为 `stellar`；HMA `configVersion` 从内置配置读取并回读校验；伪装密码 UI + 存储双层字母约束；`SettingsPage` 关于版本改为 versionCode 6。

### v1.0.5 最终产物校验

- APK：`qingcheng-mask-v1.0.5.apk`，大小 `6,654,624` 字节。
- SHA-256：`4E72C29B81F9525673BCC0ADE6071304E121033D74F810342A93981C9BC6F012`。
- badging：`name='com.qingcheng.mask' versionCode='6' versionName='1.0.5'`，minSdk 24 / targetSdk 34。
- 签名：V1 / V2 / V3 均验证为 true，证书 SHA-256 `fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`。

### 真机镜像结构性验证（K40 / MIUI 13.0.7.0 stock boot.img）

- `magic=ANDROID!`、`header_version=3`、`kernel_size=48.24MB`、`ramdisk_size=18.85MB` → 标准且含内核的 boot.img。
- 从内核内嵌 `IKCFG_ST` 解压出完整 config，确认 `CONFIG_KALLSYMS=y`、`CONFIG_KALLSYMS_ALL=y`、`CONFIG_MODULES=y`。
- 无 `sevenk.ko` / `kernelsu.ko` / `init.real` / `kernelpatch` 标记 → stock 原版，不会被 `looksPatched` 误拒。
- 结论：此镜像满足 kptools 内核注入条件；`CONFIG_KALLSYMS_ALL=y` 属 APatch 上游 initial support 范围，若真机报错需据此排查。

> Windows 主机无法执行 ARM64 原生工具，真实注入、重打包、刷回、Root 授权、模块挂载与隐藏效果仍需在 arm64 Android 真机验证。
