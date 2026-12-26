/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.scene;

import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.post.FilterPostProcessor;
import com.jme3.post.filters.ColorGradingFilter;
import com.jme3.post.filters.UpscalingPass;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Box;
import com.jme3.scene.shape.Quad;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.system.JmeSystem;
import com.jme3.system.SystemListener;
import com.jme3.system.awt.AwtPanel;
import com.jme3.system.awt.PaintMode;
import com.jme3.texture.Image;
import java.awt.EventQueue;
import java.awt.Frame;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Standalone AWT test for the main viewer. Requires an interactive desktop and
 * the matching SDK core, baselibs (including frame-gen), LWJGL and NetBeans
 * dependencies on the classpath. Run each configuration in its own process.
 * <pre>{@code
 * // 第一步：在支持 FSR3 的 Vulkan 设备上运行，检查插帧、缩放和恢复。
 * java --enable-native-access=ALL-UNNAMED -Djme.sdk.previewRGI=Vulkan com.jme3.gde.core.scene.ViewerFgSmoke
 * // 第二步：切到 OpenGL，检查面板继续呈现且不会插帧。
 * java --enable-native-access=ALL-UNNAMED -Djme.sdk.previewRGI=OpenGL com.jme3.gde.core.scene.ViewerFgSmoke
 * }</pre>
 * Use -Djme.sdk.previewVulkan=1.0 to test an explicit lower version,
 * -Dtest.noFg=true for a disabled baseline or -Dtest.repaint=true to check
 * readback mode. Panel acknowledgments measure completed panel updates. The
 * separate generation counters count Vulkan presents, not monitor scanout.
 */
public final class ViewerFgSmoke implements SystemListener {
    private static final int INITIAL_WIDTH = 480;
    private static final int INITIAL_HEIGHT = 320;
    private static final int FINAL_WIDTH = 576;
    private static final int FINAL_HEIGHT = 352;
    private static final int WARMUP = 5;
    private static final int SAMPLES = 12;

    private enum Stage {
        BASE(false), REQUEST(true), RESIZED(true), SRGB_OFF(true), SRGB_ON(true),
        RESTORE(false), SECOND_REQUEST(true), SECOND_RESTORE(false);

        final boolean request;

        Stage(boolean request) {
            this.request = request;
        }
    }

    private final CountDownLatch done = new CountDownLatch(1);
    private final boolean vulkan = PreviewRgi.active() == PreviewRgi.Backend.Vulkan;
    private final boolean noFg = Boolean.getBoolean("test.noFg");
    private final boolean repaint = Boolean.getBoolean("test.repaint");
    private volatile Throwable failure;
    private volatile Stage stage = Stage.BASE;
    private volatile int acknowledged;
    private boolean eligible;
    private int stable;
    private int rendered;
    private long generatedAtStart;
    private long presentedAtStart;
    private Frame window;
    private PreviewPanelsContext context;
    private AppSettings applicationSettings;
    private int viewerVersion;
    private AwtPanel panel;
    private RenderManager manager;
    private AssetManager assets;
    private Camera camera;
    private ViewPort scene;
    private Geometry marker;
    private Geometry box;
    private FilterPostProcessor chain;
    private UpscalingPass upscale;
    private CompletableFuture<Void> confirmation;

    public static void main(String[] args) throws Exception {
        ViewerFgSmoke test = new ViewerFgSmoke();
        AppSettings settings = new AppSettings(true);
        settings.setResolution(INITIAL_WIDTH, INITIAL_HEIGHT);
        settings.setAudioRenderer(null);
        settings.setVSync(false);
        settings.setFrameRate(60);
        settings.setGammaCorrection(true);
        settings.setGpuSceneEnabled(false);
        settings.setRgiBypass(true);
        settings.setRenderer(PreviewPanelsContext.previewRenderer());
        settings.setCustomRenderer(PreviewPanelsContext.class);
        test.applicationSettings = settings;
        test.context = (PreviewPanelsContext) JmeSystem.newContext(settings, JmeContext.Type.OffscreenSurface);
        EventQueue.invokeAndWait(() -> {
            test.panel = test.context.createPanel(test.repaint ? PaintMode.Repaint : PaintMode.Accelerated, true);
            test.window = new Frame("Viewer frame generation");
            test.window.setUndecorated(true);
            test.window.setFocusableWindowState(false);
            test.window.add(test.panel);
            test.window.setSize(INITIAL_WIDTH, INITIAL_HEIGHT);
            test.window.setVisible(true);
        });
        test.context.setSystemListener(test);
        try {
            test.context.create(false);
            if (!test.done.await(70, TimeUnit.SECONDS)) {
                System.err.println("Timeout at " + test.stage + ", confirmed=" + test.acknowledged);
                System.exit(2);
            }
            test.context.destroy(true);
        } finally {
            EventQueue.invokeAndWait(test.window::dispose);
        }
        if (test.failure != null) {
            test.failure.printStackTrace();
            System.exit(1);
        }
        System.out.println("SDK_FG_VIEWER_PASS " + PreviewRgi.active() + " expectedFG=" + (test.eligible && !test.noFg)
                + " rendered=" + test.rendered + " panelAcknowledgments=" + test.acknowledged);
        System.exit(0);
    }

