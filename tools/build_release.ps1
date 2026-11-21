param(
    [string]$Python = 'python',
    [string]$Jdk = $env:JAVA_HOME,
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Ndk = $env:ANDROID_NDK_HOME,
    [Parameter(Mandatory = $true)][string]$SigningProperties,
    [Parameter(Mandatory = $true)][string]$PasswordFile
)
$ErrorActionPreference = 'Stop'
if (-not $Jdk -or -not $Sdk -or -not $Ndk) {
    throw 'Set JAVA_HOME, ANDROID_HOME and ANDROID_NDK_HOME, or pass -Jdk, -Sdk and -Ndk.'
}
$projectRoot = Split-Path -Parent $PSScriptRoot
$reportPath = Join-Path $projectRoot '.build/verification'
New-Item -ItemType Directory -Path $reportPath -Force | Out-Null
$env:JAVA_HOME = $Jdk
$env:ANDROID_HOME = $Sdk
$passwordBytes = $null
try {
    & $Python (Join-Path $PSScriptRoot 'build_native.py') --ndk $Ndk
    if ($LASTEXITCODE -ne 0) { throw 'Native build failed' }
    Add-Type -AssemblyName System.Security
    $passwordBytes = [System.Security.Cryptography.ProtectedData]::Unprotect(
        [System.IO.File]::ReadAllBytes($PasswordFile), $null,
        [System.Security.Cryptography.DataProtectionScope]::CurrentUser)
    $env:MIHAYOU_KEYSTORE_PASSWORD = [System.Text.Encoding]::UTF8.GetString($passwordBytes)
    $env:MIHAYOU_KEY_PASSWORD = $env:MIHAYOU_KEYSTORE_PASSWORD
    Push-Location -LiteralPath $projectRoot
    try {
        & .\gradlew.bat --no-daemon --console=plain "-PsigningProperties=$SigningProperties" :app:assembleRelease *> (Join-Path $reportPath 'gradle.log')
        if ($LASTEXITCODE -ne 0) { throw 'APK build failed; see .build/verification/gradle.log' }
    } finally {
        Pop-Location
    }
    Write-Output 'Release APK assembled and signed.'
} finally {
    Remove-Item Env:MIHAYOU_KEYSTORE_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:MIHAYOU_KEY_PASSWORD -ErrorAction SilentlyContinue
    if ($null -ne $passwordBytes) { [System.Array]::Clear($passwordBytes, 0, $passwordBytes.Length) }
}
