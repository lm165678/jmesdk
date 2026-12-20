package com.jme3.gde.core.scene;

import com.jme3.app.AppTask;
import com.jme3.app.LegacyApplication;
import com.jme3.app.state.AppStateManager;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.bullet.BulletAppState;
import com.jme3.bullet.collision.shapes.BoxCollisionShape;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.scene.instances.InstanceOptions;
import com.jme3.gde.core.scene.instances.InstanceSceneEdit.Mode;
import com.jme3.material.Material;
import com.jme3.math.Quaternion;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
import com.jme3.system.NativeLibraryLoader;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Isolated scene-thread fixture. No SDK window or renderer is started. */
public final class InstanceBatchPhysicsSmoke {
    private final Node root = new Node("Root");
    private final EditorCollisionSync sync = new EditorCollisionSync(root);
    private final SceneRequest request = new SceneRequest(this, null);
    private final SceneApplication app;
    private final ConcurrentLinkedQueue<AppTask<?>> tasks = new ConcurrentLinkedQueue<>();
    private final Geometry a = new Geometry("Left", new Box(.5f, .5f, .5f));
    private final Geometry b = new Geometry("Right", a.getMesh());
    private final RigidBodyControl body;
    private final RigidBodyControl other;
    private final List<Spatial> selected = List.of(a, b);

    public static void main(String[] args) throws Exception {
        NativeLibraryLoader.loadNativeLibrary("bulletjme", true);
        Material material = new Material(new DesktopAssetManager(true), "Common/MatDefs/Light/PBRLighting.j3md");
        for (Mode mode : List.of(Mode.INSTANCE, Mode.CLUSTERED)) {
            new InstanceBatchPhysicsSmoke(material, 0f).verifyGroupTransforms(mode, false);
            new InstanceBatchPhysicsSmoke(material, 1f).verifyGroupTransforms(mode, false);
            new InstanceBatchPhysicsSmoke(material, 0f).verifyGroupTransforms(mode, true);
        }
        for (boolean pause : new boolean[]{false, true}) {
            for (Mode mode : Mode.values()) {
                var test = new InstanceBatchPhysicsSmoke(material, mode == Mode.MERGE ? 0f : 1f);
                test.verify(mode, pause);
            }
        }
        System.out.println("INSTANCE_BATCH_PHYSICS_PASS");
    }

    private InstanceBatchPhysicsSmoke(Material material, float mass) throws Exception {
        // SceneApplication's constructor starts graphics. Supply only the services used by Play and Reset.
        var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        app = (SceneApplication) ((sun.misc.Unsafe) field.get(null)).allocateInstance(SceneApplication.class);
        set(SceneApplication.class, "thread", Thread.currentThread());
        set(SceneApplication.class, "rootNode", root);
        set(SceneApplication.class, "editorCollisionSync", sync);
        set(SceneApplication.class, "currentSceneRequest", request);
        set(SceneApplication.class, "vtPreview", new VirtualTexturePreview());
        set(LegacyApplication.class, "stateManager", new AppStateManager(app));
        set(LegacyApplication.class, "taskQueue", tasks);
        a.setMaterial(material);
        b.setMaterial(material);
        a.setLocalTranslation(0, 5, 0);
        b.setLocalTranslation(4, 5, 0);
        root.attachChild(a);
        root.attachChild(b);
        body = new RigidBodyControl(new BoxCollisionShape(.5f), mass);
        other = new RigidBodyControl(new BoxCollisionShape(.4f), mass * 2);
        a.addControl(body);
        b.addControl(other);
        root.updateGeometricState();
    }

    private void set(Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(app, value);
    }

    private void play(boolean enabled) throws Exception {
        app.setPhysicsEnabled(enabled);
        while (!tasks.isEmpty()) {
            AppTask<?> task = tasks.remove();
            task.invoke();
            task.get();
        }
    }

