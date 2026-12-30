# Standalone Windows regression against an existing cluster. The asset stays read-only.
param(
    [Parameter(Mandatory = $true)]
    [string]$GameAssets,
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
if (!$Jdk) {
    throw 'Specify -Jdk or JAVA_HOME.'
}
$assets = (Resolve-Path -LiteralPath $GameAssets).Path.Replace('\', '/')
if (!(Test-Path -LiteralPath "$assets/Scenes/PointShadow240.j3o")) {
    throw 'Expected the PointShadow240 test scene under GameAssets/Scenes.'
}
$sdk = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path.Replace('\', '/')
$out = "$sdk/build/motion-preview-$([guid]::NewGuid().ToString('N'))"
$classes = "$out/classes"
$nodes = "$sdk/jme3-core/src/com/jme3/gde/core/sceneexplorer/nodes"
$sc = "$sdk/jme3-scenecomposer/src/com/jme3/gde/scenecomposer"
$tests = "$sdk/tools/tests"
$utf = [Text.UTF8Encoding]::new($false)
New-Item -ItemType Directory -Path $classes | Out-Null
$roots = @("$sdk/build/cluster/modules", "$sdk/build/cluster/libs", "$sdk/netbeans")
$jars = Get-ChildItem -LiteralPath $roots -Filter '*.jar' -Recurse | Where-Object {
    $_.Name -notmatch '(-sources|-javadoc)\.jar$'
}
$cp = ($jars.FullName -join ';').Replace('\', '/')
$files = @("$nodes/JmeMotionPath.java", "$nodes/JmeMotionPathChildren.java", "$nodes/MotionPathPreview.java",
    "$nodes/JmeVector3f.java", "$nodes/JmeVector3fChildren.java", "$sc/SceneComposerTopComponent.java",
    "$sc/SceneComposerToolController.java", "$tests/MotionMarkerScan.java", "$tests/MotionPathPreviewSmoke.java")
$compile = @('-sourcepath', ('"' + $classes + '"'), '-proc:none', '-encoding', 'UTF-8', '-cp',
    ('"' + $cp + '"'), '-d', ('"' + $classes + '"')) + @($files | ForEach-Object { '"' + $_ + '"' })
[IO.File]::WriteAllLines("$out/compile.args", $compile, $utf)
& "$Jdk/bin/javac.exe" "@$out/compile.args"
if ($LASTEXITCODE -ne 0) {
    throw "Compilation failed in $out"
}
$runtime = @('--enable-native-access=ALL-UNNAMED', '--add-opens=java.base/java.net=ALL-UNNAMED',
    '-Djava.awt.headless=true', '-Dcom.jme3.ExtractNativeLibraries=false', '-cp',
    ('"' + $classes + ';' + $cp + '"'), 'com.jme3.gde.core.sceneexplorer.nodes.MotionPathPreviewSmoke',
    ('"' + $assets + '"'))
[IO.File]::WriteAllLines("$out/run.args", $runtime, $utf)
Write-Output "Isolated classes and diagnostics in $out"
& "$Jdk/bin/java.exe" "@$out/run.args" | Tee-Object -FilePath "$out/run.log"
if ($LASTEXITCODE -ne 0) {
    throw "Motion path preview test failed in $out"
}
