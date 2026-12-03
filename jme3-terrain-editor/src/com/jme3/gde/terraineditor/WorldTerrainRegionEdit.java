package com.jme3.gde.terraineditor;

import com.jme3.asset.AssetManager;
import com.jme3.gde.core.assets.WorldRegionAuthoring;
import com.jme3.gde.core.scene.SceneGraphUpdates;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.material.Material;
import com.jme3.scene.Spatial;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldNode;
import com.jme3.scene.world.WorldObject;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.Texture2D;
import com.jme3.texture.image.ColorSpace;
import com.jme3.util.BufferUtils;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Detached sparse terrain-region plans, with one scene-thread undo transaction.
 * Reserved IDs terrain-x-z identify SDK-authored tiles. Models/vegetation are
 * independent objects and are never removed with a terrain tile. Builds read the
 * saved immutable generation, retain edge samples rather than neighbour meshes,
 * and preserve matching shared boundary heights. New geometry/weights are limited
 * to256MiB estimated and64selected cells; no partial transaction is installed.
 * <pre>{@code
 * // 第一步：先保存当前世界，取得入口索引快照及其修改版本。
 * WorldNode snapshot = (WorldNode) world.clone();
 * // 第二步：工作线程构建，可以扩展到负坐标；不挂载任何候选。
 * var plan = WorldTerrainRegionEdit.build(snapshot, assets, -1, 0, -1, 1, true);
 * // 第三步：场景线程确认版本未变后安装，并登记一次撤销。
 * var edit = plan.edit(context);
 * edit.sceneRedo();
 * context.addUndo(edit);
 * // 下一次普通世界保存提交新内容；移除的旧代文件继续保留供撤销使用。
 * }</pre>
 */
public final class WorldTerrainRegionEdit {
    static final String PROFILE = "jme.world.terrain.profile";
    static final String PATCH = "jme.world.terrain.patchQuads";
    static final String WEIGHTS = "jme.world.terrain.weights";
    static final String Y_SCALE = "jme.world.terrain.yScale";
    static final String Y_ORIGIN = "jme.world.terrain.yOrigin";
    private static final java.util.regex.Pattern TILE_ID = java.util.regex.Pattern.compile("terrain-(-?[0-9]+)-(-?[0-9]+)");
    private static final String QUADS = "jme.world.terrain.quads";

    private WorldTerrainRegionEdit() {
    }

    static boolean terrainId(String id) {
        return TILE_ID.matcher(id).matches();
    }

    static String tileId(long x, long z) {
        return "terrain-" + x + "-" + z;
    }

