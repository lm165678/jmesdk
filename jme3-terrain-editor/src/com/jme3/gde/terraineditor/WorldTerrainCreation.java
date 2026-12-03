package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.material.Material;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldFileStore;
import com.jme3.scene.world.WorldNode;
import com.jme3.scene.world.WorldObject;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.Texture;
import com.jme3.texture.image.ColorSpace;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javax.imageio.ImageIO;
import org.openide.filesystems.FileUtil;

/**
 * Worker-only bounded-memory terrain world creation. The entry is published after
 * all tiles; creation does not open a scene or attach all tiles. Uses existing
 * terrain materials without changing shared lighting. LOD/neighbours and collision
 * belong to activation services, not camera references serialized into tile files.
 * <pre>{@code
 * // 第一步：在 EDT 收集设置，交给工作线程；默认 4x4，每块跨度256、256个网格。
 * WorldTerrainCreation.Settings options = WorldTerrainCreation.Settings.defaults();
 * // 第二步：工作线程逐块创建，支持进度与取消；不同时保留全部网格。
 * WorldNode saved = WorldTerrainCreation.create(assets, "Worlds/Test.j3o", options,
 *         cancelled::get, completedTiles -> progress.progress(completedTiles));
 * // 第三步：成功后回 EDT 打开世界编辑器，再框选加载；不直接打开内部J3O。
 * // 取消/失败不发布入口；生成的未引用资源留待显式清理，不删除用户已有文件。
 * }</pre>
 */
public final class WorldTerrainCreation {
    private WorldTerrainCreation() {
    }

    /**
     * Independent world coverage and per-tile detail. Span is in world units;
     * spacing = tileSpan / quads. The legacy material flag defaults to false.
     * See the class example for worker, progress and cancellation requirements.
     */
    public record Settings(int tilesPerSide, int quads, int patchQuads, float tileSpan,
            int weightResolution, boolean legacyMaterial) {
        public Settings {
            if (tilesPerSide < 1 || tilesPerSide > 128 || !powerOfTwo(quads, 32, 2048)
                    || !powerOfTwo(patchQuads, 16, 256) || patchQuads >= quads
                    || !Float.isFinite(tileSpan) || tileSpan <= 0
                    || !powerOfTwo(weightResolution, 32, 4096)) {
                throw new IllegalArgumentException("Invalid terrain world settings");
            }
        }

        public static Settings defaults() {
            return new Settings(4, 256, 64, 256, 256, false);
        }
    }

    private static boolean powerOfTwo(int value, int min, int max) {
        return value >= min && value <= max && (value & (value - 1)) == 0;
    }

