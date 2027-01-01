# 第三方 KPM 审查记录（2026-11-29）

本文件记录用户提供的 K40 boot.img 与两个第三方 KPM 的**静态审查结果**。
结论先行：**两个都有用，但不能盲目一起上**；它们补的是不同维度，而且都是
闭源 / EULA 模块，加载前必须逐包真机验证。

---

## 1. boot.img：确认就是 K40 / MIUI 13.0.7.0 那条线

文件：

```text
E:\k40手机数据\k40boot.img 救砖用\MUMI13.0.7.0的\boot.img
size   = 134,217,728 bytes
SHA256 = 9e4320754ed45462fd260a804d65d4b43f4a86f9e4b90011e791963b54725ee3
```

解析结果：

```text
magic          = ANDROID!
header_version = 3
header_size    = 1580
kernel_size    = 50,579,472
ramdisk_size   = 19,766,517
os_version     = Android 11.0.0 / patch 2022-08
kernel         = Linux version 4.19.157-perf-g42d3bfdbbffc
                  (builder@m1-xm-ota-bd256.bj.idc.xiaomi.com)
                  clang 10.0.7 for Android NDK
```

内核在 boot 偏移 `4096` 处，是**未压缩 ARM64 Image**（`ARM\x64` magic 在
0x38），不是 gzip/zstd 包。内核版本串与之前 K40 实证假设一致。

注意：在裸 kernel Image 里直接搜 `CONFIG_KALLSYMS=` 没有命中，**不能据此判定
KALLSYMS 关闭**。IKCONFIG 可能是压缩段。真机上必须执行：

```sh
zcat /proc/config.gz | grep -E 'CONFIG_KALLSYMS(_ALL)?='
# 或：grep -E 'CONFIG_KALLSYMS(_ALL)?=' /proc/config.gz 2>/dev/null
```

KernelPatch / 所有依赖 `kallsyms_lookup_name()` 的 KPM 都要求
`CONFIG_KALLSYMS=y`；`CONFIG_KALLSYMS_ALL=y` 才能让 static 符号
（如 `show_mountinfo`）稳定可见。

---

## 2. selinux_hook_1.1.6.kpm：对 AVC/SELinux 维度非常有用

文件：

```text
size   = 89,176 bytes
SHA256 = a4a67546058cb1abbfc2d660821a6442122f91e7f1895df8141a53b5e5b70bd5
ELF    = elf64-littleaarch64, Relocatable, EM_AARCH64
```

`.kpm.info`：

```text
name        = selinux_magisk_access_filter
version     = 1.1.6
author      = Admire
license     = All rights reserved.
description = Audit and reject Magisk /sys/fs/selinux/access probes
```

### 它实际做什么

从符号和字符串看，它 hook 了这些 SELinux 真值入口：

- `sel_write_access` / `sel_write_context`
- `context_struct_compute_av` / `string_to_context_struct`
- `security_read_policy` / `simple_read_from_buffer`
- `sel_read_handle_status` / `sel_mmap_handle_status`
- `selinux_status_update_seqlock` / `selinux_status_update_policyload`
- `security_setprocattr` / `selinux_setprocattr`
- 4.9 兼容分支：`security_setprocattr_task_49`、`selinux_setprocattr_task_49`

它维护一份 **clean policy / clean policydb** 快照，然后把检测进程的：

- `/sys/fs/selinux/access` 查询结果按干净策略返回；
- `/sys/fs/selinux/status` 的 `sequence` / `policyload` 改成干净值；
- `/sys/fs/selinux/policy` 读回替换成干净策略 blob；
- `/sys/fs/selinux/context`、`/proc/self/attr/current` 查询做过滤；
- `u:r:magisk:s0`、`u:object_r:magisk_file:s0`、`u:r:adbroot:s0`
  等上下文按 clean 结果呈现；
- `/dev/.magisk_selinux_mock/load` 作为 mock policy 路径；
- 通过 `/data/system/packages.list` 探测 APatch manager UID 做门控。

字符串里明确有 4.9 / 4.14 / 5.10~6.1 兼容分支，对这台 4.19.157 属于
**目标覆盖范围内**。

### 兼容性

导入 17 个符号，逐个核对当前 KernelPatch 导出表：

```text
imports=17 missing=0
ALL_IMPORTS_PRESENT_IN_CURRENT_KP_EXPORTS
```

包括 `hook_wrap` / `unhook` / `compat_copy_to_user` /
`compat_strncpy_from_user` / `kallsyms_on_each_symbol` / `kver` /
`task_struct_offset` 等都在。

### 结论

**有用，优先级最高。** 它正好补上 `qc-hide` 目前最弱的 AVC / SELinux 维度。
但它不处理 `statx.st_mnt_id`、`getdents64`、`mountinfo`，所以**不能替代**
`qc-hide`。

风险：license 是 `All rights reserved.`，闭源，无法审计后门；默认**不建议**
塞进 APK 分发，除非你确认有授权。真机先 Load，不要一上来 Embed。

---

## 3. Nohello-v1.8.2-9.64.kpm：覆盖面广，更重，风险也更高

文件：

```text
size   = 567,416 bytes
SHA256 = f2bb2b33c4bf8f5d896c94a1be2eebd835ee6a2f61b274e2913048341ac635ca
ELF    = elf64-littleaarch64, Relocatable, EM_AARCH64
```

`.kpm.info`：

```text
name        = Nohello
version     = v1.8.2.9 (64-845fee5-release)
author      = mhmrdd
license     = EULA
description = 检测为了这些低级行为，
```

