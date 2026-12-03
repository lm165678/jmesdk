package com.jme3.gde.core.assets;

import com.jme3.export.Savable;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.scene.Node;
import com.jme3.scene.world.WorldContent;
import java.io.IOException;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/** Isolated class-table inspection; does not launch or build the SDK. */
public final class WorldAssetGuardSmoke {
    public static void main(String[] args) throws Exception {
        FileObject root = FileUtil.createMemoryFileSystem().getRoot();
        FileObject ordinary = write(root, "ordinary.j3o", new Node("ordinary"));
        FileObject internal = write(root, "World.j3o.world-data/generations/one/content.j3o",
                new WorldContent("world", "object"));
        FileObject copied = write(root, "copied-elsewhere.j3o", new WorldContent("world", "object"));
        check(!WorldAssetGuard.isInternal(ordinary), "Ordinary J3O rejected");
        FileObject entry = write(root, "Entry.j3o", new com.jme3.scene.world.WorldNode("world", 256));
        check(WorldAssetGuard.isWorldEntry(entry), "World entry not routed to strict loading");
        check(!WorldAssetGuard.isWorldEntry(ordinary), "Ordinary scene routed as a world");
        check(WorldAssetGuard.isInternal(internal), "Internal J3O not identified");
        check(WorldAssetGuard.isInternal(copied), "Moving a payload bypassed its marker");
        check(WorldAssetGuard.isManagedPath(internal), "Reserved directory hint missing");
        check(WorldAssetGuard.isManagedPath(root.getFileObject("World.j3o.world-data")), "Reserved root folder exposed");
        check(WorldAssetGuard.isManagedPath(FileUtil.createFolder(root, "Upper.J3O.world-data")), "Uppercase world entry exposed");
        check(!WorldAssetGuard.isManagedPath(copied), "Copied payload path classified incorrectly");
        FileObject invalid = root.createData("invalid.j3o");
        try (java.io.OutputStream output = invalid.getOutputStream()) {
            output.write(new byte[]{0, 0, 0, 0});
        }
        try {
            WorldAssetGuard.isInternal(invalid);
            throw new AssertionError("Invalid class table accepted");
        } catch (IOException expected) {
            // No scene deserialization was attempted.
        }
        check(!WorldEditorMessages.text("internalData").isBlank(), "SDK language resource missing");
        System.out.println("WORLD_ASSET_GUARD_PASS ordinary/internal/copied/invalid/localized");
    }

    private static FileObject write(FileObject root, String path, Savable value) throws IOException {
        FileObject file = FileUtil.createData(root, path);
        try (java.io.OutputStream output = file.getOutputStream()) {
            new BinaryExporter().save(value, output);
        }
        return file;
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
