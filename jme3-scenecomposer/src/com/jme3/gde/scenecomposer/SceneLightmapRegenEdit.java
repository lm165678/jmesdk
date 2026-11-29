package com.jme3.gde.scenecomposer;

import com.jme3.environment.gi.ProbeLightmapControl;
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

    private final Map<Geometry, Binding> original = new IdentityHashMap<>();
    private final List<Change> changes = new ArrayList<>();
    private final Runnable markModified;

    SceneLightmapRegenEdit(Spatial root, Runnable markModified) {
        this.markModified = markModified;
        root.depthFirstTraversal(spatial -> {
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
        original.clear();
    }

    int size() {
        return changes.size();
    }

    @Override
    public void sceneUndo() {
        for (Change change : changes) {
            change.before().apply(change.geometry());
        }
        markModified.run();
    }

    @Override
    public void sceneRedo() {
        for (Change change : changes) {
            change.after().apply(change.geometry());
        }
        markModified.run();
    }
}
