package com.jme3.gde.core.scene;

import com.jme3.asset.AssetManager;
import com.jme3.environment.gi.ProbeLightmapControl;
import com.jme3.material.MatParam;
import com.jme3.material.MatParamTexture;
import com.jme3.material.Material;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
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
 * The ordinary preview survives missing packs. Reopen the preview to rescan after building.
 */
final class VirtualTexturePreview implements AutoCloseable {
    private record Binding(Geometry owner, Material material) { }

    private final Map<Geometry, Binding> bindings = new IdentityHashMap<>();
    private final Map<Material, Material> copies = new IdentityHashMap<>();
    private CompletableFuture<Prepared> loading;
    private VirtualTextures session;
    private Spatial scene;
    private Path assetRoot;
    private ViewPort owner;
    private AssetManager loader;
    private record Prepared(VirtualTextures session, int pageSize) { }
    private int frames;
    private volatile String status = "";
    private volatile String label = "";
    private boolean pageOverlay;
    private boolean parked;

    void setPageOverlay(boolean enabled) {
        pageOverlay = enabled;
    }

    // A diagnostic material has no VT samplers. Hold resident pages while
    // drawing it, without submitting feedback or touching the source scene.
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

    String label() {
        return label;
    }

    String status() {
        return status;
    }

    private void prepare(Spatial root, Path directory, AssetManager assets) {
        scene = root;
        status = "Loading VT pages";
        label = "VT pending";
        Node snapshot = new Node();
        root.depthFirstTraversal(spatial -> {
            if (spatial instanceof Geometry geometry && geometry.getMaterial() != null) {
                Material original = geometry.getMaterial();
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
                bindings.put(proxy, new Binding(geometry, original));
            }
        });
        loading = CompletableFuture.supplyAsync(() -> {
            VirtualTextures vt = new VirtualTextures(assets, 32, 16, true);
            try {
                var settings = ProjectPagePacks.settings(directory);
                vt.setLodBias(ProjectPagePacks.lodBias(settings));
                vt.discover(snapshot, new TextureCatalog(directory));
                return new Prepared(vt, ProjectPagePacks.pageSize(settings));
            } catch (IOException | RuntimeException error) {
                vt.close();
                throw new CompletionException(error);
            }
        });
    }

    private boolean current(Spatial root) {
        for (Binding binding : bindings.values()) {
            Geometry geometry = binding.owner();
            if (geometry.getMaterial() != binding.material()
                    || geometry != root && (!(root instanceof Node parent) || !geometry.hasAncestor(parent))) {
                return false;
            }
        }
        // GI temporarily binds parameters and restores them after drawing. A
        // revision bump alone must not restart discovery on every editor frame.
        for (var entry : copies.entrySet()) {
            Material live = entry.getKey();
            Material copy = entry.getValue();
            if (live.getContentRevision() == copy.getContentRevision()) {
                continue;
            }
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
            if (!current(root)) {
                close();
                return;
            }
            Map<Geometry, Geometry> owners = new IdentityHashMap<>();
            bindings.forEach((proxy, binding) -> owners.put(proxy, binding.owner()));
            session.adoptPreview(owners);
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
        if (parked) {
            if (current(root)) {
                session.resume();
                parked = false;
                frames = 0;
            } else {
                close();
            }
        }
        if (session != null && ++frames % 30 == 0) {
            if (current(root)) {
                status = session.statistics();
            } else {
                close();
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
        session.renderPreview(draw);
        if (active != session.isActive() || frames == 1) {
            label = session.isActive() ? "VT active" : "VT pending";
            status = session.statistics();
        }
    }

    @Override
    public void close() {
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
        parked = false;
        frames = 0;
        label = "";
        status = "";
    }
}
