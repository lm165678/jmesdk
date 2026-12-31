package com.jme3.gde.core.scene;

import com.jme3.asset.AssetManager;
import com.jme3.environment.gi.*;
import com.jme3.material.Material;
import com.jme3.math.Vector3f;
import com.jme3.post.WorldSettings;
import com.jme3.renderer.Limits;
import com.jme3.renderer.Renderer;
import com.jme3.scene.*;
import com.jme3.texture.Image;
import com.jme3.texture.Texture2D;
import com.jme3.util.NativeObject;
import java.util.function.Consumer;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.*;

/** Camera-driven editor preview using the engine page streamer. Embedded J3O
 * data is borrowed, never disposed or serialized with temporary bindings.
 * CPU source data already embedded in a scene remains resident; paging bounds
 * GPU preview residency, not the memory of the opened scene. Keep atlas bindings
 * across frames and restore originals before scene tasks and VT discovery.
 */
final class GiPreview implements AutoCloseable {
    private Spatial scene;
    private boolean dirty;
    private boolean bindingsDirty;
    private volatile boolean hasBindings;
    private Spatial previewRoot;
    private boolean instancePreview = true;
    private boolean previewDirty = true;
    private final SceneChangeListener instanceChanges = (spatial, change) -> {
        if (change == SceneChangeListener.Change.ATTACHED || change == SceneChangeListener.Change.DETACHING) {
            previewDirty = true;
        }
    };

    private void previewInstances(Spatial root, boolean enabled) {
        if (root == previewRoot && enabled == instancePreview && !previewDirty) {
            return;
        }
        if (previewRoot != root) {
            if (previewRoot != null) {
                previewRoot.removeSceneChangeListener(instanceChanges);
                if (!instancePreview) {
                    applyInstances(previewRoot, true);
                }
            }
            if (root != null) {
                root.addSceneChangeListener(instanceChanges);
            }
        }
        if (root != null) {
            applyInstances(root, enabled);
        }
        previewRoot = root;
        instancePreview = enabled;
        previewDirty = false;
    }

    private static void applyInstances(Spatial root, boolean enabled) {
        List<Node> owners = new ArrayList<>();
        root.depthFirstTraversal(spatial -> {
            if (spatial instanceof Node node && com.jme3.scene.instancing.InstanceLightmaps.get(node) != null) {
                owners.add(node);
            }
        });
        for (Node owner : owners) {
            com.jme3.scene.instancing.InstanceLightmaps.setEnabled(owner, enabled);
        }
    }

    private final List<GiProbeVolume> volumes = new ArrayList<>();
    private final Set<Material> receivers = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Material> bound = Collections.newSetFromMap(new IdentityHashMap<>());
    private final SceneChangeListener changes = (spatial, change) -> {
        switch (change) {
            case ATTACHED, DETACHING, RENDERING -> dirty = true;
            default -> { }
        }
    };
    private final Set<ProbeLightmapControl> lightmaps =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private record Source(String id, GiProbeData data, String asset,
            GiProbeStreamingData bricks, Vector3f offset) { }
    private final Map<GiProbeVolume, Source> sources = new IdentityHashMap<>();
    private GiProbeStreamer stream;
    private WorldSettings.GiStreaming.Mode residencyMode;
    private ExecutorService io;
    private long nextId;
    private int atlasMiB;
    private boolean spatialBricks;
    private boolean directionalLightmapsActive;
    // The Vulkan importer retains sampled images until Renderer.deleteImage.
    // Only observe private streamed textures. Never release shared scene materials.
    private Renderer lightmapRenderer;
    private final Queue<Image> retired = new ConcurrentLinkedQueue<>();
    private final Consumer<NativeObject> onDiscard = image -> retired.add((Image) image);
    private volatile String status = "";

    GiProbeData getProbeData(GiProbeVolume volume) {
        GiProbeData embedded = volume.getData();
        if (embedded != null) {
            return embedded;
        }
        GiProbeStreamingData bricks = volume.getStreamingData();
        if (bricks != null) {
            return bricks.getCoarseData();
        }
        Source source = sources.get(volume);
        if (stream == null || source == null || !Objects.equals(source.asset(), volume.getStreamAsset())) {
            return null;
        }
        return stream.getResidentData(source.id());
    }

