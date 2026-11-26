# 倾城 · Qingcheng Mask

> 面向 ARM64 Android 的内核 Root 管理器与隐藏环境控制台。兼容 Magisk / KernelSU / APatch 模块生态，提供启动镜像修补、Root 直刷、模块管理、环境隐藏与密码伪装能力。

- 包名：`com.qingcheng.mask`
- 版本：`1.0.5`（versionCode 6）
- 最低 SDK：24（Android 7.0） / target SDK：34
- 架构：仅 `arm64-v8a`
- 许可证：GPL-3.0

---

## ⚠️ 免责声明（务必先读）

- 本项目仅供你在**自己合法拥有、且 Bootloader 已解锁**的设备上使用，用于学习、研究与个人设备管理。
- 修改启动分区、刷入内核模块、Root 直刷均属**高风险操作**，可能导致设备变砖、数据丢失或失去保修。操作前请完整备份。
- 请勿将本项目用于任何违反当地法律、设备服务条款，或侵犯他人权益的用途。
- **不内置任何提权漏洞，也无法绕过 Bootloader 锁定、FRP 或企业 MDM 锁。** 未解锁设备必须先自行解锁。
- 作者与贡献者不对任何数据丢失、设备损坏或其他后果负责。是否使用、如何使用，由你自行判断并承担全部风险。

---

## 功能概览

### 四个主页面

1. **面具** —— KSU 风格首页，使用专属 JPG 背景图（仅此页，不影响图标和其他页面）。顶部状态卡点击进入，包含：
   1. 选择并修补一个文件
   2. 直接安装
   3. 安装到其他槽位

   右上角 ⋮ 是 KSU 风格重启菜单：软重启（libksud.so）、重启、用户空间重启（设备支持时显示）、重启到 Recovery / Bootloader / Download / EDL；每项二次确认，通过已授权的 su 执行，不提供 Fastboot 条目（与 KSU 当前菜单一致）。

   卡片下方展示机型 / Android / 内核 / KMI / Root 后端 / 槽位等信息，并显示**自动检测**的模式（不可手动切换）：

   - 未安装：未检测到可用 Root（默认状态）
   - 寄生模式：Magisk / KernelSU / APatch 等外部管理器已授予 Root
   - 工作中：已刷入倾城修补镜像并拿到内核级 Root
   - 越狱模式：无已知管理器，由外部提权工具提供临时 Root，**不创造漏洞**

   两种状态不再混用：越狱模式是真实 Root 状态；「应用未安装」伪装页是设置页里的独立开关。模式判定只认本次 su 会话的实证（版本探测 / su 路径），不会因为设备上安装了管理器就把临时 Root 误判成寄生模式。

   兼容外部提权工具的 shell 侧 Root（如月虹 KernelSU `late-load --allow-shell`）：优先直接探测可用的 su；当 Root 只存在于外部工具的 shell 进程时，通过标准 Shizuku/Stellar Binder 借用该 shell 执行命令并验证 `id -u`，验证通过即进入越狱模式。**不制造漏洞、不刷入攻击、不绕过 BL/FRP/企业锁。** 首次使用需在月虹/Shizuku 管理器中给倾城授权一次 API 权限。

   提权信号改为事件驱动：外部工具可发送 `com.qingcheng.mask.action.ROOT_GRANTED` 显式广播（另有 `USER_PRESENT` / `BOOT_COMPLETED` 兜底），应用收到后立即刷新并跳回面具页；不在前台时静默检测并缓存结果。

   下方还有「临时 Root · 越狱工具」快捷区：临时 root 隐藏（移植自原倾城一键隐藏）、一键配置隐藏、环境自查、打开功能页。
2. **模块 / 内核级** —— 扫描 `/data/adb/modules`，解析 `module.prop`，支持启用/禁用、标记卸载、Action、详情、自定义图标；ZIP 安装前离线检查 `.ko` / KMI / WebUI / Zygisk；内核级页展示后端、SU 路径、原生管理器入口与内核能力。
3. **功能** —— 一键隐藏（FuseHide、Zygisk Next、HMA-OSS、内核级隐藏、TrickyStore、隐藏 BL）与环境自查，两个子标签页共存在同一页。
4. **设置** —— 隐藏 SL（SELinux hide）KSU 风格开关、其他内核特性、云端地址、Root Shell、日志、版本检查与更新、密码修改。

### 修补与安装

