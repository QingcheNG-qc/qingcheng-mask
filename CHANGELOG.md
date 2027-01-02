# Changelog

## v1.0.53 (10053) — 2027-01-02

### 修复（真机联调：apd 替换失败链）

- **qcapd 安装踩坑修复（真机复现）**：`installBootPolicy` 部署时 `/data/adb/apd` 被 FolkPatch apd 占用，`cp qcapd` 报 `Text file busy` 失败；随后 `cp resetprop /data/adb/ap/bin/resetprop` **跟随软链**把 resetprop 写进了 `/data/adb/apd`（真机上 apd 变成 94,728 B 的 resetprop，`su` 被它的 usage 吃掉）。现脚本：qcapd 先落 `/data/adb/qingcheng/qcapd` → `kill $(pidof apd)` → 再装到 `/data/adb/apd` → `rm -f` 软链后写 resetprop。
- **部署校验闭环**：`ensureBootPolicyDeployed` 的幂等判定改为 `cmp /data/adb/apd /data/adb/qingcheng/qcapd`，部署后再校验一次，apd 内容不对时明确报 `err=apd_verify_failed`，不再出现"部署成功但 apd 是别人家"的假成功。
- 真机修复后实测：`libqcsud.so qingcheng123 hello` → `hello1158`；`su -c id` 经 qcapd 返回 `uid=0(root)`；管理器诊断不再报 qcapd 不一致。

### 已知项（4.19 限制，非回归）

- qc-hide `pid=0`（进程面 hook 未装）与 `path=partial`（CONFIG_KALLSYMS_ALL=n 导致部分静态符号不可解析）维持已知限制，可用 SUSFS 补充。

## v1.0.52 (10052) — 2027-01-02

### 修复（4 系修补 EACCES + 授权掉 root + 模块刷写）

- **kptools 执行路径（EACCES）**：`LegacyPatchRepository.patch()` 不再把 `libwjxn.so` 拷到 `/data/local/tmp/qingcheng_kptools`。该目录在部分设备上为 `0771 shell:shell`（非标准 `1777`），应用进程无法写入，导致 `open failed: EACCES (Permission denied)`。现直接执行 `nativeLibraryDir/libwjxn.so`（PackageManager 解压即为 `0755`，已在真机以应用 UID 10308 验证返回 `e00`）；彻底去掉对 `/data/local/tmp` 写权限的依赖。`kptoolsFile()` 增加 `canExecute()` 校验。
- **授权后刷新掉 root**：真机复现确认 KernelPatch 0.14.0 的 `reload-cfg` 会按 `/data/adb/ap/package_config` **重建内核 su_allow 列表**，仅靠 `qcsutest grant` 写入内核 kstorage 的授权会在 reload（常驻 apd 会触发）后被清掉。现 `setAllowed` 先同步 `package_config`（reload 后存活的唯一来源），再做内核 grant 并用 `profile <uid>` 自验，两者任一失败返回失败。另：`Natives.setAppProfile` 在 KernelPatch 内核上无效（非 KernelSU 内核），legacy 分支不再走它。
- **qcapd 链路自动部署**：主页状态刷新检测到 legacy + root 且 `/data/adb/qingcheng/superkey`/`own_lifecycle` 缺失时，自动执行 `installBootPolicy`（部署 qcapd 到 `/data/adb/apd`、own_lifecycle、superkey、qc-kpmctl、boot-policy 模块与 resetprop），不再依赖 FolkPatch 的 apd 提供生命周期。
- **4.x 模块刷写**：KernelPatch 内核不响应 ksud 的内核接口，`ksud module install` 无法工作。新增 4.x 专用安装器：应用侧解压 zip（含 zip-slip 防护）→ 校验 `module.prop` id → root 拷贝到 `/data/adb/modules/<id>` → 存在 `customize.sh` 时提供 Magisk 兼容环境桩（`ui_print`/`abort`/`set_perm`/`set_perm_recursive`/`unzip`）执行 → 重启后由 qcapd 生命周期执行模块脚本。

