param(
    [string]$Ndk = 'C:\Users\ZZY\Documents\deepseek-harness\default-workspace\modtool\sdk\android-sdk\ndk\29.0.14206865',
    [string]$Out = (Join-Path $PSScriptRoot 'libqcsud.so'),
    [switch]$Install
)
# Build qcsud (KernelPatch user_deprecated kpatch, su-only usage) for arm64-v8a.
# Toolchain: NDK r29 clang, target aarch64-linux-android24, -O2 (same as qcapd).
$ErrorActionPreference = 'Stop'
$clang = Join-Path $Ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'
if (-not (Test-Path $clang)) { throw "clang not found: $clang" }
$root = $PSScriptRoot
$cargs = @(
    '--target=aarch64-linux-android24', '-O2', '-DANDROID', '-std=c11',
    '-include', 'qc_build_config.h',
    '-I', (Join-Path $root 'include'),
    '-I', (Join-Path $root 'kernel\patch\include'),
    '-I', (Join-Path $root 'user_deprecated'),
    (Join-Path $root 'user_deprecated\main.c'),
    (Join-Path $root 'user_deprecated\su.c'),
    (Join-Path $root 'user_deprecated\kpatch.c'),
    (Join-Path $root 'user_deprecated\kpm.c'),
    (Join-Path $root 'user_deprecated\android\android_user.c'),
    (Join-Path $root 'user_deprecated\android\sumgr.c'),
    '-o', $Out
)
& $clang @cargs
if ($LASTEXITCODE -ne 0) { throw "build failed: $LASTEXITCODE" }
$h = (Get-FileHash $Out -Algorithm SHA256).Hash.ToLower()
"OUT=$Out SIZE=$((Get-Item $Out).Length) SHA256=$h"
if ($Install) {
    $dst = 'C:\Users\ZZY\Documents\deepseek-harness\default-workspace\qc-resukisu\manager\app\src\main\jniLibs\arm64-v8a\libqcsud.so'
    Copy-Item $Out $dst -Force
    "INSTALLED=$dst"
}
