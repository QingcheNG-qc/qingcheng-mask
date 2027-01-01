# qcapd

自研 su 守护（用户态）：KernelPatch 内核把已授权的 su 请求重定向到
`/data/adb/qingcheng/qcapd`，由它 exec `/system/bin/sh`；`-s <stage> <event>`
为开机生命周期入口（存在 `/data/adb/qingcheng/own_lifecycle` 时自行跑模块脚本，
否则交给 `/data/adb/apd`）。

## 构建

NDK r29，目标 API 24，`-O2`（Git Bash 下需 `MSYS_NO_PATHCONV=1`）：

```
clang --target=aarch64-linux-android24 -O2 qcapd.c -o qcapd
```

未修改源码用上述命令可复现旧二进制的逐字节一致结果（9,872 B，SHA-256 `8aba1220…`）。

## 变更

- 2026-12-26：`run_shell()` 与 `run_script()` 在 `execl("/system/bin/sh", ...)` 前增加 `umask(0022)`。
  原因：qcapd 由调用方（应用进程）重定向而来，继承应用 umask 0077；root shell 或模块脚本创建的
  文件会变成 `root:root 0600`，应用进程无法读取（4 系 legacy 修补产物 `new-boot.img` 回读 EACCES）。
- 旧二进制备份：`qcapd.orig-8aba1220`（9,872 B）；新二进制 9,992 B（SHA-256 `f6fca202…`）。
- 2026-12-26：管理器 APK 开始打包 qcapd：`qc-resukisu\manager\app\src\main\assets\patch\qcapd`（与本目录二进制一致，管理器内固定 `QCAPD_SHA256` 校验）；4 系修补流程（`LegacyPatchRepository.patch()`）在 kptools 注入前由 root shell 安装到 `/data/adb/qingcheng/qcapd`（0755）并回读 SHA-256，失败则中止修补。
