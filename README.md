# 倾城 · Qingcheng Mask

> 面向 ARM64 Android 的内核 Root 管理器与隐藏环境控制台。兼容 Magisk / KernelSU / APatch 模块生态，提供启动镜像修补、Root 直刷、模块管理、环境隐藏与密码伪装能力。

- 包名：`com.qingcheng.mask`
- 当前发布版本：`1.0.26`（versionCode 27，修复刷入修补镜像后面具识别不到：自有内核 Root 探针歧义兼容 + WORKING 自动识别/标记自愈）
- 上一版本：`1.0.23`（versionCode 24，超级用户独立页 + 排除列表 / KSU 风格模块更新 / 悬浮透明底座 / 设置开关即时反馈 / LKM .ko 加载 / 模式文案；已发布）
- 更早版本：`1.0.22`（versionCode 23，自定义背景图 + raw 名单/KP 版本/SuperKey/KPM 完整性与失败回滚/Root 信号鉴权/HMA 合并/去 awk 修复；已发布）
- 更早版本：`1.0.21`（versionCode 22，检测/游戏目标域 + qc-hide KPM status 回读 + 门控/门禁修复；已发布）
- 更早版本：`1.0.20`（versionCode 21，KSU 逐 App 授权 + 临时/永久隐藏二选一预设 + LKM 模式增强隐藏；已发布）
- 更早版本：`1.0.19`（versionCode 20，Root/超时/扫描/隐藏生效判定正确性修复；已发布）
- 更早版本：`1.0.17`（versionCode 18，隐藏效果验证 + 开机后台自启 / 模式种子）
- 更早版本：`1.0.16`（versionCode 17，安全口径收紧 + vendor_boot 魔数修复）
- 更早版本：`1.0.15`（versionCode 16）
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

### 五个主页面

1. **面具** —— KSU 风格首页，使用全局浅色猫系背景图 + 半透明玻璃卡片（不影响桌面图标）。顶部状态卡点击进入，包含：
   1. 选择并修补一个文件
   2. 直接安装
   3. 安装到其他槽位

   右上角 ⋮ 是 KSU 风格重启菜单（入口加大、菜单行更紧凑）：软重启（KSU 后端优先 libksud.so，LKM / 非 KSU 自动回退通用重启）、重启、用户空间重启（设备支持时显示）、重启到 Recovery / Bootloader / Download / EDL；每项二次确认，通过已授权的 su 执行，不提供 Fastboot 条目（与 KSU 当前菜单一致）。

   卡片下方展示机型 / Android / 内核 / KMI / Root 后端 / 槽位等信息，并显示**自动检测**的模式（不可手动切换）：

   - 哼，还不奉上内核给本小姐：未检测到可用 Root（默认状态）
   - 你的身体可是本小姐的了哦：Magisk / KernelSU / APatch 等外部管理器已授予 Root
   - 乖，内核已经被本小姐收服了：已刷入倾城修补镜像并拿到内核级 Root
   - 哼，借你的内核用一用罢了：`ksud debug info` 报告 lkm / late-load，或外部提权工具提供临时 Root，**不创造漏洞**

   两种状态不再混用：「哼，借你的内核用一用罢了」是真实 Root 状态（旧称「越狱模式」）；「应用未安装」伪装页是设置页里的独立开关。模式判定只认本次 su 会话的实证（版本探测 / su 路径 / `@@LKM_INFO`）；若本次 su 会话来自已知外部管理器，则归到「你的身体可是本小姐的了哦」，不会因为设备上安装了管理器就把临时 Root 误判成寄生模式。该模式下隐藏会额外对各检测 App 下发 `non_root.umount_modules=true`（逐 App 回读确认），并保留 mountinfo / su 双侧检测口径。

    隐身（伪装页）规则：隐身下不主动检查更新、不弹普通弹窗 / Toast、不拉起 APK 安装；切到隐身会 dismiss 已跟踪的进度框与普通弹窗，并把在飞更新的回调 token 作废，后台结果不会再弹窗或安装。已发出的网络检查 / 下载请求不做 socket 级硬取消，下载完的 APK 只会落到 `update/` 目录且不会被安装；唯一刻意保留的窗口是伪装页的密码解锁框。

   兼容 DF / GhostLock 直接提权到倾城：在提权工具的 SU Manager 卡片选择倾城面具（`com.qingcheng.mask`），内核模块已信任倾城证书，Root 直接授予本应用，不要求另装 KSU / Magisk / APatch 管理器。若外部工具只把 Root 留在 shell（如月虹 `late-load --allow-shell`），则走标准 Shizuku / Stellar Binder 回退，借用该已提权 shell 并验证 `id -u = 0` 后进入「哼，借你的内核用一用罢了」。**不制造漏洞、不刷入攻击、不绕过 BL/FRP/企业锁。** 首次使用 Binder 回退需在月虹/Shizuku 管理器中给倾城授权一次 API 权限。

   提权信号改为事件驱动：外部工具可发送 `com.qingcheng.mask.action.ROOT_GRANTED` 显式广播（另有 `USER_PRESENT` / `BOOT_COMPLETED` 兜底），应用收到后立即刷新并跳回面具页；不在前台时静默检测并缓存结果。

   下方还有「临时 Root」快捷区：临时 root 隐藏 / 永久 root 隐藏（二选一预设，移植自原倾城一键隐藏的两套模块）、一键配置隐藏、环境自查、打开功能页。
2. **模块** —— 扫描 `/data/adb/modules`，解析 `module.prop`，支持启用/禁用、标记卸载、Action、详情、自定义图标；ZIP 安装前离线检查 `.ko` / KMI / WebUI / Zygisk。支持 KSU 风格 `updateJson` 更新检查：仅 HTTPS 代码托管地址、可选 SHA-256、下载后先做 ZIP 兼容性检查再确认安装；设置页提供自动检查开关。
3. **功能** —— 一键隐藏（FuseHide、Zygisk Next、HMA-OSS、内核级隐藏、Ommega、隐藏 BL）与环境自查，两个子标签页共存在同一页。
4. **设置** —— 全部隐藏能力以开关呈现：KSU 系（selinux_hide / mount_hide / kernel_umount）、内核 4 系（APatch/KernelPatch selinux_hide、FolkPatch Hide / Umount / 路径隐藏 / 内核伪装）、Magisk DenyList；另有云端地址、Root Shell、日志、版本检查与模块更新自动检查、密码修改。开关点击后立即显示目标位置，慢速 shell 工作静默执行并用短提示反馈；KSU 特性读取/保存放在诊断工具区，不作为隐藏按钮。
5. **超级用户** —— 独立页面，授权与排除列表分标签。授权/排除只走本会话 ksud 的 `profile get/set` JSON 接口，写后回读，绝不手写二进制 allowlist；不支持 profile JSON 的后端只提示，不写坏内核策略。「哼，借你的内核用一用罢了」下还能选择本地 `.ko`，经 `ksud insmod` 加载并要求加载前基线为空、加载后 `/proc/modules` 回读且返回码为 0 才报告成功；检测到其他面具接管本会话时不再显示该入口。

### 修补与安装

- **4 系全版本内核**：走 **LKM【加强版】**，即增强 `kpimg` + `kptools` 的通用内核注入链（解包 → 运行时解析符号 → 内核注入 → 重打包）。它不是 `insmod .ko` 模块，因此不受单个预编译模块 KMI 限制。
- **5 / 6 系内核**：走 **KSU 类 LKM【增强综合版】**。使用 KernelSU-Next v3.4.2 aarch64 `kernelsu.ko`，按 Android 代际 + 内核小版本精确匹配 KMI，经 `ksud boot-patch` 注入 ramdisk；没有精确匹配时自动回退通用 Boot 内核注入，绝不加载不匹配的模块。
- `libksud.so` 基于 KernelSU-Next v3.4.2 官方 ARM64 CLI，内置 8 个 KMI 的 `kernelsu.ko` 已按倾城证书 DER（SHA-256 `fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`）重建信任链；只用于 `boot-patch` ramdisk 注入、DF / GhostLock `late-load` 承接与 KSU 风格软重启；不安装 KSU 管理器 APK、不注入七公里苏 `sevenk.ko`、不创建另一套提权链。
- KSU `.ko` 注入前会按本版本固定 SHA-256 在设备端复验；目标分区必须显式为 `boot` / `init_boot` / `vendor_boot`，不依赖 ksud 猜测分区。输出镜像会校验魔数（`ANDROID!` / `VNDRBOOT`）、大小与 SHA-256，失败即阻断。
- KSU 类 LKM 覆盖 KMI：`android12-5.10 / android13-5.10 / android13-5.15 / android14-5.15 / android14-6.1 / android15-6.6 / android16-6.12 / android17-6.18`；4 系通用内核注入不依赖 `.ko`。
- **直接安装 / 安装到其他槽位**（需设备已 Root 且 BL 解锁）：二次确认、校验镜像魔数、**写入前自动完整备份原分区**、写回校验；不自动重启、不自动切槽。全新未 Root 设备必须用电脑 fastboot。

### 隐藏开关与后端边界

- **检测软件对标结论**：已按合集中的 AnyCheck / Applist Detector / APT / Holmes / Hunter / Luna / Magisk Detector / Maple / MemoryDetector / Momo / Native Detector / Native Test / Play Integrity / Ruru / SafetyNet / Chunqiu / Checker / 应用列表检测器 / 落叶等 APK 只读反编译，按检测向量下发配置。单纯配置能覆盖应用列表、安装来源、DenyList、FuseHide / FolkPatch 路径、Ommega 本地配置与启动属性；`TracerPid`、SELinux oracle、Zygisk 栈、BPF / netlink、Key Attestation 等只能依赖真实模块/内核能力，倾城不伪造通过结果。
- HMA-OSS 黑名单把 **20 个检测 App** 作为 scope，把 **20 个面具/管理器/隐藏工具包名**（Magisk、KernelSU、KSU Next、SukiSU、APatch、FolkPatch、MapleSU、倾城自身等）放到 `appList`，让检测 App 的 PackageManager 查询看不到它们；同时为检测 scope 打开安装来源伪装。模块 ID 不进 `appList`。
- KSU / SukiSU：`ksud feature check/set/save`，`unsupported` 与 `managed` 一律跳过，不声称已生效。
- KernelPatch / APatch / FolkPatch：写对应标记文件（`/data/adb/ap/selinux_hide`、`hide_service`、`umount_service`、`pathhide/enabled`、`uts_enable`），并兼容 FolkPatch 旧版 `/data/adb/.hide_*`、`/data/adb/fp/pathhide/enabled`。PathHide 会按检测 App UID 下发 su / 面具 / 模块路径，不写全局规则；Hide / Umount 额外调用 `fpd -hide` / `-umount` 立即生效。标记由对应后端在启动时接管，倾城不伪造内核能力。
- 启动属性：按 Checker / 落叶 / Chunqiu 等读取项设置 `ro.boot.flash.locked=1`、`ro.boot.verifiedbootstate=green`、`ro.secureboot.lockstate=locked`、`ro.boot.vbmeta.device_state=locked`；`resetprop` 只改可见值，不能伪造 Key Attestation / Play Integrity / SafetyNet 结果。
- 4 系 `selinux_hide` 需要 kernel ≥ 4.19 且 KernelPatch 实现支持；不同后端具体实现有差异，不能承诺对所有检测完全不可见。
- 未检测到对应后端（无 `apd` / `fpd` / `ksud` / `magisk`）时，开关只提示跳过，不会创建孤立标记。

