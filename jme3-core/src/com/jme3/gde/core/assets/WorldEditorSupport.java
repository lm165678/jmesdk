package com.jme3.gde.core.assets;

import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.scene.world.WorldNode;
import java.awt.EventQueue;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileUtil;

/**
 * World entry routing and asynchronous save lifecycle. Ordinary J3O saves are unchanged.
 * 第一步：场景打开前调用 prepare；第二步：沿用 Scene Composer 打开同一个 WorldNode。
 * 第三步：保存/关闭世界时等待 save 的 future，不能把入口当普通场景直接导出。
 * All graph work is queued to the scene thread. UI never waits for disk IO.
 */
public final class WorldEditorSupport {
    private static final Map<AssetDataObject, Workspace> OPEN = new ConcurrentHashMap<>();
    private static final SceneListener LISTENER = new SceneListener() {
        @Override
        public void sceneOpened(SceneRequest request) {
            if (request.getRootNode() instanceof WorldNode world && request.getDataObject() instanceof AssetDataObject data) {
                Workspace workspace = OPEN.get(data);
                if (workspace != null && workspace.session.getWorld() == world) {
                    SceneApplication.getApplication().enqueue(() -> {
                        if (!workspace.session.isInitialized()) {
                            SceneApplication.getApplication().getStateManager().attach(workspace.session);
                        }
                        return null;
                    });
                    EventQueue.invokeLater(workspace.window::showWorkspace);
                }
            }
            closeOthers(request);
        }

        @Override
        public void sceneClosed(SceneRequest request) {
            EventQueue.invokeLater(() -> closeOthers(SceneApplication.getApplication().getCurrentSceneRequest()));
        }

        @Override
        public void previewCreated(PreviewRequest request) {
        }
    };
    private static boolean listening;

    private WorldEditorSupport() {
    }

    /** Scene-thread teleport to a cell center, retaining local altitude and viewing direction. */
    static void navigate(WorldNode world, com.jme3.renderer.Camera camera, long x, long z) {
        var local = world.worldToLocal(camera.getLocation(), null);
        local.x = (float) ((x + .5) * world.getCellSize());
        local.z = (float) ((z + .5) * world.getCellSize());
        camera.setLocation(world.localToWorld(local, null));
    }

    /** EDT before SceneApplication.openScene. Returns immediately without loading any region. */
    public static void prepare(WorldNode world, AssetDataObject data, ProjectAssetManager assets) throws IOException {
        if (WorldAssetDeletion.isDeleting(data.getPrimaryFile())) {
            throw new IOException("World deletion is in progress");
        }
        Workspace existing = OPEN.get(data);
        if (existing != null && existing.session.getWorld() == world) {
            return;
        }
        var root = FileUtil.toFile(assets.getAssetFolder());
        if (root == null || FileUtil.toFile(data.getPrimaryFile()) == null) {
            throw new IOException(WorldEditorMessages.text("requiresLocal"));
        }
        String entry = FileUtil.getRelativePath(assets.getAssetFolder(), data.getPrimaryFile());
        if (entry == null) {
            throw new IOException(WorldEditorMessages.text("requiresLocal"));
        }
        if (!listening) {
            SceneApplication.getApplication().addSceneListener(LISTENER);
            listening = true;
        }
        WorldEditSession session = new WorldEditSession(world, assets, root.toPath(), entry, new WorldEditSession.Document() {
            @Override
            public long revision() {
                return data.getModificationRevision();
            }

            @Override
            public void saved(long revision) {
                data.markSavedRevision(revision);
            }

            @Override
            public void modified() {
                data.setModified(true);
            }
        });
        Workspace replacement = new Workspace(session, new WorldEditorTopComponent(data, session));
        OPEN.put(data, replacement);
        if (existing != null) {
            dispose(existing);
        }
    }

