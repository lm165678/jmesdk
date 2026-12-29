# Windows desktop release recipe. Does not invoke Gradle or build the SDK.
param(
    [Parameter(Mandatory=$true)][string]$ZigRoot,
    [string]$Python = "python",
    [string]$CMake = "cmake"
)
$ErrorActionPreference = 'Stop'
$native = $PSScriptRoot
$sdk = (Resolve-Path (Join-Path $native '../../..')).Path
$build = Join-Path $sdk 'build/lightmapper-release'
$zig = Join-Path $ZigRoot 'zig.exe'
if ((& $zig version) -ne '0.14.1') {
    throw 'Use Zig 0.14.1 for the cross targets.'
}
$env:ZIG_GLOBAL_CACHE_DIR = "$build/cache"
$env:ZIG_LOCAL_CACHE_DIR = "$build/cacheloc"
& $CMake -S $native -B "$build/ms" -A x64
if ($LASTEXITCODE -ne 0) { throw 'MSVC configuration failed' }
& $CMake --build "$build/ms" --config Release --parallel 4
if ($LASTEXITCODE -ne 0) { throw 'MSVC build failed' }
& "$build/ms/Release/lightmapper-worker.exe" --check
if ($LASTEXITCODE -ne 0) { throw 'Native GL check failed' }
& $Python "$sdk/tools/tests/radiosity_worker_test.py" "$build/ms/Release/lightmapper-worker.exe"
if ($LASTEXITCODE -ne 0) { throw 'Lightmapper numerical regression failed' }
$out = "$build/stage/windows-x86_64"
New-Item -ItemType Directory -Force -Path $out | Out-Null
Copy-Item -LiteralPath "$build/ms/Release/lightmapper-worker.exe","$build/ms/Release/jme-lightmapper.dll" -Destination $out
foreach ($p in 'linux-x86_64','macos-arm64','windows-arm64','linux-arm64','macos-x86_64') {
    $os,$arch = $p.Split('-')
    $cpu = if ($arch -eq 'arm64') { 'aarch64' } else { 'x86_64' }
    $target = "$cpu-$os"
    $out = "$build/stage/$p"
    New-Item -ItemType Directory -Path $out -Force | Out-Null
    $exe = "lightmapper-worker"
    $flags = @()
    if ($os -eq 'linux') {
        $target += '-gnu.2.28'
        $flags = @('-ldl')
        $lib = "libjme-lightmapper.so"
    } elseif ($os -eq 'windows') {
        $target += '-gnu'
        $exe += '.exe'
        $flags = @('-luser32','-lgdi32','-lopengl32')
        $lib = "jme-lightmapper.dll"
    } else {
        $lib = "libjme-lightmapper.dylib"
    }
    & $zig c++ -target $target -std=c++17 -O2 -DNDEBUG -shared -fvisibility=hidden -s -fno-sanitize=undefined "$native/Worker.cpp" -o "$out/$lib" @flags
    if ($LASTEXITCODE -ne 0) { throw "Shared library build failed for $p" }
    & $zig cc -target $target -O2 -s -fno-sanitize=undefined "$native/Launcher.c" -o "$out/$exe" @flags
    if ($LASTEXITCODE -ne 0) { throw "Worker build failed for $p" }
}
& $Python "$native/package.py" "$build/stage" $ZigRoot
if ($LASTEXITCODE -ne 0) { throw 'Native packaging failed' }
