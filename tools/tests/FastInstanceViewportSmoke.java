package com.jme3.gde.scenecomposer;

import com.jme3.asset.AssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.scene.instances.FastInstanceProperties;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.input.KeyInput;
import com.jme3.input.event.KeyInputEvent;
import com.jme3.material.Material;
import com.jme3.math.Quaternion;
import com.jme3.math.Transform;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.FastInstancedNode;
import com.jme3.scene.shape.Box;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.nodes.Sheet;
import org.openide.util.Lookup;

/** Render-thread fixture used by TransformGizmoSmoke on the AWT canvas. */
public final class FastInstanceViewportSmoke {
    public static void verifyToggle(SceneApplication app, SceneComposerToolController tools,
            Node scene, Spatial previous) throws Exception {
        var layer = app.enqueue(() -> {
            var owner = new FastInstancedNode("grass3", new Box(.25f, .25f, .25f),
                    new Material(app.getAssetManager(), "Common/MatDefs/Misc/Unshaded.j3md"));
            owner.addInstance(new Transform());
            scene.attachChild(owner);
            scene.updateGeometricState();
            tools.setSelectedSpatials(List.of(owner));
            tools.doUpdateSelection(owner);
            return new FastInstanceProperties(owner, false, () -> {});
        }).get(30, TimeUnit.SECONDS);
        for (int id : new int[]{-1, 0}) {
            app.enqueue(() -> {
                tools.setFastProperties(layer);
                layer.select(id);
                tools.update(0);
                verifyHighlight(app, tools, true);
                pressG(tools);
                return null;
            }).get(30, TimeUnit.SECONDS);
            app.enqueue(() -> {
                verifyHighlight(app, tools, false);
                check(layer.id() == id, "G cleared the fast selection");
                pressG(tools);
                return null;
            }).get(30, TimeUnit.SECONDS);
            app.enqueue(() -> {
                verifyHighlight(app, tools, true);
                check(layer.id() == id && tools.hasFastTarget() == (id >= 0), "G changed the target");
                return null;
            }).get(30, TimeUnit.SECONDS);
        }
        verifyDelete(app, tools, layer);
        app.enqueue(() -> {
            tools.setSelectionHighlightEnabled(false);
            tools.render(app.getRenderManager());
            tools.setFastProperties(null);
            tools.setSelectedSpatials(List.of(previous));
            tools.doUpdateSelection(previous);
            tools.update(0);
            layer.layer().removeFromParent();
            scene.updateGeometricState();
            tools.setSelectionHighlightEnabled(true);
            return null;
        }).get(30, TimeUnit.SECONDS);
        System.out.println("FAST_INSTANCE_G_TOGGLE_PASS");
    }

