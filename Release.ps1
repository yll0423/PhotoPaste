#Requires -Version 7.0
[CmdletBinding()]
param([string]$Wix = "$PSScriptRoot\build\tools\wix.exe")
$ErrorActionPreference='Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    . ./BuildTools.ps1
    Initialize-OutputDirectories
    if (!(Test-Path -LiteralPath $Wix -PathType Leaf)) { throw 'Install WiX 5.0.2 as described in README.md or supply -Wix.' }
    & ./Build.ps1 -Test
    $dest=Join-Path $PSScriptRoot 'build/release'
    $null=New-Item -ItemType Directory -Path $dest -Force
    $name='PhotoPaste-2.1.0'
    $msi="$name-Windows-x64.msi"
    $exe="$name-Windows-x64.exe"
    $apk="$name-Android.apk"
    if ((Get-Item app/PhotoPaste.exe).VersionInfo.FileVersion -ne '2.1.0.0') { throw 'Wrong desktop version' }
    $env:TEMP="$PSScriptRoot\build"; $env:TMP=$env:TEMP
    & $Wix build -arch x64 -intermediateFolder "$PSScriptRoot\build\wix" -pdbtype none -o "$dest\$msi" packaging/PhotoPaste.wxs
    if ($LASTEXITCODE -ne 0) { throw 'MSI generation failed' }
    Copy-Item -LiteralPath app/PhotoPaste.exe -Destination "$dest\$exe" -Force
    Copy-Item -LiteralPath app/PhotoPaste.apk -Destination "$dest\$apk" -Force
    $checks=foreach ($file in $apk,$msi,$exe){
        (Get-FileHash -Algorithm SHA256 -LiteralPath "$dest\$file").Hash.ToLowerInvariant()+'  '+$file
    }
    Set-Content -LiteralPath "$dest\SHA256SUMS.txt" -Value $checks -Encoding ascii
    $checks
} finally { Pop-Location }
