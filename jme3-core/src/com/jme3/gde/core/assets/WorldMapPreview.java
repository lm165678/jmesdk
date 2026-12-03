package com.jme3.gde.core.assets;

import com.jme3.math.Vector2f;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.world.WorldNode;
import com.jme3.terrain.geomipmap.TerrainQuad;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Scene-thread bounded height-preview cache. Published images never change and retain no scene objects. */
final class WorldMapPreview {
    record Tile(double x0, double z0, double x1, double z1, BufferedImage image) { }
    private record Cached(long revision, BufferedImage image) { }
    private final Map<TerrainQuad, Cached> sampled = new WeakHashMap<>();
    private final Map<String, Tile> retained = new LinkedHashMap<>();

    List<Tile> capture(WorldNode world, long revision) {
        java.util.Set<String> owners = new java.util.HashSet<>();
        for (var object : world.getObjects()) {
            owners.add(object.getId());
        }
        retained.keySet().removeIf(key -> owners.stream().noneMatch(id -> key.startsWith(id + "\u0000")));
        int[] budget = {2};
        visit(world, world, revision, budget);
        while (retained.size() > 256) {
            retained.remove(retained.keySet().iterator().next());
        }
        return List.copyOf(retained.values());
    }

    private void visit(Spatial spatial, WorldNode world, long revision, int[] budget) {
        if (spatial instanceof TerrainQuad terrain) {
            Cached cached = sampled.get(terrain);
            if ((cached == null || cached.revision != revision) && budget[0] > 0) {
                budget[0]--;
                cached = new Cached(revision, image(terrain));
                sampled.put(terrain, cached);
            }
            if (cached != null) {
                var center = world.worldToLocal(terrain.getWorldTranslation(), null);
                double half = (terrain.getTerrainSize() - 1) * .5;
                double sx = terrain.getWorldScale().x / world.getWorldScale().x;
                double sz = terrain.getWorldScale().z / world.getWorldScale().z;
                Spatial owner = terrain;
                while (owner != null && !(owner instanceof com.jme3.scene.world.WorldContent)) {
                    owner = owner.getParent();
                }
                String ownerId = owner instanceof com.jme3.scene.world.WorldContent content
                        ? content.getObjectId() : "inline";
                String key = ownerId + "\u0000" + terrain.getName();
                retained.put(key, new Tile((center.x - half * sx) / world.getCellSize(),
                        (center.z - half * sz) / world.getCellSize(),
                        (center.x + half * sx) / world.getCellSize(),
                        (center.z + half * sz) / world.getCellSize(), cached.image));
            }
        } else if (spatial instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                visit(child, world, revision, budget);
            }
        }
    }

    private static BufferedImage image(TerrainQuad terrain) {
        int size = 48;
        float[] heights = new float[size * size];
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        float span = terrain.getTerrainSize() - 1;
        Vector2f point = new Vector2f();
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                point.set((x / (size - 1f) - .5f) * span * terrain.getWorldScale().x,
                        (z / (size - 1f) - .5f) * span * terrain.getWorldScale().z);
                float height = terrain.getHeightmapHeight(point);
                heights[z * size + x] = Float.isFinite(height) ? height : 0;
                min = Math.min(min, heights[z * size + x]);
                max = Math.max(max, heights[z * size + x]);
            }
        }
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        float range = Math.max(.001f, max - min);
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                float h = (heights[z * size + x] - min) / range;
                float dx = heights[z * size + Math.min(size - 1, x + 1)] - heights[z * size + Math.max(0, x - 1)];
                float dz = heights[Math.min(size - 1, z + 1) * size + x] - heights[Math.max(0, z - 1) * size + x];
                float light = Math.max(.3f, Math.min(1.2f, .8f + (dx - dz) / range * 3));
                int r = Math.min(255, (int) ((60 + 95 * h) * light));
                int g = Math.min(255, (int) ((90 + 85 * h) * light));
                int b = Math.min(255, (int) ((48 + 85 * h) * light));
                image.setRGB(x, z, (r << 16) | (g << 8) | b);
            }
        }
        return image;
    }
}
