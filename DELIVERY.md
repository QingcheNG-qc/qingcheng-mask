# 倾城（Qingcheng Mask）交付说明

## 产物

- **当前构建 APK**：`qingcheng-mask-v1.0.26.apk`（versionCode 27；未发布；签名 V1 + V2 only、V3/V3.1/V4 false；未向 GitHub 发布）
- **上一版已发布 APK**：`qingcheng-mask-v1.0.25.apk`（versionCode 26；tag `v1.0.25`，Release ID `1391191` / 附件 ID `3918570`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.25`；`14,130,511` 字节，SHA-256 `7f39e7d5c2aac9d8ab6e7184c9a8c1014d4cf5b7c1876cfb31ab8707bed35510`；`releases/latest` = `v1.0.25`）
- **上一版发布 APK**：`qingcheng-mask-v1.0.23.apk`（versionCode 24；已推送 Gitee `origin/master`，代码 commit `f5eb3e9`，tag `v1.0.23`，Release ID `1386581` / 附件 ID `3904066`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.23`；直链重新下载 `14,126,415` 字节，SHA-256 `44bb925db1ab980137f6ce176cc71dc949f1dd5e8f1ffc9c78f2b33c161029d0` 与本地一致，当时 `releases/latest` = `v1.0.23`；V1 + V2 only、V3/V3.1/V4 false；未向 GitHub 发布）
- 上一版发布 APK：`qingcheng-mask-v1.0.22.apk`（versionCode 23；已推送 Gitee `origin/master`，代码 commit `febb8a0`，tag `v1.0.22`，Release ID `1383429` / 附件 ID `3885677`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.22`；直链重新下载 `14,110,031` 字节，SHA-256 `66f760c3f81685ae2f1533d57fe1f766589e0a8b54579e7eedc13afeda9d9bf3` 与本地一致，`releases/latest` = `v1.0.22`；V1 + V2 only、V3/V3.1/V4 false；未向 GitHub 发布）
- 发布说明原始字节校验：正确 UTF-8、只有一个半角 `SHA-256:` 值、无全角冒号、无 `\u` 双重转义；精确资产名 `qingcheng-mask-v1.0.22.apk` 存在
- 更早发布 APK：`qingcheng-mask-v1.0.21.apk`（versionCode 22；已推送 Gitee `origin/master`，代码 commit `234d74b`、文档 commit `503d98f`，tag `v1.0.21`，Release ID `1382906` / 附件 ID `3884145`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.21`；直链重新下载 `14,101,839` 字节，SHA-256 `41d454abe46db7d213b06302bc962746ce1edb69991ac633330c49607b2f1f44` 与本地一致，当时 `releases/latest` = `v1.0.21`；V1 + V2 only、V3/V3.1/V4 false；未向 GitHub 发布）
- 发布说明原始字节校验：正确 UTF-8、只有一个半角 `SHA-256:` 值、无全角冒号、无 `\u` 双重转义；精确资产名 `qingcheng-mask-v1.0.21.apk` 存在
- 上一版发布 APK：`qingcheng-mask-v1.0.20.apk`（versionCode 21；已推送 Gitee `origin/master`，commit `8e844b7`，tag `v1.0.20`，Release ID `1382297` / 附件 ID `3881918`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.20`；直链 HEAD `200` / `14,077,049` 字节，重新下载 SHA-256 `944b7aefca3644c470bf9a1effc877c1d025862217ddc041485720112a99a815` 与本地一致；V1 + V2 only、V3/V3.1/V4 false；未向 GitHub 发布）
- 发布说明原始字节校验：正确 UTF-8、只有一个半角 `SHA-256:` 值、无全角冒号、无 `\u` 双重转义；精确资产名 `qingcheng-mask-v1.0.20.apk` 存在
- 上一版发布 APK：`qingcheng-mask-v1.0.19.apk`（已推送 Gitee `origin/master`，commit `233859b`，tag `v1.0.19`，Release ID `1381827` / 附件 ID `3879534`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.19`；直链 HEAD `200` / `14,072,953` 字节，重新下载 SHA-256 `e8288730e8637b932befb57f2e36ec8fbe015d9b68024e35504b09f732486154` 与本地一致；未向 GitHub 发布）
- 更上一版发布 APK：`qingcheng-mask-v1.0.18.apk`（已推送 Gitee `origin/master`，已创建 Release `v1.0.18`，Release ID `1379961` / 附件 ID `3868603`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.18`；直链下载校验 `200` / `14,068,857` 字节 / SHA-256 `3f9ec913f10a5a267f9741e4ee771e00b37fc4255df2bc846ee6b14b9f1d8793` 一致；未向 GitHub 发布，仅只读下载官方 Shizuku APK 做过签名摘要核对）
- 包名：`com.qingcheng.mask`（与旧「倾城一键隐藏」`com.qingcheng.assistant` 可共存）
- 本地构建门禁：`assets/patch/qc-hide.kpm`（`43288e75…`）、`assets/patch/qc_props.sh`（`67f72af1…`）、`lib/arm64-v8a/libqckpmctl.so`（`41e5800b…`）哈希断言已进 `build.ps1`，并把 native 源码哈希与二进制哈希成对绑定；两份 raw 名单门禁已加；KPM 真机验证仍 0/9
- 当前构建版本：`1.0.26`（versionCode 27），minSdk 24 / targetSdk 34，签名 V1 + V2 only；V3/V3.1/V4 false；未发布
- 上一发布版本：`1.0.25`（versionCode 26），minSdk 24 / targetSdk 34，SHA-256 `7f39e7d5c2aac9d8ab6e7184c9a8c1014d4cf5b7c1876cfb31ab8707bed35510`，大小 `14,130,511` 字节
- 更早发布版本：`1.0.20`（versionCode 21），minSdk 24 / targetSdk 34，SHA-256 `944b7aefca3644c470bf9a1effc877c1d025862217ddc041485720112a99a815`，大小 `14,077,049` 字节（详见上方发布 APK 条目）
- 更早版本：`1.0.17`（versionCode 18，已发布），SHA-256 `ba1e6b9203cc1af12b9a28378dd2639b719e3106358b3f58ae09721aab85fef6`，大小 `14,064,761` 字节，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.17`，Gitee Release ID `1379663` / 附件 ID `3868177`
- 更早版本：`1.0.16`（versionCode 17，已发布），SHA-256 `87f22ea1c2cab5a631188f6c81d1497ddd0f5f0e904cd85b14cb9a4f41c4f4f2`，大小 `14,040,185` 字节，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.16`，Gitee Release ID `1379156` / 附件 ID `3866362`
- 更早版本：`1.0.15`（versionCode 16），SHA-256 `de53a699b8647ac6461fcdf6fadf39b315ab0fef118208cfd8e683e90d636731`，大小 `14,036,089` 字节
- 更早版本：`1.0.14`（versionCode 15），SHA-256 `9143c8af348e0927fe2d6d0ef10dc5c1a6ac13cad45fde62bfeec781b0b68d0c`，大小 `14,036,089` 字节
- 旧 UI 验证包已改名为 `DO-NOT-PUBLISH-qingcheng-mask-v1.0.10-uiverify.apk`（SHA-256 `0d460c0f35a88a199b7558f11cc4fa10a415a93ff93b96ebd4842fecc4ed36af`，与正式候选不同，禁止发布）
- 更早版本：`1.0.13`（versionCode 14），SHA-256 `f15b005e036cf28c84b7065a7d33bc34e23a66f9533b365c583bca08d6819669`，大小 `14,036,089` 字节
- 更早版本：`1.0.12`（versionCode 13），SHA-256 `58a73515c796fd43aec9825913d2587f0d39a8a1fb849ef9e086894889eabf25`，大小 `14,031,993` 字节
- 更早版本：`1.0.11`（versionCode 12），SHA-256 `aa9bcb2dd11fc2811389200eb676cfc6b4ec1a7a31b835e651c3a285aeb68fe1`，大小 `14,031,993` 字节
- `v1.0.9` commit/tag 保留但未发布 Release；原 APK 含 V3 签名块 `0xF05368C0`，不被 KernelSU-Next 内核承认，不要刷入。
- 旧本地候选 `qingcheng-mask-v1.0.6-lkm.apk`、`qingcheng-mask-v1.0.6-lkm-k40.apk`、`qingcheng-mask-v1.0.6-rootall.apk`、`qingcheng-mask-v1.0.6-hidetargets-verify.apk`、`qingcheng-mask-v1.0.6-detect-targeted-verify.apk` 已作废
- 签名证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`
- 签名方案：V1 + V2 only；V3 已关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`，与 KernelSU-Next v3.4.2 的 `check_v2_signature()` 白名单一致
- 已发布版 Gitee Release ID：`1379119`，附件 ID `3866262`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.15`
- 发布说明 API 原始字节校验：正确 UTF-8、半角 `SHA-256: de53a699b8647ac6461fcdf6fadf39b315ab0fef118208cfd8e683e90d636731`、无全角冒号、无 `\u` 双重转义；精确资产名存在；直链 HEAD `HTTP 200` / `Content-Length: 14036089`；重新下载 APK 的 SHA-256 与本地一致；`releases/latest` = `v1.0.15`
- commit `bebf00d` 与 tag `v1.0.15` 已推送到 Gitee，不发布 GitHub
- 上一版 Gitee Release ID：`1379036`，附件 ID `3866009`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.14`
- 上一版发布说明 API 原始字节校验：正确 UTF-8、半角 `SHA-256: 9143c8af348e0927fe2d6d0ef10dc5c1a6ac13cad45fde62bfeec781b0b68d0c`、无全角冒号、无 `\u` 双重转义；直链 HEAD `HTTP 200` / `Content-Length: 14036089`；重新下载 APK 的 SHA-256 与本地一致；当时 `releases/latest` = `v1.0.14`
- 上一版 commit `b372683` 与 tag `v1.0.14` 已推送到 Gitee，不发布 GitHub
- 更早版 Gitee Release ID：`1378749`，附件 ID `3865106`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.13`
- 更早版发布说明 API 原始字节校验：正确 UTF-8、半角 `SHA-256: f15b005e036cf28c84b7065a7d33bc34e23a66f9533b365c583bca08d6819669`、无全角冒号、无 `\u` 双重转义；直链 HEAD `HTTP 200` / `Content-Length: 14036089`；重新下载 APK 的 SHA-256 与本地一致
- 更早版 commit `88087ef` 与 tag `v1.0.13` 已推送到 Gitee，不发布 GitHub
- 更早版 Gitee Release ID：`1378543`，附件 ID `3864180`，发布页 `https://gitee.com/z20121226/qingcheng-mask/releases/tag/v1.0.12`
- 更早版发布说明 API 原始字节校验：正确 UTF-8、半角 `SHA-256:`、无全角冒号、无 `\u` 双重转义；直链 HEAD `HTTP 200` / `Content-Length: 14031993`；重新下载 APK 的 SHA-256 与本地一致
- 更早版 commit `7bd10f3` 与 tag `v1.0.12` 已推送到 Gitee，不发布 GitHub；更早版本 Release ID `1378515`（v1.0.11）

