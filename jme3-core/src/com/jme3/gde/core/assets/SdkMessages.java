/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.assets;

import java.util.Locale;
import java.util.ResourceBundle;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/** Resolves editor messages against the language installed for the SDK window system. */
public final class SdkMessages {
    private SdkMessages() {
    }

    /**
     * Load a properties bundle in the owner's package. An English-only SDK must
     * not fall back to the OS language just because a module has a translation.
     */
    public static ResourceBundle bundle(Class<?> owner, String name) {
        ClassLoader platform = Lookup.getDefault().lookup(ClassLoader.class);
        ClassLoader loader = platform == null ? owner.getClassLoader() : platform;
        Locale locale = AnimationEditorMessages.uiLocale(Locale.getDefault(), NbBundle.getBranding(),
                path -> loader.getResource(path) != null);
        return ResourceBundle.getBundle(owner.getPackageName() + "." + name, locale, owner.getClassLoader(),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }
}
