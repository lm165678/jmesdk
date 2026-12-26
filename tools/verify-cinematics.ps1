param(
    [string]$EngineRoot = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) 'jmonkeyengine'),
    [string]$JdkHome = $env:JAVA_HOME,
    [switch]$Native,
    [switch]$Ui,
    [ValidateSet('OpenGL','Vulkan')][string]$Backend,
    [string]$NativeLibraryDirectory = ''
)
# Isolated compilation and diagnostics only; never builds or launches the SDK.
$ErrorActionPreference = 'Stop'
$sdkRoot = Split-Path -Parent $PSScriptRoot
if (-not $JdkHome) {
    $JdkHome = Split-Path -Parent (Split-Path -Parent (Get-Command javac.exe).Source)
}
$outDir = Join-Path $EngineRoot 'build/cinematics-check'
$classes = Join-Path $outDir 'verified-classes'
New-Item $classes -ItemType Directory -Force | Out-Null
& "$PSScriptRoot/tests/CinematicsModuleDependencies.ps1" -JdkHome $JdkHome `
    -OutputDirectory (Join-Path $outDir 'module-dependencies')
$jars = @(Get-ChildItem "$sdkRoot/build/cluster", "$sdkRoot/netbeans" -Recurse -Filter '*.jar' |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } | ForEach-Object { $_.FullName })
$classpath = (@($classes, "$sdkRoot/jme3-core/src") + $jars) -join ';'
$sources = @(Get-ChildItem "$sdkRoot/jme3-cinematics/src/com/jme3/gde/cinematics" -Filter '*.java' |
    ForEach-Object { $_.FullName }) + @("$sdkRoot/tools/tests/CinematicsSmoke.java", "$sdkRoot/tools/tests/CinematicsUiSmoke.java",
        "$sdkRoot/tools/tests/CinematicsPathSmoke.java")
$compileArgs = @('-encoding', 'UTF-8', '-processor',
    'org.netbeans.modules.openide.awt.ActionProcessor,org.netbeans.modules.openide.util.NbBundleProcessor',
    '-cp', ('"' + $classpath + '"'), '-d', ('"' + $classes + '"')) + @($sources | ForEach-Object { '"' + $_ + '"' })
$compileFile = Join-Path $outDir 'verified-compile.args'
[IO.File]::WriteAllLines($compileFile, @($compileArgs | ForEach-Object { $_.Replace('\', '/') }))
& "$JdkHome/bin/javac.exe" "@$compileFile"
if ($LASTEXITCODE -ne 0) { throw 'Cinematics compilation/registration failed' }
$generated = Get-Content (Join-Path $classes 'META-INF/generated-layer.xml') -Raw
if ($generated -notmatch 'OpenMovieAction' -or $generated -notmatch 'jme3model') {
    throw 'Cinematics model context action registration missing'
}
$runtime = @('--enable-native-access=ALL-UNNAMED', '--add-opens=java.base/java.nio=ALL-UNNAMED',
    '--add-opens=java.base/sun.nio.ch=ALL-UNNAMED', '-cp', ('"' + $classpath + '"'))
if ($Backend) {
    $runtime += "-Djme.sdk.previewRGI=$Backend"
}
if ($NativeLibraryDirectory) {
    $runtime += @('-Dcom.jme3.ExtractNativeLibraries=false',
        ('"-Dcom.jme3.NativeLibraryExtractionFolder=' + $NativeLibraryDirectory + '"'))
}
$runArgs = $runtime + @('com.jme3.gde.cinematics.CinematicsSmoke', ('"' + (Join-Path $outDir 'test') + '"'))
if ($Native) { $runArgs += '--native' }
$runFile = Join-Path $outDir 'verified-run.args'
[IO.File]::WriteAllLines($runFile, @($runArgs | ForEach-Object { $_.Replace('\', '/') }))
& "$JdkHome/bin/java.exe" "@$runFile"
if ($LASTEXITCODE -ne 0) { throw "Cinematics evaluation/output check failed (exit $LASTEXITCODE)" }
if ($Ui) {
    $uiArgs = $runtime + @('com.jme3.gde.cinematics.CinematicsUiSmoke', ('"' + (Join-Path $outDir 'ui') + '"'))
    $uiFile = Join-Path $outDir 'verified-ui.args'
    [IO.File]::WriteAllLines($uiFile, @($uiArgs | ForEach-Object { $_.Replace('\', '/') }))
    & "$JdkHome/bin/java.exe" "@$uiFile"
    if ($LASTEXITCODE -ne 0) { throw 'Cinematics UI check failed' }
}
