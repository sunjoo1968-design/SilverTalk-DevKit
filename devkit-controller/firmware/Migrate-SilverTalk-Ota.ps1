#Requires -Version 7.2
param(
    [Parameter(Mandatory)][ValidatePattern('^COM[0-9]+$')][string]$Port,
    [string]$Python = 'py',
    [string]$BackupDirectory = (Get-Location).Path,
    [string]$ExistingBackup
)

$ErrorActionPreference = 'Stop'
$firmwareVersion = '2.1.2'
$images = [ordered]@{
    '0x1000'   = 'bootloader.bin'
    '0x8000'   = 'partition-table.bin'
    '0x10000'  = "SilverTalk-DevKit-$firmwareVersion.bin"
    '0x3F0000' = 'ota-data.bin'
}

$checks = @{}
foreach ($line in Get-Content -LiteralPath (Join-Path $PSScriptRoot 'SHA256.txt')) {
    if ($line -notmatch '^([0-9a-fA-F]{64})  ([A-Za-z0-9._-]+)$') { throw 'Invalid SHA256.txt.' }
    $checks[$Matches[2]] = $Matches[1]
}
foreach ($name in $images.Values) {
    $actual = (Get-FileHash -LiteralPath (Join-Path $PSScriptRoot $name) -Algorithm SHA256).Hash
    if ($checks[$name] -ne $actual) { throw "Image check failed: $name" }
}

$serial = @('-m','esptool','--chip','esp32','--port',$Port,'--baud','460800','--after','no_reset')
function Invoke-EspTool([string[]]$Arguments) {
    & $Python @serial @Arguments
    if ($LASTEXITCODE -ne 0) { throw "esptool $($Arguments[0]) failed with exit code $LASTEXITCODE." }
}

$identify = @(Invoke-EspTool @('flash_id'))
$identify | Write-Output
if (-not ($identify -match 'Detected flash size: 4MB')) { throw 'Expected an ESP32 with 4 MB flash.' }
$destination = (Resolve-Path -LiteralPath $BackupDirectory).Path
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backup = if ($ExistingBackup) { (Resolve-Path -LiteralPath $ExistingBackup).Path } else { Join-Path $destination "$Port-before-ota-$stamp.bin" }
$nvsRead = Join-Path $destination "$Port-nvs-after-ota-$stamp.bin"
if ((-not $ExistingBackup -and (Test-Path -LiteralPath $backup)) -or (Test-Path -LiteralPath $nvsRead)) { throw 'An output file already exists.' }
if (-not $ExistingBackup) { Invoke-EspTool @('read_flash','0x0','0x400000',$backup) }
$old = [IO.File]::ReadAllBytes($backup)
if ($old.Length -ne 0x400000) { throw 'Incomplete 4 MB backup.' }
$partitionDigest = [Convert]::ToHexString([Security.Cryptography.MD5]::HashData([byte[]]$old[0x8000..0x8bff]))
if ($partitionDigest -ne '5d61d196adc3dba01928f264eb169be7') {
    throw 'Original SilverTalk factory partition table did not match. No write performed.'
}
if ($ExistingBackup) {
    $probe = Join-Path $destination "$Port-before-ota-verify-$stamp.bin"
    if (Test-Path -LiteralPath $probe) { throw 'The backup verification path already exists.' }
    Invoke-EspTool @('read_flash','0x8000','0x7000',$probe)
    $present = [IO.File]::ReadAllBytes($probe)
    if ($present.Length -ne 0x7000) { throw 'Incomplete partition and NVS readback.' }
    for ($i = 0; $i -lt $present.Length; $i++) {
        if ($present[$i] -ne $old[0x8000 + $i]) { throw 'Existing backup differs from the board.' }
    }
}

$pairs = @()
foreach ($address in $images.Keys) { $pairs += @($address,(Join-Path $PSScriptRoot $images[$address])) }
Invoke-EspTool (@('write_flash','--flash_mode','dio','--flash_freq','40m','--flash_size','4MB') + $pairs)
Invoke-EspTool (@('verify_flash','--flash_mode','dio','--flash_freq','40m','--flash_size','4MB') + $pairs)
Invoke-EspTool @('read_flash','0x9000','0x6000',$nvsRead)
$readback = [IO.File]::ReadAllBytes($nvsRead)
if ($readback.Length -ne 0x6000) { throw 'Incomplete NVS readback.' }
for ($i = 0; $i -lt $readback.Length; $i++) {
    if ($readback[$i] -ne $old[0x9000 + $i]) { throw 'NVS readback changed.' }
}
"NVS matched byte for byte. Backup: $backup"
$env:SILVERTALK_OTA_SERIAL_PORT = $Port
$env:SILVERTALK_OTA_EXPECTED_VERSION = $firmwareVersion
try {
    @'
import os, serial, time
expected = os.environ["SILVERTALK_OTA_EXPECTED_VERSION"]
version = False
with serial.Serial(os.environ["SILVERTALK_OTA_SERIAL_PORT"], 115200, timeout=.2) as port:
    port.dtr = False
    port.rts = True
    time.sleep(.12)
    port.rts = False
    end = time.monotonic() + 6
    while time.monotonic() < end:
        line = port.readline().decode(errors="replace").strip()
        if any(label in line for label in ("App version:", "OTA listener", "OLED 0x3C")):
            print(line)
        if "App version:" in line and line.split("App version:", 1)[1].strip() == expected:
            version = True
if not version:
    raise SystemExit(f"Readback matched; the {expected} boot banner was not received.")
'@ | & $Python -
    if ($LASTEXITCODE -ne 0) { throw 'Reset verification failed.' }
} finally { Remove-Item Env:SILVERTALK_OTA_SERIAL_PORT,Env:SILVERTALK_OTA_EXPECTED_VERSION }
