package com.jme3.gde.texturetools;

import com.jme3.environment.sky.AtmosphereSettings;
import com.jme3.environment.sky.SkyLutAsset;
import com.jme3.environment.sky.SkySettings;
import com.jme3.export.binary.BinaryExporter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Publishes complete LUT and matching settings after serialization succeeds.
 * Atomic replacement is preferred. Its ordinary-move fallback is not crash
 * atomic; caught publication failures restore backups and retain failed repairs.
 */
final class SkyLutExport {
    private SkyLutExport() {
    }

    static List<Path> targets(Path root, String key) {
        String relative = key == null ? "" : key.trim().replace('\\', '/');
        if (relative.isEmpty() || relative.startsWith("/") || relative.contains(":")
                || relative.contains("..") || relative.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Enter an asset-relative output key without an extension");
        }
        Path base = root.toAbsolutePath().normalize();
        Path lut = base.resolve(relative + ".sky-lut.j3o").normalize();
        Path settings = base.resolve(relative + ".sky-settings.j3o").normalize();
        if (!lut.startsWith(base) || !settings.startsWith(base)) {
            throw new IllegalArgumentException("Output must stay inside the asset root");
        }
        return List.of(lut, settings);
    }

    static synchronized List<Path> write(Path root, String key, SkyLutAsset lut,
            AtmosphereSettings atmosphere, boolean replace) throws IOException {
        if (!lut.matches(atmosphere)) {
            throw new IOException("LUT parameters changed; generate again before exporting");
        }
        List<Path> targets = targets(root, key);
        SkySettings settings = new SkySettings();
        settings.setMode(SkySettings.Mode.PhysicalAtmosphere);
        settings.setAtmosphere(atmosphere.clone());
        settings.setLutAssetPath(root.toAbsolutePath().normalize().relativize(targets.get(0)).toString().replace('\\', '/'));
        Map<Path, byte[]> content = new LinkedHashMap<>();
        content.put(targets.get(0), encode(lut));
        content.put(targets.get(1), encode(settings));
        publish(root, content, replace);
        return targets;
    }

    private static byte[] encode(com.jme3.export.Savable value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new BinaryExporter().save(value, bytes);
        return bytes.toByteArray();
    }

    private static void publish(Path root, Map<Path, byte[]> content, boolean replace) throws IOException {
        Path realRoot = root.toRealPath();
        Map<Path, Path> staged = new LinkedHashMap<>();
        Map<Path, Path> backups = new LinkedHashMap<>();
        java.util.List<Path> installed = new java.util.ArrayList<>();
        boolean restored = true;
        IOException publicationFailure = null;
        try {
            for (Map.Entry<Path, byte[]> entry : content.entrySet()) {
                Path target = entry.getKey();
                Path ancestor = target.getParent();
                while (!Files.exists(ancestor)) {
                    ancestor = ancestor.getParent();
                }
                if (!ancestor.toRealPath().startsWith(realRoot) || Files.isSymbolicLink(target)) {
                    throw new IOException("Output resolves outside the project assets");
                }
                if (Files.exists(target) && (!replace || !Files.isRegularFile(target))) {
                    throw new java.nio.file.FileAlreadyExistsException(target.toString());
                }
                Files.createDirectories(target.getParent());
                Path temporary = Files.createTempFile(target.getParent(), ".sky-stage-", ".tmp");
                staged.put(target, temporary);
                Files.write(temporary, entry.getValue());
                if (Files.exists(target)) {
                    Path backup = Files.createTempFile(target.getParent(), ".sky-backup-", ".tmp");
                    backups.put(target, backup);
                    Files.copy(target, backup, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            for (Map.Entry<Path, Path> entry : staged.entrySet()) {
                move(entry.getValue(), entry.getKey(), replace);
                installed.add(entry.getKey());
            }
        } catch (IOException failure) {
            publicationFailure = failure;
            for (int i = installed.size() - 1; i >= 0; i--) {
                Path target = installed.get(i);
                try {
                    if (backups.containsKey(target)) {
                        move(backups.get(target), target, true);
                    } else {
                        Files.deleteIfExists(target);
                    }
                } catch (IOException repair) {
                    restored = false;
                    failure.addSuppressed(new IOException("Recovery backup retained for " + target
                            + ": " + backups.get(target), repair));
                }
            }
            throw failure;
        } finally {
            IOException cleanupFailure = null;
            for (Path temporary : staged.values()) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException error) {
                    if (cleanupFailure == null) {
                        cleanupFailure = error;
                    } else {
                        cleanupFailure.addSuppressed(error);
                    }
                }
            }
            if (restored) {
                for (Path backup : backups.values()) {
                    try {
                        Files.deleteIfExists(backup);
                    } catch (IOException error) {
                        if (cleanupFailure == null) {
                            cleanupFailure = error;
                        } else {
                            cleanupFailure.addSuppressed(error);
                        }
                    }
                }
            }
            if (cleanupFailure != null) {
                if (publicationFailure != null) {
                    publicationFailure.addSuppressed(cleanupFailure);
                } else {
                    throw cleanupFailure;
                }
            }
        }
    }

    private static void move(Path source, Path destination, boolean replace) throws IOException {
        if (!replace) {
            Files.move(source, destination);
            return;
        }
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException error) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
