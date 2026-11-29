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
import java.util.concurrent.TimeUnit;

/**
 * Lazy, private GL context for serialized thumbnail jobs. Loading and pose
 * preparation stay on the thumbnail worker. This thread owns only GPU work.
 * 第一步：后台创建并 start，awaitReady 后再 enqueue 绘制任务。
 * 第二步：任务只使用私有资产，不共享编辑器中已上传的 GPU 对象。
 * 第三步：关闭浏览器时 close 异步停止，不等待 EDT 或编辑器渲染线程。
 */
final class ThumbnailRenderer extends LegacyApplication implements AutoCloseable {
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final Set<CompletableFuture<?>> pending = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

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
    public void update() {
        super.update();
        // Seed time uniforms and finish any pipelines used by manual capture
        // jobs. No application/default framebuffer viewport is rendered.
        renderManager.render(timer.getTimePerFrame(), false);
        // LegacyApplication does not render an application scene. Reclaim
        // disposed thumbnail targets and GPU objects between queued jobs.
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
        if (getContext() != null) {
            stop(false);
        }
    }

    void startOffscreen() {
        start(JmeContext.Type.OffscreenSurface);
    }
}
