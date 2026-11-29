# qc-hide KPM (4.x, in-boundary kernel modification)

本目录是**自研 KPModule**，含源码、`build-kpm.ps1` 构建脚本和已编译产物。
构建走本机 LLVM 23.1.6 的 clang `--target aarch64-none-elf`（不需要 GNU make /
`aarch64-none-elf-gcc`），因此「没有工具链、产不出 .kpm」是过时说法。
自 **v1.0.21** 起该 KPM 已随 APK 发布（`assets/patch/qc-hide.kpm`），Java 与
`build.ps1` 均有哈希门禁；但真机回读验证仍为 0/9，状态只代表结构校验，不代表真机生效。

## 它解决什么

原边界是「可以动原内核、可以 hook 内核，但不能换掉整个内核」。
KPM 属于边界内：同一 `boot.img` 解出的原内核 → `kptools/kpimg` patch →
KPM 在 patched kernel 里加载，没有换成别机 GKI / SUSFS 预编译内核。

它补的是 FolkPatch 内置路径隐藏 / 内核伪装覆盖不到的三层自洽：

1. `statx`（4.11+）：`stx_mask/mode/mnt_id/dev_*` 与干净槽位对齐
2. `getdents64`：剔除敏感目录项，`d_off/d_reclen` 自洽（不重编号 d_off）；
   `d_name` 偏移用 `offsetof` 修正为 19；参数用 `argn(1)/argn(2)` 取
   `dirp/count`（`syscall_argn` 是 0-based，取 0/1 会把 fd 当用户指针，
   2026-11-29 已修，旧产物 `38cda22b…` 的 getdents64 过滤完全失效）
3. `mountinfo`：hook `show_mountinfo` 的 `seq_file` 生成路径，不是只删目录项

**明确不做**：

- `avc`：本模块不再 hook。全放行会产生可检测异常，也会覆盖第三方
  `selinux_hook` 的 clean-policy 结果；AVC 交给 `selinux_hook_1.1.6.kpm`。
- `openat`：未实现路径重定向，因此不声称覆盖 compat `openat=322`。
- `newfstatat`：4.9/4.14 回退**尚未实现**，老内核 D 维度不达标。

### 已知降级点（不能当"已隐藏"）

- **`CONFIG_GCC_PLUGIN_RANDSTRUCT`**：`struct qc_vfsmount` 假设
  `mnt_root@0 / mnt_sb@8 / mnt_flags@16`。开启 RANDSTRUCT 的 ROM 会打乱
  字段顺序，`mount_is_sensitive()` 读到错误指针，**mountinfo 过滤静默失效**。
  KPM 无法安全探测真实布局，所以这条只能写成降级点，不能写成保证。
  真机必须先 `zcat /proc/config.gz | grep RANDSTRUCT` 确认。
- **UID 上限**：最多 8 个（`QC_MAX_UIDS`）。超过 8 个时现在会明确回
  `WARN:max 8 uids, extras ignored` / `WARN:uids truncated to 8`，
  并在 init 日志里 `pr_warn`；**不再静默吞掉**。但多出来的 UID 确实不生效。
- FP 安全模式禁用 autoload；无 KALLSYMS 内核 init 阶段 fail-closed。

## 三个关键点的官方正解（已核对 KernelPatch main）

- **自动解析 `copy_from_user`**：KP 只导出 `compat_copy_to_user` /
  `compat_strncpy_from_user`，**没有** `compat_copy_from_user`。
  正路是 `kallsyms_lookup_name("copy_from_user")` / `"_copy_from_user"`，
  运行时解析函数指针；解析失败则 `return -1` fail-closed，一个 hook 都不装。
- **`skip_origin`**：`hook_syscalln` / `fp_hook_syscalln` /
  `inline_hook_syscalln` **都**认；只有 `hook_syscalln_gated` 需要
  `syscall_hook_dispatch_can_skip()` 非零。
- **chain 上限**：inline chain `HOOK_CHAIN_NUM=0x10`（16），
  fp chain `FP_HOOK_CHAIN_NUM=0x20`（32）。不是所有 hook 共用 16。

## 编译

