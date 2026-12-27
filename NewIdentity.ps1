$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
. ./BuildTools.ps1
Initialize-OutputDirectories
$jdk = Get-PhotoPasteJavaBin
$null = New-Item -Path "$PSScriptRoot\devkeys" -ItemType Directory -Force
# The Android signing key never goes into the app. Each PC creates its own TLS identity at runtime.
if ((Test-Path -LiteralPath 'app/receiver.bin') -or (Test-Path -LiteralPath 'android/res/raw')) {
    throw 'Legacy device identity detected. Build the public edition from a fresh checkout.'
}
if ((Test-Path -LiteralPath 'devkeys/signing.p12') -ne (Test-Path -LiteralPath 'devkeys/password.bin')) {
    throw 'Incomplete signing key. Restore the missing file. No key has been replaced.'
}
if(!(Test-Path devkeys/signing.p12)){
  $rng=[System.Security.Cryptography.RandomNumberGenerator]::Create()
  $b=New-Object byte[] 32
  $rng.GetBytes($b)
  $env:PAI_SIGN=[Convert]::ToBase64String($b)
  [IO.File]::WriteAllBytes("$PSScriptRoot\devkeys\password.bin",[System.Security.Cryptography.ProtectedData]::Protect($b,$null,'CurrentUser'))
  try {
    & "$jdk\keytool.exe" -genkeypair -keyalg RSA -keysize 3072 -validity 9000 -alias paipaste -keystore devkeys/signing.p12 -storetype PKCS12 -storepass:env PAI_SIGN -keypass:env PAI_SIGN -dname "CN=PhotoPaste Android"
    if($LASTEXITCODE -ne 0){throw "Key generation failed"}
  } finally {Remove-Item Env:PAI_SIGN}
}
