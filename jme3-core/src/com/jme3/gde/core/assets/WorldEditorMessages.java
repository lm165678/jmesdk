package com.jme3.gde.core.assets;

/** World UI follows the installed SDK language, including English-only distributions. */
public final class WorldEditorMessages {
    private WorldEditorMessages() {
    }

    public static String text(String key) {
        return SdkMessages.bundle(WorldEditorMessages.class, "WorldEditorMessages").getString(key);
    }
}
