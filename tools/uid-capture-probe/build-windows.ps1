param(
    [Parameter(Mandatory)] [string] $Sdk,
    [Parameter(Mandatory)] [string] $Jdk,
    [Parameter(Mandatory)] [string] $KeyStore,
    [Parameter(Mandatory)] [string] $Output
)
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = (Resolve-Path $Jdk).Path
$tools = Join-Path $Sdk 'build-tools/35.0.0'
$android = Join-Path $Sdk 'platforms/android-35/android.jar'
$destination = [IO.Path]::GetFullPath($Output)
$stage = Join-Path ([IO.Path]::GetTempPath()) ("zrecord-probe-" + [guid]::NewGuid())
$classes = Join-Path $stage 'classes'
$dex = Join-Path $stage 'dex'
New-Item -ItemType Directory -Force $classes, $dex | Out-Null

function Invoke-Checked($tool, [string[]]$arguments) {
    & $tool @arguments
    if ($LASTEXITCODE -ne 0) { throw "$tool failed with exit code $LASTEXITCODE" }
}

try {
    $sources = @(Get-ChildItem "$PSScriptRoot/src" -Filter '*.java' | ForEach-Object FullName)
    $sources += (Resolve-Path "$PSScriptRoot/../../module/src/dev/zrecord/integration/PcmGain.java").Path
    Invoke-Checked "$Jdk/bin/javac.exe" (@('-encoding','UTF-8','--release','8','-cp',$android,'-d',$classes) + $sources)
    Invoke-Checked "$Jdk/bin/jar.exe" @('cf',"$stage/classes.jar",'-C',$classes,'.')
    Invoke-Checked "$tools/d8.bat" @('--min-api','29','--lib',$android,'--output',$dex,"$stage/classes.jar")
    Invoke-Checked "$tools/aapt2.exe" @('link','-I',$android,'--manifest',"$PSScriptRoot/AndroidManifest.xml",'-o',"$stage/unsigned.apk")
    Invoke-Checked "$Jdk/bin/jar.exe" @('uf',"$stage/unsigned.apk",'-C',$dex,'classes.dex')
    Invoke-Checked "$tools/zipalign.exe" @('-f','4',"$stage/unsigned.apk","$stage/aligned.apk")
    Invoke-Checked "$tools/apksigner.bat" @('sign','--ks',$KeyStore,'--ks-pass','pass:android','--out',$destination,"$stage/aligned.apk")
    Invoke-Checked "$tools/apksigner.bat" @('verify',$destination)
} finally {
    foreach ($file in @('classes.jar','unsigned.apk','aligned.apk','dex/classes.dex')) {
        $path = Join-Path $stage $file
        if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path }
    }
    Get-ChildItem -LiteralPath $classes -Recurse -File | Remove-Item
    Get-ChildItem -LiteralPath $classes -Recurse -Directory |
        Sort-Object { $_.FullName.Length } -Descending | Remove-Item
    Remove-Item -LiteralPath $classes, $dex, $stage
}
