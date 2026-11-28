package com.jme3.gde.scenecomposer;

import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.util.EditorMessages;
import com.jme3.material.Material;
import com.jme3.post.WorldSettings;
import com.jme3.renderer.RenderPath;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;
import java.awt.BorderLayout;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Isolated native AWT check for scene-level reflection settings and J3O playback. */
public final class GiSpecularOcclusionUiSmoke {
    private static SceneApplication app;
    private static JFrame frame;
    private static JPanel holder;
    private static EditorGiStreamingPanel panel;
    private static DataObject file;
    private static ProjectAssetManager assets;
    private static Node scene;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(GiSpecularOcclusionUiSmoke.class.getClassLoader()),
                    Lookups.metaInfServices(GiSpecularOcclusionUiSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            run(Path.of(args[0]).toAbsolutePath());
            System.out.println("GI_SPECULAR_OCCLUSION_UI_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(Path scratch) throws Exception {
        Files.createDirectories(scratch);
        Path work = Files.createTempDirectory(scratch, "scene-");
        Path disk = Files.createFile(work.resolve("scene.dat"));
        FileUtil.refreshFor(work.toFile());
        var folder = FileUtil.toFileObject(FileUtil.normalizeFile(work.toFile()));
        file = DataObject.find(folder.getFileObject(disk.getFileName().toString()));
        assets = new ProjectAssetManager(folder);
        app = SceneApplication.getApplication();
        SwingUtilities.invokeAndWait(() -> {
            frame = new JFrame("GI specular occlusion scene setting check");
            frame.add(app.getMainPanel(), BorderLayout.CENTER);
            holder = new JPanel(new BorderLayout());
            frame.add(holder, BorderLayout.EAST);
            frame.setSize(950, 550);
            frame.setLocation(-10000, -10000);
            frame.setVisible(true);
        });
        app.enqueue(() -> {
            scene = new Node("Scene settings fixture");
            Geometry geometry = new Geometry("Original material", new Box(1f, 1f, 1f));
            geometry.setMaterial(new Material(app.getAssetManager(), "Common/MatDefs/Light/PBRLighting.j3md"));
            scene.attachChild(geometry);
            app.getViewPort().setRenderPath(RenderPath.Forward);
            installScene(scene);
            return null;
        }).get(30, TimeUnit.SECONDS);
        app.setGiPreviewEnabled(false);
        showPanel();
        waitForUi(() -> checkbox().isEnabled(), "Scene setting not editable");
        require(!onEdt(() -> checkbox().isSelected()), "New scene must default off");
        require(!onEdt(() -> startSpinner().isEnabled() || endSpinner().isEnabled()),
                "Disabled setting must disable its range controls");
        require(onEdt(() -> spinnerValue(startSpinner()) == 0.1f && spinnerValue(endSpinner()) == 0.3f),
                "New range must default to 0.1 / 0.3");
        require(!viewEnabled(), "New preview must default off");
        setAndApply(true);
        waitForRender(true);
        waitForRange(0.1f, 0.3f);
        require(onEdt(() -> startSpinner().isEnabled() && endSpinner().isEnabled()),
                "Enabled setting must enable its range controls");
        roundTrip(true, 0.1f, 0.3f);
        setRangeAndApply(0.2f, 0.6f);
        waitForRange(0.2f, 0.6f);
        require(file.isModified(), "Scene setting must mark the J3O modified");
        require(originalMaterial().getParam("GiSpecularOcclusion") == null,
                "Scene toggle must not author a material parameter");
        require(originalMaterial().getParam("GiSpecularOcclusionRoughness") == null,
                "Scene range must not author a material parameter");
        long revision = worldRevision();
        setRangeAndApply(0.7f, 0.4f);
        require(onEdt(() -> validationShown()), "Invalid range must show a validation message");
        app.enqueue(() -> null).get(30, TimeUnit.SECONDS);
        require(worldRevision() == revision, "Invalid range must not enqueue a scene mutation");
        waitForRange(0.2f, 0.6f);
        setRangeAndApply(0.2f, 0.6f);
        byte[] enabled = roundTrip(true, 0.2f, 0.6f);
        replaceWithRoundTrip(enabled);
        showPanel();
        waitForUi(() -> checkbox().isEnabled() && checkbox().isSelected(), "Reopened scene lost enabled setting");
        require(onEdt(() -> spinnerValue(startSpinner()) == 0.2f && spinnerValue(endSpinner()) == 0.6f),
                "Reopened scene lost the roughness range");
        waitForRender(true);
        waitForRange(0.2f, 0.6f);
        setAndApply(false);
        waitForRender(false);
        require(!onEdt(() -> startSpinner().isEnabled() || endSpinner().isEnabled()),
                "Switching off must disable the range controls");
        roundTrip(false, 0.2f, 0.6f);
        setAndApply(true);
        waitForRender(true);
        SwingUtilities.invokeAndWait(() -> defaultsButton().doClick(0));
        waitForRender(false);
        waitForRange(0.1f, 0.3f);
        require(!onEdt(() -> checkbox().isSelected()), "Restore defaults must uncheck the option");
        require(onEdt(() -> spinnerValue(startSpinner()) == 0.1f && spinnerValue(endSpinner()) == 0.3f),
                "Restore defaults must reset the roughness range");
        app.enqueue(() -> {
            setRequest(null);
            app.getRootNode().detachAllChildren();
            return null;
        }).get(30, TimeUnit.SECONDS);
        waitForRender(false);
        SwingUtilities.invokeAndWait(() -> panel.sceneClosed(null));
        waitForUi(() -> !checkbox().isEnabled(), "Closed scene must disable the setting");
        SwingUtilities.invokeAndWait(frame::dispose);
        app.stop(true);
    }

    private static void installScene(Node root) throws Exception {
        app.getRootNode().detachAllChildren();
        app.getRootNode().attachChild(root);
        SceneRequest request = new SceneRequest(new Object(), root, assets);
        request.setDataObject(file);
        setRequest(request);
    }

    private static void setRequest(SceneRequest request) throws Exception {
        var field = SceneApplication.class.getDeclaredField("currentSceneRequest");
        field.setAccessible(true);
        field.set(app, request);
    }

    private static byte[] roundTrip(boolean expected, float start, float end) throws Exception {
        return app.enqueue(() -> {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            BinaryExporter.getInstance().save(scene, bytes);
            BinaryImporter importer = new BinaryImporter();
            importer.setAssetManager(app.getAssetManager());
            Node restored = (Node) importer.load(bytes.toByteArray());
            require(restored.getControl(WorldSettings.class).isGiSpecularOcclusionEnabled() == expected,
                    "J3O did not preserve scene reflection setting");
            require(restored.getControl(WorldSettings.class).getGiSpecularOcclusionRoughnessStart() == start
                    && restored.getControl(WorldSettings.class).getGiSpecularOcclusionRoughnessEnd() == end,
                    "J3O did not preserve scene roughness range");
            return bytes.toByteArray();
        }).get(30, TimeUnit.SECONDS);
    }

    private static void replaceWithRoundTrip(byte[] bytes) throws Exception {
        app.enqueue(() -> {
            BinaryImporter importer = new BinaryImporter();
            importer.setAssetManager(app.getAssetManager());
            scene = (Node) importer.load(bytes);
            installScene(scene);
            return null;
        }).get(30, TimeUnit.SECONDS);
    }

    private static Material originalMaterial() throws Exception {
        return app.enqueue(() -> ((Geometry) scene.getChild(0)).getMaterial()).get(30, TimeUnit.SECONDS);
    }

    private static void showPanel() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            holder.removeAll();
            panel = new EditorGiStreamingPanel();
            holder.add(panel);
            holder.revalidate();
            holder.repaint();
        });
    }

    private static JCheckBox checkbox() {
        for (var component : panel.getComponents()) {
            if (component instanceof JCheckBox box
                    && EditorMessages.text("GiSpecularOcclusion").equals(box.getText())) {
                return box;
            }
        }
        throw new AssertionError("GI specular occlusion checkbox missing");
    }

    private static JButton defaultsButton() {
        return button(EditorMessages.text("GiStreamingDefaults"));
    }

    private static JSpinner startSpinner() {
        return spinner(EditorMessages.text("GiSpecularRoughnessStart"));
    }

    private static JSpinner endSpinner() {
        return spinner(EditorMessages.text("GiSpecularRoughnessEnd"));
    }

    private static JSpinner spinner(String label) {
        var components = panel.getComponents();
        for (int index = 0; index + 1 < components.length; index++) {
            if (components[index] instanceof JLabel name && label.equals(name.getText())
                    && components[index + 1] instanceof JSpinner spinner) {
                return spinner;
            }
        }
        throw new AssertionError("Roughness spinner missing: " + label);
    }

    private static float spinnerValue(JSpinner spinner) {
        return ((Number) spinner.getValue()).floatValue();
    }

    private static boolean validationShown() {
        for (var component : panel.getComponents()) {
            if (component instanceof JLabel message
                    && EditorMessages.text("GiSpecularRoughnessInvalid").equals(message.getText())) {
                return true;
            }
        }
        return false;
    }

    private static JButton button(String text) {
        for (var component : panel.getComponents()) {
            if (component instanceof JButton button && text.equals(button.getText())) {
                return button;
            }
        }
        throw new AssertionError("Button missing: " + text);
    }

    private static void setAndApply(boolean enabled) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            if (checkbox().isSelected() != enabled) {
                checkbox().doClick(0);
            }
            button(EditorMessages.text("GiStreamingApply")).doClick(0);
        });
    }

    private static void setRangeAndApply(float start, float end) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            startSpinner().setValue((double) start);
            endSpinner().setValue((double) end);
            button(EditorMessages.text("GiStreamingApply")).doClick(0);
        });
    }

    private static long worldRevision() throws Exception {
        return app.enqueue(() -> scene.getControl(WorldSettings.class).getRevision()).get(30, TimeUnit.SECONDS);
    }

    private static boolean viewEnabled() throws Exception {
        return app.enqueue(() -> app.getViewPort().isGiSpecularOcclusionEnabled()).get(30, TimeUnit.SECONDS);
    }

    private static void waitForRender(boolean enabled) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        do {
            if (viewEnabled() == enabled) {
                return;
            }
            Thread.sleep(30);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Preview did not apply scene setting: " + enabled);
    }

    private static void waitForRange(float start, float end) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        do {
            boolean applied = app.enqueue(() -> app.getViewPort().getGiSpecularOcclusionRoughnessStart() == start
                    && app.getViewPort().getGiSpecularOcclusionRoughnessEnd() == end).get(30, TimeUnit.SECONDS);
            if (applied) {
                return;
            }
            Thread.sleep(30);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Preview did not apply roughness range: " + start + " / " + end);
    }

    private static void waitForUi(BooleanSupplier ready, String message) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        do {
            if (onEdt(ready)) {
                return;
            }
            Thread.sleep(30);
        } while (System.nanoTime() < deadline);
        throw new AssertionError(message);
    }

    private static boolean onEdt(BooleanSupplier query) throws Exception {
        AtomicReference<Boolean> answer = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> answer.set(query.getAsBoolean()));
        return answer.get();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