### 临时 / 永久 Root 隐藏（二选一预设）

移植自原「倾城一键隐藏」应用的两套模块。面具页选择「临时 root 隐藏」或「永久 root 隐藏」后，按选中预设依次下载并刷入五个模块：

- **临时预设**（偏轻）：Zygisk Next → HMA-OSS → Zygisk-FuseHide → HMA UID Fake → Zygisk Assistant（`temp_1_zygisk.zip`、`temp_2_hma.zip`、`temp_3_fusehide.zip`、`temp_4_uidfake.zip`、`temp_5_assistant.zip`）。
- **永久预设**（含认证伪装）：Zygisk Next → HMA-OSS → Ommega → 隐藏 BL / KeyMint → Zygisk Assistant（`perm_1_zygisk.zip`、`perm_2_hma.zip`、`perm_3_ommega.zip`、`perm_4_keymint.zip`、`perm_5_assistant.zip`）。Ommega A 端 cloud ZIP `perm_3_ommega.zip` 固定 SHA-256 `e276d60e3d9be9c44f8787fbec2beb494d9053c397f236ab6a81615ec36012ef`；不内置 relay/token，装后重启再一键配置。
- 要求 Android 10+ 与已授权 Root（可来自外部提权工具的临时 Root / LKM 链路）。
- 从倾城官方 Gitee HTTPS 仓库（`z20121226/zzh` 的 `v2.0` Release）下载，每个 ZIP 按固定 SHA-256 校验；其他来源一律拒绝（模块脚本会以 Root 执行）。10 个资产均已在云端重新上传并回读核对哈希。
- 只使用唯一确认的活动后端安装模块；无法确认当前 su 归属时拒绝跨后端安装，不改动 boot 分区。KMI / 内核不兼容的模块直接阻断，中途失败会标记已装模块 `remove` 回滚。
- 重启后生效；在原生 Root 管理器删除对应五个模块即可恢复。
- 两条路线都不创建 Root，只是使用已经存在的 Root 授权。

### 隐身与密码

- **拨号盘密令已删除**，没有 `*#*#9527#*#*` / `*#*#70707#*#*` 入口。
- 默认解锁密码：`qingcheng`，可在设置页修改（A-Z/a-z/0-9，4–64 位）；留空保存表示「不修改」，不会偷偷恢复默认；密码只以 SHA-256 摘要保存在本地，默认密码可用但会提示建议更换，5 次错误后锁 30 秒且重启进程不重置。
- 设置页的「伪装模式（应用未安装）」独立于 LKM 模式；开启后再次进入应用只显示伪装页，在伪装页连点 7 次后输入密码恢复。
- 隐身模式不检查更新、不弹窗、不安装 APK；切换到隐身会作废在飞下载并清理弹窗。

### 检查更新

- 启动 App 时后台静默查询 Gitee 发布页（`releases/latest`），仅在发现更高版本时弹窗；同一版本 24 小时内不重复提醒，离线时不影响正常使用。
- 设置页底部也有「检查更新」按钮，可手动查询并立即下载安装。
- 下载只接受 `gitee.com` / `*.gitee.com` 的 HTTPS **443 端口**地址（含重定向后的最终地址），限制 100 MB 上限，只接受与 tag 对应的 `qingcheng-mask-v<版本>.apk`，校验 APK 魔数并与发布说明中**半角** `SHA-256:` 行、且与 tag / 精确资产名绑定的哈希比对（独立哈希与资产绑定哈希互相冲突也中止；发布新版本时务必同步更新该哈希）；安装使用应用内 `content://` Provider，Provider 在安装前再次核验同一份 APK 的 SHA-256，并只交给系统安装器，兼容 Android 7+。Android 8+ 需先授权「安装未知应用」。
- 升级安装时系统仍会校验签名，证书 SHA-256 必须一致，否则无法覆盖安装。

### v1.0.5 外部提权工具协议兼容

月虹 v1.7.1（`roro.stellar.yuehong`）与标准 Shizuku 使用不同的 Binder 协议；v1.0.5 同时支持两条通道，并只借用外部工具**已经提权**的 shell，不自行制造 Root：

- 原生 Stellar：token `com.stellar.server.IStellarService`、API 103、callback `com.stellar.server.IStellarApplication`、容器 `com.stellar.api.BinderContainer.e`、provider authority `<包名>.stellar`。
- Shizuku compat：token `moe.shizuku.server.IShizukuService`、API 13（失败回退 14）、容器 `moe.shizuku.api.BinderContainer.binder`、provider authority `<包名>.shizuku`，需 `moe.shizuku.client.V3_SUPPORT=true`。
- 两条通道都支持 `getBinder` 拉取与 `sendBinder` / `sendUserService` 推送；`getBinder` 传入非 null 的 Bundle，参数类型按容器判定，不靠调用方包名猜测。
- attach 成功不等于拿到 Root；桥接层始终以远程 `id -u = 0` 或真实 su/shadow shell 路径作为「LKM 模式」的实证依据。
- `nudge` 广播只是无声发现提示，不会自动授予任何权限；真正生效依赖管理器侧 binder 下发与用户已完成的授权。

### 附件对标取舍

对 `E:\工具\面具` 中的 APK 做了只读对标：CPU/MIDR、uname/build time、cmdline/bootconfig、AVC、maps、SUS mount、Kprobe hook、管理器 APK 自身隐藏等能力侵入性较高，本版本**不移植**。本次修复聚焦固定目标配置一致性、状态回读闭环与字母密码约束：

- HMA 配置以 `DetectCatalog.APPS`（20 个检测 App）+ `DetectCatalog.HIDE_MANAGERS`（20 个面具/管理器/隐藏工具）为目标源，`configVersion` 从内置配置读取，写入后回读校验 40/40；scope 固定覆盖 20 个检测 App，并开启安装来源伪装。
- 「规则完整性」与「本机已安装 n/20」分开显示；隐藏状态明确区分已生效 / 未生效 / 需重启 / 未安装 / 不支持 / 由模块托管。
- 伪装密码强制 A-Z / a-z 字母，默认 `qingcheng`；UI 输入过滤 + 存储层双层校验，留空不修改，失败锁持久化。

---

## 构建

需要 Windows + PowerShell + JDK + Android SDK build-tools（`aapt2` / `d8` / `apksigner`）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

历史产物（v1.0.8，旧签名方案，仅供存档）：`qingcheng-mask-v1.0.8.apk`

- SHA-256：`27AE4716C0E1B13B5885CB0B08BFC7F4E6DC8B5D9F683EC32D81A6C5B0E90E4E`
- 大小：`9,087,836` 字节（约 8.67 MiB）
- 签名：V1 / V2 / V3 全部通过，证书 SHA-256 `fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`

当前构建产物：`qingcheng-mask-v1.0.26.apk`

- versionCode：`27`
- versionName：`1.0.26`
- 签名：V1 + V2 only；V3 / V3.1 / V4 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`
- 证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`（与旧版本一致）
- 修复：刷入修补后镜像但面具识别不到——自有内核 Root 探针歧义兼容，live `ownKernelRoot` + 无管理器/外部提权时自动识别“工作中”并自愈安装标记
- 边界不变：仅改善 UID 定向环境视图/状态识别一致性；不改变游戏行为；不覆盖腾讯 ACE/FairGuard/NProtect/Maple 运行时完整性、反注入、硬件证明、服务端行为；PC Vanguard/EAC/BattlEye 不适用；KPM 真机仍 0/9；不伪造 TEE/硬件证明

当前已发布产物（倾城二改版）：`ReSukiSU_v4.2.0-rc3_35171-universal-release.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v4.2.0-rc3`
- Release ID `1409111`；`releases/latest` = `v4.2.0-rc3`；未向 GitHub 发布
- versionCode：`35171`
- versionName：`v4.2.0-rc3`
- 签名：V1 + V2 only；V3 / V3.1 / V4 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`
- 证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`
- universal 产物：`ReSukiSU_v4.2.0-rc3_35171-universal-release.apk`，大小 `10,830,606` 字节
- SHA-256: `6e2f6c35492a2f669e70546e531999bb3484c9160b790f70aab2c002690d2dd0`
- 同 Release 另附 arm64-v8a / armeabi-v7a / x86_64 三个 ABI 包，使用同一证书签名
- 新增 4 系（3.x/4.x）面具内 boot / init_boot 修补：嵌入 qc-hide KPM（pre-kernel-init），按 UID 过滤 statx / getdents64 / mountinfo；修补前强制检查 CONFIG_KALLSYMS=y，注入后回读 qc-hide 嵌入项
- 刷入按文件名自动识别 boot / init_boot，绑定分区与 SHA-256，写入前备份、写入后字节比对
- 5/6 系保持原有 KernelSU 流程，不启用 4 系修补
- KPM 真机仍 0/9；结构回读不代表游戏通过或硬件证明伪造

上一版已发布产物：`qingcheng-mask-v1.0.23.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.23`
- SHA-256: `44bb925db1ab980137f6ce176cc71dc949f1dd5e8f1ffc9c78f2b33c161029d0`
- 大小：`14,126,415` 字节（约 13.47 MiB）
- 签名：V1 + V2 only；V3 / V3.1 / V4 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`
- 证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`（与旧版本一致）
- 已推送 Gitee `origin/master`（代码 commit `f5eb3e9`）、tag `v1.0.23`，Release ID `1386581` / 附件 ID `3904066`；未向 GitHub 发布
- 发布说明原始字节校验：正确 UTF-8、只有一个半角 `SHA-256:`、无全角冒号、无 `\u` 双重转义，并包含精确资产名与 versionCode 24
- 直链重新下载 `14,126,415` 字节 / SHA-256 与本地一致，`releases/latest` = `v1.0.23`
- 新增：超级用户独立页 / 排除列表、KSU 风格模块更新、悬浮透明底座、设置开关即时反馈、LKM `.ko` 加载、模式文案更新
- 修复：超级用户页会话探测去重、`.ko` 加载前置基线与临时文件清理、模块自动检查闩锁与更新 ZIP 检查、开关触摸目标、排除列表 `use_default` 判定
- 真机验证：KPM 仍 0/9；所有“生效”回读仅表示结构状态，不代表游戏通过或硬件证明伪造

