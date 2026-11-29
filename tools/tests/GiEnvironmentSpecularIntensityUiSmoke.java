package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.environment.EnvironmentLightControl;
import com.jme3.environment.gi.GiProbeData;
import com.jme3.environment.gi.GiProbeGrid;
import com.jme3.environment.gi.GiProbeVolume;
import com.jme3.environment.sky.SkySettings;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.util.SkyFactory;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.openide.explorer.propertysheet.PropertySheet;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Isolated native AWT property, undo and persistence check; does not build or launch SDK.
 * Run with a task-owned scratch directory. The application uses the normal property
 * queue and renders an empty scene, not a synthetic material parameter override.
 */
public final class GiEnvironmentSpecularIntensityUiSmoke {
    private static final String PROPERTY = "EnvironmentLight specular GI intensity";
    private static final SceneUndoRedoManager UNDO = new SceneUndoRedoManager();
    private static SceneApplication app;
    private static ProjectAssetManager assets;
    private static DataObject file;
    private static GiProbeVolume volume;
    private static GiProbeData baked;
    private static JmeGiProbeVolume explorer;
    private static org.openide.nodes.Node.Property<Float> property;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(UNDO, GiEnvironmentSpecularIntensityUiSmoke.class.getClassLoader()),
                    Lookups.metaInfServices(GiEnvironmentSpecularIntensityUiSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            run(Path.of(args[0]).toAbsolutePath());
            System.out.println("GI_ENVIRONMENT_SPECULAR_INTENSITY_UI_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    @SuppressWarnings("unchecked")
    private static void run(Path scratch) throws Exception {
        Files.createDirectories(scratch);
        Path work = Files.createTempDirectory(scratch, "probe-environment-specular-");
        Files.createFile(work.resolve("scene.dat"));
        FileUtil.refreshFor(work.toFile());
        var folder = FileUtil.toFileObject(FileUtil.normalizeFile(work.toFile()));
        file = DataObject.find(folder.getFileObject("scene.dat"));
        assets = new ProjectAssetManager(folder);
        app = SceneApplication.getApplication();
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame("Probe environment specular property check");
            frame.add(app.getMainPanel());
            frame.setSize(760, 420);
            frame.setLocation(-10000, -10000);
            frame.setVisible(true);
        });
        app.setGiPreviewEnabled(false);
        app.enqueue(() -> {
            Node scene = new Node("Probe intensity fixture");
            volume = new GiProbeVolume();
            volume.configure(new Vector3f(2f, 2f, 2f), 2, 2, 2);
            scene.attachChild(volume);
            scene.updateGeometricState();
            var constructor = GiProbeData.class.getDeclaredConstructor(
                    GiProbeGrid.class, int.class, float[][].class, float[][].class);
            constructor.setAccessible(true);
            baked = constructor.newInstance(volume.getBakeGrid(), 2, new float[8][27], new float[8][8]);
            var publish = GiProbeVolume.class.getDeclaredMethod("publish", GiProbeData.class);
            publish.setAccessible(true);
            publish.invoke(volume, baked);
            app.getRootNode().attachChild(scene);
            verifyCreationDefaults();
            return null;
        }).get(30, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> {
            JmeSpatialChildren children = new JmeSpatialChildren(volume);
            children.setDataObject(file);
            explorer = new JmeGiProbeVolume(volume, children);
            property = findProperty(explorer);
            require(property != null && property.canWrite(), "Environment reflection multiplier not editable");
            require(property.supportsDefaultValue(), "Multiplier lacks Restore Default");
            require(property.getShortDescription().contains("local reflection probes"), "Tooltip does not state scope");
            PropertySheet sheet = new PropertySheet();
            sheet.setNodes(new org.openide.nodes.Node[]{explorer});
        });
        sync();
        assertValue(0.05f);
        SwingUtilities.invokeAndWait(UNDO::discardAllEdits);
        file.setModified(false);
        edit(0.25f);
        assertValue(0.25f);
        require(file.isModified(), "Property edit did not mark scene modified");
        require(UNDO.canUndo(), "Property edit was not undoable");
        SwingUtilities.invokeAndWait(UNDO::undo);
        sync();
        assertValue(0.05f);
        require(!UNDO.canUndo(), "One edit created multiple undo steps");
        SwingUtilities.invokeAndWait(UNDO::redo);
        sync();
        assertValue(0.25f);
        edit(1f);
        assertValue(1f);
        edit(1.5f);
        assertValue(1.5f);
        SwingUtilities.invokeAndWait(() -> {
            try {
                property.restoreDefaultValue();
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        sync();
        assertValue(0.05f);
        for (Float invalid : new Float[]{-1f, Float.NaN, Float.POSITIVE_INFINITY, null}) {
            file.setModified(false);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    property.setValue(invalid);
                    throw new AssertionError("Invalid value was accepted: " + invalid);
                } catch (IllegalArgumentException expected) {
                    // Validation must happen before the common queued mutation.
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
            });
            sync();
            assertValue(0.05f);
            require(!file.isModified(), "Rejected edit dirtied scene");
        }
        edit(0.4f);
        byte[] saved = app.enqueue(() -> {
            require(volume.getData() == baked, "Runtime edit invalidated bake");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            BinaryExporter.getInstance().save(volume, output);
            return output.toByteArray();
        }).get(30, TimeUnit.SECONDS);
        BinaryImporter importer = new BinaryImporter();
        importer.setAssetManager(assets);
        GiProbeVolume reopened = (GiProbeVolume) importer.load(saved);
        reopened.updateGeometricState();
        require(getIntensity(reopened) == 0.4f && reopened.getData() != null, "J3O lost multiplier or bake");
        SwingUtilities.invokeAndWait(() -> {
            var children = new JmeSpatialChildren(reopened);
            children.setDataObject(file);
            JmeGiProbeVolume node = new JmeGiProbeVolume(reopened, children);
            node.setReadOnly(true);
            var readOnly = findProperty(node);
            require(!readOnly.canWrite() && !readOnly.supportsDefaultValue(), "Read-only node allows edits");
        });
    }

    private static void verifyCreationDefaults() {
        for (SkySettings.Mode mode : SkySettings.Mode.values()) {
            for (SkySettings.TextureMode layout : SkySettings.TextureMode.values()) {
                SkySettings settings = new SkySettings();
                settings.setMode(mode);
                settings.setTextureMode(layout);
                var sky = SkyFactory.createSky(assets, settings);
                var environment = sky.getControl(EnvironmentLightControl.class).getLight();
                require(environment.getIntensity() == (mode == SkySettings.Mode.Texture ? 0.65f : 1f),
                        "Incorrect new environment default: " + mode + "/" + layout);
                environment.setIntensity(0.23f);
                settings.setMode(mode == SkySettings.Mode.Texture
                        ? SkySettings.Mode.Procedural : SkySettings.Mode.Texture);
                require(environment.getIntensity() == 0.23f, "Changing mode overwrote authored intensity");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static org.openide.nodes.Node.Property<Float> findProperty(JmeGiProbeVolume node) {
        var properties = node.getPropertySet("giVolume");
        require(properties != null, "GI volume properties missing");
        for (var candidate : properties.getProperties()) {
            if (PROPERTY.equals(candidate.getName())) {
                return (org.openide.nodes.Node.Property<Float>) candidate;
            }
        }
        throw new AssertionError("Environment reflection multiplier missing");
    }

    private static void edit(float value) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                property.setValue(value);
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        sync();
    }

    private static void sync() throws Exception {
        app.enqueue(() -> {
            ((com.jme3.gde.core.properties.SceneExplorerProperty<?>) property).syncValue();
            return null;
        }).get(30, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> { });
    }

    private static void assertValue(float expected) throws Exception {
        float value = app.enqueue(() -> {
            require(volume.getData() == baked, "Runtime multiplier edit replaced or invalidated baked data");
            return getIntensity(volume);
        }).get(30, TimeUnit.SECONDS);
        AtomicReference<Float> shown = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                shown.set(property.getValue());
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        require(value == expected && shown.get() != null && shown.get() == expected,
                "Wrong multiplier: scene=" + value + ", editor=" + shown.get() + ", expected=" + expected);
    }

    private static float getIntensity(GiProbeVolume target) throws Exception {
        return ((Number) GiProbeVolume.class.getMethod("getEnvironmentSpecularIntensity").invoke(target)).floatValue();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