    List<GiProbeStreamer.ResidentBrick> getProbeBricks(GiProbeVolume volume) {
        Source source = sources.get(volume);
        if (stream == null || source == null || source.bricks() != volume.getStreamingData()
                || !source.offset().equals(volume.getWorldTranslation())) {
            return List.of();
        }
        return stream.getResidentFineBricks(source.id());
    }

    String getStatus() {
        return status;
    }

    void render(SceneApplication app, SceneRequest request, Spatial root, WorldSettings previewWorld, Runnable draw) {
        WorldSettings.applyLightmapIndirect(app.getViewPort(), previewWorld);
        app.getViewPort().setTerrainDetailSettings(previewWorld == null ? null
                : Boolean.valueOf(previewWorld.isEnabled() && previewWorld.isTerrainDetailPreservationEnabled()),
                previewWorld == null ? 1f : previewWorld.getTerrainDetailTileScale(),
                previewWorld == null ? 0f : previewWorld.getTerrainDetailRoughnessFloor());
        app.getViewPort().setHalfResolutionProbeGi(previewWorld != null && previewWorld.isHalfResolutionProbeGi());
        app.getViewPort().setProbeGiFullFallback(previewWorld == null || previewWorld.isProbeGiFullFallback());
        app.getViewPort().setGiSpecularOcclusionEnabled(previewWorld != null && previewWorld.isEnabled()
                && previewWorld.isGiSpecularOcclusionEnabled());
        app.getViewPort().setGiSpecularOcclusionRoughnessRange(
                previewWorld == null ? WorldSettings.DEFAULT_GI_SPECULAR_OCCLUSION_ROUGHNESS_START
                        : previewWorld.getGiSpecularOcclusionRoughnessStart(),
                previewWorld == null ? WorldSettings.DEFAULT_GI_SPECULAR_OCCLUSION_ROUGHNESS_END
                        : previewWorld.getGiSpecularOcclusionRoughnessEnd());
        previewInstances(root, app.isGiPreviewEnabled());
        if (root == null || !app.isGiPreviewEnabled()) {
            if (scene != null) {
                closeStreamedPreview();
            }
            status = "GI preview disabled";
            draw.run();
            return;
        }
        try {
            update(root, previewWorld, request.getManager(), app.getRenderer(), app.getCamera().getLocation());
        } catch (RuntimeException error) {
            closeStream();
            String message = "GI preview failed: " + error.getMessage();
            if (!message.equals(status)) {
                Logger.getLogger(GiPreview.class.getName()).log(Level.WARNING, message, error);
            }
            status = message;
        }
        try {
            draw.run();
        } catch (RuntimeException | Error failure) {
            beforeSceneTask();
            throw failure;
        }
    }

    private void indexScene(Spatial root) {
        if (root != scene) {
            closeStreamedPreview();
            scene = root;
            scene.addSceneChangeListener(changes);
            dirty = true;
        }
        if (!dirty) {
            return;
        }
        volumes.clear();
        receivers.clear();
        Set<ProbeLightmapControl> current = Collections.newSetFromMap(new IdentityHashMap<>());
        root.depthFirstTraversal(spatial -> {
            if (spatial instanceof GiProbeVolume volume) {
                volumes.add(volume);
            }
            var lightmap = spatial.getControl(ProbeLightmapControl.class);
            if (lightmap != null) {
                current.add(lightmap);
            }
        });
        if (!volumes.isEmpty()) {
            root.depthFirstTraversal(spatial -> {
                if (spatial instanceof Geometry geometry && geometry.getMobility() != Mobility.Static
                        && geometry.getMaterial() != null) {
                    receivers.add(geometry.getMaterial());
                }
            });
            receivers.removeIf(material -> !supportsGi(material));
        }
        dirty = false;
        bindingsDirty = true;
        for (var old : lightmaps) {
            if (!current.contains(old)) {
                old.clearResidency();
            }
        }
        lightmaps.clear();
        lightmaps.addAll(current);
    }

    private void watch(Texture2D texture) {
        if (texture != null) {
            texture.getImage().addDisposeListener(onDiscard);
        }
    }