更早发布产物：`qingcheng-mask-v1.0.22.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.22`
- SHA-256: `66f760c3f81685ae2f1533d57fe1f766589e0a8b54579e7eedc13afeda9d9bf3`
- 大小：`14,110,031` 字节（约 13.46 MiB）
- 签名：V1 + V2 only；V3 / V3.1 / V4 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`
- 证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`（与旧版本一致）
- 已推送 Gitee `origin/master`（代码 commit `febb8a0`）、tag `v1.0.22`，Release ID `1383429` / 附件 ID `3885677`
- 发布说明原始字节校验：正确 UTF-8、只有一个半角 `SHA-256:`、无全角冒号、无 `\u` 双重转义
- 直链重新下载 `14,110,031` 字节 / SHA-256 与本地一致，`releases/latest` = `v1.0.22`；未向 GitHub 发布
- 新增：设置页「外观 · 自定义背景图」，选择本地图片后只复制到 App 私有目录；恢复默认退回内置猫咪背景。图片不联网、不上传，解码失败或超过 12 MiB 时保留原背景
- 修复：raw 名单对齐、KP 版本探测、SuperKey、KPM 失败回滚/状态门禁、脚本注入面、FuseHide 临时文件、Root 信号鉴权、HMA profile 合并与多项复查项（详见 v1.0.22 变更；未覆盖项见已知限制）
- 真机验证：0/9。KPM status 未回读达标前不得写「已生效」；缺口清单见 `kpm/HOOK-GAPS.md`

更早版本已发布产物：`qingcheng-mask-v1.0.21.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.21`
- SHA-256：`41d454abe46db7d213b06302bc962746ce1edb69991ac633330c49607b2f1f44`
- 大小：`14,101,839` 字节（约 13.45 MiB）
- 签名：V1 + V2 only；V3 / V3.1 / V4 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`
- 证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`（与旧版本一致）
- 已推送 Gitee `origin/master`（代码 commit `234d74b`、文档 commit `503d98f`）、tag `v1.0.21`，Release ID `1382906` / 附件 ID `3884145`
- 发布说明原始字节校验：正确 UTF-8、只有一个半角 `SHA-256:`、无全角冒号、无 `\u` 双重转义
- 直链重新下载 `14,101,839` 字节 / SHA-256 与本地一致，当时 `releases/latest` = `v1.0.21`；未向 GitHub 发布
- 新增资产：`assets/patch/qc-hide.kpm`（`45515d82…`）、`assets/patch/qc_props.sh`（`5d0695d0…`）、`lib/arm64-v8a/libqckpmctl.so`（`c98514c8…`），均已写入 `build.ps1` 门禁
- 真机验证：0/9。KPM status 未回读达标前不得写「已生效」；缺口清单见 `kpm/HOOK-GAPS.md`

上一版已发布产物：`qingcheng-mask-v1.0.20.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.20`
- SHA-256：`944b7aefca3644c470bf9a1effc877c1d025862217ddc041485720112a99a815`
- 大小：`14,077,049` 字节（约 13.43 MiB）
- 签名：V1 + V2 only；V3 / V3.1 / V4 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`
- 证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`（与旧版本一致）
- 已推送 Gitee `origin/master`（commit `8e844b7`）、tag `v1.0.20`，Release ID `1382297` / 附件 ID `3881918`
- 直链 HEAD `200` / `14,077,049` 字节，重新下载 SHA-256 与本地一致，`releases/latest` = `v1.0.20`；未向 GitHub 发布

上一版已发布产物：`qingcheng-mask-v1.0.19.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.19`
- SHA-256：`e8288730e8637b932befb57f2e36ec8fbe015d9b68024e35504b09f732486154`
- 大小：`14,072,953` 字节（约 13.43 MiB）

上一版已发布产物：`qingcheng-mask-v1.0.18.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.18`
- SHA-256：`3f9ec913f10a5a267f9741e4ee771e00b37fc4255df2bc846ee6b14b9f1d8793`
- 大小：`14,068,857` 字节（约 13.42 MiB）
- 签名：V1 + V2 only；V3 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`

更早版本已发布产物：`qingcheng-mask-v1.0.17.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.17`
- SHA-256：`ba1e6b9203cc1af12b9a28378dd2639b719e3106358b3f58ae09721aab85fef6`
- 大小：`14,064,761` 字节（约 13.41 MiB）
- 签名：V1 + V2 only；V3 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`

**推荐用法（最强反检测 = 物理隔离）**：A/B 双槽，一个槽 stock、一个槽本方案修补镜像，重检测场景（春秋 / Maple / Play Integrity / 银行 / 游戏）用 `fastboot set_active` 切到 stock 拿真·未改环境，要 Root 再切回 patched 槽；代价是每次切换一次 fastboot + 重启。专机专用（强检测 App 放未改设备）成本最低。切到 stock 槽后 App 落「未安装 / 寄生」是预期行为，不假装「工作中」。详见 `DELIVERY.md`。

更早版本已发布产物：`qingcheng-mask-v1.0.16.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.16`
- SHA-256：`87f22ea1c2cab5a631188f6c81d1497ddd0f5f0e904cd85b14cb9a4f41c4f4f2`
- 大小：`14,040,185` 字节（约 13.40 MiB）
- 签名：V1 + V2 only；V3 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`

更早版本已发布产物：`qingcheng-mask-v1.0.15.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.15`
- SHA-256：`de53a699b8647ac6461fcdf6fadf39b315ab0fef118208cfd8e683e90d636731`
- 大小：`14,036,089` 字节（约 13.39 MiB）
- 签名：V1 + V2 only；V3 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`

