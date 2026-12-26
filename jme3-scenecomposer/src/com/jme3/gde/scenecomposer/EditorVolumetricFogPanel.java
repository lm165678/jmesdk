package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.gde.core.util.InspectorColumns;
import com.jme3.math.ColorRGBA;
import com.jme3.post.WorldSettings;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.GridLayout;
import java.text.ParseException;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import org.openide.util.Lookup;

/**
 * 第一步：打开场景，在 SceneComposer 展开 Volumetric Fog 并勾选 Enabled（默认关闭）。
 * 第二步：设置 Grid pixel size 和 Depth slices，例如 8 和 64，点击 Apply。
 * 设回 0 和 48 恢复默认分辨率。Density 为 0 时仍可在 Spawn 添加局部雾。
 * 第三步：选择散射颜色并确认，预览立即更新。取消不修改颜色，其他待编辑参数仍需 Apply。
 * 第四步：保存 J3O。取消勾选立即恢复以前的渲染，重新勾选沿用已保存的雾参数。
 * Apply 和 Restore defaults 均可一次撤销。场景修改由预览渲染线程执行。
 */
final class EditorVolumetricFogPanel extends JPanel implements SceneListener {
    private static final Settings DEFAULTS = Settings.read(new WorldSettings());

    private final JCheckBox enabled = new JCheckBox("Enabled");
    private final JSpinner density = spinner(DEFAULTS.density(), 0d, null, 0.005d, "0.######");
    private final JSpinner falloff = spinner(DEFAULTS.falloff(), 0d, null, 0.01d, "0.######");
    private final JSpinner height = spinner(DEFAULTS.height(), null, null, 0.25d, "0.######");
    private final JSpinner distance = spinner(DEFAULTS.distance(), 0.01d, null, 5d, "0.######");
    private final JSpinner gridPixelSize = new JSpinner(new SpinnerNumberModel(DEFAULTS.gridPixelSize(), 0, 64, 1));
    private final JSpinner depthSlices = new JSpinner(new SpinnerNumberModel(DEFAULTS.depthSlices(), 8, 128, 1));
    private final JSpinner anisotropy = spinner(DEFAULTS.anisotropy(), -0.95d, 0.95d, 0.05d, "0.##");
    private final JButton colorPicker = new JButton("Choose…");
    private final JButton defaults = new JButton("Restore defaults");
    private final JButton apply = new JButton("Apply");
    private ColorRGBA color = ColorRGBA.White.clone();
    private SceneRequest scene;

    EditorVolumetricFogPanel() {
        super(new GridLayout(0, 2, 4, 4));
        add(enabled);
        add(new JLabel());
        addField("Density", density, "Global fog per world unit. Set to 0 for local Fog Volumes only.");
        addField("Height falloff", falloff, "Decrease the global density with height above Base height. 0 gives uniform density.");
        addField("Base height", height, "World Y coordinate for the entered global density.");
        addField("Max distance", distance, "Reduce the distance to concentrate volume samples near the camera.");
        addField("Grid pixel size", gridPixelSize,
                "0 = automatic (default). 1 to 64 pixels per cell, at most 512 cells per axis. Smaller costs more.");
        addField("Depth slices", depthSlices,
                "8 to 128 slices over Max distance. More slices use more GPU time and memory. Default 48.");
        addField("Anisotropy", anisotropy, "0 scatters evenly. Positive values emphasize light travelling towards the camera.");
        JLabel scatteringColor = new JLabel("Scattering color");
        scatteringColor.setLabelFor(colorPicker);
        add(scatteringColor);
        add(colorPicker);
        add(defaults);
        add(apply);
        InspectorColumns.install(this, "scene.volumetricFog");
        enabled.addActionListener(event -> applyFields());
        apply.addActionListener(event -> applyFields());
        defaults.addActionListener(event -> submit(settings -> DEFAULTS));
        colorPicker.addActionListener(event -> chooseColor());
        showSettings(DEFAULTS, false);
    }