- **4 系及以下内核**：走 **FP 修补方式**（`kptools` 解包 → 内核注入 → 重打包）。
- **5 / 6 系内核**：走 **倾城独家补丁【进行大升级】**。优先使用 KMI 匹配的预编译 `kernelpatch.ko` 经 ramdisk 注入器写入；没有匹配 `.ko` 时自动回退到 Boot 注入，绝不加载不匹配的模块。
- 已移除 7KSU 修补入口；`libksud.so` 仅作为 ARM64 ramdisk 注入工具使用，不再注入七公里苏自带的 `sevenk.ko`。
- 输出镜像会校验魔数（`ANDROID!` / `VENDORBOOT`）、大小与 SHA-256，失败即阻断。
- LKM 仅覆盖已打包 KMI：`5.10 / 5.15 / 6.1 / 6.6 / 6.12`；低内核使用 Boot 修补。
- **直接安装 / 安装到其他槽位**（需设备已 Root 且 BL 解锁）：二次确认、校验镜像魔数、**写入前自动完整备份原分区**、写回校验；不自动重启、不自动切槽。全新未 Root 设备必须用电脑 fastboot。

### 临时 Root 隐藏

移植自原「倾城一键隐藏」应用。面具页点击「临时 root 隐藏」后：

- 要求 Android 10+ 与已授权 Root（可来自外部提权工具的临时 Root）。
- 从云端依次下载并校验三个模块：`temp_1_zygisk.zip`、`temp_2_hma.zip`、`temp_3_fusehide.zip`。
- 自动识别并使用 Magisk / KernelSU / APatch 的模块安装命令，不改动 boot 分区。
- 重启后生效；在原生 Root 管理器删除 Zygisk Next、HMA-OSS、FuseHide 三个模块即可恢复。
- 该路线不创建 Root，只是使用已经存在的 Root 授权。

### 隐身与密码

- **拨号盘密令已删除**，没有 `*#*#9527#*#*` / `*#*#70707#*#*` 入口。
- 默认解锁密码：`qingcheng`，可在设置页修改。
- 设置页的「伪装模式（应用未安装）」独立于越狱模式；开启后再次进入应用只显示伪装页，在伪装页连点 7 次后输入密码恢复。
- 隐身模式不检查更新、不弹窗、不安装 APK；切换到隐身会作废在飞下载并清理弹窗。

### 检查更新

- 启动 App 时后台静默查询 Gitee 发布页（`releases/latest`），仅在发现更高版本时弹窗；同一版本 24 小时内不重复提醒，离线时不影响正常使用。
- 设置页底部也有「检查更新」按钮，可手动查询并立即下载安装。
- 下载走 HTTPS，限制 200 MB 上限，校验 APK 魔数，并与发布说明中的 `SHA-256:` 行比对（发布新版本时务必同步更新该哈希）；安装使用应用内 `content://` Provider，兼容 Android 7+。Android 8+ 需先授权「安装未知应用」。
- 升级安装时系统仍会校验签名，证书 SHA-256 必须一致，否则无法覆盖安装。

### v1.0.5 外部提权工具协议兼容

月虹 v1.7.1（`roro.stellar.yuehong`）与标准 Shizuku 使用不同的 Binder 协议；v1.0.5 同时支持两条通道，并只借用外部工具**已经提权**的 shell，不自行制造 Root：

- 原生 Stellar：token `com.stellar.server.IStellarService`、API 103、callback `com.stellar.server.IStellarApplication`、容器 `com.stellar.api.BinderContainer.e`、provider authority `<包名>.stellar`。
- Shizuku compat：token `moe.shizuku.server.IShizukuService`、API 13（失败回退 14）、容器 `moe.shizuku.api.BinderContainer.binder`、provider authority `<包名>.shizuku`，需 `moe.shizuku.client.V3_SUPPORT=true`。
- 两条通道都支持 `getBinder` 拉取与 `sendBinder` / `sendUserService` 推送；`getBinder` 传入非 null 的 Bundle，参数类型按容器判定，不靠调用方包名猜测。
- attach 成功不等于拿到 Root；桥接层始终以远程 `id -u = 0` 或真实 su/shadow shell 路径作为「越狱模式」的实证依据。
- `nudge` 广播只是无声发现提示，不会自动授予任何权限；真正生效依赖管理器侧 binder 下发与用户已完成的授权。

### 附件对标取舍

