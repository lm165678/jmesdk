package com.jme3.gde.scenecomposer;

import com.jme3.environment.gi.ProbeLightmapControl;
import com.jme3.environment.gi.GiProbeVolume;
import com.jme3.gde.core.scene.lightmapper.RadiosityBake;
import com.jme3.scene.Node;
import com.jme3.scene.instancing.FastInstancedNode;
import com.jme3.scene.instancing.InstancedNode;
import com.jme3.scene.instancing.InstanceLightmaps;
import com.jme3.gde.core.assets.LightmapUvGenerator;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.Spatial;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Scene-thread snapshots of only the receiver bindings and UV layouts changed by Regen. */
final class SceneLightmapRegenEdit extends AbstractUndoableSceneEdit {
    private record Binding(Mesh mesh, ProbeLightmapControl control, Integer resolution) {
        static Binding capture(Geometry geometry) {
            return new Binding(geometry.getMesh(), geometry.getControl(ProbeLightmapControl.class),
                    geometry.getUserData(LightmapUvGenerator.RESOLUTION_KEY));
        }

        void apply(Geometry geometry) {
            geometry.removeControl(ProbeLightmapControl.class);
            geometry.setMesh(mesh);
            geometry.setUserData(LightmapUvGenerator.RESOLUTION_KEY, resolution);
            if (control != null) {
                geometry.addControl(control);
            }
        }
    }

    private record Change(Geometry geometry, Binding before, Binding after) {
    }

    private final Map<Node, InstanceLightmaps> beforeInstances = new IdentityHashMap<>();
    private final Map<Node, InstanceLightmaps> afterInstances = new IdentityHashMap<>();
    private final Map<Geometry, Binding> original = new IdentityHashMap<>();
    private final List<Change> changes = new ArrayList<>();
    private final Runnable markModified;
    private final Spatial root;
    private final GiProbeVolume originalMetadata;
    private GiProbeVolume resultMetadata;

    private void replaceMetadata(GiProbeVolume from, GiProbeVolume to) {
        if (from == to) {
            return;
        }
        if (from != null && from.getParent() == root) {
            from.removeFromParent();
        }
        if (to != null) {
            ((Node) root).attachChild(to);
        }
    }

    SceneLightmapRegenEdit(Spatial root, Runnable markModified) {
        this.markModified = markModified;
        this.root = root;
        originalMetadata = RadiosityBake.directMetadata(root);
        root.depthFirstTraversal(spatial -> {
            if (spatial instanceof InstancedNode || spatial instanceof FastInstancedNode) {
                beforeInstances.put((Node) spatial, InstanceLightmaps.get(spatial));
            }
            if (spatial instanceof Geometry geometry) {
                original.put(geometry, Binding.capture(geometry));
            }
        });
    }

    void captureResult(List<Geometry> receivers) {
        for (Geometry geometry : receivers) {
            Binding before = original.get(geometry);
            Binding after = Binding.capture(geometry);
            if (before != null && !after.equals(before)) {
                changes.add(new Change(geometry, before, after));
            }
        }
        beforeInstances.entrySet().removeIf(e -> e.getValue() == InstanceLightmaps.get(e.getKey()));
        beforeInstances.keySet().forEach(node -> afterInstances.put(node, InstanceLightmaps.get(node)));
        resultMetadata = RadiosityBake.directMetadata(root);
        original.clear();
    }

    int size() {
        return changes.size() + beforeInstances.size();
    }

    @Override
    public void sceneUndo() {
        beforeInstances.forEach(InstanceLightmaps::install);
        replaceMetadata(resultMetadata, originalMetadata);
        for (Change change : changes) {
            change.before().apply(change.geometry());
        }
        markModified.run();
    }

    @Override
    public void sceneRedo() {
        afterInstances.forEach(InstanceLightmaps::install);
        replaceMetadata(originalMetadata, resultMetadata);
        for (Change change : changes) {
            change.after().apply(change.geometry());
        }
        markModified.run();
    }
}
