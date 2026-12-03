package com.jme3.gde.cinematics;

import com.jme3.app.SimpleApplication;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.PreviewPanelsContext;
import com.jme3.system.*;
import com.jme3.texture.*;
import com.jme3.util.*;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.openide.filesystems.FileObject;

/**
 * One private context, fixed simulation time and bounded requests. Idle contexts
 * block instead of spinning another SDK render loop. Never shares uploaded assets
 * with SceneApplication. All scene operations occur on this context thread.
 */
final class MovieRenderSession extends SimpleApplication implements AutoCloseable {

    private record Request(int frame, boolean reset, CompletableFuture<BufferedImage> result) {
    }

    private final MovieSequence sequence;

    private final FileObject assets;

    private final int width;

    private final int height;

    private final ArrayBlockingQueue<Request> requests = new ArrayBlockingQueue<>(2);

    private final AtomicBoolean closed = new AtomicBoolean();

    private final CompletableFuture<Void> ready = new CompletableFuture<>();

    private final CompletableFuture<Void> terminated = new CompletableFuture<>();

    private final FixedClock clock;

    private FrameBuffer output;

    private ByteBuffer pixels;

    private MoviePlayback playback;

    private com.jme3.scene.Spatial movieScene;

    MovieRenderSession(MovieSequence sequence, FileObject assets, int width, int height) {
        super(new com.jme3.app.state.AppState[0]);
        this.sequence = sequence;
        this.assets = assets;
        if (width < 16 || height < 16 || width > 8192 || height > 8192 || (long) width * height > 33554432) {
            throw new IllegalArgumentException("Output must be 16..8192 pixels, at most 32 megapixels");
        }
        this.width = width;
        this.height = height;
        clock = new FixedClock(sequence.fps);
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(PreviewPanelsContext.previewRenderer());
        settings.setResolution(width, height);
        settings.setFrameRate(0);
        settings.setVSync(false);
        settings.setAudioRenderer(null);
        settings.setUseInput(false);
        settings.setGammaCorrection(true);
        settings.setHdrDisplayOutput(false);
        setSettings(settings);
        setShowSettings(false);
        setPauseOnLostFocus(false);
    }

    void open() throws Exception {
        setAssetManager(new ProjectAssetManager(assets));
        start(JmeContext.Type.OffscreenSurface);
        ready.get(60, TimeUnit.SECONDS);
    }

    CompletableFuture<BufferedImage> render(int frame, boolean reset) {
        CompletableFuture<BufferedImage> result = new CompletableFuture<>();
        if (closed.get() || !requests.offer(new Request(frame, reset, result))) {
            result.completeExceptionally(new IllegalStateException("Renderer closed or request queue full"));
        }
        return result;
    }

    @Override
    public void simpleInitApp() {
        try {
            setDisplayFps(false);
            setDisplayStatView(false);
            output = new FrameBuffer(width, height, 1);
            output.setDepthBuffer(Image.Format.Depth24);
            output.setColorBuffer(Image.Format.RGBA8);
            output.setSrgb(true);
            renderer.setMainFrameBufferOverride(output);
            viewPort.setOutputFrameBuffer(output);
            guiViewPort.setEnabled(false);
            pixels = BufferUtils.createByteBuffer(width * height * 4);
            timer = clock;
            renderManager.setTimer(clock);
            ready.complete(null);
        } catch (Throwable failure) {
            ready.completeExceptionally(failure);
            close();
        }
    }

    private void reload() {
        if (playback != null) {
            playback.close();
        }
        if (movieScene != null) {
            movieScene.removeFromParent();
        }
        movieScene = assetManager.loadModel(sequence.source);
        rootNode.attachChild(movieScene);
        playback = new MoviePlayback(sequence, movieScene, cam);
        clock.reset();
    }

    @Override
    public void update() {
        if (closed.get()) {
            return;
        }
        Request request;
        try {
            request = requests.poll(250, TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            close();
            return;
        }
        if (request == null) {
            return;
        }
        try {
            if (request.reset || playback == null) {
                reload();
            }
            playback.seek(request.frame, () -> closed.get() || request.result.isCancelled());
            clock.frame = request.frame;
            super.update();
            pixels.clear();
            renderer.readFrameBufferWithFormat(output, pixels, Image.Format.BGRA8);
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_4BYTE_ABGR);
            Screenshots.convertScreenShot(pixels, image);
            request.result.complete(image);
        } catch (Throwable error) {
            request.result.completeExceptionally(error);
        }
    }

    @Override
    public void handleError(String message, Throwable failure) {
        java.util.logging.Logger.getLogger(MovieRenderSession.class.getName()).log(java.util.logging.Level.SEVERE, message, failure);
        ready.completeExceptionally(new IllegalStateException(message, failure));
        Request request;
        while ((request = requests.poll()) != null) {
            request.result.completeExceptionally(failure);
        }
        close();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            Request request;
            while ((request = requests.poll()) != null) {
                request.result.completeExceptionally(new CancellationException("Renderer closed"));
            }
            if (getContext() != null) {
                stop(false);
            }
        }
    }

    @Override
    public void destroy() {
        try {
            if (playback != null) {
                playback.close();
            }
            super.destroy();
        } finally {
            terminated.complete(null);
        }
    }

    void awaitClosed() throws Exception {
        terminated.get(30, TimeUnit.SECONDS);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (getContext().isCreated()) {
            if (System.nanoTime() >= deadline) {
                throw new TimeoutException("Movie OpenGL context did not close");
            }
            Thread.sleep(10);
        }
    }

    private static final class FixedClock extends Timer {

        final int fps;

        int frame;

        FixedClock(int fps) {
            this.fps = fps;
        }

        @Override
        public long getTime() {
            return (long) frame * 1000000000L / fps;
        }

        @Override
        public long getResolution() {
            return 1000000000L;
        }

        @Override
        public float getFrameRate() {
            return fps;
        }

        @Override
        public float getTimePerFrame() {
            return 1f / fps;
        }

        @Override
        public void update() {
        }

        @Override
        public void reset() {
            frame = 0;
        }
    }
}