    @Override
    public void initialize() {
        manager = new RenderManager(context.getRenderer());
        manager.setTimer(context.getTimer());
        // The SDK may apply the toolbar settings before the first scene opens.
        if (vulkan) {
            context.setSettings(applicationSettings);
        }
        boolean nativeViewer = context.openViewer(panel, manager, false);
        require(!vulkan || nativeViewer, "Vulkan did not open the native viewer");
        int version = context.getSettings().getVulkanApiVersion();
        viewerVersion = version;
        if (vulkan && System.getProperty("jme.sdk.previewVulkan") == null) {
            require(version >= ((1 << 22) | (3 << 12)), "Expected automatic Vulkan 1.3 on this test GPU");
        }
        eligible = vulkan && !repaint && version >= ((1 << 22) | (3 << 12));
        System.out.printf("backend=%s version=0x%x repaint=%s eligible=%s%n",
                PreviewRgi.active(), version, repaint, eligible);
        assets = JmeSystem.newAssetManager(getClass().getResource("/com/jme3/asset/Desktop.cfg"));
        manager.configureGpuScene(assets, context.getSettings());
        camera = new Camera(INITIAL_WIDTH, INITIAL_HEIGHT);
        camera.setFrustumPerspective(45, (float) INITIAL_WIDTH / INITIAL_HEIGHT, .1f, 100f);
        camera.setLocation(new Vector3f(0, 0, 5));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        scene = manager.createMainView("Scene", camera);
        scene.setClearFlags(true, true, true);
        scene.setBackgroundColor(new ColorRGBA(.025f, .04f, .09f, 1f));
        box = new Geometry("Moving box", new Box(.8f, .8f, .8f));
        Material surface = new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md");
        surface.setColor("Color", new ColorRGBA(1f, .005f, .001f, 1));
        box.setMaterial(surface);
        scene.attachScene(box);

        chain = new FilterPostProcessor(assets);
        chain.setFrameBufferFormat(Image.Format.RGBA16F);
        chain.setNumSamples(1);
        upscale = new UpscalingPass();
        upscale.setAlgorithm(UpscalingPass.Algorithm.FSR3);
        upscale.setRenderScale(2f / 3f);
        upscale.setEnabled(vulkan);
        chain.addFilter(upscale);
        chain.addFilter(new ColorGradingFilter());
        scene.addProcessor(chain);

        ViewPort gui = manager.createPostView("HUD", camera.clone());
        marker = new Geometry("Fixed green HUD", new Quad(55, 8));
        marker.setQueueBucket(RenderQueue.Bucket.Gui);
        Material green = new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md");
        green.setColor("Color", ColorRGBA.Green);
        marker.setMaterial(green);
        marker.setLocalTranslation(10, 10, 0);
        gui.attachScene(marker);
        panel.setShaderSrgbOutput(assets);
        panel.attachTo(true, scene, gui);
    }

    private static void require(boolean valid, String reason) {
        if (!valid) {
            throw new AssertionError(reason);
        }
    }