    static boolean isOpenForDeletion(AssetDataObject data) throws IOException {
        if (EventQueue.isDispatchThread()) {
            return OPEN.containsKey(data);
        }
        java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            EventQueue.invokeAndWait(() -> open.set(OPEN.containsKey(data)));
        } catch (Exception failure) {
            throw new IOException("Cannot check world editor ownership", failure);
        }
        return open.get();
    }

    public static boolean isWorld(AssetDataObject data) {
        return data != null && (data.savable instanceof WorldNode || OPEN.containsKey(data));
    }

    /** Current requested save only; closing waits before asking about newer edits. */
    public static CompletableFuture<Void> pendingSave(AssetDataObject data) {
        Workspace workspace = OPEN.get(data);
        return workspace == null ? null : workspace.session.pendingSave();
    }

    /** Scene-thread insertion. World roots create a unique payload; ordinary parents retain normal behavior. */
    public static com.jme3.scene.Node attachObject(com.jme3.scene.Node parent, com.jme3.scene.Spatial child) {
        if (child instanceof WorldNode || child instanceof com.jme3.scene.world.WorldContent || isManagedContainer(child)) {
            throw new IllegalArgumentException(WorldEditorMessages.text("internalData"));
        }
        if (!(parent instanceof WorldNode world)) {
            parent.attachChild(child);
            return parent;
        }
        WorldEditSession session = WorldEditSession.find(world);
        if (session == null) {
            throw new IllegalStateException(WorldEditorMessages.text("openFailed"));
        }
        String id = java.util.UUID.randomUUID().toString();
        if (child instanceof com.jme3.terrain.geomipmap.TerrainQuad tile) {
            placeTerrain(world, tile);
            id = "terrain-" + session.targetCellX() + "-" + session.targetCellZ();
        }
        return session.adopt(child, id);
    }

    /**
     * Fits new terrain to the selected world cell; normal scenes retain wizard sizing.
     * Must run before cooking collision on the owning scene thread.
     * 第一步：在世界区域图选择目标格；第二步：创建 Terrain，跨度和位置自动匹配。
     * 第三步：保存世界后使用区域加载/卸载；已有内嵌地形迁移保留原始位置和大小。
     */
    public static void placeTerrain(WorldNode world, com.jme3.terrain.geomipmap.TerrainQuad tile) {
        WorldEditSession session = WorldEditSession.find(world);
        if (session == null) {
            throw new IllegalStateException(WorldEditorMessages.text("openFailed"));
        }
        validateTerrainTarget(world);
        float span = (float) world.getCellSize();
        float spacing = span / (tile.getTerrainSize() - 1);
        tile.setLocalScale(spacing, tile.getLocalScale().y, spacing);
        tile.setLocalTranslation((float) ((session.targetCellX() + .5) * span), tile.getLocalTranslation().y,
                (float) ((session.targetCellZ() + .5) * span));
        tile.setUserData("jme.world.terrain.span", span);
    }

    /** Scene-thread preflight before terrain image/collision generation; ordinary scenes do not call this. */
    public static void validateTerrainTarget(WorldNode world) {
        WorldEditSession session = WorldEditSession.find(world);
        if (session == null) {
            throw new IllegalStateException(WorldEditorMessages.text("openFailed"));
        }
        double minX = session.targetCellX() * world.getCellSize();
        double minZ = session.targetCellZ() * world.getCellSize();
        double maxX = minX + world.getCellSize();
        double maxZ = minZ + world.getCellSize();
        for (var object : world.getObjects()) {
            if (object.getId().startsWith("terrain-") && object.getMaxX() > minX && object.getMinX() < maxX
                    && object.getMaxZ() > minZ && object.getMinZ() < maxZ) {
                throw new IllegalArgumentException(WorldEditorMessages.text("terrainCellOccupied"));
            }
        }
    }

    /** Metadata containers must not be copied, deleted or transformed independently. Children remain editable. */
    public static boolean isManagedContainer(com.jme3.scene.Spatial spatial) {
        return spatial instanceof WorldNode || spatial instanceof com.jme3.scene.world.WorldContent
                || spatial.getParent() instanceof WorldNode world && world.isRuntimeChild(spatial);
    }

    /** Scene-thread edit preflight. All indexed content touching the stroke must be active before mutation. */
    public static boolean areaReady(com.jme3.scene.Spatial root, float minX, float minZ, float maxX, float maxZ) {
        if (!(root instanceof WorldNode world)) {
            return true;
        }
        WorldEditSession session = WorldEditSession.find(world);
        if (session == null) {
            return false;
        }
        var streaming = session.getStreaming();
        var index = streaming.getSpatialIndex();
        if (index == null) {
            return false;
        }
        var affected = index.rectangle(index.cell(minX), index.cell(minZ), index.cell(maxX), index.cell(maxZ));
        for (var object : affected) {
            if (streaming.findActiveContent(object.getId()) == null) {
                return false;
            }
        }
        for (var object : affected) {
            streaming.pinContent(object.getId());
        }
        return true;
    }

    /** Completes on the scene thread after atomic publication, or exceptionally without clearing dirty. */
    public static CompletableFuture<Void> save(AssetDataObject data) {
        Workspace workspace = OPEN.get(data);
        if (workspace == null) {
            return CompletableFuture.failedFuture(new IOException(WorldEditorMessages.text("openFailed")));
        }
        CompletableFuture<Void> result = new CompletableFuture<>();
        SceneApplication.getApplication().enqueue(() -> {
            try {
                SceneApplication.getApplication().flushEditorCollision();
                SceneApplication.getApplication().saveEditorDisplayOutput(data);
                SceneApplication.resetPhysicsBeforeSave(data);
                workspace.session.requestSave().whenComplete((value, failure) -> {
                    if (failure == null) {
                        result.complete(null);
                    } else {
                        result.completeExceptionally(failure);
                    }
                });
            } catch (RuntimeException exception) {
                result.completeExceptionally(exception);
            }
            return null;
        });
        return result;
    }

    /** Scene-thread notification after the queued undo/redo graph mutation. */
    public static void undoRedoCompleted() {
        SceneRequest current = SceneApplication.getApplication().getCurrentSceneRequest();
        Workspace workspace = current == null ? null : OPEN.get(current.getDataObject());
        if (workspace != null) {
            workspace.session.undoRedoCompleted();
        }
    }

    private static void closeOthers(SceneRequest request) {
        for (var entry : OPEN.entrySet()) {
            if (request == null || entry.getKey() != request.getDataObject()
                    || entry.getValue().session.getWorld() != request.getRootNode()) {
                if (OPEN.remove(entry.getKey(), entry.getValue())) {
                    dispose(entry.getValue());
                }
            }
        }
    }

    private static void dispose(Workspace workspace) {
        EventQueue.invokeLater(workspace.window::close);
        SceneApplication.getApplication().enqueue(() -> {
            SceneApplication.getApplication().getStateManager().detach(workspace.session);
            return null;
        });
    }

    public static void error(Throwable failure) {
        while (failure instanceof java.util.concurrent.CompletionException && failure.getCause() != null) {
            failure = failure.getCause();
        }
        java.util.logging.Logger.getLogger(WorldEditorSupport.class.getName()).log(
                java.util.logging.Level.WARNING, "World editor", failure);
        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                WorldEditorMessages.text("operationFailed") + " " + failure.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
    }

    private record Workspace(WorldEditSession session, WorldEditorTopComponent window) { }
}
