package com.jme3.gde.scenecomposer;

import com.jme3.bullet.collision.shapes.CapsuleCollisionShape;
import com.jme3.bullet.collision.shapes.MultiSphere;
import com.jme3.bullet.control.CharacterControl;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.system.NativeLibraryLoader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** Exercises the collision inspector's capsule edit with Minie, outside the SDK. */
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
        var dimensions = ModelPhysicsPanel.capsule(old);
        require(near(dimensions.height(), 1f) && near(dimensions.radius(), .3f));
        Vector3f foot = new Vector3f(.7f, .3f, -.5f);
        require(dimensions.foot().distance(foot) < .00001f);
        var shape = ModelPhysicsPanel.rebuildCapsule(old, .19f, 1.6f);
        CharacterControl control = new CharacterControl(shape, .05f);
        control.setEnabled(false);
        Node actor = new Node("Actor");
        actor.addControl(control);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new BinaryExporter().save(actor, bytes);
        Node restored = (Node) new BinaryImporter().load(new ByteArrayInputStream(bytes.toByteArray()));
        CharacterControl loaded = restored.getControl(CharacterControl.class);
        require(!loaded.isEnabled());
        var rebuilt = loaded.getCharacter().getCollisionShape();
        var capsule = ModelPhysicsPanel.capsule(rebuilt);
        require(capsule.foot().distance(foot) < .00001f);
        require(near(capsule.radius(), .19f) && near(capsule.height(), 1.6f));
        require(rebuilt.getScale(null).equals(old.getScale(null)) && near(rebuilt.getMargin(), old.getMargin()));
        CapsuleCollisionShape centered = new CapsuleCollisionShape(.25f, 1.1f, 2);
        centered.setScale(2f);
        var legacy = ModelPhysicsPanel.rebuildCapsule(centered, .2f, .9f);
        require(legacy instanceof CapsuleCollisionShape c && c.getAxis() == 2);
        require(legacy.getScale(null).equals(centered.getScale(null)));
        reject(new MultiSphere(new Vector3f[]{low, high}, .2f, .3f));
        reject(new MultiSphere(new Vector3f[]{low, high.add(.1f, 0, 0)}, .2f, .2f));
        reject(new MultiSphere(.4f));
        System.out.println("CHARACTER_CAPSULE_PANEL_OFFSET_ROUNDTRIP_PASS");
    }

    private static void reject(MultiSphere custom) {
        require(ModelPhysicsPanel.capsule(custom) == null);
        try {
            ModelPhysicsPanel.rebuildCapsule(custom, .5f, 1f);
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
