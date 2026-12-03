package com.jme3.gde.core.assets;

import com.jme3.app.Application;
import com.jme3.app.state.AppStateManager;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.scene.world.WorldNode;
import com.jme3.terrain.geomipmap.TerrainQuad;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;
import org.openide.filesystems.LocalFileSystem;

/** Inline compatibility migration, automatic placement, actual disk save and region unload/reload. */
public final class WorldTerrainOwnershipSmoke {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Path.of(args[0]), "terrain-ownership-");
        LocalFileSystem filesystem = new LocalFileSystem();
        filesystem.setRootDirectory(root.toFile());
        ProjectAssetManager assets = new ProjectAssetManager(filesystem.getRoot());
        assets.registerLoader(com.jme3.texture.plugins.AWTLoader.class, "png");
        com.jme3.scene.Node ordinary = new com.jme3.scene.Node("Ordinary scene");
        var ordinaryObject = new com.jme3.scene.Geometry("Object", new com.jme3.scene.shape.Box(1, 1, 1));
        ordinaryObject.setLocalTranslation(11, 12, 13);
        check(WorldEditorSupport.attachObject(ordinary, ordinaryObject) == ordinary, "Ordinary geometry was assigned a world payload");
        TerrainQuad ordinaryTerrain = new TerrainQuad("Ordinary terrain", 17, 33, new float[33 * 33]);
        ordinaryTerrain.setLocalTranslation(21, 22, 23);
        ordinaryTerrain.setLocalScale(3, 1, 5);
        check(WorldEditorSupport.attachObject(ordinary, ordinaryTerrain) == ordinary, "Ordinary terrain was assigned a world payload");
        check(ordinaryTerrain.getLocalTranslation().equals(new Vector3f(21, 22, 23))
                && ordinaryTerrain.getLocalScale().equals(new Vector3f(3, 1, 5)), "Ordinary terrain placement was changed");
        Path ordinaryFile = root.resolve("Ordinary.j3o");
        com.jme3.export.binary.BinaryExporter.getInstance().save(ordinary, ordinaryFile.toFile());
        BinaryImporter normalImporter = new BinaryImporter();
        normalImporter.setAssetManager(assets);
        var restored = (com.jme3.scene.Node) normalImporter.load(ordinaryFile.toFile());
        check(!(restored instanceof WorldNode) && restored.getQuantity() == 2, "Ordinary J3O changed type or lost children");
        WorldNode world = new WorldNode("World", 128);
        TerrainQuad original = new TerrainQuad("Legacy inline", 17, 33, new float[33 * 33]);
        original.setLocalTranslation(64, 7, 64);
        original.setLocalScale(4, 1, 4);
        world.attachChild(original);
        AtomicLong revision = new AtomicLong();
        WorldEditSession.Document document = new WorldEditSession.Document() {
            public long revision() { return revision.get(); }
            public void saved(long value) { }
            public void modified() { revision.incrementAndGet(); }
        };
        Camera camera = new Camera(32, 32);
        AppStateManager[] holder = new AppStateManager[1];
        Application app = (Application) Proxy.newProxyInstance(Application.class.getClassLoader(), new Class<?>[]{Application.class},
                (proxy, method, arguments) -> method.getName().equals("getCamera") ? camera
                        : method.getName().equals("getAssetManager") ? assets
                        : method.getName().equals("getStateManager") ? holder[0] : null);
        AppStateManager manager = new AppStateManager(app);
        holder[0] = manager;
        WorldEditSession session = new WorldEditSession(world, assets, root, "World.j3o", document);
        manager.attach(session);
        try {
            for (int i = 0; i < 5; i++) { tick(manager, world); }
            check(original.getParent() != world && world.getObjects().size() == 1, "Inline terrain was not indexed");
            check(original.getLocalTranslation().equals(new Vector3f(64, 7, 64)), "Migration moved the terrain");
            check(original.getLocalScale().equals(new Vector3f(4, 1, 4)), "Migration resized the terrain");
            check(revision.get() == 1, "Migration did not mark the document modified exactly once");
            session.targetCell(2, -3);
            TerrainQuad added = new TerrainQuad("Added", 17, 33, new float[33 * 33]);
            WorldEditorSupport.attachObject(world, added);
            document.modified();
            check(added.getLocalTranslation().equals(new Vector3f(320, 0, -320)), "Selected-cell placement failed");
            check(added.getLocalScale().x == 4 && added.getLocalScale().z == 4, "Cell span was not applied");
            try {
                WorldEditorSupport.attachObject(world, new TerrainQuad("Duplicate", 17, 33, new float[33 * 33]));
                throw new AssertionError("Duplicate cell was accepted");
            } catch (IllegalArgumentException expected) { }
            var model = new com.jme3.scene.Geometry("Legacy inline model", new com.jme3.scene.shape.Box(1, 1, 1));
            model.setLocalTranslation(320, 8, -320);
            world.attachChild(model);
            tick(manager, world);
            check(model.getParent() instanceof com.jme3.scene.world.WorldContent,
                    "Inline model bypassed indexed streaming");
            check(model.getLocalTranslation().equals(new Vector3f(320, 8, -320)), "Model migration changed placement");
            var save = session.requestSave();
            long deadline = System.nanoTime() + 15_000_000_000L;
            while (!save.isDone() && System.nanoTime() < deadline) {
                tick(manager, world);
                Thread.sleep(2);
            }
            save.get(1, java.util.concurrent.TimeUnit.SECONDS);
            BinaryImporter importer = new BinaryImporter();
            importer.setAssetManager(assets);
            WorldNode entry = (WorldNode) importer.load(root.resolve("World.j3o").toFile());
            check(entry.getObjects().size() == 3 && entry.getQuantity() == 0, "Saved entry embeds models or terrain instead of index");
            session.deselectRegions();
            for (int i = 0; i < 8; i++) { tick(manager, world); }
            check(session.getStreaming().getActiveCount() == 0, "Unload retained visible content");
            check(!model.hasAncestor(world), "Unloaded model remained under the rendered world");
            session.selectRegion(2, -3, 2, -3);
            deadline = System.nanoTime() + 15_000_000_000L;
            while (session.getStreaming().getActiveCount() < 2 && System.nanoTime() < deadline) {
                tick(manager, world);
                Thread.sleep(2);
            }
            check(session.getStreaming().getActiveCount() == 2, "Selected saved tile and model did not reload together");
            System.out.println("WORLD_TERRAIN_OWNERSHIP_PASS migrate preserve place reject-duplicate index-only-save unload reload ordinary-add-save-reopen");
        } finally {
            manager.detach(session);
            manager.update(.016f);
            manager.update(.016f);
            manager.cleanup();
        }
    }

    private static void tick(AppStateManager manager, WorldNode world) {
        world.updateGeometricState();
        manager.update(.016f);
        world.updateLogicalState(.016f);
        world.updateGeometricState();
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }
}
