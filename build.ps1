# Builds public/auto-acceptor.apk without Gradle. Run: powershell -File build.ps1
param([string]$Out = "public\auto-acceptor.apk", [switch]$Release)   # pass -Out build_dev\test.apk for a throwaway build
$ErrorActionPreference = "Stop"
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$bt = "$sdk\build-tools\35.0.0"
$jar = "$sdk\platforms\android-36\android.jar"
Remove-Item build -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory build\classes | Out-Null
& "$bt\aapt2.exe" compile --dir app\res -o build\res.zip
New-Item -ItemType Directory build\gen | Out-Null
& "$bt\aapt2.exe" link --java build\gen -A app\assets -o build\base.apk -I $jar --manifest app\AndroidManifest.xml --min-sdk-version 24 --target-sdk-version 34 build\res.zip
javac --release 8 -Xlint:-options -encoding UTF-8 -cp $jar -d build\classes (Get-ChildItem app\src, build\gen -Recurse -Filter *.java).FullName
if ($LASTEXITCODE) { throw "javac failed" }
Remove-Item $Out -ErrorAction SilentlyContinue
& "$bt\d8.bat" --lib $jar --output build (Get-ChildItem build\classes -Recurse -Filter *.class).FullName
Push-Location build; jar uf base.apk classes.dex; Pop-Location
& "$bt\zipalign.exe" -f 4 build\base.apk build\aligned.apk
if (-not (Test-Path debug.keystore)) {
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=AutoAcceptor"
}
if ($Release) {
  # A private key that only this machine has. The first run creates it with a random password kept in release.pass.
  # BACK BOTH FILES UP: if they are lost, nobody can ever install an update over the app again.
  # Phones that have the debug-signed app must uninstall it first (that clears their ride history), so switch once, on purpose.
  if (-not (Test-Path release.keystore)) {
    $pw = -join ((48..57) + (65..90) + (97..122) | Get-Random -Count 24 | ForEach-Object { [char]$_ })
    Set-Content release.pass $pw -NoNewline
    keytool -genkeypair -keystore release.keystore -storepass $pw -keypass $pw -alias vamsify -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Vamsify Auto Acceptor"
  }
  $pw = Get-Content release.pass -Raw
  & "$bt\apksigner.bat" sign --ks release.keystore --ks-pass pass:$pw --out $Out build\aligned.apk
} else {
  & "$bt\apksigner.bat" sign --ks debug.keystore --ks-pass pass:android --out $Out build\aligned.apk
}
Write-Host "OK $Out"
Remove-Item "$Out.idsig" -ErrorAction SilentlyContinue
Remove-Item public\*.idsig -ErrorAction SilentlyContinue