### 验证与说明

- 真机以应用 UID 10308 直接执行 `nativeLibraryDir/libwjxn.so -v` 返回 `e00`，确认 nativeLibraryDir 可执行、无需写 `/data/local/tmp`。
- 真机实测：`qcsutest grant 10309` 后 `reload-cfg` 会清掉内核授权（`su 10309` 退回非 root）；同步 `package_config` 行后 reload 授权保留——与上述修复一致。
- 设备上当前 root 来自其他面具（FolkPatch apd 常驻），QingcheNG 修补刷入后的完整链路（trusted manager / qcapd / 模块生命周期）仍待用本版本修补刷入后验证。

## v1.0.51 (10051) — 2027-01-01

### 修复（Root 失效与启动脚本审查问题）

- **kpimg/kptools 对齐 FolkPatch e00**：把 `assets/patch/kpimg` 换为 567,248 B e00 版本（b3d6fc1d），`lib/arm64-v8a/libwjxn.so` 换为 635,552 B libkptools（d6c5a439），内置 `libresetprop.so`（94,728 B，ee641d91）。保留 `-s qingcheng123` 明文 superkey 模式与 `qc-hide.kpm` 嵌入，修复 4.19.157-perf 上 KernelPatch 起不来、管理器拿不到 root shell 的问题。
- **qcapd 路径对齐**：FP 派生 kpimg 将 su 重定向到 `/data/adb/apd`；`installBootPolicy()` 现把 `qcapd` 安装到 `/data/adb/apd`，把 `libresetprop.so` 安装到 `/data/adb/ap/bin/resetprop`（命中 `hidebl.sh` 已有的 resetprop 查找路径）；`diagnostics()` 的 qcapd 比对路径改为 `/data/adb/apd`。
- **patch 阶段 100% 无 root**：`LegacyPatchRepository.patch()` 不再拷贝/验证 qcapd，不碰 `/data/adb`，qcapd/resetprop/policy 由管理器在首次启动后通过 `installBootPolicy` 写入。
- **hidebl.sh 事务式回滚（Bug 2）**：`apply` 逐条写入 resetprop，任一失败立即从 `hidebl.prev` 回滚已修改属性并返回 `err=apply_failed`，避免“部分修改、无标记”的危险状态。
- **hidebl.sh 备份刷新与生命周期（Bug 3）**：`save_prev` 每次 apply 强制重新保存 `hidebl.prev`（不再沿用过期备份）；`restore` 成功后删除 `hidebl.prev`，避免再次启用时恢复到旧状态。
- **hidebl.sh 读取校验（Bug 4）**：`save_prev` 读取每个属性时检查 resetprop 返回码，读取失败即中止 apply，避免把空值误当原值备份，进而错误删除本应存在的属性。
- **remove-policy.sh 恢复失败保留标记（Bug 1）**：hide_bl 恢复失败时不再删除 `hide_bl.enabled`，退出非零码，保留标记以便 UI 显示开启并重试。

### 第二轮全面审查修复（针对 v1.0.51 修补链与 FP e00 冲突）

