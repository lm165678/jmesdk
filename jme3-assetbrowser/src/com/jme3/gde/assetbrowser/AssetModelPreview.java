package com.jme3.gde.assetbrowser;

import com.jme3.anim.AnimComposer;
import com.jme3.anim.MorphControl;
import com.jme3.anim.SkinningControl;
import com.jme3.animation.AnimControl;
import com.jme3.animation.SkeletonControl;
import com.jme3.bounding.BoundingBox;
import com.jme3.bounding.BoundingSphere;
import com.jme3.bounding.BoundingVolume;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.light.AmbientLight;
import com.jme3.light.DirectionalLight;
import com.jme3.material.MatParamTexture;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.RenderPath;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.util.BufferUtils;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.TreeSet;

/** Owns the temporary render target on the SDK render thread after CPU preparation. */
final class AssetModelPreview {
    static final int SIZE = 384;
    private final int size;
    private final RenderManager renderManager;
    private final Node scene = new Node("Asset browser preview");
    private final Camera camera;
    private final ByteBuffer pixels;
    private final List<AnimComposer> composers = new ArrayList<>();
    private final List<AnimControl> legacy = new ArrayList<>();
    final List<String> clips;
    final long memory;
    private final ViewPort view;
    private final FrameBuffer target;
    private final boolean captureView;
    private String currentClip;
    private long lastFrame;
    private com.jme3.vt.VirtualTextures virtualTextures;
    private int streamingFrames;

    void enableVirtualTextures(com.jme3.vt.VirtualTextures processor) {
        virtualTextures = processor;
        processor.attach(view);
        streamingFrames = 30;
    }

    String virtualTextureStats() {
        return virtualTextures == null ? null : virtualTextures.statistics();
    }

    static ProjectAssetManager isolated(ProjectAssetManager source) {
        ProjectAssetManager manager = new ProjectAssetManager(source.getAssetFolder());
        source.getClassLoaders().forEach(manager::addClassLoader);
        return manager;
    }

    AssetModelPreview(SceneApplication app, ProjectAssetManager source, String asset) {
        this(app.getRenderManager(), loadModel(source, asset));
    }

    private static Spatial loadModel(ProjectAssetManager source, String asset) {
        return loadPrivate(isolated(source), asset);
    }

    static Spatial loadPrivate(ProjectAssetManager manager, String asset) {
        try {
            return manager.loadModel(asset);
        } finally {
            manager.clearCache();
        }
    }

    AssetModelPreview(RenderManager renderManager, Spatial model) {
        this(renderManager, model, SIZE, 1.35f);
    }

    AssetModelPreview(RenderManager renderManager, Spatial model, int size, float framingRadius) {
        this(renderManager, prepare(model), size, framingRadius);
    }

    /**
     * CPU preparation of a private model, before handing it to the render thread.
     * 第一步：后台加载此任务独占的模型，调用 prepare 采样首帧并计算姿态包围盒。
     * 第二步：把 Prepared 交给渲染线程创建预览，只绘制一次缩略图。
     * 第三步：渲染线程调用 close 释放目标；缩略图缓存避免后续重绘再次生成。
     */
    static Prepared prepare(Spatial model) {
        List<AnimComposer> composers = new ArrayList<>();
        List<AnimControl> legacy = new ArrayList<>();
        TreeSet<String> names = new TreeSet<>();
        model.depthFirstTraversal(spatial -> {
            for (int i = spatial.getNumControls() - 1; i >= 0; i--) {
                var control = spatial.getControl(i);
                if (control instanceof AnimComposer composer) {
                    composer.reset();
                    composers.add(composer);
                    names.addAll(composer.getAnimClipsNames());
                } else if (control instanceof AnimControl animation) {
                    animation.clearChannels();
                    legacy.add(animation);
                    names.addAll(animation.getAnimationNames());
                } else if (!(control instanceof SkinningControl || control instanceof MorphControl
                        || control instanceof SkeletonControl || AssetPreviewScene.appearance(control))) {
                    // Preview a private model without running application or physics controls.
                    spatial.removeControl(control);
                }
            }
        });
        List<String> clips = List.copyOf(names);
        String initialClip = clips.isEmpty() ? null : clips.get(0);
        if (!clips.isEmpty()) {
            selectClip(initialClip, composers, legacy);
            model.updateLogicalState(0);
        }
        return new Prepared(model, AssetPreviewScene.bounds(model), composers, legacy,
                clips, modelMemory(model), initialClip, AssetPreviewScene.hasSky(model));
    }

    record Prepared(Spatial model, BoundingVolume bounds, List<AnimComposer> composers,
            List<AnimControl> legacy, List<String> clips, long memory, String initialClip, boolean sky) { }

