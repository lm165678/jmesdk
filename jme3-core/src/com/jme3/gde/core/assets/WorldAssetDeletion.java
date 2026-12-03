package com.jme3.gde.core.assets;

import java.io.IOException;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.util.UUID;
import org.openide.filesystems.FileUtil;

/** Worker-only world deletion. Shared assets and ordinary J3O deletion stay unchanged.
 * 第一步：关闭世界编辑器；第二步：确认删除世界入口；第三步：同时清理专属载荷。
 * An open editor or another writer blocks deletion. Payloads are staged before
 * entry deletion and restored if it fails. Cleanup failure retains staged data.
 */
final class WorldAssetDeletion {
    private static final java.util.Set<org.openide.filesystems.FileObject> DELETING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    static boolean isDeleting(org.openide.filesystems.FileObject file) {
        return DELETING.contains(file);
    }

    private WorldAssetDeletion() {
    }

    @FunctionalInterface
    interface EntryDelete {
        void delete() throws IOException;
    }

    static void delete(AssetDataObject data, EntryDelete deleteEntry) throws IOException {
        if (!WorldAssetGuard.isWorldEntry(data.getPrimaryFile())) {
            deleteEntry.delete();
            return;
        }
        var source = data.getPrimaryFile();
        if (!DELETING.add(source)) {
            throw new IOException("World deletion is already in progress");
        }
        try {
            deleteWorld(data, deleteEntry);
        } finally {
            DELETING.remove(source);
        }
    }

    private static void deleteWorld(AssetDataObject data, EntryDelete deleteEntry) throws IOException {
        if (WorldEditorSupport.isOpenForDeletion(data)) {
            throw new IOException(WorldEditorMessages.text("closeWorldBeforeDelete"));
        }
        var assets = data.getLookup().lookup(ProjectAssetManager.class);
        var file = FileUtil.toFile(data.getPrimaryFile());
        if (assets == null || file == null || FileUtil.toFile(assets.getAssetFolder()) == null) {
            throw new IOException(WorldEditorMessages.text("requiresLocal"));
        }
        deleteFiles(FileUtil.toFile(assets.getAssetFolder()).toPath(), file.toPath(), deleteEntry);
    }

    private static boolean references(Path file, String reference) throws IOException {
        byte[] token = reference.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int[] prefix = new int[token.length];
        for (int i = 1, j = 0; i < token.length; i++) {
            while (j > 0 && token[i] != token[j]) {
                j = prefix[j - 1];
            }
            if (token[i] == token[j]) {
                j++;
            }
            prefix[i] = j;
        }
        int matched = 0;
        try (var input = new java.io.BufferedInputStream(Files.newInputStream(file))) {
            int next;
            while ((next = input.read()) >= 0) {
                while (matched > 0 && (byte) next != token[matched]) {
                    matched = prefix[matched - 1];
                }
                if ((byte) next == token[matched] && ++matched == token.length) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Validates local ownership and locks against the existing WorldFileStore writer. */
    static void deleteFiles(Path assetRoot, Path entry, EntryDelete deleteEntry) throws IOException {
        Path root = assetRoot.toRealPath();
        Path target = entry.toAbsolutePath().normalize();
        if (!target.startsWith(root) || Files.isSymbolicLink(target) || !target.toRealPath().startsWith(root)) {
            throw new IOException("Invalid world entry path");
        }
        Path data = target.resolveSibling(target.getFileName() + ".world-data");
        Path lockFile = target.resolveSibling(target.getFileName() + ".world-lock");
        if (Files.isSymbolicLink(data) || Files.isSymbolicLink(lockFile)) {
            throw new IOException("World companions cannot be symbolic links");
        }
        if (Files.exists(data)) {
            try (var paths = Files.walk(data)) {
                if (paths.anyMatch(Files::isSymbolicLink)) {
                    throw new IOException("World data contains a symbolic link");
                }
            }
            String reference = root.relativize(data).toString().replace('\\', '/') + "/";
            try (var paths = Files.walk(root)) {
                var iterator = paths.filter(p -> p.toString().endsWith(".j3o") && !p.equals(target)
                        && !p.toString().contains(".j3o.world-data") && !Files.isSymbolicLink(p)).iterator();
                while (iterator.hasNext()) {
                    Path other = iterator.next();
                    if (WorldAssetGuard.isWorldEntry(other) && references(other, reference)) {
                        throw new IOException("Another asset references this world's data: " + root.relativize(other));
                    }
                }
            }
        }
        Path staged = data.resolveSibling(".deleting-" + UUID.randomUUID() + "-" + data.getFileName());
        boolean moved = false;
        byte[] originalEntry;
        try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (java.nio.channels.OverlappingFileLockException busy) {
                throw new IOException("World is being saved", busy);
            }
            if (lock == null) {
                throw new IOException("World is being saved");
            }
            try (lock) {
                originalEntry = Files.readAllBytes(target);
                if (Files.exists(data)) {
                    Files.move(data, staged, StandardCopyOption.ATOMIC_MOVE);
                    moved = true;
                }
                try {
                    deleteEntry.delete();
                } catch (IOException | RuntimeException failure) {
                    if (!Files.exists(target)) {
                        try {
                            Files.write(target, originalEntry, StandardOpenOption.CREATE_NEW);
                        } catch (IOException restoreEntry) {
                            failure.addSuppressed(restoreEntry);
                        }
                    }
                    if (moved) {
                        try {
                            Files.move(staged, data, StandardCopyOption.ATOMIC_MOVE);
                        } catch (IOException rollback) {
                            failure.addSuppressed(rollback);
                        }
                    }
                    throw failure;
                }
            }
        }
        Files.deleteIfExists(lockFile);
        if (moved) {
            try (var paths = Files.walk(staged)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
        FileUtil.refreshFor(target.getParent().toFile());
    }
}