- **kpimg trusted manager 对齐（关键）**：FP e00 kpimg 是 KernelPatch 0.14.0，其 `supercall before()` 与 `sucompat` 在校验 superkey 之前按 uid 门禁（仅 uid 0 / trusted manager / su_allow 放行）。FP 原版 trusted manager 只有 `me.yuki.folk`（digest `a9eba5b7…`），QingcheNG 管理器 `com.qingcheng.mask` 会被直接丢弃，刷入后仍拿不到 root。现将 kpimg 内 trusted manager 表替换为 `com.qingcheng.mask` + 本构建 debug 签名证书 SHA-256 `4d6e3431…`（新 kpimg `c7ea25cd…`，567,248 B，仍为 0.14.0 + `/data/adb/apd` 重定向）。仅接受 v2-only 签名，与当前 APK 一致。
- **`-A` UID 参数归属修复**：kptools `-A` 作用于"上一个 extra 项"；原代码把 `-A <uidCsv>` 放在所有 `-M` 之后，选了额外 KPM 时会把 UID 绑到 extra.kpm 而非 qc-hide。现紧跟 qc-hide 的 `-M`。
- **qcapd 自 exec 与 `-V` 探测修复**：qcapd 装到 `/data/adb/apd` 后，`-s` 生命周期若 `own_lifecycle` 不存在会 `execv("/data/adb/apd")` 自我死循环；`apd -V` 探测会落入交互 sh 卡住 root shell。现 qcapd 新增 `is_fp_apd_self()` 与 `-V` 版本响应（10,568 B，`1b4734cf…`），`installBootPolicy()` 同时创建 `own_lifecycle` 标记。

### 架构与兼容性说明

- `qcapd` 与 `qc-hide.kpm` 仅随 ARM64 二进制打包，Universal APK 在 x86_64/ARM32 设备上 KPM 功能受限（已确认，非回归）。
- kpimg 的 trusted manager 绑定本构建 debug 证书 `4d6e3431…`；更换签名证书后需同步更新 kpimg 内 digest，否则 0.14.0 门禁不会放行管理器 supercall。
- `hide_bl` 仍依赖设备上存在 resetprop（KernelSU/APatch/Magisk）；缺失时 `hidebl.sh apply` 返回 `err=no_resetprop`，开关置灰。

### 构建产物（v1.0.51 / 10051，第二轮审查修复后重建，debug 签名回退测试构建）

- arm64-v8a：`09d737030165b8200ac5c7a5745bf0921d9118bf53417a2b04e4c5aa6156b622`
- armeabi-v7a：`9e8e58a662b832eacddb07f27d9c87bfd3908d367e15851cb1289a149915bcab`
- universal：`fb01a0416281b88ac640cc54c3682fe87248f455412c246c56e8917f93405b0d`
- x86_64：`cb1bd115bfce74c0b8ead09225bbcfbb4970e94156afc77b81b424854bc5e820`
- SHA256SUMS.txt：`release-v1.0.51/SHA256SUMS.txt`；APK 签名证书 SHA-256 `4d6e3431…`（与 v1.0.50 相同，v2 only）
- 校验：`assets/patch/kpimg` = c7ea25cd、`libwjxn.so` = d6c5a439、`libresetprop.so` = ee641d91、`qc-hide.kpm` = 7bfd7f69、`assets/patch/qcapd` = 1b4734cf 均已核对进包
- 测试：`tests/test-boot-scripts.sh`（59 项）与 `tests/test-release-artifacts.py` 全 PASS；未做真机验证

## v1.0.50 (10050) — 2027-01-01（已发布）

### 修复（针对 v1.0.49 评审问题）

