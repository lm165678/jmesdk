param([switch]$SkipNative)
$ErrorActionPreference = 'Stop'
$sdkRoot = Split-Path $PSScriptRoot -Parent
Push-Location $sdkRoot
try {
    # Only resolve the JDK; this does not build or start the SDK.
    $jdk = (& "$PSScriptRoot/build-local-sdk.ps1" -Mode jdk | Select-Object -Last 1).Trim()
    $work = Join-Path $sdkRoot ('build/terrain-templates-' + [guid]::NewGuid().ToString('N'))
    $classes = Join-Path $work 'classes'
    New-Item -ItemType Directory -Force $classes | Out-Null
    $jars = @(
        Get-ChildItem jme3-core-baselibs/release -Recurse -Filter *.jar
        Get-ChildItem jme3-core-libraries/release -Recurse -Filter *.jar
        Get-ChildItem build/cluster/modules -Recurse -Filter *.jar
        Get-ChildItem netbeans -Recurse -Filter *.jar
    ) | Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$|org-netbeans-core-startup\.jar$' }
    $classpath = ("$classes;$sdkRoot/jme3-terrain-editor/src;" + ($jars.FullName -join ';')).Replace('\', '/')
    $sources = @('AddTerrainAction', 'CreateTerrainVisualPanel1', 'CreateTerrainWizardPanel1', 'CreateTerrainVisualPanel2', 'CreateTerrainWizardPanel2',
        'TerrainEditorController', 'TerrainEditorTopComponent', 'TerrainTemplate', 'TerrainPbrSettings',
        'TerrainMaterialSupport', 'TerrainTexturePreviews', 'TerrainSurfaceSettings', 'TerrainMaterialSettingsEdit') | ForEach-Object { "jme3-terrain-editor/src/com/jme3/gde/terraineditor/$_.java" }
    $sources += @('tools/tests/TerrainSurfaceSettingsSmoke.java', 'tools/tests/TerrainTemplateUiSmoke.java', 'tools/tests/TerrainTemplatesSmoke.java', 'tools/tests/AdvancedTerrainSmoke.java', 'tools/tests/TerrainTemplateMipSmoke.java')
    $engineRoot = Join-Path (Split-Path $sdkRoot -Parent) 'jmonkeyengine'
    if (!(Test-Path $engineRoot)) { $engineRoot = Join-Path (Split-Path $sdkRoot -Parent) 'JMESources' }
    $arraySource = Join-Path $engineRoot 'jme3-terrain/src/main/java/com/jme3/terrain/TerrainTextureArray.java'
    if (Test-Path $arraySource) { $sources += $arraySource }
    $classpath = ("$classes;$engineRoot/jme3-terrain/src/main/resources;$sdkRoot/jme3-terrain-editor/src;" + ($jars.FullName -join ';')).Replace('\', '/')
    $compileArgs = @('-encoding', 'UTF-8', '-proc:none', '-cp', ('"' + $classpath + '"'),
        '-d', ('"' + $classes.Replace('\', '/') + '"'))
    $compileArgs += $sources | ForEach-Object { '"' + $_.Replace('\', '/') + '"' }
    $argFile = Join-Path $work 'compile.args'
    [IO.File]::WriteAllLines($argFile, $compileArgs, (New-Object Text.UTF8Encoding $false))
    & "$jdk/bin/javac.exe" "@$argFile"
    if ($LASTEXITCODE -ne 0) { throw 'Template diagnostic compilation failed.' }
    foreach ($entry in @('TerrainSurfaceSettingsSmoke', 'TerrainTemplateUiSmoke', 'TerrainTemplateMipSmoke', 'TerrainTemplatesSmoke', 'AdvancedTerrainSmoke')) {
        if ($SkipNative -and $entry -in @('TerrainTemplatesSmoke', 'AdvancedTerrainSmoke')) { continue }
        $runArgs = Join-Path $work "$entry.args"
        $javaArgs = @('-ea', '--enable-native-access=ALL-UNNAMED', '--add-opens=java.base/java.net=ALL-UNNAMED',
            '-cp', ('"' + $classpath + '"'), "com.jme3.gde.terraineditor.$entry",
            ('"' + $work.Replace('\', '/') + '"'))
        [IO.File]::WriteAllLines($runArgs, $javaArgs, (New-Object Text.UTF8Encoding $false))
        & "$jdk/bin/java.exe" "@$runArgs"
        if ($LASTEXITCODE -ne 0) { throw "Template check failed: $entry" }
    }
    Write-Output "Template diagnostic results: $work"
} finally {
    Pop-Location
}
