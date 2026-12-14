package com.jme3.gde.core.scene;

import com.jme3.asset.AssetManager;
import com.jme3.environment.gi.ProbeLightmapControl;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Render-thread owner. IO and shader discovery use detached geometry and materials only.
 * The ordinary preview survives missing packs. Reopen the preview to rescan after building.
 */
final class VirtualTexturePreview implements AutoCloseable {
    private record Binding(Geometry owner, Material material, long revision) {
        boolean current() {
            return owner.getMaterial() == material && material.getContentRevision() == revision;
        }
    }

    private final Map<Geometry, Binding> bindings = new IdentityHashMap<>();
    private CompletableFuture<Prepared> loading;
    private VirtualTextures session;
    private Spatial scene;
    private Path assetRoot;
    private ViewPort owner;
    private AssetManager loader;
    private record Prepared(VirtualTextures session, int pageSize) { }
    private int frames;
    private volatile String status = "";
    private boolean pageOverlay;

    void setPageOverlay(boolean enabled) {
        pageOverlay = enabled;
    }

    String status() {
        return status;
    }

    private void prepare(Spatial root, Path directory, AssetManager assets) {
        scene = root;
        status = "Loading VT pages";
        Node snapshot = new Node();
        Map<Material, Material> copies = new IdentityHashMap<>();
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
                bindings.put(proxy, new Binding(geometry, original, original.getContentRevision()));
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

    void render(Spatial root, Path directory, AssetManager assets, ViewPort view, Runnable draw) {
        if (scene != root || owner != view || loader != assets || !java.util.Objects.equals(assetRoot, directory)) {
            close();
        }
        if (root == null || directory == null) {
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
            try {
                Prepared prepared = loading.join();
                session = prepared.session();
                Map<Geometry, Geometry> owners = new IdentityHashMap<>();
                for (var entry : bindings.entrySet()) {
                    if (!entry.getValue().current()) {
                        close();
                        draw.run();
                        return;
                    }
                    owners.put(entry.getKey(), entry.getValue().owner());
                }
                session.adoptPreview(owners);
                session.configureTerrain(root, prepared.pageSize());
                if (session.hasBindings()) {
                    session.attach(view);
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
                status = "VT unavailable";
                Logger.getLogger(getClass().getName()).log(Level.WARNING, status, failure);
            } finally {
                loading = null;
            }
        }
        if (session == null) {
            draw.run();
            return;
        }
        if (++frames % 30 == 0) {
            for (Binding binding : bindings.values()) {
                if (!binding.current() || binding.owner() != root
                        && (!(root instanceof Node parent) || !binding.owner().hasAncestor(parent))) {
                    close();
                    draw.run();
                    return;
                }
            }
            status = session.statistics();
        }
        session.setPageOverlayEnabled(pageOverlay);
        session.renderPreview(draw);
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
        frames = 0;
        status = "";
    }
}
