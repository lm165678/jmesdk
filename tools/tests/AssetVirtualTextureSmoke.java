package com.jme3.gde.assetbrowser;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.TextureKey;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.material.Material;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Quad;
import com.jme3.system.AppSettings;
import com.jme3.texture.Texture2D;
import com.jme3.texture.plugins.AWTLoader;
import com.jme3.ui.Picture;
import com.jme3.vt.TextureCatalog;
import com.jme3.vt.VirtualTextures;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Windowed OpenGL check for the private Asset Browser view. Pass the path to
 * a disposable mipmapped 4K DDS with a valid .dds.vt sibling.
 * 第一步：用 PagePack.build 生成测试页包。
 * 第二步：运行本类，确认普通预览、流送预览以及恢复后的图像和资源。
 */
public final class AssetVirtualTextureSmoke extends SimpleApplication {
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private Path file;
    private AssetModelPreview preview;
    private VirtualTextures vt;
    private Geometry mesh;
    private Material original;
    private BufferedImage reference;
    private int frames;
    private int views;

    public static void main(String[] args) throws Exception {
        var app = new AssetVirtualTextureSmoke();
        app.file = Path.of(args[0]).toAbsolutePath();
        var settings = new AppSettings(true);
        settings.setResolution(1600, 900);
        settings.setWindowSize(1600, 900);
        settings.setFullscreen(false);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start();
        try {
            app.done.get(45, TimeUnit.SECONDS);
        } finally {
            app.stop(true);
        }
        System.out.println("ASSET_VT_PREVIEW_PASS");
    }

    @Override
    public void simpleInitApp() {
        try {
            assetManager.registerLocator(file.getParent().toString(), FileLocator.class);
            original = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
            original.setTexture("ColorMap", assetManager.loadTexture(new TextureKey(file.getFileName().toString(), false)));
            mesh = new Geometry("Preview", new Quad(2, 2));
            mesh.setMaterial(original);
            views = renderManager.getPreViews().size();
            preview = new AssetModelPreview(renderManager, mesh);
            vt = new VirtualTextures(assetManager, 16, 8, true);
            vt.discover(mesh, new TextureCatalog(file.getParent()));
        } catch (Throwable failure) {
            done.completeExceptionally(failure);
        }
    }

    @Override
    public void simpleUpdate(float tpf) {
        if (done.isDone()) {
            return;
        }
        try {
            BufferedImage image = preview.render(0, 0, 4f, null, false);
            if (frames == 0) {
                reference = image;
                display(image, 120);
                preview.enableVirtualTextures(vt);
            } else if (frames == 30) {
                display(image, 870);
                long difference = 0;
                int visible = 0;
                for (int y = 0; y < image.getHeight(); y++) {
                    for (int x = 0; x < image.getWidth(); x++) {
                        int a = reference.getRGB(x, y);
                        int b = image.getRGB(x, y);
                        if (b != image.getRGB(0, 0)) {
                            visible++;
                        }
                        for (int shift = 0; shift < 24; shift += 8) {
                            difference += Math.abs(((a >> shift) & 255) - ((b >> shift) & 255));
                        }
                    }
                }
                double error = difference / (3.0 * Math.max(visible, 1));
                System.out.println(preview.virtualTextureStats() + " pixels=" + visible + " meanError=" + error);
                if (visible < 1024 || error > 12 || !vt.isActive() || vt.uploadedPages() <= 1) {
                    throw new AssertionError("Missing or incorrect streamed preview");
                }
            } else if (frames == 45) {
                preview.close();
                if (mesh.getMaterial() != original || views != renderManager.getPreViews().size() || vt.isActive()) {
                    throw new AssertionError("Preview state leaked");
                }
                done.complete(null);
            }
            frames++;
        } catch (Throwable failure) {
            done.completeExceptionally(failure);
        }
    }

    private void display(BufferedImage image, int x) {
        var picture = new Picture("Preview " + x);
        picture.setTexture(assetManager, new Texture2D(new AWTLoader().load(image, true)), false);
        picture.setWidth(600);
        picture.setHeight(600);
        picture.setPosition(x, 150);
        guiNode.attachChild(picture);
    }
}
