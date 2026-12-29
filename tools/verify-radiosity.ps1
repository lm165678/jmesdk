# Windows x64 isolated diagnostics using an existing SDK cluster. No Gradle or SDK launch.
param(
    [string]$Jdk = $env:JAVA_HOME,
    [string]$GameAssets,
    [switch]$FullSponza,
    [switch]$Playback
)
$ErrorActionPreference = 'Stop'
if (!$Jdk) {
    throw 'Specify -Jdk or JAVA_HOME.'
}
$sdk = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path.Replace('\','/')
$build = "$sdk/build/radiosity-check-$([guid]::NewGuid().ToString('N'))"
$classes = "$build/classes"
$base = "$sdk/jme3-core/src/com/jme3/gde/core"
$sc = "$sdk/jme3-scenecomposer/src/com/jme3/gde/scenecomposer"
$tests = "$sdk/tools/tests"
$bundle = "$sdk/native-bundles/lightmapper"
$utf = [Text.UTF8Encoding]::new($false)
New-Item -ItemType Directory -Path $classes -Force | Out-Null
Write-Output "Diagnostics $build"
$java = "$Jdk/bin/java.exe"
$javac = "$Jdk/bin/javac.exe"
$roots = @("$sdk/build/cluster/modules", "$sdk/build/cluster/libs", "$sdk/netbeans")
$jars = Get-ChildItem -LiteralPath $roots -Filter '*.jar' -Recurse | Where-Object {
    $_.Name -notmatch '(-sources|-javadoc)\.jar$'
}
$cp = ($jars.FullName -join ';').Replace('\','/')
$files = @((Get-ChildItem "$base/scene/lightmapper/*.java").FullName)
$files += @((Get-ChildItem "$tests/Radiosity*.java").FullName)
$files += @("$base/assets/RadiosityFiles.java", "$base/assets/ExternalAssetImport.java",
    "$base/scene/GiPreview.java", "$base/scene/PreviewVulkanTargets.java",
    "$base/assets/ExternalChangeScanner.java", "$base/sceneexplorer/nodes/actions/impl/BakeGiProbeVolumeAction.java",
    "$sc/EditorLightmapPanel.java", "$sc/SceneComposerTopComponent.java",
    "$sc/RadiosityBakePanel.java", "$sc/SceneLightmapRegenEdit.java", "$sc/SceneLightmapEdit.java")
$sample = "$sdk/../jmonkeyengine/jme3-examples/src/main/java/jme3test/light/TestBakedDirectLightmap.java"
if (Test-Path -LiteralPath $sample) {
    $files += $sample
}
$compile = @('-sourcepath', ('"'+$classes+'"'), '-proc:none', '-encoding', 'UTF-8', '-cp',
    ('"'+$cp+'"'), '-d', ('"'+$classes+'"')) + @($files | ForEach-Object { '"' + $_.Replace('\','/') + '"' })
[IO.File]::WriteAllLines("$build/compile.args", $compile, $utf)
& $javac "@$build/compile.args"
if ($LASTEXITCODE -ne 0) {
    throw "Diagnostic javac failed."
}
$runtime = @('--enable-native-access=ALL-UNNAMED', '--add-opens=java.base/java.net=ALL-UNNAMED',
    '-Djava.awt.headless=true', '-Dcom.jme3.ExtractNativeLibraries=false',
    ('"-Dcom.jme3.NativeLibraryExtractionFolder='+$sdk+'/build/cluster/native-libs/windows/x86_64"'),
    ('"-Djme.sdk.xatlas.library='+$sdk+'/native-bundles/windows-x86_64/jme-xatlas.dll"'),
    ('"-Dnetbeans.user='+$build+'/user"'), ('"-Djava.io.tmpdir='+$build+'"'), '-cp', ('"'+$classes+';'+$cp+'"'))
[IO.File]::WriteAllLines("$build/run.args", $runtime, $utf)
function Invoke-RadiosityCheck([string]$id, [string]$clazz, [string[]]$parameters, [string]$marker, [bool]$dual = $false, [bool]$gpuBvh = $false) {
    & $java "@$build/run.args" "-Dradiosity.dual=$dual" "-Dradiosity.gpuBvh=$gpuBvh" $clazz @parameters *> "$build/$id.log"
    if ($LASTEXITCODE -ne 0 -or !(Select-String -Path "$build/$id.log" -Pattern $marker -Quiet)) {
        Get-Content "$build/$id.log" | Select-Object -Last 25
        throw "Failed $id"
    }
    Get-Content "$build/$id.log" | Select-String -Pattern $marker | ForEach-Object { $_.Line }
}
Invoke-RadiosityCheck 'generated' 'com.jme3.gde.core.assets.RadiosityFilesSmoke' @() 'RADIOSITY_FILES_PASS'
$class = 'com.jme3.gde.core.scene.lightmapper.Radiosity'
Invoke-RadiosityCheck 'white' ($class+'Smoke') @($bundle) 'PASS receivers'
Invoke-RadiosityCheck 'uv0' ($class+'UvSmoke') @() 'MISSING_UV0_PASS'
Invoke-RadiosityCheck 'terrain' ($class+'TerrainSmoke') @($bundle) 'TERRAIN_LIGHTING_PASS'
Invoke-RadiosityCheck 'cancellation' ($class+'CancellationSmoke') @($bundle) 'CANCEL_PASS'
Invoke-RadiosityCheck 'options' 'com.jme3.gde.scenecomposer.RadiosityOptionsSmoke' @() 'GL_SOFTEN_OPTIONS_PASS'
Invoke-RadiosityCheck 'clear' 'com.jme3.gde.scenecomposer.RadiosityClearSmoke' @() 'CLEAR_UNDO_REDO_PASS'
if (Test-Path -LiteralPath $sample) {
    Invoke-RadiosityCheck 'shadow' 'jme3test.light.TestBakedDirectLightmap' @() 'BAKED_DIRECT_LIGHTMAP_PASS'
}
function Get-RadiosityResult([string]$id) {
    return ((Select-String -Path "$build/$id.log" -Pattern 'Receivers \d+ directory ' | Select-Object -First 1).Line -split 'directory ')[1]
}
if ($GameAssets) {
    Invoke-RadiosityCheck 'single' ($class+'Smoke') @($bundle,$GameAssets,'sample') 'PASS receivers'
    Invoke-RadiosityCheck 'dual' ($class+'Smoke') @($bundle,$GameAssets,'sample') 'PASS receivers' $true
    $first = (Get-FileHash -Path "$(Get-RadiosityResult 'single')/cache/*.dat").Hash
    $second = (Get-FileHash -Path "$(Get-RadiosityResult 'dual')/cache/*.dat").Hash
    if (!$first -or $first -ne $second) {
        throw "Single/dual raw transport mismatch $first vs $second"
    }
    Write-Output "Sponza matched $first"
    Invoke-RadiosityCheck 'gpu-bvh' ($class+'Smoke') @($bundle,$GameAssets,'sample') 'PASS receivers' $false $true
    if ($FullSponza) {
        Invoke-RadiosityCheck 'full' ($class+'Smoke') @($bundle,$GameAssets) 'PASS receivers'
    }
}
if ($Playback) {
    $folder = Get-RadiosityResult 'white'
    foreach ($state in 'false','true') {
        Invoke-RadiosityCheck "visual-$state" ($class+'Visual') @($folder,"$build/visual-$state",$state) 'VISUAL_PASS'
    }
}
