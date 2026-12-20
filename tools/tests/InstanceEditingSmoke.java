package com.jme3.gde.scenecomposer.tools;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.bullet.PhysicsSpace;
import com.jme3.bullet.collision.shapes.BoxCollisionShape;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.assets.ModelConversionOptions;
import com.jme3.gde.core.scene.instances.InstanceBatch;
import com.jme3.gde.core.scene.instances.InstanceItems;
import com.jme3.gde.core.scene.instances.InstanceOptions;
import com.jme3.gde.core.scene.instances.InstanceSceneEdit.Mode;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.FastMath;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.ClusteredInstancedNode;
import com.jme3.scene.instancing.InstancedNode;
import com.jme3.scene.shape.Box;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

/** Run with the engine and targeted SDK classes. Add -Dinstance.physics=true with native Bullet. */
public final class InstanceEditingSmoke {
    private static final DesktopAssetManager ASSETS = new DesktopAssetManager(true);
    private static final Runnable CHANGED = () -> { };

    public static void main(String[] args) throws Exception {
        check(ModelConversionOptions.defaults().instancing() == null, "import opt-in");
        if (Boolean.getBoolean("instance.physics")) {
            com.jme3.system.NativeLibraryLoader.loadNativeLibrary("bulletjme", true);
        }
        for (Mode mode : List.of(Mode.INSTANCE, Mode.CLUSTERED)) {
            verify(mode);
            if (Boolean.getBoolean("instance.physics")) {
                verifyRigidBodies(mode);
            }
        }
        transforms();
        System.out.println("INSTANCE_EDITING_PASS groups, undo, import, add, remove, TRS, mixed types, tree, J3O");
    }

    static Geometry box(String name, ColorRGBA color) {
        Geometry box = new Geometry(name, new Box(1, 1, 1));
        Material material = new Material(ASSETS, "Common/MatDefs/Misc/Unshaded.j3md");
        material.setColor("Color", color);
        box.setMaterial(material);
        return box;
    }

    private static void verifyRigidBodies(Mode mode) throws Exception {
        Node scene = new Node("Scene");
        var a = box("a", ColorRGBA.Blue);
        var b = box("b", ColorRGBA.Blue);
        var c = box("c", ColorRGBA.Blue);
        a.setUserData("id", 10);
        b.setUserData("id", 20);
        var originals = List.<Spatial>of(a, b, c);
        originals.forEach(scene::attachChild);
        b.setLocalTranslation(4, 0, 0);
        c.setLocalTranslation(8, 0, 0);
        scene.updateGeometricState();
        var first = new RigidBodyControl(new BoxCollisionShape(1f), 5f);
        var second = new RigidBodyControl(new BoxCollisionShape(.8f), 2f);
        a.addControl(first);
        b.addControl(second);
        try {
            InstanceBatch.prepare(originals, new InstanceOptions(Mode.MERGE, 8, true), selected -> { });
            throw new AssertionError("merge would drop the bodies");
        } catch (IllegalArgumentException expected) {
            check(scene.getChildren().equals(originals), "merge rejection changed scene");
        }
        var batch = InstanceBatch.prepare(originals, new InstanceOptions(mode, 8, true), selected -> { });
        batch.sceneRedo();
        var group = (InstancedNode) scene.getChild(0);
        check(group.getInstanceBatch(a).getNumInstances() == 3, "mixed rigid body group");
        check(a.getControl(0) == first && b.getControl(0) == second, "independent controls");
        var bytes = new ByteArrayOutputStream();
        BinaryExporter.getInstance().save(scene, bytes);
        var reader = BinaryImporter.getInstance();
        reader.setAssetManager(ASSETS);
        var loaded = (Node) reader.load(new ByteArrayInputStream(bytes.toByteArray()));
        check(loaded.getChild("a").getControl(RigidBodyControl.class).getMass() == 5f
                && loaded.getChild("b").getControl(RigidBodyControl.class).getMass() == 2f
                && loaded.getChild("c").getControl(RigidBodyControl.class) == null, "body persistence");
        check(loaded.getChild("a").<Integer>getUserData("id") == 10
                && loaded.getChild("b").<Integer>getUserData("id") == 20
                && loaded.getChild("c").getUserData("id") == null, "per-instance user data");
        loaded.updateGeometricState();
        var space = new PhysicsSpace(PhysicsSpace.BroadphaseType.DBVT);
        try {
            space.addAll(loaded);
            loaded.getChild("a").getControl(RigidBodyControl.class).setLinearVelocity(new Vector3f(-2, 0, 0));
            for (int tick = 0; tick < 30; tick++) {
                space.update(1f / 60f);
                loaded.updateLogicalState(1f / 60f);
                loaded.updateGeometricState();
            }
            check(loaded.getChild("a").getWorldTranslation().x < -.5f
                    && Math.abs(loaded.getChild("b").getWorldTranslation().x - 4f) < .01f, "independent motion");
        } finally {
            space.removeAll(loaded);
            space.destroy();
        }
        batch.sceneUndo();
        check(scene.getChildren().equals(originals) && a.getControl(0) == first && b.getControl(0) == second,
                "rigid body undo");
    }