- **qc-kpmctl 命令路由**：`libfqhd.so` 实际只支持 `hello/list/load/unload/status/set_uids/ctl0`，不支持 `set_all`/`set_wl` 子命令；管理器的全量模式/白名单与开机脚本此前直接调用 `set_all`/`set_wl` 会得到 `err=unknown_cmd`。现统一改走 `ctl0 qc-hide "<ctl>"`（`ctl0 <kpm> <args...>`，argc≥5），清空白名单时保留 `set_wl ` 尾部空格。
- **service.sh 全量模式 fail-closed**：manager UID 解析失败时记录日志并 `exit 1`，不再继续 `set_all`（避免重装后管理器被自己隐藏）。
- **service.sh 输出级错误检测**：新增 `kpm_ctl()`，同时检查退出码与输出中的 `err:`/`err=`；AVC/uname/白名单/UID 下发失败不再记录假成功，门禁命令失败 `exit 1`。
- **restoreSysctl 错误格式**：改为 `err:...`，`KpmCommandResult.failed` 可识别，UI 能提示失败。
- **hide_bl**：resetprop 搜索路径增加 `/system/bin`、`/vendor/bin`；诊断面板新增 resetprop 检测并显示（缺失时置灰开关并提示）；`sys.usb.adb.disabled` 与 `ro.kernel.qemu` 原值一并记录，恢复时原值为空的属性用 `resetprop -d` 删除（失败回退空值）；`removeBootPolicy` 清除 `hide_bl.enabled` 标记，避免界面显示开启但模块已删不会自动应用。
- **KPM 自清理**：内部函数/数据符号前缀 `qc_` → `vf_`（kallsyms/modules marker 同时过滤 `qc_` 与 `vf_`）；确认 `status` 已无 `debug=` 字段；KPM 版本 0.5.1（80,944 B，SHA-256 `7bfd7f69…`）。
- **removeBootPolicy 清理完整化**：改为执行 `assets/boot/remove-policy.sh`——若 `hide_bl` 开启则先 `hidebl.sh restore` 还原属性，再清 `hide_bl.enabled`、删 `qc-kpmctl/superkey/policy.conf` 与模块目录；保留 `qcapd`、`backup/`、`hidebl.sh`、`hidebl.prev`、`sysctl.prev`、`boot.log`。主机测试用例 I 覆盖。
- **诊断面板**：`boot.log` 中出现 `failed`（如开机阶段 `set_wl/set_all/set_uids/set_avc/set_uname` 失败）时红字提示 `kpm_diag_boot_failed`，不再只靠翻日志。
- **hidebl.sh 写入校验**：`apply` 逐条检查 resetprop 返回码并抽查 `ro.boot.verifiedbootstate=green`，任一失败返回 `err=apply_failed` 且不写 marker；`save_prev` 检查 `mv` 结果；`restore` 写入失败返回 `err=restore_failed` 并保留 marker 以便重试。
- **remove-policy.sh**：hide_bl restore 失败时把 `hide_bl restore failed: ...` 输出到 stdout 并追加到 `boot.log`（不再被 `|| true` 静默吞掉）；移除成功后管理器自动刷新诊断并提示“已移除开机策略（qcapd 与备份保留）；dmesg_restrict/kptr_restrict 需用恢复系统 sysctl 单独恢复”。
- **诊断面板**：`boot_failed` 关键词扩展为 `failed|missing|empty|not ready|unresolved`（大小写不敏感）；hide_bl 开关仅在诊断明确检测到 resetprop 时可用（未加载诊断时禁用）。
- **device-probes.sh**：隐藏路径判定改为只接受 ENOENT（`No such file`/`not found`），`Permission denied` 判 FAIL；补齐 mounts/mountinfo/mountstats（含 `/proc/1/mountinfo` 一致性）、smaps/smaps_rollup、unix、进程 comm、kallsyms/modules、cmdline、config.gz、uname 一致性、`avc=on(hook)`/`uname=on` 状态与 hide_bl 实际属性检查。
- **UI 文案资源化**：新增的诊断/伪装界面文案移入 `values/strings.xml`（英文）与 `values-zh-rCN/strings.xml`（中文），不再写死在 Kotlin。

### 测试

- `tests/test-boot-scripts.sh` 扩展：ctl0 协议、manager UID 缺失 fail-closed、`err:` 输出判失败、hide_bl 原值删除恢复；全部 PASS。
- `tests/test-release-artifacts.py` 更新：KPM 0.5.1、`debug=` 不存在、`vf_` 与 `set_wl ` 存在；全部 PASS。
- 仍未真机验证（Zygisk/Java 层、KALLSYMS_ALL 实测、resetprop 是否存在）。

## v1.0.49 (10049) — 2027-01-01

### qc-hide 0.5.0（KPM，80,912 B，SHA-256 `bb11437c…`）