```sh
export TARGET_COMPILE=aarch64-none-elf-
export KP_DIR=/path/to/KernelPatch
cd kpm/qc-hide
make
kptools -l -M qc-hide.kpm          # 只解析 .kpm.info 元数据，不是完整性校验
sha256sum qc-hide.kpm              # 必须单独比 SHA-256
```

`make` 产出 `qc-hide.kpm`（重定位 ELF，`gcc -r` 链接）。
不要用 `aarch64-linux-gnu-`：KPM 是裸机 ELF，不能链 glibc。

### Windows（本机实测路径，无需 make / Arm GCC）

本机用 LLVM 23.1.6 的 clang 直接编，不依赖 GNU make：

```powershell
winget install -e --id LLVM.LLVM
# KernelPatch 头文件 clone 到 %TEMP%\opencode\KernelPatch
powershell -NoProfile -ExecutionPolicy Bypass -File .\build-kpm.ps1
```

本机 Python 是 Microsoft Store stub（exit 9009），所以 `verify-kpm.py`
在本机跑不了；用 LLVM 工具读 ELF 代替：

```powershell
& 'C:\Program Files\LLVM\bin\llvm-readobj.exe' --file-headers qc-hide.kpm
& 'C:\Program Files\LLVM\bin\llvm-objdump.exe' -s -j .kpm.info qc-hide.kpm
Get-FileHash -Algorithm SHA256 qc-hide.kpm
```

`llvm-readobj --file-headers` 里 `Machine: AArch64` 才算裸机 ARM64 ELF。

### 本次实测产物（2026-11-29，LLVM 23.1.6 / clang）

```text
文件:     qc-hide.kpm
大小:     20,208 字节
SHA-256:  43288e75595d10316dc950be9215271f24e89571448ce94a69618ba862e878af
ELF:      elf64-littleaarch64, Type=Relocatable, Machine=EM_AARCH64 (0xB7)
Sections: .kpm.info / .kpm.init / .kpm.ctl0 / .kpm.exit 全部存在
元数据:   name=qc-hide, version=0.1.0, license=GPL v2, author=qingcheng
          description=per-UID statx/getdents64/mountinfo view fusion (4.x)
变更:     上述修复 + statx before/after 改用私有 owner-tagged slot，避免共享 fargs->local
           被链上其他 KPM 覆盖；UID 列表 malformed 整体拒绝并在 set_uids 一次性发布；
           getdents64 钳制 count/ret、filter_err 计数、全过滤保留占位 dirent 不再截断目录；
           CTL0 回读 filter_err、copy 失败 EFAULT、失败回滚清 hook 位、mountinfo 仅 4.x。
注意:     以上仅为「结构正确 + 已知逻辑错误已修」，仍未真机回读，0/9 验证未完成
```

本机验证命令输出已确认上述内容。**但本机没有真机、没有 kptools 可执行文件，
所以这只是「编译产物结构正确」，不是「KPM 加载并生效」**。
`kptools -l -M` 的真实解析、加载后 `sc_kpm_list/status` 回读、
4.9/4.14/4.19 的 `statx/getdents/mountinfo` 三层自洽，以及 AVC 由
`selinux_hook` 单独提供的结果，仍必须在真机上做。

## 加载路径（按优先级）

### A. FolkPatch AutoLoad（推荐，项目已支持 fp 后端）

FP 基于 APatch，KPM 的 Embed / Load / AutoLoad 都有，Install 未实现。
FP 4.3+ 改成纯签名验证，SuperKey 密码认证已移除——所以让 FP 自己
autoload 比 App 传 SuperKey 调 `sc_kpm_load()` 更稳。

```text
/data/adb/fp/kpms/autoload/qc-hide.kpm
/data/adb/fp/kpms/kpm_autoload_config.json
{
  "enabled": true,
  "kpmEntries": [{
    "path": "/data/adb/fp/kpms/autoload/qc-hide.kpm",
    "event": "post-fs-data",
    "args": "10123,10124"
  }]
}
```