### 它实际做什么

导入 42 个符号，全部能在当前 KernelPatch 导出表找到：

```text
imports=42 missing=0
ALL_IMPORTS_PRESENT_IN_CURRENT_KP_EXPORTS
```

关键符号：

```text
hook_syscalln / hook_compat_syscalln
unhook_syscalln / unhook_compat_syscalln
sys_call_table / compat_sys_call_table
syscalln_addr / syscalln_name_addr
hook / hook_install / hook_uninstall / hook_wrap / unhook
is_su_allow_uid / get_ap_mod_exclude
kallsyms_lookup_name / kallsyms_on_each_symbol
kf_* 字符串函数族
mm_struct_offset / task_struct_offset / thread_size
has_config_compat / kpver / kver
```

字符串显示它有：

- `kernel_init_freeable` / `pre-kernel-init` 早期介入痕迹；
- `ikconfig_read_current` / `CONFIG_NR_CPUS`：疑似内核配置呈现面处理；
- `revert_creds` / `prepare_kernel_cred`：凭据相关分析；
- `ARM64_Tracker`、页表/trampoline/常量追踪；
- `NoHello is intercepting`、`blacklist mode`、`u:r:zygote:s0`；
- 明显的反混淆符号名（`01000101` ~ `010001xx`）。

### 结论

**有用，但定位是「广谱补充」不是核心。** 它大概率覆盖 syscall 层、进程/
凭据/配置呈现面的检测，但静态审查里**没有看到** `show_mountinfo`、
`d_path`、`statx.st_mnt_id` 的明确证据，所以不能把它算作 D 维度
（mountinfo 交叉验证）的答案。

风险比 selinux_hook 更高：

1. EULA + 大量混淆符号，不可审计；
2. 同时 hook 大量 syscall，容易和 `qc-hide` 的 `statx/getdents64`
   形成 chain 顺序问题；
3. 页表/凭据分析代码重，真机 bootloop 风险不能忽略；
4. 旧文件名写「旧版本 AP 面具使用」，虽然导入符号在当前 KP 全在，但
   **符号齐全 ≠ 行为兼容**，必须逐版本真机测。

---

## 4. 推荐组合与验证顺序

不要三个一起 Embed。按这个顺序上：

### Step 1：qc-hide 单独基线

```text
kptools -l -M qc-hide.kpm
KPM_CTL0 status -> statx/getdents/mountinfo 状态，avc=off(external) 为预期值
```

先确认我们自己的骨架在 4.19.157 能加载、能回读。

### Step 2：qc-hide + selinux_hook

**注意**：qc-hide 已从源码移除 AVC 全放行 hook（`args->ret=0`），
所以这里不存在「qc-hide 覆盖 selinux_hook 的 clean-policy 结果」的 chain
冲突；`status` 里 `avc=off(external)` 是设计预期，不是失败。
若把旧版 qc-hide（带 avc hook）和 selinux_hook 一起挂，才会出现判断权
冲突，必须先更新到本轮产物。

只 Load，不 Embed。验证：

```sh
getcon
cat /sys/fs/selinux/access   # 用检测 App 的实际查询复现
cat /sys/fs/selinux/status
cat /sys/fs/selinux/policy | sha256sum
magiskpolicy --live --print  # 或检测 App 的 policy 探测路径
```

看内核日志里是否有 `selinux_hook` 的 `hooks installed` / `CLEAN` /
`LIVE bypass`，确认它真在工作。

### Step 3：再加 Nohello

只有 Step 2 稳定后才加。验证重点：

- 能否开机；
- `sc_kpm_list` 三个模块都在；
- `qc-hide status` 仍返回预期；
- SELinux hook 日志仍出现 clean 结果；
- 检测 App 的 hello / 进程扫描类项目是否变化；
- 有没有明显性能/耗电/卡死。

### Step 4：才考虑 Embed

Embed 的优先级建议：

```text
qc-hide          -> pre-kernel-init（核心，最早）
selinux_hook     -> 先 Load 验证，稳定后再 Embed 或 post-fs-data autoload
Nohello          -> 默认不 Embed；只在真机确认无冲突后作为可选 autoload
```

FP 安全模式会禁用 autoload，这是降级点；Embed 虽持久，但更新必须重打 boot。

---

## 5. 评分影响（保守口径）

| 维度 | 当前 | 加 selinux_hook | 再加 Nohello |
|---|---:|---:|---:|
| C 文件/属性 | 7~9（qc-hide 编译后待真机） | 不变 | 可能略升 |
| D mountinfo 交叉 | 7.5~8（qc-hide 目标） | 不变 | **不额外计分** |
| AVC / SELinux | 5 | **8~9** | 可能略升 |
| Binder | 3~5 | 不变 | 可能略升到 5 |
| 硬件 TEE | 7 | 7 | 7 |

所以最有价值的组合是：

> **qc-hide（D）+ selinux_hook（AVC）**

Nohello 是锦上添花，但也是最大的不确定性来源。

---

## 6. 本小姐的结论

- 这两个 KPM **都有用**，不是垃圾。
- `selinux_hook` 是刚需补充，直接命中我们缺的 AVC 维度。
- `Nohello` 可作可选补充，但别默认合进发布包，更别和 qc-hide 同时 Embed。
- 两个都是闭源 / EULA / All rights reserved，**技术可加载 ≠ 合规可分发**。
- 当前仍未真机验证；所有「有用」都是基于 ELF 元数据、符号表和字符串，
  不是「已经生效」。
