package com.jme3.renderer.vulkan;

import com.jme3.math.Vector2f;
import com.jme3.post.SceneProcessor;
import com.jme3.post.filters.UpscalingPass;
import com.jme3.profile.AppProfiler;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.Renderer;
import com.jme3.renderer.SrgbPresentation;
import com.jme3.renderer.ViewPort;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.renderer.rgi.RGIGpuCompletion;
import com.jme3.system.awt.AwtPanel;
import com.jme3.system.awt.AwtPanel.FrameResult;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.Texture2D;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VK13;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;

/**
 * SDK-only AWT host for the frame-gen JAR. Keep this class in the baselibs
 * module so it shares the engine extensions' package and class loader.
 * The panel owns its swapchain, peer revision, acquisition timeout and retry
 * policy. Only the main SDR viewer opts in. All methods run on its device thread.
 * <pre>{@code
 * // 第一步：主视口启用 FSR3 后，在 FPP 后面挂接，默认不创建。
 * ViewerFrameGeneration frames = new ViewerFrameGeneration(view, upscale);
 * // 第二步：每次面板呈现时交由同一个 AWT 宿主处理，工具和 GUI 仍只绘制一次。
 * FrameResult result = frames.present(host, panel, revision, manager, target, output);
 * // 第三步：更新 FPS 文本时采样已有计数，返回零时仍显示渲染帧率。
 * double presentedFps = frames.samplePresentedFps(System.nanoTime());
 * // 第四步：切换算法、关闭场景或更换设备前解除绑定，恢复单帧呈现。
 * frames.close();
 * }</pre>
 */
public final class ViewerFrameGeneration implements SceneProcessor, AutoCloseable {
    private static final Logger LOG = Logger.getLogger(ViewerFrameGeneration.class.getName());
    private final ViewPort scene;
    private final UpscalingPass pass;
    private final Runnable detach;
    private final Fsr3PresentRate presentRate = new Fsr3PresentRate();
    private RenderManager manager;
    private SrgbPresentation composition;
    private VulkanDrv driver;
    private Fsr3FrameInputs inputs;
    private RGIGpuCompletion pending;
    private final VulkanPresentImage hudless = new VulkanPresentImage();
    private FrameBuffer clean;
    private FrameBuffer original;
    private FrameBuffer interpolated;
    private Texture2D[] colors;
    private Texture2D[] output;
    private boolean prepared;
    private boolean captured;
    private boolean reset = true;
    private boolean active;
    private int failure;
    private long frameId;
    private long generated;
    private long presented;

