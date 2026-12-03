package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.gde.terraineditor.tools.TerrainTool;
import com.jme3.math.Vector3f;
import com.jme3.scene.Spatial;
import java.util.function.Supplier;
import org.openide.loaders.DataObject;
import org.openide.util.Lookup;

/** One undo record per stroke, including exact values across multiple terrain tiles. */
final class AdvancedTerrainTool extends TerrainTool {
    private final TerrainBrushStroke.Mode mode;
    private final Supplier<TerrainBrushSettings> settings;
    private final TerrainEditorController controller;
    private final Supplier<Spatial> brushRoot;
    private TerrainBrushStroke stroke;
    private boolean reported;

    AdvancedTerrainTool(TerrainBrushStroke.Mode mode, Supplier<TerrainBrushSettings> settings,
            TerrainEditorController controller, Supplier<Spatial> brushRoot) {
        this.mode = mode;
        this.settings = settings;
        this.controller = controller;
        this.brushRoot = brushRoot;
    }

    @Override
    public void actionPrimary(Vector3f point, int textureIndex, AbstractSceneExplorerNode rootNode, DataObject data) {
        action(point, textureIndex, rootNode, data, 1);
    }

    @Override
    public void actionSecondary(Vector3f point, int textureIndex, AbstractSceneExplorerNode rootNode, DataObject data) {
        action(point, textureIndex, rootNode, data, -1);
    }

    private void action(Vector3f point, int layer, AbstractSceneExplorerNode rootNode, DataObject data, float sign) {
        if (reported || radius <= 0 || weight <= 0) {
            return;
        }
        Spatial root = brushRoot.get();
        try {
            if (!WorldEditorSupport.areaReady(root, point.x - radius, point.z - radius, point.x + radius, point.z + radius)) {
                throw new IllegalStateException(TerrainMessages.text("loadStrokeRegions"));
            }
            if (stroke == null) {
                stroke = new TerrainBrushStroke();
            }
            stroke.dab(root, point, radius, weight * sign, mode, layer, settings.get());
            if (!stroke.isEmpty()) {
                data.setModified(true);
                if (mode == TerrainBrushStroke.Mode.PAINT || mode == TerrainBrushStroke.Mode.AUTOMATERIAL) {
                    controller.alphaLayersChanged();
                }
            }
        } catch (RuntimeException failure) {
            reported = true;
            WorldEditorSupport.error(failure);
        }
    }

    @Override
    public void actionEnded(AbstractSceneExplorerNode root, DataObject data) {
        reported = false;
        TerrainBrushStroke finished = stroke;
        stroke = null;
        if (finished == null || finished.isEmpty()) {
            return;
        }
        SceneUndoRedoManager undo = Lookup.getDefault().lookup(SceneUndoRedoManager.class);
        if (undo == null) {
            throw new IllegalStateException("Scene undo service is unavailable");
        }
        undo.addEdit(this, new AbstractUndoableSceneEdit() {
            @Override
            public void sceneUndo() {
                finished.undo();
                data.setModified(true);
            }

            @Override
            public void sceneRedo() {
                finished.redo();
                data.setModified(true);
            }

            @Override
            public void awtUndo() {
                root.refresh(true);
            }

            @Override
            public void awtRedo() {
                root.refresh(true);
            }
        });
    }
}