## v4.2.0-rc3 倾城二改版（已发布 Gitee）

- 发布页：`https://gitee.com/z20121226/qingcheng-mask/releases/tag/v4.2.0-rc3`
- Release ID `1409111`；`releases/latest` = `v4.2.0-rc3`；未向 GitHub 发布
- 新底包：ReSukiSU v4.2.0-rc3（Baka-SU tag commit `239e1e8871b8fcd51a6e5b3002e0ba522fdd99fb`）
- 品牌：应用名「倾城」、包名 `com.qingcheng.mask`、图标换为倾城资源
- 4 系支持：移植旧 kpimg / kptools 内核注入路线（boot / init_boot），不走 GKI 修补
- 4 系 SELinux 隐藏智能分流：4 系用 FP 面具隐藏 SL，5/6 系用面具原本隐藏 SL
- FP 特征修补移除，保留 4 系 SELinux 隐藏能力
- KPM：修补 boot / init_boot 时嵌入 qc-hide（pre-kernel-init），按 UID 过滤 statx / getdents64 / mountinfo；修补前强制检查 CONFIG_KALLSYMS=y，注入后 `kptools -l` 回读 `name=qc-hide` / `event=pre-kernel-init`
- 刷入保护：按文件名自动识别 boot / init_boot，绑定分区与 SHA-256，写入前备份、写入后字节比对
- 当前发布 APK：`ReSukiSU_v4.2.0-rc3_35171-universal-release.apk`（versionCode 35171 / versionName v4.2.0-rc3）
- 大小：`10,830,606` 字节
- SHA-256: `6e2f6c35492a2f669e70546e531999bb3484c9160b790f70aab2c002690d2dd0`
- 签名：V1 + V2 only；V3 / V3.1 / V4 关闭，签名块 pair 仅 `0x7109871A` / `0x42726577`
- 证书 SHA-256：`fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`
- 同 Release 另附 arm64-v8a / armeabi-v7a / x86_64 三个 ABI 包，使用同一证书签名
- 发布说明校验：正确 UTF-8、只有一个半角 `SHA-256:`、无全角冒号、无 `\u` 双重转义；精确资产名存在
- 直链重新下载 `10,830,606` 字节 / SHA-256 与本地一致
- KPM 真机仍 0/9；结构回读不代表游戏通过或硬件证明伪造

---

## 推荐用法：A/B 双槽（最强反检测 = 物理隔离）

- 一个槽刷 stock 镜像、一个槽刷本方案的修补镜像；重检测场景（银行 / 游戏 / 春秋 / Maple / Play Integrity）用 `fastboot set_active` 切到 stock 槽，得到真·未改环境；需要 Root 时切回 patched 槽。`FlashManager` 已提示 `fastboot set_active`，App 内不新增模式开关 / 弹窗。
- 代价是每次切换要一次 fastboot + 重启；换来的是 App 内任何隐藏技巧都做不到的「原厂干净」——这是满分方案，不是认输。
- 强检测 App 放另一台未改设备（专机专用）成本最低。
- 切到 stock 槽（无 Root）后 App 落「未安装 / 寄生」是预期行为，自查报告照实显示，不假装「工作中」。

---

## v1.0.26 变更

1. **修补镜像识别修复**：修复用户反馈“刷入了修补后的镜像，但面具识别不到”。根因：`MODE_WORKING` 依赖 `kernelInstalled` 本地标记，fastboot/外部刷入或应用数据清除会丢标记；`RootManager` 在 ksud/apd 版本探针可用但 su 路径提示歧义时，可能未把 `ownKernelRoot` 归为自有内核 Root。
2. **检测逻辑**：`RootManager` 对“路径提示歧义但仅一个版本探针成功”信任该探针；`ownKernelRoot` 以 ksud/apd 版本探针为准。`StealthManager` 在 live `ownKernelRoot && !hasKnownManager && !externalBridge && !externalEscalation` 时识别为“工作中”并自愈 `kernelInstalled` 标记；保留外部提权/LKM/寄生优先级与边界。
3. **版本与产物门禁**：versionCode 26 → 27 / versionName 1.0.25 → 1.0.26；完整重建；签名 V1 + V2 only；V3/V3.1/V4 false；半角 `SHA-256:`；未向 GitHub 发布。
4. **边界不变**：仅改善 UID 定向环境视图/状态识别一致性，不改变游戏行为；不覆盖腾讯 ACE/FairGuard/NProtect/Maple 运行时完整性、反注入、硬件证明、服务端行为；PC Vanguard/EAC/BattlEye 不适用；KPM 真机仍 0/9；不伪造 TEE/硬件证明。

## v1.0.25 变更

1. **Ommega 融入云端永久隐藏**：永久 root 预设由 TrickyStore++ `perm_3_ts.zip` 改为 Ommega `perm_3_ommega.zip`；隐藏链改为 FuseHide、Zygisk Next、HMA-OSS、内核级隐藏、Ommega、隐藏 BL、可选 qc-hide KPM。Ommega A 端模块来自官方 release `ommega-a-release-1.8.1.zip`，重打包为 cloud `perm_3_ommega.zip`，固定 SHA-256 `e276d60e3d9be9c44f8787fbec2beb494d9053c397f236ab6a81615ec36012ef`。
2. **Ommega 一键配置**：App 不内置 relay/token/url，只写用户填值；自动修 `config` 软链到 `/data/misc/keystore/ommega/config`，按 key 更新 `remote/url/token/device_id`，保留其他配置并备份；只读本地 config/status 判绿，不连 relay、不伪造 TEE。未装/未配好只跳过不计失败。
3. **移除永久 TrickyStore++**：删除永久预设 `perm_3_ts.zip`、cloud TS 定义、`applyTrickyStore`、`/data/adb/t_store_c` 目标写入、TS 互斥/状态配置与相关 UI 文案；不新增任何 TS 永久配置。
4. **越狱/LKM 检测修复**：`RootManager` / `Shell` 扩充 DF/DirtyFrag 及 DFSU/DFRoot 痕迹与 staged su/ksud 路径（含 `/data/local/tmp/dfsu`、`/data/local/tmp/dfroot`、`/data/user_de/0/df.root`），并修正 DF 大小写/痕迹识别；不改变能力边界。
5. **页面布局硬化**：页 1 “未安装” hero/card/pill stretch 修复与多页布局约束；AppUi pill 单行 ellipsize/maxWidth。
6. **版本与产物门禁**：versionCode 25 → 26 / versionName 1.0.24 → 1.0.25；APK `qingcheng-mask-v1.0.25.apk`，SHA-256 `7f39e7d5c2aac9d8ab6e7184c9a8c1014d4cf5b7c1876cfb31ab8707bed35510`，大小 `14,130,511` 字节；签名 V1 + V2 only、V3/V3.1/V4 false；半角 `SHA-256:`；未向 GitHub 发布。
7. **边界不变**：本项目改善 Android 环境视图一致性（路径、包可见性、部分挂载/stat 视图），不保证通过任何具体游戏反作弊；腾讯 ACE / FairGuard / NProtect / Maple 的运行时完整性、反注入、硬件证明、服务端行为不覆盖；PC 端 Vanguard / EAC / BattlEye 完全不适用。KPM 真机验证仍 0/9；KPM status 1 仅环境视图回读。

## v1.0.24 变更（已发布）

1. **KSU 模块挂载开关**：设置页新增「KSU 模块挂载（打开）」，勾选即 `umount_modules=0`，非 Root 进程保留模块挂载视图；关闭即 `1`。每次下发都以 `ksud feature get umount_modules` 回读，失败或不支持时回滚开关，偏好默认打开。
2. **一键隐藏一致性**：不再把 `umount_modules` 强制设为 `1`；改为写用户偏好值、`feature save` 落盘、回读，并写独立 `ksu_modules_open` 待重启位，只有实际重启后回读与偏好一致才清除该位。
3. **旧版本纠正与竞态修复**：升级后首次拿到 Root 时后台检查一次 `umount_modules`，把 v1.0.23 遗留的 `1` 纠正为 `0` 并回读；开关偏好与待重启位只在带序号校验的最新命令回写；偏好与内核回读分开显示，非 KSU 后端显示「未知」而非「关闭」。
4. **Profile 与游戏门禁一致性**：撤销 Root 授权时在模块打开状态下只写 `non_root.use_default=true`，不再附带 `umount_modules=true`；LKM 逐 App 加固和超级用户页手动加固在模块打开时不下发，关闭后才恢复原路径，仍走 JSON profile 并回读。内置游戏进程存活时拒绝切换模块挂载，启动纠正同样遵守该门禁；不改变游戏行为或服务端判定。
5. **版本与产物门禁**：versionCode 24 → 25 / versionName 1.0.23 → 1.0.24；APK SHA-256 `b958483e9ce03c480c13db89bddf4eefbc128a8b79609f1a4b1a06d50f3dfb32`，大小 `14,130,511` 字节；新增构建期开关与状态回读守卫，签名方案与证书不变。
6. **边界与发布**：本项目改善 Android 环境视图一致性（路径、包可见性、部分挂载/stat 视图），不保证通过任何具体游戏反作弊；腾讯 ACE / FairGuard / NProtect / Maple 的运行时完整性、反注入、硬件证明、服务端行为不覆盖；PC 端 Vanguard / EAC / BattlEye 完全不适用。KPM 真机验证仍 0/9；发布说明只有一个半角 `SHA-256:`，未向 GitHub 发布。

## v1.0.23 变更（已发布）

