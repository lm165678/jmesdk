package com.jme3.gde.core.scene.vegetation;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.input.InputManager;
import com.jme3.input.KeyInput;
import com.jme3.input.event.KeyInputEvent;
import com.jme3.material.Material;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;
import com.jme3.scene.vegetation.VegetationInstancedNode;
import com.jme3.scene.vegetation.VegetationType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import javax.swing.undo.UndoableEdit;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.LocalFileSystem;
import org.openide.loaders.DataObject;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Real controller input against dummy devices; the SDK application constructor never runs. */
public final class VegetationInputLifecycleSmoke {
    private static final RecordingUndo HISTORY = new RecordingUndo();

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        Path directory = Files.createTempDirectory(Path.of(args[0]), "vegetation-input-");
        LocalFileSystem filesystem = new LocalFileSystem();
        filesystem.setRootDirectory(directory.toFile());
        ProjectAssetManager assets = new ProjectAssetManager(filesystem.getRoot());
        Node root = new Node("Diagnostic level");
        Geometry floor = new Geometry("Mesh surface", new Box(64, .5f, 64));
        floor.setMaterial(new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md"));
        root.attachChild(floor);
        root.updateGeometricState();
        Camera camera = new Camera(640, 480);
        camera.setFrustumPerspective(45, 640f / 480, .1f, 1000);
        camera.setLocation(new Vector3f(0, 20, 0));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Z);
        InputManager input = new InputManager(new com.jme3.input.dummy.DummyMouseInput(),
                new com.jme3.input.dummy.DummyKeyInput(), null, null);
        var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        // Allocate just a service fixture; SceneApplication() would start SDK graphics.
        SceneApplication app = (SceneApplication) unsafe.allocateInstance(SceneApplication.class);
        set(app, "cam", camera);
        set(app, "inputManager", input);
        set(app, "stateManager", new com.jme3.app.state.AppStateManager(app));
        set(app, "taskQueue", new java.util.concurrent.ConcurrentLinkedQueue<>());
        set(app, "rootNode", root);
        // The constructor-free fixture still needs both preview guards around queued scene tasks.
        for (String field : List.of("giPreview", "vtPreview")) {
            var ctor = SceneApplication.class.getDeclaredField(field).getType().getDeclaredConstructor();
            ctor.setAccessible(true);
            set(app, field, ctor.newInstance());
        }
        var singleton = SceneApplication.class.getDeclaredField("application");
        singleton.setAccessible(true);
        Object previous = singleton.get(null);
        singleton.set(null, app);
        try {
            SceneRequest scene = new SceneRequest(new Object(), root, assets);
            scene.setToolNode(new Node("Diagnostic tools"));
            var file = FileUtil.createMemoryFileSystem().getRoot().createData("scene.data");
            scene.setDataObject(DataObject.find(file));
            set(app, "currentSceneRequest", scene);
            Geometry prototype = new Geometry("Plant", new Box(.1f, 1, .1f));
            prototype.setMaterial(new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md"));
            var type = VegetationType.defaults("Plant", "Models/Plant.j3o")
                    .withSettings(.5f, .1f, 1, 1, 0, 45, -100, 100, true, true, true, "");
            var brush = VegetationStroke.BrushType.prepare(type, "Vegetation/Plant.j3v", prototype);
            var settings = new VegetationEditorPanel.Settings(4, 1, 16, 0, true, List.of(brush));
            AtomicInteger exits = new AtomicInteger();
            var controller = new VegetationCameraController(scene, ignored -> { }, exits::incrementAndGet);
            set(controller, "mouseX", 320);
            set(controller, "mouseY", 240);
            controller.configure(settings);
            check(!controller.useCameraControls(), "Active brush did not own input");
            controller.onAction("MouseButtonLeft", true, .016f);
            controller.update(.1f);
            check(count(root) > 0 && HISTORY.edits.isEmpty(), "Pressed brush did not create an unfinished stroke");
            controller.onAction("MouseButtonLeft", false, .016f);
            check(HISTORY.edits.size() == 1, "Mouse release did not commit one undo edit");
            int original = count(root);
            for (int mode : new int[]{0, 1}) {
                controller.configure(new VegetationEditorPanel.Settings(4, 1, 128, mode, true, List.of(brush), 8));
                controller.onAction("MouseButtonLeft", true, .016f);
                controller.update(.1f);
                controller.onAction("MouseButtonLeft", false, .016f);
                var layer = (com.jme3.scene.instancing.FastInstancedNode) root.getChild("Plant (Fast)");
                check(layer != null && layer.getCellSize() == 8 && (layer.getInstanceCount() > 0) == (mode == 0),
                        "Input did not reach fast paint/erase");
                check(count(root) == original && HISTORY.edits.size() == 2 + mode, "Brush modes crossed");
            }
            controller.configure(settings);
            controller.onKeyEvent(new KeyInputEvent(KeyInput.KEY_LSHIFT, (char) 0, true, false));
            controller.onKeyEvent(new KeyInputEvent(KeyInput.KEY_RSHIFT, (char) 0, true, false));
            controller.onKeyEvent(new KeyInputEvent(KeyInput.KEY_LSHIFT, (char) 0, false, false));
            check(controller.useCameraControls(), "Releasing one Shift cleared the other held Shift");
            controller.onKeyEvent(new KeyInputEvent(KeyInput.KEY_RSHIFT, (char) 0, false, false));
            check(!controller.useCameraControls(), "Brush did not regain input after both Shift keys were released");
            controller.onKeyEvent(new KeyInputEvent(KeyInput.KEY_ESCAPE, (char) 0, true, false));
            SwingUtilities.invokeAndWait(() -> { });
            check(exits.get() == 1, "Escape did not request editor exit");
            controller.onAction("MouseButtonLeft", true, .016f);
            controller.update(.1f);
            int historyBeforeClose = HISTORY.edits.size();
            set(app, "currentSceneRequest", null);
            controller.resetInputState();
            check(HISTORY.edits.size() == historyBeforeClose, "Late reset appended an old stroke to cleared scene history");
            controller.disable();
            var drain = com.jme3.app.LegacyApplication.class.getDeclaredMethod("runQueuedTasks");
            drain.setAccessible(true);
            drain.invoke(app);
            SwingUtilities.invokeAndWait(() -> { });
            check(scene.getToolNode().getQuantity() == 0, "Disabled controller retained its brush geometry");
            System.out.println("VEGETATION_INPUT_LIFECYCLE_PASS real-controller click stroke-undo dual-shift escape late-close disabled-release");
        } finally {
            singleton.set(null, previous);
        }
    }

    private static int count(Node root) {
        int[] total = {0};
        root.depthFirstTraversal(spatial -> {
            if (spatial instanceof VegetationInstancedNode collection) {
                total[0] += collection.getPlacementCount();
            }
        });
        return total[0];
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try {
                var field = type.getDeclaredField(name);
                field.setAccessible(true);
                field.set(owner, value);
                return;
            } catch (NoSuchFieldException ignored) {
                // Continue into the engine/base controller for fixture-only fields.
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(HISTORY), Lookups.metaInfServices(VegetationInputLifecycleSmoke.class.getClassLoader()));
        }
    }

    private static final class RecordingUndo extends SceneUndoRedoManager {
        final List<UndoableEdit> edits = new ArrayList<>();

        @Override
        public void addEdit(Object source, UndoableEdit edit) {
            edits.add(edit);
        }
    }
}
