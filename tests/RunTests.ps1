param([switch]$Wifi)
$ErrorActionPreference="Stop"
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
$env:DOTNET_CLI_HOME="$PWD\build"
$env:DOTNET_CLI_TELEMETRY_OPTOUT=1
. ./BuildTools.ps1
Initialize-OutputDirectories
$csc=Get-PhotoPasteCompiler
$refs=@(Get-PhotoPasteReferences)
$sources=@(Get-ChildItem -LiteralPath desktop -Filter *.cs | ForEach-Object FullName)
$target=if($Wifi){"$PWD\app\WirelessCheck.exe"}else{"$PWD\build\SelfTest.exe"}
if($Wifi -and (Test-Path -LiteralPath $target)){throw "Check file exists"}
& dotnet $csc /nologo /noconfig /utf8output /nostdlib+ /target:exe /main:Validation "/resource:docs/使用说明.txt,guide.txt" /platform:x64 /langversion:latest /optimize+ /deterministic /win32icon:desktop/camera.ico /win32manifest:desktop/app.manifest "/out:$target" @refs @sources tests/SelfTest.cs
if($LASTEXITCODE -ne 0){throw "Test build failed"}
$hash=(Get-FileHash -LiteralPath $target).Hash
try {
    if($Wifi){& $target --wireless}else{& $target}
    if($LASTEXITCODE -ne 0){throw "Check failed"}
}finally{if($Wifi -and (Get-FileHash -LiteralPath $target).Hash -eq $hash){Remove-Item -LiteralPath $target}}
if(!$Wifi){
    $jdk=Get-PhotoPasteJavaBin
    $null=New-Item -Path build/peer -ItemType Directory -Force
    & "$jdk\javac.exe" -encoding UTF-8 --release 8 "-Xlint:-options" -d build/peer android/src/Pairing.java tests/PhonePeer.java
    if($LASTEXITCODE -ne 0){throw "Java test build failed"}
    & dotnet $csc /nologo /noconfig /utf8output /nostdlib+ /target:exe /main:PairCheck /platform:x64 /langversion:latest /optimize+ /deterministic /out:build/PairCheck.exe @refs @sources tests/PairCheck.cs
    if($LASTEXITCODE -ne 0){throw "Pairing test build failed"}
    & .\build\PairCheck.exe "$jdk\java.exe"
    if($LASTEXITCODE -ne 0){throw "Pairing test failed"}
}
