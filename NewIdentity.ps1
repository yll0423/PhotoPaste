$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
. ./BuildTools.ps1
Initialize-OutputDirectories
$jdk = Get-PhotoPasteJavaBin
$null = New-Item -Path "$PSScriptRoot\devkeys" -ItemType Directory -Force
# Never silently rotate an existing device identity or signing key.
$expected = @('app/receiver.bin','android/res/raw/receiver.cer','devkeys/signing.p12','devkeys/password.bin')
$missing = @($expected | Where-Object { -not (Test-Path -LiteralPath $_ -PathType Leaf) })
if ($missing.Count -eq 0) { Write-Host 'Reusing local identities.'; return }
if ($missing.Count -ne $expected.Count -or (Test-Path -LiteralPath 'app/paired.bin')) {
    throw 'Partial identity found. Restore the complete local identity set or use a fresh clone. No keys were replaced.'
}
if(!(Test-Path app/receiver.bin)) {
  if(Test-Path android/res/raw/receiver.cer){throw "Missing protected key. Do not replace a paired identity."}
  $rsa=[System.Security.Cryptography.RSA]::Create(3072)
  $req=[System.Security.Cryptography.X509Certificates.CertificateRequest]::new("CN=PhotoPaste.local", $rsa,[System.Security.Cryptography.HashAlgorithmName]::SHA256,[System.Security.Cryptography.RSASignaturePadding]::Pkcs1)
  $req.CertificateExtensions.Add([System.Security.Cryptography.X509Certificates.X509BasicConstraintsExtension]::new($false,$false,0,$true))
  $usage=[System.Security.Cryptography.X509Certificates.X509KeyUsageFlags]'DigitalSignature,KeyEncipherment'
  $req.CertificateExtensions.Add([System.Security.Cryptography.X509Certificates.X509KeyUsageExtension]::new($usage,$true))
  $oids=[System.Security.Cryptography.OidCollection]::new()
  $null=$oids.Add([System.Security.Cryptography.Oid]::new("1.3.6.1.5.5.7.3.1"))
  $req.CertificateExtensions.Add([System.Security.Cryptography.X509Certificates.X509EnhancedKeyUsageExtension]::new($oids,$false))
  $cert=$req.CreateSelfSigned([DateTimeOffset]::UtcNow.AddDays(-2),[DateTimeOffset]::UtcNow.AddYears(10))
  $pfx=$cert.Export([System.Security.Cryptography.X509Certificates.X509ContentType]::Pfx,'')
  $enc=[System.Security.Cryptography.ProtectedData]::Protect($pfx,$null,'CurrentUser')
  [IO.File]::WriteAllBytes("$PSScriptRoot\app\receiver.bin",$enc)
  $null=New-Item -ItemType Directory -Path android/res/raw -Force
  [IO.File]::WriteAllBytes("$PSScriptRoot\android\res\raw\receiver.cer",$cert.RawData)
  $cert.Dispose()
  $rsa.Dispose()
}
if(!(Test-Path devkeys/signing.p12)){
  $rng=[System.Security.Cryptography.RandomNumberGenerator]::Create()
  $b=New-Object byte[] 32
  $rng.GetBytes($b)
  $env:PAI_SIGN=[Convert]::ToBase64String($b)
  [IO.File]::WriteAllBytes("$PSScriptRoot\devkeys\password.bin",[System.Security.Cryptography.ProtectedData]::Protect($b,$null,'CurrentUser'))
  try {
    & "$jdk\keytool.exe" -genkeypair -keyalg RSA -keysize 3072 -validity 9000 -alias paipaste -keystore devkeys/signing.p12 -storetype PKCS12 -storepass:env PAI_SIGN -keypass:env PAI_SIGN -dname "CN=PhotoPaste Local"
    if($LASTEXITCODE -ne 0){throw "Key generation failed"}
  } finally {Remove-Item Env:PAI_SIGN}
}
