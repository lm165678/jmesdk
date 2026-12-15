/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.gde.core.assets.SdkMessages;
import java.text.MessageFormat;
import java.util.ResourceBundle;
import javax.swing.JComponent;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.ui.support.ProjectCustomizer;
import org.openide.util.Lookup;

/** Project settings for the game's Vulkan pipeline lists under Render. */
public final class PsoPropertiesPanelProvider implements ProjectCustomizer.CompositeCategoryProvider {
    @Override
    public ProjectCustomizer.Category createCategory(Lookup context) {
        return RenderPropertiesProvider.supports(context) ? RenderPropertiesProvider.Page.PSO.category() : null;
    }

    @Override
    public JComponent createComponent(ProjectCustomizer.Category category, Lookup context) {
        var panel = new PsoPropertiesPanel(category, context.lookup(Project.class));
        category.setOkButtonListener(event -> panel.captureSelection());
        category.setStoreListener(event -> panel.storeSelection());
        return panel;
    }

    static String message(String key, Object... arguments) {
        ResourceBundle bundle = SdkMessages.bundle(PsoPropertiesPanelProvider.class, "Bundle");
        String pattern = bundle.getString(key);
        if (arguments.length == 0) {
            return pattern;
        }
        return new MessageFormat(pattern, bundle.getLocale()).format(arguments);
    }
}
