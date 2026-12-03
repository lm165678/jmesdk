package com.jme3.gde.terraineditor;

import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.terrain.geomipmap.TerrainQuad;

/** Resolves a loaded top-level terrain by identity, including patch and world-content selections. */
final class TerrainSelection {
    private TerrainSelection() {
    }

    static TerrainQuad resolve(Spatial selected, Spatial scene) {
        TerrainQuad terrain = null;
        boolean belongs = false;
        for (Spatial current = selected; current != null; current = current.getParent()) {
            if (current instanceof TerrainQuad quad) {
                terrain = quad;
            }
            if (current == scene) {
                belongs = true;
                break;
            }
        }
        if (!belongs) {
            return null;
        }
        return terrain == null ? first(selected) : terrain;
    }

    private static TerrainQuad first(Spatial spatial) {
        if (spatial instanceof TerrainQuad terrain) {
            return terrain;
        }
        if (spatial instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                TerrainQuad terrain = first(child);
                if (terrain != null) {
                    return terrain;
                }
            }
        }
        return null;
    }
}
