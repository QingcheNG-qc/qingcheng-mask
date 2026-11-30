# KPM 集成方案（v1.0.23 沿用同一 KPM，真机仍 0/9）

本文件记录「4 系环境视图一致性」的落地改动清单。**v1.0.20 APK / tag / Release
不含这些改动**；v1.0.21 首次把 Java / 资产 / build guard 接入源码树，
v1.0.22 已发布并补齐完整性、失败回滚与状态门禁修复；v1.0.23 沿用同一
`qc-hide.kpm`（`43288e75…`）与源码哈希，未新增 KPM 真机证据，验证仍为 0/9，
不宣称真机生效。

## 当前状态（2026-11-29）

1. `kpm/qc-hide/qc_hide.c` 已用本机 LLVM clang 编译成功，产物
   `assets/patch/qc-hide.kpm`（20,208 字节，SHA-256 `43288e75…`）已入资产树。
   源码若再改，必须重编并重算 SHA-256。
2. `HideManager.applyKpm()` 已接一键链：解资产 → SHA 校验 → 查 KALLSYMS →
   写 FP/AP autoload → `libqckpmctl.so` 通过 supercall 回读 CTL0 status。
   `build.ps1` 已加 `.kpm` / `qc_props.sh` / `libqckpmctl.so` 三项哈希门禁。
3. **没有真机回读 `status` 就不能宣称生效**；当前真机验证仍为 0/9。
   未覆盖项与实施清单见 `HOOK-GAPS.md`。

顺序是：源码定稿 → 本地重建 + 签名/哈希校验 → 按用户授权发布 →
真机逐级验证。v1.0.22 / v1.0.23 已按此顺序发布，但 `qc-hide.kpm` **未真机验证**，
不能把结构回读当成真机通过。

---

## 路线 A：FolkPatch AutoLoad（推荐，不重打 boot）

项目本来就支持 fp 后端（`HideManager.java` 已有 `/data/adb/fp/pathhide/enabled`
等标记），所以 App 侧只需在现有 KernelPatch/APatch/FolkPatch 分支里
追加 KPM 部署，**不用碰 `PatchEngine.fpPatch()`，不用重打 boot.img**。

### 1. 资产

```text
assets/patch/qc-hide.kpm         # 编译产物，不是源码
```

`build.ps1`：

- `$requiredPatchAssets` 加 `'patch/qc-hide.kpm'`
- `$expectedAssetHashes` 加
  `'patch/qc-hide.kpm' = '43288e75595d10316dc950be9215271f24e89571448ce94a69618ba862e878af'`
  （2026-11-29 修 getdents64 arg1/arg2 + compat 号 217 + statx TOCTOU +
  copy_to_user 返回值，并加私有 slot / UID 原子发布 / filter_err / 失败回滚 /
  4.x-only mountinfo 后本机 clang 实测产物，20,208 字节；真机验证后若重编必须重算）
  **旧产物 `38cda22b…` / `3952048c…` / `935ef058…` / `d5aa6e6f…` 均已作废**，
  `38cda22b…` 的 getdents64 过滤完全失效、`d5aa6e6f…` 的 compat 挂错 syscall 号，
  禁止发布。
- APK hash guard / README / DELIVERY 的哈希与大小一起更新

### 2. HideManager 插入点

`HideManager.java` 的 `applyHide()` 脚本里，现有分支在
`if [ "$APBACK" -eq 1 ]; then`（约 :984），紧跟 `QC_UIDS_OK` 门控的
pathhide 标记块（约 :996-1004）之后插入 KPM 部署：

```java
// 仅当 QC_UIDS_OK=1 才部署；未解析 UID 绝不全局装 hook。
+ "  if [ \"$QC_UIDS_OK\" -eq 1 ] && [ -d /data/adb/fp/kpms ]; then\n"
+ "    mkdir -p /data/adb/fp/kpms/autoload\n"
// .kpm 是二进制，必须先由 App 从 asset 解到 app-private 0700 目录，
// 再由 root shell cp 过去；绝不能把 ELF 拼进 shell 字符串。
+ "    cp \"$QC_KPM_SRC\" /data/adb/fp/kpms/autoload/qc-hide.kpm || RC=1\n"
+ "    chmod 600 /data/adb/fp/kpms/autoload/qc-hide.kpm\n"
+ "    cat > /data/adb/fp/kpms/kpm_autoload_config.json <<'QCJSON'\n"
+ "{\"enabled\":true,\"kpmEntries\":[{\"path\":\"/data/adb/fp/kpms/autoload/qc-hide.kpm\","
+ "\"event\":\"post-fs-data\",\"args\":\"$QC_UIDS_CSV\"}]}\n"
+ "QCJSON\n"
+ "    chmod 600 /data/adb/fp/kpms/kpm_autoload_config.json\n"
+ "  else\n"
+ "    echo '未解析 UID 或无 FP KPM 目录，跳过 qc-hide KPM 部署'\n"
+ "  fi\n"
```

