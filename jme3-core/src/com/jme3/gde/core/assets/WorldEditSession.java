package com.jme3.gde.core.assets;

import com.jme3.app.Application;
import com.jme3.app.state.BaseAppState;
import com.jme3.asset.AssetManager;
import com.jme3.bounding.BoundingBox;
import com.jme3.bounding.BoundingSphere;
import com.jme3.bounding.BoundingVolume;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldFileStore;
import com.jme3.scene.world.WorldNode;
import com.jme3.scene.world.WorldObject;
import com.jme3.scene.world.WorldStreamingState;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Scene-thread world editing and incremental snapshot capture, with worker-only IO.
 * The document adapter makes dirty/save races testable without an installed SDK.
 * The session starts with no selected regions and preserves weak undo identities.
 * First attach on the owning application, call requestSave from UI, and detach only
 * after its future completes when closing normally. Detach ends the session; an
 * interrupted writer may still publish a valid generation, requiring a fresh entry
 * on reopening. No scene mutation or dirty callback happens on the worker.
 * A save requested for newer edits waits for a following committed snapshot;
 * completion of an older in-flight save cannot claim the newer edits were saved.
 */
final class WorldEditSession extends BaseAppState {
    private static final Map<WorldNode, WorldEditSession> ACTIVE = new java.util.IdentityHashMap<>();

    static WorldEditSession find(WorldNode world) {
        return ACTIVE.get(world);
    }
    interface Document {
        long revision();
        void saved(long revision);
        void modified();
    }

    private final WorldNode world;
    private final AssetManager assets;
    private final Path assetRoot;
    private final String entryKey;
    private final Document document;
    private final WorldStreamingState streaming;
    private final com.jme3.terrain.geomipmap.WorldTerrainState terrain;
    private final ConcurrentLinkedQueue<Written> written = new ConcurrentLinkedQueue<>();
    private final Map<String, Tombstone> tombstones = new HashMap<>();
    private ExecutorService writer;
    private CompletableFuture<Void> saving;
    private boolean requested;
    private Capture capture;
    private volatile boolean closed;
    private long targetCellX;
    private long targetCellZ;
    private boolean inspectInlineContent = true;
    private final com.jme3.scene.SceneChangeListener inlineListener = this::inlineChanged;

    private void inlineChanged(Spatial spatial, com.jme3.scene.SceneChangeListener.Change change) {
        if (change == com.jme3.scene.SceneChangeListener.Change.ATTACHED && spatial.getParent() == world) {
            inspectInlineContent = true;
        }
    }

    void targetCell(long x, long z) {
        targetCellX = x;
        targetCellZ = z;
    }

    long targetCellX() {
        return targetCellX;
    }

    long targetCellZ() {
        return targetCellZ;
    }

    /** Preserve placement while externalizing legacy inline render objects on the next save. */
    private void adoptInlineTerrain() {
        for (com.jme3.scene.Spatial child : new ArrayList<>(world.getChildren())) {
            if (child instanceof com.jme3.terrain.geomipmap.TerrainQuad) {
                adopt(child, "terrain-object-" + java.util.UUID.randomUUID());
                document.modified();
            } else if (!world.isRuntimeChild(child) && hasStreamedGeometry(child)) {
                adopt(child, java.util.UUID.randomUUID().toString());
                document.modified();
            }
        }
    }

