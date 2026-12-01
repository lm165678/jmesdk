package com.jme3.gde.core.options;

import java.util.prefs.Preferences;
import org.openide.util.NbPreferences;

/** Saved SDK presets shared with modules that create scene assets. */
public final class ScenePresetPreferences {
    private static final String ADD_SKY = "newSceneAddSky";

    private ScenePresetPreferences() {
    }

    /**
     * Returns whether newly created empty scenes include a Preetham sky and its
     * environment light. The setting defaults to enabled.
     *
     * @return the value applied in Tools > Options > jME Presets
     */
    public static boolean addSkyToNewScenes() {
        return preferences().getBoolean(ADD_SKY, true);
    }

    static void setAddSkyToNewScenes(boolean selected) {
        preferences().putBoolean(ADD_SKY, selected);
    }

    private static Preferences preferences() {
        return NbPreferences.forModule(ScenePresetPreferences.class).node("presets");
    }
}
