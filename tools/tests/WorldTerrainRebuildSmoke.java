package com.jme3.gde.terraineditor;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.material.Material;
import com.jme3.math.Vector2f;
import com.jme3.scene.Node;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldNode;
import com.jme3.scene.world.WorldObject;
import com.jme3.terrain.geomipmap.TerrainQuad;
import java.util.ArrayList;
import java.util.List;

/** Actual detached worker builds and atomic shared-grid undo, without starting the SDK. */
public final class WorldTerrainRebuildSmoke {
    public static void main(String[] args) throws Exception {
        var assets = new DesktopAssetManager(true);
        var world = new WorldNode("World", 64);
        world.setUserData("jme.world.terrain.tilesPerSide", 2);
        world.setUserData("jme.world.terrain.quads", 32);
        var sources = new ArrayList<TerrainQuad>();
        for (int z = 0; z < 2; z++) {
            for (int x = 0; x < 2; x++) {
                String id = "terrain-" + x + "-" + z;
                world.addObject(new WorldObject(id, "pending/" + id + ".j3o", x * 64, z * 64,
                        Math.nextDown((x + 1) * 64.0), Math.nextDown((z + 1) * 64.0)));
                var content = new WorldContent(world.getWorldId(), id);
                float[] heights = new float[33 * 33];
                for (int row = 0; row < 33; row++) {
                    for (int column = 0; column < 33; column++) {
                        heights[row * 33 + column] = (x * 64 + column * 2) * .1f + (z * 64 + row * 2) * .2f;
                    }
                }
                var tile = new TerrainQuad(id, 17, 33, heights);
                tile.setLocalScale(2, 1, 2);
                tile.setLocalTranslation(x * 64 + 32, 0, z * 64 + 32);
                tile.setUserData("jme.world.terrain.span", 64f);
                tile.setMaterial(new Material(assets, "Common/MatDefs/Terrain/PBRTerrain.j3md"));
                content.attachChild(tile);
                world.attachChild(content);
                sources.add(tile);
            }
        }
        var house = new Node("Cross-region house");
        house.setLocalTranslation(64, 12, 64);
        world.attachChild(house);
        world.updateGeometricState();
        var before = house.getLocalTransform().clone();
        var plan = WorldTerrainRebuild.capture(world, sources.get(2), 64, 16);
        var candidates = java.util.concurrent.CompletableFuture.supplyAsync(plan::build).get();
        check(sources.get(0).getParent() != null && candidates.get(0).getParent() == null,
                "Worker build modified the live scene");
        for (int i = 0; i < candidates.size(); i++) {
            var tile = candidates.get(i);
            check(tile.getTerrainSize() == 65 && tile.getLocalScale().x == 1, "Resolution changed world coverage");
            check(tile.getLocalTranslation().equals(sources.get(i).getLocalTranslation()), "Tile origin moved");
        }
        var selected = new TerrainQuad[1];
        var edit = plan.edit(candidates, tile -> selected[0] = tile);
        edit.sceneRedo();
        check(selected[0] == candidates.get(2), "Rebuild did not retain the selected tile identity");
        check(house.getLocalTransform().equals(before), "Rebuild moved ordinary objects");
        check(((Number) world.getUserData("jme.world.terrain.quads")).intValue() == 64, "World resolution metadata was stale");
        for (float z : new float[]{1, 16, 32, 48, 63}) {
            int row = Math.round(z);
            float left = candidates.get(0).getHeightMap()[row * 65 + 64];
            float right = candidates.get(1).getHeightMap()[row * 65];
            check(Math.abs(left - right) < .0001f, "Resampling opened a terrain seam");
        }
        edit.sceneUndo();
        check(selected[0] == sources.get(2), "Undo did not restore the exact selected source");
        check(sources.stream().allMatch(tile -> tile.getParent() != null), "Undo lost terrain roots");
        check(((Number) world.getUserData("jme.world.terrain.quads")).intValue() == 32, "Undo did not restore world metadata");
        edit.sceneRedo();
        Node retained = candidates.get(0).getParent();
        retained.removeFromParent();
        edit.sceneUndo();
        check(sources.get(0).getParent() == retained, "Undo after region unload lost its retained payload");
        world.attachChild(retained);
        try {
            plan.edit(List.of(candidates.get(0), candidates.get(0), candidates.get(2), candidates.get(3)), tile -> { });
            throw new AssertionError("Duplicate rebuild candidates accepted");
        } catch (IllegalArgumentException expected) {
            check(sources.get(0).getParent() != null, "Candidate validation changed the live scene");
        }
        var attachment = new Node("Authored attachment");
        sources.get(0).attachChild(attachment);
        try {
            WorldTerrainRebuild.capture(world, sources.get(2), 64, 16);
            throw new AssertionError("Rebuild silently discarded authored attachments");
        } catch (IllegalArgumentException expected) {
            check(attachment.getParent() == sources.get(0), "Preflight stole an authored attachment");
        }
        attachment.removeFromParent();
        final com.jme3.scene.Geometry[] patch = new com.jme3.scene.Geometry[1];
        sources.get(0).depthFirstTraversal(spatial -> {
            if (patch[0] == null && spatial instanceof com.jme3.scene.Geometry geometry) {
                patch[0] = geometry;
            }
        });
        patch[0].getMesh().setBuffer(com.jme3.scene.VertexBuffer.Type.TexCoord2, 2,
                new float[patch[0].getVertexCount() * 2]);
        try {
            WorldTerrainRebuild.capture(world, sources.get(2), 64, 16);
            throw new AssertionError("Rebuild reused invalid baked UVs");
        } catch (IllegalArgumentException expected) {
            check(patch[0].getMesh().getBuffer(com.jme3.scene.VertexBuffer.Type.TexCoord2) != null,
                    "Preflight changed existing baked data");
        }
        patch[0].getMesh().clearBuffer(com.jme3.scene.VertexBuffer.Type.TexCoord2);
        Node missing = sources.get(0).getParent();
        missing.removeFromParent();
        try {
            WorldTerrainRebuild.capture(world, sources.get(2), 64, 16);
            throw new AssertionError("Partial world rebuild accepted");
        } catch (IllegalArgumentException expected) {
            check(sources.get(2).getParent() != null, "Rejected rebuild changed remaining tiles");
        }
        world.attachChild(missing);
        try {
            WorldTerrainRebuild.capture(world, sources.get(2), 4096, 64);
            throw new AssertionError("Unbounded live geometry rebuild accepted");
        } catch (IllegalArgumentException expected) {
            check(house.getLocalTransform().equals(before), "Budget rejection moved objects");
        }
        System.out.println("WORLD_TERRAIN_REBUILD_PASS worker-build coverage seam selected-root exact-undo metadata incomplete-rejection budget-rejection");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
