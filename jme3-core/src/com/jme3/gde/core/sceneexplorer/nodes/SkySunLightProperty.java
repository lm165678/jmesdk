package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.environment.sky.SkySettings;
import com.jme3.gde.core.properties.SceneExplorerProperty;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.light.DirectionalLight;
import com.jme3.scene.Spatial;
import java.awt.BorderLayout;
import java.awt.Component;
import java.beans.PropertyEditor;
import java.beans.PropertyEditorSupport;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** A sun binding is an object reference; property snapshots must never clone it. */
@SuppressWarnings({"rawtypes", "unchecked"})
final class SkySunLightProperty extends SceneExplorerProperty {
    private final AbstractSceneExplorerNode owner;

    SkySunLightProperty(SkySettings settings, AbstractSceneExplorerNode owner) throws NoSuchMethodException {
        super(settings, DirectionalLight.class, "getSunLight", owner.isReadOnly() ? null : "setSunLight", owner);
        this.owner = owner;
        setName("Sun light");
        setShortDescription("Select the exact directional light; duplicate names remain separate choices.");
    }

    @Override
    protected Object duplicateObject(Object value) {
        return value;
    }

    @Override
    public PropertyEditor getPropertyEditor() {
        return new ReferenceEditor(owner);
    }

    private record Choice(DirectionalLight light, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final class ReferenceEditor extends PropertyEditorSupport {
        private final AbstractSceneExplorerNode owner;

        ReferenceEditor(AbstractSceneExplorerNode owner) {
            this.owner = owner;
        }

        @Override
        public String getAsText() {
            return getValue() instanceof DirectionalLight light ? String.valueOf(light.getName()) : "None";
        }

        @Override
        public void setAsText(String text) {
            if ("None".equals(text)) {
                setValue(null);
            } else if (!getAsText().equals(text)) {
                throw new IllegalArgumentException("Use the sun light picker to select a directional light.");
            }
        }

        @Override
        public boolean supportsCustomEditor() {
            return true;
        }

        @Override
        public Component getCustomEditor() {
            JPanel panel = new JPanel(new BorderLayout(6, 6));
            JLabel status = new JLabel("Loading scene directional lights...");
            JComboBox<Choice> choices = new JComboBox<>();
            choices.setEnabled(false);
            panel.add(status, BorderLayout.NORTH);
            panel.add(choices, BorderLayout.CENTER);
            SceneApplication app = SceneApplication.getApplication();
            app.enqueue(() -> {
                Spatial scope = app.getCurrentSceneRequest() == null ? owner.getLookup().lookup(Spatial.class)
                        : app.getCurrentSceneRequest().getRootNode();
                if (app.getCurrentSceneRequest() == null && scope != null) {
                    while (scope.getParent() != null && scope.getParent() != app.getRootNode()) {
                        scope = scope.getParent();
                    }
                }
                List<Choice> found = new ArrayList<>();
                found.add(new Choice(null, "None"));
                Set<DirectionalLight> seen = Collections.newSetFromMap(new IdentityHashMap<>());
                if (scope != null) {
                    scope.depthFirstTraversal(spatial -> {
                        for (var candidate : spatial.getLocalLightList()) {
                            if (candidate instanceof DirectionalLight light && seen.add(light)) {
                                found.add(new Choice(light, found.size() + ": " + light.getName()
                                        + " (" + spatial.getName() + ")" + (light.isEnabled() ? "" : " [disabled]")));
                            }
                        }
                    });
                }
                java.awt.EventQueue.invokeLater(() -> {
                    for (Choice choice : found) {
                        choices.addItem(choice);
                        if (choice.light() == getValue()) {
                            choices.setSelectedItem(choice);
                        }
                    }
                    status.setText("Directional light in this scene");
                    choices.setEnabled(true);
                    choices.addActionListener(event -> setValue(((Choice) choices.getSelectedItem()).light()));
                });
                return null;
            });
            return panel;
        }
    }
}