1. **超级用户独立页**：五页导航新增独立页，授权 / 排除列表分标签；只用 KSU `profile get/set -` JSON 并回读确认，`non_root.use_default=false && umount_modules=false` 才视为显式排除，批量加固不会覆盖用户排除；不写二进制 allowlist。
2. **模块更新**：`module.prop` 的可选 `updateJson` 走 HTTPS 代码托管地址白名单，支持可选 SHA-256 与版本码比较；下载后先做 ZIP 兼容性检查，再单次确认安装；设置页新增模块自动检查开关。
3. **外观与反馈**：悬浮半透明底座、背景略暗、重启入口加大、菜单行更紧凑；开关视觉缩小但保留 44dp 触摸目标；设置开关立即显示目标位置，慢速 shell 静默执行并用短 Toast 反馈。
4. **LKM `.ko` 加载**：用户选择 `.ko` 后经 `ksud insmod` 加载，要求加载前 `/proc/modules` 基线为空、加载后回读到模块且返回码为 0；已存在模块不算本次成功；临时文件在取消 / 伪装 / 生命周期结束时清理。
5. **模式文案**：未安装 / 寄生 / 工作 / LKM 改为「哼，还不奉上内核给本小姐」「你的身体可是本小姐的了哦」「乖，内核已经被本小姐收服了」「哼，借你的内核用一用罢了」；已知外部管理器接管本次 su 会话时归到寄生文案。
6. **版本与产物门禁**：versionCode 23 → 24 / versionName 1.0.22 → 1.0.23；APK SHA-256 `44bb925db1ab980137f6ce176cc71dc949f1dd5e8f1ffc9c78f2b33c161029d0`，大小 `14,126,415` 字节，签名方案与证书不变；发布说明绑定精确资产名、versionCode 24 与该哈希。
7. **边界与状态**：本项目改善 Android 环境视图一致性（路径、包可见性、部分挂载/stat 视图），不保证通过任何具体游戏反作弊；腾讯 ACE / FairGuard / NProtect / Maple 的运行时完整性、反注入、硬件证明、服务端行为不覆盖；PC 端 Vanguard / EAC / BattlEye 完全不适用。能力仅限 UID 定向环境视图融合，不修改游戏行为、不绕过服务端风控、不伪造真实 TEE/硬件证明；TracerPid、inline-hook 自检与行为检测不覆盖。KPM 真机验证仍 0/9，所有“生效”回读仅表示结构状态。
8. **发布状态**：代码 commit `f5eb3e9` / tag `v1.0.23` 已推送 Gitee，Release ID `1386581` / 附件 ID `3904066`，发布说明只有一个半角 `SHA-256:`，直链重新下载哈希一致，`releases/latest` = `v1.0.23`；未向 GitHub 发布。4 系 kpimg/kptools 刷 boot 路线未实施。

## v1.0.22 变更（已发布）

1. **自定义背景图**：设置页新增「外观 · 自定义背景图」，选择本地图片后复制到
   `filesDir/custom_background.img`；`AppUi.background()` 优先使用自定义位图，沿用居中裁剪与白色蒙层。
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
   statx before/after 用私有 owner-tagged slot；UID 列表 malformed 则整体拒绝并在 set_uids 一次性发布；
   getdents64 钳制 count/ret、统计 `filter_err`、全过滤时保留占位 dirent；CTL0 copy 失败返回 EFAULT；
   任一 hook 安装失败则全部回滚并清零状态位；mountinfo 只在 4.x 安装，5.x/6.x 与 RANDSTRUCT 显式降级。
7. **状态与一键链口径**：效果读取失败必须保留为失败；配置计数统一使用完整配置集；`allEffective()`
   不再把 KPM 计入检测视角绿灯或清除待重启；KPM 硬前置缺失按「跳过」处理；待重启只由真实配置写入触发。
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
    `mountinfo` 干净降级并保留 statx/getdents hook；owner-tag 槽位碰撞按「不改视图」处理。
    重编 KPM `43288e75…`（20,208 字节）。HMA 的 `configVersion` 解析/重写/回读统一容忍空格，
    profile 选择先校验结构。开机脚本每次重试都重读 App 当前 token；FuseHide `am force-stop`
    失败即中止；开机复查文案改为「视图层判定达标，真机仍待确认」。
15. **全面复查修复**：KSU `supported()` 只校验合法 JSON + `allow_su`，不再因自身
    root-granted profile 缺 `non_root` 而跳过 LKM 加固。HMA 合并与计数改为 JSON 语义解析，
    只统计 scope 实际应用且包含目标的模板；写入前后均回读校验，并优先采用 HMA 管理器活动
    配置，多 profile 时显式提示。KPM 空白占位项清零 `d_ino`/`d_type`；`verify-kpm.py`
    增加节表边界与 SHA pin。伪装密码改 SHA-256 摘要存储（字母数字 4–64 位），新安装
    SuperKey 本机随机持久化；修正 `boot_patch.sh` 引号问题、过期文档口径并归档旧 APK。

## v1.0.21 变更（已发布）

1. **目标域**：新增 20 个内置游戏目标（《三角洲行动》优先）与 20 个检测 App 共用
   `allPackages()` / UID / PathHide / HMA 同一集合；`HideManager` HMA 计数
   修为「检测 + 游戏 + 自定义 + 管理器」。
2. **门控**：补 `io.github.vvb2060.keyattestation`；Ruru 真实包 `icu.nullptr.applistdetector`
   与 Applist Detector 同包去重，删掉永不命中的 `com.byxiaorun.detector`。
3. **qc-hide KPM**：KPM + `libqckpmctl.so` 进 APK，走 supercall CTL0 回读 status；
   KALLSYMS 门禁、RANDSTRUCT/8 UID/newfstatat/openat 降级如实记录。
4. **残留与属性**：补 ACE/春秋路径基线；`qc_props.sh` 只恢复白名单出厂值、清
   `ro.magisk.version`，不碰 `ro.boot.*`，不清零属性区空洞；adb/fastboot 需 opt-in。
5. **边界**：UI / README / DELIVERY 三条口径同步（环境视图、不保证过反作弊、PC 不适用）；
   `kpm/HOOK-GAPS.md` 列 openat/read 与 `/proc/net` 实施清单。
6. **门禁**：versionCode 21 → 22 / versionName 1.0.20 → 1.0.21；APK SHA-256
   `41d454abe46db7d213b06302bc962746ce1edb69991ac633330c49607b2f1f44`，大小
   `14,101,839` 字节，签名方案与证书不变。
7. **发布状态**：commit `234d74b` / `503d98f`、tag `v1.0.21` 已推送 Gitee，Release ID `1382906` / 附件 ID `3884145`，直链重新下载哈希一致，`releases/latest` = `v1.0.21`；未向 GitHub 发布。4 系 kpimg/kptools 刷 boot 路线需单独点头，本版不实施。

## v1.0.20 变更（已发布）

1. **KSU 风格自由授权**：模块页「KSU 超级用户授权」列出已安装非系统应用，走本会话 `ksud profile get <pkg>` / `profile set -` JSON 授权与撤销，写后回读；排除本包名。不支持 profile JSON 的后端只提示、关闭入口，绝不手写 `/data/adb/ksu/.allowlist` 二进制 allowlist。上游 KernelSU / SukiSU 无 allowlist CLI；KernelSU-Next 3.4+ / dev 与 SukiSU 的 `temporary-root apply` 是 manager 写路径，本实现只依赖公开可查的 KSUN `profile get/set`（`stored` 只读，`allow_su=true` 带 `root`、`false` 带 `non_root`）。
2. **临时 / 永久 root 隐藏二选一**：各 5 个模块，按序下载 → pin SHA-256 校验 → 唯一活动后端安装 → 回读状态；失败仅把已装模块标记 `remove` 回滚，不谎称卸载成功。云端 `v2.0` Release 补齐 10 个 ZIP，新增 `perm_5_assistant.zip` / `temp_4_uidfake.zip` / `temp_5_assistant.zip`，12 个现有资产重下回读哈希全部一致。
3. **「越狱模式」改名 LKM 模式**：新增 `@@LKM_INFO`（`ksud debug info` 的 lkm / late-load）与外部提权、Binder 回退证据统一进入 LKM 模式；软重启与提醒改 LKM 口径。历史变更记录里的「越狱」保留原样，指同一状态。
4. **LKM 增强隐藏**：一键隐藏及模块页显式按钮对检测 App 下发 `non_root.umount_modules=true` / `allow_su=false`，已有 Root 授权应用不变，逐项 `profile get` 回读后按确认数报告；这是配置回读计数，不是检测视角 mountinfo / AVC / 检测 App 视图的生效证明。本机无真机，未做 `statx/getdents/mountinfo/AVC` 真机回读，不宣称已生效。
5. **审计修复**：隐藏页安装按钮改按 pinned 文件名查找，去掉 `CloudManager.FILES` 数组顺序耦合；删除无调用者的旧三模块 `TempRootManager`；修正授权入口与「请用原生管理器」旧提示的矛盾。
6. **约束不变**：签名 V1 + V2 only / V3/V3.1/V4 false、证书摘要不变；不 force-stop 倾城；默认解锁密码 `qingcheng` 不强制改，空密码保存视为「不修改」；TOFU 首信任窗口拒绝执行未校验脚本；升级模块后 PIN 不匹配提示删除 `/data/adb/qc_keymint_script.sha256` 重试；第三方 KPM `selinux_hook`、`Nohello` 不默认嵌入；不换整内核、不用别机 GKI/SUSFS 预编译内核。
7. **版本与资产守卫**：versionCode 20 → 21 / versionName 1.0.19 → 1.0.20；APK SHA-256 `944b7aefca3644c470bf9a1effc877c1d025862217ddc041485720112a99a815`，大小 `14,077,049` 字节，签名方案与证书不变。

---

## v1.0.19 变更（已发布）

