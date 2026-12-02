#Requires -Version 7.2
param(
    [Parameter(Mandatory)][string]$Image,
    [Parameter(Mandatory)][ValidatePattern('^(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$')][string]$Version,
    [Parameter(Mandatory)][string]$Output,
    [string]$KeyDirectory = (Join-Path $PSScriptRoot '../../.tools/signing/silvertalk')
)

$ErrorActionPreference='Stop'
$bytes=[IO.File]::ReadAllBytes((Resolve-Path -LiteralPath $Image).Path)
if ($bytes.Length -gt 0x1f0000 -or $bytes.Length -lt 256 -or $bytes[0] -ne 0xe9) { throw 'Invalid app image.' }
$descriptorVersion=[Text.Encoding]::ASCII.GetString($bytes,0x30,32).Split([char]0)[0]
$project=[Text.Encoding]::ASCII.GetString($bytes,0x50,32).Split([char]0)[0]
if ($descriptorVersion -ne $Version -or $project -ne 'silvertalk_controller') { throw 'App version or project mismatch.' }
$digest=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)).ToLowerInvariant()
$manifest="STOTA1 $Version $($bytes.Length) $digest"
$secure=(Get-Content -LiteralPath (Join-Path $KeyDirectory 'ota-p256-password.dpapi') -Raw).Trim() | ConvertTo-SecureString
$key=[Security.Cryptography.ECDsa]::Create()
try {
    $password=([Net.NetworkCredential]::new('',$secure)).Password
    $keyBytes=[IO.File]::ReadAllBytes((Join-Path $KeyDirectory 'ota-p256.pk8'))
    $read=0
    $key.ImportEncryptedPkcs8PrivateKey($password,$keyBytes,[ref]$read)
    $public=[IO.File]::ReadAllBytes((Join-Path $PSScriptRoot 'main/ota_public_key.der'))
    if ([Convert]::ToHexString($public) -cne [Convert]::ToHexString($key.ExportSubjectPublicKeyInfo())) { throw 'OTA signer does not match pinned key.' }
    $body=[Text.Encoding]::ASCII.GetBytes($manifest)
    $format=[Security.Cryptography.DSASignatureFormat]::Rfc3279DerSequence
    $algorithm=[Security.Cryptography.HashAlgorithmName]::SHA256
    $signature=$key.SignData($body,$algorithm,$format)
    if (-not $key.VerifyData($body,$signature,$algorithm,$format)) { throw 'Signature self-check failed.' }
    $signatureHex=[Convert]::ToHexString($signature).ToLowerInvariant()
} finally { $key.Dispose() }
$zip=[IO.Compression.ZipFile]::Open([IO.Path]::GetFullPath($Output),[IO.Compression.ZipArchiveMode]::Create)
try {
    $writer=$zip.CreateEntry('manifest.txt').Open()
    try {
        $text=[Text.Encoding]::ASCII.GetBytes("$manifest $signatureHex`n")
        $writer.Write($text,0,$text.Length)
    } finally { $writer.Dispose() }
    $writer=$zip.CreateEntry('firmware.bin').Open()
    try { $writer.Write($bytes,0,$bytes.Length) } finally { $writer.Dispose() }
} finally { $zip.Dispose() }
Write-Output $Output
