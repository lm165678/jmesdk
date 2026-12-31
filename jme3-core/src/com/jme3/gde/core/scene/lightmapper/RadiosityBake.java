package com.jme3.gde.core.scene.lightmapper;

import com.jme3.environment.gi.*;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.gde.core.assets.LightmapUvGenerator;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.sceneexplorer.nodes.actions.impl.BakeGiProbeVolumeAction;
import com.jme3.renderer.queue.RenderQueue.ShadowMode;
import com.jme3.scene.*;
import com.jme3.texture.Texture2D;
import java.awt.EventQueue;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.logging.*;
import org.netbeans.api.progress.ProgressHandle;
import org.openide.filesystems.FileUtil;
import org.openide.modules.Places;
import org.openide.util.RequestProcessor;

/**
 * One SDK-only offline bake. Start and cancel on the EDT. A render-thread snapshot
 * isolates native work, then one validated commit installs all bindings. The
 * caller registers undo on the scene thread. Progress and completion run on the EDT.
 * Textured meshes missing UV0 use constant material values during transport.
 * The completion message reports their count. UV2 is still generated as needed.
 * <pre>{@code
 * // 第一步：选择当前可编辑场景。保存之前原有 J3O 不会改变。
 * var job = new RadiosityBake(request, BakeSettings.defaults());
 * // 第二步：提交一次烘焙，before 和 after 用来捕获撤销、重做所需的引用。
 * job.start(before, after, (percent, message) -> progress.setValue(percent), status::setText);
 * // 第三步：取消仅停止尚未提交的任务。使用 Ctrl+Z 恢复已提交的结果。
 * cancel.addActionListener(e -> job.cancel());
 * }</pre>
 */
public final class RadiosityBake {
    private static final Logger LOG = Logger.getLogger(RadiosityBake.class.getName());
    private static final String HOLDER = "jme.sdk.radiosity.direct";
    private BakeProgress transport;
    private final SceneRequest request;
    private final BakeSettings settings;
    private final SceneApplication app = SceneApplication.getApplication();
    private final List<BakedDirectionalShadow> shadows = new ArrayList<>();
    private final List<ProbeLightmapControl> controls = new ArrayList<>();
    private final String revision = "GI/Lightmaps/Radiosity/" + UUID.randomUUID();
    private volatile LightmapperWorker worker;
    private volatile boolean cancelled;
    private volatile boolean committed;
    private boolean committing;
    private ProgressHandle progress;
    private BiConsumer<Integer, String> updates;
    private int lastPercent;
    private long lastNotification;
    private int directCount;
    private int missingUvCount;

    public RadiosityBake(SceneRequest request, BakeSettings settings) {
        this.request = Objects.requireNonNull(request);
        this.settings = Objects.requireNonNull(settings);
    }

    /** The unbaked metadata node is needed only for JME's optional direct shadow bands. */
    public static GiProbeVolume directMetadata(Spatial root) {
        if (root instanceof Node parent) {
            for (Spatial child : parent.getChildren()) {
                if (child instanceof GiProbeVolume volume && Boolean.TRUE.equals(child.getUserData(HOLDER))) {
                    return volume;
                }
            }
        }
        return null;
    }

    /** Returns false if another bake owns the editor queue. This object is single-use. */
    public boolean start(Runnable before, Consumer<List<Geometry>> after,
            BiConsumer<Integer, String> updates, Consumer<String> finished) {
        if (!EventQueue.isDispatchThread() || progress != null) {
            throw new IllegalStateException("Start a new bake on the EDT.");
        }
        if (!BakeGiProbeVolumeAction.beginOfflineBake()) {
            return false;
        }
        this.updates = updates;
        progress = ProgressHandle.createHandle("Radiosity Lightmaps", this::cancel);
        progress.start(100);
        RequestProcessor.getDefault().post(() -> {
            String status;
            try {
                bake(before, after);
                status = "Baked " + controls.size() + " Lightmaps, " + directCount
                        + " direct atlases."
                        + (missingUvCount == 0 ? "" : " Missing UV0 on " + missingUvCount
                                + " meshes, used material constants.")
                        + " Ctrl+Z to undo, Ctrl+S to save.";
            } catch (Exception | LinkageError failure) {
                Throwable cause = failure instanceof ExecutionException ? failure.getCause() : failure;
                if (cancelled || cause instanceof CancellationException) {
                    status = "Radiosity bake cancelled. Original Lightmaps kept.";
                } else {
                    LOG.log(Level.WARNING, "Radiosity bake failed", cause);
                    status = "Lightmapper failed. " + cause;
                }
            } finally {
                progress.finish();
                EventQueue.invokeLater(BakeGiProbeVolumeAction::endOfflineBake);
            }
            String result = status;
            EventQueue.invokeLater(() -> finished.accept(result));
        });
        return true;
    }