    private void addField(String name, JSpinner input, String tooltip) {
        JLabel label = new JLabel(name);
        label.setLabelFor(input);
        label.setToolTipText(tooltip);
        input.setToolTipText(tooltip);
        add(label);
        add(input);
    }

    private static JSpinner spinner(double initial, Double minimum, Double maximum, double step, String pattern) {
        JSpinner input = new JSpinner(new SpinnerNumberModel(Double.valueOf(initial), minimum, maximum, Double.valueOf(step)));
        input.setEditor(new JSpinner.NumberEditor(input, pattern));
        return input;
    }

    private void chooseColor() {
        SceneRequest request = scene;
        Color chosen = JColorChooser.showDialog(this, "Volumetric fog scattering color", swatch(color));
        if (request == scene) {
            acceptColor(chosen);
        }
    }

    void acceptColor(Color chosen) {
        if (scene != null && chosen != null && !chosen.equals(swatch(color))) {
            color = new ColorRGBA().setAsSrgb(chosen.getRed() / 255f, chosen.getGreen() / 255f,
                    chosen.getBlue() / 255f, 1f);
            colorPicker.setBackground(chosen);
            ColorRGBA selected = color.clone();
            submit(settings -> settings.withColor(selected), true);
        }
    }

    private static Color swatch(ColorRGBA color) {
        ColorRGBA display = color.getAsSrgb();
        display.clamp();
        return new Color(display.r, display.g, display.b);
    }

    private void applyFields() {
        try {
            gridPixelSize.commitEdit();
            depthSlices.commitEdit();
            Settings values = new Settings(enabled.isSelected(), value(density), value(falloff), value(height),
                    value(distance), (Integer) gridPixelSize.getValue(), (Integer) depthSlices.getValue(),
                    value(anisotropy), color.clone());
            // Use exactly the engine's validation before enqueueing any scene edit.
            values.write(new WorldSettings());
            submit(settings -> values);
        } catch (ParseException | IllegalArgumentException invalid) {
            JOptionPane.showMessageDialog(this, "Enter valid finite volumetric fog values.",
                    "Volumetric Fog", JOptionPane.WARNING_MESSAGE);
            refresh();
        }
    }

    private static float value(JSpinner input) throws ParseException {
        input.commitEdit();
        return ((Number) input.getValue()).floatValue();
    }

    private void submit(java.util.function.UnaryOperator<Settings> update) {
        submit(update, false);
    }

