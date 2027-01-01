# qc-hide KPM 0.5.1（4.x-6.x，边界内内核视图融合）

本目录是自研 KPModule（`qc-hide`）的源码、构建脚本与产物。
构建：本机 LLVM 23.1.6 的 clang `--target aarch64-none-elf`（`build-kpm.ps1`），
KernelPatch 头文件来自 `KernelPatch-0.14.0/kernel`（`-KpDir` 指定）。

| 项 | 0.5.1 |
|---|---|
| 产物 | `qc-hide.kpm`，80,944 B |
| SHA-256 | `7bfd7f6981483ddf5809cb11af9c7557caf6316cbd16e8e2b9d8b4884de02046` |
| 元数据 | `name=qc-hide version=0.5.1 license=GPL v2 author=qingcheng` |
| 回滚 | 旧版 `qc-hide-0.4.0.kpm.bak` / `qc_hide-0.4.0.c.bak` |

**验证状态**：主机端已做结构校验（`verify-kpm.py` 检查 ELF/段/元数据，期望 version=0.5.1）、字符串清理检查
（无 `qc_debug`/`debug on`/`debug=1`/`init event`/`ready`）和发布门禁（`../tests/test-release-artifacts.py`）。
**没有真机加载测试**：所有 hook 是否解析成功、是否不误伤，必须看真机 `status` 和 `../tests/device-probes.sh`。

## 0.5.1 能力

| 面 | 实现 | 依赖 |
|---|---|---|
| 目录枚举 | `getdents64` + compat after-hook 过滤敏感文件名 | 无 |
| statx | `statx` + compat（4.11+） | 无 |
| 路径视图 | `vfs_getattr`、`do_filp_open`、`do_faccessat`、`vfs_statfs`、`do_readlinkat`、`seq_path`、**`filename_lookup`（after，按解析后的 struct path 判定）** | `KALLSYMS_ALL`（静态符号） |
| 挂载视图 | `show_mountinfo`、`show_vfsmnt`、`show_vfsstat`：渲染整条记录后按文本 marker 裁剪 + `d_path(mnt_root)` 兜底 + stock 祖先保护；三者**原子安装**（任一失败全部卸载，`mountconsist=0`）；isolated UID（90000–99999）无条件过滤 | `KALLSYMS_ALL` + `d_path` |
| maps/smaps | `show_map`、`show_smap`（及可选 `show_numa_map`）：整条 VMA/块渲染后命中敏感 marker 则回滚 `m->count` 整条丢弃；`smaps_rollup` 无路径不处理 | `KALLSYMS_ALL` |
| `/proc/net/unix` | `unix_seq_show` 渲染后按 marker 裁剪（ksud/qcapd/qcsud/magisk/susfs/kpatch/`/data/adb` 等） | `KALLSYMS_ALL` |
| 进程面 | `get_task_cmdline` 隐藏黑名单进程 cmdline；`proc_task_name` 裁剪 comm/Name；`proc_pid_status` 整段隐藏黑名单进程 status；readlink 层隐藏 `/proc/<pid>/exe`（黑名单进程）与 `/proc/<pid>/map_files/*` | `KALLSYMS_ALL`；exe 需 `find_pid_ns/pid_task/init_pid_ns` |
| 内核痕迹 | `/proc/kallsyms`（`s_show`）、`/proc/modules`（`m_show`）按符号/模块 marker 裁剪；`/proc/cmdline` 去掉 verifiedbootstate/flash.locked/vbmeta.device_state 等 token；`/proc/config.gz` 对目标 UID 返回 ENOENT | `KALLSYMS_ALL` |
| xattr | `vfs_getxattr`（`security.selinux`、`security.capability`、`trusted.*`）+ `vfs_listxattr` | `dentry_path_raw` |
| AVC 日志 | `slow_avc_audit` before-hook：把 tsid 为 su/ksu/kp/magisk 的审计记录替换为 priv_app（仅审计渲染，不改 SELinux 决策）；`set_avc on/off` | 符号 + `security_secctx_to_secid` 可解析 |
| uts 指纹 | `set_uname <release>|<version>` / `set_uname off`：`uts_sem` 下改写 `init_uts_ns.name.release/version`（sysname 偏移运行时扫描 "Linux\0" 定位），`/proc/version`、`uname` 同步 | `init_uts_ns/uts_sem/down_write/up_write` |
| 自身清理 | 删除 `qc_debug` 与 `debug on/off` 命令、`status` 无 `debug=` 字段；不再输出 init/ready 日志；内部函数/数据符号前缀由 `qc_` 改为 `vf_`（`status` 的 kallsyms marker 同时过滤 `qc_` 与 `vf_`）；仅保留致命 `pr_err` | 无 |

