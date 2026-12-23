package com.jme3.gde.core.scene;

import com.jme3.asset.AssetManager;
import com.jme3.environment.gi.ProbeLightmapControl;
import com.jme3.material.MatParam;
import com.jme3.material.MatParamTexture;
import com.jme3.material.Material;
import com.jme3.material.MaterialParams;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.SceneChangeListener;
import com.jme3.scene.Spatial;
import com.jme3.util.clone.Cloner;
import com.jme3.vt.ProjectPagePacks;
import com.jme3.vt.TextureCatalog;
import com.jme3.vt.VirtualTextures;
import java.io.IOException;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Render-thread owner. IO and shader discovery use detached geometry and materials only.
 * Keep the session's bindings across uninterrupted Lit and VT Pages frames.
 * Only materials eligible for VT discovery invalidate page bindings on parameter
 * edits. Animating a non-VT sky or light leaves the resident pages in place.
 * Editor commands must call beforeSceneTask() before reading or editing the
 * scene. Parked sessions keep their page pools, but expose the source materials.
 * The ordinary preview survives missing packs. Return to Lit, disable preview
 * and then re-enable it to reread project settings. VT Pages keeps the session
 * alive even with the checkbox off. The game startup switch does not gate preview.
 */
final class VirtualTexturePreview implements AutoCloseable {
    private final java.util.function.Consumer<Material> restoreSource;

    VirtualTexturePreview() {
        this(material -> { });
    }

    VirtualTexturePreview(java.util.function.Consumer<Material> restoreSource) {
        this.restoreSource = restoreSource;
    }

    private static final class Binding {
        final Material original;
        Material preview;

        Binding(Material original) {
            this.original = original;
        }
    }

    private final Map<Geometry, Binding> bindings = new IdentityHashMap<>();
    private final Map<Material, Material> copies = new IdentityHashMap<>();
    // Published once per activation for read-only property and asset-key queries.
    private volatile Map<Material, Material> sources;
    private CompletableFuture<Prepared> loading;
    private VirtualTextures session;
    private volatile Spatial scene;
    private Path assetRoot;
    private ViewPort owner;
    private AssetManager loader;
    private record Prepared(VirtualTextures session, int pageSize, Map<Geometry, Geometry> owners) { }
    private boolean structureChanged;
    private boolean checkBindings;
    private final SceneChangeListener changes = (spatial, change) -> {
        switch (change) {
            case ATTACHED, DETACHING -> structureChanged = true;
            case RENDERING -> {
                if (spatial instanceof Geometry geometry) {
                    Binding binding = bindings.get(geometry);
                    if (binding == null) {
                        if (supportsPages(geometry.getMaterial())) {
                            structureChanged = true;
                        }
                    } else if (geometry.getMaterial() != expected(binding)) {
                        checkBindings = true;
                    }
                }
            }
            default -> { }
        }
    };
    private int frames;
    private volatile String status = "";
    private volatile String label = "";
    private boolean pageOverlay;
    private boolean parked;

    void setPageOverlay(boolean enabled) {
        pageOverlay = enabled;
    }

    private Material expected(Binding binding) {
        return session != null && session.isActive() ? binding.preview : binding.original;
    }

    Material sourceMaterial(Material material) {
        Map<Material, Material> published = sources;
        return published == null ? material : published.getOrDefault(material, material);
    }

    private void recordPreviewBindings() {
        Map<Material, Material> originals = new IdentityHashMap<>();
        bindings.forEach((geometry, binding) -> {
            binding.preview = geometry.getMaterial();
            if (binding.preview != binding.original && binding.preview != null) {
                originals.put(binding.preview, binding.original);
            }
        });
        sources = originals;
    }

    // Only the first editor command in a batch parks the session. Discovery
    // and warmup already expose ordinary materials.
    void beforeSceneTask() {
        if (session != null && session.isActive()) {
            suspend();
        }
    }

    // Detach feedback and keep resident pages during diagnostics or a multi-frame save.
    void suspend() {
        if (session != null && !parked) {
            if (!session.isInitialized()) {
                close();
                return;
            }
            session.park();
            parked = true;
        }
    }

    boolean hasScene() {
        return scene != null;
    }

    String label() {
        return label;
    }

    String status() {
        return status;
    }

    // Match VirtualTextures.scan before taking a snapshot. Unrelated uniforms
    // such as a linked sky's SunDirection can change on every render frame.
    private static boolean supportsPages(Material material) {
        return material != null && material.getMaterialDef().getMaterialParam(MaterialParams.VT_TABLE) != null;
    }

