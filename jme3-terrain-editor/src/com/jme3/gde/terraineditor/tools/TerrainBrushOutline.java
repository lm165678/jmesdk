package com.jme3.gde.terraineditor.tools;

import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.scene.Mesh;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.VertexBuffer;
import com.jme3.terrain.Terrain;

/** Smooth line contours sample the terrain instead of drawing a low-poly wire sphere. */
final class TerrainBrushOutline extends Mesh {
    private static final int SEGMENTS = 96;

    TerrainBrushOutline() {
        setMode(Mode.Lines);
    }

    void update(float radius, boolean square, Vector3f center, Spatial root) {
        float[] vertices = new float[SEGMENTS * 2 * 3 * 2];
        int offset = 0;
        java.util.List<Terrain> terrains = new java.util.ArrayList<>();
        collect(root, terrains);
        Vector2f sample = new Vector2f();
        for (int ring = 0; ring < 2; ring++) {
            float size = radius * (ring == 0 ? 1f : 0.5f);
            for (int segment = 0; segment < SEGMENTS; segment++) {
                for (int end = 0; end < 2; end++) {
                    double angle = (segment + end) * Math.PI * 2 / SEGMENTS;
                    float x = (float) Math.cos(angle);
                    float z = (float) Math.sin(angle);
                    if (square) {
                        float length = Math.max(Math.abs(x), Math.abs(z));
                        x /= length;
                        z /= length;
                    }
                    x *= size;
                    z *= size;
                    float height = Float.NaN;
                    for (Terrain terrain : terrains) {
                        height = terrain.getHeight(sample.set(center.x + x, center.z + z));
                        if (Float.isFinite(height)) {
                            height += ((Spatial) terrain).getWorldTranslation().y;
                            break;
                        }
                    }
                    vertices[offset++] = x;
                    vertices[offset++] = (Float.isFinite(height) ? height - center.y : 0f) + 0.08f;
                    vertices[offset++] = z;
                }
            }
        }
        setBuffer(VertexBuffer.Type.Position, 3, vertices);
        updateBound();
    }

    private static void collect(Spatial root, java.util.List<Terrain> terrains) {
        if (root instanceof Terrain terrain) {
            terrains.add(terrain);
        } else if (root instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                collect(child, terrains);
            }
        }
    }
}
