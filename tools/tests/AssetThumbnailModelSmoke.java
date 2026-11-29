package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import java.awt.BorderLayout;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.openide.filesystems.FileUtil;
import org.openide.modules.InstalledFileLocator;
import org.openide.util.lookup.*;

/** Native isolated AWT checks of real model thumbnails and inspector output. */
public final class AssetThumbnailModelSmoke {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(AssetThumbnailModelSmoke.class.getClassLoader(), new InstalledFileLocator() {
                public File locate(String path, String module, boolean localized) {
                    File file = new File(System.getProperty("asset.preview.cluster"), path);
                    return file.isFile() ? file : null;
                }
            }), Lookups.metaInfServices(AssetThumbnailModelSmoke.class.getClassLoader()));
        }
    }
    static int foreground(BufferedImage image) {
        int background = image.getRGB(0, 0);
        int result = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) != background) {
                    result++;
                }
            }
        }
        return result;
    }
    public static void main(String[] args) {
        try {
            run(args);
            System.exit(0);
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
    private static void run(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        Path assets = Path.of(args[0]).toRealPath();
        Path output = Path.of(args[1]).toAbsolutePath();
        Files.createDirectories(output);
        System.load(System.getProperty("asset.preview.cluster") + "/native-libs/windows/x86_64/bulletjme-x86_64.dll");
        FileUtil.refreshFor(assets.toFile());
        ProjectAssetManager manager = new ProjectAssetManager(FileUtil.toFileObject(assets.toFile()));
        SceneApplication app = SceneApplication.getApplication();
        JFrame[] frame = new JFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            frame[0] = new JFrame("Isolated thumbnail model test");
            frame[0].add(app.getMainPanel(), BorderLayout.CENTER);
            frame[0].setSize(400, 300);
            frame[0].setLocation(-10000, -10000);
            frame[0].setVisible(true);
        });
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            app.enqueue(() -> null).get(60, TimeUnit.SECONDS);
            Method generate = AssetThumbnails.class.getDeclaredMethod("generate", ProjectAssetManager.class,
                    org.openide.filesystems.FileObject.class, String.class);
            generate.setAccessible(true);
            try (AssetThumbnails thumbnails = new AssetThumbnails()) {
                for (String asset : new String[]{"Models/FuturisticRobot/Idle.j3o", "Models/Paladin/Paladin.j3o",
                        "Models/Chair/SheenChair.j3o", "Models/room/scene.j3o"}) {
                    var pulse = Executors.newSingleThreadScheduledExecutor();
                    var delays = new java.util.concurrent.ConcurrentLinkedQueue<Double>();
                    pulse.scheduleAtFixedRate(() -> {
                        long queued = System.nanoTime();
                        app.enqueue(() -> {
                            delays.add((System.nanoTime() - queued) * 1e-6);
                            return null;
                        });
                    }, 0, 10, TimeUnit.MILLISECONDS);
                    long start = System.nanoTime();
                    BufferedImage image = worker.submit(() -> (BufferedImage) generate.invoke(thumbnails,
                            manager, manager.getAssetFolder().getFileObject(asset), asset)).get(90, TimeUnit.SECONDS);
                    double totalMs = (System.nanoTime() - start) * 1e-6;
                    pulse.shutdownNow();
                    app.enqueue(() -> null).get(10, TimeUnit.SECONDS);
                    double mainMaxMs = delays.stream().mapToDouble(Double::doubleValue).max().orElse(0);
                    System.out.println("MAIN_QUEUE_MAX_MS asset=" + asset + " ms=" + mainMaxMs);
                    var rendererField = AssetThumbnails.class.getDeclaredField("renderer");
                    rendererField.setAccessible(true);
                    var privateRenderer = (ThumbnailRenderer) rendererField.get(thumbnails);
                    Thread privateThread = privateRenderer.enqueue(Thread::currentThread).get(10, TimeUnit.SECONDS);
                    Thread sceneThread = app.enqueue(Thread::currentThread).get(10, TimeUnit.SECONDS);
                    if (privateThread == sceneThread) {
                        throw new AssertionError("Thumbnail still uses scene render thread");
                    }
                    privateRenderer.enqueue(() -> {
                        Thread.sleep(500);
                        return null;
                    });
                    long heartbeat = System.nanoTime();
                    app.enqueue(() -> null).get(300, TimeUnit.MILLISECONDS);
                    System.out.println("BLOCKED_THUMB_MAIN_QUEUE_MS=" + (System.nanoTime() - heartbeat) * 1e-6);
                    String name = asset.replace('/', '_');
                    ImageIO.write(image, "png", output.resolve(name + "-thumbnail.png").toFile());
                    int count = foreground(image);
                    if (count < 100) {
                        throw new AssertionError("Blank thumbnail " + asset + " foreground=" + count);
                    }
                    manager.clearCache();
                    var prepared = worker.submit(() -> {
                        long before = System.nanoTime();
                        var model = AssetModelPreview.loadPrivate(manager, asset);
                        var result = AssetModelPreview.prepare(model);
                        System.out.println("WORKER_PREPARE asset=" + asset + " ms=" + (System.nanoTime() - before) * 1e-6);
                        return result;
                    }).get(60, TimeUnit.SECONDS);
                    BufferedImage reference = app.enqueue(() -> {
                        long before = System.nanoTime();
                        var previousCamera = app.getRenderManager().getCurrentCamera();
                        var previousBuffer = app.getRenderer().getCurrentFrameBuffer();
                        int views = app.getRenderManager().getPreViews().size();
                        var preview = new AssetModelPreview(app.getRenderManager(), prepared, 256, 1.4f);
                        try {
                            var result = preview.render(.6435011f, .08f, 5.3851647f, null, false);
                            if (previousCamera != app.getRenderManager().getCurrentCamera()
                                    || previousBuffer != app.getRenderer().getCurrentFrameBuffer()) {
                                throw new AssertionError("Render state leaked");
                            }
                            return result;
                        } finally {
                            preview.close();
                            if (views != app.getRenderManager().getPreViews().size()) {
                                throw new AssertionError("Preview viewport leaked");
                            }
                            System.out.println("WARM_GPU_JOB asset=" + asset + " ms=" + (System.nanoTime() - before) * 1e-6);
                        }
                    }).get(60, TimeUnit.SECONDS);
                    ImageIO.write(reference, "png", output.resolve(name + "-reference.png").toFile());
                    if (!java.util.Arrays.equals(image.getRGB(0, 0, 256, 256, null, 0, 256),
                            reference.getRGB(0, 0, 256, 256, null, 0, 256))) {
                        throw new AssertionError("Thumbnail differs from preview renderer " + asset);
                    }
                    System.out.println("MODEL_THUMB_PASS asset=" + asset + " foreground=" + count + " totalMs=" + totalMs);
                }
            }
            try (ThumbnailRenderer closing = new ThumbnailRenderer()) {
                closing.startOffscreen();
                closing.awaitReady();
                var started = new CountDownLatch(1);
                closing.submit(() -> {
                    started.countDown();
                    Thread.sleep(500);
                    return null;
                });
                if (!started.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("Close test did not start");
                }
                var queued = closing.submit(() -> { throw new AssertionError("Closed job executed"); });
                long beforeClose = System.nanoTime();
                SwingUtilities.invokeAndWait(closing::close);
                try {
                    queued.get(100, TimeUnit.MILLISECONDS);
                    throw new AssertionError("Pending job was not cancelled");
                } catch (ExecutionException expected) {
                    System.out.println("THUMB_CLOSE_MS=" + (System.nanoTime() - beforeClose) * 1e-6);
                }
            }
            String cachedAsset = "Models/FuturisticRobot/Idle.j3o";
            try (AssetThumbnails cachedThumbnails = new AssetThumbnails()) {
                var completion = new CompletableFuture<AssetThumbnails.Result>();
                SwingUtilities.invokeAndWait(() -> {
                    var ready = cachedThumbnails.request(manager,
                            manager.getAssetFolder().getFileObject(cachedAsset), cachedAsset, completion::complete);
                    if (ready != null) {
                        completion.complete(ready);
                    }
                });
                var ready = completion.get(90, TimeUnit.SECONDS);
                if (!ready.error().isEmpty() || foreground(ready.image()) < 100) {
                    throw new AssertionError("Cached request failed " + ready.error());
                }
                SwingUtilities.invokeAndWait(() -> {
                    long before = System.nanoTime();
                    var hit = cachedThumbnails.request(manager,
                            manager.getAssetFolder().getFileObject(cachedAsset), cachedAsset,
                            result -> { throw new AssertionError("Memory hit queued another render"); });
                    if (hit == null) {
                        throw new AssertionError("Memory cache missed");
                    }
                    System.out.println("THUMB_MEMORY_HIT_MS=" + (System.nanoTime() - before) * 1e-6);
                });
            }
            System.out.println("ASSET_THUMBNAIL_MODEL_PASS");
        } finally {
            worker.shutdownNow();
            app.stop(true);
            SwingUtilities.invokeAndWait(() -> frame[0].dispose());
        }
        System.exit(0);
    }
}
