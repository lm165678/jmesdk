param([switch]$SkipNative)
$ErrorActionPreference = 'Stop'
$sdkRoot = Split-Path $PSScriptRoot -Parent
Push-Location $sdkRoot
try {
    $jdk = (& "$PSScriptRoot/build-local-sdk.ps1" -Mode jdk | Select-Object -Last 1).Trim()
    $work = Join-Path $sdkRoot ('build/terrain-workspace-' + [guid]::NewGuid().ToString('N'))
    $classes = Join-Path $work 'classes'
    New-Item -ItemType Directory -Force $classes | Out-Null
    # Engine exports precede SDK/NetBeans libraries. Exclude source JARs so javac
    # cannot silently compile stale engine sources into the diagnostic output.
    $jars = @(
        Get-ChildItem jme3-core-baselibs/release -Recurse -Filter *.jar
        Get-ChildItem jme3-core-libraries/release -Recurse -Filter *.jar
        Get-ChildItem build/cluster/modules -Recurse -Filter *.jar
        Get-ChildItem netbeans -Recurse -Filter *.jar
    ) | Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' }
    $classpath = ($jars.FullName -join ';').Replace('\', '/')
    $sources = @(
        'jme3-core/src/com/jme3/gde/core/scene/SceneComposerOpener.java'
        'jme3-core/src/com/jme3/gde/core/scene/TerrainEditorOpener.java'
        'jme3-core/src/com/jme3/gde/core/scene/controller/SceneToolController.java'
        'jme3-core/src/com/jme3/gde/core/assets/ModelTexturePreparation.java'
        'jme3-scenecomposer/src/com/jme3/gde/scenecomposer/ReturnToSceneComposer.java'
        'tools/tests/TerrainWorkspaceUiSmoke.java'
        'tools/tests/TerrainWorkspaceNativeSmoke.java'
        'tools/tests/PhysicsPanelLayoutSmoke.java'
    )
    $sources += (Get-ChildItem jme3-terrain-editor/src -Recurse -Filter *.java).FullName
    $engineRoot = Join-Path (Split-Path $sdkRoot -Parent) 'jmonkeyengine'
    if (!(Test-Path $engineRoot)) { $engineRoot = Join-Path (Split-Path $sdkRoot -Parent) 'JMESources' }
    $arraySource = Join-Path $engineRoot 'jme3-terrain/src/main/java/com/jme3/terrain/TerrainTextureArray.java'
    if (Test-Path $arraySource) { $sources += $arraySource }
    $compileArgs = @('-encoding', 'UTF-8', '-proc:none', '-cp', ('"' + $classpath + '"'),
        '-d', ('"' + $classes.Replace('\', '/') + '"'))
    $compileArgs += $sources | ForEach-Object { '"' + $_.Replace('\', '/') + '"' }
    $argFile = Join-Path $work 'compile.args'
    $compileArgs | Set-Content -LiteralPath $argFile -Encoding utf8
    & "$jdk/bin/javac.exe" "@$argFile"
    if ($LASTEXITCODE -ne 0) { throw 'Terrain diagnostic compilation failed.' }
    $serviceArgs = Join-Path $work 'services.args'
    @('-encoding', 'UTF-8', '-proc:only', '-processor', 'org.netbeans.modules.openide.util.ServiceProviderProcessor',
        '-cp', ('"' + ($classes + ';' + $classpath).Replace('\', '/') + '"'),
        '-d', ('"' + $classes.Replace('\', '/') + '"'),
        'jme3-scenecomposer/src/com/jme3/gde/scenecomposer/ReturnToSceneComposer.java',
        'jme3-terrain-editor/src/com/jme3/gde/terraineditor/SceneTerrainEditorOpener.java') |
        Set-Content -LiteralPath $serviceArgs -Encoding utf8
    & "$jdk/bin/javac.exe" "@$serviceArgs"
    if ($LASTEXITCODE -ne 0) { throw 'Editor bridge service registration failed.' }
    $runtime = "$classes;$sdkRoot/jme3-terrain-editor/src;$classpath"
    $uiArgs = Join-Path $work 'ui.args'
    @('-cp', ('"' + $runtime.Replace('\', '/') + '"'),
        'com.jme3.gde.terraineditor.TerrainWorkspaceUiSmoke',
        ('"' + $work.Replace('\', '/') + '/ui"')) | Set-Content -LiteralPath $uiArgs -Encoding utf8
    & "$jdk/bin/java.exe" "@$uiArgs"
    if ($LASTEXITCODE -ne 0) { throw 'Terrain UI check failed.' }
    if (!$SkipNative) {
        $nativeArgs = Join-Path $work 'native.args'
        @('-ea', '--enable-native-access=ALL-UNNAMED',
            '--add-opens=java.base/java.net=ALL-UNNAMED',
            ('"-Djme.sdk.nativeDirectory=' + $sdkRoot.Replace('\', '/') + '/jme3-core-baselibs/release/native-libs"'),
            '-Djava.util.prefs.PreferencesFactory=com.jme3.gde.scenecomposer.PhysicsPanelLayoutSmoke$MemoryPreferencesFactory',
            '-cp', ('"' + $runtime.Replace('\', '/') + '"'),
            'com.jme3.gde.terraineditor.TerrainWorkspaceNativeSmoke',
            ('"' + $work.Replace('\', '/') + '"')) | Set-Content -LiteralPath $nativeArgs -Encoding utf8
        & "$jdk/bin/java.exe" "@$nativeArgs"
        if ($LASTEXITCODE -ne 0) { throw 'Terrain native check failed.' }
    }
    Write-Output "Terrain diagnostic results: $work"
} finally {
    Pop-Location
}
