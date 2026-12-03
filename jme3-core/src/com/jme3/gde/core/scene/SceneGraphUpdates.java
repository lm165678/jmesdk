package com.jme3.gde.core.scene;

import com.jme3.scene.Spatial;

/** Geometric refresh after editor transactions, preserving inherited state ordering. */
public final class SceneGraphUpdates {
    private SceneGraphUpdates() {
    }

    /**
     * Refreshes from the actual scene root so parent lights and parameter overrides
     * are ready before descendants. Call on the owning scene thread after a batch,
     * once rather than once per object. Ordinary attachment still uses the next
     * normal application geometric pass when no immediate query is needed.
     * <pre>{@code
     * // 第一步：场景线程完成一批对象变换/挂载。
     * parent.attachChild(model);
     * // 第二步：需要立即射线选取或计算包围范围时，从实际根节点更新。
     * SceneGraphUpdates.update(parent);
     * // 第三步：现在再读取 model.getWorldBound() 等派生状态。
     * }</pre>
     */
    public static void update(Spatial spatial) {
        while (spatial.getParent() != null) {
            spatial = spatial.getParent();
        }
        spatial.updateGeometricState();
    }
}
