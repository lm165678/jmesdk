package com.jme3.gde.core.assets;

import com.jme3.anim.Armature;
import com.jme3.anim.Joint;
import com.jme3.anim.SkinningControl;
import com.jme3.bullet.PhysicsSpace;
import com.jme3.bullet.collision.shapes.BoxCollisionShape;
import com.jme3.bullet.collision.shapes.MultiSphere;
import com.jme3.bullet.control.CharacterControl;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.bullet.objects.PhysicsRigidBody;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.UserData;
import com.jme3.scene.VertexBuffer;
import com.jme3.scene.shape.Box;
import com.jme3.system.NativeLibraryLoader;
import com.jme3.util.BufferUtils;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** Native regression for skinned conversion, saved transforms and foot-level contact. */
public final class CharacterImportSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            NativeLibraryLoader.loadNativeLibrary("bulletjme", true);
        } else {
            System.load(args[0]);
        }
        for (boolean separate : new boolean[]{true, false}) {
            Node actor = fixture();
            ModelCollisionPreparation.addMissing(actor, ModelConversionOptions.Collision.MESH, separate, true);
            verifyRoot(actor);
            CharacterControl original = actor.getControl(CharacterControl.class);
            ModelCollisionPreparation.addMissing(actor);
            require(original == actor.getControl(CharacterControl.class), "Reimport replaced an authored controller");
            verifyRoot(actor);
            Node restored = reload(actor);
            verifyRoot(restored);
            verifyPlacement(restored);

            Node split = fixture();
            ModelCollisionPreparation.addMissing(split, ModelConversionOptions.Collision.MESH, separate, false);
            split = reload(split);
            require(split.getControl(CharacterControl.class) == null, "Split conversion created a root controller");
            require(count(split) == 2, "Expected one controller per skin, excluding ignored meshes");
            for (String name : new String[]{"Body", "Hat"}) {
                CharacterControl part = split.getChild(name).getControl(CharacterControl.class);
                require(part != null && !part.isEnabled(), "Moving a split skin must remain safe");
            }
        }
        Node authored = fixture();
        RigidBodyControl existing = new RigidBodyControl(new BoxCollisionShape(.1f), 0f);
        authored.getChild("Hat").addControl(existing);
        Geometry platform = new Geometry("Platform", new Box(1, .2f, 1));
        authored.attachChild(platform);
        authored.updateGeometricState();
        ModelCollisionPreparation.addMissing(authored);
        require(count(authored) == 0 && authored.getChild("Hat").getControl(RigidBodyControl.class) == existing,
                "Existing physics was replaced or nested under a new controller");
        require(platform.getControl(RigidBodyControl.class) != null, "Lost an independent static collider");
        Node wrapper = new Node("Wrapper");
        wrapper.attachChild(fixture());
        wrapper.updateGeometricState();
        ModelCollisionPreparation.addMissing(wrapper);
        MultiSphere wrapped = (MultiSphere) wrapper.getControl(CharacterControl.class)
                .getCharacter().getCollisionShape();
        require(Math.abs(wrapped.copyCenter(0, null).y - wrapped.getRadius(0) - 5f) < .001f,
                "Lost child translation when computing the root capsule");
        System.out.println("CHARACTER_IMPORT_ROOT_SPLIT_J3O_GROUND_PASS");
    }

    private static Node fixture() {
        Node actor = new Node("Actor");
        actor.attachChild(skin("Body", 0f, 170f, 140f));
        actor.attachChild(skin("Hat", 165f, 180f, 16f));
        Node ignored = skin("Ignored", -2500f, 2500f, 2500f);
        ignored.setUserData(UserData.JME_PHYSICSIGNORE, true);
        actor.attachChild(ignored);
        actor.setLocalTranslation(3f, 5f, 2f);
        actor.updateGeometricState();
        return actor;
    }

    private static Node skin(String name, float bottom, float top, float span) {
        Mesh mesh = new Mesh();
        mesh.setBuffer(VertexBuffer.Type.Position, 3, new float[]{
            -span, bottom, 0f, span, bottom, 0f, 0f, top, 0f
        });
        mesh.setBuffer(VertexBuffer.Type.Normal, 3, new float[]{0, 0, 1, 0, 0, 1, 0, 0, 1});
        mesh.setBuffer(VertexBuffer.Type.BoneIndex, 4, VertexBuffer.Format.UnsignedByte,
                BufferUtils.createByteBuffer(12));
        mesh.setBuffer(VertexBuffer.Type.BoneWeight, 4, new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0});
        mesh.setMaxNumWeights(1);
        mesh.generateBindPose();
        mesh.updateBound();
        Node skin = new Node(name);
        skin.attachChild(new Geometry("Mesh", mesh));
        Joint root = new Joint("Root");
        Armature armature = new Armature(new Joint[]{root});
        armature.saveBindPose();
        root.setLocalScale(new Vector3f(.01f, .01f, .01f));
        armature.saveInitialPose();
        armature.update();
        skin.addControl(new SkinningControl(armature));
        return skin;
    }

    private static int count(Node actor) {
        int[] total = {0};
        actor.depthFirstTraversal(s -> {
            for (int i = 0; i < s.getNumControls(); i++) {
                if (s.getControl(i) instanceof CharacterControl) {
                    total[0]++;
                }
            }
        });
        return total[0];
    }

    private static void verifyRoot(Node actor) {
        CharacterControl character = actor.getControl(CharacterControl.class);
        require(count(actor) == 1 && character != null && !character.isEnabled(), "Expected a disabled root control");
        require(!character.isSimulationEnabled(), "Expected collision-only mode on import");
        require(actor.getChild("Body").getLocalCullHint() == Spatial.CullHint.Inherit, "Preview flags leaked");
        MultiSphere shape = (MultiSphere) character.getCharacter().getCollisionShape();
        float radius = shape.getRadius(0);
        require(shape.countSpheres() == 2 && radius > .2f && radius < .4f, "T-pose arms inflated the capsule");
        require(Math.abs(shape.copyCenter(0, null).y - radius) < .001f, "Feet should be at local zero");
        require(Math.abs(shape.copyCenter(1, null).y + radius - 1.8f) < .001f, "Incorrect posed height");
    }

    private static void verifyPlacement(Node actor) {
        actor.setLocalTranslation(1, 2, 3);
        actor.updateLogicalState(.016f);
        actor.updateGeometricState();
        require(actor.getWorldTranslation().equals(new Vector3f(1, 2, 3)), "Controller pinned actor before Play");
        PhysicsSpace space = new PhysicsSpace(PhysicsSpace.BroadphaseType.DBVT);
        var floor = new PhysicsRigidBody(new BoxCollisionShape(new Vector3f(10f, .1f, 10f)), 0f);
        floor.setPhysicsLocation(new Vector3f(0f, -.1f, 0f));
        CharacterControl character = actor.getControl(CharacterControl.class);
        try {
            space.add(floor);
            character.setSimulationEnabled(true);
            character.setPhysicsSpace(space);
            character.setEnabled(true);
            for (int step = 0; step < 180; step++) {
                space.update(1f / 60f);
                actor.updateLogicalState(1f / 60f);
                actor.updateGeometricState();
            }
            Vector3f feet = actor.getWorldTranslation();
            System.out.println("Character resting position " + feet);
            require(character.getCharacter().onGround() && Math.abs(feet.y) < .02f && Math.abs(feet.x - 1f) < .01f && Math.abs(feet.z - 3f) < .01f,
                    "Character failed to land at the authored foot pivot");
        } finally {
            character.setEnabled(false);
            character.setPhysicsSpace(null);
            space.remove(floor);
            space.destroy();
        }
    }

    private static Node reload(Node actor) throws Exception {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        new BinaryExporter().save(actor, data);
        return (Node) new BinaryImporter().load(new ByteArrayInputStream(data.toByteArray()));
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