    private void submit(java.util.function.UnaryOperator<Settings> update, boolean colorOnly) {
        SceneRequest request = scene;
        if (request == null) {
            return;
        }
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            if (app.getCurrentSceneRequest() != request || !isEditable(request)) {
                return null;
            }
            var root = request.getRootNode();
            WorldSettings world = root.getControl(WorldSettings.class);
            Settings before = world == null ? DEFAULTS : Settings.read(world);
            Settings after = update.apply(before);
            if (!after.equals(before)) {
                if (world == null) {
                    world = new WorldSettings();
                    world.setDisplayOutput(WorldSettings.DisplayOutput.Application);
                    root.addControl(world);
                }
                WorldSettings editedWorld = world;
                after.write(editedWorld);
                Lookup.getDefault().lookup(SceneUndoRedoManager.class).addEdit(this, new AbstractUndoableSceneEdit() {
                    @Override
                    public void sceneUndo() {
                        before.write(editedWorld);
                    }

                    @Override
                    public void sceneRedo() {
                        after.write(editedWorld);
                    }

                    @Override
                    public void awtUndo() {
                        changed(request, before, colorOnly);
                    }

                    @Override
                    public void awtRedo() {
                        changed(request, after, colorOnly);
                    }
                });
                EventQueue.invokeLater(() -> changed(request, after, colorOnly));
            } else {
                EventQueue.invokeLater(() -> updateDisplayed(request, after, colorOnly));
            }
            return null;
        });
    }

    private void changed(SceneRequest request, Settings settings, boolean colorOnly) {
        request.getDataObject().setModified(true);
        updateDisplayed(request, settings, colorOnly);
    }

    private void updateDisplayed(SceneRequest request, Settings settings, boolean colorOnly) {
        if (scene == request && isDisplayable()) {
            if (colorOnly) {
                // A color edit must not commit or discard text waiting for Apply.
                showColor(settings);
            } else {
                showSettings(settings, true);
            }
        }
    }

    private void showSettings(Settings settings, boolean editable) {
        enabled.setSelected(settings.enabled());
        density.setValue((double) settings.density());
        falloff.setValue((double) settings.falloff());
        height.setValue((double) settings.height());
        distance.setValue((double) settings.distance());
        gridPixelSize.setValue(settings.gridPixelSize());
        depthSlices.setValue(settings.depthSlices());
        anisotropy.setValue((double) settings.anisotropy());
        showColor(settings);
        for (var control : new java.awt.Component[]{enabled, density, falloff, height, distance, anisotropy,
                gridPixelSize, depthSlices, colorPicker, apply, defaults}) {
            control.setEnabled(editable);
        }
    }

    private void showColor(Settings settings) {
        color = settings.color().clone();
        colorPicker.setBackground(swatch(color));
    }

    private static boolean isEditable(SceneRequest request) {
        return request != null && request.getRootNode() != null && request.getDataObject() != null
                && request.getJmeNode() != null && !request.getJmeNode().isReadOnly();
    }

    private void refresh() {
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            SceneRequest request = app.getCurrentSceneRequest();
            boolean editable = isEditable(request);
            WorldSettings world = request == null || request.getRootNode() == null
                    ? null : request.getRootNode().getControl(WorldSettings.class);
            Settings settings = world == null ? DEFAULTS : Settings.read(world);
            EventQueue.invokeLater(() -> {
                if (isDisplayable() && request == app.getCurrentSceneRequest()) {
                    scene = editable ? request : null;
                    showSettings(settings, editable);
                }
            });
            return null;
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        SceneApplication.getApplication().addSceneListener(this);
        refresh();
    }

    @Override
    public void removeNotify() {
        SceneApplication.getApplication().removeSceneListener(this);
        scene = null;
        super.removeNotify();
    }

    @Override
    public void sceneOpened(SceneRequest request) {
        refresh();
    }

    @Override
    public void sceneClosed(SceneRequest request) {
        refresh();
    }

    @Override
    public void previewCreated(PreviewRequest request) {
    }

    private record Settings(boolean enabled, float density, float falloff, float height, float distance,
                            int gridPixelSize, int depthSlices, float anisotropy, ColorRGBA color) {
        private static Settings read(WorldSettings world) {
            return new Settings(world.isVolumetricFogEnabled(), world.getVolumetricFogDensity(),
                    world.getVolumetricFogHeightFalloff(), world.getVolumetricFogBaseHeight(),
                    world.getVolumetricFogMaxDistance(), world.getVolumetricFogGridPixelSize(),
                    world.getVolumetricFogGridSizeZ(), world.getVolumetricFogAnisotropy(),
                    world.getVolumetricFogColor().clone());
        }

        private Settings withColor(ColorRGBA value) {
            return new Settings(enabled, density, falloff, height, distance, gridPixelSize, depthSlices,
                    anisotropy, value);
        }

        private void write(WorldSettings world) {
            world.setVolumetricFogDensity(density);
            world.setVolumetricFogHeightFalloff(falloff);
            world.setVolumetricFogBaseHeight(height);
            world.setVolumetricFogMaxDistance(distance);
            world.setVolumetricFogGridPixelSize(gridPixelSize);
            world.setVolumetricFogGridSizeZ(depthSlices);
            world.setVolumetricFogAnisotropy(anisotropy);
            world.setVolumetricFogColor(color);
            world.setVolumetricFogEnabled(enabled);
        }
    }
}
