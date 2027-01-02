#!/usr/bin/env python3
"""Host-side release gate for QingcheNG (no device required).

Checks that every qc-hide.kpm / qcapd / libqcsud.so / kpimg copy and every pinned
hash in the manager, the standalone repo and build.ps1 agree, and that the KPM
artifact carries the 0.5.1 metadata without the old debug strings.

Usage: python test-release-artifacts.py [path/to/universal-release.apk]
"""
import hashlib
import re
import struct
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
QC = HERE.parent                      # qc-resukisu
WS = QC.parent                        # default-workspace
MASK = WS / "qingcheng-mask"
MG = QC / "manager" / "app" / "src" / "main"

failures = []


def sha(p: Path) -> str:
    return hashlib.sha256(p.read_bytes()).hexdigest()


def check(name: str, cond: bool, detail: str = ""):
    print(("PASS: " if cond else "FAIL: ") + name + ((" :: " + detail) if detail and not cond else ""))
    if not cond:
        failures.append(name)


def read(p: Path) -> str:
    return p.read_text(encoding="utf-8", errors="replace")


# --- 1. KPM copies & pins ---
kpm_src = MASK / "kpm" / "qc-hide" / "qc-hide.kpm"
kpm_mgr = MG / "assets" / "patch" / "qc-hide.kpm"
kpm_mask = MASK / "assets" / "patch" / "qc-hide.kpm"
check("kpm copies exist", all(p.is_file() for p in (kpm_src, kpm_mgr, kpm_mask)))
kpm_sha = sha(kpm_src)
check("kpm copies identical", sha(kpm_mgr) == kpm_sha and sha(kpm_mask) == kpm_sha, kpm_sha)

legacy = read(MG / "java" / "com" / "qingcheng" / "mask" / "data" / "legacy" / "LegacyPatchRepository.kt")
m = re.search(r'KPM_SHA256\s*=\s*"([0-9a-f]{64})"', legacy)
check("LegacyPatchRepository.KPM_SHA256 matches kpm", bool(m) and m.group(1) == kpm_sha, m.group(1) if m else "missing")

# v1.0.51: the patch stage no longer copies qcapd; qcapd/resetprop are installed by
# KpmControlRepository.installBootPolicy() to the FP-derived kpimg paths.
qcapd_mgr = MG / "assets" / "patch" / "qcapd"
qcapd_mask = MASK / "tools" / "qcapd" / "qcapd"
qcapd_sha = sha(qcapd_mgr)
check("qcapd copies identical", sha(qcapd_mask) == qcapd_sha, qcapd_sha)
check("LegacyPatchRepository no longer copies qcapd", "patch/qcapd" not in legacy)
kpm_repo = read(MG / "java" / "com" / "qingcheng" / "mask" / "data" / "kpm" / "KpmControlRepository.kt")
check("installBootPolicy stages qcapd at /data/adb/qingcheng/qcapd",
      'cp -f ${shellQuote(qcapdWork.absolutePath)} /data/adb/qingcheng/qcapd' in kpm_repo)
check("installBootPolicy installs qcapd to /data/adb/apd", 'cp -f /data/adb/qingcheng/qcapd /data/adb/apd' in kpm_repo)
check("installBootPolicy breaks resetprop symlink first", 'rm -f /data/adb/ap/bin/resetprop' in kpm_repo)
check("installBootPolicy stops running apd before overwrite", 'kill \$(pidof apd)' in kpm_repo)
check("installBootPolicy installs resetprop to /data/adb/ap/bin/resetprop",
      'cp -f ${shellQuote(resetpropSrc.absolutePath)} /data/adb/ap/bin/resetprop' in kpm_repo)
check("diagnostics checks qcapd at /data/adb/apd", "elif cmp -s ${shellQuote(check.absolutePath)} /data/adb/apd" in kpm_repo)
check("installBootPolicy creates own_lifecycle marker", ": > /data/adb/qingcheng/own_lifecycle" in kpm_repo)
check("libresetprop.so bundled", (MG / "jniLibs" / "arm64-v8a" / "libresetprop.so").is_file())
# -A must come immediately after qc-hide.kpm -M (before any extra -M)
check("LegacyPatchRepository binds -A uids to qc-hide",
      'append(" -M qc-hide.kpm -T kpm -V pre-kernel-init")\n'
      '                if (uidCsv.isNotEmpty()) append(" -A ").append(shellQuote(uidCsv))\n'
      '                if (hasExtraKpm)' in legacy)
check("LegacyPatchRepository runs kptools from nativeLibraryDir (no /data/local/tmp)",
      'val kp = shellQuote(kptools.absolutePath)' in legacy and '/data/local/tmp/qingcheng_kptools' not in legacy)

# standalone build.ps1 pins (kpimg, kpimg.version, qc-hide.kpm, source pair, HideManager)
bps = read(MASK / "build.ps1")
check("build.ps1 pins qc-hide.kpm", ("'patch/qc-hide.kpm' = '%s'" % kpm_sha) in bps)
src_sha = sha(MASK / "kpm" / "qc-hide" / "qc_hide.c")
check("build.ps1 pins qc_hide.c source hash", ("'%s'" % src_sha) in bps, src_sha)
kpimg_mgr = MG / "assets" / "patch" / "kpimg"
kpimg_mask = MASK / "assets" / "patch" / "kpimg"
check("build.ps1 pins kpimg", ("'patch/kpimg' = '%s'" % sha(kpimg_mgr)) in bps)
check("kpimg copies identical", sha(kpimg_mask) == sha(kpimg_mgr))
hm = read(MASK / "src" / "com" / "qingcheng" / "mask" / "HideManager.java")
m = re.search(r'KPM_SHA256\s*=\s*"([0-9a-fA-F]{64})"', hm)
check("HideManager.KPM_SHA256 matches kpm", bool(m) and m.group(1).lower() == kpm_sha)

