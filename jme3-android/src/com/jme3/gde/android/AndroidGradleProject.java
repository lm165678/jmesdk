package com.jme3.gde.android;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.nio.file.StandardCopyOption;
import org.openide.modules.InstalledFileLocator;
import java.util.Properties;

/** Generates a standalone Android app beside a jME game's desktop sources. */
final class AndroidGradleProject {
    private static final String TEMPLATE = "gradle-app/";
    private static final List<String> WRAPPER = List.of("gradlew", "gradlew.bat",
            "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties",
            "gradle/wrapper/LICENSE-gradle.txt");

    private AndroidGradleProject() {
    }

    static Path installedLibraryFolder() throws IOException {
        for (var folder : InstalledFileLocator.getDefault().locateAll("libs", null, false)) {
            Path path = folder.toPath();
            if (Files.isDirectory(path)) {
                try (var files = Files.list(path)) {
                    if (files.anyMatch(p -> p.getFileName().toString().matches("jme3-android-[0-9].*\\.jar")
                            && !p.getFileName().toString().matches(".*-(javadoc|sources|tests)\\.jar"))) {
                        return path;
                    }
                }
            }
        }
        throw new IOException("The SDK installation is missing bundled jME Android libraries.");
    }

    static Path configure(Path project, String sourceFolder, String assetFolder, String applicationId,
            String mainClass, AndroidSdk sdk, int api, Path javaHome, Path libs) throws IOException {
        if (applicationId == null || !applicationId.matches("[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+")) {
            throw new IOException("Enter a lowercase Android application ID, such as com.example.mygame.");
        }
        if (!qualifiedName(mainClass)) {
            throw new IOException("Set the desktop project's jME application main class before exporting.");
        }
        Path sources = projectFolder(project, sourceFolder);
        Path assets = projectFolder(project, assetFolder);
        if (!Files.isRegularFile(sources.resolve(mainClass.replace('.', '/') + ".java"))) {
            throw new IOException("Main class source file was not found in " + sources);
        }
        if (api < 35 || api > 36 || !sdk.platforms().contains(api)) {
            throw new IOException("Install and select Android SDK Platform 35 or 36.");
        }
        sdk.checkBuildTools();
        Path target = project.resolve("android");
        if (Files.exists(target)) {
            if (!Files.isRegularFile(target.resolve(".jme-sdk-android"))) {
                throw new IOException("The android folder is an existing Gradle project and will be preserved.");
            }
            AndroidGradleDistribution.apply(target.resolve("gradle/wrapper/gradle-wrapper.properties"),
                    AndroidGradleDistribution.configuredPath());
            upgradeBuildTemplate(target);
            saveConfiguration(target, project, sources, assets, applicationId, mainClass, sdk, api, javaHome);
            return target;
        }

        String version;
        try (var files = Files.list(libs)) {
            List<String> versions = files.filter(Files::isRegularFile).map(path -> path.getFileName().toString())
                    .filter(name -> name.matches("jme3-android-[0-9].*\\.jar") && !name
                            .matches(".*-(javadoc|sources|tests)\\.jar"))
                    .map(name -> name.substring("jme3-android-".length(), name.length() - 4))
                    .filter(v -> Files.isRegularFile(libs.resolve("jme3-core-" + v + ".jar"))).toList();
            if (versions.size() != 1) {
                throw new IOException("Expected one matching pair of bundled jme3-core and jme3-android binaries.");
            }
            version = versions.getFirst();
        }
        Path nativeAar;
        try (var files = Files.list(libs)) {
            List<Path> artifacts = files.filter(Files::isRegularFile).filter(path -> path.getFileName().toString()
                    .matches("jme3-android-native-.*\\.aar")).toList();
            if (artifacts.size() != 1) {
                throw new IOException("Expected one jme3-android-native AAR in the SDK.");
            }
            nativeAar = artifacts.getFirst();
        }
        Path staging = Files.createTempDirectory(project, ".android-export-");
        try {
            write(staging, "settings.gradle", read("settings.gradle"));
            write(staging, "build.gradle", read("build.gradle"));
            write(staging, "gradle.properties", """
                    android.useAndroidX=true
                    """);
            write(staging, ".gitignore", """
                    /.gradle/
                    /.idea/
                    /build/
                    /local.properties
                    """);
            saveConfiguration(staging, project, sources, assets, applicationId, mainClass, sdk, api, javaHome);
            write(staging, ".jme-sdk-android", "1\n");
            write(staging, "src/main/AndroidManifest.xml", read("AndroidManifest.xml"));
            write(staging, "src/main/java/com/jme3/gde/generated/MainActivity.java", read("MainActivity.java.template"));
            Path gameLibs = Files.createDirectory(staging.resolve("libs"));
            Files.copy(libs.resolve("jme3-core-" + version + ".jar"), gameLibs.resolve("jme3-core.jar"));
            Files.copy(libs.resolve("jme3-android-" + version + ".jar"), gameLibs.resolve("jme3-android.jar"));
            Files.copy(nativeAar, gameLibs.resolve("jme3-android-native.aar"));
            for (String name : WRAPPER) {
                Path destination = staging.resolve(name);
                Files.createDirectories(destination.getParent());
                try (InputStream input = resource(name)) {
                    Files.copy(input, destination);
                }
            }
            AndroidGradleDistribution.apply(staging.resolve("gradle/wrapper/gradle-wrapper.properties"),
                    AndroidGradleDistribution.configuredPath());
            if (Files.getFileStore(staging).supportsFileAttributeView("posix")) {
                var script = staging.resolve("gradlew");
                var permissions = Files.getPosixFilePermissions(script);
                permissions.add(java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE);
                Files.setPosixFilePermissions(script, permissions);
            }
            // Publish only after every generated file is present. Existing projects are never replaced.
            Files.move(staging, target);
            return target;
        } catch (IOException | RuntimeException failure) {
            try (var paths = Files.walk(staging)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * Updates only the exact previous SDK template; user-authored Gradle scripts are retained.
     * 第一步：重建 SDK 并重新打开已有 Android 项目，未定制的旧脚本会自动升级。
     * 第二步：Build 根据 AAR 元数据选择编译 API，缺失时按提示安装对应平台。
     * The selected targetSdk and minSdk remain unchanged. Call on a project worker.
     */
    static void upgradeBuildTemplate(Path target) throws IOException {
        if (!Files.isRegularFile(target.resolve(".jme-sdk-android"))) {
            return;
        }
        Path script = target.resolve("build.gradle");
        String updated = read("build.gradle").replace("\r\n", "\n");
        int begin = updated.indexOf("// JME_AAR_COMPILE_SDK_BEGIN");
        int end = updated.indexOf("android {", begin);
        String previous = (updated.substring(0, begin) + updated.substring(end))
                .replace("compileSdk = effectiveCompileSdk", "compileSdk = game.getProperty('compileSdk').toInteger()");
        if (!Files.isRegularFile(script)
                || !Files.readString(script).replace("\r\n", "\n").equals(previous)) {
            return;
        }
        Path staging = Files.createTempFile(target, ".gradle-template-", ".tmp");
        try {
            Files.writeString(staging, updated, StandardCharsets.UTF_8);
            try {
                Files.move(staging, script, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unavailable) {
                Files.move(staging, script, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    private static void saveConfiguration(Path target, Path project, Path sources, Path assets,
            String id, String main, AndroidSdk sdk, int api, Path javaHome) throws IOException {
        Properties game = readProperties(target.resolve("app.properties"));
        game.setProperty("applicationId", id);
        game.setProperty("mainClass", main);
        game.setProperty("compileSdk", Integer.toString(api));
        game.setProperty("jme.game.sources", relative(project, sources));
        game.setProperty("jme.game.assets", relative(project, assets));
        saveProperties(target.resolve("app.properties"), game);

        Properties machine = readProperties(target.resolve("local.properties"));
        machine.setProperty("sdk.dir", sdk.root().toString());
        machine.setProperty("jme.java.home", javaHome.toString());
        machine.setProperty("jme.android.build.tools", sdk.buildTools());
        saveProperties(target.resolve("local.properties"), machine);
    }

    private static Properties readProperties(Path file) throws IOException {
        Properties properties = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream input = Files.newInputStream(file)) {
                properties.load(input);
            }
        }
        return properties;
    }

    static void saveProperties(Path file, Properties properties) throws IOException {
        Path staging = Files.createTempFile(file.getParent(), ".android-props-", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(staging)) {
                properties.store(output, null);
            }
            try {
                Files.move(staging, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unavailable) {
                Files.move(staging, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    private static boolean qualifiedName(String value) {
        return value != null && value.contains(".") && javax.lang.model.SourceVersion.isName(value)
                && value.matches("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)+");
    }

    private static Path projectFolder(Path project, String relative) throws IOException {
        Path folder = project.resolve(Objects.requireNonNull(relative)).normalize();
        if (!folder.startsWith(project) || !Files.isDirectory(folder)) {
            throw new IOException("Game folder must exist inside the desktop project: " + relative);
        }
        return folder;
    }

    private static String relative(Path project, Path child) {
        return project.relativize(child).toString().replace('\\', '/');
    }

    private static InputStream resource(String name) throws IOException {
        InputStream input = AndroidGradleProject.class.getResourceAsStream(TEMPLATE + name);
        if (input == null) {
            throw new IOException("Android project template is missing: " + name);
        }
        return input;
    }

    private static String read(String name) throws IOException {
        try (InputStream input = resource(name)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void write(Path root, String name, String contents) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, contents, StandardCharsets.UTF_8);
    }
}