更早版本已发布产物：`qingcheng-mask-v1.0.14.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.14`
- SHA-256：`9143c8af348e0927fe2d6d0ef10dc5c1a6ac13cad45fde62bfeec781b0b68d0c`
- 大小：`14,036,089` 字节（约 13.39 MiB）
- 签名：V1 + V2 only；V3 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`

更早版本已发布产物：`qingcheng-mask-v1.0.13.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.13`
- SHA-256：`f15b005e036cf28c84b7065a7d33bc34e23a66f9533b365c583bca08d6819669`
- 大小：`14,036,089` 字节

更早版本已发布产物：`qingcheng-mask-v1.0.12.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.12`
- SHA-256：`58a73515c796fd43aec9825913d2587f0d39a8a1fb849ef9e086894889eabf25`
- 大小：`14,031,993` 字节

更早版本已发布产物：`qingcheng-mask-v1.0.11.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.11`
- SHA-256：`aa9bcb2dd11fc2811389200eb676cfc6b4ec1a7a31b835e651c3a285aeb68fe1`
- 大小：`14,031,993` 字节

更早版本已发布产物：`qingcheng-mask-v1.0.10.apk`

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.10`
- SHA-256：`cefde87de66e1c777373e9a89491ddbdeb7cfbe3b75ce91069698f6879a3dfe1`
- 大小：`10,206,180` 字节（约 9.73 MiB）
- 签名：V1 + V2 only；V3 已关闭。KernelSU-Next 内核的 `check_v2_signature()` 只接受签名块 pair `0x7109871A` 与 `0x42726577`，v1.0.9 因带 V3 pair `0xF05368C0` 未被内核承认。
- 证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`（与旧版本一致）
- `v1.0.9` 未发布：commit/tag 保留但不再创建 Release；原候选不应刷入。
- 旧本地候选 `qingcheng-mask-v1.0.6-lkm.apk` / `qingcheng-mask-v1.0.6-lkm-k40.apk` / `qingcheng-mask-v1.0.6-hidetargets-verify.apk` / `qingcheng-mask-v1.0.6-detect-targeted-verify.apk` 已作废。

### v1.0.26 变更

1. **修补镜像识别修复**：修复“刷入了修补后的镜像，但面具识别不到”。`RootManager` 在 ksud/apd 版本探针可用但 su 路径提示歧义时仍识别自有内核 Root；`StealthManager` 在 live `ownKernelRoot` 且无已知管理器/外部提权时自动归为“工作中”，并自愈内核安装标记，兼容 fastboot 刷入或应用数据清除后的识别。
2. **边界不变**：仅改善 UID 定向环境视图/状态识别一致性；不改变游戏行为；不覆盖腾讯 ACE/FairGuard/NProtect/Maple 运行时完整性、反注入、硬件证明、服务端行为；PC Vanguard/EAC/BattlEye 不适用；KPM 真机仍 0/9；不伪造 TEE/硬件证明。
3. **版本与产物门禁**：versionCode 26 → 27 / versionName 1.0.25 → 1.0.26；完整重建；签名 V1 + V2 only；V3/V3.1/V4 false。

### v1.0.25 变更

1. **Ommega 融入云端永久隐藏**：`perm_3_ommega.zip` 替代永久 TrickyStore++；pinned SHA-256 `e276d60e3d9be9c44f8787fbec2beb494d9053c397f236ab6a81615ec36012ef`。
2. **Ommega 一键配置**：本地修软链 + 按 key 写 remote/url/token/device_id + 备份 + 同解析器回读；不内置 token、不连 relay、不伪造 TEE；Ommega 只读校验不额外触发 pendingReboot，整链仍按必做完成情况处理。
3. **移除永久 TrickyStore++**：删 `perm_3_ts.zip`、TS config 写入/互斥/状态与 `applyTrickyStore`。
4. **越狱/LKM DF 检测修复**：DF/DirtyFrag/DFSU/DFRoot staged su/ksud 痕迹与路径识别，不改变能力边界。
5. **页面布局硬化**：页 1 “未安装” stretch + 多页布局约束。
6. **版本与产物门禁**：versionCode 25 → 26 / versionName 1.0.24 → 1.0.25；APK SHA-256 `7f39e7d5c2aac9d8ab6e7184c9a8c1014d4cf5b7c1876cfb31ab8707bed35510`，大小 `14,130,511` 字节；签名 V1 + V2 only；KPM 真机仍 0/9。

### v1.0.24 变更（已发布）

1. **KSU 模块挂载开关**：设置页新增「KSU 模块挂载（打开）」，勾选表示内核 `umount_modules=0`，非 Root 进程保留模块挂载视图；关闭则写 `1`。每次下发都用 `ksud feature get umount_modules` 回读，失败或不支持时自动回滚开关，偏好默认打开。
2. **一键隐藏一致性**：内核隐藏步骤不再把 `umount_modules` 强制设为 `1`，改为写入用户偏好值、`feature save` 落盘并回读；同时写入独立 `ksu_modules_open` 待重启位，只有实际重启后回读与偏好一致才清除该位。
3. **旧版本纠正与竞态修复**：升级后首次拿到 Root 时后台检查一次 `umount_modules`，把 v1.0.23 遗留的 `1` 纠正为 `0` 并回读；开关偏好与待重启位只在带序号校验的最新命令回写，慢速旧命令不会覆盖新选择；偏好与内核回读分开显示，非 KSU 后端显示「未知」而非「关闭」。
4. **Profile 与游戏门禁一致性**：撤销 Root 授权时，模块挂载打开状态下只写 `non_root.use_default=true`，不再附带 `umount_modules=true`；LKM 逐 App 加固与超级用户页手动加固在模块打开时不下发，关闭模块开关后才恢复原有路径，仍走 JSON profile 并回读。内置游戏进程存活时拒绝切换模块挂载，启动纠正同样遵守该门禁；不改变游戏行为或服务端判定。
5. **版本与产物门禁**：versionCode 24 → 25 / versionName 1.0.23 → 1.0.24；APK SHA-256 `b958483e9ce03c480c13db89bddf4eefbc128a8b79609f1a4b1a06d50f3dfb32`，大小 `14,130,511` 字节；新增构建期开关与状态回读守卫，签名方案与证书不变。
6. **边界与发布**：本项目改善 Android 环境视图一致性（路径、包可见性、部分挂载/stat 视图），不保证通过任何具体游戏反作弊；腾讯 ACE / FairGuard / NProtect / Maple 的运行时完整性、反注入、硬件证明、服务端行为不覆盖；PC 端 Vanguard / EAC / BattlEye 完全不适用。KPM 真机验证仍 0/9；发布说明只有一个半角 `SHA-256:`，未向 GitHub 发布。

### v1.0.23 变更（已发布）

1. **超级用户独立页**：导航从四页扩为五页，授权与排除列表分标签；走 KSU `profile get/set -` JSON 并回读确认，排除列表按 `non_root.use_default=false && umount_modules=false` 判定，批量加固不覆盖用户显式排除；全程不手写二进制 allowlist。
2. **模块更新**：按 `module.prop` 的可选 `updateJson` 检查 `versionCode` 更新，仅接受 HTTPS 代码托管地址，可选 SHA-256；下载后先做 `.ko` / KMI / WebUI / Zygisk 兼容性检查，再显示单次确认；安装仍复用统一模块安装链；设置页新增模块自动检查开关。
3. **外观与交互**：底部导航改为悬浮半透明底座，背景亮度略降；重启入口加大、菜单行更紧凑；开机自启等开关缩小但保留 44dp 触摸目标；设置开关点击后立即显示目标位置，慢速 shell 静默执行并用短 Toast 反馈。
4. **LKM `.ko` 加载**：超级用户页在「哼，借你的内核用一用罢了」下可选本地 `.ko`，经 `ksud insmod` 加载；要求加载前 `/proc/modules` 基线为空、加载后回读到模块且返回码为 0，已加载模块不算本次成功；临时文件在取消、伪装和生命周期结束时清理。
5. **模式文案**：未安装 / 寄生 / 工作 / LKM 分别改为「哼，还不奉上内核给本小姐」「你的身体可是本小姐的了哦」「乖，内核已经被本小姐收服了」「哼，借你的内核用一用罢了」；已知外部管理器接管本次 su 会话时归到寄生文案，不再误报 LKM。
6. **版本与产物门禁**：versionCode 23 → 24 / versionName 1.0.22 → 1.0.23；APK SHA-256
   `44bb925db1ab980137f6ce176cc71dc949f1dd5e8f1ffc9c78f2b33c161029d0`，大小
   `14,126,415` 字节，签名方案与证书不变；发布说明绑定精确资产名、versionCode 24 与该哈希。
7. **诚实边界**：本项目改善 Android 环境视图一致性（路径、包可见性、部分挂载/stat 视图），不保证通过任何具体游戏反作弊；腾讯 ACE / FairGuard / NProtect / Maple 的运行时完整性、反注入、硬件证明、服务端行为不覆盖；PC 端 Vanguard / EAC / BattlEye 完全不适用。能力仅限 UID 定向环境视图融合，不修改游戏行为、不绕过服务端风控、不伪造真实 TEE/硬件证明；TracerPid、inline-hook 自检与行为检测不覆盖。KPM 真机验证仍 0/9，所有“生效”回读仅表示结构状态。
8. **发布状态**：代码 commit `f5eb3e9` / tag `v1.0.23` 已推送 Gitee，Release ID `1386581` / 附件 ID `3904066`，发布说明只有一个半角 `SHA-256:`，直链重新下载哈希一致，`releases/latest` = `v1.0.23`；未向 GitHub 发布。4 系 kpimg/kptools 刷 boot 路线未实施。

### v1.0.22 变更（已发布）

1. **自定义背景图**：设置页新增「外观 · 自定义背景图」入口，选择本地图片后复制到
   `filesDir/custom_background.img`；`AppUi.background()` 优先使用自定义位图并沿用居中裁剪与白色蒙层。
   图片只存 App 私有目录，不联网、不上传；写入前验证可解码、边长不超过 8192、大小不超过 12 MiB，
   原子替换，失败保留原背景；「恢复默认」退回内置猫咪背景。
2. **版本与产物门禁**：versionCode 22 → 23 / versionName 1.0.21 → 1.0.22；APK SHA-256
   `66f760c3f81685ae2f1533d57fe1f766589e0a8b54579e7eedc13afeda9d9bf3`，大小
   `14,110,031` 字节，签名方案与证书不变。`build.ps1` 把两份 raw 名单、native 源码哈希与
   二进制哈希成对绑定，源码变动但资产未重编会直接失败。
3. **raw 名单与目标域**：`res/raw/fusehide_config.sh` 与 `res/raw/hma_config.json` 移除永不存在的
   `com.byxiaorun.detector`，补入 Key Attestation；FuseHide 运行时从 `DetectCatalog.allPackages()`
   注入游戏与本地自定义目标，HMA 合并时同步写入 appList 与 scope。
4. **KernelPatch 版本兼容**：`qc_kpmctl.c` 用一次 HELLO 识别 ABI，再用
   `SUPERCALL_KERNELPATCH_VER`（0x1008）查询真实 KP 版本并在输出里记录 `kpver`；不再暴力探测，
   旧 ABI 保留。哈希 `41e5800b7fae3695ed0f074b8a2c0b05a3f919f4dcdc111f005ae2fc5edc9c7f`。
5. **SuperKey**：设置页新增 KPM SuperKey 输入；KPM 控制链、status 回读与自身修补 boot 都使用当前配置值，
   空值恢复内置默认，非法值拒绝。密钥只存 App 私有目录，不回显、不上传。
6. **KPM 完整性与失败回滚**：`qc-hide.kpm` 重编为 `43288e75595d10316dc950be9215271f24e89571448ce94a69618ba862e878af`
   （20,208 字节，源码 `29c57bb1e4835f2361762d933387903188472f0ff36e7bbd831f8e52ad3834f8`）。
   statx before/after 用私有 owner-tagged slot 避免共享 fargs->local 被同链 KPM 覆盖；UID 列表
   malformed 则整体拒绝并在 set_uids 一次性发布；getdents64 钳制 count/ret、统计 `filter_err`、全过滤时
   保留占位 dirent 不再截断目录；CTL0 copy 失败返回 EFAULT；任一 hook 安装失败则全部回滚并清零状态位；
   mountinfo 只在 4.x 安装，5.x/6.x 与 RANDSTRUCT 显式降级。状态卡文案为「status 达标（视图层）」。
7. **状态与一键链口径**：效果读取失败必须保留为失败，不再把空探测渲染成「仍可见」；配置计数统一使用
   完整配置集而不是本机已安装数；`allEffective()` 不再把 KPM 计入检测视角绿灯或清除待重启；
   KPM 硬前置缺失按「跳过」处理，不计失败也不算生效；待重启只由真实配置写入触发。
8. **Root 信号与开机复查**：boot 服务用 App 私有 token 鉴权，不依赖 API 34 `getSentFromUid()` opt-in；
   token 文件原子写入；USER_PRESENT / 显式广播仍有来源校验；开机复查带节流，无待复查项不写「全部生效」。
9. **脚本注入面与 HMA**：`flash_image()` 去 eval 并校验 gzip 源；`boot_patch.sh` 传递当前配置的 SuperKey 并校验契约、
   写入 `ori.img.sha256`/`ori.img.slot`；`boot_unpatch.sh` 校验 SHA/slot/magic 才回刷；
   KsuGrant JSON 行补换行；HMA 选最高 configVersion 的活跃 profile、合并到 `max(existing+1, builtin)`、
   空格宽容解析、结构回读要求目标在 appList 与 scope 各出现一次，合并失败前不写盘；
   FuseHide 临时文件移入 App 私有目录并用内核随机后缀、拒绝符号链接，属主/SELinux 修复失败即报错。
10. **去 awk 依赖**：UID 去重 / CSV 与 UmountPATH 去重改纯 POSIX shell，minSdk 24 上缺 awk 的
    toybox 不再让 KPM 永远跳过。
11. **诚实边界与能力上限**：本项目改善 Android 环境视图一致性（路径、包可见性、部分挂载/stat 视图），不保证通过任何具体游戏反作弊；
    腾讯 ACE / FairGuard / NProtect / Maple 的运行时完整性、反注入、硬件证明、服务端行为不覆盖；
    PC 端 Vanguard / EAC / BattlEye 完全不适用。
    能力仅限 UID 定向的环境视图融合：包可见性、路径、挂载、部分 syscall 视图、Keystore/证明链配置；
    不修改游戏行为、不绕过服务端风控、不伪造真实 TEE/硬件证明，也不覆盖 TracerPid、inline-hook 自检、行为检测。
    KPM 真机验证仍 0/9；所有「达标」只指结构回读，不等于真机通过或硬件证明伪造。
12. **发布状态**：代码 commit `febb8a0` / tag `v1.0.22` 已推送 Gitee，Release ID `1383429` /
    附件 ID `3885677`，发布说明只有一个半角 `SHA-256:`，直链重新下载哈希一致，
    `releases/latest` = `v1.0.22`；未向 GitHub 发布。4 系 kpimg/kptools 刷 boot 路线未实施。
13. **发布前复查修复**：HMA 配置合并把管理器包同时写入 `appList` 与 `scope`，避免必做步骤因
    `MISS=20` 假失败；FuseHide 配置计数改用自身目标域，不再把管理器计入分母；
    SuperKey 文案与代码统一为「KPM 回读和自身修补 boot 都使用当前配置值」。
14. **二次复查修复**：`qc_hide.c` 拒绝 `1000abc` 一类畸形 UID token，5.x/6.x 与缺符号时
    `mountinfo` 干净降级并保留 statx/getdents hook；owner-tag 槽位碰撞按「不改视图」处理，
    注释不再谎称加 preempt-disable。重编 KPM `43288e75…`（20,208 字节）。
    HMA 的 `configVersion` 解析/重写/回读统一容忍空格，profile 选择先校验结构。开机脚本每次
    重试都重读 App 当前 token，避免 token 轮换后永久失效。FuseHide `am force-stop` 失败即中止；
    开机复查文案改为「视图层判定达标，真机仍待确认」。
15. **全面复查修复**：`KsuGrantManager.supported()` 只要求合法 JSON 且含 `allow_su`，
    不再把 `non_root` 这一单 App 状态误当作后端能力，避免 root-granted 的自身 profile
    让 LKM 逐 App 加固永久 no-op。HMA 改为解析 JSON 语义：`mergeHmaConfig` 直接读写
    `templates`/`scope`，状态计数只统计 scope 真正应用且包含目标的模板（含 `extraAppList`），
    写入前后都做语义回读；优先取 HMA 管理器自身活动配置为来源，多 profile 时明确提示而非
    静默选最大版本。`qc_hide.c` 空白占位项清零 `d_ino`/`d_type`，不再泄露 inode/类型。
    `verify-kpm.py` 增加 ELF 节表边界断言与可选 SHA pin 比对。伪装密码改为 SHA-256 摘要
    存储并允许字母数字 4–64 位（空值仍表示不修改）；新安装 SuperKey 本机随机生成并持久化，
    已装内核 Root 的老设备沿用旧值。修正 `boot_patch.sh` 无引号 `[ $(...) ]`、文档过期口径，
    并把旧 APK 归档到 `dist/archive/`。

### v1.0.21 变更（已发布）

1. **目标域拆分**：`DetectCatalog` 新增 20 个内置游戏目标（含《三角洲行动》），
   `allPackages()` / UID 解析 / PathHide `QC_UIDS` / HMA 共用同一集合；
   `HideManager` 的 HMA「已配置数量」把游戏与自定义目标计入，不再只算固定检测 App + 管理器。
2. **门控补齐**：补入 `io.github.vvb2060.keyattestation`（Key Attestation 1.8.3，Ommega 可补位）；
   Ruru 真实包名 `icu.nullptr.applistdetector` 与 Applist Detector 同包，改为别名去重，
   不再留下永不命中的 `com.byxiaorun.detector`。
3. **qc-hide KPM 入链**：`assets/patch/qc-hide.kpm` + 静态 PIE `libqckpmctl.so` 走 supercall
   CTL0 `status` 回读；只有 `statx/getdents/compat_statx/compat_getdents/mountinfo` 全为 1、
   无 WARN、KALLSYMS 可读且无 RANDSTRUCT 才标「status 达标（视图层）」。`RANDSTRUCT` / 8 UID 上限 /
   `newfstatat`、`openat` 未实现均显式降级。
4. **残留路径与属性卫生**：补 ACE/春秋常见 su 落点、外挂数据目录；`qc_props.sh` 只从
   `build.prop` 恢复白名单属性并清理 `ro.magisk.version`，不碰 `ro.boot.*` 启动证明属性，
   不清零属性区空洞；adb/fastboot 默认不隐藏，需显式 opt-in。
5. **诚实边界**：`CheckPage` / `SettingsPage` / `HidePage` / `MainActivity` 同步三条口径：
   本项目改善 Android 环境视图一致性（路径、包可见性、部分挂载/stat 视图），不保证通过任何具体游戏反作弊；
   腾讯 ACE / FairGuard / NProtect / Maple 的运行时完整性、反注入、硬件证明、服务端行为不覆盖；
   PC 端 Vanguard / EAC / BattlEye 完全不适用。`kpm/HOOK-GAPS.md` 登记 openat/read 与
   `/proc/net` 等未覆盖项的实施清单。
6. **发版门禁**：`build.ps1` 增加 `qc-hide.kpm` / `qc_props.sh` / `libqckpmctl.so` 三项存在性与
   SHA-256 断言；versionCode 21 → 22 / versionName 1.0.20 → 1.0.21；APK SHA-256
   `41d454ab…`，大小 `14,101,839` 字节，签名方案与证书不变。
7. **发布状态**：commit `234d74b` / `503d98f`、tag `v1.0.21` 已推送 Gitee，Release ID
   `1382906` / 附件 ID `3884145`，发布说明只有一个半角 `SHA-256:`，直链重新下载哈希一致，
   当时 `releases/latest` = `v1.0.21`；未向 GitHub 发布。4 系 kpimg/kptools 刷 boot 路线需要单独点头，本版本不实施。

### v1.0.20 变更（已发布）

1. **KSU 风格自由授权**：模块页新增「KSU 超级用户授权」，像原生 Superuser 一样列出已安装应用，开关走本会话 `ksud profile get <pkg>` / `profile set -` 的 JSON 接口，写后回读；排除本包名，过滤系统应用与非法包名。不支持 profile JSON 的后端只提示并关闭入口，**绝不手写二进制 allowlist**。上游 KernelSU / SukiSU 没有 `allowlist` CLI；KernelSU-Next 3.4+ / dev（及 SukiSU 同等实现）才有 `profile get/set`，其中 `stored` 只读、`allow_su=true` 必须带 `root`、`false` 必须带 `non_root`，本实现按此口径构造。
2. **临时 / 永久 root 隐藏二选一预设**：两套各 5 个模块，按固定顺序下载 → 校验 pin SHA-256 → 只用唯一确认的活动后端安装 → 回读模块状态；中途失败只把已装模块标记 `remove` 做回滚，不谎称已卸载。云端 `z20121226/zzh` 的 `v2.0` Release 已补齐 10 个 ZIP 资产（`perm_5_assistant.zip`、`temp_4_uidfake.zip`、`temp_5_assistant.zip` 为本次新上传），全部重新下载回读哈希与 pin 一致。
3. **「越狱模式」改名 LKM 模式**：Root 状态脚本新增 `@@LKM_INFO`，采集 `ksud debug info` 的 lkm / late-load 证据，结合外部提权、Binder 回退与 late-load 移交统一进入 LKM 模式；软重启与重启提醒全部改 LKM 口径，界面/源码不再有当前生效的旧称文案（历史版本变更记录中的「越狱」保留原样，指同一状态）。
4. **LKM 增强隐藏**：一键隐藏与模块页显式的「LKM 逐 App 隐藏增强」按钮，把检测 App 的 non_root profile 写成 `umount_modules=true` / `allow_su=false`，已有 Root 授权的应用保持不变；每个包写入后逐项 `profile get` 回读确认，结果按「回读确认数」报告。该计数是 profile 配置回读，**不是检测视角的 mountinfo / AVC / 检测 App 视图生效证明**；本机无真机，未做 `statx/getdents/mountinfo/AVC` 真机回读，不宣称已生效。
5. **Bug 审计修复**：隐藏页安装按钮改按 pinned 资产名精确查找，不再依赖 `CloudManager.FILES` 数组顺序（顺序调整也不会装错 ZIP）；删除无调用者且仍描述旧三模块流程的 `TempRootManager`；修正一处「授权增删请用原生管理器」与新 KSU profile 入口矛盾的提示。
6. **约束不变**：签名仍 V1 + V2 only / V3/V3.1/V4 false、证书摘要不变；不 force-stop 倾城；默认解锁密码 `qingcheng` 不强制改，空密码保存视为「不修改」；TOFU 首信任窗口写入前拒绝执行未校验脚本；升级模块后 PIN 不匹配提示删除 `/data/adb/qc_keymint_script.sha256` 后重试；第三方 KPM `selinux_hook`、`Nohello` 不默认嵌入；不换整内核、不用别机 GKI/SUSFS 预编译内核。
7. **版本与资产守卫**：versionCode 20 → 21 / versionName 1.0.19 → 1.0.20；APK SHA-256 `944b7aef…`，大小 `14,077,049` 字节，签名方案与证书不变。

### v1.0.19 变更（已发布）

1. **后端与版本探针**：Magisk / KernelSU / APatch 的路径探测与版本探针共用同一清单并补 `command -v` 兜底；只有唯一确认的活动后端才允许安装模块。残留提权工具文件不再把本地管理器 Root 误判成「越狱模式」。
2. **stdin 回退**：先用 8s 短探针确认通道，再把调用方完整超时预算（刷写为 600s）交给真正的命令；不会 8s/10s 腰斩 dd，也不会让 25 个假候选各吃 600s。Shizuku 与直接 su 两条回退线同口径。
3. **非零退出码**：`Shell.bridgeUsable()` 与 `ShizukuBridge.remoteUsable()` 都认真实 shell 退出码；设计内 `exit 2`（跳过）/ `RC=1`（部分失败）不再被改写成 `EXEC_ERROR`，真实日志保留。
4. **模块扫描**：超时 / 输出不完整显示「模块列表未验证（扫描超时）」并可重试，不再谎报「还没有模块」；Root 撤销/恢复清 `loading` 并用 generation 作废旧回调，列表不再锁死。
5. **UmountPATH**：去重后写临时文件再 `mv` 原子替换；写入失败、条目不足都置 `RC=1`，超时被 kill 不会留下空表。
6. **Ommega PIN**：首次写入失败或回读不一致直接 `exit 1`，TOFU 未落盘不再继续报成功。
7. **一键生效判定**：`fp_spoof` 纳入全量实证检查；单开它且检测视角不成立时不再误报生效。
8. **KPM 口径**：`qc-hide` 修 getdents64 `argn(1)/argn(2)`、compat 号 217（旧 220 实为 `madvise`）、compat 独立解绑、statx before-hook 捕获消除 TOCTOU、`copy_to_user` 返回值与 UID 溢出；重编产物 `45515d82…` 仅完成结构校验，真机 0/9 未验证，**不进 APK、不计入 4 系评分**（此句仅适用于 v1.0.19；v1.0.21 起该 KPM 已入 APK 并有哈希门禁，但仍不计入 4 系评分）。
9. **缓存与串行**：本地/云端模块 ZIP 在所有成功与取消路径删除临时文件；安装统一由 `INSTALL_BUSY` 串行，取消令牌覆盖安装回调；HMA 配置用 `grep -F` 精确匹配包名、括号配对失败不再写坏 JSON。
10. **其他确认项**：开机广播等 `result=1` 才停、重启 DONE0 不再误判失败、错误文本只在受保护命令区扫描、图标原子写、备份文件名带 PID 防秒级覆盖、刷写确认槽位=执行槽位、mountinfo 全字段采集、PatchEngine 路径边界校验。
11. **版本与资产守卫**：versionCode 19 → 20 / versionName 1.0.18 → 1.0.19；APK SHA-256 守卫同步为 `e8288730…`，签名方案与证书不变。

> 已知遗留（未修，位于 `assets/patch/` 且无 Java 调用者）：`util_functions.sh:install_apatch()` 只传 1 个参数给 `boot_patch.sh`，以及该脚本复用 cwd 中陈旧 `kernel`/`ori.img`。本版本不触碰这些资产，哈希守卫不变；手动调用需自行在干净目录传齐 `<superkey> <bootimage> <flash_to_device>`。

### v1.0.18 变更（已发布）

1. **UmountPATH 写入修正（严重）**：`DetectCatalog.umountPathScript()` 外层目标改存 `TARGET`、内层模块扫描改用 `mp`，不再用内层 `for f` 覆盖目标路径。此前去重后的路径表会写进最后一个模块的 `module.prop`，真正的 `/data/adb/ap/UmountPATH` / `/data/adb/fp/UmountPATH` 从未更新；现在 v1.0.17 宣称的「每次下发从 mountinfo 动态重写」才真正成立，也不再破坏模块元数据。
2. **Ommega 本地配置收口**：token 校验改用 `indexOf('\r'/'\\n')`，两个以上换行不再绕过；备份 `cp -a` 后对 `.bak.*` 也 `chmod 600`；手工放的「诱饵普通文件」只在真路径不存在时迁移，真路径已有配置时另存 `.decoy.bak.*`，绝不反向覆盖真配置；三元提醒加括号分组；状态脚本计数器不再与配置路径共用 `$C`。
3. **Binder 通道验真**：`ShizukuProvider` 不再把可抢注的 normal 级 Shizuku API 权限当身份，改为「包名 + 签名证书 SHA-256」双白名单（官方 Shizuku `268b5590…`，月虹 Stellar `1a60ac1c…`；两枚摘要已分别用官方 v13.6.0 APK 与月虹 v1.1 / v1.0.19 APK 经 `apksigner --print-certs` 实测核对，不会误拒合法管理器）；stdin 回退分支必须在同一 su shell 里 `id -u = 0` 才采纳；`__QC_RC=` 只在 `__QC_END__` 之后解析，模块原文里的同名文本不能再把失败读成成功。
4. **更新链再收口**：发布说明里独立哈希与资产绑定哈希互相冲突时硬失败；MAX_APK 与文档统一为 100 MB；Gitee 初始 URL 与重定向落地都要求 443 端口；安装前由 Provider 再核验同一份 APK 的 SHA-256，并把 `content://` 读授权 pin 到系统安装器。
5. **状态与日志不假死**：`LogStore.read()` 不再让历史写错误吞掉整页日志，改为把警告附在末尾；设置页清 pending 时只清已实证的开关位，不再误删 `one_click_hide`，重启复检用完整实证门判定一键隐藏；隐藏页 / 自查页后台回调补 `alive()` 与异常兜底，探测异常不再永久卡 loading。
6. **主线程减负与广播来源**：图标读取/保存、ZIP 模块检查挪到后台线程，图标限制 2 MB；`ROOT_GRANTED` 在无法校验发送者的 API 33 及以下直接丢弃，`USER_PRESENT` 在 API 34+ 要求系统 uid 1000。
7. **Ommega PIN 边界与升级出路**：`script3.sh` 的 SHA-256 PIN 仍是 TOFU：首次执行记录当前 hash，若首次前脚本已被替换，App 无法识别——安装可信模块后应立刻点一次一键隐藏把 PIN 钉住。模块合法升级导致 hash 变更时仍拒绝执行，但错误文案现在明确提示「确认来源可信后删除 `/data/adb/qc_keymint_script.sha256` 再试，首次执行重新记录」。PIN 只锁脚本本身，不锁脚本运行时远程下载的 TS；这是模块供应链边界，App 不内置 token / 不连 relay 的口径不变。
8. **隐身 / 更新体验收口**：已验证更新的 APK 哈希在 `qingcheng_update` 中 `commit()` 持久化，进程重启后不再误删已下载包，仍逐次复算 SHA-256（fail-closed）；伪装密码留空不再偷偷恢复默认「qingcheng」，改成「不修改」，默认密码仍兼容但保存时会提示更换；5 次失败锁与 30 秒计时落盘，重启进程不能靠重启绕过；`USER_PRESENT` 在 API < 34 无发送者身份时直接丢弃；`CheckPage` 去掉未使用的 `fresh`，避免误导维护者以为它参与判据。
9. **版本与资产守卫**：versionCode 18 → 19 / versionName 1.0.17 → 1.0.18，APK SHA-256 守卫更新为 `3f9ec913f10a5a267f9741e4ee771e00b37fc4255df2bc846ee6b14b9f1d8793`。签名方案与证书不变，四系隐藏边界、开机自启与隐身规则不变。

