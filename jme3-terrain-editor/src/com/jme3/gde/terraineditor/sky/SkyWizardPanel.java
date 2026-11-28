package com.jme3.gde.terraineditor.sky;

import com.jme3.environment.sky.SkySettings;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.properties.TexturePropertyEditor;
import com.jme3.math.ColorRGBA;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.ChangeListener;
import org.openide.WizardDescriptor;
import org.openide.WizardValidationException;
import org.openide.util.HelpCtx;

/**
 * Creates one authored Sky source and its paired EnvironmentLight.
 * 第一步：右键 Add Spatial → Sky，或从 Spawn 拖入 Sky，选择天空模式。
 * 第二步：Texture 默认选择 HDRI；选择 SixFaces 后分别指定六个方向的工程纹理。
 * 第三步：完成后在 Sky/EnvironmentLight 属性中继续编辑，Ctrl+S 保存 J3O。
 * Texture is the creation default. Parameters are collected on EDT; loading,
 * scene attachment and undo/redo use the owning scene thread.
 */
public final class SkyWizardPanel implements WizardDescriptor.ValidatingPanel<WizardDescriptor> {
    private final JPanel panel = new JPanel(new GridBagLayout());
    private final JComboBox<SkySettings.Mode> mode = new JComboBox<>(SkySettings.Mode.values());
    private final JComboBox<SkySettings.TextureMode> textureMode = new JComboBox<>(SkySettings.TextureMode.values());
    private final JTextField[] textures = new JTextField[7];
    private final Component[][] textureRows = new Component[7][];
    private final JSpinner red = number(.2, 0, 100000, .05);
    private final JSpinner green = number(.4, 0, 100000, .05);
    private final JSpinner blue = number(.8, 0, 100000, .05);
    private final JSpinner turbidity = number(2, 1, 10, .1);
    private final JSpinner elevation = number(35, -10, 90, 1);
    private final JComboBox<SkySettings.SunMode> sunMode = new JComboBox<>(new SkySettings.SunMode[]{
        SkySettings.SunMode.Automatic, SkySettings.SunMode.Manual});
    private final java.util.List<Component> colorFields = new java.util.ArrayList<>();
    private final java.util.List<Component> atmosphereFields = new java.util.ArrayList<>();
    private final ProjectAssetManager assets;
    private int row;

