package com.jme3.gde.assetbrowser;

import com.jme3.app.LegacyApplication;
import com.jme3.gde.core.scene.PreviewPanelsContext;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Lazy, private rendering context for serialized thumbnail jobs. Loading and pose
 * preparation stay on the thumbnail worker. This thread owns only GPU work.
 * 第一步：后台创建并 start，awaitReady 后再 enqueue 绘制任务。
 * 第二步：任务只使用私有资产，不共享编辑器中已上传的 GPU 对象。
 * 第三步：队列清空后等待下一批任务，保留设备，释放任务资源。close 唤醒线程并异步退出。
 */
final class ThumbnailRenderer extends LegacyApplication implements AutoCloseable {
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final Set<CompletableFuture<?>> pending = ConcurrentHashMap.newKeySet();
    private final Semaphore workAvailable = new Semaphore(0);
    private volatile boolean closed;
    private ThumbnailCapture capture;
    private AssetModelPreview preview;

    AssetModelPreview openModel(AssetModelPreview.Prepared model, int size) {
        if (capture != null) {
            throw new IllegalStateException("Model capture already active");
        }
        capture = new ThumbnailCapture(this);
        preview = new AssetModelPreview(capture.manager, model, size, 1.4f);
        return preview;
    }

    // Only called by the context thread. destroy() covers cancellation when
    // close() has already rejected the worker's queued cleanup.
    void closeModel() {
        try (ThumbnailCapture current = capture) {
            if (preview != null) {
                preview.close();
            }
        } finally {
            preview = null;
            capture = null;
        }
    }

    @Override
    public void destroy() {
        try {
            closeModel();
        } finally {
            super.destroy();
        }
    }

    ThumbnailRenderer() {
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(PreviewPanelsContext.previewRenderer());
        settings.setResolution(16, 16);
        settings.setFrameRate(60);
        settings.setAudioRenderer(null);
        settings.setUseInput(false);
        settings.setGammaCorrection(true);
        settings.setHdrDisplayOutput(false);
        settings.setShaderSrgbOutput(false);
        setSettings(settings);
        setPauseOnLostFocus(false);
    }

    void awaitReady() throws Exception {
        ready.get(60, TimeUnit.SECONDS);
    }

    <T> Future<T> submit(Callable<T> task) {
        CompletableFuture<T> result = new CompletableFuture<>();
        pending.add(result);
        result.whenComplete((value, failure) -> pending.remove(result));
        if (closed) {
            result.completeExceptionally(new IOException("Thumbnail renderer closed"));
        } else {
            enqueue(() -> {
                if (!result.isDone()) {
                    try {
                        result.complete(task.call());
                    } catch (Throwable failure) {
                        result.completeExceptionally(failure);
                    }
                }
                return null;
            });
            // Close may have raced with registration or enqueue.
            if (closed) {
                result.completeExceptionally(new IOException("Thumbnail renderer closed"));
            }
        }
        return result;
    }

    @Override
    public void initialize() {
        super.initialize();
        renderManager.setTimer(timer);
        renderManager.render(0f, false);
        ready.complete(null);
    }

    @Override
    public <T> Future<T> enqueue(Callable<T> task) {
        Future<T> result = super.enqueue(task);
        workAvailable.release();
        return result;
    }

    @Override
    public void update() {
        // Block before the backend can advance another frame. Enqueue publishes
        // the task before signaling, so coalescing signals cannot lose work.
        workAvailable.acquireUninterruptibly();
        workAvailable.drainPermits();
        if (closed) {
            return;
        }
        super.update();
        // Seed time uniforms and finish any pipelines used by manual capture
        // jobs. No application/default framebuffer viewport is rendered.
        if (capture != null) {
            capture.manager.render(timer.getTimePerFrame(), false);
        }
        // Submit pending retirements before the render thread goes idle.
        renderer.postFrame();
    }

    @Override
    public void handleError(String message, Throwable failure) {
        ready.completeExceptionally(new IOException(message, failure));
        close();
    }

    @Override
    public void close() {
        closed = true;
        ready.completeExceptionally(new IOException("Thumbnail renderer closed"));
        for (CompletableFuture<?> task : pending) {
            task.completeExceptionally(new IOException("Thumbnail renderer closed"));
        }
        try {
            if (getContext() != null) {
                stop(false);
            }
        } finally {
            workAvailable.release();
        }
    }

    void startOffscreen() {
        start(JmeContext.Type.OffscreenSurface);
    }
}
