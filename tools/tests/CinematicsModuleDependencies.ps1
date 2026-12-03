param(
    [Parameter(Mandatory = $true)][string]$JdkHome,
    [Parameter(Mandatory = $true)][string]$OutputDirectory
)
# Compile against declared module dependencies, not the entire installed platform.
$ErrorActionPreference = 'Stop'
$sdkRoot = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$classes = Join-Path $OutputDirectory ([guid]::NewGuid().ToString('N'))
New-Item $classes -ItemType Directory -Force | Out-Null
[xml]$project = Get-Content "$sdkRoot/jme3-cinematics/nbproject/project.xml"
$jars = @()
foreach ($dependency in $project.project.configuration.data.'module-dependencies'.dependency) {
    $name = $dependency.'code-name-base'.Replace('.', '-') + '.jar'
    $matches = @(Get-ChildItem "$sdkRoot/build/cluster/modules", "$sdkRoot/netbeans" -Recurse -Filter $name |
        Where-Object { $_.FullName -notmatch 'ant.nblib' })
    if (-not $matches) {
        throw "Missing declared module dependency: $name"
    }
    $jars += $matches[0].FullName
}
# These two directly declared library modules expose their bundled engine JARs.
foreach ($module in @('jme3-core-baselibs', 'jme3-core-libraries')) {
    [xml]$library = Get-Content "$sdkRoot/$module/nbproject/project.xml"
    foreach ($extension in $library.project.configuration.data.'class-path-extension') {
        $jar = Join-Path "$sdkRoot/$module" $extension.'binary-origin'
        if (-not (Test-Path -LiteralPath $jar)) {
            throw "Missing declared library extension: $jar"
        }
        $jars += $jar
    }
}
$sources = @(Get-ChildItem "$sdkRoot/jme3-cinematics/src" -Recurse -Filter '*.java' |
    ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' })
$arguments = @('-encoding', 'UTF-8', '-processor',
    'org.netbeans.modules.openide.awt.ActionProcessor,org.netbeans.modules.openide.util.NbBundleProcessor',
    '-cp', ('"' + ($jars -join ';').Replace('\', '/') + '"'),
    '-d', ('"' + $classes.Replace('\', '/') + '"')) + $sources
$argFile = Join-Path $classes 'compile.args'
[IO.File]::WriteAllLines($argFile, $arguments, [Text.UTF8Encoding]::new($false))
& "$JdkHome/bin/javac.exe" "@$argFile"
if ($LASTEXITCODE -ne 0) {
    throw 'Cinematics declared-dependency compilation failed'
}
$layer = Get-Content "$classes/META-INF/generated-layer.xml" -Raw
if ($layer -notmatch 'OpenMovieAction' -or $layer -notmatch 'jme3model') {
    throw 'Cinematics context-action registration missing'
}
Write-Output 'CINEMATICS_MODULE_DEPENDENCIES_PASS'