- `event=post-fs-data`：SELinux 策略注入和模块挂载之前，比默认 `service` 早。
- 最多 64 条；文件路径必须在 `autoload/` 目录内。
- **安全模式会禁用 autoload**——这是已知降级点，要写进用户可见文案。
- 回读：加载后调 `sc_kpm_control(key, "qc-hide", "status", out, sizeof(out))`
  或 `sc_kpm_list()`，确认 `statx/getdents/compat_statx/compat_getdents/mountinfo`
  为 1；`avc=off(external)` 是**预期值**，不要误判为失败。
  compat 两个位现在各自独立，native 失败不再连带吞掉 compat 解绑。

注意 JSON 字段名在不同 FP 版本有差异：KPM 文档写 `kpmEntries`/`event`，
模块控制页写 `entries`/`phase`。部署前按设备实际版本回读确认，别硬编码一种。

### B. Embed 到 boot（全后端兜底，要 pre-kernel-init 最早覆盖）

只有需要 Magisk/KSU/APatch 全覆盖，或必须在开机最早期生效时才走这条：

```text
kptools -p -i kernel.ori -S <superkey> -k kpimg \
  -M qc-hide.kpm -T kpm -N qc-hide \
  -V pre-kernel-init -A "10123,10124" \
  -o kernel
kptools -l -i kernel              # 回读 extra item 的 name/type/event/args
```

Embed 的 UID 是固化在镜像里的，改 UID 要重打 boot。
Load 立即生效但重启丢失，不能替代 Embed。

## 真机验证清单（当前完成 0/9）

**本机没有真机、没有 `kptools` 可执行文件；下面每一项都未执行。**
产物结构正确 ≠ 加载生效；全部打勾之前不能把 4 系写成 7.5~8。

- [ ] `kptools -l -M qc-hide.kpm` 解析通过，SHA-256 与上面一致
- [ ] `demo-hello` → `statx` → `getdents64` → `mountinfo` 逐级加载回读
- [ ] `sc_kpm_list()` 看到模块；`KPM_CTL0 status` 为
      `statx=1 getdents=1 compat_statx=1 compat_getdents=1 mountinfo=1 avc=off(external)`
      （LKM 后端没有 compat hook，两个 compat 位为 0 属预期）
- [ ] UID 门控实测：非目标 UID 不受影响；传 10 个 UID 能看到 `WARN`
- [ ] AVC / SELinux 单独用 `selinux_hook_1.1.6.kpm` 验证，不在本模块内测
- [ ] 4.9 / 4.14 / 4.19 的 `d_path` / `show_mountinfo` 符号实测
- [ ] `zcat /proc/config.gz | grep -E 'KALLSYMS|RANDSTRUCT'`：
      `KALLSYMS=n` 应 fail-closed；`RANDSTRUCT=y` 时 mountinfo 降级
- [ ] 32 位检测 App 的 compat 号：`getdents64=217 / statx=397`（220 是
      `madvise`，旧产物挂错号）；`openat=322` **未覆盖**，已知缺口
- [ ] `statx` 只存在于 4.11+；4.9/4.14 的 `newfstatat` 回退**未实现**，
      这是已知缺口，不能拿老内核刷 7.5 分

## 评分口径

走通 A 或 B 且 `statx/getdents/mountinfo` 三层自洽实测通过，
4 系 D 维度可到 7.5~8；AVC 维度需另加 `selinux_hook`。
**只是把 .kpm 文件放进去而没有回读 status，不算支持**。
已知降级点：一批 `getdents64` 全部被过滤时现在会保留一个占位 dirent 并累计
`filter_err`，避免用户态 `readdir()` 把 0 字节误判为目录结束；占位项不含真实包名，
仍需在真机验证时记录过滤批次与 `filter_err` 计数。5.x/6.x 与 RANDSTRUCT 环境下
`mountinfo` 视图融合显式降级（`mountinfo=0`），statx/getdents hook 保持安装。
真 TEE Key Attestation 仍不可伪造，F 维度保持 7。

## 第三方补充模块

用户提供的 `selinux_hook_1.1.6.kpm` / `Nohello-v1.8.2-9.64.kpm`
静态审查见 `../THIRD-PARTY-KPM-REVIEW.md`。它们补 AVC / syscall 面，
但都不替代本模块的 `mountinfo` / `statx` 路径；不要同时 Embed。