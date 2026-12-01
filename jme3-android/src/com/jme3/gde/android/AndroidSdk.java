package com.jme3.gde.android;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import org.openide.util.NbPreferences;

/** Discovers installed tools without starting an SDK process. */
public record AndroidSdk(Path root, List<Integer> platforms, String buildTools, Path adb, Path sdkManager) {
    private static final Pattern PLATFORM = Pattern.compile("android-(\\d+)");
    private static final Pattern BUILD_TOOLS = Pattern.compile("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");

    public static String configuredPath() {
        String saved = NbPreferences.forModule(AndroidSdk.class).get("sdk_path", "").strip();
        if (!saved.isEmpty()) {
            return saved;
        }
        for (String variable : List.of("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
            String value = System.getenv(variable);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    public static void savePath(String value) {
        NbPreferences.forModule(AndroidSdk.class).put("sdk_path", value.strip());
    }

    public static Path path(String text, String label) throws IOException {
        if (text == null || text.isBlank()) {
            throw new IOException(label + " is not set.");
        }
        try {
            return Path.of(text.strip()).toAbsolutePath().normalize();
        } catch (InvalidPathException ex) {
            throw new IOException("Invalid " + label + ".", ex);
        }
    }

    public static AndroidSdk inspect(String text) throws IOException {
        Path sdk = path(text, "Android SDK folder");
        if (!Files.isDirectory(sdk)) {
            throw new IOException("Android SDK folder does not exist.");
        }
        List<Integer> platforms = children(sdk.resolve("platforms")).stream().filter(p -> Files.isRegularFile(p.resolve("android.jar")))
                .map(p -> PLATFORM.matcher(p.getFileName().toString())).filter(matcher -> matcher.matches())
                .map(matcher -> Integer.parseInt(matcher.group(1))).sorted().toList();
        String tools = children(sdk.resolve("build-tools")).stream().filter(p -> tool(p, "aapt2") != null)
                .map(p -> p.getFileName().toString()).filter(v -> BUILD_TOOLS.matcher(v).matches())
                .filter(v -> Integer.parseInt(v.split("\\.")[0]) >= 35)
                .max(Comparator.comparingInt(AndroidSdk::buildToolsOrder)).orElse(null);
        Path commandLine = sdk.resolve("cmdline-tools");
        Path manager = tool(commandLine.resolve("latest/bin"), "sdkmanager");
        if (manager == null) {
            manager = children(commandLine).stream()
                    .sorted(Comparator.comparingInt((Path p) -> commandLineVersion(p.getFileName().toString())).reversed())
                    .map(p -> tool(p.resolve("bin"), "sdkmanager")).filter(p -> p != null).findFirst().orElse(null);
        }
        return new AndroidSdk(sdk, platforms, tools, tool(sdk.resolve("platform-tools"), "adb"), manager);
    }

    public int compileSdk() throws IOException {
        // AGP 8.13 supports API 36.1. Choose the newest supported stable integer API.
        return platforms.stream().filter(api -> api >= 35 && api <= 36).max(Integer::compareTo).orElseThrow(
                () -> new IOException("Install Android SDK Platform 35 or 36 using the SDK Manager."));
    }

    public void checkBuildTools() throws IOException {
        if (buildTools == null) {
            throw new IOException("Install Android SDK Build-Tools 35.0.0 or higher using the SDK Manager.");
        }
    }

    private static List<Path> children(Path path) throws IOException {
        if (!Files.isDirectory(path)) {
            return List.of();
        }
        try (var entries = Files.list(path)) {
            return entries.filter(Files::isDirectory).toList();
        }
    }

    private static Path tool(Path dir, String stem) {
        for (String suffix : List.of("", ".exe", ".bat")) {
            Path candidate = dir.resolve(stem + suffix);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static int buildToolsOrder(String version) {
        String[] parts = version.split("\\.");
        return Integer.parseInt(parts[0]) * 1000000 + Integer.parseInt(parts[1]) * 1000
                + Integer.parseInt(parts[2]);
    }

    private static int commandLineVersion(String version) {
        var matcher = Pattern.compile("^([0-9]{1,3})(?:\\.([0-9]{1,3}))?.*$").matcher(version);
        if (!matcher.matches()) {
            return 0;
        }
        return Integer.parseInt(matcher.group(1)) * 1000
                + (matcher.group(2) == null ? 0 : Integer.parseInt(matcher.group(2)));
    }
}
