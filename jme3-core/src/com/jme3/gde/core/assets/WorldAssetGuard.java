package com.jme3.gde.core.assets;

import com.jme3.export.FormatVersion;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.swing.AbstractAction;
import javax.swing.Action;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileObject;

/**
 * Identifies world-owned J3O by its class table without constructing scene objects.
 * 第一步：普通编辑入口先检查内部标识；第二步：内部数据只在世界上下文读取。
 * Moving a payload outside its generated directory does not bypass the class marker.
 */
public final class WorldAssetGuard {
    private WorldAssetGuard() {
    }

    /** Cheap UI hint only; copied payloads are still checked by loadAsset's worker guard. */
    public static boolean isManagedPath(FileObject file) {
        if (file == null) {
            return false;
        }
        String path = file.getPath().replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
        return path.endsWith(".j3o.world-data") || path.contains(".j3o.world-data/");
    }

    public static boolean isInternal(FileObject file) throws IOException {
        return containsClass(file, "com.jme3.scene.world.WorldContent");
    }

    /** Worker-only entry detection; does not instantiate referenced classes or load payloads. */
    public static boolean isWorldEntry(FileObject file) throws IOException {
        return containsClass(file, "com.jme3.scene.world.WorldNode");
    }

    private static boolean containsClass(FileObject file, String className) throws IOException {
        if (!file.hasExt("j3o")) {
            return false;
        }
        return containsClass(file.getInputStream(), className);
    }

    /** Filesystem worker variant used before destructive asset operations. */
    static boolean isWorldEntry(java.nio.file.Path file) throws IOException {
        return file.getFileName().toString().endsWith(".j3o")
                && containsClass(java.nio.file.Files.newInputStream(file), "com.jme3.scene.world.WorldNode");
    }

    private static boolean containsClass(InputStream stream, String className) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new MetadataInput(stream)))) {
            int first = in.readInt();
            int version = 0;
            int count = first;
            if (first == FormatVersion.SIGNATURE) {
                version = in.readInt();
                count = in.readInt();
            }
            if (version < 0 || version > FormatVersion.VERSION || count < 1 || count > 100_000) {
                throw new IOException("Invalid J3O header");
            }
            int aliasWidth = 1;
            for (int remaining = count; remaining >= 256; remaining /= 256) {
                aliasWidth++;
            }
            for (int i = 0; i < count; i++) {
                in.skipNBytes(aliasWidth);
                if (version >= 1) {
                    in.skipNBytes(in.readUnsignedByte() * 4L);
                }
                String type = string(in);
                if (type.equals(className)) {
                    return true;
                }
                int fields = in.readInt();
                if (fields < 0 || fields > 65_536) {
                    throw new IOException("Invalid J3O class fields");
                }
                for (int field = 0; field < fields; field++) {
                    in.skipNBytes(2);
                    string(in);
                }
            }
            return false;
        }
    }

    private static String string(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > 65_536) {
            throw new IOException("Invalid J3O metadata string");
        }
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static boolean allowExternalOpen(FileObject file) {
        try {
            if (!isManagedPath(file) && !isInternal(file)) {
                return true;
            }
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    WorldEditorMessages.text("internalData"),
                    NotifyDescriptor.INFORMATION_MESSAGE));
        } catch (IOException failure) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    WorldEditorMessages.text("inspectionFailed") + " " + failure.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
        }
        return false;
    }

    public static Action blockedAction(FileObject file) {
        return new AbstractAction(WorldEditorMessages.text("managedData")) {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                allowExternalOpen(file);
            }
        };
    }

    private static final class MetadataInput extends FilterInputStream {
        private int remaining = 8 * 1024 * 1024;

        MetadataInput(InputStream input) {
            super(input);
        }

        private void checkLimit() throws IOException {
            if (remaining == 0) {
                throw new IOException("J3O metadata exceeds editor inspection limit");
            }
        }

        @Override
        public int read() throws IOException {
            checkLimit();
            int value = in.read();
            if (value >= 0) {
                remaining--;
            }
            return value;
        }

        @Override
        public int read(byte[] data, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            checkLimit();
            int count = in.read(data, offset, Math.min(length, remaining));
            if (count > 0) {
                remaining -= count;
            }
            return count;
        }

        @Override
        public long skip(long count) throws IOException {
            if (count <= 0) {
                return 0;
            }
            checkLimit();
            long skipped = in.skip(Math.min(count, remaining));
            remaining -= (int) skipped;
            return skipped;
        }
    }
}
