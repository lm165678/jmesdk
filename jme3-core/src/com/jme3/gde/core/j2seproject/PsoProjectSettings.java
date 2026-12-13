/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.gde.core.assets.AssetsLookupProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import org.netbeans.api.project.Project;
import org.openide.filesystems.FileUtil;
import static com.jme3.gde.core.j2seproject.PsoPropertiesPanelProvider.message;

/**
 * Only the runtime marker belongs in the assets JAR. The development file is a
 * sibling of the configured asset directory, including for nested asset roots.
 * The launcher can copy run.jvmargs into releases, so leave those untouched.
 */
record PsoProjectSettings(Path assets, String collect, boolean load, String preload) {
    // Match the engine's RGIPSOSettings metadata limit.
    private static final int MAX_BYTES = 64 * 1024;
    private static final String DEVELOPMENT = ".jme-pso.dev.properties";
    private static final String RUNTIME = "PSO/project.properties";

    static PsoProjectSettings read(Project project) throws IOException {
        Path assets = assetRoot(project);
        Properties runtime = properties(assets.resolve(RUNTIME));
        Properties development = properties(assets.resolveSibling(DEVELOPMENT));
        return new PsoProjectSettings(assets, development.getProperty("collect", "").strip(),
                Boolean.parseBoolean(runtime.getProperty("load", "false").strip()),
                runtime.getProperty("preload", "").strip());
    }

    private static Path assetRoot(Project project) throws IOException {
        var local = FileUtil.toFile(project.getProjectDirectory());
        String configured = AssetsLookupProvider.getProperties(project).getProperty("assets.folder.name");
        if (local == null || configured == null || configured.isBlank() || configured.contains(":")
                || configured.contains("${")) {
            throw new IOException(message("Pso.invalidRoot"));
        }
        Path root = local.toPath().toRealPath();
        Path relative = Path.of(configured.replace('\\', '/'));
        if (relative.getRoot() != null) {
            throw new IOException(message("Pso.invalidRoot"));
        }
        for (Path part : relative) {
            if (part.toString().equals("..")) {
                throw new IOException(message("Pso.invalidRoot"));
            }
        }
        Path assets = root.resolve(relative).normalize();
        if (assets.equals(root) || !assets.startsWith(root)) {
            throw new IOException(message("Pso.invalidRoot"));
        }
        checkDirectory(assets);
        Path pso = assets.resolve("PSO");
        if (!Files.notExists(pso, LinkOption.NOFOLLOW_LINKS)) {
            checkDirectory(pso);
        }
        return assets;
    }

    private static void checkDirectory(Path path) throws IOException {
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) || !path.toRealPath().equals(path)
                || !Files.isWritable(path)) {
            throw new IOException(message("Pso.invalidDirectory", path));
        }
    }

    private static Properties properties(Path file) throws IOException {
        Properties values = new Properties();
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
            return values;
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !file.toRealPath().equals(file)
                || Files.size(file) > MAX_BYTES) {
            throw new IOException(message("Pso.invalidFile", file));
        }
        try (var input = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(input);
        }
        return values;
    }

    void store(Project project) throws IOException {
        if (!assetRoot(project).equals(assets)) {
            throw new IOException(message("Pso.rootChanged"));
        }
        Path marker = assets.resolve(RUNTIME);
        Path local = assets.resolveSibling(DEVELOPMENT);
        // Re-read at save time so unrelated properties added while the dialog was open survive.
        Properties runtime = properties(marker);
        Properties development = properties(local);
        boolean collecting = !collect.isEmpty();
        boolean writeDevelopment = collecting ? !collect.equals(development.getProperty("collect"))
                : development.containsKey("collect");
        boolean writeRuntime = load || collecting || Files.exists(marker);
        if (writeDevelopment) {
            checkDirectory(local.getParent());
        }
        if (writeRuntime) {
            // Even collection alone requires this marker for the engine to locate the asset root.
            runtime.setProperty("load", Boolean.toString(load));
            runtime.remove("collect");
            if (load && !preload.isEmpty()) {
                runtime.setProperty("preload", preload);
            } else {
                runtime.remove("preload");
            }
            Files.createDirectories(marker.getParent());
            checkDirectory(marker.getParent());
            publish(marker, runtime);
        }
        if (writeDevelopment) {
            if (collecting) {
                development.setProperty("collect", collect);
            } else {
                development.remove("collect");
            }
            publish(local, development);
        }
        FileUtil.refreshFor(assets.toFile(), marker.toFile(), local.toFile());
    }

    // Each replacement is atomic. Keep the old file if the filesystem cannot provide it.
    private static void publish(Path file, Properties values) throws IOException {
        Path temporary = Files.createTempFile(file.getParent(), ".jme-pso-", ".tmp");
        try {
            try (var output = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                if (!values.isEmpty()) {
                    values.store(output, null);
                }
            }
            if (Files.size(temporary) > MAX_BYTES) {
                throw new IOException(message("Pso.invalidFile", file));
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
