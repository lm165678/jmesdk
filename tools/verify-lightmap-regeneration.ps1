param(
    [string]$EngineRoot = (Join-Path $PSScriptRoot '../../jmonkeyengine'),
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$NativeTarget = 'windows-x86_64'
)
$ErrorActionPreference = 'Stop'
$sdkRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$EngineRoot = (Resolve-Path $EngineRoot).Path
$testRoot = Join-Path $EngineRoot 'build/lightmap-regen'
New-Item -ItemType Directory -Force -Path $testRoot | Out-Null
$classes = Join-Path $testRoot 'sdk-regression-classes'
$jars = @(Get-ChildItem -LiteralPath (Join-Path $sdkRoot 'build/cluster'), (Join-Path $sdkRoot 'netbeans') -Recurse -Filter '*.jar' | ForEach-Object { $_.FullName })
if ($jars.Count -eq 0) {
    throw 'Build the SDK with the matching exported engine before running this isolated test.'
}
$classpath = $jars -join [IO.Path]::PathSeparator
$javac = if ($JavaHome) { Join-Path $JavaHome 'bin/javac.exe' } else { (Get-Command javac).Source }
$java = if ($JavaHome) { Join-Path $JavaHome 'bin/java.exe' } else { (Get-Command java).Source }
$utf8 = New-Object Text.UTF8Encoding($false)
$compileFile = Join-Path $testRoot 'sdk-regression-compile.args'
$sourceFile = Join-Path $sdkRoot 'tools/tests/LightmapRegenerationSmoke.java'
[IO.File]::WriteAllLines($compileFile, @('-encoding', 'UTF-8', '-proc:none', '-cp', ('"' + $classpath.Replace('\','/') + '"'), '-d', ('"' + $classes.Replace('\','/') + '"'), ('"' + $sourceFile.Replace('\','/') + '"')), $utf8)
& $javac "@$compileFile"
if ($LASTEXITCODE -ne 0) { throw 'Targeted regression compilation failed; use JDK 25 and the matching SDK/engine.' }
$nativeArch = $NativeTarget -replace '^windows-', ''
$nativeDir = Join-Path $sdkRoot ("build/cluster/native-libs/windows/$nativeArch")
$xatlas = Join-Path $sdkRoot ("native-bundles/$NativeTarget/jme-xatlas.dll")
$runFile = Join-Path $testRoot 'sdk-regression-run.args'
[IO.File]::WriteAllLines($runFile, @('--enable-native-access=ALL-UNNAMED', '--add-opens=java.base/java.net=ALL-UNNAMED', '-Djava.awt.headless=true', '-Dcom.jme3.ExtractNativeLibraries=false', ('"-Dcom.jme3.NativeLibraryExtractionFolder=' + $nativeDir.Replace('\','/') + '"'), ('"-Djme.sdk.xatlas.library=' + $xatlas.Replace('\','/') + '"'), ('"-Dnetbeans.user=' + (Join-Path $testRoot 'user').Replace('\','/') + '"'), '-cp', ('"' + ($classes + [IO.Path]::PathSeparator + $classpath).Replace('\','/') + '"'), 'com.jme3.gde.scenecomposer.LightmapRegenerationSmoke'), $utf8)
Push-Location $EngineRoot
try {
    & $java "@$runFile"
    if ($LASTEXITCODE -ne 0) { throw 'Lightmap/preview native regression failed.' }
} finally {
    Pop-Location
}
