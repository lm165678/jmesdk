package com.jme3.gde.android;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.openide.util.NbPreferences;

/**
 * Machine-local Gradle distribution selection, shared by generated Android projects.
 * 第一步：在 Options → Mobile 选择未经解压的 Gradle 8.13 all ZIP，然后 Apply。
 * 第二步：直接 Build，新项目和已有 SDK 生成的项目都会应用此选择。
 * 第三步：清空选项并 Apply，下次 Build 恢复原发行包地址。
 * The Wrapper verifies the pinned SHA-256 before extraction. Other Android dependencies
 * still need network access. Apply runs on the project configuration worker; do not call
 * it from the EDT. Moving machines requires selecting an accessible local ZIP again.
 */
public final class AndroidGradleDistribution {
    private static final String ORIGINAL_URL = "jme.sdk.originalDistributionUrl";

    private AndroidGradleDistribution() {
    }

    public static String configuredPath() {
        return NbPreferences.forModule(AndroidGradleDistribution.class).get("gradle_zip", "").strip();
    }

    public static void savePath(String value) {
        NbPreferences.forModule(AndroidGradleDistribution.class).put("gradle_zip", value.strip());
    }

    public static void validate(String value) throws IOException {
        if (!value.isBlank()) {
            Path zip = AndroidSdk.path(value, "Local Gradle ZIP");
            if (!Files.isRegularFile(zip) || !Files.isReadable(zip)
                    || !zip.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
                throw new IOException("Select a readable Gradle 8.13 all ZIP file; do not extract it.");
            }
        }
    }

    static void apply(Path wrapper, String selected) throws IOException {
        validate(selected);
        Properties properties = new Properties();
        try (var input = Files.newInputStream(wrapper)) {
            properties.load(input);
        }
        if (selected.isBlank()) {
            String original = (String) properties.remove(ORIGINAL_URL);
            if (original == null) {
                return;
            }
            properties.setProperty("distributionUrl", original);
        } else {
            // Reject other Wrapper versions instead of pairing a local ZIP with a wrong hash.
            Properties template = new Properties();
            try (var input = AndroidGradleDistribution.class.getResourceAsStream(
                    "gradle-app/gradle/wrapper/gradle-wrapper.properties")) {
                if (input == null) {
                    throw new IOException("Missing Android Gradle Wrapper template.");
                }
                template.load(input);
            }
            if (!template.getProperty("distributionSha256Sum").equals(properties.getProperty("distributionSha256Sum"))) {
                throw new IOException("Local Gradle ZIP requires the SDK's pinned Gradle 8.13 all Wrapper.");
            }
            properties.putIfAbsent(ORIGINAL_URL, properties.getProperty("distributionUrl"));
            properties.setProperty("distributionUrl", AndroidSdk.path(selected, "Local Gradle ZIP").toUri().toASCIIString());
        }
        AndroidGradleProject.saveProperties(wrapper, properties);
    }
}
