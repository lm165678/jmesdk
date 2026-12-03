package com.jme3.gde.terraineditor;

import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.terrain.geomipmap.TerrainQuad;

/** Actual hierarchy selections and unload/reload identities, without an installed SDK. */
public final class TerrainSelectionSmoke {
    public static void main(String[] args) {
        Node scene = new Node("World");
        Node firstContent = new Node("Content A");
        Node secondContent = new Node("Content B");
        TerrainQuad first = new TerrainQuad("Tile A", 17, 33, new float[33 * 33]);
        TerrainQuad second = new TerrainQuad("Tile B", 17, 33, new float[33 * 33]);
        firstContent.attachChild(first);
        secondContent.attachChild(second);
        scene.attachChild(firstContent);
        scene.attachChild(secondContent);
        check(TerrainSelection.resolve(second, scene) == second, "Selected tile was replaced with the first cached tile");
        check(TerrainSelection.resolve(secondContent, scene) == second, "World payload selection did not resolve its terrain");
        Spatial patch = second;
        while (patch instanceof Node node && node.getQuantity() > 0) {
            patch = node.getChild(0);
        }
        check(TerrainSelection.resolve(patch, scene) == second, "Patch selection did not resolve the outer terrain root");
        secondContent.removeFromParent();
        check(TerrainSelection.resolve(second, scene) == null, "Unloaded tile remained an editable target");
        check(TerrainSelection.resolve(first, scene) == first, "Unloading another tile broke the remaining selection");
        scene.attachChild(secondContent);
        check(TerrainSelection.resolve(second, scene) == second, "Reloaded identity could not be selected");
        System.out.println("TERRAIN_SELECTION_PASS tile payload patch unload reload identity");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
