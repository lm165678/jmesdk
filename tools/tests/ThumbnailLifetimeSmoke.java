/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.renderer.rgi.RGIRenderer;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Isolated Vulkan regression. Pass an Assets directory and one or more relative
 * J3O/J3M paths. Force cache misses on a single live renderer. The reflective
 * adapter checks are test-only and must run on its render thread.
 */
public final class ThumbnailLifetimeSmoke {
    private static Map<String, Integer> counts(ThumbnailRenderer app) throws Exception {
        return app.submit(() -> {
            Object adapter = ((RGIRenderer) app.getRenderer()).getRGI();
            Map<String, Integer> result = new LinkedHashMap<>();
            for (String name : new String[]{"textures", "buffers", "shaderBuffers",
                    "targets", "programs", "vertexInputs"}) {
                Field field = adapter.getClass().getDeclaredField(name);
                field.setAccessible(true);
                result.put(name, ((Map<?, ?>) field.get(adapter)).size());
            }
            return result;
        }).get(60, TimeUnit.SECONDS);
    }

    private static long directMiB() {
        return ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class).stream()
                .filter(pool -> "direct".equals(pool.getName()))
                .mapToLong(BufferPoolMXBean::getMemoryUsed).sum() / (1024 * 1024);
    }

    private static void abortCapture(ThumbnailRenderer app, Map<String, Integer> empty) throws Exception {
        IllegalStateException abort = new IllegalStateException("Abort before readback");
        try {
            app.submit(() -> {
                try (ThumbnailCapture capture = new ThumbnailCapture(app)) {
                    FrameBuffer buffer = new FrameBuffer(32, 32, 1);
                    buffer.setColorBuffer(Image.Format.RGBA8);
                    capture.setFrameBuffer(buffer);
                    capture.clearBuffers(true, false, false);
                    throw abort;
                }
            }).get(30, TimeUnit.SECONDS);
            throw new AssertionError("Expected the test failure");
        } catch (ExecutionException expected) {
            if (expected.getCause() != abort || abort.getSuppressed().length != 0) {
                throw expected;
            }
        }
        if (!counts(app).equals(empty)) {
            throw new AssertionError("Failed capture left resources behind");
        }
    }

    public static void main(String[] args) {
        // The NetBeans file watcher keeps a standalone JVM alive after main.
        try {
            run(args);
            System.out.println("THUMBNAIL_LIFETIME_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException("Expected Assets directory and relative model or material paths");
        }
        System.setProperty("jme.sdk.previewRGI", "Vulkan");
        FileObject root = FileUtil.toFileObject(new File(args[0]).getCanonicalFile());
        ProjectAssetManager assets = new ProjectAssetManager(root);
        Method generate = AssetThumbnails.class.getDeclaredMethod("generateForRequest",
                ProjectAssetManager.class, FileObject.class, String.class);
        generate.setAccessible(true);
        Method renderer = AssetThumbnails.class.getDeclaredMethod("renderer");
        renderer.setAccessible(true);
        AssetThumbnails thumbnails = new AssetThumbnails();
        ThumbnailRenderer app;
        try (thumbnails) {
            app = (ThumbnailRenderer) renderer.invoke(thumbnails);
            Map<String, Integer> empty = counts(app);
            System.out.println("PID=" + ProcessHandle.current().pid() + " empty=" + empty);
            abortCapture(app, empty);
            for (int i = 1; i < args.length; i++) {
                String path = args[i];
                int[] reference = null;
                for (int iteration = 1; iteration <= 3; iteration++) {
                    BufferedImage image = (BufferedImage) generate.invoke(thumbnails,
                            assets, root.getFileObject(path), path);
                    int[] pixels = image.getRGB(0, 0, 256, 256, null, 0, 256);
                    if (Arrays.stream(pixels).allMatch(pixel -> pixel == pixels[0])
                            || reference != null && !Arrays.equals(reference, pixels)) {
                        throw new AssertionError("Blank or unstable thumbnail " + path);
                    }
                    reference = pixels;
                    Map<String, Integer> remaining = counts(app);
                    if (renderer.invoke(thumbnails) != app || !empty.equals(remaining)) {
                        throw new AssertionError("Renderer changed or retained resources " + remaining);
                    }
                    System.out.println(path + " iteration=" + iteration + " pixels="
                            + Arrays.hashCode(pixels) + " directMiB=" + directMiB() + " " + remaining);
                }
            }
        }
        app.stop(true);
    }
}
