param([string]$Sdk=$env:ANDROID_HOME)
$ErrorActionPreference='Stop'
if (!$Sdk) { $Sdk="$env:USERPROFILE\AppData\Local\Android\Sdk" }
Push-Location "$PSScriptRoot\..\.."
try {
  $android="$Sdk\platforms\android-35\android.jar"
  $build=Get-ChildItem -Path android/build -Directory | Where-Object {Test-Path "$($_.FullName)\classes.jar"} | Sort-Object LastWriteTime -Descending | Select-Object -First 1
  if (!$build) {throw 'Build android/build.ps1 first.'}
  $resources="../../android/build/"+$build.Name
  $manifest="../../android/app/src/main"
  Set-Location .tmp/android-check
  New-Item -ItemType Directory -Force -Path qa/com/android/tools,core | Out-Null
  @"
android_merged_manifest=$manifest/AndroidManifest.xml
android_merged_resources=$manifest/res
android_resource_apk=$resources/base.apk
android_custom_package=app.homeledger
"@ | Set-Content -LiteralPath qa/com/android/tools/test_config.properties -Encoding utf8
  $env:QA_JAR="$resources/classes.jar"
  $source="$manifest/java/app/homeledger"
  javac -encoding UTF-8 -cp "qa-json.jar" -d core "$source/Ledger.java" "$source/Vault.java" "$source/Http.java" "$source/HomeApi.java" "$source/Sync.java" "$PSScriptRoot/Test.java"
  if($LASTEXITCODE){throw 'Core test compile failed'}
  node "$PSScriptRoot/run.cjs" core
  if($LASTEXITCODE){throw 'Core test failed'}
  javac "-J-Duser.language=en" -encoding UTF-8 -cp "libs/*;$android;$env:QA_JAR" -d qa "$PSScriptRoot/AppQA.java"
  if($LASTEXITCODE){throw 'Android test compile failed'}
  node "$PSScriptRoot/run.cjs" android
  if($LASTEXITCODE){throw 'Android test failed'}
} finally {Pop-Location}