# --- 2. KPM metadata / string hygiene ---
data = kpm_src.read_bytes()
check("KPM is aarch64 ELF", data[:4] == b"\x7fELF" and struct.unpack_from("<H", data, 18)[0] == 183)
info = data.find(b"name=qc-hide")
check("KPM metadata name/version", info >= 0 and b"version=0.5.1" in data)
for bad in (b"qc_debug", b"debug on", b"debug off", b"debug=1", b"debug=", b"init event", b"qc-hide: ready"):
    check("KPM has no debug string %r" % bad.decode(), bad not in data)
for good in (b"set_avc", b"set_uname", b"mountconsist", b"maps=", b"unix=", b"pid=", b"avc=on(hook)", b"filename=", b"vf_", b"set_wl "):
    check("KPM exposes %r" % good.decode(), good in data)

# --- 3. libqcsud.so / kpimg ---
qcsud_built = MASK / "tools" / "qcsud" / "libqcsud.so"
qcsud_jni = MG / "jniLibs" / "arm64-v8a" / "libqcsud.so"
if qcsud_built.is_file():
    check("libqcsud.so jniLibs matches tools/qcsud build", sha(qcsud_jni) == sha(qcsud_built))
else:
    print("SKIP: tools/qcsud/libqcsud.so not built (optional)")
check("libqcsud.so imports umask", b"umask" in qcsud_jni.read_bytes())
# v1.0.51: FP-derived e00 kpimg redirects su to /data/adb/apd (not the old qingcheng path).
kpimg_bytes = kpimg_mgr.read_bytes()
check("kpimg is the FP e00 build with QingcheNG trusted manager",
      sha(kpimg_mgr) == "c7ea25cd5b2251af85abcb4dc3e28bc87c210387916bc829f6e7fe2dd4fea1c1", sha(kpimg_mgr))
check("kpimg trusts com.qingcheng.mask", b"com.qingcheng.mask" in kpimg_bytes)
check("kpimg no longer trusts me.yuki.folk", b"me.yuki.folk" not in kpimg_bytes)
check("kpimg trusted digest matches debug signing cert",
      bytes.fromhex("4d6e343179a5ca2fabd444e8d3479b9d1c4e2cc842226302a4901b92d2030f58") in kpimg_bytes)
check("kpimg redirects su to /data/adb/apd", b"/data/adb/apd" in kpimg_bytes)
check("kpimg no longer hardcodes /data/adb/qingcheng/qcapd", b"/data/adb/qingcheng/qcapd" not in kpimg_bytes)
wjxn = MG / "jniLibs" / "arm64-v8a" / "libwjxn.so"
check("libwjxn.so is the FP libkptools build", sha(wjxn) == "d6c5a439a4c22a653bd4aac515c1f2bbfdc1ce601a52fae526de7cf46d5661ff", sha(wjxn))
resetprop = MG / "jniLibs" / "arm64-v8a" / "libresetprop.so"
check("libresetprop.so is the FP resetprop PIE", sha(resetprop) == "ee641d918ca78657c3d0cfde996101aede8a78b07dbd9fdaff37ea0a7d7ff684", sha(resetprop))
qcapd_bytes = qcapd_mgr.read_bytes()
check("qcapd answers -V without interactive shell", b"qcapd (apd-compatible)" in qcapd_bytes and b"--version" in qcapd_bytes)
check("qcapd guards against self-exec at /data/adb/apd", b"/proc/self/exe" in qcapd_bytes)

# --- 4. optional APK check ---
if len(sys.argv) > 1:
    apk = Path(sys.argv[1])
    with zipfile.ZipFile(apk) as z:
        names = set(z.namelist())
        def zh(n):
            return hashlib.sha256(z.read(n)).hexdigest()
        check("APK assets/patch/qc-hide.kpm matches source", "assets/patch/qc-hide.kpm" in names and zh("assets/patch/qc-hide.kpm") == kpm_sha)
        check("APK assets/patch/qcapd matches source", "assets/patch/qcapd" in names and zh("assets/patch/qcapd") == qcapd_sha)
        check("APK assets/patch/kpimg matches source", "assets/patch/kpimg" in names and zh("assets/patch/kpimg") == sha(kpimg_mgr))
        if "lib/arm64-v8a/libqcsud.so" in names:
            check("APK libqcsud.so matches jniLibs", zh("lib/arm64-v8a/libqcsud.so") == sha(qcsud_jni))
        for boot in ("assets/boot/service.sh", "assets/boot/post-fs-data.sh", "assets/boot/hidebl.sh", "assets/boot/remove-policy.sh", "assets/boot/module.prop"):
            check("APK %s matches source" % boot, boot in names and zh(boot) == sha(MG / boot))

print()
if failures:
    print("FAILED %d check(s): %s" % (len(failures), ", ".join(failures)))
    sys.exit(1)
print("ALL RELEASE ARTIFACT CHECKS PASSED")
