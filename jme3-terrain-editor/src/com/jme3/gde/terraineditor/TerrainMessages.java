package com.jme3.gde.terraineditor;

import java.util.Locale;
import java.util.ResourceBundle;
import java.util.function.Predicate;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/** Uses installed SDK UI translations, including English-only SDKs on Chinese Windows. */
final class TerrainMessages {
    private TerrainMessages() {
    }

    static String text(String key) {
        ClassLoader loader = Lookup.getDefault().lookup(ClassLoader.class);
        if (loader == null) {
            loader = TerrainMessages.class.getClassLoader();
        }
        ClassLoader platform = loader;
        Locale locale = uiLocale(Locale.getDefault(), NbBundle.getBranding(),
                path -> platform.getResource(path) != null);
        return ResourceBundle.getBundle("com.jme3.gde.terraineditor.TerrainMessages", locale,
                TerrainMessages.class.getClassLoader(),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)).getString(key);
    }

    static Locale uiLocale(Locale requested, String branding, Predicate<String> exists) {
        String base = "org/netbeans/core/windows/view/ui/Bundle";
        for (Locale candidate : ResourceBundle.Control.getControl(ResourceBundle.Control.FORMAT_PROPERTIES)
                .getCandidateLocales("SDK", requested)) {
            if (candidate.equals(Locale.ROOT) || candidate.getLanguage().equals("en")) {
                return Locale.ENGLISH;
            }
            String suffix = "_" + candidate + ".properties";
            if (exists.test(base + suffix)) {
                return requested;
            }
            String brand = branding;
            while (brand != null && !brand.isEmpty()) {
                if (exists.test(base + "_" + brand + suffix)) {
                    return requested;
                }
                int split = brand.lastIndexOf('_');
                brand = split < 0 ? null : brand.substring(0, split);
            }
        }
        return Locale.ENGLISH;
    }
}
