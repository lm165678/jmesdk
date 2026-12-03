package com.jme3.gde.core.assets;

import java.util.Locale;
import java.util.ResourceBundle;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/** World UI follows the installed SDK language, including English-only distributions. */
public final class WorldEditorMessages {
    private WorldEditorMessages() {
    }

    public static String text(String key) {
        ClassLoader platform = Lookup.getDefault().lookup(ClassLoader.class);
        ClassLoader loader = platform == null ? WorldEditorMessages.class.getClassLoader() : platform;
        Locale locale = AnimationEditorMessages.uiLocale(Locale.getDefault(), NbBundle.getBranding(),
                path -> loader.getResource(path) != null);
        return ResourceBundle.getBundle("com.jme3.gde.core.assets.WorldEditorMessages", locale,
                WorldEditorMessages.class.getClassLoader(),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)).getString(key);
    }
}
