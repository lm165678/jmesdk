package com.jme3.gde.core.scene;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.TextureKey;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.material.Material;
import com.jme3.material.MaterialParams;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.SceneChangeListener;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
import com.jme3.system.AppSettings;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Windowed editor VT binding test. Pass a DDS with a usable VT pack as the
 * first argument and optionally "vulkan" as the second. Needs desktop GL 4.3
 * or Vulkan, the SDK core classes and the engine's virtual texturing module.
 * 第一步：用已生成页包的 DDS 运行本例，等待 VT 就绪。
 * 第二步：自动检查转动太阳时的材质绑定、视图切换、J3O 回读、编辑和异常退出。
 */
public final class VtPreviewBindingSmoke extends SimpleApplication {
    private static final String PAGE_DEBUG = "VtPageDebug";
    private final CompletableFuture<Void> finished = new CompletableFuture<>();
    private final VirtualTexturePreview preview = new VirtualTexturePreview();
    private final ColorRGBA color = new ColorRGBA(.7f, .4f, .2f, 1f);
    private Path dds;
    private Geometry surface;
    private Geometry sky;
    private Material original;
    private Material variant;
    private int frames;
    private int changes;

    public static void main(String[] args) throws Exception {
        String natives = System.getProperty("org.lwjgl.librarypath");
        if (natives != null) {
            com.jme3.system.NativeLibraryLoader.setCustomExtractionFolder(natives);
            com.jme3.system.NativeLibraryLoader.setExtractNativeLibraries(false);
        }
        var app = new VtPreviewBindingSmoke();
        app.dds = Path.of(args[0]).toAbsolutePath();
        var settings = new AppSettings(true);
        settings.setRenderer(args.length > 1 && "vulkan".equals(args[1])
                ? AppSettings.VULKAN_13 : AppSettings.LWJGL_OPENGL43);
        settings.setResolution(1600, 900);
        settings.setWindowSize(1600, 900);
        settings.setFullscreen(false);
        settings.setAudioRenderer(null);
        settings.setGpuSceneEnabled(true);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.setPauseOnLostFocus(false);
        try {
            app.start();
            app.finished.get(90, TimeUnit.SECONDS);
            System.out.println("VT_PREVIEW_BINDING_PASS");
        } finally {
            if (app.getContext() != null) {
                app.stop(true);
            }
        }
    }

    @Override
    public void simpleInitApp() {
        flyCam.setEnabled(false);
        getSceneServices().setEnabled(false);
        assetManager.registerLocator(dds.getParent().toString(), FileLocator.class);
        surface = new Geometry("surface", new Box(1, 1, 1));
        original = new Material(assetManager, "Common/MatDefs/Light/PBRLighting.j3md");
        original.setTexture("BaseColorMap", assetManager.loadTexture(new TextureKey(dds.getFileName().toString(), false)));
        original.setColor("BaseColor", color);
        surface.setMaterial(original);
        rootNode.attachChild(surface);
        sky = new Geometry("sky", new Box(1, 1, 1));
        sky.setMaterial(new Material(assetManager, "Common/MatDefs/Sky/Sky.j3md"));
        sky.setCullHint(Spatial.CullHint.Always);
        rootNode.attachChild(sky);
        surface.addSceneChangeListener((spatial, change) -> {
            if (change == SceneChangeListener.Change.RENDERING) {
                changes++;
            }
        });
    }

    @Override
    public void update() {
        if (finished.isDone()) {
            return;
        }
        preview.setPageOverlay(frames < 60);
        if (frames < 120) {
            sky.getMaterial().setVector3("SunDirection", new Vector3f(frames * .01f, 1f, 0f).normalizeLocal());
        }
        preview.render(rootNode, dds.getParent(), assetManager, viewPort, super::update);
        Material shown = surface.getMaterial();
        if ((frames == 0 || frames == 120 || frames == 121) && shown == original) {
            return;
        }
        if (shown == original || preview.sourceMaterial(shown) != original
                || shown.getParam(MaterialParams.VT_TABLE) == null
                || (shown.getParam(PAGE_DEBUG) != null) != (frames < 60)) {
            throw new AssertionError("Invalid preview binding at " + frames);
        }
        if (frames == 0 || frames == 120 || frames == 121) {
            variant = shown;
        } else if (shown != variant || (frames != 30 && frames != 90 && changes != 0)) {
            throw new AssertionError("Unexpected material replacement at " + frames);
        }
        frames++;
        changes = 0;
        if (frames == 30 || frames == 90) {
            preview.beforeSceneTask();
            preview.beforeSceneTask();
            if (changes != 1 || surface.getMaterial() != original) {
                throw new AssertionError("Expected one restore per batch of scene commands");
            }
            checkSave();
        } else if (frames == 120) {
            preview.beforeSceneTask();
            original.setFloat("Roughness", .37f);
            preview.render(rootNode, dds.getParent(), assetManager, viewPort, () -> { });
            if (surface.getMaterial() != original || preview.hasScene()) {
                throw new AssertionError("Stale VT binding after editing the original");
            }
        } else if (frames == 121) {
            preview.beforeSceneTask();
            sky.setMaterial(original);
            preview.render(rootNode, dds.getParent(), assetManager, viewPort, () -> { });
            if (preview.hasScene()) {
                throw new AssertionError("Missed replacement of a non-VT material with a VT material");
            }
        } else if (frames == 122) {
            checkFailure();
            finished.complete(null);
        }
    }

    private void checkSave() {
        try {
            var bytes = new ByteArrayOutputStream();
            new BinaryExporter().save(surface, bytes);
            var loader = new BinaryImporter();
            loader.setAssetManager(assetManager);
            Material saved = ((Geometry) loader.load(bytes.toByteArray())).getMaterial();
            if (!original.getMaterialDef().getAssetName().equals(saved.getMaterialDef().getAssetName())
                    || !color.equals(saved.getParamValue("BaseColor"))
                    || saved.getParam(MaterialParams.VT_TABLE) != null || saved.getParam(PAGE_DEBUG) != null
                    || !dds.getFileName().toString().equals(saved.getTextureParam("BaseColorMap")
                            .getTextureValue().getKey().getName())) {
                throw new AssertionError("Preview state serialized with the source model");
            }
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
    }

    private void checkFailure() {
        RuntimeException expected = new IllegalStateException("Simulated draw failure");
        try {
            preview.render(rootNode, dds.getParent(), assetManager, viewPort, () -> {
                throw expected;
            });
            throw new AssertionError("Draw failure swallowed");
        } catch (RuntimeException failure) {
            if (failure != expected || surface.getMaterial() != original || preview.hasScene()) {
                throw new AssertionError("Preview leaked after draw failure", failure);
            }
        }
    }

    @Override
    public void handleError(String message, Throwable failure) {
        finished.completeExceptionally(failure);
        stop();
    }
}
