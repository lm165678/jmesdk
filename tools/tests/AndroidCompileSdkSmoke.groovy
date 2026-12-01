import java.util.zip.ZipFile

// Evaluates the actual template selection code without loading AGP or building an APK.
class GradleException extends RuntimeException {
    GradleException(String message) { super(message) }
}
def root = new File(args[0])
def aar = new File(args[1])
def fixture = new File(args[2])
def template = new File(root, 'jme3-android/src/com/jme3/gde/android/gradle-app/build.gradle').getText('UTF-8')
int begin = template.indexOf('// JME_AAR_COMPILE_SDK_BEGIN')
String selection = template.substring(begin, template.indexOf('android {', begin))
def metadata = new Properties()
new ZipFile(aar).withCloseable { archive ->
    archive.getInputStream(archive.getEntry('META-INF/com/android/build/gradle/aar-metadata.properties')).withCloseable {
        metadata.load(it)
    }
}
int required = metadata.getProperty('minCompileSdk').toInteger()
assert required == 36
def platform = new File(fixture, "platforms/android-${required}/android.jar")
platform.parentFile.mkdirs()
platform.createNewFile()
def game = new Properties()
game.setProperty('compileSdk', '35')
def machine = new Properties()
machine.setProperty('sdk.dir', fixture.absolutePath)
def binding = new Binding([game: game, machine: machine, fileTree: { Map options -> [aar] }])
def shell = new GroovyShell(this.class.classLoader, binding)
assert shell.evaluate(selection + '\nreturn effectiveCompileSdk') == 36
assert game.getProperty('compileSdk') == '35'
assert template.contains("targetSdk = game.getProperty('compileSdk').toInteger()")
assert template.contains('minSdk = 30')
assert platform.delete()
try {
    shell.evaluate(selection + '\nreturn effectiveCompileSdk')
    assert false: 'Missing API36 platform accepted'
} catch (GradleException expected) {
    assert expected.message.contains('Platform 36')
}
println 'ANDROID_AAR_COMPILE_SDK_PASS (real AAR minCompileSdk=36, selected target=35)'
