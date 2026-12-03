package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import java.awt.Component;
import java.nio.file.*;
import javax.swing.*;
import javax.swing.event.ChangeListener;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.ui.templates.support.Templates;
import org.openide.WizardDescriptor;
import org.openide.filesystems.*;
import org.openide.util.*;
import org.openide.util.lookup.Lookups;

/** Real NetBeans target chooser for a project without Java source groups. */
public final class WorldCreationLocationSmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory(Path.of(args[0]), "world-location-");
        LocalFileSystem filesystem = new LocalFileSystem();
        filesystem.setRootDirectory(directory.toFile());
        FileObject root = filesystem.getRoot();
        FileObject assets = root.createFolder("assets");
        FileObject scenes = assets.createFolder("Scenes");
        FileObject template = root.createData("World.template");
        template.setAttribute("template", true);
        ProjectAssetManager manager = new ProjectAssetManager(assets);
        Project project = new Project() {
            public FileObject getProjectDirectory() {
                return root;
            }
            public Lookup getLookup() {
                return Lookups.fixed(manager);
            }
        };
        WizardDescriptor[] descriptor = new WizardDescriptor[1];
        CreateWorldWizardIterator[] state = new CreateWorldWizardIterator[1];
        SwingUtilities.invokeAndWait(() -> {
            org.openide.loaders.TemplateWizard wizard = new org.openide.loaders.TemplateWizard();
            try {
                wizard.setTemplate(org.openide.loaders.DataObject.find(template));
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
            wizard.putProperty("project", project);
            wizard.putProperty("template", template);
            Templates.setTargetFolder(wizard, scenes);
            Templates.setTargetName(wizard, "World");
            CreateWorldWizardIterator iterator = new CreateWorldWizardIterator();
            iterator.initialize(wizard);
            iterator.current().readSettings(wizard);
            descriptor[0] = wizard;
            state[0] = iterator;
        });
        // NetBeans initializes its target chooser asynchronously after readSettings.
        long deadline = System.nanoTime() + 5_000_000_000L;
        boolean[] ready = {false};
        while (!ready[0] && System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> ready[0] = !text(state[0].current().getComponent()).isEmpty());
            if (!ready[0]) {
                Thread.sleep(25);
            }
        }
        SwingUtilities.invokeAndWait(() -> {
            WizardDescriptor wizard = descriptor[0];
            CreateWorldWizardIterator iterator = state[0];
            enterName(iterator.current().getComponent());
            check(iterator.current().isValid(), "Name/location panel rejects the Assets source group: " + iterator.current().getClass().getName() + " component=" + iterator.current().getComponent().getClass().getName() + " text=" + text(iterator.current().getComponent()) + " error=" + wizard.getProperty(WizardDescriptor.PROP_ERROR_MESSAGE));
            check(!text(iterator.current().getComponent()).contains("No source folders"), "Empty source-folder error is still visible");
            iterator.current().storeSettings(wizard);
            check(Templates.getTargetFolder(wizard) == scenes, "Selected asset folder was lost");
            iterator.nextPanel();
            iterator.current().readSettings(wizard);
            check(iterator.current().isValid(), "World settings panel invalid");
            var group = CreateWorldWizardIterator.assetSourceGroup(assets);
            check(group.contains(scenes) && !group.contains(root), "Target chooser escapes Assets");
            iterator.uninitialize(wizard);
            System.out.println("WORLD_CREATION_LOCATION_PASS real-target-chooser no-java-sources next-panel asset-boundary");
        });
    }
    private static boolean enterName(Component component) {
        if (component instanceof JTextField field && field.isEditable()) {
            field.setText("World");
            return true;
        }
        if (component instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) {
                if (enterName(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String text(Component component) {
        String value = component instanceof JLabel label ? label.getText() : component instanceof JTextField field ? " [FIELD:" + field.getText() + "] " : "";
        if (component instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) {
                value += text(child);
            }
        }
        return value;
    }
    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
