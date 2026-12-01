package com.jme3.gde.terraineditor;

import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.bullet.util.CollisionShapeFactory;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.renderer.Camera;
import com.jme3.scene.Node;
import com.jme3.scene.control.Control;
import com.jme3.terrain.geomipmap.TerrainLodControl;
import com.jme3.terrain.geomipmap.TerrainQuad;
import java.util.function.Consumer;

/** Rebuilds a terrain tile without modifying the source; swaps are scene-thread undo operations. */
final class TerrainRebuildEdit extends AbstractUndoableSceneEdit {
    private final TerrainQuad before;
    private final TerrainQuad after;
    private final Node parent;
    private final int index;
    private final Consumer<TerrainQuad> changed;
    private final boolean beforeLodEnabled;
    private final boolean afterLodEnabled;

    TerrainRebuildEdit(TerrainQuad before, TerrainQuad after, Consumer<TerrainQuad> changed) {
        this.before = before;
        this.after = after;
        parent = before.getParent();
        if (parent == null) {
            throw new IllegalArgumentException("The terrain must belong to a scene node.");
        }
        index = parent.getChildIndex(before);
        this.changed = changed;
        beforeLodEnabled = before.getControl(TerrainLodControl.class) != null
                && before.getControl(TerrainLodControl.class).isEnabled();
        afterLodEnabled = after.getControl(TerrainLodControl.class) != null
                && after.getControl(TerrainLodControl.class).isEnabled();
    }

    /**
     * 第一步：在场景线程读取原 TerrainQuad 和目标分辨率、分块、局部边长。
     * 第二步：build 创建重采样后的候选对象，原对象保持不变。
     * 第三步：sceneRedo 安装候选并登记撤销；sceneUndo 恢复完整原对象。
     * Lower resolution cannot retain lost detail in the rebuilt mesh; undo retains
     * the original mesh. Layer textures keep their normalized coverage/resolution.
     */
    static TerrainQuad build(TerrainQuad source, int quads, int patchQuads,
            float width, float depth, Camera camera) {
        if (quads < 32 || quads > 4096 || (quads & (quads - 1)) != 0
                || patchQuads < 8 || patchQuads >= quads || (patchQuads & (patchQuads - 1)) != 0
                || !Float.isFinite(width) || width <= 0 || !Float.isFinite(depth) || depth <= 0) {
            throw new IllegalArgumentException("Invalid terrain dimensions or patch resolution.");
        }
        for (var child : source.getChildren()) {
            if (!(child instanceof TerrainQuad) && !(child instanceof com.jme3.terrain.geomipmap.TerrainPatch)) {
                throw new IllegalArgumentException("Move attached scene objects out of the terrain root before rebuilding.");
            }
        }
        float[] heights = resample(source.getHeightMap(), source.getTerrainSize(), quads + 1);
        TerrainQuad result = new TerrainQuad(source.getName(), patchQuads + 1, quads + 1, heights);
        result.setLocalTransform(source.getLocalTransform().clone());
        result.setLocalScale(width / quads, source.getLocalScale().y, depth / quads);
        result.setMaterial(source.getMaterial());
        result.setShadowMode(source.getShadowMode());
        result.setQueueBucket(source.getQueueBucket());
        result.setCullHint(source.getLocalCullHint());
        result.setBatchHint(source.getBatchHint());
        for (String key : source.getUserDataKeys()) {
            result.setUserData(key, source.getUserData(key));
        }
        for (var light : source.getLocalLightList()) {
            result.addLight(light);
        }
        result.updateGeometricState();
        com.jme3.util.clone.Cloner cloner = new com.jme3.util.clone.Cloner();
        cloner.setClonedValue(source, result);
        for (int i = 0; i < source.getNumControls(); i++) {
            Control control = source.getControl(i);
            if (control instanceof com.jme3.terrain.geomipmap.NormalRecalcControl normal) {
                result.getControl(com.jme3.terrain.geomipmap.NormalRecalcControl.class).setEnabled(normal.isEnabled());
            } else if (control instanceof TerrainLodControl lod) {
                TerrainLodControl replacement = new TerrainLodControl(result, camera);
                replacement.setLodCalculator(lod.getLodCalculator().clone());
                replacement.setEnabled(lod.isEnabled());
                result.addControl(replacement);
            } else if (control instanceof RigidBodyControl body) {
                if (body.getMass() != 0f) {
                    throw new IllegalArgumentException("Dynamic terrain bodies cannot be rebuilt.");
                }
                RigidBodyControl replacement = cloner.clone(body);
                replacement.setCollisionShape(CollisionShapeFactory.createMeshShape(result));
                result.addControl(replacement);
            } else {
                result.addControl(cloner.clone(control));
            }
        }
        return result;
    }

    static float[] resample(float[] source, int sourceSize, int targetSize) {
        float[] output = new float[targetSize * targetSize];
        for (int z = 0; z < targetSize; z++) {
            float sz = (float) z * (sourceSize - 1) / (targetSize - 1);
            int z0 = Math.min((int) sz, sourceSize - 1);
            int z1 = Math.min(z0 + 1, sourceSize - 1);
            float dz = sz - z0;
            for (int x = 0; x < targetSize; x++) {
                float sx = (float) x * (sourceSize - 1) / (targetSize - 1);
                int x0 = Math.min((int) sx, sourceSize - 1);
                int x1 = Math.min(x0 + 1, sourceSize - 1);
                float dx = sx - x0;
                float a = source[z0 * sourceSize + x0] * (1 - dx) + source[z0 * sourceSize + x1] * dx;
                float b = source[z1 * sourceSize + x0] * (1 - dx) + source[z1 * sourceSize + x1] * dx;
                output[z * targetSize + x] = a * (1 - dz) + b * dz;
            }
        }
        return output;
    }

    @Override
    public void sceneUndo() {
        replace(after, before);
    }

    @Override
    public void sceneRedo() {
        replace(before, after);
    }

    private void replace(TerrainQuad outgoing, TerrainQuad incoming) {
        if (outgoing.getParent() != parent) {
            throw new IllegalStateException("The terrain has moved since rebuild.");
        }
        TerrainLodControl oldLod = outgoing.getControl(TerrainLodControl.class);
        if (oldLod != null) {
            oldLod.setEnabled(false);
        }
        parent.detachChild(outgoing);
        parent.attachChildAt(incoming, Math.min(index, parent.getQuantity()));
        parent.updateGeometricState();
        TerrainLodControl newLod = incoming.getControl(TerrainLodControl.class);
        if (newLod != null) {
            newLod.setEnabled(incoming == before ? beforeLodEnabled : afterLodEnabled);
        }
        changed.accept(incoming);
    }

    @Override
    public String getPresentationName() {
        return TerrainMessages.text("rebuild");
    }
}