对 `E:\工具\面具` 中的 APK 做了只读对标：CPU/MIDR、uname/build time、cmdline/bootconfig、AVC、maps、SUS mount、Kprobe hook、管理器 APK 自身隐藏等能力侵入性较高，本版本**不移植**。本次修复聚焦固定目标配置一致性、状态回读闭环与字母密码约束：

- HMA 配置只以 `DetectCatalog.APPS` 的 20 个包名为目标源，`configVersion` 从内置配置读取，写入后回读校验模板与 scope 覆盖 20/20。
- 「规则完整性」与「本机已安装 n/20」分开显示；隐藏状态明确区分已生效 / 未生效 / 需重启 / 未安装 / 不支持 / 由模块托管。
- 伪装密码强制 A-Z / a-z 字母，默认 `qingcheng`；UI 输入过滤 + 存储层双层校验。

---

## 构建

需要 Windows + PowerShell + JDK + Android SDK build-tools（`aapt2` / `d8` / `apksigner`）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

产物：`qingcheng-mask-v1.0.5.apk`

- SHA-256：`4E72C29B81F9525673BCC0ADE6071304E121033D74F810342A93981C9BC6F012`
- 大小：`6,654,624` 字节（约 6.35 MiB）
- 签名：V1 / V2 / V3 全部通过，证书 SHA-256 `fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`

> **签名说明**：仓库**不含** `keystore.jks`（签名私钥）。构建脚本依赖同名文件才能签名。请自备密钥，并修改 `build.ps1` 中的签名配置（第 163–191 行：`keystore.jks` 检查、`expectedCert` 证书哈希断言、`alias` / `storepass` / `keypass`），否则固定的原证书哈希校验会拦下你的新密钥。**切勿把私钥提交进仓库。**
>
> **打包说明**：`build.ps1` 手动以正斜杠路径打包 `assets/patch/**`，规避 Windows aapt2 把 `assets/patch/kpimg` 写成反斜杠导致 AssetManager 无法读取的问题。请保留此脚本的打包方式。
>
> **图标说明**：`res/` 中已包含生成好的各密度 mipmap 图标，可直接构建。`icon_source.png` 与 `make_icons.ps1` 的源图不随仓库分发。
>
> **背景图说明**：`res/drawable-nodpi/mask_page_bg.jpg` 仅作为「面具」页背景，已加暗色遮罩保证文字可读；不会用作桌面图标，也不会影响其他页面。

---

## 目录结构

```
├── AndroidManifest.xml
├── build.ps1              # 编译 / 打包 / 签名脚本
├── make_icons.ps1         # 从源图生成自适应图标
├── src/                   # 35 个 Java 类（其中 com/qingcheng/mask 29 个）
├── res/                   # 图标、面具页背景、主题、raw 配置脚本
├── assets/patch/          # kpimg、boot 修补脚本、预编译 .ko
├── lib/arm64-v8a/         # libkptools.so、libksud.so（ELF machine=183）
├── DELIVERY.md            # 交付说明与复查记录
├── LICENSE                # GPL-3.0
└── .gitignore
```

---

## 上游致谢

本项目站在以下开源项目的肩膀上，谨致谢意：

- [KernelSU](https://github.com/tiann/KernelSU)
- [APatch](https://github.com/bmax121/APatch)
- [Magisk](https://github.com/topjohnwu/Magisk)
- [KernelPatch](https://github.com/bmax121/KernelPatch)
- [7kimisu](https://github.com/7kimisu)（注入器组件历史来源）
- Zygisk Next、HMA-OSS、TrickyStore、FuseHide 等隐藏生态项目

> 由于包含上述 GPL 项目的代码与预编译组件，本项目按 **GPL-3.0** 发布。

---

## 已知限制

- Windows 主机无法直接执行 ARM64 的 `libkptools.so` / `libksud.so`；真实注入、重打包、刷回与 Root 授权需在 arm64 Android 真机或等效环境验证。
- `--lkm` 注入自定义 `kernelpatch.ko` 后，引导程序能否加载非 KernelSU 模块尚未在全部机型上验证；`CONFIG_KALLSYMS_ALL=y` 的设备属 APatch 上游标注的 initial support 范围。
- 云端下载未做 SHA-256 校验（取决于上游是否提供哈希）。
- 内核 Root 只能来自启动镜像修补或 KMI 匹配的 LKM；未解锁 Bootloader 的设备不能通过本 App 获得内核 Root。

---

## 许可证

[GPL-3.0](./LICENSE)
