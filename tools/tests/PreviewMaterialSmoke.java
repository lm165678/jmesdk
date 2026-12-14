package com.jme3.gde.core.scene;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.TextureKey;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.scene.processors.PreviewDebugProcessor;
import com.jme3.gde.core.scene.processors.PreviewDebugProcessor.Mode;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderManager;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.SceneChangeListener;
import com.jme3.scene.shape.Quad;
import com.jme3.system.NullRenderer;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * CPU-only editor ownership checks. Pass an existing DDS with a valid VT pack.
 * 第一步：在 Unlit 绘制期间保存并重读 J3O。第二步：验证 GI 临时绑定和真实编辑。
 */
public final class PreviewMaterialSmoke {
    public static void main(String[] args) throws Exception {
        Path dds = Path.of(args[0]).toAbsolutePath();
        var assets = new DesktopAssetManager(true);
        assets.registerLocator(dds.getParent().toString(), FileLocator.class);
        var manager = new RenderManager(new NullRenderer());
        var view = manager.createMainView("preview", new Camera(1600, 900));
        var root = new Node("preview");
        var surface = new Geometry("surface", new Quad(1, 1));
        var original = new Material(assets, "Common/MatDefs/Light/PBRLighting.j3md");
        var color = new ColorRGBA(.7f, .4f, .2f, 1f);
        var key = new TextureKey(dds.getFileName().toString(), false);
        original.setColor("BaseColor", color);
        original.setTexture("BaseColorMap", assets.loadTexture(key));
        surface.setMaterial(original);
        root.attachChild(surface);
        root.updateGeometricState();
        view.attachScene(root);
        int[] events = {0};
        root.addSceneChangeListener((source, change) -> {
            if (change == SceneChangeListener.Change.RENDERING) {
                events[0]++;
            }
        });
        var debug = new PreviewDebugProcessor(assets, root, message -> { });
        debug.initialize(manager, view);
        for (Mode mode : new Mode[]{Mode.Normals, Mode.Wireframe, Mode.Unlit}) {
            debug.setMode(mode);
            for (int i = 0; i < 10; i++) {
                debug.preFrame(0);
                debug.postQueue(view.getQueue());
                if (surface.getMaterial() != original || manager.getForcedMaterial() == null) {
                    throw new AssertionError("Unexpected scene or preview binding");
                }
                if (mode == Mode.Unlit && i == 0) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    BinaryExporter.getInstance().save(root, bytes);
                    var loader = new BinaryImporter();
                    loader.setAssetManager(assets);
                    Node copy = (Node) loader.load(bytes.toByteArray());
                    Material saved = ((Geometry) copy.getChild("surface")).getMaterial();
                    if (!original.getMaterialDef().getAssetName().equals(saved.getMaterialDef().getAssetName())
                            || !color.equals(saved.getParamValue("BaseColor"))
                            || !key.getName().equals(saved.getTextureParam("BaseColorMap").getTextureValue().getKey().getName())) {
                        throw new AssertionError("Unlit changed the serialized scene");
                    }
                }
                debug.postFrame(null);
                if (manager.getForcedMaterial() != null || events[0] != 0) {
                    throw new AssertionError("Material override leaked or dirtied the scene");
                }
            }
        }
        debug.cleanup();
        System.out.println("UNLIT_J3O_PASS events=" + events[0]);

        try (var preview = new VirtualTexturePreview()) {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            int attached = 0;
            while (attached < 65 && System.nanoTime() < deadline) {
                preview.render(root, dds.getParent(), assets, view, () -> {
                    original.setBoolean("GiEnabled", true);
                    original.clearParam("GiEnabled");
                });
                if (!view.getProcessors().isEmpty()) {
                    attached++;
                } else if (attached != 0) {
                    throw new AssertionError("Transient GI edits discarded the VT session");
                }
                Thread.sleep(3);
            }
            if (attached < 65) {
                throw new AssertionError("No VT session " + preview.status());
            }
            original.setFloat("Roughness", .37f);
            for (int i = 0; i < 30 && !view.getProcessors().isEmpty(); i++) {
                preview.render(root, dds.getParent(), assets, view, () -> { });
            }
            if (!view.getProcessors().isEmpty()) {
                throw new AssertionError("Edited material kept a stale VT session");
            }
        }
        System.out.println("VT_GI_RESTORE_PASS");
    }
}
