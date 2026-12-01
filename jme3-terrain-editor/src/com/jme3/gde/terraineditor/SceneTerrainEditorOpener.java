package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.AssetDataObject;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.scene.TerrainEditorOpener;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.terrain.Terrain;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.lookup.ServiceProvider;

/** Opens the live scene rather than reloading and discarding unsaved edits. */
@ServiceProvider(service = TerrainEditorOpener.class)
public final class SceneTerrainEditorOpener implements TerrainEditorOpener {
    @Override
    public void open(Spatial selected) {
        if (!(selected instanceof Terrain) || !(selected instanceof Node)) {
            inform("Select a terrain object to open the Terrain Editor.");
            return;
        }
        SceneRequest request = SceneApplication.getApplication().getCurrentSceneRequest();
        if (request == null || !(request.getDataObject() instanceof AssetDataObject)
                || request.getManager() == null || request.getJmeNode() == null
                || request.getJmeNode().isReadOnly()) {
            inform("Open an editable terrain scene first.");
            return;
        }
        Spatial root = selected;
        while (root != request.getRootNode() && root.getParent() != null) {
            root = root.getParent();
        }
        if (root != request.getRootNode()) {
            inform("The selected terrain is no longer in the current scene.");
            return;
        }
        TerrainEditorTopComponent.findInstance().openScene(request.getRootNode(),
                (AssetDataObject) request.getDataObject(), request.getManager(), selected);
    }

    private static void inform(String message) {
        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                message, NotifyDescriptor.INFORMATION_MESSAGE));
    }
}
