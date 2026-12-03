package com.jme3.gde.terraineditor;

import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.image.ImageRaster;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sparse, scene-thread terrain editing transaction spanning all loaded tiles.
 * Plans every dab before mutation, uses stable grid samples and stores exact before/after
 * values for undo, including all shared-edge copies. No shader/material lighting is changed.
 * 第一步：开始笔画时创建事务；第二步：场景线程多次 dab；第三步：结束时将
 * undo/redo 作为一个编辑记录保存。普通场景与世界地块共用此内核；调用方必须先确认
 * 世界范围已完整加载。单笔最多一百万采样，超出时结束笔画后再继续。
 */
public final class TerrainBrushStroke {
    public enum Mode { RAISE, SMOOTH, FLATTEN, SLOPE, NOISE, STAMP, PAINT, AUTOMATERIAL }
    private static final int LIMIT = 1_000_000;
    private final Map<TerrainQuad, Map<Integer, HeightChange>> heights = new IdentityHashMap<>();
    private final Map<Image, Map<Integer, PixelChange>> pixels = new IdentityHashMap<>();
    private int samples;

    public boolean isEmpty() {
        return samples == 0;
    }

    public int getChangedSampleCount() {
        return samples;
    }

    public void dab(Spatial root, Vector3f center, float radius, float strength, Mode mode,
            int layer, TerrainBrushSettings settings) {
        if (!Float.isFinite(radius) || radius <= 0 || !Float.isFinite(strength) || strength == 0
                || !Float.isFinite(center.x) || !Float.isFinite(center.y) || !Float.isFinite(center.z)) {
            return;
        }
        List<Tile> tiles = new ArrayList<>();
        collect(root, tiles);
        List<HeightChange> planned = new ArrayList<>();
        List<PixelChange> painted = new ArrayList<>();
        Map<Point, Float> shared = new HashMap<>();
        Map<Image, TerrainQuad> weightOwners = new IdentityHashMap<>();
        Material palette = null;
        for (Tile tile : tiles) {
            if (center.x + radius < tile.minX || center.x - radius > tile.maxX
                    || center.z + radius < tile.minZ || center.z - radius > tile.maxZ) {
                continue;
            }
            if (mode == Mode.PAINT || mode == Mode.AUTOMATERIAL) {
                if (palette != null && !samePalette(palette, tile.terrain.getMaterial())) {
                    throw new IllegalArgumentException(TerrainMessages.text("differentPalettes"));
                }
                palette = tile.terrain.getMaterial();
                paint(tile, tiles, center, radius, strength, mode, layer, settings, painted, weightOwners);
            } else {
                int x0 = Math.max(0, (int) Math.ceil((center.x - radius - tile.minX) / tile.dx));
                int z0 = Math.max(0, (int) Math.ceil((center.z - radius - tile.minZ) / tile.dz));
                int x1 = Math.min(tile.n, (int) Math.floor((center.x + radius - tile.minX) / tile.dx));
                int z1 = Math.min(tile.n, (int) Math.floor((center.z + radius - tile.minZ) / tile.dz));
                if ((long) (x1 - x0 + 1) * (z1 - z0 + 1) > LIMIT) {
                    throw new IllegalStateException(TerrainMessages.text("strokeLimit"));
                }
                for (int z = z0; z <= z1; z++) {
                    for (int x = x0; x <= x1; x++) {
                        float wx = tile.minX + x * tile.dx;
                        float wz = tile.minZ + z * tile.dz;
                        Vector2f local = tile.local(wx, wz);
                        float old = tile.terrain.getHeightmapHeight(local);
                        float y = old * tile.dy + tile.y;
                        float step = Math.min(tile.dx, tile.dz);
                        float slope = slope(tiles, wx, wz, step);
                        Point key = new Point(wx, wz);
                        Float previous = shared.putIfAbsent(key, y);
                        if (previous != null && Math.abs(previous - y) > .0001f) {
                            throw new IllegalStateException(TerrainMessages.text("unequalEdges"));
                        }
                        float amount = settings.coverage(wx - center.x, wz - center.z, radius, y, slope);
                        if (amount <= 0) {
                            continue;
                        }
                        float next;
                        float blend = Math.min(1, Math.abs(strength) * amount);
                        switch (mode) {
                            case RAISE -> next = y + strength * amount;
                            case NOISE -> {
                                int hash = Float.floatToIntBits(wx) * 73856093 ^ Float.floatToIntBits(wz) * 19349663;
                                hash ^= hash >>> 13;
                                next = y + strength * amount * ((hash & 65535) / 32767.5f - 1);
                            }
                            case FLATTEN -> next = y + (settings.targetHeight() - y) * blend;
                            case SLOPE -> {
                                double direction = Math.toRadians(settings.slopeDirection());
                                double distance = (wx - center.x) * Math.cos(direction) + (wz - center.z) * Math.sin(direction);
                                float plane = (float) (settings.targetHeight() + distance * Math.tan(Math.toRadians(settings.slopeAngle())));
                                next = y + (plane - y) * blend;
                            }
                            case STAMP -> next = y + (settings.targetHeight() + strength * amount - y) * amount;
                            case SMOOTH -> {
                                float sum = 0;
                                int count = 0;
                                for (int az = -1; az <= 1; az++) {
                                    for (int ax = -1; ax <= 1; ax++) {
                                        float value = height(tiles, wx + ax * step, wz + az * step);
                                        if (Float.isFinite(value)) {
                                            sum += value;
                                            count++;
                                        }
                                    }
                                }
                                next = count == 0 ? y : y + (sum / count - y) * blend;
                            }
                            default -> throw new IllegalArgumentException("Unknown height brush");
                        }
                        if (!Float.isFinite(next)) {
                            throw new IllegalArgumentException("Non-finite brush height");
                        }
                        if (next != y) {
                            planned.add(new HeightChange(tile.terrain, z * (tile.n + 1) + x, local, old,
                                    (next - tile.y) / tile.dy));
                        }
                    }
                }
            }
        }
        if ((long) samples + planned.size() + painted.size() > LIMIT) {
            throw new IllegalStateException(TerrainMessages.text("strokeLimit"));
        }
        for (HeightChange change : planned) {
            Map<Integer, HeightChange> changes = heights.computeIfAbsent(change.terrain, unused -> new LinkedHashMap<>());
            HeightChange existing = changes.get(change.index);
            if (existing == null) {
                changes.put(change.index, change);
                samples++;
            } else {
                existing.after = change.after;
            }
        }
        for (PixelChange change : painted) {
            Map<Integer, PixelChange> changes = pixels.computeIfAbsent(change.image, unused -> new LinkedHashMap<>());
            PixelChange existing = changes.get(change.index);
            if (existing == null) {
                changes.put(change.index, change);
                samples++;
            } else {
                existing.after = change.after;
            }
        }
        applyHeights(planned, false);
        applyPixels(painted, false);
    }

