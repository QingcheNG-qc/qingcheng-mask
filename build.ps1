#requires -version 5.1
<#
  Build "鍊惧煄" (com.qingcheng.mask) without Gradle:
    aapt2 -> javac -> d8 -> zipalign -> apksigner
  Reuses the toolchain and signing key from the sibling modtool project.
  Run:  .\build.ps1 [-Out qingcheng-mask-v1.0.26.apk]
#>
param(
    [string]$Out = 'qingcheng-mask-v1.0.26.apk'
)

# javac/keytool/apksigner legitimately write diagnostics to stderr; rely on exit codes.
$ErrorActionPreference = 'Continue'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$toolRoot = Join-Path (Split-Path -Parent $root) 'modtool'
$sdk = Join-Path $toolRoot 'sdk\android-sdk'
$jdk = Join-Path $toolRoot 'sdk\jdk17\jdk-17.0.21+9'
$bt = Join-Path $sdk 'build-tools\34.0.0'
$platformJar = Join-Path $sdk 'platforms\android-34\android.jar'
$obj = Join-Path $root 'obj'
$java = Join-Path $jdk 'bin\java.exe'
$javac = Join-Path $jdk 'bin\javac.exe'
$keytool = Join-Path $jdk 'bin\keytool.exe'

foreach ($p in @($java, $javac, $keytool, $bt, $platformJar)) {
    if (-not (Test-Path $p)) { throw "missing toolchain piece: $p (run modtool/sdk-setup.ps1 first)" }
}

if (Test-Path $obj) { Remove-Item $obj -Recurse -Force }
New-Item -ItemType Directory -Force -Path "$obj\gen", "$obj\classes", "$obj\dex" | Out-Null

# ---- source sanity guards -------------------------------------------------
$manifest = Get-Content "$root\AndroidManifest.xml" -Raw
if ($manifest -notmatch 'package="com\.qingcheng\.mask"') {
    throw 'AndroidManifest.xml package must be com.qingcheng.mask'
}
if ($manifest -notmatch 'android:versionCode="27"') {
    throw 'AndroidManifest.xml versionCode must be 27 for this release'
}
if ($manifest -notmatch 'android:versionName="1\.0\.26"') {
    throw 'AndroidManifest.xml versionName must be 1.0.26 for this release'
}
if ($Out -ne 'qingcheng-mask-v1.0.26.apk') {
    throw 'output APK name must be exactly qingcheng-mask-v1.0.26.apk for this release'
}
$updateSrc = Get-Content "$root\src\com\qingcheng\mask\UpdateManager.java" -Encoding UTF8 -Raw
if ($updateSrc -notmatch 'VERSION\s*=\s*"1\.0\.26"') {
    throw 'UpdateManager.VERSION must be 1.0.26'
}
$settingsSrc = Get-Content "$root\src\com\qingcheng\mask\SettingsPage.java" -Encoding UTF8 -Raw
if ($settingsSrc -notmatch 'versionCode 27') {
    throw 'SettingsPage about text must say versionCode 27'
}
$hideSrc = Get-Content "$root\src\com\qingcheng\mask\HideManager.java" -Encoding UTF8 -Raw
if ($hideSrc -notmatch 'ksu_modules_open' -or $hideSrc -notmatch '@@KSUMODULES') {
    throw 'HideManager must keep the KSU module-open preference and status readback'
}
if ($hideSrc -notmatch 'reconcileKsuModulesOpen' -or $hideSrc -notmatch 'ksuModulesGameGuard' -or $hideSrc -notmatch 'markKsuModulesPending') {
    throw 'HideManager must reconcile old umount_modules, guard games and track post-reboot state'
}
if ($settingsSrc -notmatch 'ksu_modules_open' -or $settingsSrc -notmatch 'umount_modules') {
    throw 'SettingsPage must expose the KSU module-open switch'
}
if ($settingsSrc -notmatch 'ksuModulesGameGuard\(\)' -or $settingsSrc -notmatch 'markKsuModulesPending\(a\)') {
    throw 'SettingsPage must guard game processes and persist only the newest module toggle'
}
$mainSrc = Get-Content "$root\src\com\qingcheng\mask\MainActivity.java" -Encoding UTF8 -Raw
if ($mainSrc -notmatch 'reconcileKsuModulesOpen') {
    throw 'MainActivity must reconcile the legacy forced umount_modules value once'
}
if (-not (Test-Path "$root\src\com\stellar\api\BinderContainer.java")) {
    throw 'missing com.stellar.api.BinderContainer for the Stellar binder protocol'
}

