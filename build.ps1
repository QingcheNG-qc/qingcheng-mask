#requires -version 5.1
<#
  Build "倾城" (com.qingcheng.mask) without Gradle:
    aapt2 -> javac -> d8 -> zipalign -> apksigner
  Reuses the toolchain and signing key from the sibling modtool project.
  Run:  .\build.ps1 [-Out qingcheng-mask-v1.0.6.apk]
#>
param(
    [string]$Out = 'qingcheng-mask-v1.0.6.apk'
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
if ($manifest -notmatch 'android:versionCode="7"') {
    throw 'AndroidManifest.xml versionCode must be 7 for this release'
}
if ($manifest -notmatch 'android:versionName="1\.0\.6"') {
    throw 'AndroidManifest.xml versionName must be 1.0.6 for this release'
}
if ($Out -notmatch '1\.0\.6') {
    throw 'output APK name must contain the release version 1.0.6'
}
$updateSrc = Get-Content "$root\src\com\qingcheng\mask\UpdateManager.java" -Raw
if ($updateSrc -notmatch 'VERSION\s*=\s*"1\.0\.6"') {
    throw 'UpdateManager.VERSION must be 1.0.6'
}
if (-not (Test-Path "$root\src\com\stellar\api\BinderContainer.java")) {
    throw 'missing com.stellar.api.BinderContainer for the Stellar binder protocol'
}

$srcAll = Get-ChildItem -Recurse -File "$root\src" -Filter *.java | ForEach-Object { Get-Content $_.FullName -Raw }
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
    'patch/kpimg' = '7a7aa4b930d1a9d684cbb426a3999f75cb2e2cead26673dcbbc5f70871f01141'
    'patch/kernelsu/aarch64_android12-5.10_kernelsu.ko' = '9978f9f6b791d9cae8ccab204b4084bb5f5cda5e7641c01809429a93f046a970'
    'patch/kernelsu/aarch64_android13-5.10_kernelsu.ko' = 'e29592cb7196869662df503b116e4efc48c92b0cdf8cb0dfe21e0567e59254c1'
    'patch/kernelsu/aarch64_android13-5.15_kernelsu.ko' = 'd58d71d00e1ff49998a9c6d690fa2d8aa9567959ecff399a1b9ccc20199e68f0'
    'patch/kernelsu/aarch64_android14-5.15_kernelsu.ko' = 'fac9464f54ebca4d1d7fd1ee3a4b8744bcb1965759dc1d7b68346ae9c85c9dd2'
    'patch/kernelsu/aarch64_android14-6.1_kernelsu.ko' = '961d2ef0e135a71d2620f10ebdc6932ff5b43069c5cf7da595fba5ab666c4b72'
    'patch/kernelsu/aarch64_android15-6.6_kernelsu.ko' = '8d610b3070d4aa6fb116008c2e2caf4e3972aa73744d9106dc257a50e9bda66d'
    'patch/kernelsu/aarch64_android16-6.12_kernelsu.ko' = '67c5d9e9026c52ff4c9b2e681aa81d1884160282ecef71bfa72f53e7a8c211e7'
    'patch/kernelsu/aarch64_android17-6.18_kernelsu.ko' = '71931508be33ae4a0c24e5d727299835bea5add595020adf8e19b87fd223f593'
}
foreach ($rel in $expectedAssetHashes.Keys) {
    $p = Join-Path $assetRoot ($rel.Replace('/', '\'))
    $actual = (Get-FileHash -Algorithm SHA256 $p).Hash.ToLowerInvariant()
    if ($actual -ne $expectedAssetHashes[$rel]) { throw "asset hash mismatch: $rel" }
}

# Native patch tools must be bundled for arm64.
$kptools = Join-Path $root 'lib\arm64-v8a\libkptools.so'
if (-not (Test-Path $kptools)) { throw 'missing lib/arm64-v8a/libkptools.so' }
$ksud = Join-Path $root 'lib\arm64-v8a\libksud.so'
if (-not (Test-Path $ksud)) { throw 'missing lib/arm64-v8a/libksud.so' }
if ((Get-FileHash -Algorithm SHA256 $kptools).Hash.ToLowerInvariant() -ne
    'ea06a9a46dc1f210c71a61a9f07556fa9b739c327847c7ab16ccbb46fdb7631c') {
    throw 'libkptools.so must be the enhanced KernelPatch 0.13.9 tool'
}
if ((Get-FileHash -Algorithm SHA256 $ksud).Hash.ToLowerInvariant() -ne
    '2771a2ae989b522b5d70f3288ad5a2f379488962d09c1fe11e13a745eba89362') {
    throw 'libksud.so must be KernelSU-Next v3.4.2 ksud-aarch64-linux-android'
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
    [pscustomobject]@{ Src = $ksud; Name = 'lib/arm64-v8a/libksud.so' }
)
foreach ($tool in $nativeTools) {
    $entry = $zip.CreateEntry($tool.Name, [System.IO.Compression.CompressionLevel]::NoCompression)
    $s = $entry.Open()
    $bytes = [System.IO.File]::ReadAllBytes($tool.Src)
    $s.Write($bytes, 0, $bytes.Length)
    $s.Dispose()
    Write-Host ("    + {0}" -f $tool.Name)
}
$zip.Dispose()

Write-Host '==> zipalign'
& "$bt\zipalign.exe" -f -p 4 "$obj\unsigned.apk" "$obj\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

# ---- signing --------------------------------------------------------------
if (-not (Test-Path "$root\keystore.jks")) {
    throw 'keystore.jks is missing; refusing to generate a new key because the certificate must stay unchanged'
}
$expectedCert = 'fa2f94daf2243e435d9734311f454b59461eb70a720ac0f14303c8705cfa82d2'
$keyInfo = & $keytool -list -keystore "$root\keystore.jks" -storepass android 2>&1 | Out-String
if ($keyInfo -notmatch 'modtool') { throw 'keystore alias modtool is missing' }
if ($keyInfo -notmatch 'FA:2F:94:DA:F2:24:3E:43:5D:97:34:31:1F:45:4B:59:46:1E:B7:0A:72:0A:C0:F1:43:03:C8:70:5C:FA:82:D2') {
    throw 'keystore certificate changed unexpectedly'
}

Write-Host '==> apksigner (V1 + V2 + V3)'
$final = Join-Path $root $Out
Remove-Item -LiteralPath $final -Force -ErrorAction SilentlyContinue
& $java -jar "$bt\lib\apksigner.jar" sign `
    --ks "$root\keystore.jks" --ks-pass pass:android --key-pass pass:android `
    --ks-key-alias modtool `
    --min-sdk-version 24 `
    --v1-signing-enabled true `
    --v2-signing-enabled true `
    --v3-signing-enabled true `
    --v4-signing-enabled false `
    --out $final "$obj\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

# minSdk 23 is deliberate: with 24 apksigner only reports the schemes applicable to 24 and
# v1 would read as false. We want all three schemes proven here.
$certs = & $java -jar "$bt\lib\apksigner.jar" verify --verbose --print-certs --min-sdk-version 23 $final 2>&1
$verifyExit = $LASTEXITCODE
$certs | Select-String -Pattern 'Verified using|SHA-256 digest' | ForEach-Object { Write-Host $_.Line.Trim() }
if ($verifyExit -ne 0) { throw 'apksigner verify failed' }
$certText = $certs | Out-String
foreach ($scheme in @('v1', 'v2', 'v3')) {
    if ($certText -notmatch ("Verified using $scheme scheme .*: true")) {
        throw "apksigner did not verify signing scheme $scheme"
    }
}
if ($certText -notmatch $expectedCert) { throw 'signing certificate changed unexpectedly' }

Write-Host ''
Write-Host ("DONE  ->  {0}  ({1:N1} KB)" -f $final, ((Get-Item $final).Length / 1KB))
