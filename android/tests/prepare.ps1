param([string]$Maven='mvn')
$ErrorActionPreference='Stop'
$work=[System.IO.Path]::GetFullPath("$PSScriptRoot\..\..\.tmp\android-check")
$libs="$work\libs"
New-Item -ItemType Directory -Path $libs -Force | Out-Null
if (!(Test-Path "$libs\robolectric-4.14.1.jar") -or !(Test-Path "$libs\junit-4.13.2.jar")) {
    & $Maven -f "$PSScriptRoot\pom.xml" org.apache.maven.plugins:maven-dependency-plugin:3.7.1:copy-dependencies "-DoutputDirectory=$libs"
    if($LASTEXITCODE){throw 'Maven dependency resolution failed'}
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach($aar in Get-ChildItem -LiteralPath $libs -Filter *.aar) {
    $archive=[System.IO.Compression.ZipFile]::OpenRead($aar.FullName)
    try {
        $classes=$archive.GetEntry("classes.jar")
        if ($classes) {
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($classes, "$libs\$($aar.BaseName).jar", $true)
        }
    } finally {$archive.Dispose()}
}
function Get-TestDependency([string]$path, [string]$name, [string]$sha) {
    $local="$work\$name"
    if (!(Test-Path -LiteralPath $local)) {
        Invoke-WebRequest -UseBasicParsing -Uri "https://repo.maven.apache.org/maven2/$path" -OutFile $local
    }
    if((Get-FileHash -LiteralPath $local -Algorithm SHA256).Hash -ne $sha){throw "Unexpected package hash for $name"}
}
$version="15-robolectric-12650502-i7"
$android="android-all-instrumented-$version.jar"
Get-TestDependency "org/robolectric/android-all-instrumented/$version/$android" $android "33C2D7CC4186D4605269D5D411FA1818972C5B30A9F70BFBBD3D430B076AF52F"
Get-TestDependency "org/json/json/20240303/json-20240303.jar" "qa-json.jar" "3CF6CD6892E32E2B4C1C39E0F52F5248A2F5B37646FDFBB79A66B46B618414ED"