$srcAll = Get-ChildItem -Recurse -File "$root\src" -Filter *.java | ForEach-Object { Get-Content $_.FullName -Encoding UTF8 -Raw }
$srcText = $srcAll -join "`n"
if ($srcText -match 'package com\.qingcheng\.assistant') {
    throw 'old package com.qingcheng.assistant leaked into the new project'
}
if ($srcText -match '\bTODO\b|\bFIXME\b|throw new UnsupportedOperationException') {
    Write-Warning 'source contains TODO/FIXME/UnsupportedOperationException markers'
}

# Assets: notice plus the enhanced KernelPatch toolchain and KSU-Next LKM assets.
$assetRoot = Join-Path $root 'assets'
$assetFiles = @(Get-ChildItem $assetRoot -Recurse -File | ForEach-Object {
    $_.FullName.Substring($assetRoot.Length + 1).Replace('\', '/')
})
if ($assetFiles -notcontains 'notice.txt') {
    throw 'assets must contain notice.txt'
}
$requiredPatchAssets = @(
    'patch/kpimg',
    'patch/kpimg.version',
    'patch/qc-hide.kpm',
    'patch/qc_props.sh',
    'fonts/qc_cute.ttf',
    'fonts/OFL.txt',
    'fonts/qc_tsundere.ttf',
    'fonts/OFL-tsundere.txt',
    'patch/kernelsu/aarch64_android12-5.10_kernelsu.ko',
    'patch/kernelsu/aarch64_android13-5.10_kernelsu.ko',
    'patch/kernelsu/aarch64_android13-5.15_kernelsu.ko',
    'patch/kernelsu/aarch64_android14-5.15_kernelsu.ko',
    'patch/kernelsu/aarch64_android14-6.1_kernelsu.ko',
    'patch/kernelsu/aarch64_android15-6.6_kernelsu.ko',
    'patch/kernelsu/aarch64_android16-6.12_kernelsu.ko',
    'patch/kernelsu/aarch64_android17-6.18_kernelsu.ko'
)
foreach ($r in $requiredPatchAssets) {
    if ($assetFiles -notcontains $r) { throw "missing required patch asset: $r" }
}

$expectedAssetHashes = @{
    'notice.txt' = '4a81cca21e5f40ba53e05ca037b69c15ce7bea8e915e237d9de0f31d53fc44c6'
    'patch/boot_extract.sh' = 'e2d58f11af1d3820f97272621e675551662ac45cfb0f8074f5161da6e4bc95c7'
    'patch/boot_patch.sh' = '550d42fa54c3c426e93c2126f51ba222f3d512c390340547f7c558e896fe5b52'
    'patch/boot_unpatch.sh' = 'b4933e6cafb768290c64ba528c858c1fa2680ca3dffc96137e52bae61b5f74be'
    'patch/util_functions.sh' = 'ae21852953498bd4da0367281a78cb3598a4e6c5370a8f6e411c405ec411ba55'
    'patch/kpimg' = 'b3d6fc1db2e2b406a36877c90e8ee15306dab15ccf621b2ad72a7403d560a5d1'
    'patch/kpimg.version' = '6f526d896102934f3e682b8f1f8713a8544dc2427b723981bdafcf524ed877d6'
    'patch/qc-hide.kpm' = '7bfd7f6981483ddf5809cb11af9c7557caf6316cbd16e8e2b9d8b4884de02046'
    'patch/qc_props.sh' = '67f72af158bbef1493fb85e41f971ce0ab757a1b328461e1232cdb039644f843'
    'fonts/OFL.txt' = '538078469839b4a2e7ad22bef4ebe41681a4e53749bb2a072144024f1d6d703d'
    'fonts/qc_cute.ttf' = '812a6fc1fe54b6d73a419245c32dfeba8aa33104d5be90d1cf6af082007cb71d'
    'fonts/OFL-tsundere.txt' = 'd7bdb1cee215b689e23c2f95672a6084c790542170648267a55114103d756a08'
    'fonts/qc_tsundere.ttf' = '6d2546bb189c732a8ca29af9e22457b152387d158aa459e4ac2ce1e51788b7fb'
    'patch/kernelsu/aarch64_android12-5.10_kernelsu.ko' = 'bbc984b3a1be99dc21d2acc024bcb1eb2c1fb437fe70bc15e7d8364cd77ed397'
    'patch/kernelsu/aarch64_android13-5.10_kernelsu.ko' = '9177f08b610af064199d8df7add047132755baffc6189d0e52c40f57db5f7635'
    'patch/kernelsu/aarch64_android13-5.15_kernelsu.ko' = '0ca105224e6d5204fbe21ea4e065436d8fcb9b0eb6c74d262c4885a44160fb83'
    'patch/kernelsu/aarch64_android14-5.15_kernelsu.ko' = '4babd20c681679585dfca303c523583167906053b4d642955e6a83d66449da2a'
    'patch/kernelsu/aarch64_android14-6.1_kernelsu.ko' = 'f4a1531cf055f75e651bb734b45cecf231fdae4cd6a53e76b0e9b7571be2e7be'
    'patch/kernelsu/aarch64_android15-6.6_kernelsu.ko' = 'eade1bcf54a479fbe391c49ad653fb92ffb8f09ae6d47e1bfc5a4fb9a17a69ce'
    'patch/kernelsu/aarch64_android16-6.12_kernelsu.ko' = '025c7be570f8de111d690804f84f7e617f95c0ef04fd3970acf57d20888dcd12'
    'patch/kernelsu/aarch64_android17-6.18_kernelsu.ko' = '82866a29e1fe1a9156111c8aa6c5bada51a620ba72d7405acfe38ec933936a1f'
}
foreach ($rel in $expectedAssetHashes.Keys) {
    $p = Join-Path $assetRoot ($rel.Replace('/', '\'))
    $actual = (Get-FileHash -Algorithm SHA256 $p).Hash.ToLowerInvariant()
    if ($actual -ne $expectedAssetHashes[$rel]) { throw "asset hash mismatch: $rel" }
}
# Unknown files must not be silently bundled: every asset needs an explicit pinned hash.
$assetDiff = @(Compare-Object -ReferenceObject @($expectedAssetHashes.Keys | Sort-Object) `
    -DifferenceObject @($assetFiles | Sort-Object))
if ($assetDiff.Count -gt 0) {
    throw ('unexpected asset set: ' + (($assetDiff | ForEach-Object { $_.InputObject }) -join ', '))
}
$hideSrc = Get-Content "$root\src\com\qingcheng\mask\HideManager.java" -Encoding UTF8 -Raw
if ($hideSrc -notmatch '7bfd7f6981483ddf5809cb11af9c7557caf6316cbd16e8e2b9d8b4884de02046') {
    throw 'HideManager.KPM_SHA256 must match the pinned qc-hide.kpm asset hash'
}

# The shipped raw configs must use the same target domain as DetectCatalog.APPS.
$fuseRaw = Get-Content "$root\res\raw\fusehide_config.sh" -Encoding UTF8 -Raw
$hmaRaw = Get-Content "$root\res\raw\hma_config.json" -Encoding UTF8 -Raw
foreach ($raw in @(@('fusehide_config.sh', $fuseRaw), @('hma_config.json', $hmaRaw))) {
    if ($raw[1] -match 'com\.byxiaorun\.detector') {
        throw "$($raw[0]) still carries the retired byxiaorun detector"
    }
    if ($raw[1] -notmatch 'io\.github\.vvb2060\.keyattestation') {
        throw "$($raw[0]) is missing the Key Attestation target"
    }
}
if ($fuseRaw -notmatch 'QC_EXTRA_PKGS') {
    throw 'fusehide_config.sh must accept runtime-injected game/custom targets'
}
$ctlSrc = Get-Content "$root\tools\qckpmctl\qc_kpmctl.c" -Encoding UTF8 -Raw
if ($ctlSrc -notmatch 'detect_version' -or $ctlSrc -notmatch 'QC_KP_VERSION_FALLBACK') {
    throw 'qc_kpmctl.c must probe the KernelPatch wire version instead of pinning one release'
}
# Bind each native source revision to the exact binary shipped in this build. A changed source
# with an unchanged asset (or vice versa) must fail here, not silently ship a stale KPM/.so.
$hideSourceHash = (Get-FileHash -Algorithm SHA256 (Join-Path $root 'kpm\qc-hide\qc_hide.c')).Hash.ToLowerInvariant()
if ($hideSourceHash -ne '61f74367ecaec2c79ef8916926b55d05d5b9918f5c5e793a6c2d4fbf118996ab' -or
    $expectedAssetHashes['patch/qc-hide.kpm'] -ne
    '7bfd7f6981483ddf5809cb11af9c7557caf6316cbd16e8e2b9d8b4884de02046') {

    throw 'qc_hide.c source hash / qc-hide.kpm binary hash pair is stale; rebuild both together'
}
$ctlSourceHash = (Get-FileHash -Algorithm SHA256 (Join-Path $root 'tools\qckpmctl\qc_kpmctl.c')).Hash.ToLowerInvariant()
if ($ctlSourceHash -ne '4e3307e1f038c745de7c11134ca140ac48151a1702fd95baca7bc091fc9489b3') {
    throw 'qc_kpmctl.c source hash changed; rebuild libqckpmctl.so and update the pair'
}
$bgRel = 'res/drawable-nodpi/mask_page_bg.jpg'
$bgHash = 'ee7500e897387645160686b64f18f318b2073ccf2e0d82dd9d7106b45d3835a6'
$bgActual = (Get-FileHash -Algorithm SHA256 (Join-Path $root ($bgRel.Replace('/', '\')))).Hash.ToLowerInvariant()
if ($bgActual -ne $bgHash) { throw "asset hash mismatch: $bgRel" }

# Native patch tools must be bundled for arm64.
$kptools = Join-Path $root 'lib\arm64-v8a\libkptools.so'
if (-not (Test-Path $kptools)) { throw 'missing lib/arm64-v8a/libkptools.so' }
$ksud = Join-Path $root 'lib\arm64-v8a\libksud.so'
if (-not (Test-Path $ksud)) { throw 'missing lib/arm64-v8a/libksud.so' }
if ((Get-FileHash -Algorithm SHA256 $kptools).Hash.ToLowerInvariant() -ne
    '0c9b4c8af7a61b8821eedb4db7c62edd3d3001f618adc749c54712e6df29f788') {

    throw 'libkptools.so must be the enhanced KernelPatch 0.13.9 tool'
}
if ((Get-FileHash -Algorithm SHA256 $ksud).Hash.ToLowerInvariant() -ne
    '0c9b4c8af7a61b8821eedb4db7c62edd3d3001f618adc749c54712e6df29f788') {

    throw 'libksud.so must be the KernelSU-Next ksud with Qingcheng KMI modules and the Qingcheng manager activity'
}
$qckpmctl = Join-Path $root 'lib\arm64-v8a\libqckpmctl.so'
if (-not (Test-Path $qckpmctl)) { throw 'missing lib/arm64-v8a/libqckpmctl.so' }
if ((Get-FileHash -Algorithm SHA256 $qckpmctl).Hash.ToLowerInvariant() -ne
    '0c9b4c8af7a61b8821eedb4db7c62edd3d3001f618adc749c54712e6df29f788') {

    throw 'libqckpmctl.so must be the checked-in static PIE supercall client'
}
$expectedCert = 'fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2'
foreach ($f in (Get-ChildItem (Join-Path $assetRoot 'patch\kernelsu') -Filter *.ko)) {
    $bytes = [IO.File]::ReadAllBytes($f.FullName)
    $ascii = [Text.Encoding]::ASCII.GetString($bytes)
    if (-not $ascii.Contains($expectedCert)) {
        throw "kernelsu.ko does not trust the Qingcheng manager certificate: $($f.Name)"
    }
}

# Stage a clean assets tree for aapt2: only notice.txt. aapt2 on Windows writes
# nested asset paths with backslashes, which AssetManager cannot open at runtime.
# Patch assets are added manually below with forward-slash entry names.
$assetStage = Join-Path $obj 'assets_stage'
New-Item -ItemType Directory -Force -Path $assetStage | Out-Null
Copy-Item (Join-Path $assetRoot 'notice.txt') (Join-Path $assetStage 'notice.txt') -Force

# ---- resource compilation -------------------------------------------------
Write-Host '==> aapt2 compile'
& "$bt\aapt2.exe" compile --dir "$root\res" -o "$obj\res.zip"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '==> aapt2 link'
& "$bt\aapt2.exe" link `
    -o "$obj\base.apk" `
    -I $platformJar `
    -A "$assetStage" `
    --manifest "$root\AndroidManifest.xml" `
    -R "$obj\res.zip" `
    --java "$obj\gen" `
    --min-sdk-version 24 `
    --target-sdk-version 34 `
    --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

# ---- Java ----------------------------------------------------------------
Write-Host '==> javac'
$srcs = Get-ChildItem -Recurse -File "$root\src", "$obj\gen" -Filter *.java | ForEach-Object FullName
& $javac "-J-Duser.language=en" "-J-Duser.country=US" -encoding UTF-8 -source 8 -target 8 -nowarn `
    -bootclasspath $platformJar -classpath $platformJar `
    -d "$obj\classes" @srcs 2>&1 | ForEach-Object {
        if ($_ -notmatch 'bootstrap class path|source value 8|target value 8|deprecated') { Write-Host $_ }
    }
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host '==> d8'
$classes = Get-ChildItem -Recurse -File "$obj\classes" -Filter *.class | ForEach-Object FullName
# Windows CreateProcess has a 32K command-line limit; 258 class paths exceed it.
# D8 reads one argument per line from an @argfile.
$d8ArgFile = Join-Path $obj 'd8-args.txt'
$argLines = @('--release', '--min-api', '24', '--lib', $platformJar,
    '--output', (Join-Path $obj 'dex')) + $classes
[System.IO.File]::WriteAllLines($d8ArgFile, $argLines,
    (New-Object System.Text.UTF8Encoding($false)))
& $java -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 "@$d8ArgFile"
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

# ---- package / align ------------------------------------------------------
Write-Host '==> package classes*.dex into apk'
Copy-Item "$obj\base.apk" "$obj\unsigned.apk" -Force
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$obj\unsigned.apk", 'Update')
$dexFiles = Get-ChildItem -File "$obj\dex" -Filter 'classes*.dex' | Sort-Object Name
if ($dexFiles.Count -eq 0) { throw 'd8 produced no classes*.dex' }
foreach ($dex in $dexFiles) {
    $entry = $zip.CreateEntry($dex.Name, [System.IO.Compression.CompressionLevel]::Optimal)
    $s = $entry.Open()
    $bytes = [System.IO.File]::ReadAllBytes($dex.FullName)
    $s.Write($bytes, 0, $bytes.Length)
    $s.Dispose()
    Write-Host ("    + {0}" -f $dex.Name)
}
# Patch assets with explicit forward-slash names (AssetManager requires '/').
foreach ($rel in $assetFiles) {
    if ($rel -eq 'notice.txt') { continue }  # already added by aapt2
    $src = Join-Path $assetRoot ($rel.Replace('/', '\'))
    $entryName = 'assets/' + $rel
    $entry = $zip.CreateEntry($entryName, [System.IO.Compression.CompressionLevel]::Optimal)
    $s = $entry.Open()
    $bytes = [System.IO.File]::ReadAllBytes($src)
    $s.Write($bytes, 0, $bytes.Length)
    $s.Dispose()
    Write-Host ("    + {0}" -f $entryName)
}

# Native toolchain: store uncompressed so Android can execute it in-place.
$nativeTools = @(
    [pscustomobject]@{ Src = $kptools; Name = 'lib/arm64-v8a/libkptools.so' },
    [pscustomobject]@{ Src = $ksud; Name = 'lib/arm64-v8a/libksud.so' },
    [pscustomobject]@{ Src = $qckpmctl; Name = 'lib/arm64-v8a/libqckpmctl.so' }
)
foreach ($tool in $nativeTools) {
    $entry = $zip.CreateEntry($tool.Name, [System.IO.Compression.CompressionLevel]::NoCompression)
    $s = $entry.Open()
    $bytes = [System.IO.File]::ReadAllBytes($tool.Src)
    $s.Write($bytes, 0, $bytes.Length)
    $s.Dispose()
    Write-Host ("    + {0}" -f $tool.Name)
}
# ZipEntry timestamps are part of the signed bytes. Normalize every entry (including aapt2's)
# to the ZIP epoch so repeated builds from identical inputs produce the same APK hash.
$zipTime = New-Object DateTime 1980, 1, 1, 0, 0, 0, ([DateTimeKind]::Utc)
foreach ($entry in $zip.Entries) { $entry.LastWriteTime = $zipTime }
$zip.Dispose()

Write-Host '==> zipalign'
& "$bt\zipalign.exe" -f -p 4 "$obj\unsigned.apk" "$obj\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

# ---- signing --------------------------------------------------------------
if (-not (Test-Path "$root\keystore.jks")) {
    throw 'keystore.jks is missing; refusing to generate a new key because the certificate must stay unchanged'
}
# The pinned keystore is reproducible; allow CI/local overrides instead of hard-coding secrets.
$storePass = $env:QC_KEYSTORE_PASS
if ([string]::IsNullOrEmpty($storePass)) { $storePass = 'android' }
$keyPass = $env:QC_KEY_PASS
if ([string]::IsNullOrEmpty($keyPass)) { $keyPass = $storePass }
$keyInfo = & $keytool -list -keystore "$root\keystore.jks" -storepass $storePass 2>&1 | Out-String
if ($keyInfo -notmatch 'modtool') { throw 'keystore alias modtool is missing' }
if ($keyInfo -notmatch 'FA:2F:94:DA:F2:24:3E:43:5D:97:34:31:1F:45:4B:59:46:1E:B7:0A:72:0A:C0:F1:43:03:C8:70:5C:FA:82:D2') {
    throw 'keystore certificate changed unexpectedly'
}

Write-Host '==> apksigner (V1 + V2 only; V3 breaks KernelSU manager verification)'
$final = Join-Path $root $Out
Remove-Item -LiteralPath $final -Force -ErrorAction SilentlyContinue
& $java -jar "$bt\lib\apksigner.jar" sign `
    --ks "$root\keystore.jks" --ks-pass "pass:$storePass" --key-pass "pass:$keyPass" `
    --ks-key-alias modtool `
    --min-sdk-version 24 `
    --v1-signing-enabled true `
    --v2-signing-enabled true `
    --v3-signing-enabled false `
    --v4-signing-enabled false `
    --out $final "$obj\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

# KernelSU (including KSU-Next v3.4.2) verifies the manager by walking the APK signing block
# and rejects ANY pair id other than V2 (0x7109871a) and verity padding (0x42726577).
# A V3 pair (0xf05368c0) makes isManager() fail, so the kernel never crowns Qingcheng and
# DF/GhostLock late-load can never hand Root to this app. Check the actual pair ids here.
function Get-SigningBlockIds([string]$apk) {
    $bytes = [IO.File]::ReadAllBytes($apk)
    $len = $bytes.Length
    $eocd = -1
    for ($i = $len - 22; $i -ge [Math]::Max(0, $len - 65557); $i--) {
        if ($bytes[$i] -eq 0x50 -and $bytes[$i + 1] -eq 0x4b -and
            $bytes[$i + 2] -eq 0x05 -and $bytes[$i + 3] -eq 0x06) { $eocd = $i; break }
    }
    if ($eocd -lt 0) { throw 'APK EOCD not found' }
    $cdOffset = [BitConverter]::ToUInt32($bytes, $eocd + 16)
    $blockSize = [BitConverter]::ToUInt64($bytes, [int]($cdOffset - 24))
    $magic = [Text.Encoding]::ASCII.GetString($bytes, [int]($cdOffset - 16), 16)
    if ($magic -ne 'APK Sig Block 42') { throw 'APK signing block magic not found' }
    $pos = [int]($cdOffset - $blockSize)
    $end = [int]($cdOffset - 24)
    $ids = @()
    while ($pos -lt $end) {
        $pairSize = [BitConverter]::ToUInt64($bytes, $pos)
        if ($pairSize -lt 4) { throw 'malformed APK signing block pair' }
        $pos += 8
        $id = [BitConverter]::ToUInt32($bytes, $pos)
        $ids += ('0x{0:X8}' -f $id)
        $pos += [int]$pairSize
    }
    return $ids
}
$pairIds = Get-SigningBlockIds $final
Write-Host ('signing block pairs: ' + ($pairIds -join ', '))
foreach ($id in $pairIds) {
    if ($id -ne '0x7109871A' -and $id -ne '0x42726577') {
        throw "APK signing block contains KSU-incompatible pair $id; V3 must stay disabled"
    }
}
if (@($pairIds | Where-Object { $_ -eq '0x7109871A' }).Count -ne 1) {
    throw 'APK must contain exactly one V2 signing block for KSU manager verification'
}

# minSdk 23 makes apksigner report every applicable scheme: prove V1/V2 and assert V3 absent.
$certs = & $java -jar "$bt\lib\apksigner.jar" verify --verbose --print-certs --min-sdk-version 23 $final 2>&1
$verifyExit = $LASTEXITCODE
$certs | Select-String -Pattern 'Verified using|SHA-256 digest' | ForEach-Object { Write-Host $_.Line.Trim() }
if ($verifyExit -ne 0) { throw 'apksigner verify failed' }
$certText = $certs | Out-String
foreach ($scheme in @('v1', 'v2')) {
    if ($certText -notmatch ("Verified using $scheme scheme .*: true")) {
        throw "apksigner did not verify signing scheme $scheme"
    }
}
if ($certText -match 'Verified using v3 scheme .*: true') {
    throw 'V3 signature must stay disabled: KernelSU rejects a manager APK with a V3 block'
}
if ($certText -notmatch $expectedCert) { throw 'signing certificate changed unexpectedly' }

# The published Release body must carry this exact digest. Rebuilding with changed sources must
# update this guard, README.md, DELIVERY.md and the Release body together before publishing.
$expectedApkHash = '1d55e6992b2cb4b2732f2bdcdec458df2d108a1e98ce5923d71043a1692c1b50'
$actualApkHash = (Get-FileHash -Algorithm SHA256 $final).Hash.ToLowerInvariant()
if ($actualApkHash -ne $expectedApkHash) {
    throw "APK SHA-256 changed ($actualApkHash); update build guard, docs and Release body together"
}

Write-Host ''
Write-Host ("DONE  ->  {0}  ({1:N1} KB)" -f $final, ((Get-Item $final).Length / 1KB))
