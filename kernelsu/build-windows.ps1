param(
    [Parameter(Mandatory)] [string] $Ndk,
    [Parameter(Mandatory)] [string] $Output
)
$ErrorActionPreference = 'Stop'
$toolchain = Join-Path $Ndk 'toolchains/llvm/prebuilt/windows-x86_64/bin'
$stage = Join-Path ([IO.Path]::GetTempPath()) ('zsound-zygisk-' + [guid]::NewGuid())
$abi = Join-Path $stage 'zygisk'
$library = Join-Path $abi 'arm64-v8a.so'
New-Item -ItemType Directory -Force $abi | Out-Null
try {
    $arguments = @('--target=aarch64-linux-android28', '-std=c++17', '-O2', '-fPIC',
        '-fvisibility=hidden', '-fno-exceptions', '-fno-rtti', '-Wall', '-Wextra', '-Werror',
        '-static-libstdc++', '-shared', '-Wl,--no-undefined', "$PSScriptRoot/src/RecorderLoader.cpp",
        '-llog', '-o', $library)
    & "$toolchain/clang++.exe" @arguments
    if ($LASTEXITCODE -ne 0) { throw 'Zygisk loader compilation failed' }
    $symbols = & "$toolchain/llvm-readelf.exe" --dyn-syms $library | Out-String
    if ($LASTEXITCODE -ne 0 -or $symbols -notmatch '\bzygisk_module_entry\b') {
        throw 'Zygisk entry point missing'
    }
    [IO.File]::WriteAllText((Join-Path $stage 'module.prop'),
        (Get-Content "$PSScriptRoot/package/module.prop" -Raw).Replace([Environment]::NewLine, [string][char]10))
    [IO.File]::WriteAllText((Join-Path $stage 'skip_mount'), '')
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [IO.Compression.ZipFile]::CreateFromDirectory($stage, [IO.Path]::GetFullPath($Output))
} finally {
    foreach ($file in @($library, (Join-Path $stage 'module.prop'), (Join-Path $stage 'skip_mount'))) {
        if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
    }
    Remove-Item -LiteralPath $abi, $stage
}
