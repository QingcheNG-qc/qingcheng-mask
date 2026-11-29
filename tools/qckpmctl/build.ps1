#requires -version 5.1
<#
  Build a libc-free static PIE supercall client for KernelPatch KPM CTL0.
  Output is installed as lib/arm64-v8a/libqckpmctl.so so the existing Android
  native-library extraction path can chmod +x and execute it from root shells.
#>
param(
    [string]$Clang = 'C:\Program Files\LLVM\bin\clang.exe',
    [string]$Out = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) 'lib\arm64-v8a\libqckpmctl.so')
)
$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Clang)) { throw "clang not found: $Clang" }

$src = Join-Path $PSScriptRoot 'qc_kpmctl.c'
$obj = Join-Path $PSScriptRoot 'qc_kpmctl.o'
Remove-Item -LiteralPath $obj, $Out -Force -ErrorAction SilentlyContinue

Write-Host '==> clang aarch64 static PIE (no libc / no NDK sysroot)'
& $Clang -target aarch64-linux-android -fuse-ld=lld -nostdlib -nostdinc `
    -ffreestanding -fno-stack-protector -fno-asynchronous-unwind-tables `
    -O2 -Wall -Wextra '-Wl,-e,_start' '-Wl,-z,noexecstack' -static-pie `
    $src -o $Out
if ($LASTEXITCODE -ne 0) { throw "clang failed (exit=$LASTEXITCODE)" }

$f = Get-Item $Out
Write-Host ("DONE -> {0} ({1} bytes)" -f $f.FullName, $f.Length)
Write-Host ('SHA-256: {0}' -f (Get-FileHash -Algorithm SHA256 $Out).Hash.ToLowerInvariant())