- 新增 `maps` / `smaps` / `numa_maps` 过滤：hook `show_map` / `show_smap` / `show_numa_map`，整条渲染后命中敏感 marker 则回滚 `m->count` 整条丢弃。
- 新增 `/proc/net/unix` 过滤（`unix_seq_show`）；`/proc/kallsyms`（`s_show`）、`/proc/modules`（`m_show`）按符号/模块 marker 裁剪；`/proc/cmdline` 剔除 `verifiedbootstate` / `flash.locked` / `vbmeta.device_state` 等 token；`/proc/config.gz` 对目标 UID 返回 ENOENT。
- 新增进程面：`get_task_cmdline`、`proc_task_name`、`proc_pid_status` 隐藏 root 守护进程（ksud / magiskd / susfsd / qcapd / qcsud / kpatch / apd / kp / su）；`/proc/<pid>/exe` 与 `/proc/<pid>/map_files/*` readlink 隐藏。
- 新增 `filename_lookup` after-hook：chdir / inotify / truncate / chmod 等统一按解析后的 `struct path` 判定。
- 挂载过滤一致性：文本 marker 扫描（含 overlay lowerdir）+ `d_path(mnt_root)` 兜底 + stock 祖先保护 + isolated UID 无条件过滤；三个 show hook 原子安装（`mountconsist`）。
- xattr 扩展到 `security.capability` / `trusted.*`，并隐藏 `vfs_listxattr`。
- AVC 审计伪装：`slow_avc_audit` 把 tsid su/ksu/kp/magisk 替换为 priv_app（仅审计渲染，不改 SELinux 决策），`set_avc on|off`。
- uname / `/proc/version` 伪装：`set_uname <release>|<version>` / `set_uname off`。
- 路径表补 `/system/bin/kp`、`/system/bin/kpatch`、`/data/local/tmp/ksu`；路径规范化（`//`、尾 `/`、` (deleted)`）。
- 自身清理：移除 `qc_debug` 与 `debug on/off` 命令、移除 init/ready 日志；`status` 新增 `mountconsist filename maps unix pid kallsyms modules config cmdline avc uname` 字段。

### 管理器

- 新增“隐藏自检 / 诊断”面板：hook 计数逐项展示、`WARN:path partial` 原因、内核版本、qcapd 与内置资产比对、开机策略 / hide_bl / sysctl.prev 状态、开机日志读取。
- 开机策略：新增 `post-fs-data.sh` 提前应用（5s 探活失败交给 service）；`policy.conf` 原子写；CRLF/空行容错；manager UID 双路径回退；`boot.log`；`sysctl.prev` 记录与“恢复系统 sysctl”。
- 新增 AVC 开关、uname 伪装输入与应用/恢复、hide_bl 属性伪装开关（resetprop，记录原值可恢复，开机延迟 30s 自动应用）。
- `policy.conf` 支持 `avc=` / `uname=` 键，开机脚本自动应用。
- SUSFS helper 新增 `set_priority_uid_filter` / `set_sus_path_uid_filter`（需内核/ksud 支持）。

### 说明

- 测试构建（debug 签名回退）；未全机型真机验证；不承诺绝对安全或不会变砖。
- qc-hide 0.5.0 仅完成主机端静态校验（结构、字符串、发布门禁），未做真机加载验证；旧版 `qc-hide-0.4.0.kpm.bak` 可回滚。

## v1.0.48 (10048) — 2026-12-26

- 修复 4 系 legacy 修补 EACCES：qcsud / qcapd 在 exec shell 前 `umask(0022)`。
- 管理器内置 qcapd 并在 4 系修补时安装到 `/data/adb/qingcheng/qcapd`。
- 修复 `removeBootPolicy` 保留 qcapd 与 backup。
- kpimg 统一为 da101e67（含 qcapd 优先重定向）。

## v1.0.47 (10047) — 2026-12-25

- 用最终 kpimg da101e67 重建并替换双平台 Release。
