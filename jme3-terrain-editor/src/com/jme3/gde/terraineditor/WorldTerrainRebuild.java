package com.jme3.gde.terraineditor;

import com.jme3.gde.core.scene.SceneGraphUpdates;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.material.Material;
import com.jme3.math.Transform;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldNode;
import com.jme3.terrain.geomipmap.NormalRecalcControl;
import com.jme3.terrain.geomipmap.TerrainQuad;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Atomic uniform-resolution rebuild of an editable terrain world, retaining coverage.
 * Capture and installation belong to the scene thread; build runs on a worker and
 * only reads captured arrays/material snapshots. Every indexed terrain tile must
 * be active. New geometry is limited to256MiB estimated and64tiles per transaction;
 * larger offline migrations require a separate streaming conversion, never a
 * partial live rebuild. Authored attached objects, secondary UVs and baked lightmap
 * bindings are rejected before mutation; remove/rebake those deliberately instead
 * of reusing invalid per-vertex data. World span and ordinary model/vegetation transforms stay fixed.
 * <pre>{@code
 * // 第一步：加载全部地块，在场景线程完成当前笔画，记录文档修改版本。
 * WorldTerrainRebuild plan = WorldTerrainRebuild.capture(world, selected, 256, 64);
 * // 第二步：工作线程创建独立候选，期间继续编辑会使安装前的版本检查失败。
 * var future = java.util.concurrent.CompletableFuture.supplyAsync(plan::build);
 * var candidates = future.join(); // 仅工作线程等待，界面与场景线程不可阻塞。
 * // 第三步：回场景线程确认文档版本未变，安装并登记一次撤销。
 * var edit = plan.edit(candidates, incoming -> refreshSelection(incoming));
 * edit.sceneRedo();
 * // 撤销保留原对象/高度/材质/层覆盖；重建后可用植被重新贴合工具更新落点。
 * }</pre>
 */
public final class WorldTerrainRebuild {
    private final WorldNode world;
    private final TerrainQuad selected;
    private final int quads;
    private final int patch;
    private final List<Tile> tiles;

    private WorldTerrainRebuild(WorldNode world, TerrainQuad selected, int quads, int patch, List<Tile> tiles) {
        this.world = world;
        this.selected = selected;
        this.quads = quads;
        this.patch = patch;
        this.tiles = List.copyOf(tiles);
    }