    private static boolean hasStreamedGeometry(Spatial spatial) {
        if (spatial.getQueueBucket() == com.jme3.renderer.queue.RenderQueue.Bucket.Sky) {
            return false;
        }
        if (spatial instanceof com.jme3.scene.Geometry) {
            return true;
        }
        if (spatial instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                if (hasStreamedGeometry(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    com.jme3.scene.Node adopt(com.jme3.scene.Spatial child, String id) {
        WorldContent content = new WorldContent(world.getWorldId(), id);
        content.setName(child.getName());
        content.setUserData("jme.world.bounds.auto", true);
        content.attachChild(child);
        // Preserve the live hierarchy while obtaining bounds. Runtime attachment is
        // transient and filtered from entry saves by WorldNode.
        streaming.getRuntimeRoot().attachChild(content);
        WorldObject descriptor = bounds(content, new WorldObject(id, "pending/" + id + ".j3o", 0, 0, 0, 0));
        world.addObject(descriptor);
        streaming.registerPrepared(descriptor, content);
        streaming.pinContent(id);
        return content;
    }
    private long maxCaptureNanos;
    private final java.util.concurrent.atomic.AtomicInteger retainedSnapshots = new java.util.concurrent.atomic.AtomicInteger();
    private int maxRetainedSnapshots;
    private final java.util.concurrent.atomic.AtomicLong retainedSnapshotBytes = new java.util.concurrent.atomic.AtomicLong();
    private long maxRetainedSnapshotBytes;
    private static final long SNAPSHOT_BUDGET = 128L * 1024 * 1024;
    private long savedEditRevision = Long.MIN_VALUE;

    WorldEditSession(WorldNode world, AssetManager assets, Path assetRoot, String entryKey, Document document) {
        this.world = world;
        this.assets = assets;
        this.assetRoot = assetRoot;
        this.entryKey = entryKey;
        this.document = document;
        streaming = new WorldStreamingState(world);
        streaming.deselectRegions();
        streaming.setPreserveEditorReferences(true);
        terrain = new com.jme3.terrain.geomipmap.WorldTerrainState(streaming);
    }

    AssetManager getAssets() {
        return assets;
    }

    WorldNode getWorld() {
        return world;
    }

    WorldStreamingState getStreaming() {
        return streaming;
    }

    long getMaxCaptureNanos() {
        return maxCaptureNanos;
    }

    int getMaxRetainedSnapshots() {
        return maxRetainedSnapshots;
    }

    long getMaxRetainedSnapshotBytes() {
        return maxRetainedSnapshotBytes;
    }

    synchronized boolean isSaving() {
        return saving != null && !saving.isDone();
    }

    synchronized CompletableFuture<Void> pendingSave() {
        return isSaving() ? saving : null;
    }

    synchronized CompletableFuture<Void> requestSave() {
        if (closed) {
            return CompletableFuture.failedFuture(new IOException("World editor session is closed"));
        }
        if (isSaving()) {
            long requestedRevision = document.revision();
            return saving.thenCompose(value -> {
                synchronized (WorldEditSession.this) {
                    return savedEditRevision >= requestedRevision ? CompletableFuture.completedFuture(null) : requestSave();
                }
            });
        }
        saving = new CompletableFuture<>();
        requested = true;
        return saving;
    }

    /** Scene-thread, after save/discard; pins are session-owned. Does not read files. */
    void selectRegion(long x0, long z0, long x1, long z1) {
        releasePins();
        streaming.selectRegion(x0, z0, x1, z1);
    }

    void deselectRegions() {
        releasePins();
        streaming.deselectRegions();
    }

    void changeRegion(long x0, long z0, long x1, long z1, boolean load) {
        releasePins();
        if (load) {
            streaming.addRegion(x0, z0, x1, z1);
        } else {
            streaming.removeRegion(x0, z0, x1, z1);
        }
    }

    private void releasePins() {
        for (WorldContent content : streaming.getPreparedContents()) {
            streaming.unpinContent(content.getObjectId());
        }
    }

    @Override
    protected void initialize(Application app) {
        if (ACTIVE.containsKey(world)) {
            throw new IllegalStateException("A world already has an active editing session");
        }
        ACTIVE.put(world, this);
        world.addSceneChangeListener(inlineListener);
        writer = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "jME-world-save");
            thread.setDaemon(true);
            return thread;
        });
        app.getStateManager().attach(streaming);
        app.getStateManager().attach(terrain);
    }

    @Override
    protected void onEnable() {
        if (closed) {
            throw new IllegalStateException("Reopen the world with a new edit session");
        }
    }

    @Override
    protected void onDisable() {
        endSession();
    }

    @Override
    protected void cleanup(Application app) {
        endSession();
        app.getStateManager().detach(terrain);
        app.getStateManager().detach(streaming);
        writer.shutdownNow();
    }

    private synchronized void endSession() {
        ACTIVE.remove(world, this);
        world.removeSceneChangeListener(inlineListener);
        closed = true;
        requested = false;
        if (capture != null) {
            capture.abort(new IOException("World editor closed during capture"));
        }
        capture = null;
        written.clear();
        tombstones.clear();
        if (isSaving()) {
            saving.completeExceptionally(new IOException("World editor closed before save completion"));
        }
    }

    @Override
    public void update(float tpf) {
        if (streaming.isInitialized() && inspectInlineContent) {
            inspectInlineContent = false;
            adoptInlineTerrain();
        }
        Written completed = written.poll();
        if (completed != null) {
            publish(completed);
            return;
        }
        synchronized (this) {
            if (requested && streaming.isInitialized()) {
                requested = false;
                try {
                    reconcileContent();
                    List<WorldObject> bounds = new ArrayList<>();
                    Map<String, WorldObject> descriptors = new HashMap<>();
                    for (WorldObject object : world.getObjects()) {
                        descriptors.put(object.getId(), object);
                    }
                    for (WorldContent source : streaming.getPreparedContents()) {
                        WorldObject descriptor = descriptors.get(source.getObjectId());
                        if (descriptor != null) {
                            bounds.add(bounds(source, descriptor));
                        }
                    }
                    world.updateObjects(bounds);
                    capture = new Capture(document.revision(), world.getRevision());
                    Capture started = capture;
                    writer.execute(() -> write(started));
                } catch (Throwable failure) {
                    fail(failure);
                }
            }
        }
        if (capture == null || capture.writing) {
            return;
        }
        Capture current = capture;
        try {
            if (current.failure != null) {
                throw new IOException("World snapshot writer failed", current.failure);
            }
            if (document.revision() != current.editRevision || world.getRevision() != current.worldRevision) {
                throw new IOException("World changed during snapshot capture; save again after finishing the edit");
            }
            long start = System.nanoTime();
            int count = 0;
            while (!current.remaining.isEmpty() && current.queue.remainingCapacity() > 0
                    && count < 2 && System.nanoTime() - start < 2_000_000) {
                WorldContent source = current.remaining.peekFirst();
                WorldObject descriptor = current.descriptors.get(source.getObjectId());
                long bytes = descriptor == null || descriptor.getEstimatedResidentBytes() == 0
                        ? 16L * 1024 * 1024 : descriptor.getEstimatedResidentBytes();
                long pending = retainedSnapshotBytes.get();
                if (pending != 0 && bytes > SNAPSHOT_BUDGET - pending) {
                    break;
                }
                current.remaining.removeFirst();
                if (!current.descriptors.containsKey(source.getObjectId())) {
                    continue;
                }
                long objectStart = System.nanoTime();
                WorldSaveSnapshot snapshot = WorldSaveSnapshot.capture(source, world.getWorldId(), entryKey);
                maxCaptureNanos = Math.max(maxCaptureNanos, System.nanoTime() - objectStart);
                synchronized (current) {
                    if (current.failure != null) {
                        snapshot.releasePayload();
                        throw new IOException("World snapshot writer failed during capture", current.failure);
                    }
                    snapshot.reservation = bytes;
                    retainedSnapshotBytes.addAndGet(bytes);
                    maxRetainedSnapshotBytes = Math.max(maxRetainedSnapshotBytes, retainedSnapshotBytes.get());
                    retainedSnapshots.incrementAndGet();
                    maxRetainedSnapshots = Math.max(maxRetainedSnapshots, retainedSnapshots.get());
                    current.snapshots.add(snapshot);
                    current.queue.add(snapshot);
                }
                count++;
            }
            if (current.remaining.isEmpty()) {
                if (document.revision() != current.editRevision || world.getRevision() != current.worldRevision) {
                    throw new IOException("World changed during snapshot capture");
                }
                current.writing = true;
                current.finished = true;
            }
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    static WorldObject bounds(WorldContent content, WorldObject previous) {
        boolean tile = content.getQuantity() == 1
                && content.getChild(0).getUserData("jme.world.terrain.span") instanceof Number;
        if (!tile && !Boolean.TRUE.equals(content.getUserData("jme.world.bounds.auto"))) {
            // Programmatically authored bounds can include nonvisual influence.
            return previous;
        }
        com.jme3.gde.core.scene.SceneGraphUpdates.update(content);
        BoundingVolume bound = content.getWorldBound();
        if (bound == null) {
            return previous;
        }
        double extentX;
        double extentZ;
        if (bound instanceof BoundingBox box) {
            extentX = box.getXExtent();
            extentZ = box.getZExtent();
        } else if (bound instanceof BoundingSphere sphere) {
            extentX = sphere.getRadius();
            extentZ = sphere.getRadius();
        } else {
            throw new IllegalArgumentException("Unsupported world content bound");
        }
        double minX = bound.getCenter().x - extentX;
        double minZ = bound.getCenter().z - extentZ;
        double maxX = bound.getCenter().x + extentX;
        double maxZ = bound.getCenter().z + extentZ;
        // Tile coverage is half-open; a shared border alone must not load an extra tile.
        if (tile) {
            if (maxX > minX) {
                maxX = Math.nextDown(maxX);
            }
            if (maxZ > minZ) {
                maxZ = Math.nextDown(maxZ);
            }
        }
        return previous.withBounds(minX, minZ, maxX, maxZ);
    }

    private void write(Capture current) {
        WorldSaveSnapshot[] active = new WorldSaveSnapshot[1];
        try {
            current.entrySnapshot.writeImages(assetRoot);
            Iterable<Map.Entry<String, WorldContent>> changes = () -> new java.util.Iterator<>() {
                private WorldSaveSnapshot next;

                @Override
                public boolean hasNext() {
                    if (active[0] != null) {
                        releaseSnapshot(active[0]);
                        active[0] = null;
                    }
                    while (next == null) {
                        if (current.failure != null || closed) {
                            throw new java.io.UncheckedIOException(new IOException("World capture aborted", current.failure));
                        }
                        next = current.queue.poll();
                        if (next != null) {
                            return true;
                        }
                        if (current.finished) {
                            return false;
                        }
                        try {
                            next = current.queue.poll(50, java.util.concurrent.TimeUnit.MILLISECONDS);
                        } catch (InterruptedException failure) {
                            Thread.currentThread().interrupt();
                            throw new java.io.UncheckedIOException(new IOException("World save interrupted", failure));
                        }
                    }
                    return true;
                }

                @Override
                public Map.Entry<String, WorldContent> next() {
                    if (!hasNext()) {
                        throw new java.util.NoSuchElementException();
                    }
                    active[0] = next;
                    next = null;
                    try {
                        active[0].writeImages(assetRoot);
                    } catch (IOException failure) {
                        throw new java.io.UncheckedIOException(failure);
                    }
                    WorldContent content = (WorldContent) active[0].getSpatial();
                    return new java.util.AbstractMap.SimpleImmutableEntry<>(content.getObjectId(), content);
                }
            };
            WorldNode saved = new WorldFileStore(assets, assetRoot).commitStreaming(entryKey, current.entry, changes);
            written.add(new Written(current, saved, null));
        } catch (Throwable failure) {
            current.abort(failure);
            written.add(new Written(current, null, failure));
        } finally {
            if (active[0] != null) {
                releaseSnapshot(active[0]);
            }
            WorldSaveSnapshot pending;
            while ((pending = current.queue.poll()) != null) {
                releaseSnapshot(pending);
            }
        }
    }

    private void releaseSnapshot(WorldSaveSnapshot snapshot) {
        retainedSnapshotBytes.addAndGet(-snapshot.reservation);
        retainedSnapshots.decrementAndGet();
        snapshot.releasePayload();
    }

    private void publish(Written completed) {
        if (closed || capture != completed.capture) {
            return;
        }
        if (completed.failure != null) {
            fail(completed.failure);
            return;
        }
        try {
            Capture current = completed.capture;
            world.acceptSaved(current.entry, completed.saved);
            Map<String, WorldObject> descriptors = new HashMap<>();
            for (WorldObject object : world.getObjects()) {
                descriptors.put(object.getId(), object);
            }
            for (WorldContent content : current.sources) {
                WorldObject object = descriptors.get(content.getObjectId());
                if (object != null) {
                    streaming.registerPrepared(object, content);
                }
            }
            for (WorldSaveSnapshot snapshot : current.snapshots) {
                snapshot.publishKeys();
            }
            document.saved(current.editRevision);
            savedEditRevision = current.editRevision;
            capture = null;
            synchronized (this) {
                saving.complete(null);
            }
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    private synchronized void fail(Throwable failure) {
        if (capture != null) {
            capture.abort(failure);
        }
        capture = null;
        document.modified();
        if (saving != null && !saving.isDone()) {
            saving.completeExceptionally(failure);
        }
    }

    /** Called after scene undo/redo; tombstones allow restoring an object deleted before the last save. */
    void undoRedoCompleted() {
        reconcileContent();
        Map<String, WorldObject> descriptors = new HashMap<>();
        for (WorldObject object : world.getObjects()) {
            descriptors.put(object.getId(), object);
        }
        for (WorldContent content : streaming.getPreparedContents()) {
            WorldObject descriptor = descriptors.get(content.getObjectId());
            if (descriptor != null) {
                streaming.registerPrepared(descriptor, content);
                streaming.pinContent(descriptor.getId());
            }
        }
        document.modified();
        terrain.forceUpdate();
    }

    private static boolean empty(WorldContent content) {
        if (content.getQuantity() != 0 || content.getLocalLightList().size() != 0 || content.getNumControls() != 0) {
            return false;
        }
        for (String key : content.getUserDataKeys()) {
            if (!key.startsWith("jme.world.")) {
                return false;
            }
        }
        return true;
    }

    private void reconcileContent() {
        Map<String, WorldObject> descriptors = new HashMap<>();
        for (WorldObject object : world.getObjects()) {
            descriptors.put(object.getId(), object);
        }
        for (WorldContent content : streaming.getPreparedContents()) {
            WorldObject descriptor = descriptors.get(content.getObjectId());
            if (descriptor != null && empty(content)) {
                tombstones.put(content.getObjectId(), new Tombstone(content, descriptor));
                world.removeObject(content.getObjectId());
                streaming.unpinContent(content.getObjectId());
            }
        }
        java.util.Iterator<Map.Entry<String, Tombstone>> iterator = tombstones.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Tombstone> entry = iterator.next();
            WorldContent content = entry.getValue().content.get();
            if (content == null) {
                iterator.remove();
            } else if (!empty(content)) {
                WorldObject descriptor = entry.getValue().descriptor;
                world.addObject(descriptor);
                streaming.registerPrepared(descriptor, content);
                streaming.pinContent(descriptor.getId());
                iterator.remove();
            }
        }
    }

    private final class Capture {
        final long editRevision;
        final long worldRevision;
        final WorldSaveSnapshot entrySnapshot;
        final List<WorldContent> sources;
        final ArrayDeque<WorldContent> remaining;
        final List<WorldSaveSnapshot> snapshots = new ArrayList<>();
        final java.util.concurrent.ArrayBlockingQueue<WorldSaveSnapshot> queue = new java.util.concurrent.ArrayBlockingQueue<>(2);
        volatile Throwable failure;
        volatile boolean finished;
        final Map<String, WorldObject> descriptors = new HashMap<>();
        WorldNode entry;
        boolean writing;

        synchronized void abort(Throwable cause) {
            failure = cause;
        }

        Capture(long editRevision, long worldRevision) {
            this.editRevision = editRevision;
            this.worldRevision = worldRevision;
            entrySnapshot = WorldSaveSnapshot.capture(world, world.getWorldId(), entryKey);
            snapshots.add(entrySnapshot);
            entry = (WorldNode) entrySnapshot.getSpatial();
            sources = streaming.getPreparedContents();
            remaining = new ArrayDeque<>(sources);
            for (WorldObject object : world.getObjects()) {
                descriptors.put(object.getId(), object);
            }
            for (WorldContent source : sources) {
                if (source.getParent() == streaming.getRuntimeRoot()) {
                    streaming.pinContent(source.getObjectId());
                }
            }
        }
    }

    private static final class Tombstone {
        final java.lang.ref.WeakReference<WorldContent> content;
        final WorldObject descriptor;

        Tombstone(WorldContent content, WorldObject descriptor) {
            this.content = new java.lang.ref.WeakReference<>(content);
            this.descriptor = descriptor;
        }
    }

    private static final class Written {
        final Capture capture;
        final WorldNode saved;
        final Throwable failure;

        Written(Capture capture, WorldNode saved, Throwable failure) {
            this.capture = capture;
            this.saved = saved;
            this.failure = failure;
        }
    }
}