### v1.0.17 变更（已发布）

1. **真实检测 UID 实测**：`fpd -hide` / `-umount` 失败置非零退出码；回读从 Root 视角与「已安装检测 App 的真实 UID（`pm list packages -U` → `su <uid>`）」双侧对比，不再用 shell UID 自嗨，覆盖 `/proc/mounts` 模块挂载、`getenforce`、`uname -r`、构建指纹 / 时间、su 路径与 HMA 管理器包可见数。未安装检测 App 时退回本 App UID 并明确标注，不把它当 UID 生效证据。
2. **痕迹维度补齐 + 边界写清**：挂载隐藏必须 `/proc/mounts` 与 `/proc/self/mountinfo` 双侧都下降才算「已生效」——春秋类扫描读的是 mountinfo，只看 mounts 会假阳性。另只读对比 `/proc/self/cmdline`、`/proc/cmdline`、`/proc/bootconfig` 与 `/proc/self/maps` 命中数，写入自查报告；不改写内核启动参数、不 hook maps / AVC / Kprobe。自查报告明确分诊：**本次能救** DenyList 覆盖（含自定义目标）、可见启动属性、密钥证书链（target 命中时），并把假绿收紧成真红；**本次救不了** 春秋 MountScanProbeService / ZygoteProbeService / ReadFaultSourceService、Maple IsolatedRuntimeBaselineService 等 Native / 内核痕迹层，收紧判定只会把它们从假绿打成真红，不会变绿。
3. **本地自定义目标**：20 个固定检测包名之上支持用户手填包名，存本机 `qingcheng_targets`，与固定列表合并下发到 DenyList / PathHide / HMA / 回读 UID；不走云端。HMA 内置 JSON 同时克隆 scope 与黑名单条目，写入后逐项回读校验。
4. **4 系开关实效化**：`fp_spoof` 自动生成 `uts_config`（release / version / kernel / build_date / fingerprint），可用时通过 `resetprop` 只改可见值；`fp_umount` 的 `UmountPATH` 静态表只作基线，每次下发都从 `/proc/self/mountinfo` 动态抓含 `/data/adb`、`/data/local/tmp`、`/modules` 的挂载点 / 挂载源合并去重后重写（不再 `if [ ! -s ]` 只在空时初始化），抓得住模块 overlay / kpimg 残留 / 临时 mount。PathHide 仍按检测 UID 生效，计数只当配置量。硬件 Key Attestation / Play Integrity 无法伪造，状态页已写明。
5. **回读防假绿四补**：① `detectorUidScript` 收集全部已安装检测 UID（不设上限，`DET_COUNT` 与 `DET_UIDS` 严格对齐），`su <uid>` 逐个探测，任一 UID 仍见 mounts / mountinfo / su 即判未隐藏；② 明细写明 `su <uid>` 是 su domain 非真实 app domain，不能替代 Maple policy oracle 实测；③ TrickyStore 回读改为逐个校验所有 target 而非写死 `com.anycheck.appA`；④ `oh_my_keymint` 脚本指纹首次记录、后续变更即拒绝执行（缺 `sha256sum` 直接失败），供应链加固。
5.1 **5/6 系 KSU 三件套验真**：`selinux_hide` / `mount_hide` / `kernel_umount` 逐个 `feature check`，`unsupported`（内核 config 缺能力）与 `managed`（被托管）明确跳过并打印；`feature set` 成功后 `feature save` 必须成功、三个 feature 全部 `feature get` 回读 `Value:1` / `Status:enabled`，缺一即整步失败重启后不持久化。自查报告写明 KMI 不匹配回退 Boot 注入、SUSFS 未打包、KSU 管理器与「工作中」无管理器条件冲突等 5/6 边界。
5.2 **pendingReboot 复检防 stealth 门吞掉**：Root 在 `onResume` 之后才授予（隐身解锁、提权广播）时，`reloadRoot()` 拿到 Root 后重新触发 `recheckPendingHide()`，避免复检被 stealth 门永久挡住。
6. **三态开关与重启闭环**：设置页隐藏开关显示「已生效 / 已写入·待重启 / 未生效」；`hide_pending_reboot` 在下次启动时自动复检并 toast 结果；自查页新增 Root / 非 Root 视角对比与三条件明细。
7. **HMA 多 profile**：按 `configVersion` 选最新配置目录，不再取第一个残留目录；隐藏目标仍固定为 `DetectCatalog.APPS` + `HIDE_MANAGERS`，含倾城自身；自定义目标会写入合并后的 JSON。
8. **「工作中」判定修正**：`ownKernelRoot` 不再只认 ksud 版本探针，4 系 kpimg 的 `apd -V` 跑通同样算自有内核 Root；「工作中」三项条件（镜像已装 + 自有内核 Root + 无已知管理器）仍必须同时成立，安装标记改用 `commit()` 防止刷完立刻重启丢失。
9. **修补与分区绑定**：`PatchCheck` 改为 `blocked` / `unknown` 三态，工具看不懂格式不再伪装成已修补；`boot/init_boot` 要 `ANDROID!`、`vendor_boot` 要 `VNDRBOOT`，输出写 `.qc-binding` 绑定分区与哈希；非活动槽不标记内核 Root。
10. **版本与资产守卫**：versionCode 17 → 18 / versionName 1.0.16 → 1.0.17；APK SHA-256 守卫更新为 `ba1e6b9203cc1af12b9a28378dd2639b719e3106358b3f58ae09721aab85fef6`。签名方案与证书不变，固定四页导航、模块双标签、模式自动检测和隐身字母密码策略不变。
11. **Ommega / 远程 TEE 转发状态门（可选战术路径）**：状态页新增「远程 TEE 转发」条目，只读 `/data/adb/ommega/ommegadata/config`（软链必须指向 `/data/misc/keystore/ommega`）与本地 status；要求 `remote: on`、url/token/device_id 齐全、B 端在线，且读到 securityLevel=TrustedEnvironment/StrongBox、链根 Google、无 revoked、challenge 绑定才判绿，token 不回显。本 App 不连接 relay、不内置 token/url；『自动配置』只写用户填的值，远程模块须从官方 Releases 自取、云端仓库不含 Ommega；B 端必须 BL locked + TEE 有效。检测到**已实证**的 Ommega（配置 + 在线 B 端 + 链字段齐全）时 TrickyStore / TEESimulator / oh_my_keymint 标互斥并降级为 FAIL；B 端掉线或读不到链实证时本地密钥链继续接管，不会三套全空。
12. **present 真相源统一 + 一键隐藏计数修正**：状态脚本、`detect()`、`applyAll()`、`applyStep()` 共用同一份 `OmState` 解析；只有完整实证门（不是仅 `module.prop` 命中、也不是仅配置语法正确）才触发互斥跳过。「模块已装但配置未生效」或「B 端掉线」都不再把必做步骤砍成 4 项、也不再把三套 keystore 全空报成成功；结果 tail 明写「必做 N/N 只代表基础隐藏链执行完毕，不等于 RKA 已通」。Ommega 未装 / 未配好只跳过不计失败；只读校验单独 ok 不触发 pendingReboot。PathHide / UmountPATH 从 `module.prop` 的 `id` 运行时发现 Ommega 目录（不猜 `ommega_a`）；本地 status 取 mtime 最新文件，grep 加行首锚点并排除 `not_bound` 等否定值；`revoked` 允许行尾注释（`revoked=false # 无吊销` 不再误判成未实证）。
13. **Ommega 小白入口 + 本地自动配置**：第 7 张卡新增「官方下载页」「复制链接」「自动配置」三个按钮。点下载页会把官方 Releases 链接自动复制到剪切板并跳转浏览器，打不开可直接粘贴；「自动配置」弹出地址 / token / 设备号三项，支持「从剪切板填入」（认 `key: value`、`key=value` 和裸 URL）、「复制三项」，写入前校验格式。写入逻辑只做本地事：按 `module.prop` 的 `id` 找到真实模块目录、必要时把 `config` 软链修到 `/data/misc/keystore/ommega/config`（旧普通文件先迁到真路径）、先备份**软链指向的真文件**，再按 key 只替换 remote/url/token/device_id，保留 `tls_insecure` / `mode` / 超时等其他配置；地址强限 https、token 原样不 trim，写完自动刷新状态页。**App 不内置地址、不内置 token、不写死公钥、不连 relay、不碰 boot**；不再自动把 token 拷进剪切板，需要时点『复制三项』主动备份。本轮同时修掉整文件覆盖、误备份软链本身、成功后自动复制 token 三处口子；该入口属用户主动配置，不改变一键隐藏第 7 步只读校验的语义。
14. **自动配置写入安全收口**：不再整文件覆盖 config，改为按 key 删除后追加，保留 `tls_insecure` / `mode` / 超时等其他配置；备份 `readlink -f` 得到的真文件而非软链本身，旧普通文件先迁到真路径再建软链；relay 地址强制 https，token 原样写入不 trim；写完自动刷新状态页，去掉成功后自动复制 token 到剪切板（改为主动点『复制三项』）。设置页 / 隐藏页 / 第 7 步文案统一为「App 不内置地址 / token、不联网；自动配置只写你填的值」。
15. **开机后台自启（root 侧开机脚本）**：设置页诊断区新增「开机后台自启」开关（默认开）和「安装自启模块」按钮。安装后由当前 Root 后端（Magisk / KernelSU / APatch）在开机动画阶段执行 `service.sh`，等 Android 能收广播时发本地 `BOOT_ROOT_READY`；App 后台等 root 就绪后自动复查待生效的隐藏项，**不弹界面、不发通知、不拉 Activity**。脚本只调 `getprop` / `sleep` / `am broadcast`，不刷 boot 镜像、不改 cmdline / bootconfig、不动 AVC / maps / 挂载 / kprobe / 内核模块。伪装模式或开关关闭时全部跳过；root 迟迟拿不到只写日志，不假绿。
16. **打开面具即显示有 root 模式**：开机后台真实 su 探测确认后，把模式写成本地短期种子（12 小时内有效）；每次打开面具先显示这个已知的有 root 模式，再立刻重新检测校正，不会先闪一下「未安装」。连续两次探测失败才清除种子，单次 su 抖动不会让模式来回跳。种子只是显示提示，不是隐藏状态的绿勾；伪装模式与首次未探测场景仍保持「未安装」默认。
17. **隐身模式更新口径写清**：隐身下不主动检查更新、不弹普通弹窗 / Toast、不拉起 APK 安装；切到隐身会 dismiss `progressDialogs` + `overlayDialogs`，并 `updateCancelToken++` 作废在飞更新回调，后台结果不会再弹窗或安装。已发出的 `check` / `download` 不做 socket 级硬取消，下载完的 APK 只落在 `update/` 目录且不安装；`pendingUpdate` 在关闭隐身后回到应用才续上。唯一刻意保留的窗口是伪装页密码解锁框。