    public SkyWizardPanel(ProjectAssetManager assets) {
        this.assets = assets;
        panel.setName("Sky");
        mode.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                    int index, boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                if (value instanceof SkySettings.Mode skyMode) {
                    setText(switch (skyMode) {
                        case SolidColor -> "Solid color";
                        case Texture -> "Texture";
                        case Procedural -> "Preetham procedural sky";
                        case PhysicalAtmosphere -> "Hillaire physical atmosphere";
                    });
                }
                return this;
            }
        });
        mode.setSelectedItem(SkySettings.Mode.Texture);
        addRow("Sky mode", mode);
        addRow("Texture layout", textureMode);
        String[] names = {"HDRI / Cubemap", "+X", "-X", "+Y (top)", "-Y (bottom)", "+Z", "-Z"};
        for (int i = 0; i < textures.length; i++) {
            textures[i] = new JTextField(28);
            JButton browse = new JButton("Browse...");
            final int index = i;
            browse.addActionListener(event -> browse(index));
            JPanel input = new JPanel(new java.awt.BorderLayout(6, 0));
            input.add(textures[i], java.awt.BorderLayout.CENTER);
            input.add(browse, java.awt.BorderLayout.EAST);
            textureRows[i] = addRow(names[i], input);
        }
        java.util.Collections.addAll(colorFields, addRow("Linear red", red));
        java.util.Collections.addAll(colorFields, addRow("Linear green", green));
        java.util.Collections.addAll(colorFields, addRow("Linear blue", blue));
        java.util.Collections.addAll(atmosphereFields, addRow("Turbidity", turbidity));
        java.util.Collections.addAll(atmosphereFields, addRow("Sun binding", sunMode));
        java.util.Collections.addAll(atmosphereFields, addRow("Sun elevation (degrees)", elevation));
        mode.addActionListener(event -> updateFields());
        textureMode.addActionListener(event -> updateFields());
        sunMode.addActionListener(event -> updateFields());
        updateFields();
    }

    private static JSpinner number(double value, double min, double max, double step) {
        return new JSpinner(new SpinnerNumberModel(value, min, max, step));
    }

    private Component[] addRow(String name, Component input) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row++;
        constraints.insets = new Insets(4, 4, 4, 4);
        constraints.anchor = GridBagConstraints.WEST;
        JLabel label = new JLabel(name);
        label.setLabelFor(input);
        panel.add(label, constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        panel.add(input, constraints);
        return new Component[]{label, input};
    }

    private void browse(int index) {
        TexturePropertyEditor editor = new TexturePropertyEditor(assets);
        editor.setAsText(textures[index].getText());
        java.awt.Dialog dialog = (java.awt.Dialog) editor.getCustomEditor();
        dialog.setVisible(true);
        if (editor.getAsText() != null) {
            textures[index].setText(editor.getAsText());
        }
    }

    private void updateFields() {
        boolean textured = mode.getSelectedItem() == SkySettings.Mode.Texture;
        textureMode.setEnabled(textured);
        boolean six = textureMode.getSelectedItem() == SkySettings.TextureMode.SixFaces;
        for (int i = 0; i < textureRows.length; i++) {
            for (Component component : textureRows[i]) {
                component.setVisible(textured && (six ? i > 0 : i == 0));
            }
        }
        for (Component component : colorFields) {
            component.setVisible(mode.getSelectedItem() == SkySettings.Mode.SolidColor);
        }
        for (Component component : atmosphereFields) {
            component.setVisible(!textured && mode.getSelectedItem() != SkySettings.Mode.SolidColor);
        }
        elevation.setEnabled(sunMode.getSelectedItem() == SkySettings.SunMode.Manual);
        panel.revalidate();
        panel.repaint();
    }

    @Override
    public void validate() throws WizardValidationException {
        try {
            value(red);
            value(green);
            value(blue);
            value(turbidity);
            value(elevation);
        } catch (IllegalArgumentException error) {
            throw new WizardValidationException(panel, error.getMessage(), null);
        }
        if (mode.getSelectedItem() == SkySettings.Mode.Texture) {
            boolean six = textureMode.getSelectedItem() == SkySettings.TextureMode.SixFaces;
            for (int i = six ? 1 : 0; i < (six ? textures.length : 1); i++) {
                String key = textures[i].getText().trim();
                if (key.isEmpty() || key.contains("..") || key.startsWith("/") || key.contains(":")) {
                    throw new WizardValidationException(textures[i], "Select a texture inside the project assets.", null);
                }
            }
        }
    }

    @Override
    public void storeSettings(WizardDescriptor settings) {
        String[] keys = java.util.Arrays.stream(textures).map(field -> field.getText().trim()).toArray(String[]::new);
        ColorRGBA color = new ColorRGBA(value(red), value(green), value(blue), 1);
        settings.putProperty("skyCreation", new SkyCreationOptions((SkySettings.Mode) mode.getSelectedItem(),
                (SkySettings.TextureMode) textureMode.getSelectedItem(), keys, color, value(turbidity), value(elevation),
                (SkySettings.SunMode) sunMode.getSelectedItem()));
    }

    private static float value(JSpinner field) {
        try {
            field.commitEdit();
        } catch (java.text.ParseException error) {
            throw new IllegalArgumentException("Invalid numeric sky parameter", error);
        }
        return ((Number) field.getValue()).floatValue();
    }

    @Override
    public Component getComponent() {
        return panel;
    }

    @Override
    public HelpCtx getHelp() {
        return HelpCtx.DEFAULT_HELP;
    }

    @Override
    public boolean isValid() {
        return true;
    }

    @Override
    public void addChangeListener(ChangeListener listener) {
    }

    @Override
    public void removeChangeListener(ChangeListener listener) {
    }

    @Override
    public void readSettings(WizardDescriptor settings) {
    }
}
