param([string]$Jdk, [switch]$SkipDialog)
$ErrorActionPreference = 'Stop'
$sdkRoot = Split-Path $PSScriptRoot -Parent
$engineRoot = Join-Path (Split-Path $sdkRoot -Parent) 'jmonkeyengine'
if (!(Test-Path $engineRoot)) {
    $engineRoot = Join-Path (Split-Path $sdkRoot -Parent) 'JMESources'
}
if (!$Jdk) {
    $Jdk = (& "$PSScriptRoot/build-local-sdk.ps1" -Mode jdk | Select-Object -Last 1).Trim()
}
$work = Join-Path $sdkRoot ('build/terrain-detail-' + [guid]::NewGuid().ToString('N'))
$classes = Join-Path $work 'classes'
New-Item -ItemType Directory -Force $classes | Out-Null
# Requires a compiled matching engine, not an SDK product build.
$jars = @(
    Get-ChildItem "$sdkRoot/jme3-core-baselibs/release" -Recurse -Filter *.jar
    Get-ChildItem "$sdkRoot/jme3-core-libraries/release" -Recurse -Filter *.jar
    Get-ChildItem "$sdkRoot/build/cluster/modules" -Recurse -Filter *.jar
    Get-ChildItem "$sdkRoot/netbeans" -Recurse -Filter *.jar
) | Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' }
$roots = @($classes, "$engineRoot/jme3-core/build/classes/java/main",
    "$engineRoot/jme3-terrain/build/classes/java/main", "$engineRoot/jme3-terrain/src/main/resources",
    "$sdkRoot/jme3-core/src", "$sdkRoot/jme3-terrain-editor/src")
$classpath = (($roots + $jars.FullName) -join ';').Replace('\', '/')
$sources = @('TerrainMaterialSupport', 'TerrainMaterialSettingsEdit', 'TerrainSurfaceSettings',
    'TerrainMicroDetailGenerator', 'TerrainMicroDetailTool') | ForEach-Object {
    "$sdkRoot/jme3-terrain-editor/src/com/jme3/gde/terraineditor/$_.java"
}
$sources += "$sdkRoot/tools/tests/TerrainSurfaceSettingsSmoke.java"
$sources += "$sdkRoot/tools/tests/TerrainMicroDetailSmoke.java"
$sources += "$sdkRoot/tools/tests/TerrainMicroDetailDialogSmoke.java"
$argFile = Join-Path $work 'compile.args'
$arguments = @('-encoding', 'UTF-8', '-proc:none', '-cp', ('"' + $classpath + '"'),
    '-d', ('"' + $classes.Replace('\', '/') + '"'))
$arguments += $sources | ForEach-Object { '"' + $_.Replace('\', '/') + '"' }
[IO.File]::WriteAllLines($argFile, $arguments, (New-Object Text.UTF8Encoding $false))
& "$Jdk/bin/javac.exe" "@$argFile"
if ($LASTEXITCODE -ne 0) {
    throw 'Terrain detail diagnostic compilation failed.'
}
$tests = @('TerrainSurfaceSettingsSmoke', 'TerrainMicroDetailSmoke')
if (!$SkipDialog) {
    $tests += 'TerrainMicroDetailDialogSmoke'
}
foreach ($test in $tests) {
    $runFile = Join-Path $work ($test + '.args')
    $arguments = @('--enable-native-access=ALL-UNNAMED', '-cp', ('"' + $classpath + '"'),
        "com.jme3.gde.terraineditor.$test", ('"' + $work.Replace('\', '/') + '/assets"'))
    [IO.File]::WriteAllLines($runFile, $arguments, (New-Object Text.UTF8Encoding $false))
    & "$Jdk/bin/java.exe" "@$runFile"
    if ($LASTEXITCODE -ne 0) {
        throw "Terrain diagnostic failed: $test"
    }
}
Write-Output "Terrain detail checks passed. Output: $work"
