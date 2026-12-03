package com.jme3.gde.core.assets;

import com.jme3.gde.core.scene.SceneApplication;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.Timer;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/** Region workspace accompanying the ordinary scene viewport and terrain tools. */
final class WorldEditorTopComponent extends TopComponent {
    private final WorldEditorPanel panel;
    private final WorldEditSession session;
    private final AssetDataObject data;
    private final WorldMapPreview previews = new WorldMapPreview();
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final Timer refresh;

    WorldEditorTopComponent(AssetDataObject data, WorldEditSession session) {
        this.data = data;
        this.session = session;
        setLayout(new BorderLayout());
        setDisplayName(WorldEditorMessages.text("title") + " — " + data.getPrimaryFile().getNameExt());
        panel = new WorldEditorPanel(new WorldEditorPanel.Commands() {
            @Override
            public void target(WorldRegionMap.Region region) {
                SceneApplication.getApplication().enqueue(() -> {
                    session.targetCell(region.x0(), region.z0());
                    return null;
                });
            }

            @Override
            public void navigate(WorldRegionMap.Region region) {
                SceneApplication.getApplication().enqueue(() -> {
                    var world = session.getWorld();
                    var camera = SceneApplication.getApplication().getCamera();
                    var request = SceneApplication.getApplication().getCurrentSceneRequest();
                    if (request != null && request.getRootNode() == world && session.isEnabled()) {
                        WorldEditorSupport.navigate(world, camera, region.x0(), region.z0());
                    }
                    return null;
                });
            }

            @Override
            public void region(WorldRegionMap.Region region, boolean load) {
                afterSave(() -> session.changeRegion(region.x0(), region.z0(), region.x1(), region.z1(), load));
            }

            @Override
            public void unloadAll() {
                afterSave(session::deselectRegions);
            }

            @Override
            public void save() {
                afterSave(() -> { });
            }

            @Override
            public void retry() {
                SceneApplication.getApplication().enqueue(() -> {
                    session.getStreaming().retryFailed();
                    return null;
                });
            }

            @Override
            public void terrain(WorldRegionMap.Region region, boolean add) {
                authorTerrain(region, add);
            }

            @Override
            public void budget(int mebibytes) {
                SceneApplication.getApplication().enqueue(() -> {
                    try {
                        session.getStreaming().setResidencyBudget(256, mebibytes * 1024L * 1024, 16L * 1024 * 1024);
                    } catch (IllegalArgumentException invalid) {
                        WorldEditorSupport.error(invalid);
                    }
                    return null;
                });
            }
        }, org.openide.util.Lookup.getDefault().lookup(WorldRegionAuthoring.class) != null);
        add(panel, BorderLayout.CENTER);
        refresh = new Timer(250, event -> refreshSnapshot());
    }

