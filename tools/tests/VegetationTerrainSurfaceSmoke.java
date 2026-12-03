package com.jme3.gde.core.scene.vegetation;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.collision.CollisionResults;
import com.jme3.material.Material;
import com.jme3.math.Ray;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.scene.vegetation.VegetationType;
import com.jme3.terrain.geomipmap.TerrainQuad;

/** Real heightfield surface queries, including scaled and translated patches. */
public final class VegetationTerrainSurfaceSmoke {
    public static void main(String[] args) {
        var assets = new DesktopAssetManager(true);
        var root = new Node();
        var tile = new TerrainQuad("tile", 17, 33, new float[33 * 33]);
        tile.setLocalScale(2, 1, 2);
        tile.setLocalTranslation(32, 0, 32);
        tile.setMaterial(new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md"));
        root.attachChild(tile);
        root.updateGeometricState();
        var type = VegetationType.defaults("plant", "plant.j3o");
        for (float height : new float[]{100, 10000}) {
            var ray = new Ray(new Vector3f(63, height, 63), new Vector3f(0, -1, 0));
            var direct = new CollisionResults();
            root.collideWith(ray, direct);
            var filtered = new CollisionResults();
            VegetationStroke.collideSurfaces(root, ray, filtered);
            System.out.println("TERRAIN_SURFACE_QUERY height=" + height + " direct=" + direct.size() + " filtered=" + filtered.size());
        }
        if (VegetationStroke.surface(root, type, 63, 0, 63) == null) {
            throw new AssertionError("Terrain surface was lost by vegetation collision filtering");
        }
        var roof = new com.jme3.scene.Geometry("Overlapping roof", new com.jme3.scene.shape.Box(10, .5f, 10));
        roof.setMaterial(new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md"));
        roof.setLocalTranslation(32, 20, 32);
        root.attachChild(roof);
        root.updateGeometricState();
        var groundHit = VegetationStroke.surface(root, type, 32, 0, 32);
        var roofHit = VegetationStroke.surface(root, type, 32, 20, 32);
        if (groundHit == null || Math.abs(groundHit.position().y) > .001f
                || roofHit == null || Math.abs(roofHit.position().y - 20.5f) > .001f) {
            throw new AssertionError("Brush projected onto a distant roof instead of the clicked surface level");
        }
        System.out.println("VEGETATION_TERRAIN_SURFACE_PASS");
    }
}