    private void verifyGroupTransforms(Mode mode, boolean preview) throws Exception {
        a.setLocalScale(.5f);
        b.setLocalScale(1.5f);
        root.updateGeometricState();
        var batch = app.prepareSceneBatch(request, selected, new InstanceOptions(mode, 16, true), ignored -> { });
        batch.sceneRedo();
        if (preview) {
            play(true);
        }
        Spatial group = root.getChild(0);
        Transform initial = group.getLocalTransform().clone();
        Transform left = a.getLocalTransform().clone();
        Transform right = b.getLocalTransform().clone();
        for (int frame = 0; frame <= 120; frame++) {
            // The composer applies the drag after the pre-physics flush.
            app.flushEditorCollision();
            if (frame == 120) {
                group.setLocalTransform(initial);
            } else {
                group.setLocalTranslation(frame * .125f, 1, -2);
                if (frame >= 30) {
                    group.setLocalRotation(new Quaternion().fromAngles(.1f, frame * .03f, .2f));
                    group.setLocalScale(1 + frame * .01f, 1, .85f);
                }
            }
            app.updateSceneControls(() -> root.updateLogicalState(1f / 60));
            root.updateGeometricState();
            checkInstance(group, a, body, left);
            checkInstance(group, b, other, right);
        }
        batch.sceneUndo();
        check(root.getChildren().equals(selected), "undo changed original selection");
    }

    private static void checkInstance(Spatial group, Geometry child, RigidBodyControl control, Transform local) {
        check(child.getLocalTransform().equals(local), "instance drifted relative to group pivot");
        check(child.getWorldScale().equals(group.getWorldScale().mult(local.getScale())), "instance scale lost");
        check(child.getWorldTranslation().distanceSquared(control.getPhysicsLocation(null)) < 1e-8f,
                "collision position lagged behind drag");
        check(Math.abs(child.getWorldRotation().dot(control.getPhysicsRotation(null))) > .9999f,
                "collision rotation lagged behind drag");
    }