    public static WorldNode create(ProjectAssetManager assets, String entryKey, Settings settings,
            BooleanSupplier cancelled, IntConsumer progress) throws IOException {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(cancelled, "cancelled");
        Objects.requireNonNull(progress, "progress");
        new WorldObject("entry", entryKey, 0, 0, 0, 0);
        java.io.File assetDirectory = FileUtil.toFile(assets.getAssetFolder());
        if (assetDirectory == null) {
            throw new IOException("World creation requires a local project asset folder");
        }
        Path root = assetDirectory.toPath().toRealPath();
        String name = Path.of(entryKey).getFileName().toString();
        WorldNode plan = new WorldNode(name, settings.tileSpan());
        plan.setUserData("jme.world.terrain.tilesPerSide", settings.tilesPerSide());
        plan.setUserData("jme.world.terrain.quads", settings.quads());
        for (int z = 0; z < settings.tilesPerSide(); z++) {
            for (int x = 0; x < settings.tilesPerSide(); x++) {
                String id = "terrain-" + x + "-" + z;
                // A shared edge alone does not demand a second terrain tile.
                plan.addObject(new WorldObject(id, "pending/" + id + ".j3o",
                        (double) x * settings.tileSpan(), (double) z * settings.tileSpan(),
                        Math.nextDown((double) (x + 1) * settings.tileSpan()),
                        Math.nextDown((double) (z + 1) * settings.tileSpan()),
                        (settings.quads() + 1L) * (settings.quads() + 1L) * 192
                        + settings.weightResolution() * (long) settings.weightResolution() * 32));
            }
        }
        WorldFileStore store = new WorldFileStore(assets, root);
        Texture base = TerrainTemplate.defaultSurface(assets);
        Material prototype = new Material(assets, settings.legacyMaterial()
                ? "Common/MatDefs/Terrain/TerrainLighting.j3md" : "Common/MatDefs/Terrain/PBRTerrain.j3md");
        if (settings.legacyMaterial()) {
            prototype.setTexture("DiffuseMap", base);
            prototype.setFloat("DiffuseMap_0_scale", settings.tileSpan() / 4);
            prototype.setFloat("Shininess", 32);
        } else {
            prototype.setTexture("AlbedoMap_0", base);
            prototype.setFloat("AlbedoMap_0_scale", settings.tileSpan() / 4);
            prototype.setFloat("Roughness_0", .85f);
            prototype.setFloat("Metallic_0", 0);
            prototype.setBoolean("TerrainSurfaceFeatures", true);
            prototype.setBoolean("TerrainWorldMapping", true);
            prototype.setBoolean("useTriPlanarMapping", true);
            prototype.setFloat("WorldTileSize_0", 4);
        }
        plan.setUserData(WorldTerrainRegionEdit.PROFILE, prototype);
        plan.setUserData(WorldTerrainRegionEdit.PATCH, settings.patchQuads());
        plan.setUserData(WorldTerrainRegionEdit.WEIGHTS, settings.weightResolution());
        plan.setUserData(WorldTerrainRegionEdit.Y_SCALE, 1f);
        plan.setUserData(WorldTerrainRegionEdit.Y_ORIGIN, 0f);
        Path weights = root.resolve(entryKey + ".world-data/initial-weights").resolve(plan.getWorldId());
        Files.createDirectories(weights);
        int[] completed = {0};
        return store.create(entryKey, plan, descriptor -> {
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                throw new IOException("World creation cancelled");
            }
            int x = (int) Math.round(descriptor.getMinX() / settings.tileSpan());
            int z = (int) Math.round(descriptor.getMinZ() / settings.tileSpan());
            TerrainQuad terrain = new TerrainQuad(descriptor.getId(), settings.patchQuads() + 1,
                    settings.quads() + 1, new float[(settings.quads() + 1) * (settings.quads() + 1)]);
            float spacing = settings.tileSpan() / settings.quads();
            terrain.setLocalScale(spacing, 1, spacing);
            terrain.setLocalTranslation((x + .5f) * settings.tileSpan(), 0, (z + .5f) * settings.tileSpan());
            terrain.setUserData("jme.world.terrain.x", x);
            terrain.setUserData("jme.world.terrain.z", z);
            terrain.setUserData("jme.world.terrain.span", settings.tileSpan());
            Material material = prototype.clone();
            for (int channel = 0; channel < 3; channel++) {
                BufferedImage image = new BufferedImage(settings.weightResolution(), settings.weightResolution(),
                        BufferedImage.TYPE_INT_ARGB);
                if (channel == 0) {
                    for (int row = 0; row < image.getHeight(); row++) {
                        for (int column = 0; column < image.getWidth(); column++) {
                            image.setRGB(column, row, 0x00ff0000);
                        }
                    }
                }
                Path target = weights.resolve(descriptor.getId() + "-" + channel + ".png");
                if (!ImageIO.write(image, "png", target.toFile())) {
                    throw new IOException("No PNG writer for terrain weights");
                }
                Texture texture = assets.loadTexture(new com.jme3.asset.TextureKey(
                        root.relativize(target).toString().replace('\\', '/'), false));
                texture.getImage().setColorSpace(ColorSpace.Linear);
                material.setTexture(channel == 0 ? "AlphaMap" : "AlphaMap_" + channel, texture);
                assets.deleteFromCache(texture.getKey());
            }
            terrain.setMaterial(material);
            WorldContent payload = new WorldContent(plan.getWorldId(), descriptor.getId());
            payload.setUserData("jme.world.bounds.auto", true);
            payload.attachChild(terrain);
            progress.accept(++completed[0]);
            return payload;
        });
    }
}
