package com.jme3.gde.core.scene.instances;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.collision.CollisionResults;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.light.DirectionalLight;
import com.jme3.material.Material;
import com.jme3.material.MatParamOverride;
import com.jme3.math.Quaternion;
import com.jme3.math.Ray;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.VertexBuffer;
import com.jme3.scene.instancing.ClusteredInstancedNode;
import com.jme3.scene.instancing.InstancedNode;
import com.jme3.scene.shape.Box;
import com.jme3.shader.VarType;
import com.jme3.util.BufferUtils;
import java.io.ByteArrayOutputStream;
import java.nio.FloatBuffer;
import java.util.List;

/** Real geometry, ray picking, original identity/order, lighting inheritance and binary round trips. */
public final class InstanceSceneEditSmoke {
    public static void main(String[] args) throws Exception {
        DesktopAssetManager assets = new DesktopAssetManager(true);
        for (InstanceSceneEdit.Mode mode : InstanceSceneEdit.Mode.values()) {
            Node root = new Node("Scene");
            root.setLocalTranslation(3, 4, 5);
            root.setLocalScale(2, 1, 3);
            root.setLocalRotation(new Quaternion().fromAngles(0, .3f, 0));
            DirectionalLight sun = new DirectionalLight();
            root.addLight(sun);
            Material material = new Material(assets, "Common/MatDefs/Light/PBRLighting.j3md");
            Box mesh = new Box(1, 1, 1);
            float[] uv2 = new float[mesh.getVertexCount() * 2];
            for (int i = 0; i < uv2.length; i++) {
                uv2[i] = i / (float) uv2.length;
            }
            mesh.setBuffer(VertexBuffer.Type.TexCoord2, 2, BufferUtils.createFloatBuffer(uv2));
            Node before = new Node("Before");
            Node between = new Node("Between");
            Node after = new Node("After");
            Geometry first = new Geometry("First", mesh);
            Geometry second = new Geometry("Second", mesh);
            first.setMaterial(material);
            second.setMaterial(material);
            second.setLocalTranslation(20, 0, 0);
            first.setLocalScale(1, 2, 3);
            first.setLocalRotation(new Quaternion().fromAngles(.1f, .2f, .3f));
            root.attachChild(before);
            root.attachChild(first);
            root.attachChild(between);
            root.attachChild(second);
            root.attachChild(after);
            root.updateGeometricState();
            var firstWorld = first.getWorldTransform().clone();
            int[] changes = {0};
            InstanceSceneEdit edit = InstanceSceneEdit.prepare(List.of(second, first), mode, () -> changes[0]++);
            check(root.getQuantity() == 5 && first.getParent() == root, "Preparation moved sources");
            edit.sceneRedo();
            check(root.getQuantity() == 4, "Invalid replacement child count");
            Spatial result = edit.getResult();
            check(result.getWorldLightList().size() == 1 && result.getWorldLightList().get(0) == sun, "Inherited light lost");
            if (mode != InstanceSceneEdit.Mode.MERGE) {
                check(first.getWorldTransform().equals(firstWorld), "Instancing changed source world transform");
                check(first.getMaterial() == second.getMaterial() && first.getMaterial() != material, "Material clone grouping");
                check(first.getWorldLightList().get(0) == sun, "Source light inheritance changed");
            } else {
                Geometry merged = (Geometry) result;
                check(merged.getMesh().getVertexCount() == mesh.getVertexCount() * 2, "Merged vertices");
                FloatBuffer actual = (FloatBuffer) merged.getMesh().getBuffer(VertexBuffer.Type.TexCoord2).getData();
                for (int i = 0; i < uv2.length; i++) {
                    check(actual.get(i) == uv2[i] && actual.get(i + uv2.length) == uv2[i], "UV2 data changed");
                }
                var relative = root.getWorldTransform().toTransformMatrix().invert()
                        .mult(firstWorld.toTransformMatrix());
                FloatBuffer originalNormals = (FloatBuffer) mesh.getBuffer(VertexBuffer.Type.Normal).getData();
                Vector3f normal = new Vector3f(originalNormals.get(0), originalNormals.get(1), originalNormals.get(2));
                relative.toRotationMatrix().invertLocal().transposeLocal().mult(normal, normal).normalizeLocal();
                FloatBuffer actualNormals = (FloatBuffer) merged.getMesh().getBuffer(VertexBuffer.Type.Normal).getData();
                check(normal.distance(new Vector3f(actualNormals.get(0), actualNormals.get(1), actualNormals.get(2))) < .0001f,
                        "Nonuniform transform used an incorrect normal matrix");
            }
            check(material.getParam("UseInstancing") == null || !Boolean.TRUE.equals(material.getParamValue("UseInstancing")),
                    "Original material modified");
            Vector3f center = firstWorld.getTranslation();
            CollisionResults hits = new CollisionResults();
            result.collideWith(new Ray(center.add(0, 0, 30), new Vector3f(0, 0, -1)), hits);
            check(hits.size() > 0, "Result is not ray selectable");
            check(hits.getClosestCollision().getGeometry() == (mode == InstanceSceneEdit.Mode.MERGE ? result : first),
                    "Picking returned a generated packet instead of the authored source");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            BinaryExporter.getInstance().save(result, bytes);
            BinaryImporter importer = new BinaryImporter();
            importer.setAssetManager(assets);
            importer.setFailOnReadError(true);
            Spatial restored = (Spatial) importer.load(bytes.toByteArray());
            check(restored.getClass() == result.getClass(), "Result type lost in persistence");
            if (restored instanceof InstancedNode instances) {
                Geometry savedSource = (Geometry) instances.getChild(0);
                check(instances.getInstanceBatch(savedSource).getNumInstances() == 2, "Persisted source packets missing");
                check(mode != InstanceSceneEdit.Mode.CLUSTERED || restored instanceof ClusteredInstancedNode, "Cluster type lost");
            }
            edit.sceneUndo();
            check(root.getQuantity() == 5 && root.getChild(1) == first && root.getChild(3) == second, "Undo changed order or identity");
            check(first.getMaterial() == material && second.getMaterial() == material, "Undo changed original materials");
            check(first.getWorldTransform().equals(firstWorld), "Undo lost source transform");
            edit.sceneRedo();
            edit.sceneUndo();
            check(changes[0] == 4, "Undo/redo dirty callbacks missing");
            first.addMatParamOverride(new MatParamOverride(VarType.Float, "Roughness", .2f));
            try {
                InstanceSceneEdit.prepare(List.of(first, second), mode, () -> { });
                throw new AssertionError("Per-object material override silently combined");
            } catch (IllegalArgumentException expected) {
                check(root.getQuantity() == 5 && first.getParent() == root && first.getMaterial() == material,
                        "Rejected operation changed source objects");
            }
        }
        System.out.println("INSTANCE_SCENE_EDIT_PASS merge/ordinary/clustered picking UV2 normal-matrix light-inheritance persistence exact-undo rejection");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
