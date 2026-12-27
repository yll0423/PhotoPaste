param([ValidatePattern('^[\w.-]+$')][string]$Target='PhotoPaste')
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
$env:DOTNET_CLI_HOME="$PSScriptRoot\build"
$env:DOTNET_CLI_TELEMETRY_OPTOUT=1
. ./BuildTools.ps1
Initialize-OutputDirectories
$csc=Get-PhotoPasteCompiler
$refs=@(Get-PhotoPasteReferences)
$exe="$PSScriptRoot\app\$Target.exe"
$sources=@(Get-ChildItem -LiteralPath desktop -Filter *.cs | ForEach-Object FullName)
& dotnet $csc /nologo /noconfig /utf8output /nostdlib+ /target:winexe /platform:x64 /langversion:latest /optimize+ /deterministic /win32icon:desktop/camera.ico /win32manifest:desktop/app.manifest "/out:$exe" @refs @sources
if($LASTEXITCODE -ne 0){throw "Desktop compiler failed"}
Copy-Item -LiteralPath 'docs/使用说明.txt' -Destination 'app/使用说明.txt' -Force
Get-Item $exe | Select-Object Name,Length
