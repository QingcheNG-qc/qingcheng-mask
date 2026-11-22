# 倾城 · Qingcheng Mask

> 面向 ARM64 Android 的内核 Root 管理器与隐藏环境控制台。兼容 Magisk / KernelSU / APatch 模块生态，提供 Boot 修补、LKM 注入、Root 直刷与环境隐藏能力。

- 包名：`com.qingcheng.mask`
- 版本：`1.0.0`
- 最低 SDK：24（Android 7.0） / target SDK：34
- 架构：仅 `arm64-v8a`

---

## ⚠️ 免责声明（务必先读）

- 本项目仅供你在**自己合法拥有、且 Bootloader 已解锁**的设备上使用，用于学习、研究与个人设备管理。
- 修改启动分区、刷入内核模块、Root 直刷均属**高风险操作**，可能导致设备变砖、数据丢失或失去保修。操作前请完整备份。
- 请勿将本项目用于任何违反当地法律、设备服务条款，或侵犯他人权益的用途。
- **不内置任何提权漏洞，也无法绕过 Bootloader 锁定、FRP 或企业 MDM 锁。** 未解锁设备必须先自行解锁。
- 作者与贡献者不对任何数据丢失、设备损坏或其他后果负责。是否使用、如何使用，由你自行判断并承担全部风险。

---

## 功能概览

### 六个主页面

1. **首页** — 设备状态、Root 后端、内核 KMI、模块/检测统计、快捷入口、云端仓库精选。
2. **模块中心** — 扫描 `/data/adb/modules`，解析 `module.prop`，支持启用/禁用、标记卸载、Action、详情、自定义图标；ZIP 安装前离线检查 `.ko` / KMI / WebUI / Zygisk；在 Magisk / KernelSU / APatch 三后端间自动回退。
3. **隐藏中心** — 一键配置 6 步链路：FuseHide、Zygisk Next、HMA-OSS、内核级隐藏、TrickyStore、隐藏 BL；每步可单独配置，检测缺失模块并引导云端安装。
4. **环境自查** — Root、内核 3.18–6.12、KMI、SELinux、启动状态、启动分区与 A/B 槽位、后端路径、模块数、隐藏链路状态、20 个检测目标覆盖；可复制完整报告。
5. **刷机向导** — 探测机型、Android 版本、内核、A/B 槽位、Bootloader 状态；三套修补引擎 + 一键 Root 直刷。
6. **设置** — 主题色/透明度、内核特性开关（SELinux hide、kernel umount 等）、Root Shell、双密令与解锁密码、检查更新。

### 检查更新

- 启动 App 时会在后台静默查询 Gitee 发布页（`releases/latest`），仅在发现更高版本时弹窗；同一版本 24 小时内不重复提醒，离线时不影响正常使用。
- 设置页底部也有「检查更新」按钮，可手动查询并立即下载安装。
- 下载走 HTTPS，限制 200 MB 上限，校验 APK 魔数，并与发布说明中的 `SHA-256:` 行比对（发布新版本时务必同步更新该哈希）；安装使用应用内 `content://` Provider，兼容 Android 7+。Android 8+ 需先授权「安装未知应用」。
- 切换密令进入隐身模式时，会清理更新相关弹窗并作废在飞下载，不会在伪装页上方暴露真实应用。
- 升级安装时系统仍会校验签名，证书 SHA-256 必须与下方一致，否则无法覆盖安装。

### 三套内核补丁引擎

| 引擎 | 用途 | 前提 |
|---|---|---|
| **智能修补（kptools）** | 探测镜像含内核 + `CONFIG_KALLSYMS=y` 后，用 KernelPatch 工具链注入 | ARM64 设备 |
| **7KSU LKM 注入** | 纯 ramdisk 镜像走 `libksud.so` 注入 `kernelpatch.ko` | ARM64，需匹配 KMI |
| **自带 ko 打包** | 按 KMI 将预编译 `kernelpatch.ko` 打成可安装模块 | 已 Root |

- 内核 Root 支持范围：KernelPatch 官方 `3.18–6.12`。
- LKM 仅覆盖已打包 KMI：`5.10 / 5.15 / 6.1 / 6.6 / 6.12`；`4.x / 3.18` 只能走 Boot 修补。
- **一键直刷**（需设备已 Root 且 BL 解锁）：写入当前槽或 A/B 另一槽，强制先备份原分区、校验镜像魔数、写回校验，不自动重启/不自动切槽。全新未 Root 设备必须用电脑 fastboot。

### 密令与伪装

- 双密令：`*#*#9527#*#*`、`*#*#70707#*#*`，切换伪 KSU 隐身页。
- 默认解锁密码：`qingcheng`。

---

## 构建

需要 Windows + PowerShell + JDK + Android SDK build-tools（`aapt2` / `d8` / `apksigner`）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

产物：`qingcheng-mask-v1.0.0.apk`

> **签名说明**：仓库**不含** `keystore.jks`（签名私钥）。构建脚本依赖同名文件才能签名。请自备密钥，并修改 `build.ps1` 中的签名配置（第 163–191 行：`keystore.jks` 检查、`expectedCert` 证书哈希断言、`alias` / `storepass` / `keypass`）——否则固定的原证书哈希校验会拦下你的新密钥。**切勿把私钥提交进仓库。**
>
> **打包说明**：`build.ps1` 手动以正斜杠路径打包 `assets/patch/**`，规避 Windows aapt2 把 `assets/patch/kpimg` 写成反斜杠导致 AssetManager 无法读取的问题。请保留此脚本的打包方式。
>
> **图标说明**：`res/` 中已包含生成好的各密度 mipmap 图标，可直接构建。`icon_source.png`（原始私人照片）与 `make_icons.ps1` 的源图不随仓库分发；如需换图标，自备一张图片放到 `icon_source.png` 后运行 `make_icons.ps1` 即可。

---

## 目录结构

```
├── AndroidManifest.xml
├── build.ps1              # 编译 / 打包 / 签名脚本
├── make_icons.ps1         # 从源图生成自适应图标
├── src/com/qingcheng/mask/# 22 个 Java 类
├── res/                   # 布局、图标、raw 配置脚本
├── assets/patch/          # kpimg、boot 修补脚本、预编译 .ko
├── lib/arm64-v8a/         # libkptools.so、libksud.so（ELF machine=183）
├── DELIVERY.md            # 交付说明与实测记录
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
- [7KSU / 7kimisu](https://github.com/7kimisu)
- Zygisk Next、HMA-OSS、TrickyStore、FuseHide 等隐藏生态项目

> 由于包含上述 GPL 项目的代码与预编译组件，本项目按 **GPL-3.0** 发布。

---

## 已知限制

- Windows 主机无法直接执行 ARM64 的 `libkptools.so` / `libksud.so`；真实注入、重打包、刷回与 Root 授权需在 arm64 Android 真机或等效环境验证。
- `--lkm` 注入自定义 `kernelpatch.ko` 后，`ksuinit` 能否加载非 KernelSU 模块尚未在全部机型上验证；`CONFIG_KALLSYMS_ALL=y` 的设备属 APatch 上游标注的 initial support 范围。
- 云端下载未做 SHA-256 校验（取决于上游是否提供哈希）。

---

## 许可证

[GPL-3.0](./LICENSE)
