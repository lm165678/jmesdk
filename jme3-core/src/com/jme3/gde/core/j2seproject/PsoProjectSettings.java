/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.netbeans.api.project.Project;
import org.openide.filesystems.FileUtil;
import static com.jme3.gde.core.j2seproject.PsoPropertiesPanelProvider.message;
import static com.jme3.gde.core.j2seproject.ProjectAssetProperties.*;

/**
 * Only the runtime marker belongs in the assets JAR. The development file is a
 * sibling of the configured asset directory, including for nested asset roots.
 * The launcher can copy run.jvmargs into releases, so leave those untouched.
 */
record PsoProjectSettings(Path assets, String collect, boolean load, String preload) {
    private static final String DEVELOPMENT = ".jme-pso.dev.properties";
    private static final String RUNTIME = "PSO/project.properties";

    static PsoProjectSettings read(Project project) throws IOException {
        Path assets = assetRoot(project, "PSO");
        Properties runtime = properties(assets.resolve(RUNTIME));
        Properties development = properties(assets.resolveSibling(DEVELOPMENT));
        return new PsoProjectSettings(assets, development.getProperty("collect", "").strip(),
                Boolean.parseBoolean(runtime.getProperty("load", "false").strip()),
                runtime.getProperty("preload", "").strip());
    }

    void store(Project project) throws IOException {
        if (!assetRoot(project, "PSO").equals(assets)) {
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

}
