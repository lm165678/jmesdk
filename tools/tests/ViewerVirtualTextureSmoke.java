package com.jme3.gde.core.scene;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.TextureKey;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.material.Material;
import com.jme3.renderer.RenderManager;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Quad;
import com.jme3.system.AppSettings;
import com.jme3.util.BufferUtils;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Standalone native check. Pass a disposable DDS with a valid page pack.
 * 第一步：生成测试 DDS 的页包。第二步：传入该 DDS，比较流送前后像素并检查关闭时的材质。
 */
public final class ViewerVirtualTextureSmoke extends SimpleApplication {
    private final VirtualTexturePreview preview = new VirtualTexturePreview();
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private final ByteBuffer pixels = BufferUtils.createByteBuffer(1600 * 900 * 4);
    private final Geometry surface = new Geometry("Preview", new Quad(4, 4));
    private Path file;
    private Material original;
    private byte[] reference;
    private int frames;
    private int processors;

    public static void main(String[] args) throws Exception {
        var app = new ViewerVirtualTextureSmoke();
        app.file = Path.of(args[0]).toAbsolutePath();
        var config = new AppSettings(true);
        config.setRenderer(AppSettings.LWJGL_OPENGL43);
        config.setWindowSize(1600, 900);
        config.setResolution(1600, 900);
        config.setFullscreen(false);
        config.setAudioRenderer(null);
        app.setSettings(config);
        app.setShowSettings(false);
        app.start();
        try {
            app.done.get(55, TimeUnit.SECONDS);
        } finally {
            app.stop(true);
        }
    }

    @Override
    public void simpleInitApp() {
        assetManager.registerLocator(file.getParent().toString(), FileLocator.class);
        original = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        original.setTexture("ColorMap", assetManager.loadTexture(new TextureKey(file.getFileName().toString(), false)));
        surface.setMaterial(original);
        surface.setLocalTranslation(-2, -2, 0);
        rootNode.attachChild(surface);
        processors = viewPort.getProcessors().size();
        setDisplayFps(false);
        setDisplayStatView(false);
    }

    @Override
    public void update() {
        if (done.isDone()) {
            return;
        }
        try {
            if (frames < 10) {
                super.update();
            } else {
                preview.render(rootNode, file.getParent(), assetManager, viewPort, super::update);
            }
            if (surface.getMaterial() != original) {
                throw new AssertionError("Preview material escaped draw scope");
            }
            if (++frames > 120 && preview.status().contains("active=true")) {
                String result = preview.status();
                preview.close();
                if (viewPort.getProcessors().size() != processors || reference != null) {
                    throw new AssertionError("Preview did not render or detach");
                }
                System.out.println("VIEWER_VT_PASS " + result);
                done.complete(null);
            }
        } catch (Throwable error) {
            done.completeExceptionally(error);
        }
    }

    @Override
    public void simpleRender(RenderManager manager) {
        if (frames != 9 && !(frames >= 120 && preview.status().contains("active=true") && reference != null)) {
            return;
        }
        pixels.clear();
        renderer.readFrameBuffer(viewPort.getOutputFrameBuffer(), pixels);
        pixels.clear();
        if (frames == 9) {
            reference = new byte[pixels.remaining()];
            pixels.get(reference);
            return;
        }
        if (surface.getMaterial() == original) {
            throw new AssertionError("Missing VT material in draw scope");
        }
        long difference = 0;
        int visible = 0;
        for (int i = 0; i < reference.length; i++) {
            difference += Math.abs((reference[i] & 255) - (pixels.get(i) & 255));
            if (pixels.get(i) != pixels.get(i & 3)) {
                visible++;
            }
        }
        System.out.println("Visible channels " + visible + " mean difference " + (double) difference / reference.length);
        if (visible < 1000 || difference > 2L * reference.length) {
            throw new AssertionError("Incorrect preview pixels");
        }
        reference = null;
    }
}