注意 FP 不同版本 JSON 字段名有差异：KPM 文档写 `kpmEntries`/`event`，
模块控制页写 `entries`/`phase`。上线前按目标设备实际配置回读确认，
不要只认一种字段名。

- `event=post-fs-data`：SELinux 策略注入和模块挂载之前，比默认 `service` 早。
- FP 4.3+ 纯签名验证、SuperKey 认证移除：让 FP 自己 autoload 比
  App 传 SuperKey 调 `sc_kpm_load()` 稳。

### 3. 回读（不回读就是假绿）

加载后必须回读，任一失败就把 UI 文案降级为「未验证」：

```text
sc_kpm_list(key, names, sizeof(names))             # 或 FP 模块卡片状态徽章
sc_kpm_control(key, "qc-hide", "status", out, len)
# 期望 statx/getdents/compat_statx/compat_getdents/mountinfo 为 1
# 旧 status 无 compat 位；新产物必须回读到两个 compat 位，否则视为旧包
```

`qc_hide.c` 的 `KPM_CTL0` 已实现 `ping` / `status` / `set_uids <csv>`。
`status` 里 `avc=off(external)` 是**预期值**：本模块已移除 AVC 全放行，
AVC 维度必须由 `selinux_hook_1.1.6.kpm` 提供；不能把 `off` 写成失败，
也不能写成「qc-hide 已隐藏 AVC」。
`set_uids` 超过 8 个 UID 会回 `WARN:max 8 uids, extras ignored`，
`status` 会带 `WARN:uids truncated to 8`，init 日志也有 `pr_warn`；
看到 WARN 必须降级文案，不能让用户以为多出来的 UID 生效了。

### 4. 降级点（必须文档化）

- FP **安全模式禁用 autoload**；
- Magisk / KernelSU 用户没有 `/data/adb/fp/kpms/`，走路线 B；
- 没有 KALLSYMS 的内核会在 init 阶段 fail-closed，一个 hook 都不装；
- **`CONFIG_GCC_PLUGIN_RANDSTRUCT=y`**：`struct qc_vfsmount` 的
  `mnt_root@0/mnt_sb@8/mnt_flags@16` 是假设，字段被打乱后 mountinfo
  过滤**静默失效**，不能写成保证；真机先读 `/proc/config.gz`；
- **UID 上限 8**：超出的 UID 不生效，靠上面 WARN 显式告知；
- 真 TEE Key Attestation 不受影响，F 维度仍为 7。

---

## 路线 B：Embed 到 boot（全后端兜底）

只有需要 Magisk/KSU/APatch 全覆盖，或必须 `pre-kernel-init` 最早覆盖时才做。
这会改 `PatchEngine.fpPatch()`，必须重打 boot 并重新发版。

### PatchEngine 改动位置

`PatchEngine.java:431-433` 当前命令：

```java
Shell.execAt(new String[]{kp, "-p", "-i", "kernel.ori", "-S", superkey.trim(),
        "-k", "kpimg", "-o", "kernel"}, w, 240000L);
```

改为（KPM 资产从 asset 解到工作目录 `qc-hide.kpm`）：

```java
Shell.execAt(new String[]{kp, "-p", "-i", "kernel.ori", "-S", superkey.trim(),
        "-k", "kpimg",
        "-M", "qc-hide.kpm", "-T", "kpm", "-N", "qc-hide",
        "-V", "pre-kernel-init", "-A", uidCsv,
        "-o", "kernel"}, w, 240000L);
```

并在 `validPatchedImage()` 之后增加回读：

```text
kptools -l -i kernel     # 确认 extra item type=kpm name=qc-hide event=pre-kernel-init
```

`-M/-T/-N/-V/-A/-D/-E` 都是 kptools 官方参数；
`pre-kernel-init` 是默认 KPM event，会随 boot.img 持久化；
`Load` 重启丢失，不能替代 Embed。

### 解包/卸载影响

`-D --extra-detach` 可从 patched 镜像摘掉 extra item；
`unpatch` / 回滚流程也要处理嵌入项，否则留下残留。

---

## 第三方 KPM 补充（用户已提供）

见 `THIRD-PARTY-KPM-REVIEW.md`。简要结论：

- `selinux_hook_1.1.6.kpm`：补 AVC / SELinux 真值，当前 KP 导出符号
  **17/17 齐全**，是最有价值的补充；闭源 `All rights reserved`，默认不
  打包分发，先 Load 真机验证。