    private void authorTerrain(WorldRegionMap.Region region, boolean add) {
        panel.busy(true);
        WorldEditorSupport.save(data).whenComplete((saved, failure) -> {
            if (failure != null) {
                EventQueue.invokeLater(() -> {
                    panel.busy(false);
                    WorldEditorSupport.error(failure);
                });
                return;
            }
            SceneApplication.getApplication().enqueue(() -> {
                try {
                    if (data.isModified()) {
                        throw new IllegalStateException(WorldEditorMessages.text("changedDuringSave"));
                    }
                    WorldRegionAuthoring provider = org.openide.util.Lookup.getDefault().lookup(WorldRegionAuthoring.class);
                    if (provider == null) {
                        throw new IllegalStateException(WorldEditorMessages.text("terrainModuleUnavailable"));
                    }
                    WorldRegionAuthoring.Context context = new WorldRegionAuthoring.Context() {
                        @Override public com.jme3.scene.world.WorldNode world() { return session.getWorld(); }
                        @Override public com.jme3.asset.AssetManager assets() { return session.getAssets(); }
                        @Override public com.jme3.scene.world.WorldStreamingState streaming() { return session.getStreaming(); }
                        @Override public long editRevision() { return data.getModificationRevision(); }
                        @Override public boolean isCurrent() {
                            var request = SceneApplication.getApplication().getCurrentSceneRequest();
                            return request != null && request.getRootNode() == session.getWorld()
                                    && request.getDataObject() == data && session.isEnabled();
                        }
                        @Override public void modified() { data.setModified(true); }
                        @Override public void addUndo(com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit edit) {
                            var undo = org.openide.util.Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class);
                            if (undo != null) {
                                undo.addEdit(WorldEditorTopComponent.this, edit);
                            }
                        }
                    };
                    provider.edit(context, region.x0(), region.z0(), region.x1(), region.z1(), add)
                            .whenComplete((value, error) -> EventQueue.invokeLater(() -> {
                                panel.busy(false);
                                if (error != null) {
                                    WorldEditorSupport.error(error);
                                }
                            }));
                } catch (RuntimeException error) {
                    EventQueue.invokeLater(() -> panel.busy(false));
                    WorldEditorSupport.error(error);
                }
                return null;
            });
        });
    }

    private void afterSave(Runnable change) {
        panel.busy(true);
        WorldEditorSupport.save(data).whenComplete((result, failure) -> {
            if (failure != null) {
                EventQueue.invokeLater(() -> {
                    panel.busy(false);
                    WorldEditorSupport.error(failure);
                });
                return;
            }
            SceneApplication.getApplication().enqueue(() -> {
                try {
                    if (data.isModified()) {
                        throw new IllegalStateException(WorldEditorMessages.text("changedDuringSave"));
                    }
                    change.run();
                } catch (RuntimeException exception) {
                    WorldEditorSupport.error(exception);
                } finally {
                    EventQueue.invokeLater(() -> panel.busy(false));
                }
                return null;
            });
        });
    }

    private void refreshSnapshot() {
        if (!refreshPending.compareAndSet(false, true)) {
            return;
        }
        SceneApplication.getApplication().enqueue(() -> {
            var streaming = session.getStreaming();
            var index = streaming.getSpatialIndex();
            var selected = streaming.getSelectedCells();
            int active = streaming.getActiveCount();
            int resident = streaming.getResidentCount();
            int pending = streaming.getPendingLoadCount();
            int failed = streaming.getFailedIds().size();
            int limited = streaming.getBudgetLimitedCount();
            int queued = streaming.getQueuedLoadCount();
            long bytes = streaming.getReservedBytes();
            long budget = streaming.getResidencyBudget();
            var world = session.getWorld();
            var thumbnails = previews.capture(world, data.getModificationRevision());
            var camera = SceneApplication.getApplication().getCamera();
            var location = world.worldToLocal(camera.getLocation(), null);
            var direction = world.getWorldRotation().inverse().mult(camera.getDirection());
            double cellX = location.x / world.getCellSize();
            double cellZ = location.z / world.getCellSize();
            EventQueue.invokeLater(() -> {
                try {
                    panel.snapshot(index, selected, active, resident, pending, failed, limited, queued, bytes, budget);
                    panel.map.visual(thumbnails, cellX, cellZ, direction.x, direction.z);
                } finally {
                    refreshPending.set(false);
                }
            });
            return null;
        });
    }

    void showWorkspace() {
        var mode = WindowManager.getDefault().findMode("properties");
        if (mode != null && !isOpened()) {
            mode.dockInto(this);
        }
        open();
        requestVisible();
    }

    @Override
    public int getPersistenceType() {
        return PERSISTENCE_NEVER;
    }

    @Override
    protected String preferredID() {
        return "WorldEditor";
    }

    @Override
    protected void componentOpened() {
        refresh.start();
        refreshSnapshot();
    }

    @Override
    protected void componentClosed() {
        refresh.stop();
    }
}
