# Compila o launcher sem Gradle, usando só o JDK e as build-tools do Android SDK.
# Uso:  powershell -ExecutionPolicy Bypass -File build.ps1
# Saída: MiBoxLauncher.apk nesta pasta.

$root = $PSScriptRoot
$jdk = $env:JAVA_HOME
if (-not $jdk) { $jdk = (Get-ChildItem 'C:\Program Files\Microsoft' -Directory -Filter 'jdk-17*' | Select-Object -First 1).FullName }
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$bt  = "$sdk\build-tools\34.0.0"
$jar = "$sdk\platforms\android-28\android.jar"
$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"

function Invoke-Step($name, [scriptblock]$cmd) {
    Write-Host "== $name"
    & $cmd
    if ($LASTEXITCODE -ne 0) { Write-Host "FALHOU: $name (código $LASTEXITCODE)" -ForegroundColor Red; exit 1 }
}

$out = Join-Path $root 'build'
Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$out\gen", "$out\classes", "$out\dex" | Out-Null

Invoke-Step 'aapt2 compile' { & "$bt\aapt2.exe" compile --dir "$root\res" -o "$out\res.zip" }
Invoke-Step 'aapt2 link' { & "$bt\aapt2.exe" link -I $jar --manifest "$root\AndroidManifest.xml" --java "$out\gen" -o "$out\unsigned.apk" "$out\res.zip" }

$sources = @(Get-ChildItem "$root\src", "$out\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
Invoke-Step 'javac' { & "$jdk\bin\javac.exe" -source 8 -target 8 -bootclasspath $jar -encoding UTF-8 -nowarn -Xlint:-options -d "$out\classes" @sources }

$classes = @(Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName })
Invoke-Step 'd8' { & "$bt\d8.bat" --release --min-api 21 --lib $jar --output "$out\dex" @classes }

Write-Host '== empacotando classes.dex'
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::Open("$out\unsigned.apk", 'Update')
[void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$out\dex\classes.dex", 'classes.dex')
$zip.Dispose()

Invoke-Step 'zipalign' { & "$bt\zipalign.exe" -f -p 4 "$out\unsigned.apk" "$out\aligned.apk" }

# Chave de assinatura local. Guarde este arquivo: atualizações do app precisam da mesma chave.
$ks = Join-Path $root 'assinatura.keystore'
if (-not (Test-Path $ks)) {
    Invoke-Step 'keytool' { & "$jdk\bin\keytool.exe" -genkeypair -keystore $ks -storepass android -keypass android -alias launcher -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Inicio Limpo' }
}
$apk = Join-Path $root 'MiBoxLauncher.apk'
Invoke-Step 'apksigner' { & "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --ks-key-alias launcher --out $apk "$out\aligned.apk" }
Write-Host "OK: $apk" -ForegroundColor Green
