package com.jme3.gde.materialdefinition.editor;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.function.Predicate;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/** Uses the installed SDK UI language, matching the animation editor's locale rule. */
final class ShaderEditorMessages {
    private static final class Holder {
        private static final ResourceBundle BUNDLE = load();
    }

    private ShaderEditorMessages() {
    }

    static String text(String key, Object... values) {
        String pattern = Holder.BUNDLE.getString(key);
        return values.length == 0 ? pattern : new MessageFormat(pattern, Holder.BUNDLE.getLocale()).format(values);
    }

    private static ResourceBundle load() {
        ClassLoader platform = Lookup.getDefault().lookup(ClassLoader.class);
        if (platform == null) {
            platform = ShaderEditorMessages.class.getClassLoader();
        }
        ClassLoader loader = platform;
        Locale locale = uiLocale(Locale.getDefault(), NbBundle.getBranding(),
                path -> loader.getResource(path) != null);
        return messages(locale);
    }

    static ResourceBundle messages(Locale locale) {
        // English SDKs on Chinese Windows must not fall back to OS Chinese.
        return ResourceBundle.getBundle("com.jme3.gde.materialdefinition.editor.Bundle", locale,
                ShaderEditorMessages.class.getClassLoader(),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    static Locale uiLocale(Locale requested, String branding, Predicate<String> resourceExists) {
        String base = "org/netbeans/core/windows/view/ui/Bundle";
        for (Locale candidate : ResourceBundle.Control.getControl(ResourceBundle.Control.FORMAT_PROPERTIES)
                .getCandidateLocales("SDK", requested)) {
            if (candidate.equals(Locale.ROOT) || candidate.getLanguage().equals("en")) {
                return Locale.ENGLISH;
            }
            String suffix = "_" + candidate + ".properties";
            if (resourceExists.test(base + suffix)) {
                return requested;
            }
            String brand = branding;
            while (brand != null && !brand.isEmpty()) {
                if (resourceExists.test(base + "_" + brand + suffix)) {
                    return requested;
                }
                int split = brand.lastIndexOf('_');
                brand = split < 0 ? null : brand.substring(0, split);
            }
        }
        return Locale.ENGLISH;
    }
}
