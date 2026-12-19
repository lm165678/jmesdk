package com.jme3.gde.assetbrowser;

import com.jme3.gde.texturetools.GeneratedTextures;
import com.jme3.texture.plugins.DDSLoader;
import com.jme3.vt.PagePack;
import com.jme3.vt.ProjectPagePacks;
import com.jme3.vt.TextureCatalog;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** Standalone worker test with a temporary Assets root and synthetic BC3 blocks. */
public final class NormalDdsConversionSmoke {
    private static byte[] normal(boolean packed) {
        ByteBuffer data = ByteBuffer.allocate(128 + 256 * 256).order(ByteOrder.LITTLE_ENDIAN);
        data.putInt(0x20534444).putInt(124).putInt(0x81007).putInt(256).putInt(256).putInt(65536);
        data.putInt(76, 32).putInt(80, 4).putInt(84, 0x35545844).putInt(108, 0x1000);
        data.position(128);
        while (data.hasRemaining()) {
            data.putLong(packed ? 127L : 255L).putShort((short) 0xe418).putShort((short) 0x2418).putInt(0x44444444);
        }
        return data.array();
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("normal-dds-test");
        try {
            class SceneViewerTopComponent extends org.openide.windows.TopComponent {
            }
            var open = new java.util.ArrayList<org.openide.windows.TopComponent>();
            open.add(new SceneViewerTopComponent());
            open.add(new SceneViewerTopComponent());
            for (int remaining = 2; remaining >= 0; remaining--) {
                if (NormalVarianceAction.editorNames(open).size() != remaining) {
                    throw new AssertionError("Viewer recheck");
                }
                if (remaining > 0) {
                    open.remove(0);
                }
            }
            var memory = org.openide.filesystems.FileUtil.createMemoryFileSystem().getRoot();
            var first = memory.createData("a.dds");
            var second = memory.createData("b.DDS");
            var other = memory.createData("c.astc");
            var action = new NormalVarianceAction();
            if (!action.createContextAwareInstance(org.openide.util.lookup.Lookups.fixed(first, second)).isEnabled()
                    || action.createContextAwareInstance(org.openide.util.lookup.Lookups.fixed(first, other)).isEnabled()) {
                throw new AssertionError("DDS multi-selection");
            }
            var store = new GeneratedTextures(root);
            String key = "rock_n.png";
            ImageIO.write(new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB), "png", root.resolve(key).toFile());
            Path dds = store.ensurePortableBc3(key, (image, target, levels) -> Files.write(target, normal(false)));
            Path vt = PagePack.path(dds);
            Files.writeString(vt, "old pack");
            String result = NormalVarianceAction.convert(root, dds);
            if (!dds.equals(store.resolve(key)) || !dds.equals(new TextureCatalog(root).resolve(key))) {
                throw new AssertionError("Logical texture key no longer resolves");
            }
            try (var pack = PagePack.open(dds); var input = Files.newInputStream(dds)) {
                var preview = PagePack.class.getDeclaredMethod("preview", boolean.class);
                preview.setAccessible(true);
                if (!((com.jme3.texture.Image) preview.invoke(pack, false)).hasNormalVariance()) {
                    throw new AssertionError("Missing VT variance flag");
                }
                var image = new DDSLoader().load(input);
                if (!image.hasNormalVariance() || image.getMipMapSizes().length != 9 || pack.layout().width != 256
                        || !Arrays.equals(normal(false), 128, 65664, Files.readAllBytes(dds), 128, 65664)) {
                    throw new AssertionError(result);
                }
            }
            String hash = GeneratedTextures.contentRevision(dds);
            NormalVarianceAction.convert(root, dds);
            if (!hash.equals(GeneratedTextures.contentRevision(dds))) {
                throw new AssertionError("Double conversion");
            }
            Path loose = root.resolve("loose.dds");
            Files.write(loose, normal(false));
            NormalVarianceAction.convert(root, loose);
            if (Files.exists(PagePack.path(loose))) {
                throw new AssertionError("Unexpected VT");
            }
            Files.write(loose, normal(true));
            expectFailure(root, loose);
            Files.write(loose, normal(false));
            Files.writeString(PagePack.path(loose), "old pack");
            Files.createDirectories(root.resolve("VT"));
            Files.writeString(root.resolve(ProjectPagePacks.MARKER), "pageSize=7");
            expectFailure(root, loose);
            if (!"old pack".equals(Files.readString(PagePack.path(loose)))) {
                throw new AssertionError("Lost old VT on staging failure");
            }
            System.out.println("NORMAL_DDS_VT_PASS");
        } finally {
            try (var paths = Files.walk(root)) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
    }

    private static void expectFailure(Path root, Path file) throws Exception {
        String revision = GeneratedTextures.contentRevision(file);
        try {
            NormalVarianceAction.convert(root, file);
            throw new AssertionError("Expected rejection");
        } catch (IOException | IllegalArgumentException expected) {
            if (!revision.equals(GeneratedTextures.contentRevision(file))) {
                throw new AssertionError("Original changed", expected);
            }
        }
    }
}