    /** Stop the private native process, if active. Publication is atomic with respect to cancellation. */
    public synchronized boolean cancel() {
        if (committing || committed) {
            return false;
        }
        cancelled = true;
        LightmapperWorker live = worker;
        if (live != null) {
            live.cancel();
        }
        return true;
    }

    private void check() {
        if (cancelled || app.getCurrentSceneRequest() != request) {
            throw new CancellationException();
        }
    }

    private void report(int percent, String message) {
        check();
        long now = System.nanoTime();
        if (lastPercent == percent && now - lastNotification < 80_000_000L) {
            return;
        }
        lastPercent = percent;
        lastNotification = now;
        progress.progress(message, percent);
        EventQueue.invokeLater(() -> updates.accept(percent, message));
    }

    private void nativeProgress(String message) {
        var update = transport.parse(message);
        report(Math.max(lastPercent, update.percent()), update.message());
    }

    private void bake(Runnable before, Consumer<List<Geometry>> after) throws Exception {
        report(1, "Capturing static receivers");
        BakeScene scene = app.enqueue(() -> {
            check();
            if (request.getJmeNode().isReadOnly()) {
                throw new IOException("Read-only scene.");
            }
            return new BakeScene(request.getRootNode(), settings);
        }).get();
        missingUvCount = scene.missingMaterialUvs.size();
        if (missingUvCount > 0) {
            LOG.log(Level.WARNING, "Radiosity will use material constants for {0} meshes without UV0. "
                    + "First receivers (bake order) {1}", new Object[] {missingUvCount,
                        scene.missingMaterialUvs.subList(0, Math.min(missingUvCount, 10))});
        }
        transport = new BakeProgress(scene.receivers.stream().map(r -> r.stamp.target().getName()).toArray(String[]::new));
        int patch = 0;
        for (var receiver : scene.receivers) {
            if (receiver.layered) {
                report(2, "Terrain material " + ++patch + " / " + receiver.stamp.target().getName());
                var surface = app.enqueue(() -> {
                    check();
                    return TerrainSurface.capture(app.getRenderManager(), receiver, settings.resolution());
                }).get();
                scene.addSurface(receiver, surface);
            }
        }
        var assets = request.getManager().getAssetFolder();
        File project = FileUtil.toFile(assets);
        if (project == null) {
            throw new IOException("Lightmaps require a writable local asset folder.");
        }
        String sceneId = request.getDataObject().getPrimaryFile().getPath();
        Path cache = Places.getCacheSubdirectory("radiosity/" + UUID.nameUUIDFromBytes(
                sceneId.getBytes(java.nio.charset.StandardCharsets.UTF_8))).toPath();
        Path destination = project.toPath().resolve(revision);
        Path staging = null;
        boolean published = false;
        try {
            try (var process = new LightmapperWorker(LightmapperWorker.bundles())) {
                worker = process;
                check();
                Path raw = process.run(scene, cache, this::nativeProgress);
                if (settings.direct()) {
                    captureShadows(scene);
                }
                FileUtil.createFolder(assets, "GI/Lightmaps/Radiosity");
                staging = createStaging(project.toPath(), destination.getParent());
                write(scene, raw, staging);
            } finally {
                worker = null;
            }
            check();
            Files.move(staging, destination);
            published = true;
            FileUtil.refreshFor(destination.toFile());
            report(99, "Validating scene and publishing Lightmaps");
            app.enqueue(() -> {
                check();
                scene.validate(request.getRootNode());
                synchronized (this) {
                    check();
                    committing = true;
                }
                apply(scene, before, after);
                committed = true;
                return null;
            }).get();
        } finally {
            if (!committed && staging != null) {
                Path incomplete = published ? destination : staging;
                try (var files = Files.newDirectoryStream(incomplete)) {
                    for (Path file : files) {
                        if (file.getFileName().toString().matches("[0-9]+(-direction)?\\.j3o")) {
                            Files.deleteIfExists(file);
                        }
                    }
                }
                Files.deleteIfExists(incomplete);
            }
        }
    }