    private void prepare(Spatial root, Path directory, AssetManager assets) {
        scene = root;
        status = "Loading VT pages";
        label = "VT pending";
        Node snapshot = new Node();
        Map<Geometry, Geometry> owners = new IdentityHashMap<>();
        root.addSceneChangeListener(changes);
        root.depthFirstTraversal(spatial -> {
            if (spatial instanceof Geometry geometry && supportsPages(geometry.getMaterial())) {
                Material original = geometry.getMaterial();
                restoreSource.accept(original);
                Geometry proxy = new Geometry();
                proxy.setMaterial(copies.computeIfAbsent(original, Material::clone));
                proxy.setQueueBucket(geometry.getQueueBucket());
                var control = geometry.getControl(ProbeLightmapControl.class);
                if (control != null && control.getAssetPath() != null) {
                    // Copy bake metadata and preload distance without cloning the
                    // live geometry, its scene, or any in-flight residency work.
                    Cloner cloner = new Cloner();
                    cloner.setClonedValue(geometry, proxy);
                    proxy.addControl(cloner.clone(control));
                }
                snapshot.attachChild(proxy);
                owners.put(proxy, geometry);
                bindings.put(geometry, new Binding(original));
            }
        });
        loading = CompletableFuture.supplyAsync(() -> {
            VirtualTextures vt = null;
            try {
                var settings = ProjectPagePacks.settings(directory);
                vt = VirtualTextures.forProject(assets, settings);
                vt.discover(snapshot, new TextureCatalog(directory));
                return new Prepared(vt, ProjectPagePacks.pageSize(settings), owners);
            } catch (IOException | RuntimeException error) {
                if (vt != null) {
                    vt.close();
                }
                throw new CompletionException(error);
            }
        });
    }

    private boolean current() {
        if (structureChanged) {
            return false;
        }
        if (checkBindings) {
            for (var entry : bindings.entrySet()) {
                if (entry.getKey().getMaterial() != expected(entry.getValue())) {
                    return false;
                }
            }
            checkBindings = false;
        }
        // Compare source inputs, excluding any live editor GI atlas.
        for (var entry : copies.entrySet()) {
            Material live = entry.getKey();
            Material copy = entry.getValue();
            if (live.getContentRevision() == copy.getContentRevision()) {
                continue;
            }
            restoreSource.accept(live);
            if (live.isTransparent() != copy.isTransparent()
                    || live.isReceivesShadows() != copy.isReceivesShadows()
                    || !Objects.equals(live.getOpaqueMaskedOverride(), copy.getOpaqueMaskedOverride())
                    || !live.getAdditionalRenderState().equals(copy.getAdditionalRenderState())
                    || live.getParams().size() != copy.getParams().size()) {
                return false;
            }
            for (MatParam expected : copy.getParams()) {
                MatParam actual = live.getParam(expected.getName());
                if (actual == null || !expected.equals(actual)
                        || expected instanceof MatParamTexture && expected.getValue() != actual.getValue()) {
                    return false;
                }
            }
        }
        return true;
    }

    private void activate(Spatial root, ViewPort view) {
        CompletableFuture<Prepared> completed = loading;
        loading = null;
        try {
            Prepared prepared = completed.join();
            session = prepared.session();
            if (!current()) {
                close();
                return;
            }
            session.adoptPreview(prepared.owners());
            session.configureTerrain(root, prepared.pageSize());
            if (session.hasBindings()) {
                session.attach(view);
                status = "Initializing VT pages";
            } else {
                session.close();
                session = null;
                status = "No usable VT pages. Using ordinary textures. Build pages in Asset Browser.";
            }
        } catch (RuntimeException failure) {
            if (session != null) {
                session.close();
                session = null;
            }
            Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                    ? failure.getCause() : failure;
            status = "VT unavailable. Using ordinary textures. " + cause.getMessage();
            Logger.getLogger(getClass().getName()).log(Level.WARNING, status, failure);
        } finally {
            if (session == null && scene != null) {
                // A failed or empty catalog needs no per-geometry snapshot.
                root.removeSceneChangeListener(changes);
                bindings.clear();
                copies.clear();
                label = "Ordinary textures";
            }
        }
    }

    void render(Spatial root, Path directory, AssetManager assets, ViewPort view, Runnable draw) {
        if (scene != root || owner != view || loader != assets || !Objects.equals(assetRoot, directory)) {
            close();
        }
        if (root == null || directory == null) {
            label = "Ordinary textures";
            status = "VT preview needs a local asset folder and an open scene.";
            draw.run();
            return;
        }
        if (scene == null) {
            assetRoot = directory;
            owner = view;
            loader = assets;
            prepare(root, directory, assets);
        }
        if (loading != null && loading.isDone()) {
            activate(root, view);
        }
        if (session != null && (parked || structureChanged || checkBindings || frames % 30 == 0)) {
            if (!current()) {
                close();
            } else if (parked) {
                session.resume();
                parked = false;
                frames = 0;
            }
        }
        // Keep draw failures outside the discovery handler. Retrying a failed
        // shadow or GI pass here would submit the same frame twice.
        if (session == null) {
            draw.run();
            return;
        }
        session.setPageOverlayEnabled(pageOverlay);
        boolean active = session.isActive();
        try {
            // The attached processor switches once when the cache is ready.
            // renderPreview() would undo that switch after every draw.
            draw.run();
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
        if (session.isActive() && sources == null) {
            recordPreviewBindings();
        }
        if (active != session.isActive() || frames % 30 == 0) {
            label = session.isActive() ? "VT active" : "VT pending";
            status = session.statistics();
        }
        frames++;
    }

    @Override
    public void close() {
        if (scene != null) {
            scene.removeSceneChangeListener(changes);
        }
        if (session != null) {
            session.close();
            session = null;
        } else if (loading != null) {
            loading.thenAccept(prepared -> prepared.session().close());
        }
        loading = null;
        scene = null;
        assetRoot = null;
        owner = null;
        loader = null;
        bindings.clear();
        copies.clear();
        sources = null;
        parked = false;
        structureChanged = false;
        checkBindings = false;
        frames = 0;
        label = "";
        status = "";
    }
}