    AssetModelPreview(RenderManager renderManager, Prepared prepared, int size, float framingRadius) {
        this.renderManager = renderManager;
        this.size = size;
        camera = new Camera(size, size);
        pixels = BufferUtils.createByteBuffer(size * size * 4);
        Spatial model = prepared.model();
        composers.addAll(prepared.composers());
        legacy.addAll(prepared.legacy());
        clips = prepared.clips();
        memory = prepared.memory();
        currentClip = prepared.initialClip();
        var bounds = prepared.bounds();
        Vector3f center = bounds == null ? new Vector3f() : bounds.getCenter().clone();
        float radius = bounds instanceof BoundingBox box
                ? new Vector3f(box.getXExtent(), box.getYExtent(), box.getZExtent()).length()
                : bounds instanceof BoundingSphere sphere ? sphere.getRadius() : 1;
        float scale = Float.isFinite(radius) && radius > 1e-6f ? framingRadius / radius : 1f;
        Node normalized = new Node();
        normalized.setCullHint(Spatial.CullHint.Never);
        normalized.attachChild(model);
        normalized.setLocalScale(scale);
        normalized.setLocalTranslation(center.mult(-scale));
        scene.attachChild(normalized);
        scene.setCullHint(Spatial.CullHint.Never);
        captureView = prepared.sky();
        if (captureView) {
            // Keep the authored light scope and automatic sun selection.
            scene.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.CastAndReceive);
        } else {
            scene.addLight(new AmbientLight(new ColorRGBA(.45f, .45f, .45f, 1)));
            scene.addLight(new DirectionalLight(new Vector3f(-1, -2, -1).normalizeLocal(), ColorRGBA.White));
        }
        camera.setFrustumPerspective(40, 1, .05f, 100);
        // A disabled managed view releases physical-sky preparation on every
        // normal editor frame. Keep sky previews caller-owned between requests.
        view = captureView ? new ViewPort("Asset browser scene preview", camera)
                : renderManager.createPreView("Asset browser preview", camera);
        view.setEnabled(false);
        view.setRenderPath(RenderPath.Forward);
        view.setClearFlags(true, true, true);
        view.setBackgroundColor(new ColorRGBA(.045f, .055f, .07f, 1));
        target = new FrameBuffer(size, size, 1);
        target.setDepthBuffer(Image.Format.Depth);
        target.setColorBuffer(Image.Format.RGBA8);
        target.setSrgb(true);
        view.setOutputFrameBuffer(target);
        view.attachScene(scene);
    }

    private static long modelMemory(Spatial model) {
        var buffers = Collections.newSetFromMap(new IdentityHashMap<java.nio.Buffer, Boolean>());
        long[] total = {0};
        model.depthFirstTraversal(spatial -> {
            if (!(spatial instanceof Geometry geometry)) {
                return;
            }
            if (geometry.getMesh() != null) {
                for (var vertex : geometry.getMesh().getBufferList()) {
                    var data = vertex.getData();
                    if (data != null && buffers.add(data)) {
                        total[0] += (long) data.capacity() * vertex.getFormat().getComponentSize();
                    }
                }
            }
            if (geometry.getMaterial() != null) {
                for (var param : geometry.getMaterial().getParams()) {
                    if (param instanceof MatParamTexture texture && texture.getTextureValue() != null) {
                        var image = texture.getTextureValue().getImage();
                        if (image != null && image.getData() != null) {
                            for (ByteBuffer data : image.getData()) {
                                if (data != null && buffers.add(data)) {
                                    total[0] += data.capacity();
                                }
                            }
                        }
                    }
                }
            }
        });
        return total[0];
    }

    BufferedImage render(float yaw, float pitch, float distance, String clip, boolean playing) {
        boolean clipChanged = clip != null && !clip.equals(currentClip);
        if (clipChanged) {
            selectClip(clip);
        }
        for (AnimComposer composer : composers) {
            composer.setEnabled(playing || clipChanged);
        }
        for (AnimControl animation : legacy) {
            animation.setEnabled(playing || clipChanged);
        }
        long now = System.nanoTime();
        float elapsed = playing && lastFrame != 0 ? Math.min(.15f, (now - lastFrame) * 1e-9f) : 0f;
        lastFrame = playing ? now : 0;
        float horizontal = (float) Math.cos(pitch) * distance;
        camera.setLocation(new Vector3f((float) Math.sin(yaw) * horizontal,
                (float) Math.sin(pitch) * distance, (float) Math.cos(yaw) * horizontal));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        scene.updateLogicalState(elapsed);
        scene.updateGeometricState();

        var renderer = renderManager.getRenderer();
        Camera previousCamera = renderManager.getCurrentCamera();
        FrameBuffer previousBuffer = renderer.getCurrentFrameBuffer();
        view.setEnabled(true);
        try {
            renderManager.renderViewPort(view, elapsed);
            pixels.clear();
            renderer.readFrameBufferWithFormat(target, pixels, Image.Format.RGBA8);
        } finally {
            view.setEnabled(false);
            renderer.setFrameBuffer(previousBuffer);
            if (previousCamera != null) {
                previousCamera.onViewPortChange();
                renderManager.setCamera(previousCamera, false);
            }
        }
        BufferedImage result = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        int[] row = new int[size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int i = (y * size + x) * 4;
                row[x] = 0xff000000 | (pixels.get(i) & 255) << 16
                        | (pixels.get(i + 1) & 255) << 8 | (pixels.get(i + 2) & 255);
            }
            result.setRGB(0, size - 1 - y, size, 1, row, 0, size);
        }
        return result;
    }

    boolean isWarmingUp() {
        if (streamingFrames > 0) {
            streamingFrames--;
            return true;
        }
        return AssetPreviewScene.isWarmingUp(renderManager, view, scene);
    }

    boolean hasSky() {
        return captureView;
    }

    private void selectClip(String clip) {
        currentClip = clip;
        selectClip(clip, composers, legacy);
        lastFrame = 0;
    }

    private static void selectClip(String clip, List<AnimComposer> composers, List<AnimControl> legacy) {
        for (AnimComposer composer : composers) {
            composer.reset();
            if (composer.hasAnimClip(clip)) {
                composer.setCurrentAction(clip);
            }
        }
        for (AnimControl animation : legacy) {
            animation.clearChannels();
            if (animation.getAnimationNames().contains(clip)) {
                animation.createChannel().setAnim(clip, 0);
            }
        }
    }

    void close() {
        if (virtualTextures != null) {
            virtualTextures.close();
            virtualTextures = null;
        }
        if (captureView) {
            renderManager.releaseCaptureResources(view);
        } else {
            renderManager.removePreView(view);
        }
        view.clearScenes();
        target.dispose();
    }
}