1. **后端与版本探针**：Magisk / KernelSU / APatch 路径探测与版本探针共用清单，补 `command -v` 兜底；只有唯一确认的活动后端才允许安装模块。残留提权工具文件受 `knownManagerLocal` 门控，不再把本地管理器 Root 误判成「越狱模式」。
2. **stdin 回退预算**：8s 短探针先确认通道，再把调用方完整超时（刷写 600s）交给真正的命令；Shizuku 与直接 su 两条线同口径，假候选不再各吃 600s。
3. **非零退出码**：`Shell.bridgeUsable()` 与 `ShizukuBridge.remoteUsable()` 都认真实 shell 退出码；设计内 `exit 2`（跳过）/ `RC=1`（部分失败）不再被改写成 `EXEC_ERROR`，真实日志保留。
4. **模块扫描 tri-state**：超时 / 输出不完整显示「模块列表未验证（扫描超时）」并可重试；Root 撤销 / 恢复用 `loadEpoch` 作废旧回调，列表不再锁死。
5. **UmountPATH**：去重后写临时文件再 `mv` 原子替换；写入失败、条目不足都置 `RC=1`。
6. **Ommega PIN**：首次写入失败或回读不一致直接 `exit 1`，TOFU 未落盘不再报成功；`fp_spoof` 纳入全量实证判定。
7. **安装与缓存**：本地 / 云端 ZIP 在所有成功与取消路径删除临时文件；`INSTALL_BUSY` 串行三处安装入口，取消令牌覆盖安装回调；成功退出码为准，不再用 stdout 子串误判失败。
8. **隐藏与刷写正确性**：包名 `grep -F` / `grep -Fx` 精确匹配；`securityLevel` 锚定值后再判定，注释不再伪造 StrongBox；备份名带 PID + 冲突避让；HMA JSON 括号失衡不再写坏配置；mountinfo 全字段采集；刷写确认槽位与执行槽位一致；PatchEngine 用路径边界校验防兄弟目录穿透。
9. **开机 / 重启**：开机广播等 `result=1` 才停；重启 `DONE0` 不再误判失败，ksud 显式 `skip soft_reboot` 才回退；错误文本只在受保护命令区扫描。
10. **KPM 口径**：`qc-hide` 修 getdents64 `argn(1)/argn(2)`、AArch32 号 217（旧 220 实为 `madvise`）、compat 独立解绑、statx before-hook 捕获消除 TOCTOU、`compat_copy_to_user` 返回值与 UID 溢出；重编产物 `45515d82…` 仅结构校验，真机 0/9 未验证，**不进 APK、不计入 4 系评分**（此句仅适用于 v1.0.19；v1.0.21 起该 KPM 已入 APK 并有哈希门禁，但仍不计入 4 系评分）。
11. **版本与资产守卫**：versionCode 19 → 20 / versionName 1.0.18 → 1.0.19；APK SHA-256 `e8288730e8637b932befb57f2e36ec8fbe015d9b68024e35504b09f732486154`，大小 `14,072,953` 字节；签名 V1 + V2 only、V3/V3.1/V4 false，证书 `fa2f94da…` 不变。

> 已知遗留（未修，`assets/patch/` 内且无 Java 调用者）：`util_functions.sh:install_apatch()` 只传 1 个参数给 `boot_patch.sh`，以及该脚本可能复用 cwd 中陈旧 `kernel` / `ori.img`。本版本不触碰这些资产，build 哈希守卫保持原值；手动调用须在干净目录传齐 `<superkey> <bootimage> <flash_to_device>`。

---

## v1.0.18 变更（已发布）

1. **UmountPATH 不再写错文件（严重）**：`DetectCatalog.umountPathScript()` 内层 `for f` 不再覆盖外层目标；外层存 `TARGET`，内层模块扫描用 `mp`。旧版实际把路径表写进最后一个 `module.prop`，真正的 `/data/adb/ap/UmountPATH` / `/data/adb/fp/UmountPATH` 从未更新，属于假绿且会破坏模块元数据；v1.0.17 文档中的动态重写到本版才真正生效。
2. **Ommega 配置写入安全**：token 换行校验改 `indexOf('\r'/'\\n')`，两个以上换行无法绕过 `printf` 注入；备份 `.bak.*` 也 `chmod 600`；诱饵普通文件在真路径已存在时只另存 `.decoy.bak.*`，不再反向覆盖真配置；三元提醒加括号；状态脚本计数器与配置路径变量分离。
3. **Binder 身份验真**：`ShizukuProvider` 以「包名 + 签名证书 SHA-256」白名单替代可抢注的 normal API 权限（Shizuku 官方 `268b5590…`，Stellar 月虹 `1a60ac1c…`；两枚摘要已用官方 v13.6.0 APK 与月虹 v1.1 / v1.0.19 APK 经 `apksigner --print-certs` 实测核对）；stdin 回退必须同 shell `id -u = 0`；`__QC_RC=` 只取 `__QC_END__` 之后的 wrapper 行。
4. **更新链**：独立哈希 / 资产绑定哈希跨类冲突硬失败；100 MB 上限与文档一致；Gitee URL 与重定向落地均要求 443；安装前 Provider 复核 SHA-256，安装 Intent pin 到系统安装器。
5. **状态不假死**：`LogStore.read()` 把历史写错警告附在日志末尾而不是吞掉整页；设置页清 pending 只清已实证开关位，保留 `one_click_hide`，重启复检用完整实证门判定；隐藏页 / 自查页后台回调补 `alive()` 与异常兜底。
6. **主线程减负 / 广播来源**：图标读取保存、ZIP 模块检查移入 `runBg()`，图标上限 2 MB；`ROOT_GRANTED` 在 API ≤33 无法验发送者时直接丢弃，`USER_PRESENT` 在 API 34+ 要求系统 uid 1000。
7. **Ommega PIN 边界与升级出路**：`script3.sh` PIN 保持 TOFU（首次执行记录当前 hash，首次前被替换无法在 App 侧识别）；安装可信模块后立刻点一次一键隐藏钉住 PIN。合法升级后 hash 变更仍拒绝执行，文案已补「确认来源可信后删除 `/data/adb/qc_keymint_script.sha256` 再试，首次执行重新记录」。PIN 只锁脚本，不锁脚本远程下载的 TS；属模块供应链边界，不改变 App 不内置 token / 不连 relay 的口径。
8. **隐身 / 更新体验收口**：已验证 APK 哈希持久化到 `qingcheng_update`（commit），重启进程不再删除旧下载，加载时仍复算 SHA-256；密码留空不再恢复默认而是「不修改」，默认密码仍兼容但提示建议更换；失败 5 次锁 30 秒并落盘，重启不能绕过；API < 34 丢弃 `USER_PRESENT` 同名广播；`CheckPage` 删除死变量 `fresh`。
9. **版本与资产守卫**：versionCode 19 / versionName 1.0.18，APK SHA-256 `3f9ec913f10a5a267f9741e4ee771e00b37fc4255df2bc846ee6b14b9f1d8793`，大小 `14,068,857` 字节；签名 V1 + V2 only、V3/V4 false，证书 `fa2f94da…` 不变。四系隐藏边界、开机自启与隐身规则不变。

## v1.0.17 变更（已发布）

1. **真实 UID 而非 shell UID**：`HideManager` 通过 `pm list packages -U` 找到已安装检测 App 的 UID，用 `su <uid> -c` 跑同一份只读探测；Root 与检测 UID 双侧对比 `getenforce`、`uname -r`、构建指纹 / 时间、su 路径、模块挂载与 HMA 管理器包可见数。未安装目标时退回本 App UID 并标注，不冒充 UID 生效证据。
2. **痕迹只读对比 + 精确分诊**：挂载隐藏必须 `/proc/mounts` 与 `/proc/self/mountinfo` 双侧都下降才判「已生效」（春秋类挂载扫描读 mountinfo，只看 mounts 是假阳性）；另追加 cmdline / bootconfig / maps 命中数只读对比。自查报告明确写出：本次能救 DenyList 覆盖（含自定义目标）、可见启动属性、密钥证书链（target 命中时）；本次救不了春秋 MountScanProbeService / ZygoteProbeService / ReadFaultSourceService、Maple IsolatedRuntimeBaselineService 等 Native / 内核痕迹层——收紧判定只会把假绿打成真红，不会变绿。不修改启动参数、不 hook maps / AVC / Kprobe，硬件 Key Attestation / Play Integrity 无法伪造。
3. **本地自定义目标**：设置页手填包名存 `qingcheng_targets`，与固定 20 个合并下发到 DenyList / PathHide / HMA；不走云端。HMA 内置 JSON 合并黑名单与 scope 后逐项回读，规则完整性不再等于效果。
4. **4 系可见值 + UmountPATH 动态化**：`fp_spoof` 生成 `uts_config`（含 `build_date` / `fingerprint`），有 `resetprop` 时只改可见属性；`fp_umount` 的 `UmountPATH` 静态表只作基线，每次下发从 `/proc/self/mountinfo` 抓 `/data/adb`、`/data/local/tmp`、`/modules` 的挂载点 / 源合并去重重写，不再只在空文件初始化——静态表漏掉的运行时挂载是春秋 MountScanProbeService 的抓手。硬件 Key Attestation / Play Integrity 不变。
5. **回读防假绿四补**：① 收集全部已安装检测 UID（不设上限，`DET_COUNT` 与 `DET_UIDS` 严格对齐）逐个 `su <uid>` 探测，任一 UID 仍见挂载 / su 即判未隐藏；② 明细写明 su domain ≠ 真实 app domain，不替代 Maple policy oracle；③ TrickyStore 逐个校验所有 target，不再写死一个包名；④ `oh_my_keymint` 脚本指纹 TOFU，变更即拒执行，缺 `sha256sum` 直接失败。
5.1 **KSU 三件套验真**：`selinux_hide` / `mount_hide` / `kernel_umount` 逐个 check，unsupported / managed 跳过并打印；`feature set` 后 `feature save` 必须成功、三个 feature 全部 get 回读 `Value:1` / `Status:enabled`，缺一即失败（重启不持久化等于白做）。
5.2 **pendingReboot 不再被 stealth 门吞**：Root 在 onResume 之后才授予（隐身解锁 / 提权广播）时，`reloadRoot()` 拿到 Root 后重新触发 `recheckPendingHide()`。
6. **三态与重启复检**：开关显示「已生效 / 已写入·待重启 / 未生效」；`hide_pending_reboot` 下次启动自动复检并 toast。
7. **「工作中」三条件**：镜像已装 + 自有内核 Root（ksud 或 4 系 apd/kpimg 版本探针）+ 无已知管理器，缺一不可；安装标记改 `commit()`。
8. **5/6 系边界**：mount_hide / selinux_hide 内核态对春秋 mountinfo / Maple policy oracle 有机会改善，但 feature check unsupported 静默跳过、SUSFS 未打包（KSU mount hide ≠ SUSFS）、KSU 管理器须装且被 HMA 藏会与「工作中」无管理器条件冲突、KMI 不匹配回退 Boot 注入；zygote / read fault / isolated baseline / Play Integrity 两代都不解决。自查报告已写明。
9. **版本与资产守卫**：versionCode 18 / versionName 1.0.17，SHA-256 `ba1e6b9203cc1af12b9a28378dd2639b719e3106358b3f58ae09721aab85fef6`，大小 `14,064,761` 字节，签名方案与证书不变。源码与 APK 已 push 到 Gitee `origin`；Release `v1.0.17` 已创建并上传精确资产名 `qingcheng-mask-v1.0.17.apk`；未碰 GitHub。
10. **Ommega 可选路径 + present 统一**：状态页新增「远程 TEE 转发」，只读 `/data/adb/ommega/ommegadata/config`（软链指向 `/data/misc/keystore/ommega`）与本地 status；严门要求 remote=on、url/token/device_id 齐全、B 端在线、securityLevel=TrustedEnvironment/StrongBox、链根 Google、无 revoked、challenge 绑定，token 不回显。App 不连 relay、不内置 token；『自动配置』只写用户填的值，模块从官方 Releases 自取，云端仓库不含 Ommega；B 端需 BL locked + TEE 有效。状态脚本、`detect()`、`applyAll()`、`applyStep()` 共用同一 `OmState` 解析：只有完整实证门（配置 + 在线 B 端 + 链字段）才触发互斥跳过，避免「模块已装但配置没好」或「B 端掉线」把必做步骤砍成 4 项、三套 keystore 全空却报成功；tail 明写「必做 N/N 只代表基础隐藏链执行完毕，不等于 RKA 已通」。未装/未配好只跳过不计失败，只读校验不触发 pendingReboot；status 取 mtime 最新文件、grep 加行首锚点并排除 `not_bound`，`revoked` 允许行尾注释；RKA 已实证时未安装的本地密钥模块显示「本路线不需要」而非硬 FAIL；PathHide / UmountPATH 按 `module.prop` 的 `id` 发现 Ommega 目录，不猜目录名。
11. **Ommega 小白入口 + 本地自动配置**：第 7 张卡新增「官方下载页」「复制链接」「自动配置」。下载页点击自动复制官方 Releases 链接并跳浏览器，打不开可直接粘贴；自动配置弹地址 / token / 设备号三项，支持「从剪切板填入」（认 `key: value`、`key=value`、裸 URL）与「复制三项」，写入前校验格式。写入只做本地事：按 `module.prop` 的 `id` 定位模块目录、必要时把 `config` 软链修到 `/data/misc/keystore/ommega/config`（旧普通文件先迁到真路径）、先备份**软链指向的真文件**，再按 key 只替换 remote/url/token/device_id，保留 `tls_insecure` / `mode` / 超时等其他配置；地址强限 https、token 原样不 trim，写完自动刷新状态页。App 不内置地址 / token、不连 relay、不碰 boot；不再自动把 token 拷进剪切板，需要时点『复制三项』主动备份。本轮修掉整文件覆盖、误备份软链本身、成功后自动复制 token 三处口子。
12. **自动配置写入安全收口**：config 不再整文件覆盖，改为按 key 删除后追加，保留 `tls_insecure` / `mode` / 超时等其他配置；备份 `readlink -f` 得到的真文件而非软链本身，旧普通文件先迁到真路径再建软链；relay 地址强制 https，token 原样写入不 trim；写完自动刷新状态页，去掉成功后自动复制 token（改为主动点『复制三项』）。设置页 / 隐藏页 / 第 7 步文案统一为「App 不内置地址 / token、不联网；自动配置只写你填的值」。此为独立用户主动入口，不改变一键隐藏第 7 步只读校验语义。
13. **开机后台自启**：设置页诊断区新增「开机后台自启」开关（默认开）和「安装自启模块」。安装后由当前 Root 后端在开机动画阶段执行 `service.sh`，等 Android 就绪后发本地 `BOOT_ROOT_READY`；App 后台等 root 就绪后复查待生效隐藏项，不弹界面、不发通知、不拉 Activity。脚本只调 `getprop` / `sleep` / `am broadcast`，不刷 boot、不改 cmdline/bootconfig、不动 AVC / maps / 挂载 / kprobe / 内核模块；伪装模式或开关关闭时跳过。
14. **打开即有 root 模式**：开机后台真实 su 探测确认的模式写成本地短期种子（12 小时）；每次打开先显示该有 root 模式再重新检测校正，不闪「未安装」；连续两次失败才清除种子。种子仅是显示提示，不是隐藏状态绿勾；首次未探测与伪装模式仍默认「未安装」。
15. **隐身模式更新口径写清**：隐身下不主动检查更新、不弹普通弹窗 / Toast、不拉起 APK 安装；切隐身 dismiss `progressDialogs` + `overlayDialogs` 并 `updateCancelToken++` 作废在飞更新回调。已发出的 `check` / `download` 不做 socket 级硬取消，APK 只落 `update/` 目录不安装，`pendingUpdate` 关掉隐身后才续；唯一保留窗口是伪装页密码解锁框。

