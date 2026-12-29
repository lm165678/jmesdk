package com.jme3.gde.core.scene.lightmapper;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.environment.gi.ProbeLightmapControl;
import com.jme3.material.Material;
import com.jme3.scene.*;
import com.jme3.scene.shape.Quad;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Cancels the private worker from another thread during an actual bounce. */
public final class RadiosityCancellationSmoke {
    public static void main(String[] args) throws Exception {
        var assets = new DesktopAssetManager(true);
        var root = new Node("root");
        root.setMobility(Mobility.Static);
        for (int i = 0; i < 3; i++) {
            var quad = new Geometry("Receiver" + i, new Quad(2, 2));
            quad.setMaterial(new Material(assets, "Common/MatDefs/Light/PBRLighting.j3md"));
            quad.move(i * 3, 0, 0);
            root.attachChild(quad);
            quad.addControl(new ProbeLightmapControl("original.j3o", quad.getWorldTransform(), 100));
        }
        var combined = new BakeProgress(new String[]{"A", "B"});
        int a = combined.parse("Bounce 1/2 Geometry 2/2 100%").percent();
        int b = combined.parse("Bounce 1/2 Geometry 1/2 50%").percent();
        int c = combined.parse("Bounce 1/2 Geometry 1/2 100%").percent();
        if (a != 36 || b != 44 || c != 52 || combined.parse("Bounce 2/2 Geometry 1/2 0%").percent() != c) {
            throw new AssertionError("Incorrect progress for interleaved geometry");
        }
        for (int mode = 0; mode < 4; mode++) {
            var options = new BakeSettings(mode > 0, false, 256, 16, 3, 1, 128, .01f, .001f, 100,
                    true, true, true, true, true, 1, true, false, true, true, true, true, true, false, mode == 2, false, mode == 3);
            var scene = new BakeScene(root, options);
            Path cache = Files.createTempDirectory("check-cancel-");
            var pool = Executors.newSingleThreadExecutor();
            long elapsed;
            try (var worker = new LightmapperWorker(new File(args[0]))) {
                var started = new CountDownLatch(1);
                boolean dual = mode == 2;
                var task = pool.submit(() -> {
                    var ids = new HashSet<String>();
                    return worker.run(scene, cache, line -> {
                        if (line.startsWith("Bounce 1/3 Geometry ")) {
                            ids.add(line.split(" ")[3]);
                            if (ids.size() >= (dual ? 2 : 1)) {
                                started.countDown();
                            }
                        }
                    });
                });
                if (!started.await(30, TimeUnit.SECONDS)) {
                    worker.cancel();
                    throw new AssertionError("No progress");
                }
                List<ProcessHandle> children = ProcessHandle.current().children().toList();
                long start = System.nanoTime();
                worker.cancel();
                try {
                    task.get(10, TimeUnit.SECONDS);
                    throw new AssertionError("Missed cancellation");
                } catch (ExecutionException ex) {
                    if (!(ex.getCause() instanceof CancellationException)) {
                        throw ex;
                    }
                }
                elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                if (children.isEmpty() || children.stream().anyMatch(ProcessHandle::isAlive)) {
                    throw new AssertionError("Worker still running");
                }
            } finally {
                pool.shutdownNow();
            }
            scene.validate(root);
            try (var files = Files.list(cache)) {
                if (files.findAny().isPresent()) {
                    throw new AssertionError("Cancelled job published a cache entry");
                }
            }
            Files.delete(cache);
            System.out.println("CANCEL_PASS mode=" + mode + " exitMs=" + elapsed);
        }
    }
}
