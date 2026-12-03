package com.jme3.gde.core.scene;

import com.jme3.scene.Spatial;
import com.jme3.scene.vegetation.VegetationInstancedNode;

/** Placement identity handling for intentional copies, separate from save/undo snapshots. */
public final class SceneCopyIdentity {
    private SceneCopyIdentity() {
    }

    /**
     * Gives every copied vegetation collection a new namespace and placement IDs.
     * Call once on the detached copy on the scene thread, before attaching it;
     * never call on an undo/save clone or a cut/move retaining its identity.
     * <pre>{@code
     * // 第一步：复制普通场景对象，原集合与实例 ID 保持不变。
     * Spatial duplicate = source.clone(true);
     * // 第二步：给有意新增的集合分配新身份，再挂回场景。
     * SceneCopyIdentity.renew(duplicate);
     * parent.attachChild(duplicate);
     * // 第三步：撤销保存此 duplicate 本身；重做复用它，不再次分配 ID。
     * }</pre>
     * @param copy detached intentional duplicate, never the source
     */
    public static void renew(Spatial copy) {
        if (copy.getParent() != null) {
            throw new IllegalArgumentException("Assign copy identities before attaching the new object");
        }
        copy.depthFirstTraversal(spatial -> {
            if (spatial instanceof VegetationInstancedNode vegetation) {
                vegetation.regenerateIdentity();
            }
        });
    }
}
