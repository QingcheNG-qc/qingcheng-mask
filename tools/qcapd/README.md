# qcapd

自研 su 守护（用户态）：FP 派生 kpimg 内核把已授权的 su 请求重定向到
`/data/adb/apd`，由它 exec `/system/bin/sh`；`-s <key> <event>` 为开机生命周期入口
（存在 `/data/adb/qingcheng/own_lifecycle`、或 qcapd 本身已位于 `/data/adb/apd` 时自行跑
模块脚本，否则交给 `/data/adb/apd`）。`-V` 返回版本信息，供管理器探测 apd 使用，
不会落入交互 shell。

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
- 2026-12-26：管理器 APK 开始打包 qcapd：`qc-resukisu\manager\app\src\main\assets\patch\qcapd`（与本目录二进制一致）；旧版 4 系修补流程由 root shell 安装到 `/data/adb/qingcheng/qcapd`。
- 2027-01-02（v1.0.51 审查修复）：新增 `-V` 版本探测响应（避免 `apd -V` 落入交互 sh）；新增 `is_fp_apd_self()` 防止 qcapd 装在 `/data/adb/apd` 时 `-s` 生命周期 `execv` 自身死循环；由 `KpmControlRepository.installBootPolicy()` 在取得 root 后安装到 `/data/adb/apd` 并创建 `own_lifecycle` 标记。新二进制 10,568 B（SHA-256 `1b4734cf…`），旧版 9,992 B（`f6fca202…`）可从 git 历史回退。
