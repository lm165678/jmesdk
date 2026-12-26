package com.jme3.gde.cinematics;

import com.jme3.app.SimpleApplication;
import com.jme3.anim.AnimComposer;
import com.jme3.cinematic.MovieAppState;
import com.jme3.foliage.FoliageInteractionState;
import com.jme3.foliage.FoliageInteractorControl;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.PreviewPanelsContext;
import com.jme3.system.*;
import com.jme3.texture.*;
import com.jme3.util.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.openide.filesystems.FileObject;

/**
 * One private context, fixed simulation time and bounded requests. Idle contexts
 * block instead of spinning another SDK render loop. Never shares uploaded assets
 * with SceneApplication. All scene operations occur on this context thread.
 * The SDK and games use the same MovieAppState evaluator. Preview owns the
 * scene copy and advances by frame. Game playback uses the application clock.
 * <pre>{@code
 * // 第一步：给角色节点添加 FoliageInteractorControl，草材质开启 FoliageInteraction，保存场景。
 * // 第二步：绑定已保存场景并播放。预览和导出自动管理交互场，跳帧时清空旧足迹。
 * // 第三步：游戏中在已有场景上播放，结束后自动恢复。游戏自行管理交互场。
 * MovieAppState movie = MovieAppState.load(assetManager, "Movies/Run.j3o", jungle, cam);
 * stateManager.attach(movie);
 * movie.play();
 * }</pre>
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
    private volatile Thread renderThread;

    private final FixedClock clock;

    private FrameBuffer output;

    private ByteBuffer pixels;

    private MovieAppState playback;
    private FoliageInteractionState foliage;
    private MoviePostProcessing post;
    private volatile java.util.Map<String, MoviePostProcessing.Value> catalog = java.util.Map.of();
    private volatile java.util.List<String> missing = java.util.List.of();

    java.util.Map<String, MoviePostProcessing.Value> filters() {
        return catalog;
    }

    java.util.List<String> missingFilters() {
        return missing;
    }

    private void releasePost() {
        if (post != null) {
            post.close();
            post = null;
        }
    }

    private int previousFrame = -1;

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
        renderThread = Thread.currentThread();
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
        releasePost();
        if (playback != null) {
            playback.stop();
            playback = null;
        }
        if (foliage != null) {
            stateManager.detach(foliage);
            foliage = null;
        }
        if (movieScene != null) {
            movieScene.removeFromParent();
        }
        movieScene = assetManager.loadModel(sequence.source);
        rootNode.attachChild(movieScene);
        // Untracked composers must stay still in the fixed-frame preview.
        movieScene.depthFirstTraversal(spatial -> {
            AnimComposer composer = spatial.getControl(AnimComposer.class);
            if (composer != null) {
                composer.setEnabled(false);
            }
            if (foliage == null && spatial.getControl(FoliageInteractorControl.class) != null) {
                foliage = new FoliageInteractionState(movieScene);
                stateManager.attach(foliage);
            }
        });
        playback = MovieAppState.fromSequence(sequence.encode(), movieScene, cam);
        previousFrame = -1;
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
            playback.seekFrame(request.frame, () -> closed.get() || request.result.isCancelled());
            if (foliage != null && previousFrame >= 0
                    && request.frame != previousFrame && request.frame != previousFrame + 1) {
                // A non-contiguous seek must not stamp a path across the skipped interval.
                foliage.setEnabled(false);
                foliage.setEnabled(true);
            }
            clock.frame = request.frame;
            boolean opening = post == null && sequence.tracks.stream().anyMatch(t ->
                    (t.kind == MovieSequence.Kind.CAMERA || MoviePath.CAMERA.equals(t.target))
                    && !t.keys.isEmpty() && request.frame >= t.keys.firstKey());
            var shot = opening ? cam.clone() : null;
            if (post != null) {
                if (request.frame != previousFrame && (request.frame != previousFrame + 1
                        || sequence.tracks.stream().anyMatch(t -> t.kind == MovieSequence.Kind.CAMERA
                        && t.keys.containsKey(request.frame) && "CUT".equals(t.keys.get(request.frame).text)))) {
                    resetHistory();
                }
                post.apply(request.frame);
            }
            super.update();
            if (post == null) {
                // WorldSettings installs its filter chain during the first prepareRender.
                post = new MoviePostProcessing(sequence, viewPort);
                catalog = post.values();
                missing = post.missing();
                if (!missing.isEmpty()) {
                    java.util.logging.Logger.getLogger(getClass().getName()).warning("Missing FPP bindings " + missing);
                }
                // A source scene's Start marker can replace the camera during initialization.
                if (shot != null) {
                    cam.copyFrom(shot);
                    resetHistory();
                }
                if (opening || sequence.tracks.stream().anyMatch(t -> t.kind == MovieSequence.Kind.FPP && !t.keys.isEmpty())) {
                    post.apply(request.frame);
                    super.update();
                }
            }
            previousFrame = request.frame;
            pixels.clear();
            // Match the attachment on Vulkan and GL. Convert bottom-up RGBA to top-down ARGB.
            renderer.readFrameBufferWithFormat(output, pixels, Image.Format.RGBA8);
            pixels.clear().order(ByteOrder.BIG_ENDIAN);
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            int[] argb = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            for (int y = height - 1; y >= 0; y--) {
                int row = y * width;
                for (int x = 0; x < width; x++) {
                    argb[row + x] = post.outputColor(Integer.rotateRight(pixels.getInt(), 8));
                }
            }
            request.result.complete(image);
        } catch (Throwable error) {
            request.result.completeExceptionally(error);
        }
    }

    private void resetHistory() {
        for (var processor : viewPort.getProcessors()) {
            if (processor instanceof com.jme3.post.FilterPostProcessor fpp) {
                for (var filter : fpp.getFilterList()) {
                    if (filter instanceof com.jme3.post.filters.TemporalAAFilter taa) {
                        taa.resetHistory();
                    }
                }
            }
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
            releasePost();
            if (playback != null) {
                playback.stop();
            }
            super.destroy();
        } finally {
            terminated.complete(null);
        }
    }

    void awaitClosed() throws Exception {
        terminated.get(30, TimeUnit.SECONDS);
        // SDL releases the video subsystem after the created flag is cleared.
        // Reopening an offscreen window during that teardown races the callbacks.
        Thread owner = renderThread;
        if (owner != null && owner != Thread.currentThread()) {
            owner.join(30000);
            if (owner.isAlive()) {
                throw new TimeoutException("Movie render thread did not exit");
            }
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (getContext().isCreated()) {
            if (System.nanoTime() >= deadline) {
                throw new TimeoutException("Movie rendering context did not close");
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