    /** Worker-only; snapshot must be detached and immutable throughout this call. */
    public static Plan build(WorldNode snapshot, AssetManager assets, long x0, long z0, long x1, long z1,
            boolean add) throws IOException {
        if (x1 < x0 || z1 < z0 || (double) x1 - x0 > 63 || (double) z1 - z0 > 63
                || ((double) x1 - x0 + 1) * ((double) z1 - z0 + 1) > 64
                || Math.abs((double) x0) > 1L << 40 || Math.abs((double) x1) > 1L << 40
                || Math.abs((double) z0) > 1L << 40 || Math.abs((double) z1) > 1L << 40) {
            throw new IOException(TerrainMessages.text("regionSelectionLimit"));
        }
        Map<String, WorldObject> objects = new HashMap<>();
        for (WorldObject object : snapshot.getObjects()) {
            objects.put(object.getId(), object);
        }
        Blueprint blueprint = profile(snapshot, assets);
        long estimate = (blueprint.quads + 1L) * (blueprint.quads + 1L) * 192
                + blueprint.weights * (long) blueprint.weights * 32;
        List<WorldObject> selected = new ArrayList<>();
        for (long z = z0; z <= z1; z++) {
            for (long x = x0; x <= x1; x++) {
                WorldObject existing = objects.get(tileId(x, z));
                if (add && existing == null) {
                    selected.add(new WorldObject(tileId(x, z), "pending/" + tileId(x, z) + ".j3o",
                            x * snapshot.getCellSize(), z * snapshot.getCellSize(),
                            Math.nextDown((x + 1) * snapshot.getCellSize()),
                            Math.nextDown((z + 1) * snapshot.getCellSize()), estimate));
                } else if (!add && existing != null) {
                    selected.add(existing);
                }
            }
        }
        if (add && estimate * selected.size() > 256L * 1024 * 1024) {
            throw new IOException(TerrainMessages.text("regionMemoryLimit"));
        }
        Map<String, WorldContent> created = new LinkedHashMap<>();
        Map<String, Edges> boundaries = new HashMap<>();
        if (add) {
            for (WorldObject object : selected) {
                long x = Math.round(object.getMinX() / snapshot.getCellSize());
                long z = Math.round(object.getMinZ() / snapshot.getCellSize());
                int n = blueprint.quads;
                float span = (float) snapshot.getCellSize();
                float spacing = span / n;
                float centerX = (float) ((x + .5) * snapshot.getCellSize());
                float centerZ = (float) ((z + .5) * snapshot.getCellSize());
                if (!Float.isFinite(centerX) || !Float.isFinite(centerZ)
                        || centerX + spacing == centerX || centerZ + spacing == centerZ) {
                    throw new IOException(TerrainMessages.text("regionCoordinatePrecision"));
                }
                float[] heights = new float[(n + 1) * (n + 1)];
                java.util.Arrays.fill(heights, Float.NaN);
                for (int direction = 0; direction < 4; direction++) {
                    long nx = x + (direction == 0 ? -1 : direction == 1 ? 1 : 0);
                    long nz = z + (direction == 2 ? -1 : direction == 3 ? 1 : 0);
                    String id = tileId(nx, nz);
                    Edges edge = boundaries.get(id);
                    WorldObject neighbour = objects.get(id);
                    if (edge == null && neighbour != null) {
                        WorldContent loaded = WorldContent.load(assets, neighbour.getAsset(), snapshot.getWorldId(), id);
                        TerrainQuad terrain = terrain(loaded);
                        if (terrain.getTerrainSize() != n + 1 || terrain.getPatchSize() != blueprint.patch + 1
                                || Math.abs(terrain.getLocalScale().x - spacing) > .0001f
                                || Math.abs(terrain.getLocalScale().z - spacing) > .0001f) {
                            throw new IOException(TerrainMessages.text("worldRebuildLayout"));
                        }
                        edge = Edges.from(terrain.getHeightMap(), n, terrain.getLocalScale().y, terrain.getLocalTranslation().y);
                        boundaries.put(id, edge);
                    }
                    if (edge != null) {
                        float[] values = edge.values[direction ^ 1];
                        for (int sample = 0; sample <= n; sample++) {
                            int index = direction == 0 ? sample * (n + 1)
                                    : direction == 1 ? sample * (n + 1) + n
                                    : direction == 2 ? sample : n * (n + 1) + sample;
                            float height = (values[sample] - blueprint.originY) / blueprint.scaleY;
                            if (Float.isFinite(heights[index]) && Math.abs(heights[index] - height) > .001f) {
                                throw new IOException(TerrainMessages.text("unequalEdges"));
                            }
                            heights[index] = height;
                        }
                    }
                }
                fill(heights, n);
                TerrainQuad tile = new TerrainQuad(object.getId(), blueprint.patch + 1, n + 1, heights);
                tile.setLocalScale(spacing, blueprint.scaleY, spacing);
                tile.setLocalTranslation(centerX, blueprint.originY, centerZ);
                tile.setUserData("jme.world.terrain.x", x);
                tile.setUserData("jme.world.terrain.z", z);
                tile.setUserData("jme.world.terrain.span", span);
                tile.setMaterial(blueprint.material());
                WorldContent content = new WorldContent(snapshot.getWorldId(), object.getId());
                content.setUserData("jme.world.bounds.auto", true);
                content.attachChild(tile);
                created.put(object.getId(), content);
                boundaries.put(object.getId(), Edges.from(heights, n, blueprint.scaleY, blueprint.originY));
            }
        }
        return new Plan(snapshot.getWorldId(), List.copyOf(selected), created, blueprint, add);
    }

    private static TerrainQuad terrain(WorldContent content) throws IOException {
        if (content.getQuantity() != 1 || !(content.getChild(0) instanceof TerrainQuad terrain)
                || terrain.getUserData("jme.world.terrain.span") == null) {
            throw new IOException(TerrainMessages.text("worldRebuildLayout"));
        }
        return terrain;
    }

