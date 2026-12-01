package com.jme3.gde.android;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Isolated configuration test; no Gradle download, SDK build or user preference changes. */
public final class AndroidGradleDistributionSmoke {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("gradle-zip-smoke-");
        Path zip = Files.createFile(root.resolve("local archive 测试.zip"));
        Path wrapper = root.resolve("gradle-wrapper.properties");
        String template = Files.readString(Path.of(args[0],
                "jme3-android/src/com/jme3/gde/android/gradle-app/build.gradle")).replace("\r\n", "\n");
        int begin = template.indexOf("// JME_AAR_COMPILE_SDK_BEGIN");
        String old = (template.substring(0, begin) + template.substring(template.indexOf("android {", begin)))
                .replace("compileSdk = effectiveCompileSdk", "compileSdk = game.getProperty('compileSdk').toInteger()");
        Files.writeString(root.resolve(".jme-sdk-android"), "1\n");
        Path script = root.resolve("build.gradle");
        Files.writeString(script, old.replace("\n", "\r\n"));
        AndroidGradleProject.upgradeBuildTemplate(root);
        if (!Files.readString(script).equals(template)) {
            throw new AssertionError("Previous generated template was not upgraded");
        }
        Files.writeString(script, old + "\n// User customization\n");
        byte[] custom = Files.readAllBytes(script);
        AndroidGradleProject.upgradeBuildTemplate(root);
        if (!java.util.Arrays.equals(custom, Files.readAllBytes(script))) {
            throw new AssertionError("Customized script overwritten");
        }
        try (var input = AndroidGradleDistribution.class.getResourceAsStream(
                "gradle-app/gradle/wrapper/gradle-wrapper.properties")) {
            Files.copy(input, wrapper);
        }
        byte[] original = Files.readAllBytes(wrapper);
        AndroidGradleDistribution.apply(wrapper, "");
        if (!java.util.Arrays.equals(original, Files.readAllBytes(wrapper))) {
            throw new AssertionError("Default must preserve existing configuration bytes");
        }
        Properties baseline = read(wrapper);
        AndroidGradleDistribution.apply(wrapper, zip.toString());
        Properties local = read(wrapper);
        if (!local.getProperty("distributionUrl").equals(zip.toUri().toASCIIString())
                || !local.getProperty("distributionSha256Sum").equals(baseline.getProperty("distributionSha256Sum"))) {
            throw new AssertionError("Local URI or pinned checksum lost");
        }
        AndroidGradleDistribution.apply(wrapper, zip.toString());
        AndroidGradleDistribution.apply(wrapper, "");
        if (!read(wrapper).equals(baseline)) {
            throw new AssertionError("Original configuration was not restored");
        }
        byte[] beforeInvalid = Files.readAllBytes(wrapper);
        try {
            AndroidGradleDistribution.apply(wrapper, root.resolve("missing.zip").toString());
            throw new AssertionError("Missing ZIP accepted");
        } catch (IOException expected) {
            if (!java.util.Arrays.equals(beforeInvalid, Files.readAllBytes(wrapper))) {
                throw new AssertionError("Failed selection modified existing project");
            }
        }
        baseline.setProperty("distributionSha256Sum", "another-version");
        AndroidGradleProject.saveProperties(wrapper, baseline);
        try {
            AndroidGradleDistribution.apply(wrapper, zip.toString());
            throw new AssertionError("Mismatched Wrapper version accepted");
        } catch (IOException expected) {
            // The actual ZIP content is verified by the Wrapper using its pinned hash.
        }
        System.out.println("ANDROID_LOCAL_GRADLE_ZIP_PASS");
    }

    private static Properties read(Path path) throws IOException {
        Properties result = new Properties();
        try (var input = Files.newInputStream(path)) {
            result.load(input);
        }
        return result;
    }
}
