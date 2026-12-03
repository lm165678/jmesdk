package com.jme3.gde.core.assets;

import com.jme3.app.Application;
import com.jme3.app.state.AppStateManager;
import com.jme3.export.JmeExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.terraineditor.WorldTerrainCreation;
import com.jme3.light.DirectionalLight;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector2f;
import com.jme3.renderer.Camera;
import com.jme3.scene.Node;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldNode;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.Texture;
import com.jme3.texture.image.ImageRaster;
import com.jme3.texture.plugins.AWTLoader;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import org.openide.filesystems.LocalFileSystem;

/** Actual async save/dirty-race/failure test using real world files, without launching the SDK. */
public final class WorldEditSessionSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output);
        Path root = Files.createTempDirectory(output, "edit-session-project-");
        LocalFileSystem filesystem = new LocalFileSystem();
        filesystem.setRootDirectory(root.toFile());
        ProjectAssetManager assets = new ProjectAssetManager(filesystem.getRoot());
        assets.registerLocator(root.toString(), RootLockingFileLocator.class);
        assets.registerLoader(AWTLoader.class, "png");
        WorldNode world = WorldTerrainCreation.create(assets, "World.j3o",
                new WorldTerrainCreation.Settings(1, 64, 16, 128, 64, false), () -> false, ignored -> { });
        world.addLight(new DirectionalLight());
        WorldNode originalGeneration = (WorldNode) world.clone();
        AtomicLong revision = new AtomicLong(1);
        AtomicBoolean dirty = new AtomicBoolean(true);
        WorldEditSession.Document document = new WorldEditSession.Document() {
            @Override
            public long revision() {
                return revision.get();
            }

            @Override
            public void saved(long savedRevision) {
                if (revision.get() == savedRevision) {
                    dirty.set(false);
                }
            }

            @Override
            public void modified() {
                revision.incrementAndGet();
                dirty.set(true);
            }
        };
        AppStateManager[] holder = new AppStateManager[1];
        Camera camera = new Camera(64, 64);
        Application app = (Application) Proxy.newProxyInstance(Application.class.getClassLoader(), new Class<?>[]{Application.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("getAssetManager")) {
                        return assets;
                    }
                    if (method.getName().equals("getCamera")) {
                        return camera;
                    }
                    if (method.getName().equals("getStateManager")) {
                        return holder[0];
                    }
                    return null;
                });
        AppStateManager manager = new AppStateManager(app);
        holder[0] = manager;
        WorldEditSession session = new WorldEditSession(world, assets, root, "World.j3o", document);
        manager.attach(session);
        try {
            tick(manager, world);
            tick(manager, world);
            check(session.getStreaming().getActiveCount() == 0, "Editor eagerly loaded the world");
            session.selectRegion(0, 0, 0, 0);
            await(manager, world, () -> session.getStreaming().getActiveCount() == 1);
            WorldContent content = session.getStreaming().getPreparedContents().get(0);
            TerrainQuad terrain = (TerrainQuad) content.getChild(0);
            // adjustHeight uses scaled offsets from the terrain origin; getHeight uses world XZ.
            terrain.adjustHeight(List.of(new Vector2f(0, 0)), List.of(4f));
            Texture weights = (Texture) terrain.getMaterial().getParamValue("AlphaMap");
            ImageRaster.create(weights.getImage()).setPixel(0, 0, ColorRGBA.Green);
            document.modified();
            world.attachChild(new BlockingWriteNode());
            BlockingWriteNode.entered = new CountDownLatch(1);
            BlockingWriteNode.release = new CountDownLatch(1);
            CompletableFuture<Void> first = session.requestSave();
            await(manager, world, () -> BlockingWriteNode.entered.getCount() == 0);
            terrain.adjustHeight(List.of(new Vector2f(0, 0)), List.of(2f));
            ImageRaster.create(weights.getImage()).setPixel(0, 0, ColorRGBA.Blue);
            document.modified();
            CompletableFuture<Void> queuedNewerRevision = session.requestSave();
            BlockingWriteNode.release.countDown();
            await(manager, world, first::isDone);
            first.join();
            check(!queuedNewerRevision.isDone(), "Newer edits completed on an older save snapshot");
            check(dirty.get(), "An edit made during worker IO was marked saved");
            check(world.getStorageVersion() == 2, "Storage version publication");
            WorldNode saved = readWorld(assets, root);
            TerrainQuad old = terrain(assets, saved);
            check(Math.abs(old.getHeight(new Vector2f(64, 64)) - 4) < .001, "Saved heights raced a later sculpt");
            ColorRGBA firstPixel = ImageRaster.create(((Texture) old.getMaterial().getParamValue("AlphaMap")).getImage()).getPixel(0, 0);
            check(firstPixel.g == 1 && firstPixel.b == 0, "Saved weights raced a later paint");
            check(Math.abs(terrain.getHeight(new Vector2f(64, 64)) - 6) < .001, "Publication overwrote live sculpting");
            check(ImageRaster.create(weights.getImage()).getPixel(0, 0).b == 1, "Publication overwrote live painting");
            check(saved.getLocalLightList().size() == 1, "World lighting scope was lost in save");
            TerrainQuad original = terrain(assets, originalGeneration);
            ColorRGBA originalPixel = ImageRaster.create(((Texture) original.getMaterial().getParamValue("AlphaMap")).getImage()).getPixel(0, 0);
            check(originalPixel.r == 1 && originalPixel.g == 0 && originalPixel.b == 0,
                    "Live painting contaminated an old generation through the asset image cache");
            String oldWeightKey = ((Texture) old.getMaterial().getParamValue("AlphaMap")).getKey().getName();
            byte[] oldWeightBytes = Files.readAllBytes(root.resolve(oldWeightKey));
            BlockingWriteNode.entered = null;
            BlockingWriteNode.release = null;
            CompletableFuture<Void> second = session.requestSave();
            await(manager, world, second::isDone);
            second.join();
            check(queuedNewerRevision.isDone() && !queuedNewerRevision.isCompletedExceptionally(),
                    "Queued newer-revision save did not finish with the following snapshot");
            check(!dirty.get(), "A successful current revision remained dirty");
            check(world.getStorageVersion() == 3, "Second storage version");
            TerrainQuad current = terrain(assets, readWorld(assets, root));
            check(Math.abs(current.getHeight(new Vector2f(64, 64)) - 6) < .001, "Second save lost new sculpting");
            check(ImageRaster.create(((Texture) current.getMaterial().getParamValue("AlphaMap")).getImage()).getPixel(0, 0).b == 1,
                    "Second save lost new painting");
            check(Arrays.equals(oldWeightBytes, Files.readAllBytes(root.resolve(oldWeightKey))), "Old generation weights overwritten");
            byte[] committed = Files.readAllBytes(root.resolve("World.j3o"));
            world.attachChild(new FailingWriteNode());
            document.modified();
            CompletableFuture<Void> failed = session.requestSave();
            await(manager, world, failed::isDone);
            check(failed.isCompletedExceptionally(), "Serialization failure was ignored");
            check(dirty.get(), "Failed save cleared dirty state");
            check(Arrays.equals(committed, Files.readAllBytes(root.resolve("World.j3o"))), "Failed save changed the entry");
            check(world.getStorageVersion() == 3, "Failed save published metadata");
            System.out.println("WORLD_EDIT_SESSION_PASS lazy/manual/async/concurrent-height-paint/immutable-history/dirty/failure"
                    + " maxSnapshotNanos=" + session.getMaxCaptureNanos());
        } finally {
            if (BlockingWriteNode.release != null) {
                BlockingWriteNode.release.countDown();
            }
            manager.cleanup();
        }
        boundedMultiRegionSave(output);
    }


    private static void boundedMultiRegionSave(Path output) throws Exception {
        Path root = Files.createTempDirectory(output, "bounded-world-save-");
        LocalFileSystem filesystem = new LocalFileSystem();
        filesystem.setRootDirectory(root.toFile());
        ProjectAssetManager assets = new ProjectAssetManager(filesystem.getRoot());
        assets.registerLocator(root.toString(), RootLockingFileLocator.class);
        assets.registerLoader(AWTLoader.class, "png");
        WorldNode world = WorldTerrainCreation.create(assets, "World.j3o",
                new WorldTerrainCreation.Settings(4, 32, 16, 64, 32, false), () -> false, ignored -> { });
        AtomicLong revision = new AtomicLong(1);
        WorldEditSession.Document document = new WorldEditSession.Document() {
            @Override public long revision() { return revision.get(); }
            @Override public void saved(long value) { }
            @Override public void modified() { revision.incrementAndGet(); }
        };
        AppStateManager[] holder = new AppStateManager[1];
        Camera camera = new Camera(64, 64);
        Application app = (Application) Proxy.newProxyInstance(Application.class.getClassLoader(), new Class<?>[]{Application.class},
                (proxy, method, arguments) -> {
                    switch (method.getName()) {
                        case "getAssetManager": return assets;
                        case "getCamera": return camera;
                        case "getStateManager": return holder[0];
                        default: return null;
                    }
                });
        AppStateManager manager = new AppStateManager(app);
        holder[0] = manager;
        WorldEditSession session = new WorldEditSession(world, assets, root, "World.j3o", document);
        manager.attach(session);
        try {
            tick(manager, world);
            tick(manager, world);
            session.selectRegion(0, 0, 3, 3);
            await(manager, world, () -> session.getStreaming().getActiveCount() == 16);
            CompletableFuture<Void> saved = session.requestSave();
            await(manager, world, saved::isDone);
            saved.join();
            check(session.getMaxRetainedSnapshots() <= 4,
                    "Save retained every region snapshot instead of bounded producer/consumer capture");
            WorldNode committed = readWorld(assets, root);
            check(committed.getObjects().size() == 16, "Bounded save lost world descriptors");
            for (var object : committed.getObjects()) {
                WorldContent loaded = WorldContent.load(assets, object.getAsset(), world.getWorldId(), object.getId());
                check(loaded.getQuantity() == 1, "Bounded save lost a terrain payload");
            }
            byte[] before = Files.readAllBytes(root.resolve("World.j3o"));
            CompletableFuture<Void> cancelled = session.requestSave();
            tick(manager, world);
            document.modified();
            await(manager, world, cancelled::isDone);
            check(cancelled.isCompletedExceptionally(), "A mixed-revision capture was committed");
            check(Arrays.equals(before, Files.readAllBytes(root.resolve("World.j3o"))),
                    "Capture cancellation published a partial world entry");

            // Exercise the actual world insertion/save/unload/undo route, not an ordinary-scene surrogate.
            var prototype = new com.jme3.scene.Geometry("plant", new com.jme3.scene.shape.Box(.2f, 1, .2f));
            prototype.setMaterial(new com.jme3.material.Material(assets, "Common/MatDefs/Misc/Unshaded.j3md"));
            var brushes = new java.util.ArrayList<com.jme3.gde.core.scene.vegetation.VegetationStroke.BrushType>();
            for (String name : List.of("Grass", "Rock")) {
                var type = com.jme3.scene.vegetation.VegetationType.defaults(name, "Models/" + name + ".j3o")
                        .withSettings(.1f, 1, 1, 1, 0, 45, -1, 10, true, true, false, "");
                brushes.add(com.jme3.gde.core.scene.vegetation.VegetationStroke.BrushType.prepare(type,
                        "Vegetation/" + name + ".j3v", prototype));
            }
            var stroke = new com.jme3.gde.core.scene.vegetation.VegetationStroke(world, brushes, 32, 42, document::modified);
            var hits = new com.jme3.collision.CollisionResults();
            world.collideWith(new com.jme3.math.Ray(new com.jme3.math.Vector3f(63, 100, 63), new com.jme3.math.Vector3f(0, -1, 0)), hits);
            System.out.println("WORLD_VEG_SURFACE_DIAGNOSTIC hits=" + hits.size() + " typeTerrain=" + brushes.get(0).type().isTerrainSurfaces());
            for (var hit : hits) {
                System.out.println("WORLD_VEG_HIT " + hit.getGeometry().getClass().getName() + " " + hit.getContactPoint() + " " + hit.getContactNormal() + " " + hit.getGeometry().getCullHint());
            }
            stroke.dab(new com.jme3.math.Vector3f(64, 0, 64), 12, 1);
            check(stroke.getPlacementCount() > 10, "World mixed brush did not create placements");
            CompletableFuture<Void> vegetationSave = session.requestSave();
            await(manager, world, vegetationSave::isDone);
            vegetationSave.join();
            WorldNode vegetationWorld = readWorld(assets, root);
            var collectionIds = new java.util.HashSet<String>();
            var placementIds = new java.util.HashSet<String>();
            for (var object : vegetationWorld.getObjects()) {
                WorldContent loaded = WorldContent.load(assets, object.getAsset(), world.getWorldId(), object.getId());
                loaded.depthFirstTraversal(spatial -> {
                    if (spatial instanceof com.jme3.scene.vegetation.VegetationInstancedNode collection) {
                        check(collectionIds.add(collection.getCollectionId()), "Duplicate world vegetation collection");
                        for (var child : collection.getChildren()) {
                            if (!(child instanceof com.jme3.scene.instancing.InstancedGeometry)) {
                                check(placementIds.add(child.getUserData(com.jme3.scene.vegetation.VegetationInstancedNode.INSTANCE_ID)),
                                        "Duplicate world vegetation placement");
                            }
                        }
                    }
                });
            }
            check(collectionIds.size() >= 4 && placementIds.size() == stroke.getPlacementCount(),
                    "World save lost local mixed vegetation collections");
            session.deselectRegions();
            await(manager, world, () -> session.getStreaming().getActiveCount() == 0);
            stroke.sceneUndo();
            session.undoRedoCompleted();
            CompletableFuture<Void> undoSave = session.requestSave();
            await(manager, world, undoSave::isDone);
            undoSave.join();
            check(readWorld(assets, root).getObjects().size() == 16, "Unloaded vegetation undo left persisted empty payloads");
            stroke.sceneRedo();
            session.undoRedoCompleted();
            CompletableFuture<Void> redoSave = session.requestSave();
            await(manager, world, redoSave::isDone);
            redoSave.join();
            check(readWorld(assets, root).getObjects().size() == vegetationWorld.getObjects().size(),
                    "Redo after a saved deletion did not restore vegetation descriptors");
            System.out.println("WORLD_VEGETATION_PASS mixed cross-region local-collections persistence unload undo-save redo-save placements="
                    + stroke.getPlacementCount());

            System.out.println("WORLD_BOUNDED_SAVE_PASS regions=16 maxPayloadSnapshots=" + session.getMaxRetainedSnapshots()
                    + " maxReservedSnapshotBytes=" + session.getMaxRetainedSnapshotBytes());
        } finally {
            manager.cleanup();
        }
    }

    private static WorldNode readWorld(ProjectAssetManager assets, Path root) throws IOException {
        BinaryImporter importer = new BinaryImporter();
        importer.setAssetManager(assets);
        return (WorldNode) importer.load(root.resolve("World.j3o").toFile());
    }

    private static TerrainQuad terrain(ProjectAssetManager assets, WorldNode world) throws IOException {
        var object = world.getObjects().get(0);
        WorldContent content = WorldContent.load(assets, object.getAsset(), world.getWorldId(), object.getId());
        content.updateGeometricState();
        return (TerrainQuad) content.getChild(0);
    }

    private static void tick(AppStateManager manager, WorldNode world) {
        manager.update(0);
        world.updateLogicalState(0);
        world.updateGeometricState();
        manager.render(null);
        manager.postRender();
    }

    private static void await(AppStateManager manager, WorldNode world, java.util.function.BooleanSupplier complete) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!complete.getAsBoolean() && System.nanoTime() < deadline) {
            tick(manager, world);
            LockSupport.parkNanos(1_000_000);
        }
        check(complete.getAsBoolean(), "World session operation timed out");
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    public static final class BlockingWriteNode extends Node {
        static volatile CountDownLatch entered;
        static volatile CountDownLatch release;

        @Override
        public void write(JmeExporter exporter) throws IOException {
            CountDownLatch gate = release;
            if (gate != null && Thread.currentThread().getName().equals("jME-world-save")) {
                entered.countDown();
                try {
                    if (!gate.await(10, TimeUnit.SECONDS)) {
                        throw new IOException("Test writer gate timed out");
                    }
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new IOException(failure);
                }
            }
            super.write(exporter);
        }
    }

    public static final class FailingWriteNode extends Node {
        @Override
        public void write(JmeExporter exporter) throws IOException {
            throw new IOException("Deliberate world save failure");
        }
    }
}