    private static Blueprint profile(WorldNode snapshot, AssetManager assets) throws IOException {
        Material profile = snapshot.getUserData(PROFILE);
        Number quads = snapshot.getUserData(QUADS);
        Number patch = snapshot.getUserData(PATCH);
        Number weights = snapshot.getUserData(WEIGHTS);
        Number scale = snapshot.getUserData(Y_SCALE);
        Number origin = snapshot.getUserData(Y_ORIGIN);
        if (profile != null && quads != null && patch != null && weights != null) {
            return new Blueprint(surface(profile), quads.intValue(), patch.intValue(), weights.intValue(),
                    scale == null ? 1 : scale.floatValue(), origin == null ? 0 : origin.floatValue());
        }
        for (WorldObject object : snapshot.getObjects()) {
            if (terrainId(object.getId())) {
                TerrainQuad tile = terrain(WorldContent.load(assets, object.getAsset(), snapshot.getWorldId(), object.getId()));
                Texture alpha = (Texture) tile.getMaterial().getParamValue("AlphaMap");
                return new Blueprint(surface(tile.getMaterial()), tile.getTerrainSize() - 1, tile.getPatchSize() - 1,
                        alpha == null ? 256 : alpha.getImage().getWidth(), tile.getLocalScale().y, tile.getLocalTranslation().y);
            }
        }
        throw new IOException(TerrainMessages.text("regionMissingProfile"));
    }

    static Material surface(Material material) {
        Material copy = material.clone();
        for (var parameter : new ArrayList<>(copy.getParams())) {
            String name = parameter.getName();
            if (name.startsWith("AlphaMap") || name.startsWith("Gi")
                    || name.toLowerCase(java.util.Locale.ROOT).contains("lightmap")) {
                copy.clearParam(name);
                Object fallback = copy.getMaterialDef().getMaterialParam(name).getValue();
                if (fallback != null && !name.startsWith("AlphaMap")) {
                    copy.setParam(name, parameter.getVarType(), fallback);
                }
            }
        }
        return copy;
    }

    private static void fill(float[] heights, int n) {
        int[] corners = {0, n, n * (n + 1), heights.length - 1};
        float sum = 0;
        int count = 0;
        for (int index : corners) {
            if (Float.isFinite(heights[index])) {
                sum += heights[index];
                count++;
            }
        }
        for (int index : corners) {
            if (!Float.isFinite(heights[index])) {
                heights[index] = count == 0 ? 0 : sum / count;
            }
        }
        for (int z = 0; z <= n; z++) {
            for (int x = 0; x <= n; x++) {
                int index = z * (n + 1) + x;
                if (!Float.isFinite(heights[index])) {
                    float north = heights[0] + (heights[n] - heights[0]) * x / n;
                    float south = heights[n * (n + 1)] + (heights[heights.length - 1] - heights[n * (n + 1)]) * x / n;
                    heights[index] = north + (south - north) * z / n;
                }
            }
        }
    }

    private record Blueprint(Material surface, int quads, int patch, int weights, float scaleY, float originY) {
        Blueprint {
            if (quads < 32 || quads > 4096 || (quads & (quads - 1)) != 0 || patch < 8 || patch >= quads
                    || (patch & (patch - 1)) != 0 || weights < 32 || weights > 4096 || (weights & (weights - 1)) != 0
                    || !Float.isFinite(scaleY) || scaleY <= 0 || !Float.isFinite(originY)) {
                throw new IllegalArgumentException(TerrainMessages.text("worldRebuildLayout"));
            }
        }

        Material material() throws IOException {
            Material result = surface.clone();
            int layer = -1;
            for (int i = 0; i < 12; i++) {
                if (surface.getParamValue("AlbedoMap_" + i) != null
                        || surface.getParamValue(i == 0 ? "DiffuseMap" : "DiffuseMap_" + i) != null) {
                    layer = i;
                    break;
                }
            }
            if (layer < 0) {
                throw new IOException(TerrainMessages.text("selectLayer"));
            }
            for (int i = 0; i < 3; i++) {
                var bytes = BufferUtils.createByteBuffer(weights * weights * 4);
                if (i == layer / 4) {
                    for (int pixel = 0; pixel < weights * weights; pixel++) {
                        bytes.put(pixel * 4 + layer % 4, (byte) 255);
                    }
                }
                result.setTexture(i == 0 ? "AlphaMap" : "AlphaMap_" + i,
                        new Texture2D(new Image(Image.Format.RGBA8, weights, weights, bytes, ColorSpace.Linear)));
            }
            return result;
        }

