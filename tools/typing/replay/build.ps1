param([switch]$Benchmark)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../../..").Path
$dir = if ($Benchmark) { Join-Path $root 'build/bench3/fixture' } else { Join-Path $root 'build/advance/fixture' }
$sdk = Join-Path $env:LOCALAPPDATA 'Android/Sdk'
$bt = Join-Path $sdk 'build-tools/36.0.0'
$android = Join-Path $sdk 'platforms/android-36/android.jar'
$required = if ($Benchmark) { 'english','russian','entap','rutap' } else { 'traces' }
foreach ($name in $required) {
    if (!(Test-Path "$dir/assets/$name.txt")) { throw 'Missing local trace subset' }
}
New-Item -ItemType Directory -Force "$dir/classes" | Out-Null
& "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -source 8 -target 8 -cp $android -d "$dir/classes" "$PSScriptRoot/Replay.java"
if ($LASTEXITCODE) {throw 'javac'}
$classes = Get-ChildItem "$dir/classes/test/replay" -Filter '*.class' | Select-Object -ExpandProperty FullName
& "$bt/d8.bat" --min-api 30 --lib $android --output $dir @classes
if ($LASTEXITCODE) {throw 'd8'}
& "$bt/aapt2.exe" link -I $android --manifest "$PSScriptRoot/AndroidManifest.xml" -A "$dir/assets" -o "$dir/test.apk"
if ($LASTEXITCODE) {throw 'aapt2'}
& "$env:JAVA_HOME/bin/jar.exe" uf "$dir/test.apk" -C $dir classes.dex
if ($LASTEXITCODE) {throw 'jar'}
& "$bt/apksigner.bat" sign --ks "$env:USERPROFILE/.android/debug.keystore" --ks-pass pass:android --out "$dir/replay.apk" "$dir/test.apk"
if ($LASTEXITCODE) {throw 'apksigner'}