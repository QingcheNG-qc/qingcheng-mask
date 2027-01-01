# qcsud（libqcsud.so）源码与构建

管理器 4 系（3.x/4.x）legacy 路线使用的 KernelPatch 用户态 `su`。
CLI 与上游一致：`libqcsud.so <SUPERKEY> su [su 参数...]`，由管理器
`KsuCliRepository` 以应用 uid 启动，经 KernelPatch supercall 提权后 exec `/system/bin/sh`。

## 来源

- 上游：`bmax121/KernelPatch`，tag `0.14.0`，`user_deprecated/` 目录（`main.c` / `su.c` / `kpatch.c` / `kpm.c` / `android/android_user.c` / `android/sumgr.c`）。
- 2026-12-26：原 `Temp\opencode` 下的源码副本被系统清理，本目录通过 GitHub API 从 `0.14.0` 标签恢复；二进制内嵌的源文件名、`KernelPatch SuperKey manager` 等字符串、`0.14.0` 版本号、NDK r29 / API 24 标识均与上游一致。

## 相对上游的改动（仅 3 处）

1. `user_deprecated/supercall.h` 使用上游 `supercall_ge0a04.h` 的内容（KernelPatch >= 0x0a04 的 `ver_and_cmd` supercall 协议；`sc_su_grant_uid` 为 3 参数版本，与 `android_user.c` 的调用一致）。
2. `user_deprecated/android/sumgr.c`：`su_grant` 定义补齐为 `(const char *key, uid_t uid, uid_t to_uid, const char *scontext)`，与 `sumgr.h` 声明一致（上游 0.14.0 该处无法通过编译）。
3. `user_deprecated/su.c`：`run_shell()` 在 `execv` 前 `umask(0022)`。
   原因：qcsud 由应用进程 fork/exec，继承应用 umask 0077；root shell 里 kptools 产出的 `new-boot.img` 会变成 `root:root 0600`，应用进程回读校验时报 `EACCES`，4 系修补在最后一步中止（2026-12-26 定位）。

另有构建辅助文件（非上游）：
- `include/ktypes.h`：userspace 兼容头（上游 `kernel/include/ktypes.h` 与 bionic 的 `linux/types.h` 类型冲突，这里只保留 `u8..s64` 等别名）。
- `include/qc_build_config.h`：上游由构建系统 `-D` 传入的路径宏（`AP_DIR`、`AP_BIN_DIR`、`ADB_DIR`、`APATCH_LOG_FLODER`、`EARLY_INIT_LOG_0/1`、`KPATCH_DEV_PATH`、`KPATCH_DATA_PATH`），取值与原二进制字符串一致。
- `build.ps1`：构建脚本。

## 构建

```powershell
powershell -ExecutionPolicy Bypass -File build.ps1            # 生成 tools\qcsud\libqcsud.so
powershell -ExecutionPolicy Bypass -File build.ps1 -Install   # 并复制到 qc-resukisu\manager\app\src\main\jniLibs\arm64-v8a\libqcsud.so
```

等价命令（NDK r29，目标 API 24，`-O2`，与 qcapd 相同；Git Bash 下需 `MSYS_NO_PATHCONV=1`）：

```
clang --target=aarch64-linux-android24 -O2 -DANDROID -std=c11 -include qc_build_config.h ^
  -I include -I kernel\patch\include -I user_deprecated ^
  user_deprecated\main.c user_deprecated\su.c user_deprecated\kpatch.c user_deprecated\kpm.c ^
  user_deprecated\android\android_user.c user_deprecated\android\sumgr.c -o libqcsud.so
```

## 产物

| 版本 | 大小 | SHA-256 | 说明 |
|---|---|---|---|
| 旧（修复前） | 48,000 B | `97929a64eac5bf7f…` | 无 `umask` 导入，备份在 `backup/libqcsud.so.orig-97929a64` |
| 新（2026-12-26） | 41,256 B | `710aaf0c8d5f1e41…` | `run_shell` 在 `execv` 前调用 `umask(0022)`（反汇编确认 `mov w0,#0x12; bl umask; bl execv`） |

新二进制由上游 0.14.0 源码重建，未做真机验证；首次使用时请确认 `su` 授权、`qcapd` 接管及 4 系修补产物回读正常。
