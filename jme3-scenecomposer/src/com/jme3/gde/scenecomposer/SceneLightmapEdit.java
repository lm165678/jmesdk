package com.jme3.gde.scenecomposer;

import com.jme3.environment.gi.ProbeLightmapControl;
import com.jme3.scene.Node;
import com.jme3.scene.instancing.InstanceLightmaps;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.scene.Spatial;
import java.util.ArrayList;
import java.util.List;

/** Scene-thread edit for the SDK-generated Lightmap bindings stored in a J3O. */
final class SceneLightmapEdit extends AbstractUndoableSceneEdit {
    private record Binding(Spatial receiver, ProbeLightmapControl control) {
    }

    private final List<Binding> bindings = new ArrayList<>();
    private final Runnable markModified;
    private final com.jme3.environment.gi.GiProbeVolume metadata;
    private final Spatial root;
    private final java.util.Map<Node, InstanceLightmaps> instances = new java.util.IdentityHashMap<>();

    SceneLightmapEdit(Spatial root, Runnable markModified) {
        this.markModified = markModified;
        this.root = root;
        metadata = com.jme3.gde.core.scene.lightmapper.RadiosityBake.directMetadata(root);
        root.depthFirstTraversal(spatial -> {
            if (spatial instanceof Node node && InstanceLightmaps.get(node) != null) {
                instances.put(node, InstanceLightmaps.get(node));
            }
            ProbeLightmapControl control = spatial.getControl(ProbeLightmapControl.class);
            if (control != null) {
                bindings.add(new Binding(spatial, control));
            }
        });
    }

    int size() {
        return bindings.size() + instances.size() + (metadata == null ? 0 : 1);
    }

    @Override
    public void sceneUndo() {
        instances.forEach(InstanceLightmaps::install);
        if (metadata != null) {
            ((com.jme3.scene.Node) root).attachChild(metadata);
        }
        for (Binding binding : bindings) {
            if (binding.receiver().getControl(ProbeLightmapControl.class) == null) {
                binding.receiver().addControl(binding.control());
            }
        }
        markModified.run();
    }

    @Override
    public void sceneRedo() {
        instances.keySet().forEach(node -> InstanceLightmaps.install(node, null));
        if (metadata != null) {
            metadata.removeFromParent();
        }
        for (Binding binding : bindings) {
            binding.receiver().removeControl(binding.control());
        }
        markModified.run();
    }
}
