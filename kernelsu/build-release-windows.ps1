param(
    [Parameter(Mandatory)] [string] $Sdk,
    [Parameter(Mandatory)] [string] $Jdk,
    [Parameter(Mandatory)] [string] $Dobby,
    [Parameter(Mandatory)] [string] $Xdl,
    [Parameter(Mandatory)] [string] $LsplantSource,
    [Parameter(Mandatory)] [string] $LibcxxAar,
    [Parameter(Mandatory)] [string] $BuildDir,
    [Parameter(Mandatory)] [string] $Output
)
$ErrorActionPreference = 'Stop'
function Invoke-Checked($tool, [string[]]$arguments) {
    & $tool @arguments
    if ($LASTEXITCODE -ne 0) { throw "$tool exited with $LASTEXITCODE" }
}
function CmakePath($path) { (Resolve-Path -LiteralPath $path).Path.Replace([char]92,[char]47) }
$expectedRevision = '3a240637e621677457c202150100d3ebcab924c6'
$revision = & git -C $LsplantSource rev-parse HEAD
if ($LASTEXITCODE -ne 0 -or $revision -ne $expectedRevision) {
    throw 'Unexpected LSPlant source revision'
}
if ((Get-FileHash -LiteralPath $LibcxxAar).Hash -ne '8BB6839964CDD5B814255C2674A9BB4A7BA5A6B2E15284C307694A571E8D5F7C') {
    throw 'Unexpected libc++ AAR'
}
$env:JAVA_HOME = (Resolve-Path $Jdk).Path
$ndk = CmakePath "$Sdk/ndk/27.0.12077973"
$cmake = CmakePath "$Sdk/cmake/3.22.1/bin"
$build = (New-Item -ItemType Directory -Force $BuildDir).FullName
$stage = (New-Item -ItemType Directory "$build/zip-$([guid]::NewGuid())").FullName
$plantSource = CmakePath "$LsplantSource/lsplant/src/main/jni"
$backendNdk = CmakePath "$Sdk/ndk/30.0.16248370"
$backendCmake = CmakePath "$Sdk/cmake/4.1.2/bin"
$cpp = "$stage/libcxx"
Add-Type -AssemblyName System.IO.Compression.FileSystem
[IO.Compression.ZipFile]::ExtractToDirectory((Resolve-Path $LibcxxAar).Path,$cpp)
$prefab = CmakePath "$cpp/prefab/modules/cxx"
$cmakeSupport = CmakePath "$PSScriptRoot/cmake"
Invoke-Checked "$backendCmake/cmake.exe" @('-S',$plantSource,'-B',"$build/art",'-G','Ninja',
    "-DCMAKE_MAKE_PROGRAM=$backendCmake/ninja.exe",
    "-DCMAKE_TOOLCHAIN_FILE=$backendNdk/build/cmake/android.toolchain.cmake",
    '-DANDROID_ABI=arm64-v8a','-DANDROID_PLATFORM=android-28','-DANDROID_STL=none',
    '-DLSPLANT_STANDALONE=ON',"-Dcxx_DIR=$cmakeSupport","-DCXX_PREFAB=$prefab",
    '-DCMAKE_CXX_FLAGS=-fno-exceptions -fno-rtti','-DCMAKE_BUILD_TYPE=Release')
Invoke-Checked "$backendCmake/cmake.exe" @('--build',"$build/art",'--target','lsplant')
Invoke-Checked "$cmake/cmake.exe" @('-S',$PSScriptRoot,'-B',"$build/native",'-G','Ninja',
    "-DCMAKE_MAKE_PROGRAM=$cmake/ninja.exe","-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake",
    '-DANDROID_ABI=arm64-v8a','-DANDROID_PLATFORM=android-28','-DANDROID_STL=c++_static',
    "-DDOBBY_DIR=$(CmakePath $Dobby)","-DXDL_DIR=$(CmakePath "$Xdl/xdl/src/main/cpp")",
    "-DLSPLANT_INCLUDE=$plantSource/include",'-DCMAKE_BUILD_TYPE=Release')
Invoke-Checked "$cmake/cmake.exe" @('--build',"$build/native",'--target','zsound_zygisk')
$classes = (New-Item -ItemType Directory "$stage/classes").FullName
$dex = (New-Item -ItemType Directory "$stage/dex").FullName
$package = (New-Item -ItemType Directory "$stage/package").FullName
New-Item -ItemType Directory "$package/zygisk","$package/backend","$package/licenses" | Out-Null
$android = "$Sdk/platforms/android-35/android.jar"
$common = "$PSScriptRoot/../module/src/dev/zrecord/integration"
$sources = @('RecorderCore.java','PcmGain.java','ZSoundLevels.java','PerAppRecording.java' |
    ForEach-Object { "$common/$_" })
$sources += "$PSScriptRoot/java/dev/zrecord/integration/ZygiskEntry.java"
Invoke-Checked "$Jdk/bin/javac.exe" (@('-encoding','UTF-8','--release','8','-cp',$android,'-d',$classes)+$sources)
Invoke-Checked "$Jdk/bin/jar.exe" @('cf',"$stage/runtime.jar",'-C',$classes,'.')
Invoke-Checked "$Sdk/build-tools/35.0.0/d8.bat" @('--min-api','29','--lib',$android,'--output',$dex,"$stage/runtime.jar")
Copy-Item "$build/native/libzsound_zygisk.so" "$package/zygisk/arm64-v8a.so"
Copy-Item "$dex/classes.dex" "$package/recorder.dex"
Copy-Item "$build/art/liblsplant.so" "$package/backend/liblsplant.so"
foreach ($file in @('module.prop','customize.sh')) {
    $contents = (Get-Content "$PSScriptRoot/package/$file" -Raw).Replace([string][char]13,'')
    [IO.File]::WriteAllText("$package/$file",$contents)
}
[IO.File]::WriteAllText("$package/skip_mount",'')
Copy-Item "$LsplantSource/LICENSE" "$package/licenses/LSPlant.txt"
Copy-Item "$Dobby/LICENSE" "$package/licenses/Dobby.txt"
Copy-Item "$Xdl/LICENSE" "$package/licenses/xDL.txt"
Copy-Item "$PSScriptRoot/DEPENDENCIES.txt" "$package/licenses/SOURCES.txt"
[IO.Compression.ZipFile]::CreateFromDirectory($package,[IO.Path]::GetFullPath($Output))
