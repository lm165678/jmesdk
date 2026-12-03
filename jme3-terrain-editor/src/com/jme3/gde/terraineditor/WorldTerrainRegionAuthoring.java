package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.WorldRegionAuthoring;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.scene.world.WorldNode;
import java.util.concurrent.CompletableFuture;
import org.openide.util.RequestProcessor;
import org.openide.util.lookup.ServiceProvider;

/** Terrain plug-in implementation for world-map creation/removal; owns detached IO only. */
@ServiceProvider(service = WorldRegionAuthoring.class)
public final class WorldTerrainRegionAuthoring implements WorldRegionAuthoring {
    @Override
    public CompletableFuture<Void> edit(Context context, long x0, long z0, long x1, long z1, boolean add) {
        long revision = context.editRevision();
        long indexRevision = context.world().getRevision();
        WorldNode snapshot = (WorldNode) context.world().clone();
        var assets = context.assets();
        CompletableFuture<Void> result = new CompletableFuture<>();
        RequestProcessor.getDefault().post(() -> {
            try {
                var plan = WorldTerrainRegionEdit.build(snapshot, assets, x0, z0, x1, z1, add);
                SceneApplication.getApplication().enqueue(() -> {
                    try {
                        if (!context.isCurrent() || revision != context.editRevision()
                                || indexRevision != context.world().getRevision()) {
                            throw new IllegalStateException(TerrainMessages.text("regionChanged"));
                        }
                        if (!plan.isEmpty()) {
                            var edit = plan.edit(context);
                            edit.sceneRedo();
                            context.addUndo(edit);
                        }
                        result.complete(null);
                    } catch (Throwable failure) {
                        result.completeExceptionally(failure);
                    }
                    return null;
                });
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }
}