    /** Scene-thread capture; rejects incomplete layouts or unsupported authored controls before cloning heights. */
    public static WorldTerrainRebuild capture(WorldNode world, TerrainQuad selected, int quads, int patch) {
        if (quads < 32 || quads > 4096 || (quads & (quads - 1)) != 0
                || patch < 8 || patch >= quads || (patch & (patch - 1)) != 0) {
            throw new IllegalArgumentException(TerrainMessages.text("worldRebuildDimensions"));
        }
        List<com.jme3.scene.world.WorldObject> indexed = world.getObjects().stream()
                .filter(object -> WorldTerrainRegionEdit.terrainId(object.getId())).toList();
        int expected = indexed.size();
        if (expected == 0) {
            throw new IllegalArgumentException(TerrainMessages.text("worldRebuildLayout"));
        }
        long bytes = (quads + 1L) * (quads + 1L) * 192 * expected;
        if (expected > 64 || bytes > 256L * 1024 * 1024) {
            throw new IllegalArgumentException(TerrainMessages.text("worldRebuildBudget"));
        }
        Map<String, WorldContent> active = new HashMap<>();
        world.depthFirstTraversal(spatial -> {
            if (spatial instanceof WorldContent content && world.getWorldId().equals(content.getWorldId())) {
                active.put(content.getObjectId(), content);
            }
        });
        ArrayList<TerrainQuad> sources = new ArrayList<>();
        for (var object : indexed) {
            WorldContent content = active.get(object.getId());
            if (content == null || content.getQuantity() != 1 || !(content.getChild(0) instanceof TerrainQuad terrain)
                    || !(terrain.getUserData("jme.world.terrain.span") instanceof Number span)
                    || Math.abs(span.doubleValue() - world.getCellSize()) > .001) {
                throw new IllegalArgumentException(TerrainMessages.text("worldRebuildLoadAll"));
            }
            for (Spatial child : terrain.getChildren()) {
                if (!(child instanceof TerrainQuad) && !(child instanceof com.jme3.terrain.geomipmap.TerrainPatch)) {
                    throw new IllegalArgumentException(TerrainMessages.text("worldRebuildAttachments"));
                }
            }
            terrain.depthFirstTraversal(spatial -> {
                if (spatial instanceof com.jme3.scene.Geometry geometry
                        && geometry.getMesh().getBuffer(com.jme3.scene.VertexBuffer.Type.TexCoord2) != null) {
                    throw new IllegalArgumentException(TerrainMessages.text("worldRebuildBaked"));
                }
            });
            for (var parameter : terrain.getMaterial().getParams()) {
                if (parameter.getName().toLowerCase(java.util.Locale.ROOT).contains("lightmap")
                        && parameter.getValue() instanceof com.jme3.texture.Texture) {
                    throw new IllegalArgumentException(TerrainMessages.text("worldRebuildBaked"));
                }
            }
            for (int i = 0; i < terrain.getNumControls(); i++) {
                if (!(terrain.getControl(i) instanceof NormalRecalcControl)) {
                    throw new IllegalArgumentException(TerrainMessages.text("worldRebuildControls"));
                }
            }
            if (!terrain.getLocalRotation().equals(com.jme3.math.Quaternion.IDENTITY)
                    || terrain.getLocalScale().x <= 0 || terrain.getLocalScale().y <= 0 || terrain.getLocalScale().z <= 0) {
                throw new IllegalArgumentException(TerrainMessages.text("worldRebuildLayout"));
            }
            sources.add(terrain);
        }
        long captureBytes = bytes;
        for (TerrainQuad source : sources) {
            captureBytes += source.getTerrainSize() * (long) source.getTerrainSize() * 4;
            if (source.getLocalCullHint() == Spatial.CullHint.Always) {
                throw new IllegalArgumentException(TerrainMessages.text("worldRebuildWait"));
            }
        }
        if (captureBytes > 256L * 1024 * 1024) {
            throw new IllegalArgumentException(TerrainMessages.text("worldRebuildBudget"));
        }
        if (!sources.contains(selected)) {
            throw new IllegalArgumentException(TerrainMessages.text("worldRebuildLayout"));
        }
        SceneGraphUpdates.update(world);
        ArrayList<Tile> snapshots = new ArrayList<>();
        for (TerrainQuad source : sources) {
            snapshots.add(new Tile(source));
        }
        return new WorldTerrainRebuild(world, selected, quads, patch, snapshots);
    }

    /** Worker-only detached mesh construction; no live scene access. */
    public List<TerrainQuad> build() {
        ArrayList<TerrainQuad> result = new ArrayList<>();
        for (Tile tile : tiles) {
            if (Thread.currentThread().isInterrupted()) {
                throw new java.util.concurrent.CancellationException("World terrain rebuild cancelled");
            }
            TerrainQuad candidate = new TerrainQuad(tile.name, patch + 1, quads + 1,
                    TerrainRebuildEdit.resample(tile.heights, tile.size, quads + 1));
            candidate.setLocalTransform(tile.transform.clone());
            candidate.setLocalScale(tile.width / quads, tile.transform.getScale().y, tile.depth / quads);
            candidate.setMaterial(tile.material);
            candidate.setShadowMode(tile.shadow);
            candidate.setQueueBucket(tile.bucket);
            candidate.setCullHint(tile.cull);
            candidate.setBatchHint(tile.batch);
            tile.data.forEach(candidate::setUserData);
            tile.lights.forEach(candidate::addLight);
            tile.overrides.forEach(candidate::addMatParamOverride);
            candidate.getControl(NormalRecalcControl.class).setEnabled(tile.normalEnabled);
            result.add(candidate);
        }
        return List.copyOf(result);
    }

