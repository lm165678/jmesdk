package com.jme3.gde.core.scene.vegetation;

import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.scene.vegetation.VegetationType;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/** Dedicated .j3v type assets; IO belongs to a worker, not EDT or the scene thread. */
public final class VegetationTypeStorage {
    private VegetationTypeStorage() {
    }

    /**
     * 第一步：选择项目内的类型键；第二步：工作线程 load 或 save；第三步：回到
     * EDT 更新画刷列表，在下一笔使用新配置。现有集合保留其已保存的配置快照。
     * Uses strict isolated binary import and atomic replacement, retaining the old
     * asset on failure. Type assets contain no textures, executable code or models.
     */
    public static VegetationType load(Path assetRoot, String key) throws IOException {
        Path file = path(assetRoot, key);
        if (Files.size(file) > 1024 * 1024) {
            throw new IOException("Vegetation type asset is too large");
        }
        BinaryImporter importer = new BinaryImporter();
        importer.setFailOnReadError(true);
        importer.setClassFilter(name -> name.equals(VegetationType.class.getName()));
        Object loaded = importer.load(file.toFile());
        if (!(loaded instanceof VegetationType type)) {
            throw new IOException("Not a vegetation type asset");
        }
        return type;
    }

    public static void save(Path assetRoot, String key, VegetationType type) throws IOException {
        Path target = path(assetRoot, key);
        Files.createDirectories(target.getParent());
        if (!target.getParent().toRealPath().startsWith(assetRoot.toRealPath())) {
            throw new IOException("Vegetation asset escapes the project root");
        }
        if (Files.exists(target) && !load(assetRoot, key).getId().equals(type.getId())) {
            throw new IOException("Cannot replace a different vegetation type");
        }
        Path temporary = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".tmp");
        try {
            try (var output = Files.newOutputStream(temporary, StandardOpenOption.CREATE_NEW)) {
                new BinaryExporter().save(type, output);
            }
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Path path(Path assetRoot, String key) throws IOException {
        if (key == null || !key.toLowerCase(java.util.Locale.ROOT).endsWith(".j3v") || key.startsWith("/")
                || key.contains("..") || key.contains(":") || key.contains("\\")
                || key.toLowerCase(java.util.Locale.ROOT).contains(".j3o.world-data/")) {
            throw new IOException("Invalid vegetation asset key");
        }
        Path root = assetRoot.toRealPath();
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root) || Files.exists(target) && !target.toRealPath().startsWith(root)) {
            throw new IOException("Vegetation asset escapes the project root");
        }
        return target;
    }
}
