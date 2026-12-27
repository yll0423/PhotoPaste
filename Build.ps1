#Requires -Version 7.0
[CmdletBinding()]
param([switch]$Test)
$ErrorActionPreference = 'Stop'
if (-not $IsWindows) { throw 'Build this package on Windows using PowerShell 7.' }
Push-Location -LiteralPath $PSScriptRoot
try {
    . ./BuildTools.ps1
    Initialize-OutputDirectories
    $null = Get-PhotoPasteCompiler
    $null = Get-PhotoPasteReferences
    $null = Get-PhotoPasteJavaBin
    $null = Get-PhotoPasteAndroidSdk
    & ./NewIdentity.ps1
    & ./BuildWindows.ps1
    & ./BuildAndroid.ps1
    if ($Test) { & ./tests/RunTests.ps1 }
    Write-Host 'Built app/PhotoPaste.exe and app/PhotoPaste.apk. Keep app/receiver.bin on this PC.'
} finally {
    Pop-Location
}
