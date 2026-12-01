package com.jme3.gde.terraineditor;

import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.material.Material;
import com.jme3.material.MatParam;

/** Scalar layer edits are applied and restored on the owning scene thread. */
final class TerrainLayerScalarEdit extends AbstractUndoableSceneEdit {
    private final Material material;
    private final String parameter;
    private final Float before;
    private final float after;
    private final Runnable changed;

    TerrainLayerScalarEdit(Material material, String parameter, float after, Runnable changed) {
        this.material = material;
        this.parameter = parameter;
        MatParam value = material.getParam(parameter);
        before = value == null ? null : (Float) value.getValue();
        this.after = after;
        this.changed = changed;
    }

    @Override
    public void sceneUndo() {
        if (before == null) {
            material.clearParam(parameter);
        } else {
            material.setFloat(parameter, before);
        }
        changed.run();
    }

    @Override
    public void sceneRedo() {
        material.setFloat(parameter, after);
        changed.run();
    }

    @Override
    public String getPresentationName() {
        return "Terrain " + parameter;
    }
}
