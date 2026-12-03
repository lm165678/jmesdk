package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.assets.RootLockingFileLocator;
import com.jme3.math.Vector3f;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldNode;
import com.jme3.scene.world.WorldObject;
import com.jme3.scene.world.WorldSpatialIndex;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.Texture;
import com.jme3.texture.image.ColorSpace;
import com.jme3.texture.image.ImageRaster;
import com.jme3.texture.plugins.AWTLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.openide.filesystems.LocalFileSystem;

/** Real generated world/terrain/assets test, without building or launching the SDK. */
public final class WorldTerrainCreationSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output);
        Path project = Files.createTempDirectory(output, "world-project-");
        LocalFileSystem filesystem = new LocalFileSystem();
        filesystem.setRootDirectory(project.toFile());
        ProjectAssetManager assets = new ProjectAssetManager(filesystem.getRoot());
        assets.registerLocator(project.toString(), RootLockingFileLocator.class);
        assets.registerLoader(AWTLoader.class, "png");
        AtomicInteger completed = new AtomicInteger();
        WorldTerrainCreation.Settings settings = new WorldTerrainCreation.Settings(2, 64, 16, 128, 64, false);
        WorldNode world = WorldTerrainCreation.create(assets, "Worlds/Test.j3o", settings,
                () -> false, completed::set);
        check(completed.get() == 4, "Tile generation progress");
        check(world.getObjects().size() == 4, "Tile index");
        check(world.getQuantity() == 0, "Creation eagerly attached all tiles");
        WorldSpatialIndex index = new WorldSpatialIndex(world);
        check(index.rectangle(0, 0, 0, 0).size() == 1, "A shared edge loaded extra tiles");
        for (WorldObject descriptor : world.getObjects()) {
            WorldContent content = WorldContent.load(assets, descriptor.getAsset(), world.getWorldId(), descriptor.getId());
            TerrainQuad terrain = (TerrainQuad) content.getChild(0);
            content.updateGeometricState();
            check(terrain.getTotalSize() == 65, "Terrain height resolution");
            check(terrain.getPatchSize() == 17, "Terrain patch resolution");
            check(terrain.getLocalScale().equals(new Vector3f(2, 1, 2)), "Vertex spacing");
            check(Math.abs(terrain.getWorldTranslation().x - descriptor.getMinX() - 64) < .001,
                    "Tile world placement");
            check(terrain.getMaterial().getMaterialDef().getAssetName().endsWith("/PBRTerrain.j3md"), "Default surface");
            check(Boolean.TRUE.equals(terrain.getMaterial().getParamValue("TerrainWorldMapping")), "Continuous world mapping");
            for (int channel = 0; channel < 3; channel++) {
                Texture weights = (Texture) terrain.getMaterial().getParamValue(channel == 0 ? "AlphaMap" : "AlphaMap_" + channel);
                check(weights.getKey().getName().startsWith("Worlds/Test.j3o.world-data/"), "World weights escaped private storage");
                check(weights.getImage().getColorSpace() == ColorSpace.Linear, "Weight map linear space");
                com.jme3.math.ColorRGBA pixel = ImageRaster.create(weights.getImage()).getPixel(0, 0);
                check(Math.abs(pixel.r - (channel == 0 ? 1 : 0)) < .001
                        && pixel.g == 0 && pixel.b == 0 && pixel.a == 0, "Initial layer weights");
            }
        }
        try {
            WorldTerrainCreation.create(assets, "Worlds/Cancelled.j3o", settings, () -> true, ignored -> { });
            throw new AssertionError("Cancellation ignored");
        } catch (java.io.IOException expected) {
            check(!Files.exists(project.resolve("Worlds/Cancelled.j3o")), "Cancelled creation published its entry");
        }
        ProjectAssetManager reopened = new ProjectAssetManager(filesystem.getRoot());
        reopened.registerLocator(project.toString(), RootLockingFileLocator.class);
        reopened.registerLoader(AWTLoader.class, "png");
        WorldNode freshEntry = WorldNode.load(reopened, "Worlds/Test.j3o");
        WorldObject first = freshEntry.getObjects().get(0);
        TerrainQuad freshTile = (TerrainQuad) WorldContent.load(reopened, first.getAsset(), freshEntry.getWorldId(), first.getId()).getChild(0);
        Texture freshWeights = (Texture) freshTile.getMaterial().getParamValue("AlphaMap");
        check(freshWeights.getImage().getColorSpace() == ColorSpace.Linear, "Fresh manager decoded coverage as sRGB");
        check(reopened.getFromCache(freshWeights.getKey()) == null, "Private decoded weights remained pinned by shared asset cache");
        System.out.println("WORLD_TERRAIN_CREATION_PASS tiles=4 resolution=65 spacing=2 private-linear-weights");
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
