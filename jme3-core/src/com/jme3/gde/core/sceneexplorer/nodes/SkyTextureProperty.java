package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.asset.TextureKey;
import com.jme3.environment.sky.SkySettings;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.properties.SceneExplorerProperty;
import com.jme3.gde.core.properties.TexturePropertyEditor;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.texture.Texture;
import com.jme3.texture.TextureCubeMap;

/** Loads a packed Cubemap with its actual texture-type key on the scene thread. */
@SuppressWarnings({"rawtypes", "unchecked"})
final class SkyTextureProperty extends SceneExplorerProperty {
    private final SkySettings settings;
    private final AbstractSceneExplorerNode owner;
    private final String property;

    SkyTextureProperty(SkySettings settings, AbstractSceneExplorerNode owner, String property, String label)
            throws NoSuchMethodException {
        super(settings, Texture.class, "get" + property, owner.isReadOnly() ? null : "set" + property, owner);
        this.settings = settings;
        this.owner = owner;
        this.property = property;
        setName(label);
        setPropertyEditorClass(TexturePropertyEditor.class);
    }

    @Override
    protected void setSuperValue(Object value, boolean undo) {
        try {
            value = resolveTexture(value);
        } catch (RuntimeException error) {
            org.openide.DialogDisplayer.getDefault().notifyLater(new org.openide.NotifyDescriptor.Message(
                    "Cannot assign sky texture: " + error.getMessage(), org.openide.NotifyDescriptor.ERROR_MESSAGE));
            return;
        }
        super.setSuperValue(value, undo);
    }

    private Object resolveTexture(Object value) {
        if ("Texture".equals(property) && settings.getTextureMode() == SkySettings.TextureMode.CubeMap
                && value instanceof Texture texture && !(texture instanceof TextureCubeMap)) {
            if (!(texture.getKey() instanceof TextureKey original)) {
                throw new IllegalArgumentException("Select a Cubemap texture asset with a texture key.");
            }
            TextureKey key = new TextureKey(original.getName(), original.isFlipY());
            key.setTextureTypeHint(Texture.Type.CubeMap);
            key.setGenerateMips(original.isGenerateMips());
            var assets = owner.getLookup().lookup(ProjectAssetManager.class);
            if (assets == null) {
                SceneApplication app = SceneApplication.getApplication();
                assets = app.getCurrentSceneRequest() == null ? null : app.getCurrentSceneRequest().getManager();
            }
            value = (assets == null ? SceneApplication.getApplication().getAssetManager() : assets).loadTexture(key);
        }
        return value;
    }
}
