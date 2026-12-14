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

/** Validated project-relative paths and atomic UTF-8 property updates shared by launch options. */
final class ProjectAssetProperties {
    private static final int MAX_BYTES = 64 * 1024;

    private ProjectAssetProperties() {
    }

    static Path assetRoot(Project project, String folder) throws IOException {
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
        Path child = assets.resolve(folder);
        if (!Files.notExists(child, LinkOption.NOFOLLOW_LINKS)) {
            checkDirectory(child);
        }
        return assets;
    }

    static void checkDirectory(Path path) throws IOException {
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) || !path.toRealPath().equals(path)
                || !Files.isWritable(path)) {
            throw new IOException(message("Pso.invalidDirectory", path));
        }
    }

    static Properties properties(Path file) throws IOException {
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

    // Each replacement is atomic. Keep the old file if the filesystem cannot provide it.
    static void publish(Path file, Properties values) throws IOException {
        Path temporary = Files.createTempFile(file.getParent(), ".jme-settings-", ".tmp");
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
