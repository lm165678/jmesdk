package com.jme3.gde.core.scene.vegetation;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.material.Material;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.InstancedGeometry;
import com.jme3.scene.shape.Box;
import com.jme3.scene.vegetation.VegetationInstancedNode;
import com.jme3.scene.vegetation.VegetationType;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/** Real mesh collision/filtering, mixed brush types, spatial spacing and exact persistence/undo. */
public final class VegetationStrokeSmoke {
    public static void main(String[] args) throws Exception {
        DesktopAssetManager assets = new DesktopAssetManager(true);
        Node root = new Node("Ordinary level");
        root.setUserData(VegetationType.SURFACE_TAG, "ground");
        Material material = new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md");
        Geometry floor = new Geometry("Mesh surface", new Box(64, .5f, 64));
        floor.setMaterial(material);
        root.attachChild(floor);
        Geometry model = new Geometry("Prototype", new Box(.2f, 1, .2f));
        model.setMaterial(material);
        List<VegetationStroke.BrushType> brushes = new ArrayList<>();
        for (String name : List.of("Tree", "Grass")) {
            var type = VegetationType.defaults(name, "Models/" + name + ".j3o")
                    .withSettings(.15f, 1.5f, .8f, 1.2f, 0, 45, -1, 10, true, false, true, "ground");
            brushes.add(VegetationStroke.BrushType.prepare(type, "Vegetation/" + name + ".j3v", model));
        }
        check(material.getParam("UseInstancing") == null || !Boolean.TRUE.equals(material.getParamValue("UseInstancing")),
                "Brush preparation mutated the source material");
        int[] changes = {0};
        VegetationStroke stroke = new VegetationStroke(root, brushes, 8, 12345, () -> changes[0]++);
        stroke.dab(new Vector3f(0, .5f, 0), 8, 1);
        stroke.dab(new Vector3f(0, .5f, 0), 8, 1);
        List<VegetationInstancedNode> collections = collections(root);
        check(collections.size() >= 4, "All type instances were put into one global collection");
        var copiedScene = root.clone(true);
        com.jme3.gde.core.scene.SceneCopyIdentity.renew(copiedScene);
        var originalNamespaces = new java.util.HashSet<String>();
        collections.forEach(value -> originalNamespaces.add(value.getCollectionId()));
        for (var value : collections(copiedScene)) {
            check(!originalNamespaces.contains(value.getCollectionId()), "An intentional duplicate reused a collection namespace");
        }
        var transforms = new IdentityHashMap<Spatial, com.jme3.math.Transform>();
        var allIds = new java.util.HashSet<String>();
        for (var brush : brushes) {
            List<Spatial> sources = new ArrayList<>();
            for (VegetationInstancedNode collection : collections) {
                if (!collection.getType().getId().equals(brush.type().getId())) {
                    continue;
                }
                for (Spatial child : collection.getChildren()) {
                    if (!(child instanceof InstancedGeometry)) {
                        sources.add(child);
                    }
                }
            }
            check(sources.size() > 5, "A selected brush type was not painted");
            for (int i = 0; i < sources.size(); i++) {
                Spatial source = sources.get(i);
                check(Math.abs(source.getWorldTranslation().y - .5f) < .001f, "Vegetation used an existing plant as its surface");
                check(source.getWorldRotation().mult(Vector3f.UNIT_Y).distance(Vector3f.UNIT_Y) < .001f, "Flat-surface alignment failed");
                check(allIds.add(source.getUserData(VegetationInstancedNode.INSTANCE_ID)), "Duplicate placement ID");
                transforms.put(source, source.getWorldTransform().clone());
                for (int j = 0; j < i; j++) {
                    Vector3f other = sources.get(j).getWorldTranslation();
                    double dx = source.getWorldTranslation().x - other.x;
                    double dz = source.getWorldTranslation().z - other.z;
                    check(dx * dx + dz * dz >= 2.25 - .0001, "Minimum spacing was violated across a collection boundary");
                }
            }
        }
        check(transforms.size() == stroke.getPlacementCount(), "Stroke count includes generated packets");
        int countBeforeFailure = root.getQuantity();
        try {
            stroke.dab(new Vector3f(), 100, 1);
            throw new AssertionError("Unbounded brush candidates accepted");
        } catch (IllegalArgumentException expected) {
            check(root.getQuantity() == countBeforeFailure, "Rejected dab partially changed collections");
        }
        stroke.sceneUndo();
        check(root.getQuantity() == 1 && root.getChild(0) == floor, "Undo left behind empty collections");
        stroke.sceneRedo();
        for (var entry : transforms.entrySet()) {
            check(entry.getKey().getWorldTransform().equals(entry.getValue()), "Redo changed a random transform");
        }
        check(changes[0] == 4, "Stroke/undo/redo dirty notifications missing");
        var wrongTag = brushes.get(0).type().withSettings(.15f, 1, 1, 1, 0, 45, -1, 10, true, false, true, "roof");
        VegetationStroke rejected = new VegetationStroke(root,
                List.of(VegetationStroke.BrushType.prepare(wrongTag, "Vegetation/Tree.j3v", model)), 8, 5, () -> { });
        rejected.dab(new Vector3f(0, .5f, 0), 8, 1);
        check(rejected.isEmpty(), "Surface tag filter failed");
        var terrainOnly = wrongTag.withSettings(.15f, 1, 1, 1, 0, 45, -1, 10, true, true, false, "");
        VegetationStroke terrainFiltered = new VegetationStroke(root,
                List.of(VegetationStroke.BrushType.prepare(terrainOnly, "Vegetation/Tree.j3v", model)), 8, 5, () -> { });
        terrainFiltered.dab(new Vector3f(0, .5f, 0), 8, 1);
        check(terrainFiltered.isEmpty(), "Terrain-only filter accepted a mesh surface");
        var typeIds = new java.util.HashSet<String>();
        brushes.forEach(brush -> typeIds.add(brush.type().getId()));
        floor.setLocalTranslation(0, 2, 0);
        root.updateGeometricState();
        Spatial nonuniform = transforms.keySet().iterator().next();
        nonuniform.setLocalScale(1, 2, 3);
        root.updateGeometricState();
        transforms.put(nonuniform, nonuniform.getWorldTransform().clone());
        var reproject = VegetationSelectionEdit.prepare(root, typeIds, new Vector3f(), 8,
                VegetationSelectionEdit.Mode.REPROJECT, () -> { });
        check(reproject.getPlacementCount() == stroke.getPlacementCount(), "Reprojection missed placements");
        reproject.sceneRedo();
        for (Spatial source : transforms.keySet()) {
            check(Math.abs(source.getWorldTranslation().y - 2.5f) < .001f, "Reprojection did not follow the moved surface");
            check(source.getWorldScale().equals(transforms.get(source).getScale()), "Reprojection changed random scale");
        }
        reproject.sceneUndo();
        for (var entry : transforms.entrySet()) {
            check(entry.getKey().getWorldTransform().equals(entry.getValue()), "Reprojection undo was not exact");
        }
        floor.setLocalTranslation(0, 0, 0);
        root.updateGeometricState();
        var convert = VegetationSelectionEdit.prepare(root, typeIds, new Vector3f(), 8,
                VegetationSelectionEdit.Mode.CONVERT, () -> { });
        convert.sceneRedo();
        int interactive = 0;
        for (Spatial child : root.getChildren()) {
            if (child.getUserData("jme.vegetation.convertedFrom") != null) {
                interactive++;
                child.depthFirstTraversal(spatial -> {
                    if (spatial instanceof Geometry geometry) {
                        check(!geometry.isGrouped(), "Interactive copy retained its generated group association");
                        check(!Boolean.TRUE.equals(geometry.getMaterial().getParamValue("UseInstancing")), "Interactive copy still requires instance attributes");
                    }
                });
            }
        }
        check(interactive == stroke.getPlacementCount(), "Interaction conversion count differs");
        check(collections.stream().mapToInt(VegetationInstancedNode::getPlacementCount).sum() == 0, "Converted originals still render in their collections");
        convert.sceneUndo();
        for (var entry : transforms.entrySet()) {
            check(entry.getKey().getWorldTransform().equals(entry.getValue()), "Conversion undo changed original transforms");
            check(entry.getKey().getParent() instanceof VegetationInstancedNode, "Conversion undo lost the collection");
        }
        var erase = VegetationSelectionEdit.prepare(root, java.util.Set.of(brushes.get(0).type().getId()), new Vector3f(), 8,
                VegetationSelectionEdit.Mode.ERASE, () -> { });
        erase.sceneRedo();
        check(collections.stream().filter(value -> value.getType().getId().equals(brushes.get(0).type().getId()))
                .mapToInt(VegetationInstancedNode::getPlacementCount).sum() == 0, "Erase missed the selected type");
        check(collections.stream().filter(value -> value.getType().getId().equals(brushes.get(1).type().getId()))
                .mapToInt(VegetationInstancedNode::getPlacementCount).sum() > 0, "Erase removed an unselected type");
        erase.sceneUndo();
        java.nio.file.Path typeRoot = java.nio.file.Files.createTempDirectory(java.nio.file.Path.of(args[0]), "vegetation-type-");
        VegetationTypeStorage.save(typeRoot, "Vegetation/Tree.j3v", brushes.get(0).type());
        var loadedType = VegetationTypeStorage.load(typeRoot, "Vegetation/Tree.j3v");
        check(loadedType.getId().equals(brushes.get(0).type().getId()) && loadedType.getMinimumSpacing() == 1.5f,
                "Type asset identity/settings did not persist");
        try {
            VegetationTypeStorage.save(typeRoot, "Vegetation/Tree.j3v", brushes.get(1).type());
            throw new AssertionError("A different type overwrote an existing type asset");
        } catch (java.io.IOException expected) {
            check(VegetationTypeStorage.load(typeRoot, "Vegetation/Tree.j3v").getId().equals(loadedType.getId()), "Failed type save corrupted the old file");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        BinaryExporter.getInstance().save(root, bytes);
        BinaryImporter importer = new BinaryImporter();
        importer.setAssetManager(assets);
        importer.setFailOnReadError(true);
        Node restored = (Node) importer.load(bytes.toByteArray());
        int savedCount = collections(restored).stream().mapToInt(VegetationInstancedNode::getPlacementCount).sum();
        check(savedCount == stroke.getPlacementCount(), "Persisted vegetation placement count changed");
        System.out.println("VEGETATION_STROKE_PASS mixed-types local-collections surface-filters spacing stable-ids reproject convert erase exact-undo type-assets persistence count=" + savedCount);
    }

    private static List<VegetationInstancedNode> collections(Node root) {
        List<VegetationInstancedNode> result = new ArrayList<>();
        root.depthFirstTraversal(spatial -> {
            if (spatial instanceof VegetationInstancedNode collection) {
                result.add(collection);
            }
        });
        return result;
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
