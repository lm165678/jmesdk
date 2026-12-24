package com.jme3.gde.core.scene;

import com.jme3.asset.AssetManager;
import com.jme3.gde.core.sceneviewer.ViewerResizeHost;
import com.jme3.light.DirectionalLight;
import com.jme3.material.Material;
import com.jme3.math.Vector3f;
import com.jme3.post.FilterPostProcessor;
import com.jme3.post.filters.FXAAFilter;
import com.jme3.post.filters.TemporalAAFilter;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.RenderPath;
import com.jme3.renderer.ViewPort;
import com.jme3.renderer.rgi.RGIRenderer;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Box;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.system.JmeSystem;
import com.jme3.system.SystemListener;
import com.jme3.system.awt.AwtPanel;
import com.jme3.system.awt.PaintMode;
import java.awt.EventQueue;
import java.awt.Frame;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Standalone native AWT regression. Run with -Djme.sdk.previewRGI=OpenGL or Vulkan.
 * Defaults to Forward + FXAA. Use -Dtest.path=TiledDeferredGPU -Dtest.taa=true
 * for the deferred case. Each of 12 resizes includes 24 intermediate layouts.
 * Compare the same settled size before and after, without forcing a GC.
 */
public final class ViewerResizeSmoke implements SystemListener {
    private final CountDownLatch done = new CountDownLatch(1);
    private volatile Throwable failure;
    private PreviewPanelsContext context;
    private AwtPanel panel;
    private Frame window;
    private ViewerResizeHost host;
    private RenderManager manager;
    private Camera camera;
    private Geometry box;
    private int settled;
    private volatile int step;
    private int initialTargets;
    private int initialTextures;

    public static void main(String[] args) throws Exception {
        ViewerResizeSmoke test = new ViewerResizeSmoke();
        AppSettings settings = new AppSettings(true);
        settings.setResolution(320, 240);
        settings.setAudioRenderer(null);
        settings.setGpuSceneEnabled(false);
        settings.setCustomRenderer(PreviewPanelsContext.class);
        test.context = (PreviewPanelsContext) JmeSystem.newContext(settings, JmeContext.Type.OffscreenSurface);
        EventQueue.invokeAndWait(() -> {
            test.panel = test.context.createPanel(PaintMode.Accelerated, true);
            test.window = new Frame("3DViewer resize test");
            test.window.setUndecorated(true);
            test.host = new ViewerResizeHost(test.panel);
            test.window.add(test.host);
            test.window.setSize(320, 240);
            test.window.setVisible(true);
        });
        test.context.setInputSource(test.panel);
        test.context.setSystemListener(test);
        test.context.create(false);
        if (!test.done.await(45, TimeUnit.SECONDS)) {
            System.err.println("Resize timeout at step " + test.step);
            System.exit(2);
        }
        test.context.destroy(true);
        EventQueue.invokeAndWait(test.window::dispose);
        if (test.failure != null) {
            test.failure.printStackTrace();
            System.exit(1);
        }
        System.out.println("VIEWER_RESIZE_PASS");
        System.exit(0);
    }

    @Override
    public void initialize() {
        manager = new RenderManager(context.getRenderer());
        manager.setTimer(context.getTimer());
        context.openViewer(panel, manager, false);
        manager.getRenderer().getStatistics().setEnabled(true);
        AssetManager assets = JmeSystem.newAssetManager(getClass().getResource("/com/jme3/asset/Desktop.cfg"));
        manager.configureGpuScene(assets, context.getSettings());
        camera = new Camera(320, 240);
        camera.setFrustumPerspective(45, 320f / 240, .1f, 100);
        camera.setLocation(new Vector3f(0, 0, 5));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        ViewPort view = manager.createMainView("Resize", camera);
        view.setClearFlags(true, true, true);
        view.setRenderPath(RenderPath.valueOf(System.getProperty("test.path", "Forward")));
        box = new Geometry("Box", new Box(1, 1, 1));
        box.setMaterial(new Material(assets, "Common/MatDefs/Light/PBRLighting.j3md"));
        box.addLight(new DirectionalLight(new Vector3f(-1, -1, -1).normalizeLocal()));
        box.updateGeometricState();
        view.attachScene(box);
        FilterPostProcessor filters = new FilterPostProcessor(assets);
        filters.addFilter(Boolean.getBoolean("test.taa") ? new TemporalAAFilter() : new FXAAFilter());
        view.addProcessor(filters);
        panel.setShaderSrgbOutput(assets);
        ViewPort gui = manager.createPostView("GUI", camera.clone());
        panel.attachTo(true, view, gui);
    }

    private static int entries(Object backend, String field) throws ReflectiveOperationException {
        Field map = backend.getClass().getDeclaredField(field);
        map.setAccessible(true);
        return ((Map<?, ?>) map.get(backend)).size();
    }

    @Override
    public void update() {
        if (done.getCount() == 0) {
            return;
        }
        try {
            box.updateGeometricState();
            manager.render(1f / 60f, true);
            int width = (step % 2 == 0) ? 320 : 490;
            if (panel.getWidth() != width || camera.getWidth() != Math.round(width * panel.getFramebufferScaleX())) {
                settled = 0;
                return;
            }
            if (++settled < 6) {
                return;
            }
            settled = 0;
            int[] stats = new int[13];
            manager.getRenderer().getStatistics().getData(stats);
            int targets = stats[12];
            int textures = stats[9];
            if (PreviewRgi.active() == PreviewRgi.Backend.Vulkan) {
                Object backend = ((RGIRenderer) manager.getRenderer()).getRGI();
                targets = entries(backend, "targets");
                textures = entries(backend, "textures");
            }
            System.out.println("step=" + step + " width=" + camera.getWidth()
                    + " targets=" + targets + " textures=" + textures);
            if (step == 0) {
                initialTargets = targets;
                initialTextures = textures;
            }
            if (step == 12) {
                if (targets <= 0 || textures <= 0 || targets > initialTargets || textures > initialTextures) {
                    throw new AssertionError("Render resources grew across resizes");
                }
                done.countDown();
                return;
            }
            step++;
            EventQueue.invokeLater(() -> {
                try {
                    int newWidth = width == 320 ? 490 : 320;
                    int newHeight = width == 320 ? 310 : 240;
                    host.dragTo(newWidth, newHeight);
                    window.setSize(newWidth, newHeight);
                } catch (Throwable error) {
                    handleError("layout", error);
                }
            });
        } catch (Throwable error) {
            handleError("render", error);
        }
    }

    @Override
    public void handleError(String message, Throwable error) {
        failure = error;
        done.countDown();
    }

    @Override
    public void destroy() {
        if (manager != null) {
            context.closeViewer(panel, manager);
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
