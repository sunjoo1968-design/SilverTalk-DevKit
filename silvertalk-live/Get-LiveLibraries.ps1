$ErrorActionPreference = 'Stop'
$cache = Join-Path $PSScriptRoot '../.tools/live-libs'
New-Item -ItemType Directory -Force -Path $cache | Out-Null
$maven = 'https://repo.maven.apache.org/maven2'
$artifacts = [ordered]@{
    'com/squareup/okhttp3/okhttp/4.12.0/okhttp-4.12.0' = 'B1050081B14BB7A3A7E55A4D3EF01B5DCFABC453B4573A4FC019767191D5F4E0'
    'com/squareup/okio/okio-jvm/3.6.0/okio-jvm-3.6.0' = '67543F0736FC422AE927ED0E504B98BC5E269FDA0D3500579337CB713DA28412'
    'org/jetbrains/kotlin/kotlin-stdlib/1.9.10/kotlin-stdlib-1.9.10' = '55E989C512B80907799F854309F3BC7782C5B3D13932442D0379D5C472711504'
    'org/jetbrains/kotlin/kotlin-stdlib-jdk7/1.9.10/kotlin-stdlib-jdk7-1.9.10' = 'AC6361BF9AD1ED382C2103D9712C47CDEC166232B4903ED596E8876B0681C9B7'
    'org/jetbrains/kotlin/kotlin-stdlib-jdk8/1.9.10/kotlin-stdlib-jdk8-1.9.10' = 'A4C74D94D64CE1ABE53760FE0389DD941F6FC558D0DAB35E47C085A11EC80F28'
    'org/jetbrains/kotlin/kotlin-stdlib-common/1.9.10/kotlin-stdlib-common-1.9.10' = 'CDE3341BA18A2BA262B0B7CF6C55B20C90E8D434E42C9A13E6A3F770DB965A88'
}
foreach($artifact in $artifacts.Keys) {
    $file = Join-Path $cache ((Split-Path -Leaf $artifact)+'.jar')
    if (!(Test-Path -LiteralPath $file)) { Invoke-WebRequest -Uri "$maven/$artifact.jar" -OutFile $file }
    if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $artifacts[$artifact]) {
        throw "Unexpected SHA-256 for $file"
    }
    (Resolve-Path -LiteralPath $file).Path
}