    /** Prefer 1.3 on the selected GPU even when another installed adapter is older.
     * Check the actual presentation device separately once the surface is open. */
    public static boolean supportsVulkan13(Renderer renderer) {
        if (VK.getInstanceVersionSupported() < VK13.VK_API_VERSION_1_3) {
            return false;
        }
        boolean[] supported = {false};
        VulkanNativeCompute.adapter(renderer).resolveTexture(false, (device, resolve) -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.malloc(stack);
                VK10.vkGetPhysicalDeviceProperties(device.nativeDevice().getPhysicalDevice(), props);
                supported[0] = props.apiVersion() >= VK13.VK_API_VERSION_1_3;
            }
        });
        return supported[0];
    }

    /** Check the live device after the panel has replaced its offscreen renderer.
     * The frame cap and other mutable AppSettings do not describe device capabilities. */
    public static boolean hasVulkan13Device(Renderer renderer) {
        boolean[] available = {false};
        VulkanNativeCompute.adapter(renderer).resolveTexture(false, (driver, resolve) -> {
            var device = driver.nativeDevice();
            available[0] = device.getCapabilitiesInstance().Vulkan13 && device.getCapabilities().Vulkan13;
        });
        return available[0];
    }

    public ViewerFrameGeneration(ViewPort scene, UpscalingPass pass) {
        this.scene = scene;
        this.pass = pass;
        detach = pass.attachFramePreparation(this::prepare);
        scene.addProcessor(this);
    }

    public boolean matches(ViewPort view, UpscalingPass upscaler) {
        return scene == view && pass == upscaler && scene.getProcessors().contains(this);
    }

    /**
     * Samples successful original and generated presents for the FPS text on
     * the device thread. Returns zero while inactive or warming up.
     */
    public double samplePresentedFps(long nowNanos) {
        if (!active) {
            presentRate.reset();
            return 0d;
        }
        presentRate.sample(nowNanos, presented, generated);
        return presentRate.fps(nowNanos);
    }

    /** Only successfully submitted panel presents are counted, including the first original. */
    public void status(Map<String, Double> values) {
        values.put("FrameGenerationGenerated", (double) generated);
        values.put("FrameGenerationPresented", (double) presented);
        values.put("FrameGenerationActive", active ? 1d : 0d);
        if (failure != 0) {
            values.put("FrameGenerationReason", (double) failure);
            values.put("FrameGenerationSupported", 0d);
        }
    }

    private static FrameBuffer target(String name, int width, int height) {
        Texture2D texture = new Texture2D(width, height, Image.Format.RGBA8);
        texture.setMinFilter(Texture.MinFilter.NearestNoMipMaps);
        FrameBuffer fb = new FrameBuffer(width, height, 1);
        fb.setName("Viewer/FSR3/" + name);
        fb.setSrgb(false);
        fb.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(texture));
        return fb;
    }

    private static Texture2D color(FrameBuffer fb) {
        return (Texture2D) fb.getColorTarget(0).getTexture();
    }

    private void allocate(Renderer renderer, int width, int height, int outWidth, int outHeight) {
        VulkanNativeCompute.adapter(renderer).resolveTexture(true, (device, resolve) -> driver = device);
        inputs = new Fsr3FrameInputs(renderer, driver, width, height, outWidth, outHeight);
        clean = target("Scene", outWidth, outHeight);
        original = target("SceneWithUI", outWidth, outHeight);
        interpolated = target("Generated", outWidth, outHeight);
        colors = new Texture2D[]{color(original), color(clean)};
        output = new Texture2D[]{color(interpolated)};
        // The AWT presenter requires imported render targets, including the compute output.
        FrameBuffer previous = renderer.getCurrentFrameBuffer();
        try {
            renderer.setFrameBuffer(interpolated);
            renderer.setFrameBuffer(clean);
        } finally {
            renderer.setFrameBuffer(previous);
        }
    }

    private void prepare(RenderManager rm, ViewPort view, Texture2D depth, Texture2D motion, Vector2f jitter,
            float seconds, int outWidth, int outHeight, boolean cut) {
        if (failure != 0 || view != scene || composition == null || manager != rm) {
            return;
        }
        FrameBuffer target = composition.getCompositionTarget();
        if (target.getWidth() != outWidth || target.getHeight() != outHeight) {
            reset = true;
            return;
        }
        int width = depth.getImage().getWidth();
        int height = depth.getImage().getHeight();
        if (prepared || (inputs != null && (inputs.width != width || inputs.height != height))) {
            // A hidden or resized panel may skip onFrameEnd after preparation.
            release();
        }
        Renderer renderer = rm.getRenderer();
        if (inputs == null) {
            try {
                allocate(renderer, width, height, outWidth, outHeight);
            } catch (RuntimeException | LinkageError unavailable) {
                // A missing Java dependency does not establish GPU or native library support.
                if (unavailable instanceof NoClassDefFoundError) {
                    failure = 9;
                } else {
                    failure = unavailable instanceof UnsupportedOperationException || unavailable instanceof LinkageError ? 4 : 7;
                }
                LOG.log(Level.WARNING, "Cannot initialize FSR3 frame generation in the viewer", unavailable);
                release();
                return;
            }
        }
        // AMD's dynamic descriptors must survive until the previous interpolation completes.
        // Wait for that command prefix only, never for the whole queue in steady state.
        VulkanNativeCompute.adapter(renderer).resolveTexture(true, (device, resolve) -> {
            finishInterpolation();
            if (pending == null) {
                device.preparePresentationImage(clean, hudless);
            }
        });
        if (pending != null) {
            // A slow device must not stall the AWT host or reuse in-flight descriptors.
            reset = true;
            return;
        }
        reset |= cut;
        prepared = true;
        captured = false;
        inputs.record(depth, motion, view.getCamera(), jitter, seconds, reset, ++frameId, hudless.image);
    }

    @Override
    public void postFrame(FrameBuffer out) {
        if (prepared && composition != null) {
            // Same SDR transfer and dithering before the editor tools and GUI draw.
            composition.present(manager, clean);
            captured = true;
        }
    }

    public FrameResult present(VulkanPanelContext host, AwtPanel panel, int revision, RenderManager rm,
            FrameBuffer target, SrgbPresentation srgb) {
        active = false;
        if (failure != 0 || !captured || srgb == null || composition != srgb) {
            reset = true;
            FrameResult result = host.present(panel, revision, rm, target, srgb);
            composition = result == FrameResult.PRESENTED ? srgb : null;
            if (result == FrameResult.AWT) {
                failure = 2;
            }
            return result;
        }
        srgb.present(rm, original);
        VulkanNativeCompute.dispatch(rm.getRenderer(), colors, output, (commands, read, write) ->
                inputs.api.interpolate(commands, read[0].image, write[0].image, reset, frameId));
        pending = driver.RGISubmitGpuCompletion();
        prepared = false;
        captured = false;
        hudless.invalidate();
        if (!reset) {
            FrameResult first = host.present(panel, revision, rm, interpolated, null);
            if (first != FrameResult.PRESENTED) {
                return retry(first);
            }
            generated++;
            presented++;
            active = true;
        }
        FrameResult last = host.present(panel, revision, rm, original, null);
        if (last != FrameResult.PRESENTED) {
            return retry(last);
        }
        presented++;
        reset = false;
        return last;
    }

    private FrameResult retry(FrameResult result) {
        active = false;
        reset = true;
        composition = null;
        if (result == FrameResult.AWT) {
            failure = 5;
        }
        return result;
    }

    private void finishInterpolation() {
        if (pending != null) {
            RGIGpuCompletion.Status result = driver.RGIWaitGpuCompletion(pending, 50_000_000L);
            if (result == RGIGpuCompletion.Status.PENDING) {
                return;
            }
            driver.RGIRetireGpuCompletion(pending);
            pending = null;
            if (result != RGIGpuCompletion.Status.SUCCEEDED) {
                throw new IllegalStateException("FSR3 viewer interpolation failed");
            }
        }
    }

    private void release() {
        active = false;
        prepared = false;
        captured = false;
        reset = true;
        hudless.invalidate();
        if (inputs == null) {
            return;
        }
        Renderer renderer = manager.getRenderer();
        VulkanNativeCompute.adapter(renderer).resolveTexture(true, (device, resolve) -> {
            device.RGIWaitResourceCommands();
            finishInterpolation();
            // The panel's transfer submissions have separate fences from the scene.
            if (VK10.vkQueueWaitIdle(device.nativePresentationQueue()) != VK10.VK_SUCCESS) {
                throw new IllegalStateException("Could not drain Vulkan viewer transfers");
            }
        });
        inputs.close();
        inputs = null;
        for (FrameBuffer fb : new FrameBuffer[]{clean, original, interpolated}) {
            if (fb != null) {
                renderer.deleteFrameBuffer(fb);
                renderer.deleteImage(color(fb).getImage());
            }
        }
        clean = null;
        original = null;
        interpolated = null;
        colors = null;
        output = null;
        driver = null;
    }

    @Override
    public void close() {
        detach.run();
        scene.removeProcessor(this);
    }

    @Override
    public void initialize(RenderManager rm, ViewPort view) {
        manager = rm;
    }

    @Override
    public boolean isInitialized() {
        return manager != null;
    }

    @Override
    public void reshape(ViewPort view, int width, int height) {
        composition = null;
        release();
    }

    @Override
    public void cleanup() {
        composition = null;
        release();
        manager = null;
    }

    @Override
    public void preFrame(float seconds) {
    }

    @Override
    public void postQueue(RenderQueue queue) {
    }

    @Override
    public void setProfiler(AppProfiler profiler) {
    }
}
