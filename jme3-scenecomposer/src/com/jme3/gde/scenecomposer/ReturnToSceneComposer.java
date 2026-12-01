package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.assets.AssetDataObject;
import com.jme3.gde.core.scene.SceneComposerOpener;
import com.jme3.gde.core.scene.SceneRequest;
import org.openide.util.lookup.ServiceProvider;

/** Restores the live scene when leaving a specialized editor. */
@ServiceProvider(service = SceneComposerOpener.class)
public final class ReturnToSceneComposer implements SceneComposerOpener {
    @Override
    public void open(SceneRequest request) {
        if (request.getDataObject() instanceof AssetDataObject data) {
            SceneComposerTopComponent.findInstance().openScene(
                    request.getRootNode(), data, request.getManager());
        }
    }
}