## v1.0.16 变更（已发布）

1. **TIMEOUT 三态**：`RebootManager` 把 TIMEOUT 统一归为「不确定」（有无下发标记都一样），不再误报「已下发」；不确定时不补发第二条重启命令，避免把卡死误判为重启中。命令正常结束却没重启、非零退出与错误关键字仍判失败。
2. **云端 RCE 面收敛**：`CloudManager.validateBase()` 只允许倾城官方 Gitee HTTPS 仓库（`gitee.com` 子域、路径 `/z20121226/`、端口 443），保存时与下载时双重校验；设置页明确提示模块脚本会以 Root 执行。任意 HTTPS 自定义源不再能加载带 `customize.sh` 的 ZIP。
3. **Root 后端仲裁**：`RootManager` 按本次 su 路径归属后端，只有唯一版本探针时采信；多探针残留一律视为「通用 su」，不再硬编码 APatch > KSU > Magisk。`ModuleManager.install()` 只走唯一确认的活动后端，无法确认时拒绝安装，避免装进非活动管理器还报成功。
4. **模块协议防伪造**：扫描终止符改为每个 shell 用 `$$` 生成，`module.prop` 无法提前退出数据段伪造 `FLAGS` / `@@BEGIN`；目录只接受 `/data/adb/modules/<安全 ID>`；`r.ok()` 与 `@@SCAN_END` 缺失时返回空列表，不展示残缺状态。KMI / 内核不兼容模块 `blocking` 阻断，三步链路中途失败会标记已装模块 `remove` 回滚。
5. **Binder 与 su 探测**：`ShizukuBridge` / `Shell` 只接受成功的远程结果（或带重启标记的超时），坏掉的 binder 不再遮蔽直接 su；stdin 结果缺 `__QC_BEGIN__` 不再 substring(11,e)。su 探测改为 2.5 秒短探针 + 50 秒总预算；进程退出后等输出读取完成再 snapshot，避免截断尾部 `@@END`。
6. **镜像魔数**：`vendor_boot` 官方魔数 `VNDRBOOT`（8 字节）纠正了 `VENDORBOOT` 误写，覆盖 `FlashManager` 直刷、`PatchEngine` / `LkmPatchEngine` 输出校验与文件名兜底搜索；文档同步。
7. **隐藏链路细节**：Magisk DenyList 逐项统计成功/失败并置失败码；HMA 配置读写优先选择带 `config.json` 的目录；日志轮转失败会截断并提示，不再静默丢错或无限增长。
8. **更新校验绑定**：`UpdateManager` 要求发布说明包含 tag，SHA-256 与 tag / 精确资产名绑定；多个冲突哈希中止更新，不再取第一个。资产 URL 仍强制 Gitee HTTPS。
9. **版本与资产守卫**：versionCode 16 → 17 / versionName 1.0.15 → 1.0.16；APK SHA-256 守卫更新为 `87f22ea1c2cab5a631188f6c81d1497ddd0f5f0e904cd85b14cb9a4f41c4f4f2`。签名仍为 V1 + V2 only、V3 关闭，签名块 pair 与证书 SHA-256 不变；固定四页导航、模块双标签、模式自动检测与隐身字母密码策略不变。

---

## v1.0.15 变更（已发布）

1. **重启授权识别修正**：`RebootManager` 的 `id -u` 复检改用 `Shell.uidOk()` 逐行扫描，兼容外部 su 在 uid 前打印 banner / 警告的实际情况；此前会把 DF / GhostLock / GhostKey / `/data/local/tmp/su` 等会话误判成授权失效，导致全部重启选项静默无操作。
2. **越狱软重启修复**：越狱模式与非 KSU 后端不再调用会因 KernelSU UAPI 不匹配而退出 0 却只写 logcat 的 `libksud.so soft-reboot`，改用 `svc power reboot userspace`；旧设备回退 `setprop + stop + start`，确认框明确提示只重启 Framework。KSU 非越狱后端仍优先 ksud，但若未触发重启会用正向标记检测并自动回退。
3. **重启下发判定收紧**：所有重启命令包裹发送 / 完成标记；命令正常结束但未触发重启、普通非零退出、Permission denied 等明确报错；真正重启杀掉 shell 造成的 TIMEOUT 不再误报失败。越狱模式对所有重启都提示临时 Root 会失效，Download / EDL 明确标注 App 无法验证最终模式。
4. **面具页文案**：按用户确认改为傲娇小萝莉 + 大小姐语气；固定四页导航、模块双标签、模式自动检测、默认未安装与隐身字母密码策略不变。
5. **版本与资产守卫**：versionCode 15 → 16 / versionName 1.0.14 → 1.0.15；APK SHA-256 守卫更新为 `de53a699b8647ac6461fcdf6fadf39b315ab0fef118208cfd8e683e90d636731`。签名仍为 V1 + V2 only、V3 关闭，签名块 pair 与证书 SHA-256 不变。

---

## v1.0.14 变更（已发布）

1. **云端下载重定向误报**：Gitee Release 资源会 302 到官方 CDN `foruda.gitee.com`；旧代码要求重定向前后主机完全一致，导致所有云端模块报「下载链接被重定向」。现在原始地址为 `gitee.com` / `*.gitee.com` 时，允许落地在任意 Gitee 子域（仍强制 HTTPS）；非 Gitee 的自定义云端地址仍要求同主机落地。
2. **边界不变**：默认云端地址仍禁止被改写为非 Gitee 主机；ZIP 魔数与 100 MB 上限不变；更新 APK 仍强制 Gitee HTTPS、精确资产名与半角 `SHA-256:` 校验。
3. **既有修复保留**：v1.0.12 的背景、开关竞态与 `@@GET` 回读隔离；v1.0.13 的重复启动、伪装解锁、越狱识别与傲娇语气覆盖均不受影响。固定四页导航、两个模块标签、模式自动检测与隐身密码策略不变。
4. **版本与资产守卫**：versionCode 14 → 15 / versionName 1.0.13 → 1.0.14；APK SHA-256 守卫更新为 `9143c8af348e0927fe2d6d0ef10dc5c1a6ac13cad45fde62bfeec781b0b68d0c`。签名仍为 V1 + V2 only、V3 关闭，签名块 pair 与证书 SHA-256 不变。

---

## v1.0.13 变更（已发布）