    private static void verify(Mode mode) throws Exception {
        Node scene = new Node("Scene");
        Geometry a = box("a", ColorRGBA.Blue);
        Geometry b = box("b", ColorRGBA.Blue);
        Geometry c = box("c", ColorRGBA.Red);
        Geometry d = box("d", ColorRGBA.Red);
        Geometry e = box("unmatched", ColorRGBA.Red);
        e.setMesh(new Box(1.1f, 1f, 1f));
        var before = List.<Spatial>of(a, c, e, b, d);
        before.forEach(scene::attachChild);
        scene.updateGeometricState();
        var original = b.getMesh();
        var material = b.getMaterial();
        var key = new com.jme3.asset.MaterialKey("Materials/Source.j3m");
        a.getMaterial().setKey(key);
        material.setKey(key);
        var options = new InstanceOptions(mode, 7, false);
        var batch = InstanceBatch.prepare(List.of(d, b, c, a, e), options, selected -> { });
        batch.sceneRedo();
        check(a.getMaterial().getKey() == null && material.getKey() == key, "embedded instance material");
        check(scene.getQuantity() == 3 && e.getParent() == scene, "unmatched mesh");
        check(InstanceItems.compatible(List.of(a, b)) && !InstanceItems.compatible(List.of(a, c))
                && !InstanceItems.compatible(List.of(a, e)), "mixed selection");
        batch.sceneUndo();
        check(before.equals(scene.getChildren()) && b.getMesh() == original && b.getMaterial() == material,
                "restore interleaved sibling order and mesh references");
        batch.sceneRedo();
        batch.sceneUndo();
        check(InstanceBatch.convert(scene, options) == 2, "convert repeated separate meshes");
        var owner = (InstancedNode) a.getParent();
        check(owner.getInstanceBatch(b).getNumInstances() == 2, "batch membership");
        List<Spatial> pair = List.of(a, b);
        var copies = new java.util.ArrayList<Spatial>();
        var gesture = new GroupMoveGesture(pair, true, selected -> {
            copies.clear();
            copies.addAll(selected);
        }, selected -> { });
        gesture.move(Vector3f.ZERO);
        check(copies.isEmpty() && InstanceItems.children(owner).size() == 2, "no copy on click");
        gesture.move(Vector3f.UNIT_X);
        gesture.move(Vector3f.UNIT_Y);
        check(copies.size() == 2 && !copies.contains(a) && !copies.contains(b)
                && copies.stream().allMatch(copy -> copy.getParent() == owner
                        && copy.getLocalTranslation().equals(Vector3f.UNIT_Y))
                && owner.getInstanceBatch(a).getNumInstances() == 4, "one clone per selected instance");
        var drag = gesture.finish();
        drag.sceneUndo();
        check(copies.equals(pair) && InstanceItems.children(owner).equals(pair), "undo duplicate drag");
        drag.sceneRedo();
        check(owner.getInstanceBatch(a).getNumInstances() == 4, "redo duplicate drag");
        drag.sceneUndo();
        var cancel = new GroupMoveGesture(pair, true, selected -> { }, selected -> { });
        cancel.move(Vector3f.UNIT_Z);
        cancel.cancel();
        check(InstanceItems.children(owner).equals(pair) && owner.getInstanceBatch(a).getNumInstances() == 2,
                "cancel duplicate drag");
        var add = InstanceItems.add(owner, b, CHANGED);
        add.sceneRedo();
        Geometry copy = (Geometry) InstanceItems.children(owner).get(2);
        check(owner.getInstanceBatch(copy) == owner.getInstanceBatch(b), "clone kept original packet");
        add.sceneUndo();
        add.sceneRedo();
        var local = copy.getLocalTransform().clone();
        local.setTranslation(2, 3, 4);
        local.setRotation(new Quaternion().fromAngles(.4f, 1f, .2f));
        local.setScale(2, 3, 4);
        var edit = InstanceItems.transform(owner, copy, local, CHANGED);
        edit.sceneRedo();
        edit.sceneUndo();
        check(copy.getLocalTranslation().equals(Vector3f.ZERO), "TRS undo");
        edit.sceneRedo();
        var delete = InstanceItems.remove(owner, List.of(copy, a), CHANGED);
        delete.sceneRedo();
        check(InstanceItems.children(owner).equals(List.of(b))
                && owner.getInstanceBatch(b).getNumInstances() == 1, "delete selection");
        delete.sceneUndo();
        check(InstanceItems.children(owner).equals(List.of(a, b, copy)), "restore authored indices");
        var removeAll = InstanceItems.remove(owner, List.of(a, b, copy), CHANGED);
        removeAll.sceneRedo();
        check(owner.getQuantity() == 0, "last draw packet");
        var recreate = InstanceItems.add(owner, null, CHANGED);
        recreate.sceneRedo();
        check(InstanceItems.children(owner).size() == 1, "empty template");
        recreate.sceneUndo();
        removeAll.sceneUndo();
        if (owner instanceof ClusteredInstancedNode hism) {
            var rebuild = InstanceItems.configure(hism, new InstanceOptions(mode, 16, true), CHANGED);
            rebuild.sceneRedo();
            check(hism.getLeafCapacity() == 16 && hism.isCpuClusterCullingEnabled(), "tree options");
            rebuild.sceneUndo();
        }
        var bytes = new ByteArrayOutputStream();
        BinaryExporter.getInstance().save(scene, bytes);
        var reader = BinaryImporter.getInstance();
        reader.setAssetManager(ASSETS);
        Node restored = (Node) reader.load(new ByteArrayInputStream(bytes.toByteArray()));
        InstancedNode loaded = (InstancedNode) restored.getChild(0);
        Geometry saved = (Geometry) InstanceItems.children(loaded).get(2);
        check(saved.getLocalTransform().equals(local) && loaded.getInstanceBatch(saved).getNumInstances() == 3,
                "persistent transforms and batches");
        if (mode == Mode.CLUSTERED) {
            var hism = (ClusteredInstancedNode) loaded;
            check(hism.getLeafCapacity() == 7 && !hism.isCpuClusterCullingEnabled(), "HISM persistence");
        }
        Node gltf = new Node("Model");
        for (int i = 0; i < 2; i++) {
            Node wrapper = new Node("Part" + i);
            wrapper.attachChild(box("primitive", ColorRGBA.Blue));
            gltf.attachChild(wrapper);
        }
        check(InstanceBatch.convert(gltf, options) == 1, "import model wrappers");
        InstancedNode group = (InstancedNode) gltf.getChild(0);
        var first = (Node) InstanceItems.children(group).get(0);
        check(InstanceItems.item(first.getChild(0)) == first, "pick authored subtree");
        var clone = InstanceItems.add(group, first, CHANGED);
        clone.sceneRedo();
        clone.sceneUndo();
        check(group.getInstanceBatch((Geometry) first.getChild(0)).getNumInstances() == 2, "subtree undo");
    }

