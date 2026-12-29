param([string]$Sdk=$env:ANDROID_HOME,[string]$Target='35')
$ErrorActionPreference='Stop'
if (!$Sdk) { $Sdk="$env:USERPROFILE\AppData\Local\Android\Sdk" }
$bt="$Sdk\build-tools\$Target.0.0"
$api="$Sdk\platforms\android-$Target\android.jar"
function Invoke-BuildStep([string]$tool, [string[]]$arguments) {
  & $tool @arguments
  if ($LASTEXITCODE) { throw "$tool failed: $LASTEXITCODE" }
}
Push-Location $PSScriptRoot
try {
 $id=[guid]::NewGuid().ToString('N').Substring(0,8)
 $b="build\$id"
 New-Item -ItemType Directory -Path "$b\classes","$b\gen" -Force |Out-Null
 Invoke-BuildStep "$bt\aapt2.exe" @("compile","--dir","app\src\main\res","-o","$b\res.zip")
 Invoke-BuildStep "$bt\aapt2.exe" @("link","-I",$api,"--manifest","app\src\main\AndroidManifest.xml","-A","app\src\main\assets","--java","$b\gen","-o","$b\base.apk","$b\res.zip")
 $sources=Get-ChildItem -Path "app\src\main\java","$b\gen" -Recurse -Filter *.java
 Invoke-BuildStep "javac" (@("-encoding","UTF-8","-source","8","-target","8","-Xlint:-options","-J-Duser.language=en","-bootclasspath","$bt\core-lambda-stubs.jar;$api","-d","$b\classes")+$sources.FullName)
 Invoke-BuildStep "jar" @("cf","$b\classes.jar","-C","$b\classes",".")
 Invoke-BuildStep "java" @("-classpath","$bt\lib\d8.jar","com.android.tools.r8.D8","--min-api","28","--lib",$api,"--output",$b,"$b\classes.jar")
 Invoke-BuildStep "jar" @("uf","$b\base.apk","-C",$b,"classes.dex")
 Invoke-BuildStep "$bt\zipalign.exe" @("-f","-p","4","$b\base.apk","$b\aligned.apk")
 $ks="build\local-test.jks"
 if (!(Test-Path $ks)) { Invoke-BuildStep "keytool" @("-genkeypair","-keystore",$ks,"-storepass","android","-keypass","android","-keyalg","RSA","-keysize","3072","-alias","test","-validity","3650","-dname","CN=HomeLedger Test") }
 $manifest=[xml](Get-Content -LiteralPath 'app\src\main\AndroidManifest.xml' -Encoding utf8 -Raw)
 $version=$manifest.manifest.GetAttribute('versionName','http://schemas.android.com/apk/res/android')
 $history=Get-Content -LiteralPath 'app\src\main\assets\releases.json' -Encoding utf8 -Raw | ConvertFrom-Json
 if (!$version -or $history[0].version -ne $version) { throw 'Update the Android version history before building.' }
 $apk="build\HomeLedger-$version.apk"
 Invoke-BuildStep "java" @("-jar","$bt\lib\apksigner.jar","sign","--ks",$ks,"--ks-pass","pass:android","--out",$apk,"$b\aligned.apk")
 Invoke-BuildStep "java" @("-jar","$bt\lib\apksigner.jar","verify","--verbose",$apk)
 Get-FileHash $apk -Algorithm SHA256
} finally { Pop-Location }
