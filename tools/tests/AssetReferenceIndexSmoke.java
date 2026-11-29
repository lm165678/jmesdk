package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import java.nio.file.Files;
import java.util.Set;
import org.openide.filesystems.LocalFileSystem;

/** Saved forward/reverse closures, cache invalidation, cancellation and deletion. */
public final class AssetReferenceIndexSmoke {
    public static void main(String[] args) throws Exception {
        var folder = Files.createTempDirectory("asset-reverse-");
        Files.writeString(folder.resolve("main.frag"), "#import \"helper.glsllib\"");
        Files.writeString(folder.resolve("helper.glsllib"), "#import \"leaf.glsllib\"");
        Files.writeString(folder.resolve("leaf.glsllib"), "// leaf");
        Files.writeString(folder.resolve("other.frag"), "// unrelated");
        Files.writeString(folder.resolve("node.j3sn"), "Shader GLSL150: main.frag");
        Files.writeString(folder.resolve("space name.glsllib"), "// space");
        Files.writeString(folder.resolve("spaced.tsctrl"), "#import \"space name.glsllib\"");
        LocalFileSystem fs = new LocalFileSystem();
        fs.setRootDirectory(folder.toFile());
        ProjectAssetManager manager = new ProjectAssetManager(fs.getRoot());
        AssetReferenceIndex index = new AssetReferenceIndex();
        var users = index.inspect(manager, "leaf.glsllib", () -> false);
        require(users.failed() == 0 && users.paths().equals(Set.of("main.frag", "helper.glsllib", "node.j3sn")),
                "Transitive users: " + users);
        require(index.inspect(manager, "leaf.glsllib", () -> false).equals(users), "Repeat cached query");
        require(index.inspect(manager, "space name.glsllib", () -> false).paths().equals(Set.of("spaced.tsctrl")),
                "Quoted paths containing spaces");
        Files.writeString(folder.resolve("helper.glsllib"), "// removed reference, different length");
        fs.getRoot().refresh(true);
        require(index.inspect(manager, "leaf.glsllib", () -> false).paths().isEmpty(), "Changed nested reference");
        Files.writeString(folder.resolve("new.geo"), "#import \"leaf.glsllib\"");
        fs.getRoot().refresh(true);
        require(index.inspect(manager, "leaf.glsllib", () -> false).paths().equals(Set.of("new.geo")), "Added GS source");
        Files.delete(folder.resolve("new.geo"));
        fs.getRoot().refresh(true);
        require(index.inspect(manager, "leaf.glsllib", () -> false).paths().isEmpty(), "Deleted user");
        try {
            index.inspect(manager, "leaf.glsllib", () -> true);
            throw new AssertionError("Cancelled query completed");
        } catch (java.util.concurrent.CancellationException expected) {
            // Cancellation must not publish an empty-complete result.
        }
        System.out.println("ASSET_REVERSE_REFERENCES_CACHE_CANCEL_DELETE_PASS");
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