### v1.0.16 变更（已发布）

1. **重启结果改为三态**：`TIMEOUT` 无论是否出现下发标记都归为「不确定」，不再报「已下发」；不确定时不会自动补发第二条重启命令。命令真正结束但未触发重启、普通非零退出与错误关键字仍明确判失败。
2. **云端仓库收紧**：云端地址只允许倾城官方 Gitee HTTPS 仓库（`gitee.com` / 子域 + 路径 `/z20121226/`，端口 443），保存时与每次下载时双重校验；模块 ZIP 的 `customize.sh` 会以 Root 执行，任意 HTTPS 源不再被接受。
3. **Root 后端仲裁**：按本次 su 路径归属后端，不再把三个残留版本探针独立置位后按 APatch > KSU > Magisk 硬编码优先；模块安装只走唯一确认的活动后端，无法确认时直接拒绝，避免装进非活动管理器。
4. **模块协议防伪造**：扫描输出的 `module.prop` 终止符改为每个 shell 用 `$$` 生成，伪造的 prop 不能提前退出数据段注入 `FLAGS` 或假记录；目录只接受 `/data/adb/modules/<安全 ID>`；超时或无 `@@SCAN_END` 的空列表不再当完整状态展示。KMI / 内核不兼容模块直接阻断，三步链路中途失败会标记已装模块 `remove` 回滚。
5. **Binder / su 探测 robustness**：坏掉的 Binder 通道不再遮蔽可用的直接 su；远程 uid 失败或执行结果异常会回退。su 探测改为 2.5 秒短探针 + 50 秒总预算，避免停在授权提示的第一个候选耗光预算；进程退出后等待输出读取完成，不再截断尾部 `@@END`。
6. **镜像与隐藏修正**：`vendor_boot` 官方魔数是 `VNDRBOOT` 而非 `VENDORBOOT`，直刷 / 修补 / 输出校验三处全部纠正；Magisk DenyList 逐项统计失败并置失败码；HMA 数据目录优先选带 `config.json` 的目录；日志轮转失败会截断而非无限增长或静默丢错。
7. **更新校验绑定**：发布说明里的 SHA-256 必须与 tag 和精确资产名对应；多个冲突哈希直接判定校验失败，不再取第一个。
8. **版本与资产守卫**：versionCode 16 → 17 / versionName 1.0.15 → 1.0.16；APK SHA-256 守卫更新为 `87f22ea1c2cab5a631188f6c81d1497ddd0f5f0e904cd85b14cb9a4f41c4f4f2`。签名方案与证书不变，固定四页导航、模块双标签、模式自动检测和隐身字母密码策略不变。

