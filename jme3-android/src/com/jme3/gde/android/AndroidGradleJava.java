package com.jme3.gde.android;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.openide.util.NbPreferences;

/** Locates a JDK compatible with the Android project's Gradle wrapper. */
public final class AndroidGradleJava {
    private AndroidGradleJava() {
    }

    public static String configuredPath() {
        return NbPreferences.forModule(AndroidGradleJava.class).get("android_gradle_java_home", "").strip();
    }

    public static void savePath(String value) {
        NbPreferences.forModule(AndroidGradleJava.class).put("android_gradle_java_home", value.strip());
    }

    /** Publishes the machine configuration used by the desktop Ant Build action. */
    public static void saveBuildEnvironment() throws IOException {
        Path file = Path.of(System.getProperty("user.home"), ".jme-sdk", "android.properties");
        String configuredSdk = AndroidSdk.configuredPath();
        if (configuredSdk.isBlank()) {
            Files.deleteIfExists(file);
            return;
        }
        Path sdk = AndroidSdk.path(configuredSdk, "Android SDK folder");
        AndroidSdk installed = AndroidSdk.inspect(configuredSdk);
        installed.checkBuildTools();
        Path javaHome = locate(sdk, configuredPath());
        Properties settings = new Properties();
        settings.setProperty("jme.android.sdk.dir", sdk.toString());
        settings.setProperty("jme.java.home", javaHome.toString());
        settings.setProperty("jme.android.build.tools", installed.buildTools());
        String zip = AndroidGradleDistribution.configuredPath();
        AndroidGradleDistribution.validate(zip);
        settings.setProperty("jme.android.gradle.zip", zip);
        settings.setProperty("jme.android.gradle.url", zip.isBlank() ? ""
                : AndroidSdk.path(zip, "Local Gradle ZIP").toUri().toASCIIString());
        Files.createDirectories(file.getParent());
        AndroidGradleProject.saveProperties(file, settings);
    }

    public static Path locate(Path sdk, String configured) throws IOException {
        if (!configured.isBlank()) {
            Path selected = AndroidSdk.path(configured, "Android Gradle JDK folder");
            if (compatible(selected)) {
                return selected;
            }
            throw new IOException("Gradle 8.13 requires JDK 17–23. Choose a compatible JDK in Options > Mobile.");
        }

        var choices = new ArrayList<Path>();
        String javaHome = System.getenv("JAVA_HOME");
        if (javaHome != null && !javaHome.isBlank()) {
            choices.add(AndroidSdk.path(javaHome, "JAVA_HOME"));
        }
        choices.add(Path.of(System.getProperty("java.home")));
        if (sdk.getParent() != null) {
            for (String name : List.of("JDK17", "jdk-17", "JDK21", "jdk-21", "Android Studio/jbr")) {
                choices.add(sdk.getParent().resolve(name));
            }
        }
        String programFiles = System.getenv("ProgramFiles");
        if (programFiles != null && !programFiles.isBlank()) {
            choices.add(Path.of(programFiles, "Android", "Android Studio", "jbr"));
        }
        choices.add(Path.of("/Applications/Android Studio.app/Contents/jbr/Contents/Home"));
        choices.add(Path.of("/opt/android-studio/jbr"));
        choices.add(Path.of("/usr/lib/jvm/java-17-openjdk-amd64"));
        for (Path candidate : choices) {
            if (compatible(candidate)) {
                return candidate.toAbsolutePath().normalize();
            }
        }
        throw new IOException("Select JDK 17–23 or the Android Studio JDK in Options > Mobile.");
    }

    private static boolean compatible(Path dir) {
        if (!Files.isRegularFile(dir.resolve("bin/java")) && !Files.isRegularFile(dir.resolve("bin/java.exe"))) {
            return false;
        }
        try (InputStream input = Files.newInputStream(dir.resolve("release"))) {
            Properties release = new Properties();
            release.load(input);
            var version = java.util.regex.Pattern.compile("^\"?(\\d+)").matcher(release.getProperty("JAVA_VERSION", ""));
            if (version.find()) {
                int major = Integer.parseInt(version.group(1));
                return major >= 17 && major <= 23;
            }
        } catch (IOException missingReleaseFile) {
            return false;
        }
        return false;
    }
}
