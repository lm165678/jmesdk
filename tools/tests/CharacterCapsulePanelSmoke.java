package com.jme3.gde.scenecomposer;

import com.jme3.bullet.PhysicsSpace;
import com.jme3.bullet.collision.shapes.BoxCollisionShape;
import com.jme3.bullet.collision.shapes.CapsuleCollisionShape;
import com.jme3.bullet.collision.shapes.MultiSphere;
import com.jme3.bullet.control.CharacterControl;
import com.jme3.bullet.objects.PhysicsRigidBody;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.scene.CharacterCapsule;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.system.NativeLibraryLoader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** Exercises both character capsule editors using the SDK's patched Minie outside the SDK. */
public final class CharacterCapsulePanelSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            NativeLibraryLoader.loadNativeLibrary("bulletjme", true);
        } else {
            System.load(args[0]);
        }
        Vector3f low = new Vector3f(.7f, .6f, -.5f);
        Vector3f high = low.add(0f, 1f, 0f);
        MultiSphere old = new MultiSphere(new Vector3f[]{high, low}, .3f, .3f);
        old.setScale(new Vector3f(.7f, 1.4f, .8f));
        old.setMargin(.01f);
        var dimensions = CharacterCapsule.inspect(old);
        require(near(dimensions.height(), 1f) && near(dimensions.radius(), .3f));
        Vector3f foot = new Vector3f(.7f, .3f, -.5f);
        require(dimensions.foot().distance(foot) < .00001f);
        var shape = CharacterCapsule.rebuild(old, .19f, 1.6f, dimensions.foot().y);
        require(CharacterCapsule.inspect(shape).foot().distance(foot) < .00001f);
        CharacterControl control = new CharacterControl(shape, .05f);
        control.setEnabled(false);
        control.setSimulationEnabled(false);
        Node actor = new Node("Actor");
        actor.addControl(control);
        var adapter = new CharacterCapsule(control);
        require(CharacterCapsule.supportsOffset(control));
        adapter.setBottomOffsetY(-.04f);
        foot.y = -.04f;
        try {
            adapter.setBottomOffsetY(Float.NaN);
            throw new AssertionError("Accepted a non-finite offset");
        } catch (IllegalArgumentException expected) {
            require(near(adapter.getBottomOffsetY(), foot.y));
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new BinaryExporter().save(actor, bytes);
        Node restored = (Node) new BinaryImporter().load(new ByteArrayInputStream(bytes.toByteArray()));
        CharacterControl loaded = restored.getControl(CharacterControl.class);
        require(!loaded.isEnabled() && !loaded.isSimulationEnabled());
        var rebuilt = loaded.getCharacter().getCollisionShape();
        var capsule = CharacterCapsule.inspect(rebuilt);
        require(capsule.foot().distance(foot) < .00001f);
        require(near(capsule.radius(), .19f) && near(capsule.height(), 1.6f));
        require(rebuilt.getScale(null).equals(old.getScale(null)) && near(rebuilt.getMargin(), old.getMargin()));
        CapsuleCollisionShape centered = new CapsuleCollisionShape(.25f, 1.1f, 2);
        centered.setScale(2f);
        var legacy = CharacterCapsule.rebuild(centered, .2f, .9f, -.25f);
        require(legacy instanceof CapsuleCollisionShape c && c.getAxis() == 2);
        require(legacy.getScale(null).equals(centered.getScale(null)));
        require(!CharacterCapsule.supportsOffset(new CharacterControl(legacy, .05f)));
        reject(new MultiSphere(new Vector3f[]{low, high}, .2f, .3f));
        reject(new MultiSphere(new Vector3f[]{low, high.add(.1f, 0, 0)}, .2f, .2f));
        reject(new MultiSphere(.4f));
        verifyCollisionOnly();
        verifyGround();
        System.out.println("CHARACTER_CAPSULE_PANEL_OFFSET_ROUNDTRIP_PASS");
    }

    private static void verifyCollisionOnly() {
        PhysicsSpace space = new PhysicsSpace(PhysicsSpace.BroadphaseType.DBVT);
        var shape = CharacterCapsule.rebuild(null, .25f, 1f, 0f);
        CharacterControl control = new CharacterControl(shape, .05f);
        control.setSimulationEnabled(false);
        control.setEnabled(true);
        Node actor = new Node("Actor");
        actor.setLocalTranslation(2f, 1f, 3f);
        actor.addControl(control);
        actor.updateGeometricState();
        var editor = new CharacterCapsule(control);
        try {
            control.setPhysicsSpace(space);
            for (float bottom : new float[]{-.1f, .1f, 0f}) {
                editor.setBottomOffsetY(bottom);
                actor.updateLogicalState(1f / 60f);
                space.update(1f / 60f);
                require(!control.isSimulationEnabled() && control.isEnabled());
                require(control.getPhysicsSpace() == space && !control.getCharacter().isInWorld());
                require(actor.getLocalTranslation().equals(new Vector3f(2f, 1f, 3f)));
                var hits = space.rayTest(new Vector3f(2f, 0f, 3f), new Vector3f(2f, 2f, 3f));
                require(hits.size() == 1 && hits.get(0).getCollisionObject().getUserObject() == actor);
                require(Math.abs(hits.get(0).getHitFraction() * 2f - (1f + bottom)) < .005f);
            }
        } finally {
            control.setPhysicsSpace(null);
            space.destroy();
        }
    }

    /** Detects a native controller still sweeping against the original, centered capsule. */
    private static void verifyGround() {
        PhysicsSpace space = new PhysicsSpace(PhysicsSpace.BroadphaseType.DBVT);
        var floor = new PhysicsRigidBody(new BoxCollisionShape(new Vector3f(8, .25f, 8)), 0);
        floor.setPhysicsLocation(new Vector3f(0, -.25f, 0));
        CharacterControl control = new CharacterControl(new CapsuleCollisionShape(.3f, 1f), .05f);
        Node actor = new Node("Actor");
        actor.addControl(control);
        control.setSimulationEnabled(true);
        control.setEnabled(true);
        var editor = new CharacterCapsule(control);
        var body = control.getCharacter();
        body.setMaxPenetrationDepth(.003f);
        body.setJumpSpeed(3.5f);
        body.setFallSpeed(25f);
        body.setMaxSlope(.52f);
        body.setCollisionGroup(4);
        require(near(editor.getBottomOffsetY(), -.8f));
        try {
            space.add(floor);
            control.setPhysicsSpace(space);
            for (float bottom : new float[]{0f, .1f, -.05f, 0f}) {
                control.setPhysicsLocation(new Vector3f(2f, 1.5f, 3f));
                editor.setBottomOffsetY(bottom);
                require(body == control.getCharacter() && control.getPhysicsSpace() == space && body.isInWorld());
                require(near(body.getJumpSpeed(), 3.5f) && near(body.getFallSpeed(), 25f));
                require(near(body.getMaxSlope(), .52f) && near(body.getMaxPenetrationDepth(), .003f));
                require(body.getCollisionGroup() == 4 && near(body.getStepHeight(), .05f));
                for (int i = 0; i < 180; i++) {
                    space.update(1f / 60f);
                    actor.updateLogicalState(1f / 60f);
                    actor.updateGeometricState();
                }
                Vector3f location = actor.getWorldTranslation();
                System.out.println("bottom=" + bottom + " actor=" + location + " onGround=" + control.onGround());
                require(control.onGround() && Math.abs(location.y + bottom) < .03f);
                require(Math.abs(location.x - 2) < .01f && Math.abs(location.z - 3) < .01f);
            }
        } finally {
            control.setPhysicsSpace(null);
            space.remove(floor);
            space.destroy();
        }
    }

    private static void reject(MultiSphere custom) {
        require(CharacterCapsule.inspect(custom) == null);
        try {
            CharacterCapsule.rebuild(custom, .5f, 1f, 0f);
            throw new AssertionError("Custom shape was silently replaced");
        } catch (IllegalArgumentException expected) {
            // The inspector must refuse this edit before changing the controller.
        }
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < .00001f;
    }

    private static void require(boolean value) {
        if (!value) {
            throw new AssertionError();
        }
    }
}
