# Run in PowerShell 7 on the Windows machine where the signing key was created.
# Never put the private key in the Worker, APK or repository.
param([switch]$Initialize)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$dir = Join-Path $root 'build/real/assets/typing/v1'
$name = 'ExpressiveKeyboard-LanguagePacks-v1'
$provider = [Security.Cryptography.CngProvider]::MicrosoftSoftwareKeyStorageProvider
if (![Security.Cryptography.CngKey]::Exists($name, $provider)) {
    if (!$Initialize) { throw 'Signing key unavailable' }
    $options = [Security.Cryptography.CngKeyCreationParameters]::new()
    $options.Provider = $provider
    $options.KeyUsage = [Security.Cryptography.CngKeyUsages]::Signing
    $options.ExportPolicy = [Security.Cryptography.CngExportPolicies]::None
    $bits = [Security.Cryptography.CngProperty]::new('Length',[BitConverter]::GetBytes(2048),0)
    $options.Parameters.Add($bits)
    [Security.Cryptography.CngKey]::Create([Security.Cryptography.CngAlgorithm]::Rsa,$name,$options).Dispose()
}
$key = [Security.Cryptography.CngKey]::Open($name, $provider)
$rsa = [Security.Cryptography.RSACng]::new($key)
try {
    $expected = Join-Path $root 'tools/typing/pack-public.txt'
    $public = [Convert]::ToBase64String($rsa.ExportSubjectPublicKeyInfo())
    if ($Initialize -and !(Test-Path -LiteralPath $expected)) {
        [IO.File]::WriteAllText($expected, $public)
    }
    if ([IO.File]::ReadAllText($expected) -cne $public) { throw 'Wrong key' }
    $bytes = [IO.File]::ReadAllBytes("$dir/index.txt")
    $sig = $rsa.SignData($bytes, [Security.Cryptography.HashAlgorithmName]::SHA256, [Security.Cryptography.RSASignaturePadding]::Pkcs1)
    [IO.File]::WriteAllText("$dir/catalog.txt", [Convert]::ToBase64String($sig) + [char]10 + [Text.Encoding]::UTF8.GetString($bytes))
} finally {
    $rsa.Dispose()
    $key.Dispose()
}