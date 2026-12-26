package com.jme3.gde.scenecomposer;

import com.jme3.app.SimpleApplication;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.renderer.RenderPath;
import com.jme3.renderer.gpuscene.GpuScenePipeline;
import com.jme3.scene.instancing.FastInstancedNode;
import com.jme3.scene.shape.Box;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.texture.Image;
import com.jme3.util.BufferUtils;
import java.util.Arrays;
import java.util.List;

/** Offscreen before/layer/slot/after check. Use --gl for OpenGL, --cpu to disable GPUScene. */
public final class FastInstanceHighlightSmoke extends SimpleApplication {
    private static final int WIDTH = 640;
    private static final int HEIGHT = 360;
    private FastInstancedNode layer;
    private GpuScenePipeline gpu;
    private SelectionHighlight highlight;
    private byte[] original;
    private long revision;
    private boolean cpu;
    private int frame;

    public static void main(String[] args) {
        var app = new FastInstanceHighlightSmoke();
        var settings = new AppSettings(true);
        app.cpu = Arrays.asList(args).contains("--cpu");
        settings.setResolution(WIDTH, HEIGHT);
        settings.setGpuSceneEnabled(false);
        settings.setRenderer(Arrays.asList(args).contains("--gl")
                ? AppSettings.LWJGL_OPENGL43 : AppSettings.VULKAN_10);
        settings.setAudioRenderer(null);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
    }

    @Override
    public void simpleInitApp() {
        setDisplayFps(false);
        setDisplayStatView(false);
        cam.setLocation(Vector3f.ZERO);
        cam.setFrustumPerspective(50, (float) WIDTH / HEIGHT, .1f, 200f);
        cam.lookAtDirection(new Vector3f(0, 0, -1), Vector3f.UNIT_Y);
        var material = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        material.setColor("Color", ColorRGBA.Blue);
        layer = new FastInstancedNode("Grass", new Box(.42f, .42f, .42f), material, 2f);
        layer.setDistanceCull(12);
        layer.addInstance(new Transform(new Vector3f(-1, 0, -5)));
        layer.addInstance(new Transform(new Vector3f(1, 0, -5)));
        layer.addInstance(new Transform(new Vector3f(0, 0, -35)));
        rootNode.attachChild(layer);
        revision = layer.getInstanceRevision();
        gpu = new GpuScenePipeline(assetManager, rootNode);
        gpu.setEnabled(!cpu);
        gpu.setOcclusionCulling(false);
        renderManager.setPipeline(viewPort, gpu);
        var tools = renderManager.createPostView("Editor tools", cam);
        tools.setClearFlags(false, false, false);
        tools.setRenderPath(RenderPath.Forward);
        highlight = new SelectionHighlight(assetManager, tools, viewPort);
    }

    @Override
    public void simpleUpdate(float tpf) {
        frame++;
        if (frame == 5) {
            highlight.update(List.of(layer));
        } else if (frame == 8) {
            highlight.update(List.of(new FastInstanceTarget(layer, 1)));
        } else if (frame == 11) {
            highlight.update(List.of(new FastInstanceTarget(layer, 2)));
        } else if (frame == 14) {
            highlight.update(List.of());
        }
    }

    @Override
    public void update() {
        super.update();
        if (frame != 4 && frame != 7 && frame != 10 && frame != 13 && frame != 16) {
            return;
        }
        int visible = cpu ? ((FastInstancedNode.Batch) layer.getChild(0)).getNumVisibleInstances()
                : gpu.readVisibleCount();
        if (visible != 2 || layer.getInstanceRevision() != revision || layer.getQuantity() != 1) {
            throw new AssertionError("Layer was changed: " + visible);
        }
        var buffer = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        renderer.readFrameBufferWithFormat(null, buffer, Image.Format.RGBA8);
        byte[] pixels = new byte[buffer.capacity()];
        buffer.rewind().get(pixels);
        if (frame == 4) {
            original = pixels;
            return;
        }
        int[] changed = new int[3];
        for (int i = 0; i < WIDTH * HEIGHT; i++) {
            if (pixels[4 * i] != original[4 * i]) {
                changed[(i % WIDTH) * 3 / WIDTH]++;
            }
        }
        System.out.println("frame=" + frame + " visible=" + visible + " changes=" + Arrays.toString(changed));
        if ((changed[0] > 50) != (frame == 7) || (changed[2] > 50) != (frame <= 10)
                || frame >= 13 && !Arrays.equals(original, pixels)) {
            throw new AssertionError("Unexpected selection coverage or failure to restore pixels");
        }
        if (frame == 16) {
            System.out.println("FAST_HIGHLIGHT_PASS cpu=" + cpu);
            stop();
        }
    }

    @Override
    public void handleError(String message, Throwable failure) {
        failure.printStackTrace();
        System.exit(1);
    }
}
