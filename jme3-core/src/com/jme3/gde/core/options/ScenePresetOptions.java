package com.jme3.gde.core.options;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import org.netbeans.spi.options.OptionsPanelController;
import org.openide.util.HelpCtx;
import org.openide.util.Lookup;
import org.openide.util.NbBundle.Messages;

/**
 * SDK authoring presets.
 *
 * <p>第一步：打开 Tools → Options → jME Presets。新场景天空默认勾选。</p>
 * <p>第二步：Apply 后选择 New File → Scene → Empty jME3 Scene，新 J3O 会保存
 * Preetham Sky 及与它配对的 EnvironmentLight。</p>
 * <p>第三步：取消勾选并 Apply，随后创建的场景使用原始空场景模板。</p>
 */
@OptionsPanelController.TopLevelRegistration(id = "JmePresets",
        categoryName = "#JmePresets_Name",
        iconBase = "com/jme3/gde/core/options/jme-presets.png",
        keywords = "#JmePresets_Keywords", keywordsCategory = "JmePresets")
@Messages({
    "JmePresets_Name=jME Presets",
    "JmePresets_Keywords=jME presets, scene, sky, Preetham, environment light",
    "JmePresets_NewScenes=New scenes",
    "JmePresets_AddSky=Add Preetham procedural sky and environment light"
})
public final class ScenePresetOptions extends OptionsPanelController {
    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    private JPanel panel;
    private JCheckBox addSky;
    private volatile boolean selected = ScenePresetPreferences.addSkyToNewScenes();

    @Override
    public void update() {
        getComponent(Lookup.EMPTY);
        selected = ScenePresetPreferences.addSkyToNewScenes();
        addSky.setSelected(selected);
    }

    @Override
    public void applyChanges() {
        ScenePresetPreferences.setAddSkyToNewScenes(selected);
    }

    @Override
    public void cancel() {
        update();
    }

    @Override
    public boolean isValid() {
        return true;
    }

    @Override
    public boolean isChanged() {
        return selected != ScenePresetPreferences.addSkyToNewScenes();
    }

    @Override
    public JComponent getComponent(Lookup lookup) {
        if (panel == null) {
            selected = ScenePresetPreferences.addSkyToNewScenes();
            addSky = new JCheckBox(Bundle.JmePresets_AddSky(), selected);
            addSky.addActionListener(event -> {
                boolean wasChanged = isChanged();
                selected = addSky.isSelected();
                changes.firePropertyChange(PROP_CHANGED, wasChanged, isChanged());
            });

            JPanel newScenes = new JPanel(new GridLayout(0, 1));
            newScenes.setBorder(BorderFactory.createTitledBorder(Bundle.JmePresets_NewScenes()));
            newScenes.add(addSky);

            panel = new JPanel(new BorderLayout());
            panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            panel.add(newScenes, BorderLayout.NORTH);
        }
        return panel;
    }

    @Override
    public HelpCtx getHelpCtx() {
        return HelpCtx.DEFAULT_HELP;
    }

    @Override
    public void addPropertyChangeListener(PropertyChangeListener listener) {
        changes.addPropertyChangeListener(listener);
    }

    @Override
    public void removePropertyChangeListener(PropertyChangeListener listener) {
        changes.removePropertyChangeListener(listener);
    }
}
