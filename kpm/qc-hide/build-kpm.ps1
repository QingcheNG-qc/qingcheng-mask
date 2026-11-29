#requires -version 5.1
<#
  Build qc-hide.kpm with clang --target aarch64-none-elf (no GNU make needed).
  KernelPatch headers are read from $KpDir (default: temp clone).
  Run:  .\build-kpm.ps1
#>
param(
    [string]$KpDir = 'C:\Users\ZZY\AppData\Local\Temp\opencode\KernelPatch\kernel',
    [string]$Clang = ''
)
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path

if ([string]::IsNullOrEmpty($Clang)) {
    $cmd = Get-Command clang.exe -ErrorAction SilentlyContinue
    if ($cmd) { $Clang = $cmd.Source }
    elseif (Test-Path 'C:\Program Files\LLVM\bin\clang.exe') { $Clang = 'C:\Program Files\LLVM\bin\clang.exe' }
    else { throw 'clang.exe not found; install LLVM (winget install LLVM.LLVM)' }
}
if (-not (Test-Path $KpDir)) { throw "KernelPatch kernel dir missing: $KpDir" }

# Matches KernelPatch kpms/demo-syscallhook/Makefile include layout.
$incDirs = @('.', 'include', 'patch/include', 'linux/include',
             'linux/arch/arm64/include', 'linux/tools/arch/arm64/include')
$incArgs = @()
foreach ($d in $incDirs) { $incArgs += @('-I', (Join-Path $KpDir $d)) }

$obj = Join-Path $here 'qc_hide.o'
$out = Join-Path $here 'qc-hide.kpm'
Remove-Item -LiteralPath $obj, $out -Force -ErrorAction SilentlyContinue

Write-Host '==> clang compile (aarch64-none-elf, bare metal)'
& $Clang -target aarch64-none-elf -nostdlib -ffreestanding `
    -fno-stack-protector -fno-asynchronous-unwind-tables `
    -O2 -Wall -Wextra @incArgs -c (Join-Path $here 'qc_hide.c') -o $obj
if ($LASTEXITCODE -ne 0) { throw "clang compile failed (exit=$LASTEXITCODE)" }

Write-Host '==> relocatable link (-r)'
& $Clang -target aarch64-none-elf -fuse-ld=lld -nostdlib -r -o $out $obj
if ($LASTEXITCODE -ne 0) { throw "clang -r link failed (exit=$LASTEXITCODE)" }

$f = Get-Item $out
Write-Host ('DONE -> {0} ({1} bytes)' -f $f.FullName, $f.Length)
Write-Host ('SHA-256: {0}' -f (Get-FileHash -Algorithm SHA256 $out).Hash.ToLowerInvariant())
