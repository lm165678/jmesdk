package com.jme3.gde.terraineditor;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.material.Material;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Isolated Swing dialog interaction; no SceneApplication or SDK startup. */
public final class TerrainMicroDetailDialogSmoke {
    private static JButton button(Container parent, String text) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JButton candidate && text.equals(candidate.getText())) {
                return candidate;
            }
            if (child instanceof Container container) {
                JButton found = button(container, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(root);
        var assets = new DesktopAssetManager(true);
        assets.registerLocator(root.toString(), FileLocator.class);
        Material material = new Material(assets, "Common/MatDefs/Terrain/PBRTerrain.j3md");
        material.setBoolean("TerrainWorldMapping", true);
        AtomicReference<TerrainMicroDetailTool.Saved> saved = new AtomicReference<>();
        AtomicReference<JDialog> dialog = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            TerrainMicroDetailTool.show(material.clone(), 0, root, assets, saved::set, () -> { });
            for (Window window : Window.getWindows()) {
                if (window instanceof JDialog candidate && candidate.isVisible()) {
                    dialog.set(candidate);
                }
            }
            button(dialog.get(), "Save and apply").doClick();
        });
        long deadline = System.nanoTime() + 30_000_000_000L;
        while (saved.get() == null && System.nanoTime() < deadline) {
            Thread.sleep(25);
        }
        SwingUtilities.invokeAndWait(() -> {
            try {
                if (saved.get() == null) {
                    throw new AssertionError("Dialog failed to publish generated resources");
                }
                var window = dialog.get();
                BufferedImage image = new BufferedImage(window.getWidth(), window.getHeight(), BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics();
                window.paint(graphics);
                graphics.dispose();
                ImageIO.write(image, "png", root.resolve("dialog.png").toFile());
                button(window, "Close").doClick();
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        System.out.println("TERRAIN_DETAIL_DIALOG_PASS worker/save/callback/preview/close");
        System.exit(0);
    }
}
