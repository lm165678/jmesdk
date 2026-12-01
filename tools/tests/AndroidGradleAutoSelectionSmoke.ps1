param(
    [string]$Jdk = 'C:\Users\JohnKkk\.gradle\jdks\eclipse_adoptium-25-amd64-windows.2'
)
$ErrorActionPreference = 'Stop'
$sdkRoot = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$fixture = Join-Path $sdkRoot ('build/android-auto-selection/' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force "$fixture/android/gradle/wrapper", "$fixture/home/.jme-sdk" | Out-Null
$wrapper = "$fixture/android/gradle/wrapper/gradle-wrapper.properties"
Copy-Item "$sdkRoot/jme3-android/src/com/jme3/gde/android/gradle-app/gradle/wrapper/gradle-wrapper.properties" $wrapper
$targets = Get-Content "$sdkRoot/jme3-android/src/com/jme3/gde/android/mobile-gradle-targets.xml" -Raw
Set-Content "$fixture/build.xml" ('<project basedir=".">' + $targets + '<target name="smoke" depends="-jme-gradle-local,-jme-gradle-restore"/></project>') -Encoding utf8
$settings = "$fixture/home/.jme-sdk/android.properties"
$java = "$Jdk/bin/java.exe"
$ant = "$sdkRoot/netbeans/extide/ant/lib/*"
function Invoke-Selection([bool]$Success = $true, [string]$Enabled = 'true') {
    $result = & $java -cp $ant org.apache.tools.ant.Main -f "$fixture/build.xml" `
        "-Duser.home=$fixture/home" "-Dmobile.android.enabled=$Enabled" `
        'smoke' 2>&1
    if (($LASTEXITCODE -eq 0) -ne $Success) {
        throw ($result -join "`n")
    }
}
function Save-Selection([string]$Zip) {
    $uri = if ($Zip) { ([uri]$Zip).AbsoluteUri } else { '' }
    $path = $Zip.Replace('\', '/')
    Set-Content $settings "jme.android.gradle.zip=$path`njme.android.gradle.url=$uri" -Encoding ascii
}
$baseline = Get-Content $wrapper -Raw
$zipA = Join-Path $fixture 'first archive.zip'
$zipB = Join-Path $fixture 'second archive.zip'
New-Item -ItemType File $zipA, $zipB | Out-Null
Save-Selection $zipA
Invoke-Selection
if ((Get-Content $wrapper -Raw) -notmatch 'first%20archive.zip') { throw 'Initial global ZIP not applied' }
Save-Selection $zipB
Invoke-Selection
if ((Get-Content $wrapper -Raw) -notmatch 'second%20archive.zip') { throw 'Changed global ZIP not applied' }
Save-Selection ''
Invoke-Selection
$restored = Get-Content $wrapper -Raw
if ($restored -notmatch 'services.gradle.org/distributions/gradle-8.13-all.zip' -or
        $restored -match 'jme.sdk.originalDistributionUrl') { throw 'Original URL not restored' }
Save-Selection (Join-Path $fixture 'missing.zip')
$beforeFailure = Get-Content $wrapper -Raw
Invoke-Selection $false
if ((Get-Content $wrapper -Raw) -ne $beforeFailure) { throw 'Missing ZIP modified Wrapper' }
Invoke-Selection $true 'false'
if ((Get-Content $wrapper -Raw) -ne $beforeFailure) { throw 'Disabled deployment modified Wrapper' }
Write-Output 'ANDROID_GRADLE_AUTO_SELECTION_PASS'
