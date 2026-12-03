package com.jme3.gde.core.assets;

import com.jme3.asset.AssetManager;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.scene.world.WorldNode;
import com.jme3.scene.world.WorldStreamingState;
import java.util.concurrent.CompletableFuture;

/** Optional terrain-module operations for the world region map. */
public interface WorldRegionAuthoring {
    /**
     * Starts an add/remove transaction after the world has been saved. Called on
     * the owning scene thread. Workers may only use captured metadata and detached
     * assets; installation must check both revision and current workspace again.
     * <pre>{@code
     * // 第一步：世界地图框选，先异步保存当前修改。
     * // 第二步：场景线程调用提供者，后台读取邻居并创建候选地块。
     * provider.edit(context, x0, z0, x1, z1, true);
     * // 第三步：成功后登记一次撤销，继续编辑；文件在下一次保存时提交。
     * }</pre>
     */
    CompletableFuture<Void> edit(Context context, long x0, long z0, long x1, long z1, boolean add);

    /** Scene-thread workspace access; asset manager is also available to detached IO workers. */
    interface Context {
        WorldNode world();
        AssetManager assets();
        WorldStreamingState streaming();
        long editRevision();
        boolean isCurrent();
        void modified();
        void addUndo(AbstractUndoableSceneEdit edit);
    }
}