    // The observer can run while controls are being detached. Only release
    // imports here on the render thread. The adapter defers in-flight GPU work.
    private void releaseDiscarded() {
        for (Image image; (image = retired.poll()) != null;) {
            lightmapRenderer.deleteImage(image);
        }
    }

    // Render thread. Residency can change without a scene graph notification.
    void update(Spatial root, WorldSettings previewWorld, AssetManager assets, Renderer renderer, Vector3f camera) {
        indexScene(root);
        if (!lightmaps.isEmpty()) {
            boolean mip = previewWorld != null && previewWorld.isLightmapMipEnabled()
                    && ProbeLightmapControl.supportsMipSampling(renderer);
            boolean directional = previewWorld != null && previewWorld.isDirectionalLightmapEnabled();
            boolean observe = PreviewVulkanTargets.usesLegacyAdapter(renderer);
            if (observe) {
                lightmapRenderer = renderer;
            }
            for (var lightmap : lightmaps) {
                Geometry target = observe && lightmap.getSpatial() instanceof Geometry g ? g : null;
                boolean needBase = target != null && target.getResidentProbeLightmap() == null;
                boolean needDirection = target != null && directional && target.getResidentDirectionalLightmap() == null;
                lightmap.updateResidency(assets, camera, true, mip);
                if (directional || directionalLightmapsActive) {
                    lightmap.updateDirectionalResidency(assets, directional);
                }
                if (needBase) {
                    watch(target.getResidentProbeLightmap());
                    watch(lightmap.getDirectTexture());
                }
                if (needDirection) {
                    watch(target.getResidentDirectionalLightmap());
                }
            }
            directionalLightmapsActive = directional;
        }
        releaseDiscarded();

        boolean hasBricks = false;
        boolean hasData = false;
        for (var volume : volumes) {
            if (GiStreamingAssets.isWritingBricks(volume)) {
                hasData |= sources.containsKey(volume);
            } else if (volume.getStreamingData() != null) {
                hasBricks = true;
                hasData = true;
            } else {
                hasData |= volume.getData() != null || volume.getStreamAsset() != null;
            }
        }
        if (!hasData) {
            if (stream != null) {
                closeStream();
            }
            status = lightmaps.isEmpty() ? "GI: no baked data" : "GI: lightmaps only";
            return;
        }
        WorldSettings.GiStreaming settings = previewWorld == null
                ? WorldSettings.GiStreaming.DEFAULTS : previewWorld.getGiStreaming();
        int limit = settings.getAtlasMiB();
        if (stream == null || residencyMode != settings.getMode() || atlasMiB != limit || (hasBricks && !spatialBricks)) {
            boolean useBricks = spatialBricks || hasBricks;
            closeStream();
            io = Executors.newFixedThreadPool(2, runnable -> {
                Thread thread = new Thread(runnable, "SDK GI streaming IO");
                thread.setDaemon(true);
                return thread;
            });
            long gpu = (long) limit << 20;
            stream = new GiProbeStreamer(io, Math.max(256L << 20, gpu * 4),
                    renderer.getLimits().get(Limits.TextureSize), 200, renderer,
                    useBricks || limit != 64 ? gpu : 0);
            atlasMiB = limit;
            spatialBricks = useBricks;
            stream.setUploadBudget(1L << 20, 2_000_000);
            residencyMode = settings.getMode();
            stream.setUnloadMultiplier(1.3);
        }
        stream.setPolicy(settings);
        stream.setSingleProbeVisibility(previewWorld == null
                ? WorldSettings.DEFAULT_SINGLE_PROBE_VISIBILITY : previewWorld.isSingleProbeVisibility());
        stream.setOctahedralProbeIrradiance(previewWorld == null
                ? WorldSettings.DEFAULT_OCTAHEDRAL_PROBE_IRRADIANCE : previewWorld.isOctahedralProbeIrradiance());
        Set<GiProbeVolume> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (GiProbeVolume volume : volumes) {
            Source old = sources.get(volume);
            if (GiStreamingAssets.isWritingBricks(volume)) {
                if (old != null) {
                    seen.add(volume);
                }
                continue;
            }
            GiProbeData data = volume.getData();
            String external = volume.getStreamAsset();
            GiProbeStreamingData bricks = volume.getStreamingData();
            if (data == null && external == null && bricks == null) {
                continue;
            }
            seen.add(volume);
            Vector3f offset = volume.getWorldTranslation();
            if (old == null || old.data() != data || old.bricks() != bricks
                    || !Objects.equals(old.asset(), external) || !old.offset().equals(offset)) {
                if (old != null) {
                    stream.unregister(old.id());
                }
                String id = "volume-" + nextId++;
                stream.registerVolume(id, volume, assets);
                sources.put(volume, new Source(id, data, external, bricks, offset.clone()));
            }
            String id = sources.get(volume).id();
            stream.setAppearance(id, volume.getIntensity(), volume.getFadeDistance(),
                    volume.isStabilizedBlending(), volume.isSmoothBlending(), volume.isWideProbeSampling(),
                    volume.isCurvedReceiverCorrection());
            stream.setEnvironmentSpecularIntensity(id, volume.getEnvironmentSpecularIntensity());
        }
        Iterator<Map.Entry<GiProbeVolume, Source>> iterator = sources.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<GiProbeVolume, Source> entry = iterator.next();
            if (!seen.contains(entry.getKey())) {
                stream.unregister(entry.getValue().id());
                iterator.remove();
            }
        }
        stream.update(camera, 0, 0, 0);
        int published = stream.getPublishedCount();
        if (published == 0) {
            beforeSceneTask();
        } else if (bindingsDirty) {
            bound.removeIf(material -> {
                if (receivers.contains(material)) {
                    return false;
                }
                stream.removeMaterial(material);
                return true;
            });
            hasBindings = !receivers.isEmpty();
            for (Material material : receivers) {
                if (bound.add(material)) {
                    stream.addMaterial(material);
                }
            }
            bindingsDirty = false;
        }
        String selection = residencyMode == WorldSettings.GiStreaming.Mode.Streaming
                ? stream.getRequestedFineProbeCount() + " requested fine probes, " : "";
        status = "GI " + residencyMode + " " + published + " pages ready, "
                + selection
                + stream.getPendingCount() + " loads, "
                + stream.getAtlasBytes() / (1024 * 1024) + " MiB page pool";
        if (!stream.getPageAdmissionFailures().isEmpty()) {
            status += "; page capacity/width exceeded: " + stream.getPageAdmissionFailures();
        }
        if (!stream.getFailures().isEmpty()) {
            status += "; load failed: " + stream.getFailures().keySet();
            if (residencyMode == WorldSettings.GiStreaming.Mode.FullResolution) {
                status += " (using coarse data where available)";
            }
        }
    }

    boolean hasBindings() {
        return hasBindings;
    }

    void restoreMaterial(Material material) {
        if (bound.remove(material)) {
            stream.removeMaterial(material);
            bindingsDirty = true;
            hasBindings = !bound.isEmpty();
        }
    }

    void beforeSceneTask() {
        if (bound.isEmpty()) {
            return;
        }
        for (Material material : bound) {
            stream.removeMaterial(material);
        }
        bound.clear();
        bindingsDirty = true;
        hasBindings = false;
    }

    private boolean supportsGi(Material material) {
        for (String parameter : new String[]{"GiIrradiance", "GiMoments", "GiVolumeData",
                "GiVolumeCount", "GiTextureSize", "GiBias", "GiEnabled", "GiSkyVisibility"}) {
            if (material.getMaterialDef().getMaterialParam(parameter) == null) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void close() {
        previewInstances(null, true);
        closeStreamedPreview();
    }

    private void closeStreamedPreview() {
        if (scene != null) {
            scene.removeSceneChangeListener(changes);
            scene = null;
        }
        receivers.clear();
        volumes.clear();
        lightmaps.forEach(ProbeLightmapControl::clearResidency);
        lightmaps.clear();
        releaseDiscarded();
        lightmapRenderer = null;
        directionalLightmapsActive = false;
        closeStream();
        status = "";
    }

    private void closeStream() {
        bindingsDirty = true;
        bound.clear();
        if (stream != null) {
            stream.close();
            stream = null;
        }
        if (io != null) {
            io.shutdownNow();
            io = null;
        }
        hasBindings = false;
        sources.clear();
        spatialBricks = false;
    }
}