1. **重复打开闪退**：`onNewIntent()` 只在伪装状态变化时重新路由，不再为每次 `singleTask` 启动重建 UI；`switchTab()` 挂载缓存页面前先解绑旧 parent。
2. **伪装首次解锁闪退**：`showFakeGate()` 清空页面 / 导航缓存并重置 tab，`setStealth()` 改为 `commit()` 同步落盘，解锁后重建全新页面树。
3. **越狱模式识别**：`@@ID` 逐行识别 uid=0；KernelSU allowlist 中本包名作为 SU Manager 纳入实证；Binder 到达后触发复检；检测序号防止旧回调覆盖，越狱状态需连续两次失败才回退；自查页新检测成功后回灌主界面模式。
4. **傲娇语气扩覆盖**：各页副标题、按钮、toast、对话框与提示从约 10 处扩展到 40+ 处；技术日志、shell 命令与机器校验字符串不变。
5. **版本与资产守卫**：versionCode 13 → 14 / versionName 1.0.12 → 1.0.13；APK SHA-256 守卫更新为 `f15b005e036cf28c84b7065a7d33bc34e23a66f9533b365c583bca08d6819669`。签名仍为 V1 + V2 only、V3 关闭，证书 SHA-256 不变。

---

## v1.0.12 变更（已发布）

1. **背景图可见度**：卡片玻璃从 `0xE6FFFFFF`(90%) / `0xB8ECF5FF`(72%) 降到 `0x9EFFFFFF`(62%) / `0x7CD4F0FF`(49%)，全屏白色遮罩从 20/14/24% 降到 8/4/10%；文字颜色同步调深，背景图清晰可见。
2. **开关竞态修复**：切换开关时 `invalidateStatusLoad()` 递增 `statusGeneration` 并释放加载标记，使在飞的旧检测失效；按开关的 `latestToggleSeq` 阻止较慢的旧回调覆盖新值；死 Activity 不再回写缓存。
3. **回读解析隔离**：`setKsuFeature` 用 `echo '@@GET'` 分隔，只解析 `RootManager.section(out, "@@GET")` 的权威回读值。`CenterCropDrawable.getOpacity()` 按 alpha 返回 OPAQUE/TRANSLUCENT。
4. **版本与资产守卫**：versionCode 12 → 13 / versionName 1.0.11 → 1.0.12；最终 APK 哈希守卫更新为 `58a73515c796fd43aec9825913d2587f0d39a8a1fb849ef9e086894889eabf25`。签名仍为 V1 + V2 only、V3 关闭，证书 SHA-256 不变。

---

## v1.0.11 变更（已发布）

1. **背景图比例 / 撕裂修复**：`AppUi.background()` 去掉 `BitmapDrawable` 的 `CLAMP` tile 模式（该模式把原图按像素尺寸钉在左上角，正是比例不足 / 撕裂 / 拉伸的根因），改为 `CenterCropDrawable` 按 View 尺寸等比覆盖并居中裁剪；轻遮罩保留，面具页与伪装页同时生效。
2. **隐藏开关状态回退修复**：`HideManager.statusScript()` 用 `tr '\n' ' '` 读取 `ksud feature get` 完整多行输出；新增 `featureState()` 解析 `Value:` / `Status:` / `enabled` / `0|1`，兼容旧版裸值。`SettingsPage` 写入后回读确认，仅确认成功保留开关位置，失败自动回滚并 toast 提示，解决「打开成功但开关显示关闭」。
3. **傲娇字体与语气**：新增开源手写体 `assets/fonts/qc_tsundere.ttf`（Ma Shan Zheng，OFL 见 `assets/fonts/OFL-tsundere.txt`），标题 / 小标题 / 胶囊 / 按钮 / ghost 使用该字体，正文保留圆体；设置页、自查页、面具页与 toast 加入「哼，才不是…」「笨蛋」等傲娇语气文案。
4. **版本与资产守卫**：versionCode 11 → 12 / versionName 1.0.10 → 1.0.11；构建期新增两份字体 SHA-256 断言，最终 APK 哈希守卫更新为 `aa9bcb2dd11fc2811389200eb676cfc6b4ec1a7a31b835e651c3a285aeb68fe1`。签名仍为 V1 + V2 only、V3 关闭，证书 SHA-256 不变。

---

## 本轮变更摘要

1. **删除拨号盘密令**：`SecretCodeReceiver.java`、`AndroidManifest.xml` 中的 `android.provider.Telephony.SECRET_CODE` 过滤器和 `POST_NOTIFICATIONS` 权限全部移除；仅保留密码解锁。
2. **四个主页面**：`首页/模块/隐藏/检测/刷机/设置` 改为 `面具 / 模块 / 功能 / 设置`。
3. **KSU 风格面具首页**：`MaskPage.java` 顶部「未安装」卡片点击进入三项操作（选择并修补 / 直接安装 / 安装到其他槽位）；删除 7KSU 修补入口。
4. **四种自动检测模式**：未安装（默认）、寄生模式（外部管理器给 Root）、工作中（刷入镜像后的内核级 Root）、越狱模式（DF / GhostLock 直接把 Root 授予倾城，或外部工具 shell 经 Binder 回退，不创造漏洞）。模式不可手动切换，Root 状态变化后自动刷新并跳转到面具页。
5. **修补分流**：4 系全版本走 LKM【加强版】（增强 kpimg/kptools 通用内核注入，非 insmod `.ko`）；5/6 系走 KSU 类 LKM【增强综合版】（KMI 精确匹配 + ramdisk/insmod，无匹配时回退 Boot 注入并附完整校验）。
6. **设置页**：隐藏能力全部改为 Switch：KSU 三项 + 内核 4 系五项 + Magisk DenyList；不支持的内核/缺失的后端会提示跳过，不误报成功。v1.0.10 新增按内核代际的功能地图与「解 BL / 免解 BL」标记。
7. **背景图**：使用用户提供的 JPG 作为全局背景，根布局统一加轻遮罩；不改图标。v1.0.10 同步改为白色/透明玻璃主题与打包可爱圆体。
8. **临时 Root 快捷区**：把原「倾城一键隐藏」的「临时 root 隐藏」路线移植到面具页：云端下载并依次刷入 Zygisk Next → HMA-OSS → FuseHide；同时提供一键配置隐藏、环境自查和打开功能页入口。
9. **文档/文案**：清理 `*#*#9527#*#*`、`*#*#70707#*#*`、7KSU 修补入口等旧描述。
10. **分离越狱与伪装**：「越狱模式」是由 Root 状态自动检测的真实模式；「应用未安装」伪装页由设置页独立开关控制，不再互相触发。
11. **默认未安装**：首次进入且未检测到 Root 时显示「未安装」，不再默认显示寄生模式。
12. **提权信号改为事件驱动**：删除 4 秒前台轮询，改为 `RootSignalReceiver` + `RootSignalBus`：外部工具可发送 `com.qingcheng.mask.action.ROOT_GRANTED` 显式广播，另有 `USER_PRESENT` / `BOOT_COMPLETED` 兜底；收到信号立即刷新并跳转到面具页，未在前台时静默检测并缓存结果供下次启动使用。
13. **越狱模式判定修正**：后端归属只认本次 su 会话的真实证据（`magisk -v` / `ksud -V` / `apd -V` 成功输出或 su 路径），不再因为设备上「安装了某个管理器」或残留文件就把临时 Root 误判为寄生模式；「工作中」还需要本应用刷入标记与 ksud 证据同时成立。
14. **不可手动切换模式**：面具页模式卡片只读；首页大字状态随自动检测结果变化，不再硬编码「未安装」。
15. **KSU 风格重启菜单**：面具页右上角 ⋮ 打开软重启（libksud.so）/ 重启 / 用户空间重启（设备支持时显示）/ Recovery / Bootloader / Download / EDL，与 KSU 当前菜单一致、无 Fastboot 条目；每项二次确认、执行前复检 su、带防抖与执行中保护；越狱模式所有重启都会提示临时 Root 可能失效。
16. **更新加固**：版本提升到 `1.0.2`（versionCode 3）；Gitee Release 说明写入新 APK 哈希；更新下载强制校验 SHA-256，并拦截 HTTPS 被降级重定向。v1.0.10 起发布说明必须包含**半角** `SHA-256:`，全角冒号不再被接受。
17. **文案与一致性修正**：模块页「超级用户」改为「内核级」；设置页关于版本随版本更新；构建脚本增加版本与 V1/V2/V3 断言；更新说明文件不再把临时 Root 描述成仅限三大管理器。
18. **独立提权工具 Root 识别修复（1.0.3）**：`Shell.run()` 不再盲目执行 PATH 里的 `su`，而是先探测实际可用的 su 路径（`/data/local/tmp/su`、`/data/adb/su`、`/system/bin/su` 等）并用 `id -u` 验证；兼容不支持 `-c`、改从 stdin 读命令的极简 su；探测结果写入 Root 检测日志。此前独立工具推入的非 PATH su 会因 `EXEC_ERROR` 导致整个脚本不执行，界面永远停在「未安装」，现在可正确进入越狱模式。

