package com.jme3.gde.core.scene.vegetation;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.scene.vegetation.VegetationSelectionEdit.Mode;
import com.jme3.gde.core.scene.vegetation.VegetationStroke.BrushType;
import com.jme3.material.Material;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.RayFluxMode;
import com.jme3.scene.instancing.FastInstancedNode;
import com.jme3.scene.shape.Box;
import com.jme3.scene.vegetation.VegetationType;
import com.jme3.terrain.geomipmap.TerrainQuad;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Exercises the real brush, terrain ray query, slot reuse and scene persistence without starting the SDK. */
public final class FastVegetationSmoke {
    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    private static List<Transform> snapshot(FastInstancedNode layer) {
        var result = new ArrayList<Transform>();
        for (int i = 0; i < layer.getSlotCount(); i++) {
            result.add(layer.hasInstance(i) ? layer.getInstanceTransform(i, null) : null);
        }
        return result;
    }

    private static void verify(FastInstancedNode layer, List<Transform> expected) {
        for (int i = 0; i < expected.size(); i++) {
            if (expected.get(i) == null) {
                check(!layer.hasInstance(i), "Free slot lost");
            } else {
                Transform t = layer.getInstanceTransform(i, null);
                check(t.getTranslation().distance(expected.get(i).getTranslation()) < .00001f
                        && t.getScale().equals(expected.get(i).getScale())
                        && Math.abs(t.getRotation().dot(expected.get(i).getRotation())) > .99999f, "Slot changed " + i);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        var assets = new DesktopAssetManager(true);
        var material = new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md");
        Node root = new Node("Ground");
        root.setDistanceCull(200);
        TerrainQuad terrain = new TerrainQuad("Terrain", 17, 65, new float[65 * 65]);
        terrain.setMaterial(material);
        terrain.setLocalTranslation(0, 2, 0);
        root.attachChild(terrain);
        var model = new Node("Grass");
        Geometry blade = new Geometry("Blade", new Box(.1f, .3f, .1f));
        blade.setMaterial(material);
        blade.setLocalTranslation(.5f, .3f, .2f);
        blade.setLocalScale(1, 2, 1);
        model.attachChild(blade);
        var types = new ArrayList<BrushType>();
        for (String name : List.of("Grass", "Clover")) {
            var type = VegetationType.defaults(name, name + ".j3o")
                    .withSettings(.6f, .6f, .8f, 1.2f, 0, 40, 0, 10, true, true, false, "");
            model.setDistanceCull(name.equals("Grass") ? 32 : 0);
            types.add(BrushType.prepare(type, name + ".j3v", model.clone(false)));
        }
        var dirty = new AtomicInteger();
        var center = new Vector3f(0, 2, 0);
        var stroke = new VegetationStroke(root, types, 128, 41, dirty::incrementAndGet, 4);
        stroke.dab(center, 8, 1);
        stroke.dab(center.add(3, 0, 0), 8, 1);
        FastInstancedNode grass = (FastInstancedNode) root.getChild("Grass (Fast)");
        FastInstancedNode clover = (FastInstancedNode) root.getChild("Clover (Fast)");
        check(grass.getInstanceCount() > 50 && grass.getCellCount() > 5 && grass.getCellSize() == 4, "No spatial split");
        check(grass.getQuantity() == 1 && clover.getQuantity() == 1 && root.getQuantity() == 3, "Per-plant children");
        check(grass.getDistanceCull() == 32 && grass.getRayFluxMode() == RayFluxMode.Disabled, "Layer defaults");
        check(clover.getLocalDistanceCull() == 0, "Explicitly disabled model distance was lost");
        check(grass.getInstanceCount() + clover.getInstanceCount() == stroke.getPlacementCount(), "Mixed brush count");
        var original = snapshot(grass);
        var other = snapshot(clover);
        Vector3f pivot = blade.getWorldTransform().transformInverseVector(Vector3f.ZERO, null);
        for (int i = 0; i < original.size(); i++) {
            Vector3f point = original.get(i).transformVector(pivot, null);
            check(Math.abs(point.y - 2) < .001f, "Mesh origin offset lost");
            for (int j = 0; j < i; j++) {
                check(point.distance(original.get(j).transformVector(pivot, null)) >= .5999f, "Spacing across dabs");
            }
        }
        stroke.sceneUndo();
        check(root.getQuantity() == 1, "New layers not detached");
        stroke.sceneRedo();
        verify(grass, original);
        var settings = new VegetationEditorPanel.Settings(6, 1, 128, 1, true, List.of(types.get(0)), 8);
        var erase = FastVegetation.select(root, settings, center, Mode.ERASE, dirty::incrementAndGet);
        erase.sceneRedo();
        check(erase.count() > 0 && grass.getInstanceCount() + erase.count() == original.size(), "Erase count");
        verify(clover, other);
        var fill = new VegetationStroke(root, settings.types(), 128, 51, dirty::incrementAndGet, 8);
        fill.dab(center, 3, 1);
        check(fill.getPlacementCount() > 0 && grass.getSlotCount() == original.size(), "Slots not reused");
        check(grass.getCellSize() == 4 && root.getQuantity() == 3, "Existing layer rebuilt");
        fill.sceneUndo();
        erase.sceneUndo();
        verify(grass, original);
        terrain.move(0, 1, 0);
        var project = FastVegetation.select(root, settings, center, Mode.REPROJECT, dirty::incrementAndGet);
        project.sceneRedo();
        check(project.count() == erase.count(), "Reprojection selection");
        grass.forEachInstanceInCylinder(center, 6, pivot, id -> {
            var p = grass.getInstanceTransform(id, null).transformVector(pivot, null);
            check(Math.abs(p.y - 3) < .001f, "Ground not updated");
        });
        project.sceneUndo();
        verify(grass, original);
        var convert = FastVegetation.select(root, settings, center, Mode.CONVERT, dirty::incrementAndGet);
        convert.sceneRedo();
        check(root.getQuantity() == 3 + erase.count(), "Convert count");
        convert.sceneUndo();
        verify(grass, original);
        var bytes = new ByteArrayOutputStream();
        BinaryExporter.getInstance().save(root, bytes);
        BinaryImporter reader = new BinaryImporter();
        reader.setAssetManager(assets);
        reader.setFailOnReadError(true);
        Node restored = (Node) reader.load(bytes.toByteArray());
        Node viewer = new Node("Viewer");
        viewer.attachChild(restored);
        viewer.updateGeometricState();
        VegetationStroke.prepareSurfaces(restored);
        var saved = (FastInstancedNode) restored.getChild("Grass (Fast)");
        verify(saved, original);
        var more = new VegetationStroke(restored, settings.types(), 128, 88, dirty::incrementAndGet, 32);
        more.dab(center.add(15, 1, 0), 4, 1);
        check(saved.getInstanceCount() > original.size() && saved.getCellSize() == 4
                && restored.getQuantity() == 3, "Reload did not reuse the saved layer");
        var direct = new FastInstancedNode("Direct", blade.getMesh(), material, 12);
        direct.setLocalTranslation(5, -1, 3);
        direct.rotate(0, 1, 0);
        direct.setLocalScale(2);
        restored.attachChild(direct);
        var target = new BrushType(types.get(0).type(), "", null, direct);
        var directStroke = new VegetationStroke(restored, List.of(target), 128, 23, dirty::incrementAndGet, 16);
        directStroke.dab(center, 4, 1);
        check(direct.getInstanceCount() > 0 && direct.getCellSize() == 12, "Direct brush missed destination");
        for (Transform t : snapshot(direct)) {
            check(Math.abs(direct.localToWorld(t.getTranslation(), null).y - 3) < .001f, "Layer coordinates");
        }
        check(dirty.get() >= 10, "Missing dirty events");
        System.out.println("FAST_VEGETATION_PASS mixed=" + stroke.getPlacementCount() + " erased=" + erase.count()
                + " direct=" + direct.getInstanceCount() + " cells=" + saved.getCellCount());
    }
}