    private void onPresentation() {
        acknowledged++;
        boolean resized = stage.ordinal() >= Stage.RESIZED.ordinal();
        int width = resized ? FINAL_WIDTH : INITIAL_WIDTH;
        int height = resized ? FINAL_HEIGHT : INITIAL_HEIGHT;
        if (panel.getWidth() != width || panel.getHeight() != height
                || camera.getWidth() != Math.round(width * panel.getFramebufferScaleX())
                || camera.getHeight() != Math.round(height * panel.getFramebufferScaleY())) {
            stable = 0;
            return;
        }
        stable++;
        if (stable != WARMUP && stable != WARMUP + SAMPLES) {
            return;
        }
        Map<String, Double> values = new LinkedHashMap<>();
        context.frameGenerationStatus(panel, values);
        long generated = values.getOrDefault("FrameGenerationGenerated", 0d).longValue();
        long presented = values.getOrDefault("FrameGenerationPresented", 0d).longValue();
        if (stable == WARMUP) {
            generatedAtStart = generated;
            presentedAtStart = presented;
            return;
        }
        long delta = generated - generatedAtStart;
        long presents = presented - presentedAtStart;
        System.out.printf("stage=%s size=%dx%d confirmed=%d genDelta=%d presentDelta=%d %s%n",
                stage, camera.getWidth(), camera.getHeight(), acknowledged, delta, presents, values);
        boolean supported = eligible && stage != Stage.SRGB_OFF;
        boolean active = supported && stage.request && !noFg;
        require(values.get("FrameGenerationSupported") == (supported ? 1d : 0d), "Incorrect capability " + values);
        require(values.get("FrameGenerationActive") == (active ? 1d : 0d), "Incorrect active state " + values);
        if (active) {
            require(delta == SAMPLES && presents == 2 * SAMPLES, "Missing generated/real frame pairs");
        } else {
            require(delta == 0, "Generated frames while inactive");
        }
        if (stage == Stage.SECOND_RESTORE) {
            done.countDown();
            return;
        }
        stage = Stage.values()[stage.ordinal() + 1];
        stable = 0;
        if (vulkan && (stage == Stage.REQUEST || stage == Stage.SECOND_REQUEST)) {
            applicationSettings.setFrameRate(stage == Stage.REQUEST ? 120 : 60);
            context.setSettings(applicationSettings);
            context.applyVulkanFrameLimit();
            require(context.getSettings().getVulkanApiVersion() == viewerVersion,
                    "Changing the frame cap reset the negotiated Vulkan version");
        }
        if (stage == Stage.RESIZED) {
            EventQueue.invokeLater(() -> window.setSize(FINAL_WIDTH, FINAL_HEIGHT));
        } else if (stage == Stage.SRGB_OFF || stage == Stage.SRGB_ON) {
            // Keep the FG request armed throughout this switch. Only the panel
            // can decide whether its new main framebuffer supports generation.
            panel.setShaderSrgbOutput(stage == Stage.SRGB_ON ? assets : null);
        }
    }

    @Override
    public void update() {
        if (done.getCount() == 0) {
            return;
        }
        try {
            if (confirmation != null && confirmation.isDone()) {
                confirmation.join();
                confirmation = null;
                onPresentation();
            }
            context.setFrameGeneration(panel, scene, upscale, stage.request && !noFg);
            box.setLocalTranslation((float) Math.sin(rendered * .056) * 1.15f, 0, 0);
            box.rotate(.01f, .014f, 0);
            box.updateGeometricState();
            marker.updateGeometricState();
            manager.render(1f / 60f, true);
            rendered++;
            if (confirmation == null) {
                confirmation = panel.awaitFramePresentation();
            }
        } catch (Throwable error) {
            handleError("render", error);
        }
    }

    @Override
    public void handleError(String message, Throwable error) {
        if (failure == null) {
            failure = error;
            System.err.println("Error during " + message + " at " + stage);
        }
        done.countDown();
    }

    @Override
    public void destroy() {
        try {
            if (confirmation != null) {
                confirmation.cancel(false);
            }
            if (upscale != null) {
                context.setFrameGeneration(panel, scene, upscale, false);
            }
            if (scene != null && chain != null) {
                scene.removeProcessor(chain);
            }
            if (manager != null) {
                context.closeViewer(panel, manager);
            }
        } catch (Throwable error) {
            handleError("destroy", error);
        }
    }

    @Override
    public void requestClose(boolean escape) {
    }

    @Override
    public void gainFocus() {
    }

    @Override
    public void loseFocus() {
    }
}
