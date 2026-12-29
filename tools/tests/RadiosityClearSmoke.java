package com.jme3.gde.scenecomposer;

import com.jme3.environment.gi.GiProbeVolume;
import com.jme3.environment.gi.ProbeLightmapControl;
import com.jme3.scene.*;
import com.jme3.scene.shape.Quad;
import java.util.List;

/** Exercise the same scene-thread edit used by the Clear Scene Lightmaps button. */
public final class RadiosityClearSmoke {
    public static void main(String[] args) {
        var root = new Node("root");
        var real = new GiProbeVolume();
        var metadata = new GiProbeVolume();
        metadata.setUserData("jme.sdk.radiosity.direct", true);
        root.attachChild(real);
        root.attachChild(metadata);
        var nested = new Node("nested");
        root.attachChild(nested);
        for (String key : List.of("GI/Lightmaps/probe", "GI/Lightmaps/Radiosity/revision/0")) {
            var g = new Geometry(key, new Quad(2, 2));
            nested.attachChild(g);
            g.getMesh().setBuffer(VertexBuffer.Type.TexCoord2, 2, new float[8]);
            g.addControl(new ProbeLightmapControl(key + ".j3o", g.getWorldTransform(), 100, key + "-direction.j3o"));
        }
        int[] dirty = {0};
        var edit = new SceneLightmapEdit(root, () -> dirty[0]++);
        for (int pass = 0; pass < 3; pass++) {
            boolean undo = pass == 1;
            if (undo) {
                edit.sceneUndo();
            } else {
                edit.sceneRedo();
            }
            if (real.getParent() != root || (metadata.getParent() == root) != undo || dirty[0] != pass + 1) {
                throw new AssertionError("Unexpected volume lifetime or dirty flag");
            }
            for (Spatial child : nested.getChildren()) {
                var binding = child.getControl(ProbeLightmapControl.class);
                if ((binding != null) != undo || (undo && !binding.getDirectionalAssetPath().equals(child.getName() + "-direction.j3o"))
                        || ((Geometry) child).getMesh().getBuffer(VertexBuffer.Type.TexCoord2) == null) {
                    throw new AssertionError("Clear/undo invalidated the wrong data");
                }
            }
        }
        System.out.println("CLEAR_UNDO_REDO_PASS");
    }
}
