# Shared by the build and by the isolated Windows tests. PowerShell 7, x64.
#Requires -Version 7.0
function Initialize-OutputDirectories {
    foreach ($dir in 'app','build') {
        $null = New-Item -Path (Join-Path $PSScriptRoot $dir) -ItemType Directory -Force
    }
}
function Get-PhotoPasteCompiler {
    $sdks = foreach ($line in (& dotnet --list-sdks)) {
        if ($line -match '^((\d+)\.\S+)\s+\[(.+)\]$' -and [int]$Matches[2] -ge 8) {
            $file = Join-Path $Matches[3] ($Matches[1]+'\Roslyn\bincore\csc.dll')
            if (Test-Path -LiteralPath $file) { $file }
        }
    }
    if (-not $sdks) { throw 'Install a .NET SDK (8 or later) with Roslyn and make dotnet available on PATH.' }
    return @($sdks)[-1]
}
function Get-PhotoPasteReferences {
    $dir = Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Reference Assemblies\Microsoft\Framework\.NETFramework\v4.8'
    if (-not (Test-Path -LiteralPath "$dir\mscorlib.dll")) { throw 'Install the .NET Framework 4.8 Developer Pack.' }
    foreach ($name in 'mscorlib','System','System.Core','System.Windows.Forms','System.Drawing','System.Security','System.Configuration','System.Net.Http') {
        "/reference:$dir\$name.dll"
    }
}
function Get-PhotoPasteJavaBin {
    $path = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' }
            else { Split-Path -Parent (Get-Command javac.exe -ErrorAction Stop).Source }
    foreach ($bin in 'java','javac','jar','keytool') {
        if (-not (Test-Path -LiteralPath "$path\$bin.exe")) { throw 'Set JAVA_HOME to a full JDK (tested with JDK 21).' }
    }
    return $path
}
function Get-PhotoPasteAndroidSdk {
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
           else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    foreach ($part in 'platforms\android-35\android.jar','build-tools\35.0.0\aapt2.exe') {
        if (-not (Test-Path -LiteralPath "$sdk\$part")) {
            throw 'Set ANDROID_HOME and install Android SDK Platform 35 and Build Tools 35.0.0.'
        }
    }
    return $sdk
}