        void publish(WorldNode world) {
            world.setUserData(PROFILE, surface);
            world.setUserData(QUADS, quads);
            world.setUserData(PATCH, patch);
            world.setUserData(WEIGHTS, weights);
            world.setUserData(Y_SCALE, scaleY);
            world.setUserData(Y_ORIGIN, originY);
        }
    }

    private static final class Edges {
        final float[][] values;

        Edges(float[][] values) {
            this.values = values;
        }

        static Edges from(float[] heights, int n, float scale, float origin) {
            float[][] result = new float[4][n + 1];
            for (int i = 0; i <= n; i++) {
                result[0][i] = heights[i * (n + 1)] * scale + origin;
                result[1][i] = heights[i * (n + 1) + n] * scale + origin;
                result[2][i] = heights[i] * scale + origin;
                result[3][i] = heights[n * (n + 1) + i] * scale + origin;
            }
            return new Edges(result);
        }
    }

    public static final class Plan {
        private final String owner;
        private final List<WorldObject> objects;
        private final Map<String, WorldContent> created;
        private final Blueprint blueprint;
        private final boolean add;

        /** Existing tiles are skipped; repeating the same operation is a harmless no-op. */
        public boolean isEmpty() {
            return objects.isEmpty();
        }

        private Plan(String owner, List<WorldObject> objects, Map<String, WorldContent> created, Blueprint blueprint, boolean add) {
            this.owner = owner;
            this.objects = objects;
            this.created = created;
            this.blueprint = blueprint;
            this.add = add;
        }

        /** Scene-thread ownership capture; call redo only after checking the document/index revision. */
        public AbstractUndoableSceneEdit edit(WorldRegionAuthoring.Context context) {
            if (!owner.equals(context.world().getWorldId())) {
                throw new IllegalArgumentException("Region plan belongs to another world");
            }
            Map<String, WorldContent> before = new HashMap<>();
            var selectedIds = new java.util.HashSet<String>();
            objects.forEach(object -> selectedIds.add(object.getId()));
            if (!add) {
                for (WorldContent content : context.streaming().getPreparedContents()) {
                    if (selectedIds.contains(content.getObjectId())) {
                        before.put(content.getObjectId(), content);
                    }
                }
            }
            return new AbstractUndoableSceneEdit() {
                private boolean applied;
                private final Map<String, Object> previousMetadata = new HashMap<>();
                {
                    for (String key : List.of(PROFILE, QUADS, PATCH, WEIGHTS, Y_SCALE, Y_ORIGIN)) {
                        previousMetadata.put(key, context.world().getUserData(key));
                    }
                }

                @Override
                public void sceneRedo() {
                    if (applied) {
                        throw new IllegalStateException("Region transaction is already applied");
                    }
                    change(add, add ? created : before, true);
                    applied = true;
                }

                @Override
                public void sceneUndo() {
                    if (!applied) {
                        throw new IllegalStateException("Region transaction is already undone");
                    }
                    change(!add, add ? created : before, false);
                    applied = false;
                }

                private void change(boolean install, Map<String, WorldContent> contents, boolean redo) {
                    if (!context.isCurrent()) {
                        throw new IllegalStateException(TerrainMessages.text("regionChanged"));
                    }
                    var existing = new java.util.HashSet<String>();
                    context.world().getObjects().forEach(object -> existing.add(object.getId()));
                    for (WorldObject object : objects) {
                        if (existing.contains(object.getId()) == install) {
                            throw new IllegalStateException(TerrainMessages.text("regionChanged"));
                        }
                    }
                    if (redo) {
                        blueprint.publish(context.world());
                    } else {
                        previousMetadata.forEach(context.world()::setUserData);
                    }
                    for (WorldObject object : objects) {
                        if (install) {
                            context.world().addObject(object);
                            WorldContent content = contents.get(object.getId());
                            if (content != null) {
                                context.streaming().registerPrepared(object, content);
                                context.streaming().pinContent(object.getId());
                            }
                        } else {
                            context.world().removeObject(object.getId());
                            context.streaming().unpinContent(object.getId());
                        }
                    }
                    SceneGraphUpdates.update(context.world());
                    context.modified();
                }

                @Override
                public String getPresentationName() {
                    return TerrainMessages.text(add ? "regionAdd" : "regionRemove");
                }
            };
        }
    }
}