    /** Scene-thread installation plan; caller must additionally verify its document revision before applying. */
    public AbstractUndoableSceneEdit edit(List<TerrainQuad> candidates, Consumer<TerrainQuad> changed) {
        java.util.Objects.requireNonNull(changed, "changed");
        java.util.Set<TerrainQuad> unique = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (TerrainQuad candidate : candidates) {
            if (candidate == null || !unique.add(candidate) || candidate.getTerrainSize() != quads + 1
                    || candidate.getPatchSize() != patch + 1) {
                throw new IllegalArgumentException("Invalid or duplicated rebuild candidate");
            }
        }
        if (candidates.size() != tiles.size()) {
            throw new IllegalArgumentException("Incomplete world terrain rebuild");
        }
        return new AbstractUndoableSceneEdit() {
            private final Object oldQuads = world.getUserData("jme.world.terrain.quads");
            private final Object oldPatch = world.getUserData(WorldTerrainRegionEdit.PATCH);
            private boolean applied;

            @Override
            public void sceneRedo() {
                swap(false);
            }

            @Override
            public void sceneUndo() {
                swap(true);
            }

            private void swap(boolean undo) {
                if (applied == !undo) {
                    throw new IllegalStateException("World terrain rebuild is already in the requested state");
                }
                for (int i = 0; i < tiles.size(); i++) {
                    Spatial outgoing = undo ? candidates.get(i) : tiles.get(i).source;
                    Spatial incoming = undo ? tiles.get(i).source : candidates.get(i);
                    if (outgoing.getParent() != tiles.get(i).parent || incoming.getParent() != null
                            || tiles.get(i).parent.getParent() != null && !tiles.get(i).parent.hasAncestor(world)) {
                        throw new IllegalStateException(TerrainMessages.text("worldRebuildLayout"));
                    }
                }
                TerrainQuad target = null;
                for (int i = 0; i < tiles.size(); i++) {
                    Tile tile = tiles.get(i);
                    TerrainQuad outgoing = undo ? candidates.get(i) : tile.source;
                    TerrainQuad incoming = undo ? tile.source : candidates.get(i);
                    tile.parent.detachChild(outgoing);
                    tile.parent.attachChildAt(incoming, Math.min(tile.index, tile.parent.getQuantity()));
                    if (tile.source == selected) {
                        target = incoming;
                    }
                }
                world.setUserData("jme.world.terrain.quads", undo ? oldQuads : Integer.valueOf(quads));
                world.setUserData(WorldTerrainRegionEdit.PATCH, undo ? oldPatch : Integer.valueOf(patch));
                for (Tile tile : tiles) {
                    if (tile.parent.getParent() == null) {
                        SceneGraphUpdates.update(tile.parent);
                    }
                }
                SceneGraphUpdates.update(world);
                applied = !undo;
                changed.accept(target);
            }

            @Override
            public String getPresentationName() {
                return TerrainMessages.text("worldRebuildTitle");
            }
        };
    }

    private static final class Tile {
        final TerrainQuad source;
        final Node parent;
        final int index;
        final String name;
        final int size;
        final float[] heights;
        final Transform transform;
        final float width;
        final float depth;
        final Material material;
        final com.jme3.renderer.queue.RenderQueue.ShadowMode shadow;
        final com.jme3.renderer.queue.RenderQueue.Bucket bucket;
        final Spatial.CullHint cull;
        final Spatial.BatchHint batch;
        final boolean normalEnabled;
        final Map<String, Object> data = new HashMap<>();
        final List<com.jme3.light.Light> lights = new ArrayList<>();
        final List<com.jme3.material.MatParamOverride> overrides = new ArrayList<>();

        Tile(TerrainQuad source) {
            this.source = source;
            parent = source.getParent();
            index = parent.getChildIndex(source);
            name = source.getName();
            size = source.getTerrainSize();
            heights = source.getHeightMap().clone();
            transform = source.getLocalTransform().clone();
            width = (size - 1) * transform.getScale().x;
            depth = (size - 1) * transform.getScale().z;
            material = source.getMaterial().clone();
            shadow = source.getShadowMode();
            bucket = source.getQueueBucket();
            cull = source.getLocalCullHint();
            batch = source.getBatchHint();
            normalEnabled = source.getControl(NormalRecalcControl.class) == null
                    || source.getControl(NormalRecalcControl.class).isEnabled();
            for (String key : source.getUserDataKeys()) {
                data.put(key, source.getUserData(key));
            }
            source.getLocalLightList().forEach(lights::add);
            source.getLocalMatParamOverrides().forEach(overrides::add);
        }
    }
}
