package com.jme3.gde.assetbrowser;

import com.jme3.bounding.BoundingBox;
import com.jme3.bounding.BoundingSphere;
import com.jme3.bounding.BoundingVolume;
import com.jme3.environment.EnvironmentLightControl;
import com.jme3.environment.sky.SkyControl;
import com.jme3.environment.sky.SkyRenderer;
import com.jme3.environment.sky.SkySettings;
import com.jme3.gde.core.assets.SkinnedPreviewBounds;
import com.jme3.math.Vector3f;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Spatial;
import com.jme3.scene.control.Control;
import java.util.IdentityHashMap;
import java.util.Map;

/** Appearance and framing policy for private Asset Browser scene copies. */
final class AssetPreviewScene {
    private AssetPreviewScene() {
    }

    static boolean appearance(Control control) {
        return control instanceof SkyControl || control instanceof EnvironmentLightControl;
    }

    static boolean hasSky(Spatial model) {
        boolean[] found = {false};
        model.depthFirstTraversal(spatial -> {
            found[0] |= spatial.getControl(SkyControl.class) != null
                    || spatial instanceof Geometry && spatial.getQueueBucket() == RenderQueue.Bucket.Sky;
        });
        return found[0];
    }

    static BoundingVolume bounds(Spatial model) {
        model.updateGeometricState();
        Map<Spatial, Spatial.CullHint> excluded = new IdentityHashMap<>();
        model.depthFirstTraversal(spatial -> {
            if (spatial instanceof Geometry && (spatial.getQueueBucket() == RenderQueue.Bucket.Sky
                    || !finite(spatial.getWorldBound()))) {
                excluded.put(spatial, spatial.getLocalCullHint());
                spatial.setCullHint(Spatial.CullHint.Always);
            }
        });
        try {
            // SkyFactory deliberately uses an infinite bound; it must not set
            // the scale or center of the finite model being inspected.
            BoundingVolume result = SkinnedPreviewBounds.fit(model);
            return finite(result) ? result : null;
        } finally {
            excluded.forEach(Spatial::setCullHint);
        }
    }

    private static boolean finite(BoundingVolume bound) {
        if (bound == null || !Vector3f.isValidVector(bound.getCenter())) {
            return false;
        }
        if (bound instanceof BoundingBox box) {
            return Float.isFinite(box.getXExtent()) && Float.isFinite(box.getYExtent())
                    && Float.isFinite(box.getZExtent());
        }
        return bound instanceof BoundingSphere sphere && Float.isFinite(sphere.getRadius());
    }

    static boolean isWarmingUp(RenderManager manager, ViewPort view, Spatial model) {
        if (!SkyRenderer.isSupported(manager.getRenderer())) {
            return false;
        }
        boolean[] pending = {false};
        model.depthFirstTraversal(spatial -> {
            SkyControl sky = spatial.getControl(SkyControl.class);
            if (sky != null && sky.isEnabled() && sky.getSettings().getMode() == SkySettings.Mode.PhysicalAtmosphere
                    && !manager.isPhysicalSkyReady(view)) {
                pending[0] = true;
            }
            EnvironmentLightControl environment = spatial.getControl(EnvironmentLightControl.class);
            if (environment != null && environment.isEnabled() && environment.getLight().isEnabled()
                    && environment.isCapturePending()) {
                SkySettings source = environment.getLight().getEffectiveSource();
                pending[0] |= source != null && source.getMode() == SkySettings.Mode.PhysicalAtmosphere;
            }
        });
        return pending[0];
    }
}