- `Nohello-v1.8.2-9.64.kpm`：广谱 syscall / 配置 / 凭据面补充，符号
  **42/42 齐全**，但 EULA + 混淆 + hook 面大，默认不 Embed，只作可选。
- 三者不要一次性 Embed。顺序：qc-hide 基线 → 加 selinux_hook →
  再加 Nohello → 最后才考虑 Embed。
- 两个第三方模块都没有明确覆盖 `mountinfo` / `statx.st_mnt_id`，所以
  **不能替代 qc-hide**，D 维度仍以本仓库模块为准。

---

## 发版门禁（代码一旦改就必须全做）

1. `qc-hide.kpm` 编译产物落 `assets/patch/`，实测 SHA-256 写进 build guard
2. 重新构建 APK，更新 `build.ps1` 的 `$expectedApkHash`
3. 同步 `README.md` / `DELIVERY.md` 的哈希、大小、边界说明
4. commit + push Gitee → tag `v1.0.19` → Release → 上传同名资产 → 直链校验
5. 任何一步没做完，都不许把 4 系评分写成 8

## 纠正过的错误（别再写回去）

- `has_config_compat` 在当前 KernelPatch KPM 符号表里**确实导出**，但当前 stub 头未声明；本仓库选择不依赖它，compat hook 直接尝试、失败非致命。旧模块若引用它需要自带 `extern` 声明并确认目标 KP/FP 版本。
- `hook_syscalln` / `fp` / `inline` 都认 `skip_origin`，只有 `gated` 变体有限制。
- inline chain 上限 16、fp chain 上限 32，不是统一 16。
- `compat_copy_from_user` 不存在，必须 `kallsyms_lookup_name` 自动解析。
- mountinfo 是 `seq_file` 文本，`getdents64` 过滤解决不了交叉验证。
- Embed 的 UID 固化在镜像里；Load 只是运行时，重启丢失。
- **① `getdents64` 名字长度必须用 `offsetof(..., d_name)=19`**，
  不是 `sizeof(struct qc_dirent64)=24`；后者会截断第 9 字符后的敏感词。
- **② qc-hide 不再做 AVC**：`args->ret=0` 全放行是可检测异常，且会覆盖
  `selinux_hook` 的 clean-policy 结果；AVC 必须交给第三方模块。
- **③ compat `openat=322` 未实现**：不要写进验证清单，也不要声称覆盖。
- **④ 4.9/4.14 的 `newfstatat` 回退未实现**：老内核 D 维度不达标，
  这是已知缺口，不能提前算 7.5。
- **⑤ mountinfo hook 地址必须缓存**：`qc_exit` 绝不能重新
  `kallsyms_lookup_name()` 后再 `hook_unwrap(NULL, ...)`。
- **⑥ 本机已能编译 `.kpm`**：不能再写「产不出资产」；但编译成功
  ≠ 真机生效。
- **⑦ UID 超过 8 个必须告警**：`parse_uid_args()` 要扫完整串并置
  overflow 标志，`set_uids`/`status`/init 日志都要提示；不能静默吞。
- **⑧ `struct qc_vfsmount` 字段顺序是假设**：RANDSTRUCT 会打乱，
  mountinfo 过滤会静默失效，必须写成降级点并真机读 `/proc/config.gz`。
- **⑨ `getdents64` 参数必须取 `argn(1)/argn(2)`**：`syscall_argn` 是
  0-based；取 0/1 会把 fd 当用户指针，`copy_from_user` 必失败、过滤从不
  发生。`38cda22b…` 旧产物因此完全失效，已作废。
- **⑩ compat hook 解绑必须独立状态位**：native 成功标志不能门控 compat
  解绑，否则模块页释放后 compat 回调跳进已释放内存 → oops/panic。
- **⑪ AArch32 `__NR_getdents64` 是 217 不是 220**：220 是 `madvise`；
  挂错号不会崩但 32 位目录过滤完全为零，status 位会假绿。
- **⑫ `compat_copy_to_user()` 返回拷贝字节数**：`if (ret)` 会把成功当失败、
  失败当成功，必须比较 `!= len` 并在失败时返回 `-EFAULT`。
- **⑬ statx 路径必须在 before hook 捕获**：after hook 重读用户缓冲区存在
  TOCTOU，检测进程可在两次之间换路径绕过过滤；`hook_fargsN_t.local`
  data[0..6] 存 56 字节路径、data[7] 存有效标志。
- **⑭ UID 解析必须防 64 位环绕**：长数字串环绕后可能变成 UID 0，
  扩大隐藏目标；逐位检查乘法溢出并拒绝超过 `uid_t` 上限的 token。
- **真机验证当前 0/9**：`kptools -l -M`、`sc_kpm_list/status`、
  逐级加载与 4.9/4.14/4.19 对比一项都没跑；产物哈希对 ≠ 生效。