    // Keep the per-texture writes outside the recursively watched assets tree.
    // Publish a complete directory on the same file store. Linked assets and
    // read-only parents still work with the original in-tree staging path.
    static Path createStaging(Path assets, Path output) throws IOException {
        Path parent = assets.toAbsolutePath().getParent();
        if (parent != null && Files.isWritable(parent)) {
            try {
                if (Files.getFileStore(parent).equals(Files.getFileStore(output))) {
                    return Files.createTempDirectory(parent, ".jme-radiosity-");
                }
            } catch (IOException unavailable) {
                LOG.log(Level.FINE, "Staging beside the project's assets is unavailable", unavailable);
            }
        }
        return Files.createTempDirectory(output, ".pending-");
    }

    private void captureShadows(BakeScene scene) throws Exception {
        if (!(request.getRootNode() instanceof Node)) {
            throw new IOException("Direct shadow metadata requires a scene Node.");
        }
        for (var light : scene.directLights()) {
            if (shadows.size() >= BakedDirectionalShadow.MAX_LIGHTS) {
                break;
            }
            shadows.add(app.enqueue(() -> {
                check();
                return BakedDirectionalShadow.capture(app.getRenderManager(), request.getRootNode(), light, 1024);
            }).get());
        }
    }

    private ProbeLightmapAsset pack(BakeScene.Receiver r, Texture2D energy) {
        check();
        var g = r.stamp.target();
        var applied = new ArrayList<BakedDirectionalShadow>();
        if ((g.getShadowMode() == ShadowMode.Receive || g.getShadowMode() == ShadowMode.CastAndReceive)
                && g.getMaterial().getMaterialDef().getMaterialParam("GiBakedDirect") != null) {
            for (var light : g.getWorldLightList()) {
                for (var shadow : shadows) {
                    if (shadow.getLight() == light) {
                        applied.add(shadow);
                    }
                }
            }
        }
        if (applied.isEmpty()) {
            return new ProbeLightmapAsset(energy, false);
        }
        var proxy = new Geometry("Radiosity direct receiver", r.mesh);
        proxy.setLocalTransform(r.stamp.transform());
        proxy.setIgnoreTransform(g.isIgnoreTransform());
        proxy.setMaterial(g.getMaterial());
        for (var override : g.getWorldMatParamOverrides()) {
            proxy.addMatParamOverride(override);
        }
        proxy.updateGeometricState();
        List<Texture2D> bands = new ArrayList<>();
        try {
            for (var shadow : applied) {
                bands.add(ProbeLightmapBaker.bakeDirect(app.getRenderManager(), request.getManager(), proxy,
                        shadow, r.size, r.size, 0, 3));
            }
            return ProbeLightmapAsset.withDirect(energy, false, bands, applied);
        } finally {
            for (Texture2D band : bands) {
                band.getImage().dispose();
            }
        }
    }

