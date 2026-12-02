package com.jme3.gde.terraineditor;

import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.assets.BinaryModelDataObject;
import com.jme3.gde.core.assets.BinaryModelFileLoader;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.controller.SceneToolController;
import com.jme3.gde.core.sceneexplorer.nodes.NodeUtility;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.gde.terraineditor.tools.PaintTerrainToolAction;
import com.jme3.gde.terraineditor.tools.RaiseTerrainTool;
import com.jme3.light.DirectionalLight;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.scene.Node;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.util.BufferUtils;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileUtil;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Isolated native AWT/OpenGL creation/paint/persistence check; never builds or launches SDK. */
public final class TerrainWorkspaceNativeSmoke {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(new SceneUndoRedoManager(), TerrainWorkspaceNativeSmoke.class.getClassLoader(),
                    new org.openide.loaders.DataLoaderPool() {
                        @Override
                        protected java.util.Enumeration<? extends org.openide.loaders.DataLoader> loaders() {
                            return java.util.Collections.enumeration(java.util.List.of(
                                    org.openide.loaders.DataLoader.getLoader(BinaryModelFileLoader.class)));
                        }
                    }),
                    Lookups.metaInfServices(TerrainWorkspaceNativeSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            run(Path.of(args[0]));
            System.out.println("PASS: native PBR create/paint/render/J3O, scalar undo/redo, legacy names, cursor guards");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(Path scratch) throws Exception {
        Path userDirectory = Files.createDirectories(scratch.toAbsolutePath().resolve("netbeans-user"));
        System.setProperty("netbeans.user", userDirectory.toString());
        Path work = Files.createTempDirectory(scratch.toAbsolutePath(), "terrain-");
        Files.createFile(work.resolve("fixture.j3o"));
        FileUtil.refreshFor(work.toFile());
        var folder = FileUtil.toFileObject(FileUtil.normalizeFile(work.toFile()));
        ProjectAssetManager assets = new ProjectAssetManager(folder);
        BinaryModelDataObject data = (BinaryModelDataObject) org.openide.loaders.DataObject.find(folder.getFileObject("fixture.j3o"));
        data.getLookupContents().add(assets);
        SceneApplication app = SceneApplication.getApplication();
        Texture[] paintedAlpha = new Texture[1];
        JFrame[] frame = new JFrame[1];
        TerrainEditorTopComponent[] editors = new TerrainEditorTopComponent[1];
        SwingUtilities.invokeAndWait(() -> {
            editors[0] = new TerrainEditorTopComponent();
            frame[0] = new JFrame("Isolated terrain OpenGL diagnostic");
            frame[0].add(app.getMainPanel());
            frame[0].setSize(640, 360);
            frame[0].setLocation(-10000, -10000);
            frame[0].setVisible(true);
        });
        try {
            app.enqueue(() -> {
                Node root = new Node("terrain diagnostic");
                var explorer = NodeUtility.createNode(root, data, false);
                TerrainQuad terrain = (TerrainQuad) new AddTerrainAction().doCreateTerrain(
                        root, 65, 17, 64, null, "fixture", explorer, 2f);
                require(terrain.getLocalScale().x == 2f, "Vertex spacing applied");
                Material material = terrain.getMaterial();
                require(TerrainMaterialSupport.isPbr(material), "Default PBR material");
                require(TerrainMaterialSupport.isAdvanced(material)
                        && TerrainMaterialSupport.texture(material, "AlbedoMap_0") != null, "Default Advanced base layer");
                require(material.getParam("Roughness_0").getValue().equals(0.85f), "Dirt roughness");
                TerrainQuad legacyTerrain = (TerrainQuad) new AddTerrainAction().doCreateTerrain(
                        root, 65, 17, 64, null, "legacy-fixture", explorer, 1f, true);
                require(!TerrainMaterialSupport.isPbr(legacyTerrain.getMaterial())
                        && legacyTerrain.getMaterial().getTextureParam("DiffuseMap") != null,
                        "Explicit legacy material creates TerrainLighting");
                legacyTerrain.removeFromParent();
                TerrainEditorController controller = new TerrainEditorController(explorer, data, editors[0]);
                controller.getTerrain(terrain);
                controller.setTextureScale(1, 8f);
                controller.setDiffuseTexture(1, (String) null);
                require(controller.getDiffuseTexture(1).getKey().getName().equals(controller.getDiffuseTexture(0).getKey().getName()),
                        "New layer uses a project texture, not an SDK-only asset");
                Texture alpha = material.getTextureParam("AlphaMap").getTextureValue();
                byte[] before = bytes(alpha);
                root.updateGeometricState();
                new PaintTerrainToolAction().paintTexture(terrain, Vector3f.ZERO, 12f, 0.7f, 1);
                require(!Arrays.equals(before, bytes(alpha)), "PBR weight painting changes alpha data");
                require(ColorRGBA.Black.equals(new ColorRGBA(0, 0, 0, 1)), "Painting must not mutate the shared black constant");
                paintedAlpha[0] = alpha;
                controller.alphaLayersChanged();
                controller.setNeedsSave(true);
                var savable = com.jme3.gde.core.assets.AssetDataObject.class.getDeclaredField("savable");
                savable.setAccessible(true);
                savable.set(data, root);
                TerrainLayerScalarEdit edit = new TerrainLayerScalarEdit(material, "Roughness_1", 0.4f, () -> { });
                edit.sceneRedo();
                require(material.getParam("Roughness_1").getValue().equals(0.4f), "PBR edit");
                edit.sceneUndo();
                require(material.getParam("Roughness_1").getValue().equals(0.85f), "PBR undo");
                edit.sceneRedo();
                Path saved = work.resolve("roundtrip.j3o");
                BinaryExporter.getInstance().save(root, saved.toFile());
                BinaryImporter importer = new BinaryImporter();
                importer.setAssetManager(assets);
                Node loaded = (Node) importer.load(saved.toFile());
                TerrainQuad restored = (TerrainQuad) loaded.getChild(terrain.getName());
                require(restored.getMaterial().getParam("Roughness_1").getValue().equals(0.4f), "J3O scalar persisted");
                Material legacy = new Material(assets, "Common/MatDefs/Terrain/TerrainLighting.j3md");
                require(TerrainMaterialSupport.color(legacy, 0).equals("DiffuseMap"), "Legacy base name");
                require(TerrainMaterialSupport.normal(material, 0).equals("NormalMap_0"), "PBR normal name");
                verifyRebuild(root, material, app.getCamera());
                SceneToolController tools = new SceneToolController(new Node(), assets);
                tools.doSetCursorLocation(new Vector3f(1, 2, 3));
                tools.doSetCursorLocation(null);
                tools.doSetCursorLocation(new Vector3f(Float.NaN, 0, 0));
                tools.setCursorLocation(null);
                require(tools.getCursorLocation().equals(new Vector3f(1, 2, 3)), "Invalid cursor picks ignored");
                RaiseTerrainTool brush = new RaiseTerrainTool();
                Node markers = new Node();
                brush.activate(assets, markers);
                brush.radiusChanged(0.1f);
                brush.markerMoved(Vector3f.ZERO);
                brush.updateOutline(terrain);
                require(((com.jme3.scene.Geometry) markers.getChild(0)).getMesh().getVertexCount() == 384,
                        "Smooth two-contour brush");
                root.attachChild(markers);
                DirectionalLight sun = new DirectionalLight(new Vector3f(-1, -1, -1).normalizeLocal(), ColorRGBA.White);
                root.addLight(sun);
                root.updateGeometricState();
                Camera camera = new Camera(320, 240);
                camera.setFrustumPerspective(45f, 320f / 240, 0.1f, 1000f);
                camera.setLocation(new Vector3f(80, 85, 80));
                camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
                var view = app.getRenderManager().createPreView("TerrainDiagnostic", camera);
                FrameBuffer target = new FrameBuffer(320, 240, 1);
                target.setDepthBuffer(Image.Format.Depth);
                target.setColorBuffer(Image.Format.RGBA8);
                view.setOutputFrameBuffer(target);
                view.setClearFlags(true, true, true);
                view.setBackgroundColor(ColorRGBA.Black);
                view.attachScene(root);
                app.getRenderManager().renderViewPort(view, 0.016f);
                var pixels = BufferUtils.createByteBuffer(320 * 240 * 4);
                app.getRenderer().readFrameBuffer(target, pixels);
                long red = 0;
                for (int i = 0; i < pixels.capacity(); i += 4) {
                    red += pixels.get(i) & 255;
                }
                require(red > 1000, "Native PBR terrain produces visible pixels");
                require((pixels.get(0) & 255) == 0, "Black background remains black after painting");
                byte[] rgba = new byte[pixels.capacity()];
                pixels.clear();
                pixels.get(rgba);
                Files.write(work.resolve("native.rgba"), rgba);
                java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(320, 240,
                        java.awt.image.BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < 240; y++) {
                    for (int x = 0; x < 320; x++) {
                        int index = ((239 - y) * 320 + x) * 4;
                        image.setRGB(x, y, ((rgba[index] & 255) << 16)
                                | ((rgba[index + 1] & 255) << 8) | (rgba[index + 2] & 255));
                    }
                }
                javax.imageio.ImageIO.write(image, "png", work.resolve("native.png").toFile());
                app.getRenderManager().removePreView(view);
                app.getRenderer().deleteFrameBuffer(target);
                controller.cleanup();
                // Reopening the editor replaces its save cookie; pending painted data must survive.
                TerrainEditorController reopened = new TerrainEditorController(explorer, data, editors[0]);
                reopened.getTerrain(terrain);
                reopened.cleanup();
                tools.cleanup();
                return null;
            }).get(60, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    data.getLookup().lookup(org.openide.cookies.SaveCookie.class).save();
                } catch (Exception exception) {
                    throw new RuntimeException(exception);
                }
            });
            app.enqueue(() -> {
                require(!data.isModified(), "Save completed successfully");
                require(Files.size(work.resolve("fixture.j3o")) > 0, "Actual scene save wrote J3O");
                assets.clearCache();
                Texture restoredAlpha = assets.loadTexture(new com.jme3.asset.TextureKey(
                        paintedAlpha[0].getKey().getName(), false));
                var source = paintedAlpha[0].getImage();
                var restored = restoredAlpha.getImage();
                ColorRGBA a = com.jme3.texture.image.ImageRaster.create(source).getPixel(32, 32);
                ColorRGBA b = com.jme3.texture.image.ImageRaster.create(restored).getPixel(32, 32);
                require(Math.abs(a.g - b.g) < 0.01f && b.g > 0f, "Painted weight saved after cleanup/reopen");
                return null;
            }).get(30, TimeUnit.SECONDS);
        } finally {
            app.stop();
            SwingUtilities.invokeAndWait(() -> frame[0].dispose());
        }
    }

    private static byte[] bytes(Texture texture) {
        var buffer = texture.getImage().getData(0).duplicate();
        buffer.clear();
        byte[] data = new byte[buffer.remaining()];
        buffer.get(data);
        return data;
    }

    private static void verifyRebuild(Node parent, Material material, Camera camera) {
        float[] heights = new float[65 * 65];
        for (int z = 0; z < 65; z++) {
            for (int x = 0; x < 65; x++) {
                heights[z * 65 + x] = x + z * 2;
            }
        }
        TerrainQuad source = new TerrainQuad("resize fixture", 17, 65, heights);
        source.setMaterial(material);
        source.setLocalTranslation(3, 0, 5);
        source.setLocalScale(2, 1, 3);
        source.setUserData("label", "preserve");
        source.updateGeometricState();
        source.addControl(new com.jme3.bullet.control.RigidBodyControl(
                com.jme3.bullet.util.CollisionShapeFactory.createMeshShape(source), 0));
        var lod = new com.jme3.terrain.geomipmap.TerrainLodControl(source, camera);
        lod.setEnabled(false);
        source.addControl(lod);
        parent.attachChild(source);
        int index = parent.getChildIndex(source);
        TerrainQuad replacement = TerrainRebuildEdit.build(source, 128, 32, 128, 256, camera);
        require(replacement.getTerrainSize() == 129 && replacement.getPatchSize() == 33, "Rebuilt dimensions");
        require(replacement.getHeightMap()[64 * 129 + 64] == 96f, "Bilinear center preserves slope");
        require(replacement.getHeightMap()[128 * 129 + 128] == 192f, "Corner height preserved");
        require(replacement.getMaterial() == material, "Layer material retained");
        require(replacement.getLocalTranslation().equals(source.getLocalTranslation()), "Placement retained");
        require(replacement.getLocalScale().equals(new Vector3f(1, 1, 2)), "New footprint applied");
        require("preserve".equals(replacement.getUserData("label")), "Metadata retained");
        require(replacement.getControl(com.jme3.bullet.control.RigidBodyControl.class).getCollisionShape()
                != source.getControl(com.jme3.bullet.control.RigidBodyControl.class).getCollisionShape(), "Collision rebuilt");
        TerrainRebuildEdit edit = new TerrainRebuildEdit(source, replacement, incoming -> { });
        edit.sceneRedo();
        require(parent.getChild(index) == replacement, "New mesh installed at original scene index");
        edit.sceneUndo();
        require(parent.getChild(index) == source && source.getTerrainSize() == 65, "Undo restores original object");
        require(!source.getControl(com.jme3.terrain.geomipmap.TerrainLodControl.class).isEnabled(), "LOD enabled state restored");
        edit.sceneRedo();
        require(parent.getChild(index) == replacement, "Redo restores rebuilt mesh");
        TerrainQuad smaller = TerrainRebuildEdit.build(replacement, 32, 8, 128, 256, camera);
        require(smaller.getHeightMap()[16 * 33 + 16] == 96f, "Downsampling preserves linear center");
        try {
            TerrainRebuildEdit.build(replacement, 100, 8, 128, 256, camera);
            throw new AssertionError("Invalid resolution accepted");
        } catch (IllegalArgumentException expected) {
            require(replacement.getParent() == parent, "Invalid rebuild leaves scene intact");
        }
        parent.detachChild(replacement);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
