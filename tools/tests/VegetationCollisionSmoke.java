package com.jme3.gde.core.scene.vegetation;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.bullet.PhysicsSpace;
import com.jme3.bullet.collision.shapes.BoxCollisionShape;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.light.PointLight;
import com.jme3.material.Material;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
import com.jme3.scene.vegetation.VegetationInstancedNode;
import com.jme3.scene.vegetation.VegetationType;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Isolated native Bullet data/physics test; never starts the SDK or edits assets. */
public final class VegetationCollisionSmoke {
    public static void main(String[] args) throws Exception {
        java.util.Locale.setDefault(java.util.Locale.ENGLISH);
        if (com.jme3.system.NativeLibraryLoader.isExtractNativeLibraries()) {
            com.jme3.system.NativeLibraryLoader.setCustomExtractionFolder(java.nio.file.Files.createTempDirectory("vegetation-native-").toString());
        }
        com.jme3.system.NativeLibraryLoader.loadNativeLibrary("bulletjme", true);
        DesktopAssetManager assets = new DesktopAssetManager(true);
        Geometry model = new Geometry("Tree", new Box(1, 1, 1));
        model.setMaterial(new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md"));
        RigidBodyControl original = new RigidBodyControl(new BoxCollisionShape(new Vector3f(1, 1, 1)), 0);
        model.addControl(original);
        com.jme3.post.WorldSettings sourceSettings = new com.jme3.post.WorldSettings();
        model.addControl(sourceSettings);
        VegetationType type = VegetationType.defaults("Tree", "Models/Tree.j3o").withCollisionEnabled(true);
        check(type.withName("Renamed").isCollisionEnabled(), "rename lost collision policy");
        check(type.withSettings(.1f, 1, .8f, 1.2f, 0, 45, -100, 100, true, true, true, "").isCollisionEnabled(),
                "brush settings lost collision policy");
        check(!VegetationType.defaults("Old", "Models/Old.j3o").isCollisionEnabled(), "collision default changed");
        VegetationStroke.BrushType brush = VegetationStroke.BrushType.prepare(type, "Vegetation/Tree.j3v", model);
        check(model.getControl(RigidBodyControl.class) == original, "source control changed");
        check(model.getControl(com.jme3.post.WorldSettings.class) == sourceSettings, "source settings changed");
        checkNoWorldSettings(brush.prototype());
        check(!Boolean.TRUE.equals(model.getMaterial().getParamValue("UseInstancing")), "source material changed");
        Spatial noCollision = VegetationStroke.BrushType.prepare(type.withCollisionEnabled(false), "Vegetation/Off.j3v", model).prototype();
        check(bodies(noCollision).isEmpty(), "disabled option retained collision bodies");
        checkNoWorldSettings(noCollision);
        Node root = new Node();
        VegetationInstancedNode collection = new VegetationInstancedNode(type, "Vegetation/Tree.j3v", 0, 0, 128);
        root.attachChild(collection);
        Node first = placement(brush, 0, 1);
        Node second = placement(brush, 8, 2);
        collection.addInstance(first, "first");
        collection.addInstance(second, "second");
        root.updateGeometricState();
        VegetationCollisionSupport.synchronize(first);
        VegetationCollisionSupport.synchronize(second);
        RigidBodyControl a = bodies(first).get(0);
        RigidBodyControl b = bodies(second).get(0);
        check(a != b && a.getCollisionShape() != b.getCollisionShape(), "instances share body/shape");
        check(a.getCollisionShape().getScale(null).x == 1 && b.getCollisionShape().getScale(null).x == 2,
                "instance scale changed another collision shape");
        PhysicsSpace space = new PhysicsSpace(PhysicsSpace.BroadphaseType.DBVT);
        try {
            space.addAll(root);
            check(space.getRigidBodyList().size() == 2, "independent bodies not registered");
            check(!space.rayTest(new Vector3f(-4, 1, 0), new Vector3f(4, 1, 0)).isEmpty(), "first instance collision missed");
            check(!space.rayTest(new Vector3f(8, 1, -4), new Vector3f(8, 1, 4)).isEmpty(), "second instance collision missed");
            space.removeAll(first);
            collection.removeInstance("first");
            check(space.getRigidBodyList().size() == 1, "removed collision leaked");
            collection.addInstance(first, "first");
            root.updateGeometricState();
            VegetationCollisionSupport.synchronize(first);
            space.addAll(first);
            check(space.getRigidBodyList().size() == 2, "restored collision missing");
            space.removeAll(root);
        } finally {
            space.destroy();
        }
        automaticPhysics(root, first, collection);
        brushTransactions(assets, brush);
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                VegetationTypePanel panel = new VegetationTypePanel(type.withCollisionEnabled(false));
                var field = VegetationTypePanel.class.getDeclaredField("collisions");
                field.setAccessible(true);
                javax.swing.JCheckBox option = (javax.swing.JCheckBox) field.get(panel);
                check(!option.isSelected(), "dialog default is enabled");
                option.setSelected(true);
                check(panel.value().isCollisionEnabled(), "dialog did not save selection");
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        BinaryExporter.getInstance().save(root, bytes);
        BinaryImporter importer = new BinaryImporter();
        importer.setAssetManager(assets);
        importer.setFailOnReadError(true);
        Node restored = (Node) importer.load(bytes.toByteArray());
        check(bodies(restored).size() == 2, "saved collisions lost");
        checkNoWorldSettings(restored);
        check(((VegetationInstancedNode) restored.getChild(0)).getType().isCollisionEnabled(), "saved policy lost");
        Geometry plain = model.clone(true);
        plain.removeControl(plain.getControl(RigidBodyControl.class));
        check(bodies(VegetationStroke.BrushType.prepare(type, "Vegetation/Generated.j3v", plain).prototype()).size() == 1,
                "mesh collision fallback missing");
        rejected(new Node("Empty"), "triangles");
        Node collisionOnly = new Node("Collision only");
        collisionOnly.addControl(new RigidBodyControl(new BoxCollisionShape(new Vector3f(1, 1, 1)), 0));
        rejected(collisionOnly, "triangles");
        Node lit = new Node("Lit");
        lit.attachChild(plain.clone(true));
        lit.addLight(new PointLight());
        rejected(lit, "lights");
        Geometry sky = plain.clone(true);
        sky.setQueueBucket(com.jme3.renderer.queue.RenderQueue.Bucket.Sky);
        rejected(sky, "Sky");
        Geometry animated = plain.clone(true);
        animated.addControl(new com.jme3.scene.control.AbstractControl() {
            protected void controlUpdate(float tpf) {
            }
            protected void controlRender(com.jme3.renderer.RenderManager manager, com.jme3.renderer.ViewPort viewport) {
            }
        });
        rejected(animated, "control");
        Geometry mapped = plain.clone(true);
        mapped.setMaterial(new Material(assets, "Common/MatDefs/Light/PBRLighting.j3md"));
        VegetationCollisionSupport.validateModel(mapped);
        mapped.getMaterial().setTexture("LightMap", new com.jme3.texture.Texture2D(2, 2, com.jme3.texture.Image.Format.RGBA8));
        rejected(mapped, "LightMap");
        mapped.getMaterial().setBoolean("LightMapAsAOMap", true);
        VegetationCollisionSupport.validateModel(mapped);
        mapped.getMaterial().setBoolean("LightMapAsAOMap", false);
        mapped.getMaterial().clearParam("LightMap");
        mapped.getMaterial().setTexture("GiIrradiance", new com.jme3.texture.Texture2D(2, 2, com.jme3.texture.Image.Format.RGBA8));
        rejected(mapped, "GiIrradiance");
        mapped.getMaterial().clearParam("GiIrradiance");
        mapped.addControl(new com.jme3.environment.gi.ProbeLightmapControl());
        rejected(mapped, "Lightmap");
        Node reflection = new Node("Reflection");
        reflection.attachChild(plain.clone(true));
        reflection.addLight(new com.jme3.light.LightProbe());
        rejected(reflection, "probe");
        Node volume = new Node("GI parent");
        volume.attachChild(plain.clone(true));
        volume.attachChild(new com.jme3.environment.gi.GiProbeVolume());
        rejected(volume, "probe");
        Geometry metadata = plain.clone(true);
        metadata.setUserData("jme.gi.bake.bounceCount", 2);
        rejected(metadata, "jme.gi.bake.bounceCount");
        if (args.length > 0) {
            assets.registerLocator(args[0], com.jme3.asset.plugins.FileLocator.class);
            Spatial actual = assets.loadModel("Models/cornell_box/cornell_box.j3o");
            VegetationStroke.BrushType.prepare(type, "Vegetation/Cornell.j3v", actual);
            System.out.println("CORNELL_BOX_MODEL_PASS");
            Spatial chair = assets.loadModel("Models/Chair/SheenChair.j3o");
            for (boolean collisionEnabled : new boolean[]{false, true}) {
                var prepared = VegetationStroke.BrushType.prepare(type.withCollisionEnabled(collisionEnabled),
                        "Vegetation/Chair.j3v", chair);
                checkNoWorldSettings(prepared.prototype());
            }
            System.out.println("SHEEN_CHAIR_MODEL_PASS settings-ignored collision-on-off");
        }
        System.out.println("VEGETATION_COLLISION_PASS authored generated disabled independent scale raycast erase restore save cleanliness");
    }

    private static void checkNoWorldSettings(Spatial root) {
        root.depthFirstTraversal(spatial -> check(spatial.getControl(com.jme3.post.WorldSettings.class) == null,
                "WorldSettings leaked into an instance"));
    }

    private static void automaticPhysics(Node root, Node first, VegetationInstancedNode collection) {
        com.jme3.app.SimpleApplication app = new com.jme3.app.SimpleApplication(new com.jme3.app.state.AppState[0]) {
            {
                renderer = new com.jme3.system.NullRenderer();
                renderManager = new com.jme3.renderer.RenderManager(renderer);
                viewPort = new com.jme3.renderer.ViewPort("Collision test", new com.jme3.renderer.Camera(64, 64));
            }
            public void simpleInitApp() {
            }
        };
        try {
            app.getRootNode().attachChild(root);
            frames(app);
            var physics = app.getStateManager().getState(com.jme3.bullet.BulletAppState.class);
            check(physics != null && physics.getPhysicsSpace().getRigidBodyList().size() == 2,
                    "automatic scene service missed vegetation collisions");
            collection.removeInstance("first");
            frames(app);
            check(physics.getPhysicsSpace().getRigidBodyList().size() == 1, "automatic removal left a ghost body");
            collection.addInstance(first, "first");
            frames(app);
            check(physics.getPhysicsSpace().getRigidBodyList().size() == 2, "automatic undo failed to restore collision");
            root.removeFromParent();
            frames(app);
            check(bodies(root).stream().allMatch(body -> body.getPhysicsSpace() == null), "automatic unload retained physics space");
        } finally {
            app.getSceneServices().setEnabled(false);
            app.getStateManager().cleanup();
        }
    }

    private static void frames(com.jme3.app.SimpleApplication app) {
        for (int i = 0; i < 5; i++) {
            app.getRootNode().updateGeometricState();
            app.getStateManager().update(0);
        }
    }

    private static void brushTransactions(DesktopAssetManager assets, VegetationStroke.BrushType brush) {
        Node root = new Node();
        Geometry floor = new Geometry("Floor", new Box(20, .5f, 20));
        floor.setMaterial(new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md"));
        root.attachChild(floor);
        root.updateGeometricState();
        VegetationStroke stroke = new VegetationStroke(root, List.of(brush), 128, 123, () -> { });
        stroke.dab(new Vector3f(0, .5f, 0), 5, 1);
        int count = stroke.getPlacementCount();
        check(count > 0 && bodies(root).size() == count, "brush omitted per-instance collisions");
        stroke.sceneUndo();
        check(bodies(root).isEmpty(), "stroke undo retained colliders");
        stroke.sceneRedo();
        check(bodies(root).size() == count, "stroke redo omitted colliders");
        var erase = VegetationSelectionEdit.prepare(root, java.util.Set.of(brush.type().getId()),
                new Vector3f(0, .5f, 0), 8, VegetationSelectionEdit.Mode.ERASE, () -> { });
        erase.sceneRedo();
        check(bodies(root).isEmpty(), "erase retained collider data");
        erase.sceneUndo();
        check(bodies(root).size() == count, "erase undo omitted collider data");
        floor.setLocalTranslation(0, -2, 0);
        var project = VegetationSelectionEdit.prepare(root, java.util.Set.of(brush.type().getId()),
                new Vector3f(0, .5f, 0), 8, VegetationSelectionEdit.Mode.REPROJECT, () -> { });
        project.sceneRedo();
        for (RigidBodyControl body : bodies(root)) {
            check(Math.abs(body.getPhysicsLocation(null).y + 1.5f) < .001f, "reprojection left collision at old height");
        }
        project.sceneUndo();
        for (RigidBodyControl body : bodies(root)) {
            check(Math.abs(body.getPhysicsLocation(null).y - .5f) < .001f, "reprojection undo lost collision transform");
        }
    }

    private static Node placement(VegetationStroke.BrushType brush, float x, float scale) {
        Node placement = new Node();
        placement.attachChild(VegetationCollisionSupport.copyInstance(brush.prototype()));
        placement.setLocalTranslation(x, 1, 0);
        placement.setLocalScale(scale);
        return placement;
    }

    private static List<RigidBodyControl> bodies(Spatial spatial) {
        List<RigidBodyControl> bodies = new ArrayList<>();
        spatial.depthFirstTraversal(value -> {
            RigidBodyControl body = value.getControl(RigidBodyControl.class);
            if (body != null) {
                bodies.add(body);
            }
        });
        return bodies;
    }

    private static void rejected(Spatial source, String reason) {
        try {
            VegetationCollisionSupport.validateModel(source);
            throw new AssertionError("Accepted invalid model: " + source.getName());
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().toLowerCase(java.util.Locale.ROOT).contains(reason.toLowerCase(java.util.Locale.ROOT)),
                    "rejection omitted reason: " + expected.getMessage());
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