### v1.0.15 变更（已发布）

1. **越狱软重启修复**：所有重启的 `id -u` 复检改为逐行识别带 banner 的外部 su 输出，不再因横幅误报「su 授权已失效」而阻断全部重启。越狱 / 非 KSU 后端不再调用会静默跳过的 `libksud.so soft-reboot`，改用通用用户空间重启；旧设备回退到 Framework `stop/start`，并在确认框说明限制。
2. **重启下发判定收紧**：每条重启命令带上发送 / 完成标记；命令正常结束但没有触发重启、普通非零退出、Permission denied 等会明确报错，真正重启杀掉 shell 导致的 TIMEOUT 不再误报失败。
3. **越狱提醒与边界**：所有重启都提示临时 Root 可能失效；Download / EDL 明确标记为设备相关且 App 无法验证最终模式；Debug 日志保留实际命令与清理后的输出。
4. **面具页文案**：按用户确认改为傲娇小萝莉 + 大小姐语气；固定四页导航、模块双标签、模式自动检测、默认未安装与隐身密码策略不变。

### v1.0.14 变更（已发布）

1. **云端下载重定向修复**：Gitee Release 资源会 302 到 CDN 主机 `foruda.gitee.com`，旧代码要求重定向前后主机完全一致，导致所有云端模块都报「下载链接被重定向」。现在当原始主机是 `gitee.com` 或其子域时，允许落地在任意 Gitee 子域（仍强制 HTTPS）；非 Gitee 的自定义主机仍要求同主机落地。
2. **更新 APK 不受影响**：应用更新下载已使用 Gitee 主机族校验，继续强制 HTTPS、精确资产名与半角 `SHA-256:` 校验。

### v1.0.13 变更（已发布）

1. **重复打开闪退**：`singleTask` 再次启动时 `onNewIntent()` 不再无条件重建界面；`switchTab()` 挂载缓存页面前先把它从旧父 View 摘下，消除「child already has a parent」崩溃。
2. **伪装首次解锁闪退**：进入伪装页时清空页面缓存与导航引用并重置 tab；伪装开关改用同步落盘，解锁后重新构建主界面，不再复用挂在旧 stage 上的 View。
3. **越狱模式识别**：`@@ID` 改为逐行识别 `uid=0(root)`，兼容外部 su 的 banner 输出；新增 KernelSU allowlist 中 `com.qingcheng.mask` 作为 SU Manager 的实证；外部 Binder 到达后主动复检，并为检测加序号防止旧结果覆盖；已确认的越狱状态需连续两次失败才会回退。
4. **傲娇语气扩覆盖**：标题副文案、按钮、toast、提示与对话框覆盖面具 / 模块 / 功能 / 设置各页，从约 10 处扩充到 40+ 处，技术日志与机器校验字符串不受影响。

### v1.0.12 变更（已发布）

1. **背景图可见度**：卡片玻璃从 `0xE6FFFFFF`(90%) / `0xB8ECF5FF`(72%) 降到 `0x9EFFFFFF`(62%) / `0x7CD4F0FF`(49%)，全屏白色遮罩从 20/14/24% 降到 8/4/10%；现在能清楚看到猫系背景图。`SURFACE` / `SURFACE_SOFT` 同步降到 56% / 65%，文字颜色调深以维持对比度。
2. **开关竞态修复**：切换开关时立即递增 `statusGeneration` 并释放加载标记，作废旧的状态检测；按开关维护 `latestToggleSeq`，较慢的旧命令回调也不能覆盖新值。
3. **回读解析隔离**：`setKsuFeature` 的回读只解析 `@@GET` 后的 `feature get` 段落，避免 check/set/save 输出中的裸数字造成误判回滚。`CenterCropDrawable.getOpacity()` 按 alpha 返回正确值。

