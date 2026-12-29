package com.jme3.gde.core.scene;

import com.jme3.renderer.Renderer;
import com.jme3.renderer.rgi.RGIRenderer;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.util.NativeObject;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SDK compatibility bridge for the Vulkan adapter that retains disposed AWT
 * and post-process targets. One instance per open viewer device. Only observes
 * the import table on the renderer thread and retires explicitly disposed
 * resources through Renderer, leaving GPU completion to the backend.
 */
final class PreviewVulkanTargets {
    private final Renderer renderer;
    private final Map<?, ?> targets;
    private final ConcurrentLinkedQueue<FrameBuffer> frames = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Image> images = new ConcurrentLinkedQueue<>();
    // NativeObject holds weak subscriptions. Retain these only for this device.
    private final Consumer<NativeObject> frameDisposed = object -> frames.add((FrameBuffer) object);
    private final Consumer<NativeObject> imageDisposed = object -> images.add((Image) object);
    private int observedCount;

    private PreviewVulkanTargets(Renderer renderer, Map<?, ?> targets) {
        this.renderer = renderer;
        this.targets = targets;
    }

    static boolean usesLegacyAdapter(Renderer renderer) {
        return renderer instanceof RGIRenderer facade && facade.getRGI() != null
                && facade.getRGI().getClass().getName().equals("com.jme3.renderer.vulkan.VulkanLegacyAdapter");
    }

    static PreviewVulkanTargets open(Renderer renderer) {
        if (!usesLegacyAdapter(renderer)) {
            return null;
        }
        Object adapter = ((RGIRenderer) renderer).getRGI();
        // No public import enumeration in this engine revision. Remove this
        // lookup when the adapter handles NativeObject.dispose() directly.
        try {
            Field field = adapter.getClass().getDeclaredField("targets");
            if (!field.trySetAccessible()) {
                throw new IllegalAccessException("Vulkan import table is inaccessible");
            }
            if (field.get(adapter) instanceof Map<?, ?> map) {
                return new PreviewVulkanTargets(renderer, map);
            }
        } catch (ReflectiveOperationException | SecurityException failure) {
            Logger.getLogger(PreviewVulkanTargets.class.getName()).log(Level.WARNING,
                    "Cannot observe Vulkan preview target disposal", failure);
        }
        return null;
    }

    void observe() {
        releaseDisposed();
        // Steady frames only poll the queues and check the table size. The
        // adapter adds entries on import and removes them on explicit deletion.
        if (targets.size() == observedCount) {
            return;
        }
        for (Object key : targets.keySet()) {
            if (key instanceof FrameBuffer frame) {
                frame.addDisposeListener(frameDisposed);
                for (int i = 0; i < frame.getNumColorTargets(); i++) {
                    watch(frame.getColorTarget(i));
                }
                watch(frame.getDepthTarget());
            }
        }
        observedCount = targets.size();
    }

    private void watch(FrameBuffer.RenderBuffer buffer) {
        if (buffer != null && buffer.getTexture() != null && buffer.getTexture().getImage() != null) {
            buffer.getTexture().getImage().addDisposeListener(imageDisposed);
        }
    }

    void releaseDisposed() {
        for (FrameBuffer frame; (frame = frames.poll()) != null;) {
            if (targets.containsKey(frame)) {
                renderer.deleteFrameBuffer(frame);
                observedCount = -1;
            }
        }
        for (Image image; (image = images.poll()) != null;) {
            renderer.deleteImage(image);
        }
    }
}
