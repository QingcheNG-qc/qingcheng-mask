# qc-hide 未覆盖信号族 · 实施清单（未实施）

本文件只登记**缺口**，不是能力声明。所有条目当前状态均为「未实现 / 未验证」；
不得在 UI、README、DELIVERY 或 Release body 中写成已覆盖。

## 口径

- 本项目只改善 Android **环境视图一致性**：路径、包可见性、部分 `statx/getdents64/mountinfo` 视图。
- 不保证通过任何具体游戏反作弊；不用于作弊、反作弊绕过或风控绕过。
- 4 系 `kpimg/kptools` 修补并刷 boot 的路线**需要单独点头**，本清单不含该路线。
- 不刷完整第三方内核、不嵌入 `selinux_hook_1.1.6.kpm` / `NoHello.kpm`。
- 硬件证明（Key Attestation / Play Integrity STRONG / Widevine）、服务端行为回放、PC 端
  Vanguard / EAC / BattlEye 均不可覆盖。

## P0：openat / read 视图缺口

现状：`qc_hide.c` 已 hook `statx/getdents64/compat_statx/compat_getdents/mountinfo`，
但 **没有 hook `openat` / `openat2` / `read` / `newfstatat`**。
Java `File.exists()` 走 `access/statx` 时可能被挡，但 `FileReader`、`Files.readAllLines()`、
native `open()+read()` 可以直接读到真实 `/proc/*`、`/data/adb/*` 内容。

实施前置：

1. 先确认内核版本与 syscall 号：4.9/4.14/4.19 的 `compat_sys_*` 与 64 位表不同；
   禁止照搬 5.x/6.x 偏移。
2. 保留 fail-closed：任一 hook 解析失败就整模块回滚，不允许半套 hook。
3. 继续保留 8 UID 上限与 `WARN:uids truncated to 8` 降级文案。

待办：

- [ ] 解析 `openat`/`openat2`/`newfstatat`/`read`/`pread64` 的 kallsyms 地址与
      `CONFIG_ARCH_HAS_SYSCALL_WRAPPER` 行为。
- [ ] 对目标 UID 下命中隐藏路径的 `openat` 返回 `-ENOENT`；对 `/proc/<pid>/maps`、
      `/proc/self/mountinfo`、`/proc/net/*` 的读路径做统一视图替换。
- [ ] `read` 替换必须处理偏移、短读、并发 seek；禁止把整个文件替换成空串导致
      `readdir`/解析器提前结束。
- [ ] 增加 `KPM_CTL0 status` 位：`openat=1 read=1 newfstatat=1`，
      只有全部为 1 且无 WARN 才能标「status 达标（视图层）」，仍不等于真机通过。
- [ ] 真机验证目标 App 视角 vs Root 视角 vs `su <uid>` 视角三路一致；
      `su <uid>` 只作辅助，不能替代真实 SELinux domain。
- [ ] RANDSTRUCT ROM 上所有 struct 偏移改用 `offsetof`/特征扫描，失败必须显式降级。

## P0：/proc/net 视图缺口

现状：无网络视图过滤。检测 App 可读 `/proc/net/unix`、`/proc/net/tcp`、
`/proc/net/netlink`，据此发现 HMA socket、frida-server 端口、netlink 策略查询差异。

待办：

- [ ] 定义允许集合：仅对目标 UID 过滤已知隐藏组件 socket/端口，
      不动普通应用网络、不影响 `adb`/调试（除非用户显式 opt-in）。
- [ ] 与 `openat/read` 共用同一套 UID 门控和替换缓冲，避免两份名单漂移。
- [ ] 增加 status 位 `procnet=1`；未回读到就标 WARN。
- [ ] 验证 `/proc/net/unix` 的 inode 与 `/proc/self/fd` 交叉一致性；
      单点删行会制造新的不一致。

## P1：maps / smaps / statfs 视图缺口

现状：未移植。`qc_hide.c` 的 mountinfo hook 只能改善挂载表视图，
`/proc/self/maps`、`/proc/self/smaps`、`statfs` 仍可能暴露：

- `libzygisk.so` / `zygisk_companion.so` / `liblsplant.so` / hook 框架 SO 路径；
- `Private_Dirty` 异常、GOT/PLT、inline hook 自检、OAT 完整性；
- MagiskDetector 同 major:minor 的 maps/statfs 交叉判据；
- 牛头 `MountinfoViewDrift`：mountinfo 与 maps/statfs 视图漂移。

待办：

- [ ] 只做「视图一致」而不是删除真实模块：maps 行与 statfs 结果必须同源。
- [ ] 禁止删掉 `libtersafe.so` / `libtprt.so` 等游戏自身库行；会导致自检异常/黑屏。
- [ ] 增加 `maps=1 smaps=1 statfs=1` status 位与三路交叉验证。
- [ ] 明确写入边界：ELF/GOT/opcode 完整性、反调试、APK 签名 v3 不可补。

## P2：SELinux / oracle 侧信道

现状：AVC 明确交给外部 `selinux_hook_1.1.6.kpm`，KernelPatch 侧信道需 `NoHello.kpm`；
两者均未集成、未真机验证。`HideManager` 的 `su <uid>` 探测不是 SELinux policy oracle，
不能据此写「SELinux 达标」。

待办：

- [ ] 保持外部 KPM 为可选且默认不嵌入 APK；文档只写静态审查记录。
- [ ] 真机回读 cross-domain deny 日志后再决定是否纳入能力声明。

## 验证门禁（所有条目共用）

1. **先查内核配置**：`CONFIG_KALLSYMS=y`；
   `CONFIG_GCC_PLUGIN_RANDSTRUCT=y` 必须显式降级。
2. **CTL0 status 必须回读**：缺任一位、出现 `WARN`、或 `ret != 0` 都不算生效。
3. **不刷 boot**：4 系 kpimg/kptools 修补镜像路线需单独授权。
4. **发布状态**：v1.0.22 已按用户授权发布 Gitee；本地构建仍逐次验证签名/哈希/pairs，未向 GitHub 发布。
5. **三条口径**必须在 UI、README、DELIVERY、Release body 同步：
   - 本项目改善 Android 环境视图一致性（路径、包可见性、部分挂载/stat 视图），不保证通过任何具体游戏反作弊；
   - 腾讯 ACE / FairGuard / NProtect / Maple 的运行时完整性、反注入、硬件证明、服务端行为不覆盖；
   - PC 端 Vanguard / EAC / BattlEye 完全不适用。