19. **月虹 / Stellar 兼容（1.0.4）**：新增标准 Shizuku/Stellar Binder 客户端（`ShizukuProvider` + `ShizukuBridge`）。月虹通过 `ksud late-load --allow-shell` 把 Root 留在 shell 进程，普通 App 直接执行 su 会失败；现在通过 Binder 借用该已提权的 shell，用 `id -u` 实证后进入越狱模式。后端归属标记为「外部提权工具」，不会被误判成寄生或工作中。保留直接 su 通道作为首选/回退。
20. **v1.0.5 协议修正**：按月虹 v1.7.1 重写双通道 attach：`moe.shizuku.server.IShizukuService`（API 13 / 回退 14）与 `com.stellar.server.IStellarService`（API 103，callback `com.stellar.server.IStellarApplication`）；两个 exported provider authority `com.qingcheng.mask.shizuku` / `com.qingcheng.mask.stellar`；兼容 `moe.shizuku.api.BinderContainer.binder` 与 `com.stellar.api.BinderContainer.e`；`IRemoteProcess` 按可注入 descriptor 兼容两套 wire layout。修复 `getBinder` 空 Bundle 导致 provider 直接返回 null 的问题；transact 112 使用正确参数 `stellar`。
21. **附件对标修复**：HMA 配置改为只以 `DetectCatalog.APPS` 20 个固定包名为目标源，`configVersion` 从内置配置读取（不再硬编码 93），写入后回读模板与 scope 覆盖 20/20；隐藏状态新增 applied / failed / reboot_required / unsupported / managed 表达；「规则完整性」与「已安装 n/20」分开显示；伪装密码强制 A-Z / a-z（UI 过滤 + 存储校验），默认仍是 `qingcheng`。未移植 CPU/MIDR、uname/build time、cmdline/bootconfig、AVC、maps、SUS mount、Kprobe hook 等高侵入反检测能力。
22. **v1.0.6 全提权链路适配（v1.0.6）**：su 候选扩展为 Magisk / KernelSU / APatch 常规路径，以及 `/data/local/tmp/su`、`/odm/bin/su`、`/product/bin/su`、`/apex/com.android.virt/bin/su`、`/debug_ramdisk/su` 等月虹 DF/DirtyFrag、GhostKey CVE98260、GhostLock 落地路径；检测脚本同步探测这些路径的 `ksud -V` / `apd -V` 与工具痕迹。上述外部提权即使最终接管 KernelSU，也按「越狱模式」显示，不因设备里装了管理器误判为寄生。`roro.stellar.permissions` 同时声明 `stellar,follow_stellar_startup`，保留 `.stellar` / `.shizuku` 双 provider，兼容原生 Stellar 与 Shizuku 兼容通道。Binder 不可用时日志明确说明「继续探测已授权 su」，不再把中间态写成最终失败。
23. **LKM 双路线升级（v1.0.6）**：4 系全版本改用增强 KernelPatch 0.13.9 `kpimg` / `kptools`，以通用内核注入型 LKM【加强版】覆盖 3.18–4.x，不伪造 4.x `insmod .ko`；5/6 系改用 KernelSU-Next v3.4.2 官方 aarch64 `kernelsu.ko` + `ksud boot-patch`，按 Android 代际 + 内核小版本精确匹配 KMI，走 LKM【增强综合版】。旧 FolkPatch/APatch `.ko` 不再作为 5/6 默认路线，SUSFS guard 不默认启用，隐藏能力继续只作参考不移植。
24. **K40 / MIUI 13.0.7.0 定向优化（v1.0.6）**：从 boot.img 提取到内核 `4.19.157-perf-g42d3bfdbbffc`、IKCONFIG 完整配置（`CONFIG_MODULES=y`、`CONFIG_MODVERSIONS=y`、`CONFIG_KALLSYMS=y`、`CONFIG_MODULE_SIG` 未开启）与 vermagic `4.19.157-perf-g42d3bfdbbffc SMP preempt mod_unload modversions aarch64`。应用新增精确指纹自动识别，命中时在修补日志标注 K40 定向优化；未命中时完全走原有 4 系通用路线，fail-closed 不加载不匹配模块。当前未打包机型专用 `.ko`（公开源码 4.19.113 与 boot 4.19.157 不一致，且 `g42d3bfdbbffc` 提交未公开，无法验证 CRC/结构布局）。
25. **LKM bug 修复（v1.0.6）**：修正 Android 11 及更早系统被映射成 `android12-5.10` 伪精确 KMI 的问题，改为无法匹配 KMI_LIST 的代际字符串并 fail-closed 回退；`MaskPage.runPatch()` 在派发前强制 `KernelCompat.supported()` 范围检查，阻断 3.10 / 6.19 等越界内核；`CheckPage` 的 KMI 自检改用 `exactKmi()`，不再把 `legacy-*` / `kernel-*` 标成 OK；设置页「关于」文案同步 3.18–6.18 双路线与 8 个 KSU KMI。
26. **发布前只读审查修复（v1.0.6）**：已修补镜像检测改为先用 `kptools unpack` 展开压缩 ramdisk，再扫描 CPIO 条目名与文件内容中的 `kernelsu.ko` / `init.real` / `kernelpatch` / `sevenk.ko` / `ksu_config` 标记；解包失败、无 ramdisk、读文件异常一律 fail-closed，KSU LKM 路线与 Boot 注入回退路线共用同一检测。Root 后端归属不再把 `/data/local/tmp` 残留文件当实证：只有本次 su 会话实际执行的 su/ksud 路径或成功的外部 binder 通道才标记外部提权，已安装并授权的本地管理器优先；新增 `@@KSUD_EXEC` 只记录 `-V` 成功的 ksud。移除 IKCONFIG `CONFIG_KALLSYMS=y` 字符串硬门槛，缺失配置仅记警告，以 `kptools -p` 的 `patch done` 为准。「环境自查」KMI 映射项对受支持的 4 系内核显示 OK。
27. **检测目标对标与隐藏开关校准（v1.0.7）**：按 20 个检测 APK 静态分析收紧隐藏配置：HMA 黑名单扩至 20 个检测 App + 20 个面具/管理器包名，开启安装来源伪装；FuseHide / TrickyStore / DenyList 固定覆盖 20 个检测目标；设置页隐藏区全部改为 Switch，保留 KSU 三项并与 KernelPatch / APatch / FolkPatch 标记开关合并；FolkPatch PathHide 按检测 App UID 下发 `paths/uids/uid_mode`，解析不到 UID 时跳过以免全局误伤，Hide / Umount 调用 `fpd` 立即生效；启动属性用 `resetprop` 伪装可见值，不伪造 Key Attestation / Play Integrity / SafetyNet 结果。
28. **DF / GhostLock 授权提示修复（v1.0.8）**：普通应用不能执行 `/data/local/tmp` 下的 `su`（`untrusted_app` 不能执行 `shell_data_file`，报 SELinux EACCES 13）。现在首页自动检测遇到这种情况会给出明确提示：在 DF / GhostLock 里选择 `com.qingcheng.mask` 为 SU 管理器，或在月虹 / Shizuku 管理器把 Root 授权给倾城 Binder；stdin 重试不再对这一类确定的 EACCES 浪费时间。越狱模式仍只由真实 su session 判定，没有管理器授权时不会伪装成已 Root。

29. **KSU 资产链与 Binder 回退（v1.0.9）**：8 个外部 `kernelsu.ko` 与 `libksud.so` 内置 8 个 KMI `.ko` 的 `EXPECTED_HASH` 全部替换为倾城证书 SHA-256；`EXPECTED_SIZE` 仍为 776 / `0x308`，与倾城 DER 长度一致。DF / GhostLock 可直接选择 `com.qingcheng.mask` 作为 SU 管理器，Root 直接交给倾城，不再要求另装 KSU / Magisk / APatch 管理器；若 Root 只在外部工具 shell，则沿用 Stellar / Shizuku Binder 回退并以 `id -u = 0` 实证。构建脚本新增证书断言防止回退到官方 hash。

30. **v1.0.10 验签 / 模式 / UI 修复**：正式 APK 改为 V1 + V2 only，禁止 V3 pair `0xF05368C0`，构建期断言签名块 pair 仅 `0x7109871A` / `0x42726577`；`libksud.so` manager Activity 字符串改为 `com.qingcheng.mask.ui.MainActivity` 并加 Manifest alias。模式判定改为外部提权实证/工具痕迹优先于已安装管理器：DF / GhostLock / GhostKey / DFRoot / 真实 Binder Root 一律显示「越狱模式」。设置页新增按 4 系与 5/6 系分组的功能介绍，并标注每项是否需解 BL；全局换成白色/透明玻璃主题、用户指定背景图与开源可爱圆体字体（OFL）。v1.0.9 不发布 Release。

31. **v1.0.10 全面 bug 复查**：修复 su 缓存不失效导致的授权/撤销后模式滞留、并发诊断串扰、无时限 su 探测、Binder attach 失败被「已连接」覆盖、伪装退出后 Root 信息过期、死 Activity 回写、残留工具文件压过本地管理器、隐藏/改名管理器误判为越狱模式；更新链固定 Gitee HTTPS 域名、精确 Release 资产名与半角 `SHA-256:`，ZIP 条目时间归一并加入最终 APK 哈希断言；修补内核版本改为设备读取只读，LKM 模块打包补 `.ko` 哈希校验，刷入超时明确提示未确认写入；UI 修复状态栏避让、API 24/25 导航栏、弹窗系统栏、设置页文案换行与异步 Switch 竞态、长标签截断、功能页子标签记忆、小字对比度，并移除重复遮罩与废弃控件。

---

## 已实现功能

### 四个主页面

1. **面具**：专属背景图 + 状态卡（随模式变化）+ 右上角 KSU 风格重启菜单 + 机型信息 + 四种自动检测模式 + 修补/直刷入口 + 临时 Root 快捷区；修补结果保留路径、分区、内核与 SHA-256，可查看日志。
2. **模块 / 内核级**：扫描 `/data/adb/modules`，解析 `module.prop`，支持启用/禁用、标记卸载、Action、详情、自定义图标；ZIP 安装前离线检查 `.ko` / KMI / WebUI / Zygisk；内核级页展示后端、SU 路径、原生管理器、Magisk 授权记录与内核能力。
3. **功能**：子标签「一键隐藏」与「环境自查」。一键隐藏配置 6 步链路：FuseHide、Zygisk Next、HMA-OSS、内核级隐藏、TrickyStore、隐藏 BL；每步可单独配置，缺失模块会明确提示。环境自查覆盖 Root、内核、KMI、SELinux、启动状态、分区与槽位、后端路径、模块数、隐藏链路和 20 个检测目标。
4. **设置**：隐藏开关全覆盖（KSU 三项、4 系五项、Magisk DenyList）、云端地址、Root Shell / KSU 特性诊断、日志、版本检查与更新、密码修改、关于与能力边界。

### 修补与直刷

- **4 系全版本**：`PatchEngine.fpPatch()` → 增强 `kpimg` / `kptools`：`unpack → -p -S superkey -k kpimg → repack`。这是通用内核注入型 LKM【加强版】，不是 `insmod .ko`。
- **5.x / 6.x**：`PatchEngine.exclusivePatch()`（KSU 类 LKM【增强综合版】）：
  - 精确 KMI：`LkmPatchEngine.patchWithKsuKo()` 调用 `ksud boot-patch -b <image> -m <kernelsu.ko> -o <dir> --kmi <kmi> --out-name <name>`，把 KSU-Next `kernelsu.ko` 注入 ramdisk；分区由倾城校验并仅用于产物命名/刷回记录，不传 `--partition`（传 `-b` 时对 ksud 无效）。DF / GhostLock 场景 Root 直接授予倾城；本地 KSU 场景仍由对应管理器负责。
  - 无精确 KMI：回退通用 Boot 内核注入，不加载不匹配 `.ko`，日志明确标注路线。
  - 两种路线都校验输出魔数、大小和 SHA-256，失败禁止用于刷入。
- **KBR/启动分区**：用户必须显式确认 `boot / init_boot / vendor_boot`，文件名不可信时绝不静默默认为 `boot`。
- **直刷安全**（`FlashManager.java`）：
  1. 二次确认，明确镜像、分区与目标槽位。
  2. 校验镜像魔数必须为 `ANDROID!` / `VNDRBOOT`。
  3. 写入前完整备份原分区到 `/data/adb/qingcheng/backup/<分区><槽位>_<时间戳>.img`，备份失败立即中止。
  4. `dd` 写入后 `sync` 并回读魔数校验，失败提示「勿重启，用备份恢复」。
  5. 不自动重启、不自动切换活动槽；写另一槽后提示用户自行 `fastboot set_active`。
