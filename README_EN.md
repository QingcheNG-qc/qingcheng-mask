**English** | [简体中文](README.md)

# QingcheNG

<img src="https://raw.githubusercontent.com/QingcheNG-qc/qingcheng-mask/main/assets/app-icon.png" style="width: 96px;" alt="logo">

> Put on the mask, take quiet control of your root.

QingcheNG (formerly "倾城面具", package name `com.qingcheng.mask`) is an Android root manager forked from the ReSukiSU / KernelSU ecosystem. It provides LKM patching for 5.x / 6.x kernels, 4-series kernel patching for 3.x / 4.x kernels, a KPM console, boot-time module blocking, and Gitee-based updates.

Cute on the surface, serious underneath.

[![Latest release](https://img.shields.io/github/v/release/QingcheNG-qc/qingcheng-mask?label=Release&logo=github)](https://github.com/QingcheNG-qc/qingcheng-mask/releases/latest)
[![Version](https://img.shields.io/badge/version-v1.0.48%20%2F%2010048-ff69b4)](https://github.com/QingcheNG-qc/qingcheng-mask/releases/tag/v1.0.48)
[![Android](https://img.shields.io/badge/Android-3.x%20~%206.x-3ddc84?logo=android&logoColor=white)](#compatibility)
[![Gitee](https://img.shields.io/badge/Gitee-z20121226%2Fqingcheng--mask-c71d23?logo=gitee)](https://gitee.com/z20121226/qingcheng-mask)

## Features

1. **Kernel-route dispatch**: 5.x / 6.x kernels use LKM patching; 3.x / 4.x kernels use 4-series kernel patching. The manager detects the kernel version first and then offers the matching patching entry. Other versions follow the in-app detection result — never force a route across versions.
2. **KPM console**: `hello` / `list` / `load` / `unload` / `ctl` / `status` / `set_uids` in one screen. Load and unload require a confirmation dialog; more than 8 UIDs triggers an early warning; explicit UID limit 64, whitelist limit 32; full mode and the UID list / whitelist are mutually exclusive so they never overwrite each other.
3. **Boot-time module blocking**: enter blocked module names on the install page (comma-separated, validated live). The supported `ksud` parameter name is probed at runtime, so an incompatible argument cannot break the whole flash.
4. **qc-hide KPM**: kernel-level path-view hiding covering `vfs_getattr` / `do_filp_open` / `do_faccessat` / `vfs_statfs` / `show_vfsmnt` / `do_readlinkat` / `vfs_getxattr` / `seq_path` hooks. `status` reads back every layer and prints an explicit `WARN` when a layer is missing, instead of a false all-green.
5. **Bundled su client qcsud**: a user-space su built from KernelPatch upstream GPL source, preferred on 3.x / 4.x, while 5.x / 6.x still use KernelSU-Next `ksud`. Strict UID/GID parsing, supplementary groups and environment cleanup, forced NUL termination of buffers; the SuperKey is randomly generated on first run and persisted instead of a public default.
6. **State at a glance**: Not installed / Working / Unsupported / Patch guidance — the state card tells you what to do next.
7. **Gitee-based updates**: the in-app updater is pinned to Gitee latest with a manual "check for updates" entry; no GitHub release channel and no third-party stores.
8. **Security and identity hardening**: `allowBackup=false` with all backup rules excluded, exported components reduced, R8 obfuscation with a custom dictionary, local libraries renamed; WebUI external links open in the system browser and the local whitelist matches hosts by exact Uri (case-insensitive).

## Components

| Component | Location | Description |
|---|---|---|
| Manager | APK | Root state, kernel-route detection, patch guidance, KPM console, boot module blocking, updates |
| `qc-hide` KPM | kernel module | Kernel-level hiding: mounts, paths, xattr, seq_path and other view traces |
| `qcapd` | `assets/patch/qcapd` | su daemon; installed by the root shell to `/data/adb/qingcheng/qcapd` (0755, verified by `cmp` read-back, patch aborts on failure) during 4-series patching; fixed SHA-256 check |
| `qcsud` | user-space su client | Preferred on 3.x / 4.x; 5.x / 6.x still use KernelSU-Next `ksud` |
| `kpimg` | kernel image | `da101e67` (SukiSU 0.14 + sucompat, with qcapd-first redirection) |

## Compatibility

| Kernel version | Patch route | Image partition |
|---|---|---|
| Android 5.x / 6.x | LKM patching | `boot` / `init_boot` |
| Android 3.x / 4.x | 4-series kernel patching | `boot` / `init_boot` |
| Other versions | Follow the in-app detection result; if unsure, do not flash | — |

- Check the kernel version under Settings → About phone. **Never judge by device model alone — check the kernel first.**
- Releases offer 4 ABIs; choose universal when the device ABI is unknown (multi-architecture, slightly larger), or the matching package when the ABI is known.
- Whichever package you pick, verify SHA256 first.

> [!CAUTION]
> Flashing `boot` / `init_boot` can leave a device unable to boot. Back up the stock image yourself and prepare an unbrick path for your model first; do not use your daily driver for a first attempt.

## Usage

- [Download latest (GitHub Releases)](https://github.com/QingcheNG-qc/qingcheng-mask/releases/latest)
- [Download latest (Gitee Releases, mainland backup)](https://gitee.com/z20121226/qingcheng-mask/releases)
- [Checksum list SHA256SUMS.txt](https://github.com/QingcheNG-qc/qingcheng-mask/releases/download/v1.0.48/SHA256SUMS.txt)
- [Changelog](https://gitee.com/z20121226/qingcheng-mask/releases)

### Four steps

1. **Detect**: check the kernel version and the KernelPatch / LKM / manager state. 5.x / 6.x use LKM; 3.x / 4.x show the 4-series patching entry. The home screen shows the current root state and kernel version.
2. **Back up**: back up the stock `boot` / `init_boot` yourself; make sure a PC, a data cable and an unbrick method for your model are ready, with enough battery and no rush.
3. **Patch**: confirm the image exactly matches the current kernel, model and partition, then patch along the matching route. Do not interrupt the process and do not unplug; if unsure, stop rather than tap next.
4. **Flash**: double-check the model and partition before flashing. A failed flash can make the device unbootable; stay calm and unbrick first instead of flashing repeatedly.

### Verify SHA256

After downloading `SHA256SUMS.txt`:

```bash
# Linux / macOS
sha256sum -c SHA256SUMS.txt

# Windows PowerShell
Get-FileHash -Algorithm SHA256 .\QingcheNG.apk
```

Compare the result with the list; download again if it does not match.

## Update mechanism

- Published **only on Gitee Releases**; the in-app updater is pinned to Gitee latest and keeps a manual check.
- There is no GitHub release channel and no distribution via third-party app stores.
- No third-party mirrors or cloud-drive copies are provided. Do not install look-alike packages from unknown sources.

## Changelog

| Version | Date | Summary |
|---|---|---|
| v1.0.48 / 10048 | 2026-12-26 | 4-series patch fix: the root shell inherited umask 0077, turning the kptools `new-boot.img` into `root:root 0600` and causing EACCES on read-back; `qcsud` and `qcapd` now set `umask(0022)` before spawning a shell. Manager bundles `qcapd` (fixed SHA-256 check). KPM boot policy keeps `qcapd` and `backup/` when removing policies. `kpimg`: `da101e67` |
| v1.0.47 / 10047 | 2026-12-20 | `qc-hide` adds a `seq_path` hook (mappings to sensitive paths no longer show in `/proc/<pid>/maps`, `smaps`, `mountinfo`); SuperKey is randomized and persisted; WebUI local whitelist matches hosts exactly; KPM console full mode and UID list / whitelist are mutually exclusive |
| v1.0.46 / 10046 | 2026-12-20 | `qc-hide` path and name tables extended (apd / magisk / su under `/data/local/tmp`, `/sys/module/kernelsu`, `kpatch`, plus zygisk / shamiko / lsposed / susfsd / kpm, etc.); WebUI external links open in the system browser; 4-series Android 12 floating bar fallback; root state detectable under jailbreak / external privilege modes |
| v1.0.45 / 10045 | 2026-12-19 | New user-space su `qcsud` built from KernelPatch upstream GPL source; conflict check unifies the root-shell candidate order (`qcsud` → nested su → sh) and verifies `libqcsud.so` in the APK against the build artifact hash |
| v1.0.44 / 10044 | 2026-12-18 | `qc-hide` v0.4.0: `show_mountinfo` no longer skipped on 5.x / 6.x; new `show_vfsstat` filters `/proc/self/mountstats`; self logs silent by default; boot script sets `dmesg_restrict=1` and `kptr_restrict=1` |

Full history: [Releases](https://gitee.com/z20121226/qingcheng-mask/releases).

## Security design

- `allowBackup=false` with all backup rules excluded.
- Exported components reduced to shrink the externally reachable surface.
- R8 obfuscation with a custom dictionary; local libraries renamed.
- SuperKey randomly generated on first run and persisted.
- WebUI local whitelist matches hosts by exact Uri so remote pages cannot reach the ksu root interface; external links are handed to the system browser.
- KPM status read-back: an explicit `WARN` whenever a layer is missing among `getattr` / `open` / `access` / `statfs` / `mounts` / `readlink` / `xattr` / `seqpath`.

## Risks and boundaries

- **Brick risk**: flashing `boot` / `init_boot` can leave a device unable to boot. Use LKM patching on 5.x / 6.x and 4-series kernel patching on 3.x / 4.x; the wrong route can fail to boot.
- **KPM / kernel patching**: loading, unloading and changing kernel parameters are high-risk operations that can cause instability or data loss. Make sure you understand what you are doing.
- **Anti-cheat boundary**: this project improves Android environment view consistency. It does **not** guarantee passing Tencent ACE, FairGuard, NProtect, Maple or any specific anti-cheat system, and does not cover PC-side Vanguard / EAC / BattlEye.
- **Unofficial fork**: QingcheNG is a secondary development in the ReSukiSU / KernelSU ecosystem and is **not** an upstream official release. Do not report bugs of this project upstream.
- **Verification boundary**: 5.x / 6.x LKM, 3.x / 4.x and KPM flows should still be validated on a device you can unbrick; some LKM / 4.x / KPM capabilities remain under continuous validation. This project does not claim support for all devices, does not claim device-by-device verification, and does not claim absolute safety or that bricking is impossible.

## FAQ

**What do "Not installed" and "Unsupported" mean?**

- **Not installed**: no compatible root manager or kernel backend was found on the device.
- **Unsupported**: one was found, but the current kernel / manager is not compatible with QingcheNG.

The home screen shows the matching hint; devices that need patching get the patch guidance.

**5.x / 6.x or 3.x / 4.x — which one?**

5.x / 6.x use LKM patching; 3.x / 4.x use 4-series kernel patching. Check the kernel version under Settings → About phone. Other versions follow the in-app detection result; if unsure, do not flash.

**Where do updates come from?**

Only Gitee Releases. The in-app updater is pinned to Gitee latest and keeps a manual check. There is no GitHub release channel and no distribution via third-party app stores.

**How do I verify SHA256?**

Download `SHA256SUMS.txt`. On Linux / macOS run `sha256sum -c SHA256SUMS.txt`; on Windows PowerShell run `Get-FileHash -Algorithm SHA256 <file>.apk` and compare with the list. Download again if it does not match.

**Why is universal recommended?**

universal contains multiple architectures and suits devices whose ABI is unknown (slightly larger). If the ABI is known, the matching package is smaller. Either way, verify SHA256 first.

## Discussion

- [GitHub Issues](https://github.com/QingcheNG-qc/qingcheng-mask/issues)
- [Gitee Issues](https://gitee.com/z20121226/qingcheng-mask/issues)

## Credits

- [ReSukiSU](https://github.com/ReSukiSU/ReSukiSU): the ecosystem and upstream branch this project is based on
- [KernelSU](https://github.com/tiann/KernelSU): kernel-based root solution and ecosystem foundation
- [KernelPatch](https://github.com/bmax121/KernelPatch): upstream implementation of `kptools` / `kpimg` and the user-space su
- [KernelSU-Next](https://github.com/KernelSU-Next/KernelSU-Next): upstream implementation of `ksud`

## License

- This repository currently ships no LICENSE file; all rights are reserved by default.
- The project is a secondary development in the ReSukiSU / KernelSU ecosystem; portions derived from upstream follow their original licenses (refer to each upstream repository — for example KernelSU's `kernel` and `uapi` directories are GPL-2.0-only, the rest GPL-3.0-or-later).
