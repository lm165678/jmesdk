package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileUtil;

/** Exercises concurrent DDS table previews on EDT without starting SDK/rendering. */
public final class TerrainTexturePreviewsSmoke {
    public static final class TestLookup extends org.openide.util.lookup.ProxyLookup {
        public TestLookup() {
            super(org.openide.util.lookup.Lookups.fixed(new org.openide.modules.InstalledFileLocator() {
                @Override
                public java.io.File locate(String relative, String module, boolean localized) {
                    if (relative.equals("texture-tools")) {
                        return new java.io.File(System.getProperty("terrain.test.tools"));
                    }
                    return null;
                }
            }, TerrainTexturePreviewsSmoke.class.getClassLoader()),
                    org.openide.util.lookup.Lookups.metaInfServices(TerrainTexturePreviewsSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        System.setProperty("jme.sdk.texture.backend", "cli");
        Path root = Path.of(args[0]).toAbsolutePath();
        FileUtil.refreshFor(root.toFile());
        ProjectAssetManager assets = new ProjectAssetManager(FileUtil.toFileObject(root.toFile())) {
            @Override
            public org.openide.filesystems.FileObject getAssetFolder() {
                return FileUtil.toFileObject(root.toFile());
            }
        };
        List<String> keys;
        try (var files = Files.list(root)) {
            keys = files.filter(file -> file.toString().endsWith(".dds"))
                    .limit(12).map(file -> file.getFileName().toString()).toList();
        }
        if (keys.size() != 12) {
            throw new AssertionError("Pass the bundled materials directory");
        }
        System.out.println("Asset root " + assets.getAssetFolder() + ", first file "
                + assets.getAssetFolder().getFileObject(keys.getFirst()));
        var cpu = com.jme3.gde.core.properties.preview.TexturePreview.class
                .getDeclaredMethod("cpuFrame", String.class, int.class, int.class);
        cpu.setAccessible(true);
        Object probe = cpu.invoke(new com.jme3.gde.core.properties.preview.TexturePreview(assets),
                keys.getFirst(), 32, 32);
        if (probe == null) {
            throw new AssertionError("CPU asset root lookup failed");
        }
        javax.swing.JTable table = new javax.swing.JTable(3, 4);
        table.setRowHeight(48);
        table.setSize(480, 144);
        int[] ownerRepaints = new int[1];
        javax.swing.RepaintManager originalManager = javax.swing.RepaintManager.currentManager(table);
        javax.swing.RepaintManager countingManager = new javax.swing.RepaintManager() {
            @Override
            public void addDirtyRegion(javax.swing.JComponent component, int x, int y, int width, int height) {
                if (component == table) {
                    if (!SwingUtilities.isEventDispatchThread()) {
                        throw new AssertionError("Table repaint must be scheduled on EDT");
                    }
                    ownerRepaints[0]++;
                }
                super.addDirtyRegion(component, x, y, width, height);
            }
        };
        SwingUtilities.invokeAndWait(() -> javax.swing.RepaintManager.setCurrentManager(countingManager));
        TerrainTexturePreviews previews = new TerrainTexturePreviews(assets, table::repaint);
        List<JButton> buttons = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            for (String key : keys) {
                JButton button = new JButton();
                buttons.add(button);
                previews.request(key, button);
            }
        });
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(45);
        int[] completed = new int[1];
        while (System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> {
                completed[0] = (int) buttons.stream().filter(button -> button.getIcon() != null).count();
            });
            if (completed[0] == 12) {
                break;
            }
            Thread.sleep(50);
        }
        SwingUtilities.invokeAndWait(() -> {
            if (ownerRepaints[0] < 12) {
                throw new AssertionError("Icon installation did not invalidate JTable: " + ownerRepaints[0]);
            }
            table.setDefaultRenderer(Object.class, (owner, value, selected, focus, row, column) ->
                    buttons.get(row * 4 + column));
            java.awt.image.BufferedImage painted = new java.awt.image.BufferedImage(480, 144,
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D graphics = painted.createGraphics();
            try {
                table.paint(graphics);
            } finally {
                graphics.dispose();
            }
            try {
                Path capture = Path.of(System.getProperty("terrain.test.capture", "build/terrain-dds-refresh.png"));
                Files.createDirectories(capture.toAbsolutePath().getParent());
                javax.imageio.ImageIO.write(painted, "png", capture.toFile());
            } catch (java.io.IOException failure) {
                throw new RuntimeException(failure);
            }
            previews.clear();
            int beforeCleanupProbe = ownerRepaints[0];
            for (JButton button : buttons) {
                button.setIcon(null);
            }
            if (ownerRepaints[0] != beforeCleanupProbe) {
                throw new AssertionError("Disposed previews retained their table listeners");
            }
            javax.swing.RepaintManager.setCurrentManager(originalManager);
        });
        if (completed[0] != 12) {
            throw new AssertionError("Only " + completed[0] + "/12 DDS previews completed");
        }
        System.out.println("TERRAIN_DDS_PREVIEWS_PASS: 12 icons, JTable repaint on EDT, real table paint and listener cleanup");
        System.exit(0);
    }
}
