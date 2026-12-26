/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.scenecomposer;

import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.sceneexplorer.nodes.JmeNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeSpatialChildren;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.light.DirectionalLight;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.post.WorldSettings;
import com.jme3.scene.Node;
import com.jme3.system.awt.AwtPanel;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.util.BufferUtils;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import javax.swing.JFrame;
import javax.swing.JButton;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Standalone OpenGL/AWT preview. Run in its own JVM with the desktop native libraries. */
public final class FogColorSmoke {
    private static final SceneUndoRedoManager UNDO = new SceneUndoRedoManager();
    private static final Node ROOT = new Node("Fog test");
    private static final WorldSettings WORLD = new WorldSettings();
    private static SceneApplication app;
    private static EditorVolumetricFogPanel panel;
    private static JSpinner density;
    private static JSpinner pixelSize;
    private static JSpinner depthSlices;
    private static JButton apply;
    private static JButton defaults;
    private static SceneRequest request;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(UNDO, FogColorSmoke.class.getClassLoader()),
                    Lookups.metaInfServices(FogColorSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        System.setProperty("jme.sdk.previewRGI", "OpenGL");
        System.setProperty("jme.sdk.previewOpenGL", "4.3");
        try {
            checkColorEdit();
            System.out.println("FOG_COLOR_AWT_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void checkColorEdit() throws Exception {
        var directory = Files.createTempDirectory("fog-color-").toRealPath();
        Files.createFile(directory.resolve("scene.dat"));
        FileUtil.refreshFor(directory.toFile());
        var folder = FileUtil.toFileObject(directory.toFile());
        var file = DataObject.find(folder.getFileObject("scene.dat"));
        var assets = new ProjectAssetManager(folder);
        app = SceneApplication.getApplication();
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            frame.add(app.getMainPanel());
            frame.setSize(640, 360);
            frame.setLocation(-10000, -10000);
            frame.setVisible(true);
        });
        render(() -> {
            WORLD.setVolumetricFogEnabled(true);
            WORLD.setVolumetricFogDensity(.02f);
            WORLD.setVolumetricFogHeightFalloff(0f);
            ROOT.addControl(WORLD);
            DirectionalLight sun = new DirectionalLight(new Vector3f(0, -1, 0), ColorRGBA.White.clone());
            sun.setVolumetricScatteringIntensity(4f);
            ROOT.addLight(sun);
            app.getRootNode().attachChild(ROOT);
            return null;
        });
        SwingUtilities.invokeAndWait(() -> {
            JmeSpatialChildren children = new JmeSpatialChildren(ROOT);
            children.setDataObject(file);
            request = new SceneRequest(app, new JmeNode(ROOT, children), assets);
            request.setDataObject(file);
            panel = new EditorVolumetricFogPanel();
            for (var component : panel.getComponents()) {
                if (component instanceof javax.swing.JLabel label && "Density".equals(label.getText())) {
                    density = (JSpinner) label.getLabelFor();
                }
                if (component instanceof javax.swing.JLabel label && "Grid pixel size".equals(label.getText())) {
                    pixelSize = (JSpinner) label.getLabelFor();
                }
                if (component instanceof javax.swing.JLabel label && "Depth slices".equals(label.getText())) {
                    depthSlices = (JSpinner) label.getLabelFor();
                }
                if (component instanceof JButton button && "Apply".equals(button.getText())) {
                    apply = button;
                }
                if (component instanceof JButton button && "Restore defaults".equals(button.getText())) {
                    defaults = button;
                }
            }
        });
        render(() -> {
            var current = SceneApplication.class.getDeclaredField("currentSceneRequest");
            current.setAccessible(true);
            current.set(app, request);
            return null;
        });
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            frame.add(panel);
            frame.pack();
            frame.setLocation(-10000, -10000);
            frame.setVisible(true);
        });
        sync();
        SwingUtilities.invokeAndWait(() -> {
            require(density.isEnabled(), "No editable scene");
            density.setValue(.07d);
            panel.acceptColor(null);
        });
        sync();
        require(!UNDO.canUndo(), "Cancel committed an edit");
        int white = sample();
        SwingUtilities.invokeAndWait(() -> panel.acceptColor(new Color(255, 153, 51)));
        sync();
        ColorRGBA orange = new ColorRGBA().setAsSrgb(1f, .6f, .2f, 1f);
        require(render(() -> WORLD.getVolumetricFogColor().equals(orange)
                && WORLD.getVolumetricFogDensity() == .02f && WORLD.isVolumetricFogEnabled()), "Color not applied");
        int tinted = sample();
        System.out.printf("Fog RGB %06x -> %06x%n", white, tinted);
        require((tinted & 255) + 8 < (white & 255), "Blue scattering did not decrease");
        require(file.isModified(), "Color edit did not mark the scene modified");
        SwingUtilities.invokeAndWait(() -> {
            require(density.getValue().equals(.07d), "Unapplied density lost");
            UNDO.undo();
        });
        sync();
        require(render(() -> WORLD.getVolumetricFogColor().equals(ColorRGBA.White)), "Undo failed");
        require(Math.abs((sample() & 255) - (white & 255)) <= 3, "Undo did not restore the preview");
        SwingUtilities.invokeAndWait(UNDO::redo);
        sync();
        SwingUtilities.invokeAndWait(() -> {
            require(pixelSize.getValue().equals(0) && depthSlices.getValue().equals(48), "Incorrect grid defaults");
            density.setValue(.02d);
            pixelSize.setValue(8);
            depthSlices.setValue(65);
            apply.doClick();
        });
        sync();
        require(render(() -> WORLD.getVolumetricFogGridPixelSize() == 8
                && WORLD.getVolumetricFogGridSizeZ() == 65), "Grid edit failed");
        require(Math.abs((sample() & 255) - (tinted & 255)) <= 3, "Grid resize changed uniform fog");
        SwingUtilities.invokeAndWait(UNDO::undo);
        sync();
        require(render(() -> WORLD.getVolumetricFogGridPixelSize() == 0
                && WORLD.getVolumetricFogGridSizeZ() == 48), "Grid undo failed");
        SwingUtilities.invokeAndWait(UNDO::redo);
        sync();
        byte[] bytes = render(() -> {
            ByteArrayOutputStream stream = new ByteArrayOutputStream();
            BinaryExporter.getInstance().save(ROOT, stream);
            return stream.toByteArray();
        });
        Node saved = (Node) new BinaryImporter().load(bytes);
        require(saved.getControl(WorldSettings.class).getVolumetricFogColor().equals(orange), "Redo or save failed");
        require(saved.getControl(WorldSettings.class).getVolumetricFogGridPixelSize() == 8
                && saved.getControl(WorldSettings.class).getVolumetricFogGridSizeZ() == 65, "Grid save failed");
        SwingUtilities.invokeAndWait(defaults::doClick);
        sync();
        require(render(() -> WORLD.getVolumetricFogGridPixelSize() == 0
                && WORLD.getVolumetricFogGridSizeZ() == 48), "Grid reset failed");
    }

    private static int sample() throws Exception {
        // Wait for the queued edit and the next rendered AWT frame.
        for (int i = 0; i < 3; i++) {
            render(() -> null);
        }
        return render(() -> {
            var field = AwtPanel.class.getDeclaredField("fb");
            field.setAccessible(true);
            FrameBuffer target = (FrameBuffer) field.get(app.getMainPanel());
            int width = target.getWidth();
            int height = target.getHeight();
            var pixels = BufferUtils.createByteBuffer(width * height * 4);
            app.getRenderer().readFrameBufferWithFormat(target, pixels, Image.Format.RGBA8);
            int offset = 4 * ((height / 2) * width + width / 2);
            return ((pixels.get(offset) & 255) << 16) | ((pixels.get(offset + 1) & 255) << 8)
                    | (pixels.get(offset + 2) & 255);
        });
    }

    private static void sync() throws Exception {
        render(() -> null);
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static <T> T render(Callable<T> task) throws Exception {
        return app.enqueue(task).get(25, TimeUnit.SECONDS);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