    public void undo() {
        apply(false);
    }

    public void redo() {
        apply(true);
    }

    private void apply(boolean forward) {
        for (Map<Integer, HeightChange> changes : heights.values()) {
            applyHeights(new ArrayList<>(changes.values()), !forward);
        }
        for (Map<Integer, PixelChange> changes : pixels.values()) {
            applyPixels(new ArrayList<>(changes.values()), !forward);
        }
    }

    private static void applyHeights(List<HeightChange> values, boolean before) {
        Map<TerrainQuad, List<HeightChange>> byTile = new IdentityHashMap<>();
        for (HeightChange change : values) {
            byTile.computeIfAbsent(change.terrain, unused -> new ArrayList<>()).add(change);
        }
        for (var entry : byTile.entrySet()) {
            List<Vector2f> positions = new ArrayList<>();
            List<Float> heights = new ArrayList<>();
            for (HeightChange change : entry.getValue()) {
                positions.add(change.local);
                heights.add(before ? change.before : change.after);
            }
            entry.getKey().setHeight(positions, heights);
            entry.getKey().updateModelBound();
        }
    }

    private static void applyPixels(List<PixelChange> values, boolean before) {
        Map<Image, ImageRaster> rasters = new IdentityHashMap<>();
        for (PixelChange change : values) {
            ImageRaster raster = rasters.computeIfAbsent(change.image, ImageRaster::create);
            raster.setPixel(change.index % change.image.getWidth(), change.index / change.image.getWidth(),
                    before ? change.before : change.after);
        }
        for (Image image : rasters.keySet()) {
            image.setUpdateNeeded();
        }
    }

    /** Layer numbers must retain the same meaning across a multi-tile dab. */
    private static boolean samePalette(Material first, Material second) {
        if (first == null || second == null || !first.getMaterialDef().getAssetName().equals(second.getMaterialDef().getAssetName())) {
            return false;
        }
        for (var parameter : first.getMaterialDef().getMaterialParams()) {
            String name = parameter.getName();
            if (name.startsWith("AlphaMap") || !(name.matches(".*_[0-9]+") || name.equals("DiffuseMap"))) {
                continue;
            }
            Object left = first.getParamValue(name);
            Object right = second.getParamValue(name);
            if (left instanceof Texture a && right instanceof Texture b) {
                if (!java.util.Objects.equals(a.getKey(), b.getKey())
                        || a.getKey() == null && a.getImage() != b.getImage()
                        || a.getWrap(Texture.WrapAxis.S) != b.getWrap(Texture.WrapAxis.S)
                        || a.getWrap(Texture.WrapAxis.T) != b.getWrap(Texture.WrapAxis.T)) {
                    return false;
                }
            } else if (!java.util.Objects.equals(left, right)) {
                return false;
            }
        }
        return true;
    }

