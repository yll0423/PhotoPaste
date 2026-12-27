$ErrorActionPreference="Stop"
Set-Location -LiteralPath $PSScriptRoot
. ./BuildTools.ps1
Initialize-OutputDirectories
$jdk=Get-PhotoPasteJavaBin
$sdk=Get-PhotoPasteAndroidSdk
if (!(Test-Path -LiteralPath 'android/res/raw/receiver.cer')) { throw 'Run Build.ps1 first to create your local identity.' }
$bt="$sdk\build-tools\35.0.0"
$ref="$sdk\platforms\android-35\android.jar"
$env:TEMP="$PSScriptRoot\build"
$env:TMP=$env:TEMP
function Invoke-Checked {
  $program=$args[0]
  $options=$args[1..($args.Count-1)]
  & $program @options
  if($LASTEXITCODE -ne 0){throw "Failed $program"}
}
$build="$PSScriptRoot\build\a-"+(Get-Date -Format yyyyMMddHHmmssfff)
$null=New-Item -ItemType Directory "$build\obj","$build\dex","$build\gen"
Invoke-Checked "$bt\aapt2.exe" compile --dir android/res -o "$build\res.zip"
Invoke-Checked "$bt\aapt2.exe" link -I $ref --manifest android/AndroidManifest.xml --java "$build\gen" -o "$build\raw.apk" "$build\res.zip"
$src=@(Get-ChildItem -Path android/src,"$build\gen" -Recurse -Filter *.java | ForEach-Object FullName)
Invoke-Checked "$jdk\javac.exe" '-J-Duser.language=en' -encoding UTF-8 -source 8 -target 8 '-Xlint:-options' -bootclasspath "$ref;$bt\core-lambda-stubs.jar" -d "$build\obj" @src
Invoke-Checked "$jdk\jar.exe" cf "$build\app.jar" -C "$build\obj" .
Invoke-Checked "$jdk\java.exe" -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 30 --lib $ref --output "$build\dex" "$build\app.jar"
Add-Type -AssemblyName System.IO.Compression.FileSystem
$z=[IO.Compression.ZipFile]::Open("$build\raw.apk",'Update')
try { $null=[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z,"$build\dex\classes.dex",'classes.dex',[IO.Compression.CompressionLevel]::Optimal) } finally { $z.Dispose() }
Invoke-Checked "$bt\zipalign.exe" -f 4 "$build\raw.apk" "$build\align.apk"
$env:PAI_SIGN=[Convert]::ToBase64String([System.Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes("$PSScriptRoot\devkeys\password.bin"),$null,'CurrentUser'))
try {
 Invoke-Checked "$jdk\java.exe" -jar "$bt\lib\apksigner.jar" sign --ks devkeys/signing.p12 --ks-pass env:PAI_SIGN --out "$build\PhotoPaste.apk" "$build\align.apk"
} finally {Remove-Item Env:PAI_SIGN}
Invoke-Checked "$jdk\java.exe" -jar "$bt\lib\apksigner.jar" verify --verbose "$build\PhotoPaste.apk"
Copy-Item -LiteralPath "$build\PhotoPaste.apk" -Destination app/PhotoPaste.apk -Force
Get-Item app/PhotoPaste.apk | Select-Object Name,Length
