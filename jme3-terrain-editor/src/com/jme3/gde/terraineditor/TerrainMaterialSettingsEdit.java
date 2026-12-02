package com.jme3.gde.terraineditor;

import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.material.Material;
import com.jme3.material.MatParam;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** Restores only parameters changed by the terrain settings dialog on the scene thread. */
final class TerrainMaterialSettingsEdit extends AbstractUndoableSceneEdit {
    private final Material material;
    private final Map<String, MatParam> before = new LinkedHashMap<>();
    private final Map<String, MatParam> after = new LinkedHashMap<>();
    private final Runnable changed;

    TerrainMaterialSettingsEdit(Material material, Consumer<Material> update, Runnable changed) {
        this.material = material;
        this.changed = changed;
        Material candidate = material.clone();
        update.accept(candidate);
        for (MatParam value : candidate.getParams()) {
            MatParam previous = material.getParam(value.getName());
            if (previous == null || !Objects.equals(previous.getValue(), value.getValue())) {
                before.put(value.getName(), previous == null ? null : previous.clone());
                after.put(value.getName(), value.clone());
            }
        }
        for (MatParam value : material.getParams()) {
            if (candidate.getParam(value.getName()) == null) {
                before.put(value.getName(), value.clone());
                after.put(value.getName(), null);
            }
        }
    }

    private void apply(Map<String, MatParam> state) {
        state.forEach((name, value) -> {
            if (value == null) {
                material.clearParam(name);
            } else {
                material.setParam(name, value.getVarType(), value.getValue());
            }
        });
        changed.run();
    }

    @Override
    public void sceneUndo() {
        apply(before);
    }

    @Override
    public void sceneRedo() {
        apply(after);
    }

    @Override
    public String getPresentationName() {
        return "Terrain material settings";
    }
}
