package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.util.InspectorColumns;
import com.jme3.post.WorldSettings;
import com.jme3.renderer.gpuscene.GpuScenePipeline;
import java.awt.EventQueue;
import java.util.Arrays;
import java.util.StringJoiner;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

/**
 * 第一步：在 SceneComposer 的 GPU Scene LOD 填写由大到小的像素直径。
 * 第二步：点击 Apply 预览并保存 J3O。游戏挂载场景后自动读取阈值。
 * 第三步：勾选 Override scale 并输入 1.25，可提前切换低模。取消勾选恢复继承。
 * 第四步：点击 Use defaults 清除像素阈值和倍率覆盖，应用后保存 J3O。
 */
final class EditorGpuLodPanel extends JPanel implements SceneListener {
    private final JTextField pixels = new JTextField(16);
    private final JCheckBox override = new JCheckBox("Override scale");
    private final JTextField scale = new JTextField(7);
    private boolean inheritedPixels;
    private final JButton apply = new JButton("Apply");
    private final JButton defaults = new JButton("Use defaults");
    private SceneRequest scene;

    EditorGpuLodPanel() {
        add(new JLabel("Screen diameter (px)"));
        add(pixels);
        add(override);
        add(scale);
        override.setToolTipText("Override the inherited LOD Threshold Scale for this scene only.");
        scale.setToolTipText("1 uses original thresholds. 1.25 switches at 100 px instead of 80 px.");
        add(defaults);
        add(apply);
        pixels.setToolTipText("Up to seven positive, decreasing values. Separate them with commas.");
        InspectorColumns.install(this, "scene.gpuLod");
        apply.addActionListener(event -> applyText());
        pixels.addActionListener(event -> applyText());
        override.addActionListener(event -> {
            scale.setEnabled(override.isSelected());
            if (override.isSelected() && scale.getText().isBlank()) {
                scale.setText("1.0");
            }
        });
        scale.addActionListener(event -> applyText());
        defaults.addActionListener(event -> apply(new float[0], 0f));
        showSettings(new float[0], 0f, false);
    }

    private void applyText() {
        try {
            String input = pixels.getText().trim();
            String[] parts = input.isEmpty() ? new String[0] : input.split(",", -1);
            float[] values = new float[parts.length];
            for (int i = 0; i < parts.length; i++) {
                values[i] = Float.parseFloat(parts[i].trim());
            }
            GpuScenePipeline.validateLodThresholds(values);
            float multiplier = override.isSelected() ? Float.parseFloat(scale.getText().trim()) : 0f;
            if (override.isSelected() && (!Float.isFinite(multiplier) || multiplier <= 0f)) {
                throw new IllegalArgumentException();
            }
            boolean unchanged = inheritedPixels && Arrays.equals(values, GpuScenePipeline.getDefaultWorldLodThresholds());
            apply(unchanged ? new float[0] : values, multiplier);
        } catch (IllegalArgumentException invalid) {
            JOptionPane.showMessageDialog(this,
                    "Use up to seven decreasing positive diameters and a finite scale greater than zero.",
                    "GPU Scene LOD", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void apply(float[] values, float multiplier) {
        SceneRequest request = scene;
        if (request == null) {
            return;
        }
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            if (app.getCurrentSceneRequest() != request) {
                return null;
            }
            WorldSettings world = request.getRootNode().getControl(WorldSettings.class);
            boolean changed = world == null ? values.length != 0 || multiplier != 0f
                    : !Arrays.equals(values, world.getGpuLodThresholds()) || world.getGpuLodThresholdScale() != multiplier;
            if (changed) {
                if (world == null) {
                    world = new WorldSettings();
                    world.setDisplayOutput(WorldSettings.DisplayOutput.Application);
                    request.getRootNode().addControl(world);
                }
                world.setGpuLodThresholds(values);
                if (multiplier == 0f) {
                    world.clearGpuLodThresholdScale();
                } else {
                    world.setGpuLodThresholdScale(multiplier);
                }
            }
            EventQueue.invokeLater(() -> {
                if (changed) {
                    request.getDataObject().setModified(true);
                }
                if (scene == request) {
                    showSettings(values, multiplier, true);
                }
            });
            return null;
        });
    }

    private void showSettings(float[] values, float multiplier, boolean editable) {
        inheritedPixels = values.length == 0;
        override.setEnabled(editable);
        override.setSelected(multiplier > 0f);
        scale.setEnabled(editable && override.isSelected());
        scale.setText(override.isSelected() ? Float.toString(multiplier) : "");
        StringJoiner text = new StringJoiner(", ");
        for (float value : values.length == 0 ? GpuScenePipeline.getDefaultWorldLodThresholds() : values) {
            String number = Float.toString(value);
            text.add(number.endsWith(".0") ? number.substring(0, number.length() - 2) : number);
        }
        pixels.setText(text.toString());
        pixels.setEnabled(editable);
        apply.setEnabled(editable);
        defaults.setEnabled(editable);
    }

    private void refresh() {
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            SceneRequest request = app.getCurrentSceneRequest();
            boolean editable = request != null && request.getRootNode() != null && request.getDataObject() != null;
            WorldSettings world = editable ? request.getRootNode().getControl(WorldSettings.class) : null;
            float[] values = world == null ? new float[0] : world.getGpuLodThresholds();
            float multiplier = world == null ? 0f : world.getGpuLodThresholdScale();
            EventQueue.invokeLater(() -> {
                if (isDisplayable() && request == app.getCurrentSceneRequest()) {
                    scene = editable ? request : null;
                    showSettings(values, multiplier, editable);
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
}