    private static void paint(Tile tile, List<Tile> tiles, Vector3f center, float radius, float strength, Mode mode,
            int layer, TerrainBrushSettings settings, List<PixelChange> planned, Map<Image, TerrainQuad> owners) {
        Material material = tile.terrain.getMaterial();
        if (layer < 0 || layer > 11 || material == null) {
            throw new IllegalArgumentException(TerrainMessages.text("selectLayer"));
        }
        boolean[] available = new boolean[12];
        int fallback = -1;
        for (int i = 0; i < 12; i++) {
            available[i] = material.getParamValue("AlbedoMap_" + i) != null
                    || material.getParamValue(i == 0 ? "DiffuseMap" : "DiffuseMap_" + i) != null;
            if (i != layer && available[i] && fallback == -1) {
                fallback = i;
            }
        }
        if (!available[layer]) {
            throw new IllegalArgumentException(TerrainMessages.text("selectLayer"));
        }
        Image[] images = new Image[3];
        ImageRaster[] rasters = new ImageRaster[3];
        for (int i = 0; i < 3; i++) {
            Texture texture = (Texture) material.getParamValue(i == 0 ? "AlphaMap" : "AlphaMap_" + i);
            if (texture == null || texture.getImage() == null || texture.getImage().getWidth() < 2 || texture.getImage().getHeight() < 2
                    || !rgba8(texture.getImage().getFormat())) {
                throw new IllegalArgumentException(TerrainMessages.text("editableWeights"));
            }
            images[i] = texture.getImage();
            for (int previous = 0; previous < i; previous++) {
                if (images[previous] == images[i]) {
                    throw new IllegalArgumentException(TerrainMessages.text("editableWeights"));
                }
            }
            TerrainQuad owner = owners.putIfAbsent(images[i], tile.terrain);
            if (owner != null && owner != tile.terrain) {
                throw new IllegalArgumentException(TerrainMessages.text("sharedWeights"));
            }
            rasters[i] = ImageRaster.create(images[i]);
            if (i > 0 && (images[i].getWidth() != images[0].getWidth() || images[i].getHeight() != images[0].getHeight())) {
                throw new IllegalArgumentException(TerrainMessages.text("editableWeights"));
            }
        }
        int width = images[0].getWidth();
        int height = images[0].getHeight();
        float dx = (tile.maxX - tile.minX) / (width - 1);
        float dz = (tile.maxZ - tile.minZ) / (height - 1);
        int x0 = Math.max(0, (int) Math.ceil((center.x - radius - tile.minX) / dx));
        int z0 = Math.max(0, (int) Math.ceil((center.z - radius - tile.minZ) / dz));
        int x1 = Math.min(width - 1, (int) Math.floor((center.x + radius - tile.minX) / dx));
        int z1 = Math.min(height - 1, (int) Math.floor((center.z + radius - tile.minZ) / dz));
        if ((long) (x1 - x0 + 1) * (z1 - z0 + 1) * 3 > LIMIT) {
            throw new IllegalStateException(TerrainMessages.text("strokeLimit"));
        }
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                float wx = tile.minX + x * dx;
                float wz = tile.minZ + z * dz;
                float y = height(tiles, wx, wz);
                float slope = slope(tiles, wx, wz, Math.min(tile.dx, tile.dz));
                float amount = settings.coverage(wx - center.x, wz - center.z, radius, y, slope);
                if (amount <= 0) {
                    continue;
                }
                float[] values = new float[12];
                ColorRGBA[] old = new ColorRGBA[3];
                float total = 0;
                for (int i = 0; i < 3; i++) {
                    old[i] = rasters[i].getPixel(x, z);
                    values[i * 4] = old[i].r;
                    values[i * 4 + 1] = old[i].g;
                    values[i * 4 + 2] = old[i].b;
                    values[i * 4 + 3] = old[i].a;
                    total += old[i].r + old[i].g + old[i].b + old[i].a;
                }
                if (total <= .00001f) {
                    values[0] = 1;
                    total = 1;
                }
                float target = strength > 0 ? 1 : 0;
                float blend = Math.min(1, Math.abs(strength) * amount);
                if (mode == Mode.AUTOMATERIAL) {
                    float slopeRange = Math.max(1, settings.maximumSlope() - settings.minimumSlope());
                    target = Math.max(0, Math.min(1, (slope - settings.minimumSlope()) / slopeRange));
                    blend *= settings.automaticMix();
                }
                float previous = values[layer] / total;
                float next = previous + (target - previous) * blend;
                float remainder = total - values[layer];
                if (remainder <= .00001f && fallback == -1) {
                    next = 1;
                }
                for (int i = 0; i < 12; i++) {
                    values[i] = i == layer ? next : remainder > .00001f ? values[i] / remainder * (1 - next)
                            : i == fallback ? 1 - next : 0;
                }
                for (int i = 0; i < 3; i++) {
                    planned.add(new PixelChange(images[i], z * width + x, old[i],
                            new ColorRGBA(values[i * 4], values[i * 4 + 1], values[i * 4 + 2], values[i * 4 + 3])));
                }
            }
        }
    }

    private static float height(List<Tile> tiles, float x, float z) {
        for (Tile tile : tiles) {
            if (x >= tile.minX && x <= tile.maxX && z >= tile.minZ && z <= tile.maxZ) {
                float value = tile.terrain.getHeight(new Vector2f(x, z));
                if (Float.isFinite(value)) {
                    return value + tile.y;
                }
            }
        }
        return Float.NaN;
    }

    private static boolean rgba8(Image.Format format) {
        return format == Image.Format.RGBA8 || format == Image.Format.ABGR8
                || format == Image.Format.ARGB8 || format == Image.Format.BGRA8;
    }

    private static float slope(List<Tile> tiles, float x, float z, float step) {
        float center = height(tiles, x, z);
        float left = height(tiles, x - step, z);
        float right = height(tiles, x + step, z);
        float top = height(tiles, x, z - step);
        float down = height(tiles, x, z + step);
        float dx = Float.isFinite(left) && Float.isFinite(right) ? (right - left) / (2 * step)
                : Float.isFinite(right) ? (right - center) / step : Float.isFinite(left) ? (center - left) / step : 0;
        float dz = Float.isFinite(top) && Float.isFinite(down) ? (down - top) / (2 * step)
                : Float.isFinite(down) ? (down - center) / step : Float.isFinite(top) ? (center - top) / step : 0;
        return (float) Math.toDegrees(Math.atan(Math.hypot(dx, dz)));
    }

    private static void collect(Spatial spatial, List<Tile> tiles) {
        if (spatial instanceof TerrainQuad terrain) {
            tiles.add(new Tile(terrain));
        } else if (spatial instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                collect(child, tiles);
            }
        }
    }

    private record Point(float x, float z) { }

    private static final class Tile {
        final TerrainQuad terrain;
        final int n;
        final float minX, minZ, maxX, maxZ, dx, dy, dz, y;

        Tile(TerrainQuad terrain) {
            this.terrain = terrain;
            if (!terrain.getWorldRotation().equals(Quaternion.IDENTITY) || terrain.getWorldScale().x <= 0
                    || terrain.getWorldScale().y <= 0 || terrain.getWorldScale().z <= 0) {
                throw new IllegalArgumentException(TerrainMessages.text("axisAligned"));
            }
            n = terrain.getTerrainSize() - 1;
            dx = terrain.getWorldScale().x;
            dy = terrain.getWorldScale().y;
            dz = terrain.getWorldScale().z;
            minX = terrain.getWorldTranslation().x - n * dx * .5f;
            minZ = terrain.getWorldTranslation().z - n * dz * .5f;
            maxX = minX + n * dx;
            maxZ = minZ + n * dz;
            y = terrain.getWorldTranslation().y;
        }

        Vector2f local(float x, float z) {
            return new Vector2f(x - terrain.getWorldTranslation().x, z - terrain.getWorldTranslation().z);
        }
    }

    private static final class HeightChange {
        final TerrainQuad terrain;
        final int index;
        final Vector2f local;
        final float before;
        float after;

        HeightChange(TerrainQuad terrain, int index, Vector2f local, float before, float after) {
            this.terrain = terrain;
            this.index = index;
            this.local = local;
            this.before = before;
            this.after = after;
        }
    }

    private static final class PixelChange {
        final Image image;
        final int index;
        final ColorRGBA before;
        ColorRGBA after;

        PixelChange(Image image, int index, ColorRGBA before, ColorRGBA after) {
            this.image = image;
            this.index = index;
            this.before = before;
            this.after = after;
        }
    }
}
