package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.environment.EnvironmentLightControl;
import com.jme3.environment.sky.SkySettings;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.light.EnvironmentLight;
import com.jme3.light.DirectionalLight;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.util.SkyFactory;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Isolated native AWT/OpenGL interaction check; does not launch or build SDK. */
public final class SkyPairingEditorSmoke {
    private static final SceneUndoRedoManager UNDO = new SceneUndoRedoManager();
    private static SceneApplication app;
    private static JFrame frame;
    private static ProjectAssetManager assets;
    private static DataObject file;
    private static Node scene;
    private static Spatial sky;
    private static Spatial unrelatedSky;
    private static EnvironmentLight light;
    private static EnvironmentLight unrelatedLight;
    private static JmeNode explorer;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(UNDO, SkyPairingEditorSmoke.class.getClassLoader()),
                    Lookups.metaInfServices(SkyPairingEditorSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            run(Path.of(args[0]));
            System.out.println("SKY_PAIRING_EDITOR_SMOKE_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(Path scratch) throws Exception {
        Path work = Files.createTempDirectory(scratch, "sky-pairing-");
        Files.createFile(work.resolve("scene.dat"));
        writeCubemap(work.resolve("cube.dds"));
        FileUtil.refreshFor(work.toFile());
        var folder = FileUtil.toFileObject(FileUtil.normalizeFile(work.toFile()));
        file = DataObject.find(folder.getFileObject("scene.dat"));
        assets = new ProjectAssetManager(folder);
        app = SceneApplication.getApplication();
        SwingUtilities.invokeAndWait(() -> {
            frame = new JFrame("Sky pairing isolated AWT/OpenGL check");
            frame.add(app.getMainPanel());
            frame.setSize(640, 360);
            frame.setLocation(-10000, -10000);
            frame.setVisible(true);
        });
        app.enqueue(() -> {
            scene = new Node("Pairing fixture");
            scene.attachChild(new Node("Before"));
            sky = createSky();
            scene.attachChild(sky);
            scene.attachChild(new Node("Between"));
            unrelatedSky = createSky();
            scene.attachChild(unrelatedSky);
            light = sky.getControl(EnvironmentLightControl.class).getLight();
            unrelatedLight = unrelatedSky.getControl(EnvironmentLightControl.class).getLight();
            light.setName("Same name");
            unrelatedLight.setName("Same name");
            app.getRootNode().attachChild(scene);
            return null;
        }).get(30, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> {
            JmeSpatialChildren children = new JmeSpatialChildren(scene);
            children.setReadOnly(false);
            children.setDataObject(file);
            explorer = new JmeNode(scene, children);
            explorer.getChildren().getNodes(true);
        });

        verifySunReferenceAndCubemap();
        SwingUtilities.invokeAndWait(UNDO::discardAllEdits);

        delete(false);
        assertRemoved();
        undoAndRedo();
        SwingUtilities.invokeAndWait(UNDO::undo);
        flush();
        assertRestored();
        SwingUtilities.invokeAndWait(UNDO::discardAllEdits);
        delete(true);
        assertRemoved();
        undoAndRedo();
        SwingUtilities.invokeAndWait(UNDO::undo);
        flush();
        assertRestored();
        app.enqueue(() -> {
            light.setSourceMode(EnvironmentLight.SourceMode.Off);
            sky.getControl(EnvironmentLightControl.class).synchronizeParent();
            require(contains(scene, light), "Off removed the environment component");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            new BinaryExporter().save(scene, bytes);
            BinaryImporter importer = new BinaryImporter();
            importer.setAssetManager(assets);
            Node restored = (Node) importer.load(bytes.toByteArray());
            Spatial restoredSky = restored.getChild(1);
            EnvironmentLight restoredLight = restoredSky.getControl(EnvironmentLightControl.class).getLight();
            require(contains(restored, restoredLight), "J3O lost the exact paired light reference");
            require(restoredLight.getSourceMode() == EnvironmentLight.SourceMode.Off, "J3O lost Off mode");
            restoredSky.removeFromParent();
            require(!contains(restored, restoredLight), "Restored sky left orphan environment lighting");
            return null;
        }).get(30, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(frame::dispose);
        app.stop(true);
    }

    private static Spatial createSky() {
        Spatial result = SkyFactory.createSky(assets, new SkySettings());
        result.setCullHint(Spatial.CullHint.Always);
        result.getControl(EnvironmentLightControl.class).getLight().setSourceMode(EnvironmentLight.SourceMode.Off);
        return result;
    }

    private static void verifySunReferenceAndCubemap() throws Exception {
        SkySettings source = new SkySettings();
        DirectionalLight first = new DirectionalLight();
        DirectionalLight second = new DirectionalLight();
        first.setName("Same sun name");
        second.setName("Same sun name");
        SourceOwner owner = new SourceOwner();
        owner.addToLookup(assets);
        owner.addToLookup(scene);
        SkySunLightProperty reference = new SkySunLightProperty(source, owner);
        app.enqueue(() -> {
            scene.addLight(first);
            scene.addLight(second);
            source.setSunMode(SkySettings.SunMode.DirectionalLight);
            source.setSunLight(first);
            reference.syncValue();
            SkySettings textureSource = new SkySettings();
            textureSource.setMode(SkySettings.Mode.Texture);
            textureSource.setTextureMode(SkySettings.TextureMode.CubeMap);
            var loaded = assets.loadTexture("cube.dds");
            var ordinary = new com.jme3.texture.Texture2D(loaded.getImage());
            ordinary.setKey(new com.jme3.asset.TextureKey("cube.dds", true));
            SkyTextureProperty property = new SkyTextureProperty(textureSource, owner, "Texture", "Cubemap");
            property.setSuperValue(ordinary, false);
            require(textureSource.getTexture() instanceof com.jme3.texture.TextureCubeMap, "Cubemap property retained a 2D texture");
            require(((com.jme3.asset.TextureKey) textureSource.getTexture().getKey()).getTextureTypeHint()
                    == com.jme3.texture.Texture.Type.CubeMap, "Cubemap type hint did not persist");
            require(textureSource.getTexture().getImage().getData().size() == 6, "Cubemap lost one of its faces");
            return null;
        }).get(30, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> {
            try {
                require(reference.getValue() == first, "Property snapshot cloned a sun reference");
                reference.setValue(second);
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        });
        flush();
        require(source.getSunLight() == second, "Sun setter cloned or resolved by name");
        SwingUtilities.invokeAndWait(UNDO::undo);
        flush();
        require(source.getSunLight() == first, "Sun reference undo did not preserve identity");
        AtomicReference<java.beans.PropertyEditor> editor = new AtomicReference<>();
        AtomicReference<javax.swing.JPanel> panel = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            editor.set(reference.getPropertyEditor());
            editor.get().setValue(first);
            panel.set((javax.swing.JPanel) editor.get().getCustomEditor());
        });
        flush();
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JComboBox<?> choices = (javax.swing.JComboBox<?>) ((java.awt.BorderLayout) panel.get().getLayout())
                    .getLayoutComponent(java.awt.BorderLayout.CENTER);
            require(choices.getItemCount() == 3, "Sun picker did not list both same-name directional lights");
            require(!choices.getItemAt(1).toString().equals(choices.getItemAt(2).toString()), "Sun choices were ambiguous");
            choices.setSelectedIndex(2);
            require(editor.get().getValue() == second, "Sun picker lost selected object identity");
        });
    }

    private static void writeCubemap(Path file) throws Exception {
        java.nio.ByteBuffer data = java.nio.ByteBuffer.allocate(128 + 24).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        data.putInt(0x20534444);
        data.putInt(124);
        data.putInt(0x100f);
        data.putInt(1);
        data.putInt(1);
        data.putInt(4);
        data.putInt(0);
        data.putInt(0);
        for (int i = 0; i < 11; i++) {
            data.putInt(0);
        }
        data.putInt(32);
        data.putInt(0x41);
        data.putInt(0);
        data.putInt(32);
        data.putInt(0x00ff0000);
        data.putInt(0x0000ff00);
        data.putInt(0x000000ff);
        data.putInt(0xff000000);
        data.putInt(0x1008);
        data.putInt(0xfe00);
        data.putInt(0);
        data.putInt(0);
        data.putInt(0);
        for (int face = 0; face < 6; face++) {
            data.putInt(0xff102030 + face * 0x10101);
        }
        Files.write(file, data.array());
    }

    private static final class SourceOwner extends AbstractSceneExplorerNode {
        SourceOwner() {
            super(org.openide.nodes.Children.LEAF);
        }
        @Override
        public Class getExplorerObjectClass() {
            return SkySettings.class;
        }
    }

    private static void delete(boolean selectLight) throws Exception {
        AtomicReference<org.openide.nodes.Node> selected = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            explorer.refresh(false);
            if (selectLight) {
                for (org.openide.nodes.Node child : explorer.getChildren().getNodes(true)) {
                    if (child.getLookup().lookup(EnvironmentLight.class) == light) {
                        selected.set(child);
                    }
                }
            } else {
                selected.set(explorer.getChild(sky));
            }
        });
        require(selected.get() != null, "Paired explorer node missing");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch returned = new CountDownLatch(1);
        AtomicReference<Throwable> error = new AtomicReference<>();
        app.enqueue(() -> {
            blocked.countDown();
            release.await(10, TimeUnit.SECONDS);
            return null;
        });
        require(blocked.await(10, TimeUnit.SECONDS), "Render queue did not start");
        SwingUtilities.invokeLater(() -> {
            try {
                selected.get().destroy();
            } catch (Throwable failure) {
                error.set(failure);
            } finally {
                returned.countDown();
            }
        });
        boolean asynchronous = returned.await(2, TimeUnit.SECONDS);
        release.countDown();
        require(asynchronous, "Initial deletion blocked EDT on the render queue");
        require(error.get() == null, "Deletion failed: " + error.get());
        flush();
        require(file.isModified(), "Deletion did not mark the scene dirty");
        require(UNDO.canUndo(), "Deletion did not register undo");
    }

    private static void undoAndRedo() throws Exception {
        SwingUtilities.invokeAndWait(UNDO::undo);
        flush();
        assertRestored();
        require(!UNDO.canUndo(), "One paired deletion created multiple undo edits");
        SwingUtilities.invokeAndWait(UNDO::redo);
        flush();
        assertRemoved();
    }

    private static void assertRemoved() throws Exception {
        app.enqueue(() -> {
            require(sky.getParent() == null && !contains(scene, light), "Pair not removed together");
            require(unrelatedSky.getParent() == scene && contains(scene, unrelatedLight), "Same-name unrelated pair was removed");
            return null;
        }).get(30, TimeUnit.SECONDS);
    }

    private static void assertRestored() throws Exception {
        app.enqueue(() -> {
            require(scene.getChild(1) == sky && contains(scene, light), "Undo lost identity or child position");
            require(sky.getControl(EnvironmentLightControl.class).getLight() == light, "Undo changed paired identity");
            require(unrelatedSky.getParent() == scene && contains(scene, unrelatedLight), "Undo changed unrelated pair");
            return null;
        }).get(30, TimeUnit.SECONDS);
    }

    private static boolean contains(Spatial owner, EnvironmentLight target) {
        for (var value : owner.getLocalLightList()) {
            if (value == target) {
                return true;
            }
        }
        return false;
    }

    private static void flush() throws Exception {
        app.enqueue(() -> null).get(30, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> { });
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
