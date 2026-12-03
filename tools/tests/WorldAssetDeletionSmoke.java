package com.jme3.gde.core.assets;

import java.nio.file.*;
import java.nio.channels.FileChannel;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.scene.world.WorldNode;

/** Actual temporary filesystem deletion, rollback and writer-lock checks. */
public final class WorldAssetDeletionSmoke {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Path.of(args[0]), "world-delete-");
        Path entry = root.resolve("World.j3o");
        BinaryExporter.getInstance().save(new WorldNode("World", 256), entry.toFile());
        Path data = root.resolve("World.j3o.world-data");
        Files.createDirectories(data.resolve("generations"));
        Files.writeString(data.resolve("generations/tile.bin"), "private");
        Path shared = root.resolve("shared.dds");
        Files.writeString(shared, "shared");
        try {
            WorldAssetDeletion.deleteFiles(root, entry, () -> { throw new java.io.IOException("failure"); });
            throw new AssertionError("Failure was ignored");
        } catch (java.io.IOException expected) {
            check(Files.exists(entry) && Files.exists(data.resolve("generations/tile.bin")), "Failed deletion lost data");
        }
        byte[] before = Files.readAllBytes(entry);
        try {
            WorldAssetDeletion.deleteFiles(root, entry, () -> {
                Files.delete(entry);
                throw new java.io.IOException("partial entry deletion");
            });
            throw new AssertionError("Partial deletion failure was ignored");
        } catch (java.io.IOException expected) {
            check(java.util.Arrays.equals(before, Files.readAllBytes(entry)) && Files.exists(data), "Partial failure did not restore entry and data");
        }
        WorldNode alias = new WorldNode("Alias", 256);
        alias.addObject(new com.jme3.scene.world.WorldObject("shared", "World.j3o.world-data/generations/tile.j3o", 0, 0, 1, 1));
        Path aliasFile = root.resolve("Alias.j3o");
        BinaryExporter.getInstance().save(alias, aliasFile.toFile());
        try {
            WorldAssetDeletion.deleteFiles(root, entry, () -> Files.delete(entry));
            throw new AssertionError("Shared world reference was ignored");
        } catch (java.io.IOException expected) {
            check(Files.exists(entry) && Files.exists(data), "Alias protection removed data");
        }
        Files.delete(aliasFile);
        Path lock = root.resolve("World.j3o.world-lock");
        try (var channel = FileChannel.open(lock, StandardOpenOption.WRITE); var held = channel.lock()) {
            try {
                WorldAssetDeletion.deleteFiles(root, entry, () -> Files.delete(entry));
                throw new AssertionError("Concurrent writer was ignored");
            } catch (java.io.IOException expected) {
                check(Files.exists(entry), "Concurrent deletion removed entry");
            }
        }
        WorldAssetDeletion.deleteFiles(root, entry, () -> Files.delete(entry));
        check(!Files.exists(entry) && !Files.exists(data) && !Files.exists(lock), "World companions remain");
        check(Files.readString(shared).equals("shared"), "Shared asset was deleted");
        System.out.println("WORLD_ASSET_DELETE_PASS cascade rollback partial-failure shared-world-reference writer-lock shared-asset");
    }
    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