    private void verify(Mode mode, boolean pause) throws Exception {
        Vector3f originalVelocity = new Vector3f(.2f, 0, 0);
        if (body.isDynamic()) {
            body.setLinearVelocity(originalVelocity);
        }
        play(true);
        var state = app.getStateManager().getState(BulletAppState.class);
        var space = state.getPhysicsSpace();
        if (mode == Mode.MERGE) {
            // Even a static object can have been moved with the editor gizmo during preview.
            a.setLocalTranslation(0, 20, 0);
            root.updateGeometricState();
            app.flushEditorCollision();
        } else {
            for (int i = 0; i < 30; i++) {
                app.flushEditorCollision();
                space.distributeEvents();
                sync.updateControls(() -> root.updateLogicalState(1f / 60));
                root.updateGeometricState();
                space.update(1f / 60);
            }
            check(a.getLocalTranslation().y < 4.5f, "did not simulate");
        }
        if (pause) {
            play(false);
        }
        Vector3f position = body.getPhysicsLocation(null);
        Vector3f velocity = body.isDynamic() ? body.getLinearVelocity(null) : null;
        if (body.isDynamic()) {
            reject(Mode.MERGE, "batchMovingBody", "Left");
            // A valid group in another branch must not start a partial merge or reset.
            Node branch = new Node("Static");
            root.attachChild(branch);
            Geometry first = new Geometry("Static A", a.getMesh());
            Geometry second = new Geometry("Static B", a.getMesh());
            first.setMaterial(a.getMaterial());
            second.setMaterial(a.getMaterial());
            branch.attachChild(first);
            branch.attachChild(second);
            root.updateGeometricState();
            try {
                app.prepareSceneBatch(request, List.of(first, second, a, b),
                        new InstanceOptions(Mode.MERGE, 16, true), ignored -> { });
                throw new AssertionError("dynamic group accepted");
            } catch (IllegalArgumentException expected) {
                check(branch.getQuantity() == 2 && a.getParent() == root && body.getPhysicsSpace() == space,
                        "partial merge or reset");
            }
            branch.removeFromParent();
        }
        if (mode != Mode.MERGE) {
            b.setMesh(new Box(.25f, .25f, .25f));
            reject(mode, "batchMesh", "Left", "Right");
            b.setMesh(a.getMesh());
        } else {
            a.setUserData("tag", 42);
            reject(mode, "batchMetadata", "Left");
            a.setUserData("tag", null);
        }
        b.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Cast);
        reject(mode, "batchShadow", "Left", "Right");
        b.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Inherit);
        b.setMaterial(a.getMaterial().clone());
        b.getMaterial().setFloat("Metallic", .25f);
        reject(mode, "batchMaterial", "Left", "Right");
        b.setMaterial(a.getMaterial());
        check(state.isEnabled() != pause && body.getPhysicsSpace() == space
                && position.equals(body.getPhysicsLocation(null)), "rejected batch changed preview");
        check(velocity == null || velocity.equals(body.getLinearVelocity(null)), "rejected batch changed velocity");

        var options = new InstanceOptions(mode, 16, true);
        var batch = app.prepareSceneBatch(request, selected, options, ignored -> { });
        check(batch.results().isEmpty(), "batch built before reset");
        check(body.getPhysicsSpace() == space && position.equals(body.getPhysicsLocation(null)), "preflight reset");
        batch.sceneRedo();
        check(!state.isEnabled() && app.getStateManager().getState(BulletAppState.class) == null,
                "preview still active");
        check(root.getQuantity() == 1 && body.getPhysicsSpace() == null && other.getPhysicsSpace() == null,
                "preview bodies still registered");
        check(body.getPhysicsLocation(null).y == 5f && a.getLocalTranslation().y == 5f, "temporary position");
        if (mode == Mode.MERGE) {
            Node merged = (Node) root.getChild(0);
            check(merged.getChild(0).getWorldBound().getCenter().y == 5f, "temporary mesh pose");
            check(merged.getChild("Left").getLocalTranslation().y == 5f
                    && merged.getChild("Left").getControl(RigidBodyControl.class) == body, "collision pose");
        } else {
            check(body.getLinearVelocity(null).equals(originalVelocity), "temporary velocity");
            check(a.getControl(RigidBodyControl.class) == body && b.getControl(RigidBodyControl.class) == other,
                    "individual controls lost");
        }
        play(true);
        batch.sceneUndo();
        check(body.getPhysicsSpace() == null && root.getChildren().equals(selected), "undo during play");
        play(true);
        play(false);
        batch.sceneRedo();
        check(body.getPhysicsSpace() == null && root.getQuantity() == 1, "redo during pause");
        batch.sceneUndo();
        check(a.getControl(RigidBodyControl.class) == body && b.getControl(RigidBodyControl.class) == other,
                "undo lost collisions");
        body.setKinematic(true);
        reject(Mode.MERGE, "batchKinematic", "Left");
        if (mode != Mode.MERGE) {
            var instance = app.prepareSceneBatch(request, List.of(root), options, ignored -> { });
            instance.sceneRedo();
            check(body.isKinematic() && a.getControl(RigidBodyControl.class) == body, "kinematic instance");
            instance.sceneUndo();
        }
        app.getStateManager().cleanup();
        System.out.println(mode + " paused=" + pause + " passed");
    }

    private void reject(Mode mode, String key, String... names) {
        try {
            app.prepareSceneBatch(request, selected, new InstanceOptions(mode, 16, true), ignored -> { });
            throw new AssertionError("Expected " + key);
        } catch (IllegalArgumentException failure) {
            String expected = java.text.MessageFormat.format(WorldEditorMessages.text(key), (Object[]) names);
            check(expected.equals(failure.getMessage()), failure.getMessage());
        }
    }

    private static void check(boolean success, String message) {
        if (!success) {
            throw new AssertionError(message);
        }
    }
}
