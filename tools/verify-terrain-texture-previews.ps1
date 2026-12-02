# Independent compilation and CPU DDS thumbnail checks; never builds/starts SDK.
$ErrorActionPreference = 'Stop'
$sdkRoot = Split-Path $PSScriptRoot -Parent
Push-Location $sdkRoot
try {
    $jdk = (& "$PSScriptRoot/build-local-sdk.ps1" -Mode jdk | Select-Object -Last 1).Trim()
    $work = Join-Path $sdkRoot ('build/terrain-previews-' + [guid]::NewGuid().ToString('N'))
    $classes = Join-Path $work 'classes'
    New-Item -ItemType Directory -Force $classes | Out-Null
    $jars = @(Get-ChildItem build/cluster,netbeans -Recurse -Filter *.jar) |
        Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$|org-netbeans-core-startup\.jar$' }
    $classpath = ("$classes;$sdkRoot/jme3-texture-tools/build/classes;" + ($jars.FullName -join ';')).Replace('\', '/')
    $sources = @('jme3-terrain-editor/src/com/jme3/gde/terraineditor/TerrainTexturePreviews.java',
        'jme3-core/src/com/jme3/gde/core/properties/preview/TexturePreview.java',
        'tools/tests/TerrainTexturePreviewsSmoke.java')
    $argsFile = Join-Path $work 'compile.args'
    $compileArgs = @('-encoding', 'UTF-8', '-proc:none', '-cp', ('"' + $classpath + '"'), '-d', ('"' + $classes.Replace('\', '/') + '"')) +
        $sources
    [IO.File]::WriteAllLines($argsFile, $compileArgs, (New-Object Text.UTF8Encoding $false))
    & "$jdk/bin/javac.exe" "@$argsFile"
    if ($LASTEXITCODE -ne 0) { throw 'Preview diagnostic compilation failed' }
    $runFile = Join-Path $work 'run.args'
    $javaArgs = @(('"-Dterrain.test.tools=' + $sdkRoot.Replace('\', '/') + '/jme3-texture-tools/release/texture-tools"'),
        '-cp', ('"' + $classpath + '"'), 'com.jme3.gde.terraineditor.TerrainTexturePreviewsSmoke',
        ('"' + $sdkRoot.Replace('\', '/') + '/jme3-terrain-editor/src/com/jme3/gde/terraineditor/templates/materials"'))
    [IO.File]::WriteAllLines($runFile, $javaArgs, (New-Object Text.UTF8Encoding $false))
    & "$jdk/bin/java.exe" "@$runFile"
    if ($LASTEXITCODE -ne 0) { throw 'Concurrent DDS preview check failed' }
} finally {
    Pop-Location
}
