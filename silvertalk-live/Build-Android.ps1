param([string]$AndroidSdk = $env:ANDROID_HOME, [switch]$Guardian, [switch]$PublicBuild)

$ErrorActionPreference = 'Stop'
if (!$AndroidSdk) { $AndroidSdk = $env:ANDROID_SDK_ROOT }
if (!$AndroidSdk) { throw 'Set ANDROID_HOME to the Android SDK directory.' }
$shared = (Resolve-Path (Join-Path $PSScriptRoot '../devkit-controller/android')).Path
$platform = Join-Path $AndroidSdk 'platforms/android-36/android.jar'
$tools = Join-Path $AndroidSdk 'build-tools/35.0.0'
$app = $PSScriptRoot
$name = 'SilverTalk-Live'
$deps = @()
if ($Guardian) {
    $app = (Resolve-Path (Join-Path $PSScriptRoot '../silvertalk-guardian')).Path
    $name = 'SilverTalk-Guardian'
    $qrDir = Join-Path $PSScriptRoot '../.tools/guardian-libs'
    New-Item -ItemType Directory -Force -Path $qrDir | Out-Null
    $qrJar = Join-Path (Resolve-Path $qrDir).Path 'zxing-core-3.5.3.jar'
    if (!(Test-Path -LiteralPath $qrJar)) {
        Invoke-WebRequest 'https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar' -OutFile $qrJar
    }
    if ((Get-FileHash -LiteralPath $qrJar -Algorithm SHA256).Hash -ne
        '8D8064C1636FDAEF7189DD9055C7D59950A8940A12F2293956446EC3C109FD82') {
        throw 'ZXing library checksum mismatch'
    }
    $deps = @($qrJar)
} else {
    $deps = & (Join-Path $PSScriptRoot 'Get-LiveLibraries.ps1')
}
$classpath = (@($platform) + $deps) -join [IO.Path]::PathSeparator
$sources = @(Get-ChildItem -LiteralPath (Join-Path $app 'src') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
if ($Guardian) {
    $sources += Join-Path $PSScriptRoot 'src/kr/silvertalk/devkit/LiveKey.java'
    $sources += Join-Path $PSScriptRoot 'src/kr/silvertalk/devkit/RemoteWire.java'
    $sources += Join-Path $PSScriptRoot 'src/kr/silvertalk/devkit/SearchPriority.java'
}
if (!$Guardian) {
    $sources += @(Get-ChildItem -LiteralPath (Join-Path $shared 'src/com/hoho') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
    foreach ($type in @('ControllerLink', 'VoiceService', 'Esp32Rom', 'OtaUpdate',
        'AppSequence', 'CallState', 'PttState', 'CallOrientation', 'VoiceLabels', 'UiLane',
        'ResilientLoop', 'SesameControlService', 'WakeActivity', 'NativeVoiceBridge', 'CalendarVoice', 'ReleaseVersion')) {
        $sources += Join-Path $shared "src/com/gdpp/mayacontroller/${type}.java"
    }
    $sources += Join-Path $shared 'src/androidx/annotation/IntDef.java'
}
$build = Join-Path $PSScriptRoot 'build'
$stage = Join-Path ([IO.Path]::GetTempPath()) ('silvertalk-live-' + [guid]::NewGuid())
New-Item -ItemType Directory -Force -Path $build, $stage | Out-Null

try {
    New-Item -ItemType Directory -Path (Join-Path $stage 'classes'), (Join-Path $stage 'assets') | Out-Null
    $profile = @{host=''; sha256=''; port=443}
    $profilePath = Join-Path $PSScriptRoot '../.tools/nas-profile.json'
    if (!$PublicBuild -and (Test-Path -LiteralPath $profilePath)) {
        $profile = Get-Content -LiteralPath $profilePath -Raw | ConvertFrom-Json
        if ($profile.host -notmatch '^[A-Za-z0-9.-]+$' -or $profile.sha256 -notmatch '^[A-Fa-f0-9]{64}$' -or
            $profile.port -isnot [long] -or $profile.port -lt 1 -or $profile.port -gt 65535) {
            throw 'Invalid local NAS profile'
        }
    }
    $profileJava = Join-Path $stage 'RemoteNasProfile.java'
    @"
package kr.silvertalk.devkit;
final class RemoteNasProfile {
  static final String HOST = "$($profile.host)";
  static final String SHA256 = "$($profile.sha256)";
  static final int PORT = $($profile.port);
}
"@ | Set-Content -LiteralPath $profileJava -Encoding utf8NoBOM
    $sources += $profileJava
    Copy-Item -LiteralPath $platform, (Join-Path $app 'AndroidManifest.xml'), (Join-Path $app 'res') -Recurse -Destination $stage
    if ($Guardian) {
        Copy-Item -LiteralPath (Join-Path $app 'ZXING-LICENSE.txt') -Destination (Join-Path $stage 'assets')
    } else {
        $xml = Join-Path $stage 'res/xml'
        New-Item -ItemType Directory -Force -Path $xml | Out-Null
        Copy-Item -LiteralPath (Join-Path $shared 'res/xml/usb_board_filter.xml') -Destination $xml
        Copy-Item -LiteralPath (Join-Path $shared 'USB-SERIAL-LICENSE.txt') -Destination (Join-Path $stage 'assets')
        foreach ($notice in @('LIVE-LIBRARIES-NOTICE.txt', 'LIVE-LIBRARIES-LICENSE.txt')) {
            Copy-Item -LiteralPath (Join-Path $PSScriptRoot $notice) -Destination (Join-Path $stage 'assets')
        }
    }
    Push-Location -LiteralPath $stage
    try {
        javac -encoding UTF-8 --release 8 -cp $classpath -d classes @sources
        if ($LASTEXITCODE) { throw 'Java compilation failed' }
        jar cf app.jar -C classes .
        if ($LASTEXITCODE) { throw 'Class archive creation failed' }
        java -cp (Join-Path $tools 'lib/d8.jar') com.android.tools.r8.D8 --lib android.jar --min-api 26 --output . app.jar @deps
        if ($LASTEXITCODE) { throw 'DEX compilation failed' }
        & (Join-Path $tools 'aapt.exe') package -f -M AndroidManifest.xml -I android.jar -S res -A assets -F unsigned.apk
        if ($LASTEXITCODE) { throw 'APK package creation failed' }
        $dex = @(Get-ChildItem -Filter 'classes*.dex' -File | Select-Object -ExpandProperty Name)
        & (Join-Path $tools 'aapt.exe') add unsigned.apk @dex
        if ($LASTEXITCODE) { throw 'APK package assembly failed' }
        & (Join-Path $tools 'zipalign.exe') -f 4 unsigned.apk aligned.apk
        if ($LASTEXITCODE) { throw 'APK alignment failed' }
    } finally {
        Pop-Location
    }
    $apk = Join-Path $build "$name-unsigned.apk"
    Move-Item -LiteralPath (Join-Path $stage 'aligned.apk') -Destination $apk -Force
    Write-Output $apk
} finally {
    $resolved = Get-Item -LiteralPath $stage -Force
    if ($resolved.FullName -eq $stage -and !($resolved.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        Remove-Item -LiteralPath $resolved.FullName -Recurse -Force
    }
}