    private static void verifyDelete(SceneApplication app, SceneComposerToolController tools,
            FastInstanceProperties layer) throws Exception {
        var file = DataObject.find(FileUtil.createMemoryFileSystem().getRoot().createData("slot.test"));
        var current = SceneApplication.class.getDeclaredField("currentSceneRequest");
        current.setAccessible(true);
        app.enqueue(() -> {
            var request = new SceneRequest(tools, tools.getRootNode(), null);
            request.setDataObject(file);
            Object original = current.get(app);
            try {
                current.set(app, request);
                tools.doKeyPressed(new KeyInputEvent(KeyInput.KEY_DELETE, (char) 0, true, false));
                tools.doKeyPressed(new KeyInputEvent(KeyInput.KEY_DELETE, (char) 0, false, false));
                check(file.isModified() && layer.id() == -1 && !layer.layer().hasInstance(0)
                        && layer.layer().getParent() != null, "Delete removed the wrong target");
            } finally {
                current.set(app, original);
            }
            return null;
        }).get(30, TimeUnit.SECONDS);
        var undo = Lookup.getDefault().lookup(SceneUndoRedoManager.class);
        SwingUtilities.invokeAndWait(undo::undo);
        app.enqueue(() -> {
            check(layer.layer().hasInstance(0), "Delete undo lost the selected slot");
            return null;
        }).get(30, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(undo::discardAllEdits);
        file.setModified(false);
        System.out.println("FAST_INSTANCE_DELETE_UNDO_PASS");
    }

    private static void pressG(SceneComposerToolController tools) {
        tools.doKeyPressed(new KeyInputEvent(KeyInput.KEY_G, 'g', true, false));
        tools.doKeyPressed(new KeyInputEvent(KeyInput.KEY_G, 'g', false, false));
    }

    private static void verifyHighlight(SceneApplication app, SceneComposerToolController tools, boolean visible) {
        tools.render(app.getRenderManager());
        check(app.isEditorHelpersVisible() == visible, "Unexpected helper state");
        int count = 0;
        for (var processor : app.getEditorToolsView().getProcessors()) {
            if (processor instanceof SelectionHighlight) {
                count++;
            }
        }
        check(count == (visible ? 1 : 0), "Unexpected selection processor count " + count);
    }

    public static void verify(AssetManager assets, SceneComposerToolController tools, Camera camera, Node scene,
            Spatial previous) {
        var layer = new FastInstancedNode("grass3", new Box(.25f, .25f, .25f),
                new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md"));
        layer.setLocalTranslation(1, 0, 0);
        layer.setLocalScale(2);
        int first = layer.addInstance(new Transform(new Vector3f(-.5f, 0, -1)));
        int second = layer.addInstance(new Transform(new Vector3f(-.5f, 0, 1)));
        scene.attachChild(layer);
        scene.updateGeometricState();
        var properties = new FastInstanceProperties(layer, false, () -> {});
        Sheet sheet = Sheet.createDefault();
        properties.install(sheet);
        var fields = sheet.get("FastInstancedNode");
        camera.setLocation(new Vector3f(0, 0, 10));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        var center = new Vector2f(camera.getWidth() / 2f, camera.getHeight() / 2f);
        tools.setSelectedSpatials(List.of(layer));
        tools.setFastProperties(properties);
        tools.doUpdateSelection(layer);
        check(!tools.pickFastInstance(camera, center, 4), "Picked through a foreground object");
        layer.setDistanceCull(4);
        check(!tools.pickFastInstance(camera, center, 20), "Picked a distance-culled slot");
        layer.setDistanceCull(32);
        check(tools.pickFastInstance(camera, center, 20), "Missed the front instance");
        check(properties.id() == second && fields.get("fastPosition").canWrite(), "Wrong property selection");
        check(tools.getTransformTarget().getWorldTranslation().distance(new Vector3f(0, 0, 2)) < .001f,
                "The gizmo pivot ignored the layer transform");
        Transform unchanged = layer.getInstanceTransform(first, null);
        var position = new Vector3f(17, 0, 1);
        var rotation = new Quaternion().fromAngles(.2f, .3f, -.4f);
        var scale = new Vector3f(1, 2, 3);
        tools.updateSelectedTranslation(position, Vector3f.UNIT_X);
        tools.updateSelectedRotation(rotation, Vector3f.UNIT_Y);
        tools.updateSelectedScale(scale, Vector3f.UNIT_Z);
        tools.update(0);
        var edited = layer.getInstanceTransform(second, null);
        check(edited.getTranslation().equals(position) && edited.getScale().equals(scale)
                && Math.abs(edited.getRotation().dot(rotation)) > .9999f, "Slot transform did not follow W/E/R");
        check(unchanged.equals(layer.getInstanceTransform(first, null)) && layer.getQuantity() == 1
                && layer.getLocalTranslation().equals(Vector3f.UNIT_X), "Changed the owning layer or a neighbor");
        check(layer.getCellCount() == 2, "Cross-cell move");
        tools.doKeyPressed(new KeyInputEvent(KeyInput.KEY_ESCAPE, (char) 0, true, false));
        check(tools.getTransformTarget() == layer && !fields.get("fastPosition").canWrite(), "Escape");
        properties.select(first);
        tools.update(0);
        layer.removeInstance(first);
        tools.update(0);
        check(!tools.hasFastTarget() && tools.deleteInstances() && layer.getParent() == scene, "Unsafe Delete");
        tools.setFastProperties(null);
        tools.setSelectedSpatials(List.of(previous));
        tools.doUpdateSelection(previous);
        layer.removeFromParent();
        scene.updateGeometricState();
        System.out.println("FAST_INSTANCE_VIEWPORT_AWT_PASS");
    }

    private static void check(boolean passed, String message) {
        if (!passed) {
            throw new AssertionError(message);
        }
    }
}
