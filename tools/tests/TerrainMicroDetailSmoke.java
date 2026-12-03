package com.jme3.gde.terraineditor;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.material.Material;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;
import javax.imageio.ImageIO;

/** Standalone CPU/image/persistence/undo checks; never starts SDK. */
public final class TerrainMicroDetailSmoke {
    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(root);
        TerrainMicroDetailGenerator.Result first = null;
        for (var profile : TerrainMicroDetailGenerator.Profile.values()) {
            var options = new TerrainMicroDetailGenerator.Options(profile, 128, 13, .5f, .025f, .002f, .8f, true);
            var result = TerrainMicroDetailGenerator.generate(options, () -> false);
            var repeat = TerrainMicroDetailGenerator.generate(options, () -> false);
            int minimum = 65535;
            int maximum = 0;
            for (int y = 0; y < 128; y++) {
                for (int x = 0; x < 128; x++) {
                    int height = result.height().getRaster().getSample(x, y, 0);
                    minimum = Math.min(minimum, height);
                    maximum = Math.max(maximum, height);
                    check(result.detail().getRGB(x, y) == repeat.detail().getRGB(x, y), "Seed must be deterministic");
                    int normal = result.detail().getRGB(x, y);
                    check((normal & 255) >= 128, "Normal must remain in upper hemisphere");
                }
            }
            check(maximum - minimum > 10000, "Profile must have height variation: " + profile);
            Path folder = result.save(root);
            var restored = ImageIO.read(folder.resolve("height-16.png").toFile());
            check(restored.getSampleModel().getSampleSize(0) == 16, "Height PNG must retain 16 bits");
            check(restored.getRaster().getSample(51, 79, 0) == result.height().getRaster().getSample(51, 79, 0), "Height PNG roundtrip");
            if (first == null) {
                first = result;
            }
        }
        try {
            TerrainMicroDetailGenerator.generate(first.options(), () -> true);
            throw new AssertionError("Cancellation ignored");
        } catch (CancellationException expected) {
            // Worker cancellation must not publish files.
        }
        var flat = TerrainMicroDetailGenerator.generate(new TerrainMicroDetailGenerator.Options(
                TerrainMicroDetailGenerator.Profile.SOIL, 128, 13, .5f, .025f, 0, .8f, true), () -> false);
        check((flat.detail().getRGB(19, 37) & 0xffffff) == 0x8080ff, "Zero amplitude must have flat normals");
        DesktopAssetManager assets = new DesktopAssetManager(true);
        assets.registerLocator(root.toString(), FileLocator.class);
        Path folder = first.save(root);
        var saved = TerrainMicroDetailTool.prepare(assets, root, folder, first.options(), true);
        for (String definition : new String[]{"PBRTerrain", "AdvancedPBRTerrain"}) {
            Material material = new Material(assets, "Common/MatDefs/Terrain/" + definition + ".j3md");
            material.setBoolean("TerrainWorldMapping", true);
            material.setBoolean("TerrainSurfaceFeatures", true);
            material.setFloat("WorldTileSize_0", 3f);
            material.setFloat("WorldTileSize_1", 4f);
            TerrainMaterialSettingsEdit edit = new TerrainMaterialSettingsEdit(material,
                    candidate -> TerrainMicroDetailTool.configure(candidate, 0, assets, root, saved), () -> { });
            edit.sceneRedo();
            check(TerrainMaterialSupport.texture(material, "DetailMap_0") != null, "Missing detail map");
            check(TerrainMaterialSupport.texture(material, "HeightMap_0") != null, "Missing POM map");
            check(Float.valueOf(6f).equals(material.getParamValue("HeightMapTiling_0")), "Height/detail frequencies must match");
            check(!Boolean.TRUE.equals(material.getParamValue("TerrainDetailPreservation")), "Do not implicitly enable global feature");
            var bytes = new ByteArrayOutputStream();
            BinaryExporter.getInstance().save(material, bytes);
            var importer = new BinaryImporter();
            importer.setAssetManager(assets);
            Material loaded = (Material) importer.load(new ByteArrayInputStream(bytes.toByteArray()));
            check(TerrainMaterialSupport.texture(loaded, "DetailMap_0") != null, "J3O detail map restoration");
            check(TerrainMaterialSupport.texture(loaded, "HeightMap_0") != null, "J3O height map restoration");
            edit.sceneUndo();
            check(material.getParam("DetailMap_0") == null && material.getParam("HeightMap_0") == null, "Undo must restore original slots");
            check(Float.valueOf(4f).equals(material.getParamValue("WorldTileSize_1")), "Other layer changed");
            edit.sceneRedo();
            check(TerrainMaterialSupport.texture(material, "DetailMap_0") != null, "Redo must restore generated references");
            TerrainMaterialSupport.setTexture(material, "DetailMap_1", saved.detailTexture());
            TerrainMaterialSupport.setTexture(material, "DetailMap_0", null);
            check(TerrainMaterialSupport.texture(material, "DetailMap_1") != null, "Removing detail must preserve other array layers");
            check(material.getParam("DetailMap_0") == null, "Detail map removal failed");
        }
        Material incompatible = new Material(assets, "Common/MatDefs/Terrain/AdvancedPBRTerrain.j3md");
        incompatible.setBoolean("TerrainWorldMapping", true);
        incompatible.setBoolean("TerrainSurfaceFeatures", true);
        var image = new com.jme3.texture.Image(com.jme3.texture.Image.Format.RGBA8, 8, 8,
                com.jme3.util.BufferUtils.createByteBuffer(8 * 8 * 4), com.jme3.texture.image.ColorSpace.Linear);
        TerrainMaterialSupport.setTexture(incompatible, "HeightMap_1", new com.jme3.texture.Texture2D(image));
        Object beforeArray = incompatible.getParamValue("HeightTextureArray");
        try {
            new TerrainMaterialSettingsEdit(incompatible,
                    candidate -> TerrainMicroDetailTool.configure(candidate, 0, assets, root, saved), () -> { });
            throw new AssertionError("Incompatible height arrays must be rejected");
        } catch (IllegalArgumentException expected) {
            check(incompatible.getParamValue("HeightTextureArray") == beforeArray, "Failed apply changed original height array");
            check(incompatible.getParam("DetailMap_0") == null, "Failed apply partially bound detail map");
        }
        System.out.println("TERRAIN_MICRO_DETAIL_PASS profiles4 deterministic cancel flat PNG16 ordinary/array POM persistence undo/redo");
    }
}
