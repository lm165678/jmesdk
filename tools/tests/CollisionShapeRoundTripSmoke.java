import com.jme3.bounding.BoundingBox;
import com.jme3.bullet.collision.PhysicsCollisionObject;
import com.jme3.bullet.collision.shapes.*;
import com.jme3.bullet.control.*;
import com.jme3.export.binary.*;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Box;
import com.jme3.system.NativeLibraryLoader;
import java.io.*;

/** Native collision sizes must survive repeated J3O saves, including scaled compounds. */
public final class CollisionShapeRoundTripSmoke {
    private static Geometry reload(Geometry geometry) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new BinaryExporter().save(geometry, bytes);
        return (Geometry) new BinaryImporter().load(new ByteArrayInputStream(bytes.toByteArray()));
    }

    private static CollisionShape shape(int kind) {
        CollisionShape base = switch (kind % 5) {
            case 0 -> new BoxCollisionShape(new Vector3f(1, 2, 3));
            case 1 -> new MultiSphere(1);
            case 2 -> new CapsuleCollisionShape(.5f, 1);
            case 3 -> new HullCollisionShape(new Box(1, 2, 3));
            default -> new MeshCollisionShape(new Box(1, 2, 3));
        };
        if (kind >= 5) {
            CompoundCollisionShape compound = new CompoundCollisionShape();
            compound.addChildShape(base, new Vector3f(1, 2, 3));
            base = compound;
        }
        Vector3f scale = new Vector3f(.031567f, .79426f, .4f);
        if (!base.canScale(scale)) {
            scale.set(.79426f, .79426f, .79426f);
        }
        base.setScale(scale);
        return base;
    }

    private static void checkBounds(BoundingBox expected, PhysicsCollisionObject object, String label) {
        BoundingBox actual = object.boundingBox(null);
        // Bullet may tighten a mesh's broadphase AABB on clone. Compare actual
        // collision vertices separately below, while allowing that margin here.
        float allowance = hasMesh(object.getCollisionShape()) ? .071f : 1e-4f;
        if (expected.getCenter().distance(actual.getCenter()) > 1e-4f
                || expected.getExtent(null).distance(actual.getExtent(null)) > allowance) {
            throw new AssertionError(label + " expected=" + expected + " actual=" + actual);
        }
    }

    private static boolean hasMesh(CollisionShape shape) {
        if (shape instanceof MeshCollisionShape) {
            return true;
        }
        if (shape instanceof CompoundCollisionShape compound) {
            for (var child : compound.listChildren()) {
                if (hasMesh(child.getShape())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static BoundingBox debugBounds(CollisionShape shape) {
        var debug = com.jme3.bullet.util.DebugShapeFactory.getDebugShape(shape);
        debug.updateGeometricState();
        return (BoundingBox) debug.getWorldBound().clone();
    }

    private static void checkGeometry(BoundingBox expected, CollisionShape shape) {
        BoundingBox actual = debugBounds(shape);
        if (expected.getCenter().distance(actual.getCenter()) > 1e-4f
                || expected.getExtent(null).distance(actual.getExtent(null)) > 1e-4f) {
            throw new AssertionError("Collision vertices changed: " + expected + " / " + actual);
        }
    }

    public static void main(String[] args) throws Exception {
        NativeLibraryLoader.loadNativeLibrary("bulletjme", true);
        var directory = java.nio.file.Files.createTempDirectory("collision-asset-roundtrip-");
        var assets = new com.jme3.asset.DesktopAssetManager(true);
        assets.registerLocator(directory.toString(), com.jme3.asset.plugins.FileLocator.class);

        int cases = 0;
        for (int kind = 0; kind < 10; kind++) {
            for (float mass : new float[]{0, 3}) {
                if (mass > 0 && kind % 5 == 4) {
                    continue;
                }
                Geometry geometry = new Geometry("shape", new Box(1, 2, 3));
                RigidBodyControl body = new RigidBodyControl(shape(kind), mass);
                geometry.addControl(body);
                BoundingBox bounds = body.boundingBox(null);
                BoundingBox vertices = debugBounds(body.getCollisionShape());
                for (int round = 0; round < 4; round++) {
                    geometry = reload(geometry);
                    body = geometry.getControl(RigidBodyControl.class);
                    checkBounds(bounds, body, "kind=" + kind + " mass=" + mass + " round=" + round);
                    checkGeometry(vertices, body.getCollisionShape());
                    Geometry cloned = geometry.clone(true);
                    checkBounds(bounds, cloned.getControl(RigidBodyControl.class), "clone kind=" + kind);
                    checkGeometry(vertices, cloned.getControl(RigidBodyControl.class).getCollisionShape());
                    String file = "shape-" + kind + "-" + mass + "-" + round + ".j3o";
                    new BinaryExporter().save(geometry, directory.resolve(file).toFile());
                    Geometry loaded = (Geometry) assets.loadModel(file);
                    checkBounds(bounds, loaded.getControl(RigidBodyControl.class), "AssetManager kind=" + kind);
                    checkGeometry(vertices, loaded.getControl(RigidBodyControl.class).getCollisionShape());
                }
                cases++;
            }
        }
        Geometry character = new Geometry("character", new Box(1, 2, 3));
        character.addControl(new CharacterControl((CapsuleCollisionShape) shape(2), .1f));
        Vector3f expected = character.getControl(CharacterControl.class).getCharacter().getCollisionShape().getScale(null);
        for (int round = 0; round < 4; round++) {
            character = reload(character);
            CapsuleCollisionShape capsule = (CapsuleCollisionShape) character.getControl(CharacterControl.class)
                    .getCharacter().getCollisionShape();
            if (!expected.equals(capsule.getScale(null))
                    || capsule.getRadius() != .5f || capsule.getHeight() != 1f) {
                throw new AssertionError("Character capsule dimensions changed");
            }
            Geometry clone = character.clone(true);
            checkGeometry(debugBounds(capsule),
                    clone.getControl(CharacterControl.class).getCharacter().getCollisionShape());
            String file = "character-" + round + ".j3o";
            new BinaryExporter().save(character, directory.resolve(file).toFile());
            Geometry loaded = (Geometry) assets.loadModel(file);
            checkGeometry(debugBounds(capsule),
                    loaded.getControl(CharacterControl.class).getCharacter().getCollisionShape());
        }
        System.out.println("COLLISION_SHAPE_ROUNDTRIP_PASS cases=" + (cases + 1));
    }
}
