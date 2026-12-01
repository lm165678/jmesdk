package com.jme3.gde.android;

import com.jme3.gde.core.j2seproject.ProjectExtensionProperties;
import javax.swing.JComponent;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.ui.support.ProjectCustomizer;
import org.openide.util.Lookup;

/** Adds Android Gradle export to the desktop game's project properties. */
@ProjectCustomizer.CompositeCategoryProvider.Registration(
        projectType = "org-netbeans-modules-java-j2seproject", category = "Application", position = 400)
public class MobileCompositeProvider implements ProjectCustomizer.CompositeCategoryProvider {
    @Override
    public ProjectCustomizer.Category createCategory(Lookup context) {
        return ProjectCustomizer.Category.create("MobileDeployment", "Android", null);
    }

    @Override
    public JComponent createComponent(ProjectCustomizer.Category category, Lookup context) {
        Project project = context.lookup(Project.class);
        var properties = new ProjectExtensionProperties(project,
                new String[]{"main.class", "src.dir", "mobile.android.package", "mobile.android.enabled", "mobile.android.target"});
        var panel = new MobileCustomizerPanel(category, project, properties);
        category.setOkButtonListener(event -> panel.captureSelection());
        category.setStoreListener(event -> panel.storeSelection());
        return panel;
    }
}