## 敏感表（0.5.0）

路径前缀：`/data/adb`、`/data/local/tmp/{qc-fuse,qc-,ksud,ksu,susfs,apd,magisk,su}`、`/dev/qc-`、
`/sys/module/{kernelsu,kpatch}`、`/sys/kernel/kpatch`、`/system/bin/{kp,kpatch,su}`、`/system/xbin/su`、`/sbin/su`、
`/su/bin/su`、`/debug_ramdisk/su`、`/vendor/bin/su`、`/apex/com.android.runtime/bin/su`。
文件名：`kpimg kernelsu magisk apatch qc-fuse ksud susfs kpatch zygisk shamiko lsposed susfsd kpm qcapd qcsud qc-hide qingcheng`。
路径比较先规范化（折叠 `//`、去尾 `/`、去掉 ` (deleted)` 后缀）再做边界匹配（`/data/adb_backup` 不误伤）。
黑名单 comm：`ksud magiskd susfsd qcapd qcsud kpatch apd kp su`。

## 控制命令（qc-kpmctl `<key> ...`）

```
hello | list | load | unload | ctl0 | status | set_uids <csv> | set_all | set_wl <csv>
ctl0 "set_avc on|off"
ctl0 "set_uname <release>|<version>"
ctl0 "set_uname off"
```

- `set_uids` ≤64；`set_wl` ≤32；`set_all` = 隐藏 UID≥10000 且不在白名单者。
- `status` 新增字段：`mountconsist filename maps unix pid kallsyms modules config cmdline avc=on(hook)|off(disabled)|off(unavailable) uname=on|off`；不再有 `debug=`。
- `path=ok` 需 getattr/open/access/statfs/mounts/vfsstat/readlink/xattr/listxattr/seqpath/filename/maps/unix/pid 全部为 1；否则 `path=partial WARN:path partial <缺失项>`。

## 已知降级点（不能当"已隐藏"）

- **`CONFIG_KALLSYMS_ALL=n`**：静态符号（do_filp_open/do_faccessat/show_mountinfo/show_vfsmnt/show_vfsstat/do_readlinkat/get_task_cmdline/show_map/show_smap/unix_seq_show/s_show/m_show/filename_lookup 等）解析不到，对应位为 0，`status` 显示 `WARN:path partial`。
- **`CONFIG_GCC_PLUGIN_RANDSTRUCT`**：`struct vfsmount {mnt_root,mnt_sb,mnt_flags}`、`struct path {mnt,dentry}`、`init_uts_ns` 偏移是 arm64 常见布局假设。mount 兜底可能读错指针（文本 marker 扫描仍有效）；uts 通过扫描 "Linux\0" 定位 name 偏移，不依赖 kref 大小；`task_struct` 只经 KernelPatch 的 `get_task_comm()`（用其运行时 comm_offset）读取。
- **5.x/6.x**：mount/maps/unix 等符号名在 5.x/6.x 大体保留（`show_map`/`show_smap` 仍存在），但只在 4.19.157 源码上核对过签名；非 4.19 内核请先看 `status` 各位。
- **AVC 伪装**：只改审计记录，不改变拒绝结果；`security_secctx_to_secid` 或目标 context 解析失败则 `avc=off(unavailable)`。与 kpimg 自带 `slow_avc_audit` sucompat hook 通过 KernelPatch hook 链叠加。
- **硬件级认证**（Play Integrity 强完整性、KeyAttestation、TEE）不在 VFS hook 能力范围内，本模块不承诺。
- 仍是"无真机回读 = 未验证"：结构正确 ≠ 加载生效。

## 验证

```sh
python verify-kpm.py qc-hide.kpm          # ELF/段/元数据（期望 version=0.5.1）
python ../tests/test-release-artifacts.py # 各副本/哈希 pin/字符串清理/APK 资产
sh ../tests/test-boot-scripts.sh          # 开机脚本主机端模拟（service.sh/hidebl.sh）
# 真机（root）：push tests/device-probes.sh 后 sh device-probes.sh [target-uid]
```
