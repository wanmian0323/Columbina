param(
    [Parameter(Mandatory = $true)][string]$OutputPath
)
$ErrorActionPreference = 'Stop'
$projectPath = [System.IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$zipPath = [System.IO.Path]::GetFullPath($OutputPath)
if (Test-Path -LiteralPath $zipPath) { throw 'Destination already exists; no source archive was overwritten' }
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$files = @(Get-ChildItem -LiteralPath $projectPath -Recurse -File -Force | Where-Object {
    $relative = $_.FullName.Substring($projectPath.Length + 1).Replace('\', '/')
    $relative -notmatch '^(\.build/|\.gradle/|build/|app/build/)' -and
    $relative -notmatch '(^|/)(__pycache__|\.git)/' -and
    $_.Extension -notin @('.jks', '.keystore', '.dpapi', '.pyc', '.p12', '.pfx', '.pem', '.key', '.apk', '.aab', '.apks', '.zip', '.log') -and
    $_.Name -notmatch '^(local\.properties|.*signing.*\.properties|password\..*|\.env(?:\..*)?|account-vault.*)$' -and
    $relative -notmatch '(^|/)(\.idea|\.vscode)/' -and $_.FullName -ne $zipPath
})
$archive = [System.IO.Compression.ZipFile]::Open(
    $zipPath, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($source in $files) {
        $name = 'Columbina/' + $source.FullName.Substring($projectPath.Length + 1).Replace('\', '/')
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $archive, $source.FullName, $name, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally { $archive.Dispose() }
$archive = [System.IO.Compression.ZipFile]::OpenRead($zipPath)
try {
    if ($archive.Entries.Count -ne $files.Count) { throw 'Archive file count differs' }
    foreach ($source in $files) {
        $name = 'Columbina/' + $source.FullName.Substring($projectPath.Length + 1).Replace('\', '/')
        $entry = $archive.GetEntry($name)
        if ($null -eq $entry -or $entry.Length -ne $source.Length) { throw "Archive length differs: $name" }
        $stream = $entry.Open()
        $hash = [System.Security.Cryptography.SHA256]::Create()
        try { $entryHash = [System.BitConverter]::ToString($hash.ComputeHash($stream)).Replace('-', '') }
        finally { $hash.Dispose(); $stream.Dispose() }
        if ($entryHash -ne (Get-FileHash -LiteralPath $source.FullName -Algorithm SHA256).Hash) {
            throw "Archive content differs: $name"
        }
    }
} finally { $archive.Dispose() }
[PSCustomObject]@{
    Path = $zipPath
    Files = $files.Count
    Bytes = (Get-Item -LiteralPath $zipPath).Length
    Sha256 = (Get-FileHash -LiteralPath $zipPath -Algorithm SHA256).Hash.ToLowerInvariant()
} | ConvertTo-Json