- 已修补镜像检测保持 fail-closed：先用 `kptools unpack` 展开压缩 ramdisk，再扫描 `sevenk.ko` / `kernelsu.ko` / `init.real` / `kernelpatch` / `ksu_config` 条目名与内容；解包失败、无 ramdisk 或读取异常一律拒绝继续，两条修补路线共用，避免叠加导致无法开机。

### 隐藏与伪装

- 隐藏目标固定为 `DetectCatalog.APPS` 的 20 个检测包名；FuseHide / TrickyStore / DenyList 以这 20 个为目标。HMA 额外把 `DetectCatalog.HIDE_MANAGERS` 的 20 个面具/管理器/隐藏工具包名放入黑名单模板，让检测 App 的 PackageManager 查询看不到它们；scope 固定为 20 个检测 App，安装来源伪装已开启。回读校验 40/40。
- FuseHide 配置脚本保留原 v14 逻辑：主配置 + device-protected 快照、属主/SELinux 修复、RELOAD 广播、损坏时拒绝覆盖。
- 内核级隐藏按后端能力下发（设置页全部是 Switch；KSU 特性读取/保存仅在诊断区）：
  - KernelSU / Next / SukiSU 等：`ksud feature set selinux_hide / mount_hide / kernel_umount` + `save`；`unsupported` / `managed` 跳过。
  - APatch / KernelPatch：`/data/adb/ap/selinux_hide` 标记（需 kernel ≥ 4.19）。
  - FolkPatch：Hide（`hide_service`）、Umount（`umount_service` + `UmountPATH`）、路径隐藏（`pathhide/enabled` + 按检测 App UID 的 `uid_mode/paths/uids`）、内核伪装（`uts_enable`），兼容 `/data/adb/fp/` 与 `/data/adb/.hide_*` 旧路径。
  - 启动属性：Checker / 落叶 / Chunqiu 等读取的 `ro.boot.flash.locked`、`ro.boot.verifiedbootstate`、`ro.secureboot.lockstate`、`ro.boot.vbmeta.device_state` 用 `resetprop` 伪装；不声称能改变 Key Attestation / Play Integrity / SafetyNet 服务端结果。
  - Magisk：DenyList 启用并加入 20 个包名。
- **临时 / 永久 root 隐藏二选一预设（移植自原倾城一键隐藏的两套模块）**：面具页选择「临时 root 隐藏」或「永久 root 隐藏」，按序下载并刷入各 5 个模块。
  - 临时：`temp_1_zygisk.zip`、`temp_2_hma.zip`、`temp_3_fusehide.zip`、`temp_4_uidfake.zip`、`temp_5_assistant.zip`（Zygisk Next / HMA-OSS / Zygisk-FuseHide / HMA UID Fake / Zygisk Assistant）。
  - 永久：`perm_1_zygisk.zip`、`perm_2_hma.zip`、`perm_3_ommega.zip`、`perm_4_keymint.zip`、`perm_5_assistant.zip`（Zygisk Next / HMA-OSS / Ommega / 隐藏 BL·KeyMint / Zygisk Assistant）。`perm_3_ommega.zip` 固定 SHA-256 `e276d60e3d9be9c44f8787fbec2beb494d9053c397f236ab6a81615ec36012ef`，29,731,262 字节；不内置 relay/token，Ommega 自动配置只写用户填值。
  - 10 个 ZIP 均从官方 Gitee `v2.0` Release 下载并按 pin SHA-256 校验；只使用唯一确认的活动后端安装，要求 Android 10+ 与已授权 Root；失败只标记已装模块 `remove` 回滚；完成后可选择重启，删除对应五个模块即可恢复。两条路线都不创建 Root。
- 伪装模式（应用未安装）：由设置页独立开关控制，显示「应用未安装」，模块/功能页不可见，桌面图标保持可见；**仅**在伪装页连点 7 次后输入密码恢复。默认密码 `qingcheng`，可修改；留空保存表示不修改，错误 5 次锁 30 秒且重启进程不重置。它与自动检测的 LKM 模式互不触发。
- 隐身模式下不检查/不提示更新，不安装 APK；切换隐身会清理弹窗并作废在飞下载。

---

## 能力边界（重要）

- APK 不能绕过 Bootloader 锁定；BL 锁定的设备仍必须先解锁并通过电脑 fastboot 刷入修补镜像。
- 内置的是增强 KernelPatch 0.13.9 开源工具链（`kptools` / `kpimg`）与基于 KernelSU-Next v3.4.2 的 `ksud` / aarch64 `kernelsu.ko`；后者已按倾城证书重建信任链，不是来源不明的提权漏洞。
- Boot 修补需要机型固件中对应的 boot.img（与当前系统版本完全一致）；`CONFIG_KALLSYMS=y` 是 kptools 内核注入的硬条件，缺失时 5/6 系会走 LKM/Boot 回退路线。
- 4 系 LKM【加强版】是 kpimg/kptools 通用内核注入，不依赖 4.x `.ko`；5/6 系 LKM【增强综合版】需要 KMI 精确匹配，由 `ksud boot-patch` 注入 ramdisk。DF / GhostLock 场景加载与授权直接归倾城；本地 KSU 管理器场景仍由其授权。回退匹配时会明确警告，绝不加载不匹配模块。
- KSU 注入前会在设备端再次校验 `.ko` 的本版本固定 SHA-256（信任倾城证书）；分区必须显式为 `boot` / `init_boot` / `vendor_boot`，模糊文件名或非法分区一律阻断。
- 两条注入路线不能叠加：已修补 boot 再次注入前需恢复 stock 镜像。
- 隐藏效果依赖真实安装的 Zygisk / FuseHide / HMA / Ommega / KeyMint 模块；缺失时界面会明确提示，安装后通常需要重启。
- 本地 KSU / Magisk / APatch 场景的真正 Root 授权列表由对应原生管理器维护，第三方 App 不能安全地直接改写内核 allowlist；DF / GhostLock 直提场景 Root 由倾城直接承接，重启后失效，不创建另一套提权链。

---

## 构建与复查

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

构建链：`aapt2 compile/link → javac → d8 → zipalign → apksigner`，复用 `modtool\sdk` 工具链与固定签名证书。

构建后静态复查结果：

- Manifest 包名 / versionCode / 组件与源码一致，无旧包名泄漏；无 `SecretCodeReceiver`、无 `SECRET_CODE` 过滤器、无 `POST_NOTIFICATIONS`。
- 35 个 Java 类进入 `classes.dex`（其中 `com/qingcheng/mask` 29 个；本轮新增 `ShizukuBridge.java`、`ShizukuProvider.java`、`BinderContainer.java` 等协议类，删除 `HomePage.java`、`FlashPage.java`、`SecretCodeReceiver.java`）。
- `res/raw/fusehide_config.sh`、`res/raw/hma_config.json`、背景图（APK 条目 `res/drawable-nodpi-v4/mask_page_bg.jpg`）、自适应图标、所有 mipmap 均已打包；背景图作为全局背景并由根布局统一加轻遮罩。
- V1 + V2 签名验证通过，V3 / v3.1 / v4 关闭；签名块 pair 仅 `0x7109871A` / `0x42726577`，证书 SHA-256 与要求一致。
- `lib/arm64-v8a/libkptools.so` 为增强 KernelPatch 0.13.9，`libksud.so` 基于 KernelSU-Next v3.4.2 `ksud-aarch64-linux-android`，内置 8 个 KMI `.ko` 已重建为信任倾城证书；`libqckpmctl.so` 为 libc-free 静态 PIE aarch64 supercall 客户端（无 INTERP / 无 NEEDED）。三者均为 ELF machine=183、未压缩打包，构建脚本校验其 SHA-256。
- `assets/patch/kernelsu/` 内 8 个 aarch64 `kernelsu.ko` 均按重建后的固定 SHA-256 校验，且包含倾城证书 hash；未打包 SUSFS guard 和旧 `kernelpatch.ko`。`assets/patch/**` 保持正斜杠路径，无 backslash entry。
- 源码/文档中已无拨号密令字符串；设置页隐藏能力全部为 Switch（KSU 三项、4 系五项、Magisk DenyList），KSU 遇 `unsupported` / `managed`、其他后端缺失时会跳过而不是误报成功。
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
- 更新下载强制哈希校验，初始与最终域名均限制为 Gitee HTTPS，资产名必须与 tag 精确对应；发布说明必须包含半角 `SHA-256:`，不再兼容全角冒号。
- v1.0.5 双通道协议：`getBinder` 传入非 null Bundle；容器类型决定 attach 协议，不靠包名猜测；transact 112 参数修正为 `stellar`；HMA `configVersion` 从内置配置读取并回读校验；伪装密码 UI + 存储双层字母约束；`SettingsPage` 关于版本改为 versionCode 6。

### v1.0.5 最终产物校验

- APK：`qingcheng-mask-v1.0.5.apk`，大小 `6,654,624` 字节。
- SHA-256：`4E72C29B81F9525673BCC0ADE6071304E121033D74F810342A93981C9BC6F012`。
- badging：`name='com.qingcheng.mask' versionCode='6' versionName='1.0.5'`，minSdk 24 / targetSdk 34。
- 签名：V1 / V2 / V3 均验证为 true，证书 SHA-256 `fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2`。

### 真机镜像结构性验证（K40 / MIUI 13.0.7.0 stock boot.img）

- `magic=ANDROID!`、`header_version=3`、`kernel_size=48.24MB`、`ramdisk_size=18.85MB` → 标准且含内核的 boot.img。
- 从内核内嵌 `IKCFG_ST` 解压出完整 config，确认 `CONFIG_KALLSYMS=y`、`CONFIG_KALLSYMS_ALL=y`、`CONFIG_MODULES=y`。
- 解压后的 kernel / ramdisk 中无 `sevenk.ko` / `kernelsu.ko` / `init.real` / `kernelpatch` / `ksu_config` 标记 → stock 原版，不会被已修补检测误拒。
- 结论：此镜像满足 kptools 内核注入条件；`CONFIG_KALLSYMS_ALL=y` 属 APatch 上游 initial support 范围，若真机报错需据此排查。

> Windows 主机无法执行 ARM64 原生工具，真实注入、重打包、刷回、Root 授权、模块挂载与隐藏效果仍需在 arm64 Android 真机验证。