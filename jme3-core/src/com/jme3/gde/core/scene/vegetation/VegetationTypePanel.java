package com.jme3.gde.core.scene.vegetation;

import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.scene.vegetation.VegetationType;
import java.awt.GridLayout;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;

/**
 * Shared create/edit form with explicit units; collision defaults to off for old
 * assets. 第一步：添加或拖入干净的 J3O；第二步：选择独立碰撞；第三步：确认并刷实例。
 * Editing this policy affects subsequent strokes, never silently changes old instances.
 */
final class VegetationTypePanel extends JPanel {
    private final VegetationType source;
    private final JTextField name;
    private final JTextField tag;
    private final JSpinner density;
    private final JSpinner spacing;
    private final JSpinner minScale;
    private final JSpinner maxScale;
    private final JSpinner minSlope;
    private final JSpinner maxSlope;
    private final JSpinner minHeight;
    private final JSpinner maxHeight;
    private final JCheckBox align;
    private final JCheckBox terrain;
    private final JCheckBox meshes;
    private final JCheckBox collisions;

    VegetationTypePanel(VegetationType source) {
        this(source, false);
    }

    VegetationTypePanel(VegetationType source, boolean direct) {
        super(new GridLayout(0, 2, 12, 10));
        this.source = source;
        name = new JTextField(source.getName(), 20);
        tag = new JTextField(source.getSurfaceTag(), 20);
        density = spinner(source.getDensity(), .000001, 1000, .01);
        spacing = spinner(source.getMinimumSpacing(), .01, 100_000, .1);
        minScale = spinner(source.getMinimumScale(), .001, 100_000, .05);
        maxScale = spinner(source.getMaximumScale(), .001, 100_000, .05);
        minSlope = spinner(source.getMinimumSlope(), 0, 90, 1);
        maxSlope = spinner(source.getMaximumSlope(), 0, 90, 1);
        minHeight = spinner(source.getMinimumHeight(), -1_000_000, 1_000_000, 1);
        maxHeight = spinner(source.getMaximumHeight(), -1_000_000, 1_000_000, 1);
        align = new JCheckBox("", source.isAlignToNormal());
        terrain = new JCheckBox("", source.isTerrainSurfaces());
        meshes = new JCheckBox("", source.isMeshSurfaces());
        collisions = new JCheckBox("", source.isCollisionEnabled());
        if (direct) {
            collisions.setSelected(false);
            collisions.setEnabled(false);
        }
        collisions.setToolTipText(WorldEditorMessages.text("vegetationCollisionHint"));
        add("vegetationTypeName", name);
        JLabel model = new JLabel(direct ? WorldEditorMessages.text("fastDirect") : source.getModel());
        model.setToolTipText(source.getModel());
        add("vegetationModel", model);
        add("vegetationDensity", density);
        add("vegetationSpacing", spacing);
        add("vegetationMinScale", minScale);
        add("vegetationMaxScale", maxScale);
        add("vegetationMinSlope", minSlope);
        add("vegetationMaxSlope", maxSlope);
        add("vegetationMinHeight", minHeight);
        add("vegetationMaxHeight", maxHeight);
        add("vegetationCollisions", collisions);
        add("vegetationAlign", align);
        add("vegetationTerrainSurfaces", terrain);
        add("vegetationMeshSurfaces", meshes);
        add("vegetationSurfaceTag", tag);
    }

    VegetationType value() throws java.text.ParseException {
        for (JSpinner spinner : new JSpinner[]{density, spacing, minScale, maxScale, minSlope, maxSlope, minHeight, maxHeight}) {
            spinner.commitEdit();
        }
        return source.withName(name.getText().strip()).withSettings(value(density), value(spacing), value(minScale), value(maxScale),
                value(minSlope), value(maxSlope), value(minHeight), value(maxHeight), align.isSelected(), terrain.isSelected(), meshes.isSelected(), tag.getText().strip()).withCollisionEnabled(collisions.isSelected());
    }

    private void add(String key, javax.swing.JComponent component) {
        JLabel label = new JLabel(WorldEditorMessages.text(key));
        label.setLabelFor(component);
        component.setMinimumSize(new java.awt.Dimension(64, 24));
        add(label);
        add(component);
    }

    private static JSpinner spinner(double value, double minimum, double maximum, double step) {
        return new JSpinner(new SpinnerNumberModel(value, minimum, maximum, step));
    }

    private static float value(JSpinner spinner) {
        return ((Number) spinner.getValue()).floatValue();
    }
}