    private void write(BakeScene scene, Path raw, Path staging) throws Exception {
        int count = scene.receivers.size();
        try (var input = new BufferedInputStream(Files.newInputStream(raw))) {
            for (int i = 0; i < count; i++) {
                var r = scene.receivers.get(i);
                report(85 + 13 * i / count, "Post-processing Geometry " + (i + 1) + "/" + count);
                BakedMaps maps = BakedMaps.read(input, r.mesh, r.size, settings);
                if (scene.instances.contains(r.stamp.target())) {
                    // A whole atlas is published at commit. Per-object direct shadow
                    // metadata stays on ordinary receivers, never on generated batches.
                    scene.instances.stage(r.stamp.target(), r.remapped ? r.mesh : r.stamp.source(),
                            new ProbeLightmapAsset(maps.energy(), false), maps.direction());
                    controls.add(null);
                    continue;
                }
                ProbeLightmapAsset asset = shadows.isEmpty() ? new ProbeLightmapAsset(maps.energy(), false)
                        : app.enqueue(() -> pack(r, maps.energy())).get();
                if (asset.getDirectTexture() != null) {
                    directCount++;
                }
                String name = i + ".j3o";
                String direction = null;
                new BinaryExporter().save(asset, staging.resolve(name).toFile());
                if (maps.direction() != null
                        && r.material.getMaterialDef().getMaterialParam("GiDirectionalLightmap") != null) {
                    direction = i + "-direction.j3o";
                    new BinaryExporter().save(LightmapImage.forStorage(maps.direction()),
                            staging.resolve(direction).toFile());
                    direction = revision + "/" + direction;
                }
                controls.add(new ProbeLightmapControl(revision + "/" + name, r.stamp.transform(), 100, direction));
            }
        }
        if (settings.direct() && directCount == 0) {
            throw new IOException("No direct receivers. Set Shadow Mode to Receive or CastAndReceive.");
        }
    }

    private void apply(BakeScene scene, Runnable before, Consumer<List<Geometry>> after) {
        install(request.getRootNode(), scene, shadows, controls, before, after);
    }

    static void install(Spatial root, BakeScene scene, List<BakedDirectionalShadow> shadows,
            List<ProbeLightmapControl> controls, Runnable before, Consumer<List<Geometry>> after) {
        var previous = directMetadata(root);
        GiProbeVolume metadata = null;
        if (!shadows.isEmpty()) {
            // ShadowManager enumerates GiProbeVolume metadata. No probe grid is baked or sampled.
            metadata = new GiProbeVolume();
            metadata.setName("Radiosity directional shadows");
            metadata.setUserData(HOLDER, true);
            metadata.setBakedDirectionalShadows(shadows.toArray(BakedDirectionalShadow[]::new));
        }
        before.run();
        var originals = new IdentityHashMap<Geometry, Mesh>();
        var receivers = new ArrayList<Geometry>();
        try {
            scene.instances.publish(root);
            int index = -1;
            for (var r : scene.receivers) {
                index++;
                Geometry g = r.stamp.target();
                if (scene.instances.contains(g)) {
                    continue;
                }
                receivers.add(g);
                g.removeControl(ProbeLightmapControl.class);
                if (r.remapped) {
                    originals.put(g, g.getMesh());
                    g.setMesh(r.displayMesh());
                }
                g.setUserData(LightmapUvGenerator.RESOLUTION_KEY, r.size);
                g.addControl(controls.get(index));
            }
            for (var shadow : shadows) {
                shadow.acceptUvRemaps(originals);
            }
            if (previous != null) {
                previous.removeFromParent();
            }
            if (metadata != null) {
                ((Node) root).attachChild(metadata);
            }
            after.accept(receivers);
        } catch (RuntimeException failure) {
            if (metadata != null) {
                metadata.removeFromParent();
            }
            if (previous != null) {
                ((Node) root).attachChild(previous);
            }
            scene.instances.rollback();
            int restored = 0;
            for (var r : scene.receivers) {
                Geometry g = r.stamp.target();
                if (scene.instances.contains(g)) {
                    continue;
                }
                if (restored++ >= receivers.size()) {
                    break;
                }
                g.removeControl(ProbeLightmapControl.class);
                g.setMesh(r.stamp.source());
                g.setUserData(LightmapUvGenerator.RESOLUTION_KEY, r.resolutionBefore);
                if (r.stamp.binding() != null) {
                    g.addControl(r.stamp.binding());
                }
            }
            throw failure;
        }
    }
}