    private static void transforms() {
        Node scene = new Node("root");
        Node pivot = new Node("pivot");
        Node child = new Node("child");
        pivot.attachChild(child);
        scene.attachChild(pivot);
        Node other = new Node("parent");
        other.setLocalScale(2, 3, 4);
        other.setLocalRotation(new Quaternion().fromAngles(0, 0, FastMath.HALF_PI));
        scene.attachChild(other);
        Spatial b = box("target", ColorRGBA.Green);
        other.attachChild(b);
        b.setLocalTranslation(1, 0, 0);
        scene.updateGeometricState();
        var roots = GroupTransformGesture.roots(scene, List.of(pivot, child, b));
        check(roots.equals(List.of(pivot, b)), "nested selection");
        var move = new GroupMoveGesture(roots, false, selected -> { }, selected -> { });
        move.move(Vector3f.UNIT_X);
        check(b.getWorldTranslation().distance(new Vector3f(1, 2, 0)) < .0001f
                && child.getWorldTranslation().equals(Vector3f.UNIT_X), "translation under different parents");
        move.move(Vector3f.ZERO);
        check(move.finish() == null && b.getLocalTranslation().equals(Vector3f.UNIT_X), "return to origin");
        var gesture = new GroupTransformGesture(roots, pivot, CHANGED);
        gesture.rotate(new Quaternion().fromAngles(0, 0, FastMath.HALF_PI));
        var rotation = gesture.finish();
        check(b.getWorldTranslation().distance(new Vector3f(-2, 0, 0)) < .0001f, "rotation pivot");
        rotation.sceneUndo();
        check(b.getLocalTranslation().equals(Vector3f.UNIT_X), "rotation undo");
        rotation.sceneRedo();
        rotation.sceneUndo();
        var scale = new GroupTransformGesture(roots, pivot, CHANGED);
        scale.scale(new Vector3f(1, 1, 1), new Vector3f(1, 2, 1));
        check(b.getWorldTranslation().distance(new Vector3f(0, 4, 0)) < .0001f, "scale pivot");
        check(Math.abs(b.getLocalScale().x - 2) < .0001f, "scale axis");
        scale.cancel();
        check(b.getLocalTranslation().equals(Vector3f.UNIT_X), "cancel");
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
