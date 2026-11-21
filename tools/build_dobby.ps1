param(
    [Parameter(Mandatory = $true)][string]$SourceDir,
    [string]$Ndk = $env:ANDROID_NDK_HOME,
    [string]$CMake = 'cmake',
    [string]$Ninja = 'ninja'
)
$ErrorActionPreference = 'Stop'
$projectRoot = [System.IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$sourcePath = (Resolve-Path -LiteralPath $SourceDir).Path.Replace('\', '/')
$ndkPath = (Resolve-Path -LiteralPath $Ndk).Path.Replace('\', '/')
$buildPath = (Join-Path $projectRoot '.build/dobby-public-r27').Replace('\', '/')
$commit = & git -C $sourcePath rev-parse HEAD
if ($LASTEXITCODE -ne 0 -or $commit -cne '21f07a5ce184cda9346afb8009c07fe7e47390d0') {
    throw 'Dobby source must be checked out at the pinned upstream commit.'
}
$changes = & git -C $sourcePath status --porcelain --untracked-files=all
if ($LASTEXITCODE -ne 0 -or $changes) { throw 'Dobby source must be unmodified.' }
$toolchain = "$ndkPath/build/cmake/android.toolchain.cmake"
if (-not (Test-Path -LiteralPath $toolchain)) { throw 'NDK toolchain file not found.' }
$ninjaPath = (Get-Command $Ninja -ErrorAction Stop).Source.Replace('\', '/')
$flags = "-ffile-prefix-map=$sourcePath=third_party/dobby -fdebug-prefix-map=$buildPath=build/dobby -ffile-prefix-map=$ndkPath=android-ndk"
& $CMake -S $sourcePath -B $buildPath -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninjaPath" `
    "-DCMAKE_TOOLCHAIN_FILE=$toolchain" '-DANDROID_ABI=arm64-v8a' '-DANDROID_PLATFORM=android-23' `
    '-DCMAKE_BUILD_TYPE=Release' '-DDOBBY_DEBUG=OFF' '-DPlugin.SymbolResolver=OFF' `
    "-DCMAKE_C_FLAGS=$flags" "-DCMAKE_CXX_FLAGS=$flags"
if ($LASTEXITCODE -ne 0) { throw 'Dobby configure failed.' }
& $CMake --build $buildPath --target dobby_static --parallel 4
if ($LASTEXITCODE -ne 0) { throw 'Dobby build failed.' }
$archive = Join-Path $buildPath 'libdobby.a'
if (-not (Test-Path -LiteralPath $archive)) { throw 'Dobby archive not found.' }
& "$ndkPath/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe" --strip-debug $archive
if ($LASTEXITCODE -ne 0) { throw 'Dobby debug stripping failed.' }
$header = Join-Path $projectRoot 'third_party/dobby/include/dobby.h'
if ((Get-FileHash -LiteralPath "$sourcePath/include/dobby.h").Hash -ne (Get-FileHash -LiteralPath $header).Hash) {
    throw 'Bundled API header differs from the pinned source.'
}
Copy-Item -LiteralPath $archive -Destination (Join-Path $projectRoot 'third_party/dobby/lib/arm64-v8a/libdobby.a')
Get-FileHash -LiteralPath $archive -Algorithm SHA256
