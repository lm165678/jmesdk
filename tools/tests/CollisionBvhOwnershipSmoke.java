package com.jme3.gde.core.assets;

import com.jme3.asset.ModelKey;
import com.jme3.bounding.BoundingBox;
import com.jme3.bullet.collision.shapes.CollisionShape;
import com.jme3.bullet.collision.shapes.CompoundCollisionShape;
import com.jme3.bullet.collision.shapes.MeshCollisionShape;
import com.jme3.bullet.collision.shapes.infos.BoundingValueHierarchy;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.export.Savable;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.math.Vector3f;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
import com.jme3.system.NativeLibraryLoader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.openide.filesystems.FileUtil;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Native BVH ownership, real scale changes, GC and complete J3O round trips.
 * Run with the patched Minie sources first on the SDK runtime classpath and the
 * bundled Bullet native library. Optional arguments: asset root, J3O key and a
 * disposable output directory; that mode never writes into the source project.
 */
public final class CollisionBvhOwnershipSmoke {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(CollisionBvhOwnershipSmoke.class.getClassLoader()),
                    Lookups.metaInfServices(CollisionBvhOwnershipSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            NativeLibraryLoader.loadNativeLibrary("bulletjme", true);
            require(MeshCollisionShape.isSerializingBvh(), "Default BVH serialization must remain enabled");
            unchangedScale();
            changedScale();
            if (args.length == 3) {
                realScene(Path.of(args[0]).toAbsolutePath(), args[1], Path.of(args[2]).toAbsolutePath());
            }
            System.out.println("COLLISION_BVH_OWNERSHIP_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void unchangedScale() throws Exception {
        MeshCollisionShape mesh = roundTrip(new MeshCollisionShape(new Box(1, 2, 3)));
        BoundingValueHierarchy owner = mesh.getBvh();
        long nativeId = owner.nativeId();
        mesh.setScale(mesh.getScale(null));
        require(mesh.getBvh().nativeId() == nativeId, "No-op scaling changed the native BVH");
        require(mesh.getBvh() == owner, "No-op scaling discarded the imported BVH owner");
        byte[] before = mesh.serializeBvh();
        WeakReference<BoundingValueHierarchy> retained = new WeakReference<>(owner);
        owner = null;
        collectGarbage();
        require(retained.get() != null && Arrays.equals(before, mesh.serializeBvh()),
                "An attached imported BVH did not survive garbage collection");
        CompoundCollisionShape compound = new CompoundCollisionShape();
        compound.addChildShape(mesh, new Vector3f(1, 2, 3));
        for (int cycle = 0; cycle < 4; cycle++) {
            compound = roundTrip(compound);
            MeshCollisionShape child = (MeshCollisionShape) compound.listChildren()[0].getShape();
            owner = child.getBvh();
            compound.setScale(compound.getScale(null));
            require(child.getBvh() == owner, "Compound scaling discarded an unchanged BVH owner");
            collectGarbage();
            require(child.serializeBvh().length > 0, "Compound child lost its BVH");
        }
        System.out.println("COLLISION_BVH_UNCHANGED_SCALE_GC_PASS");
    }

    private static void changedScale() throws Exception {
        MeshCollisionShape mesh = roundTrip(new MeshCollisionShape(new Box(1, 2, 3)));
        WeakReference<BoundingValueHierarchy> oldOwner = scaleAndRelease(mesh);
        collectGarbage();
        require(oldOwner.get() == null, "Detached imported BVH owner was retained");
        require(mesh.serializeBvh().length > 0, "Rebuilt BVH did not survive releasing the old owner");
        MeshCollisionShape restored = roundTrip(mesh);
        require(restored.getScale(null).equals(new Vector3f(2, .75f, 3))
                && restored.countMeshTriangles() == mesh.countMeshTriangles(), "Scaled mesh changed on reload");
        collectGarbage();
        require(restored.serializeBvh().length > 0, "Reloaded scaled BVH was freed early");
        System.out.println("COLLISION_BVH_CHANGED_SCALE_GC_PASS");
    }

    private static WeakReference<BoundingValueHierarchy> scaleAndRelease(MeshCollisionShape mesh) {
        BoundingValueHierarchy owner = mesh.getBvh();
        long previousId = owner.nativeId();
        byte[] previousBytes = owner.serialize();
        mesh.setScale(new Vector3f(2, .75f, 3));
        require(mesh.getBvh().nativeId() != previousId, "Scale-change fixture did not rebuild the native BVH");
        require(Arrays.equals(previousBytes, owner.serialize()), "Scaling invalidated a Java-owned old BVH");
        return new WeakReference<>(owner);
    }

    private static void realScene(Path assetRoot, String asset, Path output) throws Exception {
        Files.createDirectories(output);
        Path source = assetRoot.resolve(asset);
        Path registry = assetRoot.resolve(".jme-textures.properties");
        String sourceHash = hash(source);
        String registryHash = Files.isRegularFile(registry) ? hash(registry) : null;
        var folder = FileUtil.toFileObject(FileUtil.normalizeFile(assetRoot.toFile()));
        ProjectAssetManager manager = new ProjectAssetManager(folder);
        Spatial scene = manager.loadModelForEditing(new ModelKey(asset));
        SceneState expected = state(scene);
        require(expected.bodies().size() > 0 && expected.meshes() > 0, "Real fixture lacks mesh physics");
        for (int cycle = 0; cycle < 3; cycle++) {
            collectGarbage();
            Path saved = output.resolve("scene-" + cycle + ".j3o");
            long start = System.nanoTime();
            new BinaryExporter().save(scene, saved.toFile());
            double savedMs = (System.nanoTime() - start) / 1e6;
            BinaryImporter importer = new BinaryImporter();
            importer.setAssetManager(manager);
            scene = (Spatial) importer.load(saved.toFile());
            SceneState actual = state(scene);
            require(expected.controls() == actual.controls() && expected.meshes() == actual.meshes()
                    && expected.bodies().size() == actual.bodies().size(), "Scene controls/shapes changed on reload");
            for (int body = 0; body < expected.bodies().size(); body++) {
                BodyState before = expected.bodies().get(body);
                BodyState after = actual.bodies().get(body);
                require(before.mass() == after.mass() && before.scale().equals(after.scale())
                        && before.bounds().getCenter().distance(after.bounds().getCenter()) < 1e-4f
                        && before.bounds().getExtent(null).distance(after.bounds().getExtent(null)) < 1e-4f,
                        "Real-scene collision bounds or mass changed");
            }
            System.out.printf("COLLISION_BVH_REAL_SCENE cycle=%d saveMs=%.3f bytes=%d controls=%d bodies=%d meshes=%d%n",
                    cycle, savedMs, Files.size(saved), actual.controls(), actual.bodies().size(), actual.meshes());
        }
        require(sourceHash.equals(hash(source))
                && (registryHash == null || registryHash.equals(hash(registry))), "Source project was modified");
        System.out.println("COLLISION_BVH_REAL_SCENE_PASS sourceSha256=" + sourceHash);
    }

    private static SceneState state(Spatial scene) {
        List<BodyState> bodies = new ArrayList<>();
        int[] counts = new int[2];
        scene.depthFirstTraversal(spatial -> {
            counts[0] += spatial.getNumControls();
            for (int i = 0; i < spatial.getNumControls(); i++) {
                if (spatial.getControl(i) instanceof RigidBodyControl body) {
                    CollisionShape shape = body.getCollisionShape();
                    bodies.add(new BodyState(body.getMass(), shape.getScale(null), body.boundingBox(null)));
                    counts[1] += meshCount(shape);
                }
            }
        });
        return new SceneState(counts[0], counts[1], bodies);
    }
    private static int meshCount(CollisionShape shape) {
        if (shape instanceof MeshCollisionShape) {
            return 1;
        }
        int count = 0;
        if (shape instanceof CompoundCollisionShape compound) {
            for (var child : compound.listChildren()) {
                count += meshCount(child.getShape());
            }
        }
        return count;
    }
    @SuppressWarnings("unchecked")
    private static <T extends Savable> T roundTrip(T value) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new BinaryExporter().save(value, bytes);
        return (T) new BinaryImporter().load(new ByteArrayInputStream(bytes.toByteArray()));
    }
    private static void collectGarbage() throws InterruptedException {
        WeakReference<Object> sentinel = new WeakReference<>(new Object());
        for (int attempt = 0; attempt < 20; attempt++) {
            System.gc();
            Thread.sleep(20);
            if (sentinel.get() == null) {
                return;
            }
        }
        throw new AssertionError("The ownership test did not run a garbage collection");
    }
    private static String hash(Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
    }
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
    private record BodyState(float mass, Vector3f scale, BoundingBox bounds) {
    }
    private record SceneState(int controls, int meshes, List<BodyState> bodies) {
    }
}