### v1.0.11 变更（已发布）

1. **背景图修复**：移除 `BitmapDrawable` 的 `CLAMP` tile 模式（会把原图按像素尺寸钉在左上角，导致比例不足 / 撕裂 / 拉伸）；改为按 View 尺寸等比 center-crop 铺满全屏并居中裁剪溢出，保留轻遮罩保证文字可读。面具页与伪装页共用同一修复。
2. **隐藏开关状态修复**：`ksud feature get` 实际输出为多行 `Feature: ... / Description: ... / Value: 1 / Status: enabled`，旧代码只取第一行导致解析为关闭。现在读取完整输出并按 `Value:` / `Status:` 解析；写入后额外回读确认，只有确认成功的开关才保留位置，失败或未确认会自动回滚并提示，不会再出现「打开成功但开关显示关闭」。
3. **字体傲娇感**：标题、卡片小标题、胶囊标签、按钮与 ghost 链接改用开源手写体 Ma Shan Zheng（OFL 授权，`assets/fonts/qc_tsundere.ttf`），正文仍保留圆体保证长技术文案可读；同时给设置、自查、面具页与 toast 加入「哼，才不是…」「笨蛋」等傲娇语气文案。`v1.0.11` 起字体资源纳入构建期 SHA-256 断言。

### v1.0.10 变更（已发布）

1. **Manager 验签修复**：正式 APK 改为 V1 + V2 only，构建期断言签名块 pair 只含 `0x7109871A` / `0x42726577`，V3 关闭；`libksud.so` 的 manager Activity 字符串改为 `com.qingcheng.mask.ui.MainActivity`，Manifest 增加同名 alias。
2. **模式优先级修正**：DF / GhostLock / GhostKey / DFRoot 的工具痕迹或本次会话实际执行的外部 su/ksud，以及真实 Stellar / Shizuku Binder Root，统一优先于「已安装 KSU/Magisk/APatch 管理器」标签；拿到外部 Root 时显示「越狱模式」，不再被误判为「寄生模式」。
3. **设置页大改**：新增「功能地图 · 按内核代际」，把 4 系 kpimg/kptools 与 5/6 系 KMI/KSU-Next 分开介绍，并逐项标注「解 BL 可用 / 免解 BL 可用」；隐藏区仍是全 Switch，KSU 特性读取/保存仍在诊断工具区。
4. **UI 大改**：深色主题换成白色/浅色玻璃，紫色改为透明蓝粉玻璃；用户指定 JPG 作为全局背景，加入轻遮罩保证可读性；状态栏/导航栏透明，字体换成打包的开源可爱圆体（ZCOOLKuaiLe，OFL 授权）。
5. **资产链保持**：8 个外部 `kernelsu.ko` 与 `libksud.so` 内置 8 个 KMI `.ko` 的 `EXPECTED_HASH` 仍是倾城证书 SHA-256，`EXPECTED_SIZE` 仍为 776 / `0x308`。
6. DF / GhostLock 的 SU Manager 直接选 `com.qingcheng.mask`，Root 直接交给倾城；仅在 Root 停留在外部工具 shell 时，才通过 Stellar / Shizuku Binder 借用已提权 shell并以 `id -u = 0` 实证。
7. **全面 bug 复查（v1.0.10）**：
   - su 缓存改为「复用前重新 `id -u` 实证」，授权/撤销后不再停留在旧的 `未安装` 或旧模式；探测结果带独立诊断快照，并发检测不会串日志；su 探测加入总时限，`TIMEOUT` 也纳入 stdin 回退。
   - 外部提权只认本次会话证据或明确的倾城 SU Manager 痕迹；`/data/local/tmp` 弱残留不再覆盖后来的本地管理器 Root。隐藏/改名的管理器只要后端活跃也不再被误判成越狱模式。
   - Binder attach 失败不再被「已连接」覆盖；伪装退出后无条件重新检测 Root；后台检测结果不会再写回已销毁或新进入伪装的页面。
   - 更新链要求 Gitee HTTPS 初始/最终域名、精确 Release 资产名和半角 `SHA-256:`；构建把 ZIP 条目时间归一到 ZIP epoch，重复构建哈希一致，并把最终 APK 哈希写成构建断言。
   - 修补内核版本改为设备读取且不可手填，防止手输 KMI 注入不匹配模块；未露出的 LKM 模块打包路线也补上 `.ko` 哈希校验；刷入超时不再被描述为「已干净中止」，并明确提示勿重启。
   - UI：状态栏避让、API 24/25 导航栏对比度、弹窗浅色系统栏、设置页长文案换行、Switch 异步回写竞态、长标签截断、功能页子标签记忆与小字对比度均已修正；移除重复的白色遮罩和废弃控件。

### v1.0.8 变更

1. DF / GhostLock 未给倾城授权时，首页检测会明确提示 EACCES 13 的原因和解决办法，不再只显示“没权限”。
2. 提示用户在提权工具里选择 `com.qingcheng.mask` 为 SU 管理器，或在月虹 / Shizuku 管理器授权 Binder。
3. 对 `/data/local/tmp/su` 的确定性 SELinux 拒绝不再做无意义的 stdin 重试；Root 状态仍只由真实 su session 判定。

### v1.0.7 变更

1. 隐藏目标扩展到 20 个检测 App + 20 个面具/管理器包名，HMA 开启安装来源伪装。
2. 设置页隐藏区统一为 Switch；KSU 三项与 KernelPatch / APatch / FolkPatch 标记开关合并保留。
3. FolkPatch PathHide 按检测 App UID 下发路径，解析不到 UID 则跳过；Hide / Umount 调用 `fpd` 立即生效。
4. 启动属性用 `resetprop` 伪装可见值，明确不伪造 Key Attestation / Play Integrity / SafetyNet 结果。

### 本轮 bug 修复（v1.0.6）

1. 已修补镜像检测改为先解压 ramdisk 再扫描 CPIO 条目名/内容，解析或解压失败一律 fail-closed；两条修补路线共用同一检测，避免叠加修补导致无法开机。
2. `/data/local/tmp` 残留文件不再把本地管理器 Root 误判成「越狱模式」：只有本次 su 会话实际执行的 su/ksud 路径或成功的外部 binder 通道才作为证据；已安装并授权的本地管理器优先。
3. 取消 `CONFIG_KALLSYMS=y` 字符串硬门槛；缺失 IKCONFIG 仅记警告，以 `kptools -p` 的 `patch done` 为准。
4. 「环境自查」的 KMI 映射项对受支持的 4 系内核显示 OK，不再把 `legacy-*` 伪 KMI 误报为 WARN。

### K40 / MIUI 13.0.7.0 专项优化说明

用户提供的 boot.img 解包结果已核对：`4.19.157-perf-g42d3bfdbbffc`（构建时间 2022-08-16），
`CONFIG_MODULES=y`、`CONFIG_MODVERSIONS=y`、`CONFIG_KALLSYMS=y`，且 **`CONFIG_MODULE_SIG` 未开启**，
ramdisk 自带 `insmod` / `modinfo` / `lsmod`。应用现在会按内核版本串自动识别该精确指纹，
在日志中标注 Redmi K40 定向优化已启用；其它 4.x 内核继续走通用 kpimg/kptools 路线，不受影响。

关于「不换内核也能用 .ko」：该 K40 内核的 vermagic 为
`4.19.157-perf-g42d3bfdbbffc SMP preempt mod_unload modversions aarch64`。真正可 `insmod` 的
`.ko` 必须与该 vermagic、符号 CRC 及结构布局逐位一致；小米公开的 `alioth-r-oss` 分支是
4.19.113（2021-03），与 boot 中的 4.19.157（2022-08）并非同一构建，且
`g42d3bfdbbffc` 提交未公开。**因此本候选不打包无法验证 CRC/布局的伪 .ko**，4 系仍使用
运行时解析符号的 kpimg/kptools 注入（LKM【加强版】）。若后续用户提供与该 boot 完全对应的
内核源码 / `Module.symvers` / `System.map`，可按同一指纹单独构建机型专用 `.ko` 并加入资产白名单。

> **签名说明**：当前构建目录内保留 `keystore.jks`，但它已被 `.gitignore` 排除，**不会随仓库分发**。构建必须使用同一证书（alias `modtool`，storepass / keypass `android`）；脚本会断言证书 SHA-256 与历史版本一致，替换密钥会被直接拦下。**切勿把私钥提交或上传到仓库。**
>
> **打包说明**：`build.ps1` 手动以正斜杠路径打包 `assets/patch/**`，规避 Windows aapt2 把 `assets/patch/kpimg` 写成反斜杠导致 AssetManager 无法读取的问题。请保留此脚本的打包方式。
>
> **图标说明**：`res/` 中已包含生成好的各密度 mipmap 图标，可直接构建。`icon_source.png` 与 `make_icons.ps1` 的源图不随仓库分发。
>
> **背景图说明**：`res/drawable-nodpi/mask_page_bg.jpg` 与用户提供的 JPG SHA-256 一致，现作为全局背景；根布局统一加轻遮罩保证浅色主题文字可读，不再给面具页单独叠加更白的遮罩。不会用作桌面图标。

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
- Zygisk Next、HMA-OSS、Ommega、FuseHide 等隐藏生态项目

> 由于包含上述 GPL 项目的代码与预编译组件，本项目按 **GPL-3.0** 发布。

---

## 已知限制

- Windows 主机无法直接执行 ARM64 的 `libkptools.so` / `libksud.so`；真实注入、重打包、刷回与 Root 授权需在 arm64 Android 真机或等效环境验证。
- KSU 类 `.ko` 的加载依赖 KMI 精确匹配与内核签名校验；倾城已按自身证书修补 KO 并使用 V1+V2 签名，但真机上的 `ksud late-load --package-name com.qingcheng.mask` 时序仍需用户设备实测确认。`CONFIG_KALLSYMS_ALL=y` 的设备属 APatch 上游标注的 initial support 范围。
- 云端模块 ZIP / APK 下载均按固定 SHA-256 强制校验，哈希或来源不符即拒绝安装。
- 内核 Root 只能来自启动镜像内核注入或 KMI 精确匹配的 LKM/ramdisk 注入；未解锁 Bootloader 的设备不能通过本 App 获得内核 Root。

---

## 许可证

[GPL-3.0](./LICENSE)
