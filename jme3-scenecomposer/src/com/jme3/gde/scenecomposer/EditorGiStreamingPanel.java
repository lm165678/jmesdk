package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.util.EditorMessages;
import com.jme3.gde.core.util.InspectorColumns;
import com.jme3.post.WorldSettings;
import com.jme3.post.WorldSettings.GiStreaming;
import com.jme3.scene.Spatial;
import java.awt.Color;
import java.awt.EventQueue;
import java.text.ParseException;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

/**
 * 第一步：WorldSetting → GI streaming 默认 Full Resolution，使用已有细块还原原始网格。
 * 第二步：选 Streaming，设置细块加载和卸载半径、距离混合宽度及淡入淡出秒数。
 * 选 Coarse Only 只用粗层。点击 Apply 应用，Restore defaults 恢复完整模式。
 * 模式、图集容量变化会重建页池。完整网格缺文件或空间不足时尝试回退粗层。
 * 第三步：Half-resolution GI 默认关闭；应用后对照边缘、薄墙和曲面。
 * 完整回退默认开启；关闭仅作性能对照，重建失败处改用邻近缓存，可能漏光。
 * 第四步：保存场景 J3O；游戏挂载后恢复开关，关闭可回退全分辨率，无须重烘焙。
 * 第五步：GI specular occlusion 默认关闭；勾选后应用，在当前预览中切换宏变体。
 * 保存 J3O 后游戏自动恢复，无须逐个设置材质；取消勾选并应用恢复原反射。
 * 第六步：Roughness start/end 默认 0.1/0.3，低于起点保留光滑反射，达到终点应用完整衰减。
 * 范围必须满足 0 <= start < end <= 1；Apply 同时保存两端，恢复默认重置为 0.1/0.3。
 */
final class EditorGiStreamingPanel extends JPanel implements SceneListener {
    private final JComboBox<String> mode = new JComboBox<>(new String[]{
        EditorMessages.text("GiFullResolution"), EditorMessages.text("GiStreamBricks"),
        EditorMessages.text("GiCoarseOnly")
    });
    private final JSpinner unload = scalar(GiStreaming.DEFAULTS.getUnloadDistance(), 1d);
    private final JSpinner width = scalar(GiStreaming.DEFAULTS.getTransitionDistance(), 1d);
    private final JSpinner seconds = scalar(GiStreaming.DEFAULTS.getTransitionSeconds(), 0.05d);
    private final JLabel policyError = new JLabel();
    private final JSpinner distance = new JSpinner(new SpinnerNumberModel(
            (double) GiStreaming.DEFAULTS.getPreloadDistance(), .01, (double) Float.MAX_VALUE, 1d));
    private final JSpinner fine = new JSpinner(new SpinnerNumberModel(
            GiStreaming.DEFAULTS.getMaxFineProbes(), 0, Integer.MAX_VALUE, 128));
    private final JSpinner atlas = new JSpinner(new SpinnerNumberModel(
            GiStreaming.DEFAULTS.getAtlasMiB(), GiStreaming.MIN_ATLAS_MIB, GiStreaming.MAX_ATLAS_MIB, 1));
    private final JButton apply = new JButton(EditorMessages.text("GiStreamingApply"));
    private final JButton defaults = new JButton(EditorMessages.text("GiStreamingDefaults"));
    private final JCheckBox halfGi = new JCheckBox(EditorMessages.text("GiHalfResolution"));
    private final JCheckBox fullFallback = new JCheckBox(EditorMessages.text("GiFullFallback"), true);
    private final JCheckBox singleVisibility = new JCheckBox(EditorMessages.text("GiSingleVisibility"));
    private final JCheckBox octahedral = new JCheckBox(EditorMessages.text("GiOctahedralIrradiance"));
    private final JCheckBox specularOcclusion = new JCheckBox(EditorMessages.text("GiSpecularOcclusion"));
    private final JSpinner roughnessStart = new JSpinner(new SpinnerNumberModel(
            (double) WorldSettings.DEFAULT_GI_SPECULAR_OCCLUSION_ROUGHNESS_START, 0.0, 1.0, 0.01));
    private final JSpinner roughnessEnd = new JSpinner(new SpinnerNumberModel(
            (double) WorldSettings.DEFAULT_GI_SPECULAR_OCCLUSION_ROUGHNESS_END, 0.0, 1.0, 0.01));
    private final JLabel roughnessValidation = new JLabel();
    private SceneRequest scene;

    private static JSpinner scalar(float value, double step) {
        return new JSpinner(new SpinnerNumberModel((double) value, 0d, (double) Float.MAX_VALUE, step));
    }

    EditorGiStreamingPanel() {
        add(new JLabel(EditorMessages.text("GiResidencyMode")));
        mode.setToolTipText(EditorMessages.text("GiResidencyHint"));
        add(mode);
        mode.addActionListener(event -> updateStreamingControls());
        add(new JLabel(EditorMessages.text("GiStreamingDistance")));
        add(distance);
        add(new JLabel(EditorMessages.text("GiStreamingFineProbes")));
        add(fine);
        add(new JLabel(EditorMessages.text("GiUnloadDistance")));
        add(unload);
        add(new JLabel(EditorMessages.text("GiTransitionDistance")));
        width.setToolTipText(EditorMessages.text("GiTransitionHint"));
        add(width);
        add(new JLabel(EditorMessages.text("GiTransitionSeconds")));
        add(seconds);
        add(new JLabel(EditorMessages.text("GiStreamingAtlas")));
        add(atlas);
        policyError.setForeground(new Color(180, 40, 40));
        add(new JLabel(EditorMessages.text("GiPolicyValidation")));
        add(policyError);
        halfGi.setToolTipText(EditorMessages.text("GiHalfResolutionHint"));
        add(halfGi);
        fullFallback.setToolTipText(EditorMessages.text("GiFullFallbackHint"));
        add(fullFallback);
        singleVisibility.setToolTipText(EditorMessages.text("GiSingleVisibilityHint"));
        octahedral.setToolTipText(EditorMessages.text("GiOctahedralIrradianceHint"));
        add(singleVisibility);
        add(octahedral);
        specularOcclusion.setToolTipText(EditorMessages.text("GiSpecularOcclusionHint"));
        add(specularOcclusion);
        add(new JLabel());
        roughnessStart.setToolTipText(EditorMessages.text("GiSpecularRoughnessStartHint"));
        roughnessEnd.setToolTipText(EditorMessages.text("GiSpecularRoughnessEndHint"));
        add(new JLabel(EditorMessages.text("GiSpecularRoughnessStart")));
        add(roughnessStart);
        add(new JLabel(EditorMessages.text("GiSpecularRoughnessEnd")));
        add(roughnessEnd);
        roughnessValidation.setForeground(new Color(180, 40, 40));
        add(new JLabel(EditorMessages.text("GiSpecularRoughnessValidation")));
        add(roughnessValidation);
        specularOcclusion.addActionListener(event -> updateRoughnessEnablement());
        halfGi.addActionListener(event -> fullFallback.setEnabled(halfGi.isEnabled() && halfGi.isSelected()));
        add(defaults);
        add(apply);
        InspectorColumns.install(this, "scene.giStreaming");
        apply.addActionListener(event -> {
            try {
                for (JSpinner field : new JSpinner[]{distance, unload, width, seconds, fine, atlas}) {
                    field.commitEdit();
                }
                GiStreaming settings = new GiStreaming(GiStreaming.Mode.values()[mode.getSelectedIndex()],
                        scalarValue(distance), scalarValue(unload), scalarValue(width), scalarValue(seconds),
                        (Integer) fine.getValue(), (Integer) atlas.getValue());
                policyError.setText("");
                apply(settings);
            } catch (ParseException | IllegalArgumentException error) {
                policyError.setText(EditorMessages.text("GiPolicyError"));
            }
        });
        defaults.addActionListener(event -> {
            showSettings(GiStreaming.DEFAULTS);
            apply(GiStreaming.DEFAULTS);
        });
        setEditable(false);
    }

    private static float scalarValue(JSpinner spinner) {
        return ((Number) spinner.getValue()).floatValue();
    }

    private void updateStreamingControls() {
        boolean enabled = mode.isEnabled() && mode.getSelectedIndex() == GiStreaming.Mode.Streaming.ordinal();
        distance.setEnabled(enabled);
        fine.setEnabled(enabled);
        unload.setEnabled(enabled);
        width.setEnabled(enabled);
        seconds.setEnabled(enabled);
    }

    private void setEditable(boolean editable) {
        mode.setEnabled(editable);
        updateStreamingControls();
        atlas.setEnabled(editable);
        halfGi.setEnabled(editable);
        singleVisibility.setEnabled(editable);
        octahedral.setEnabled(editable);
        specularOcclusion.setEnabled(editable);
        updateRoughnessEnablement();
        fullFallback.setEnabled(editable && halfGi.isSelected());
        apply.setEnabled(editable);
        defaults.setEnabled(editable);
    }

    private void showSettings(GiStreaming settings) {
        showSettings(settings, false);
    }

    private void showSettings(GiStreaming settings, boolean halfResolution) {
        showSettings(settings, halfResolution, true, WorldSettings.DEFAULT_SINGLE_PROBE_VISIBILITY,
                WorldSettings.DEFAULT_OCTAHEDRAL_PROBE_IRRADIANCE, false,
                WorldSettings.DEFAULT_GI_SPECULAR_OCCLUSION_ROUGHNESS_START,
                WorldSettings.DEFAULT_GI_SPECULAR_OCCLUSION_ROUGHNESS_END);
    }

    private void showSettings(GiStreaming settings, boolean halfResolution, boolean fallback, boolean single,
            boolean oct, boolean specular, float start, float end) {
        fullFallback.setSelected(fallback);
        fullFallback.setEnabled(halfGi.isEnabled() && halfResolution);
        halfGi.setSelected(halfResolution);
        singleVisibility.setSelected(single);
        octahedral.setSelected(oct);
        specularOcclusion.setSelected(specular);
        roughnessStart.setValue((double) start);
        roughnessEnd.setValue((double) end);
        roughnessValidation.setText("");
        updateRoughnessEnablement();
        policyError.setText("");
        mode.setSelectedIndex(settings.getMode().ordinal());
        unload.setValue((double) settings.getUnloadDistance());
        width.setValue((double) settings.getTransitionDistance());
        seconds.setValue((double) settings.getTransitionSeconds());
        distance.setValue((double) settings.getPreloadDistance());
        fine.setValue(settings.getMaxFineProbes());
        atlas.setValue(settings.getAtlasMiB());
    }

    private void apply(GiStreaming values) {
        float start;
        float end;
        try {
            roughnessStart.commitEdit();
            roughnessEnd.commitEdit();
            start = ((Number) roughnessStart.getValue()).floatValue();
            end = ((Number) roughnessEnd.getValue()).floatValue();
            if (!Float.isFinite(start) || !Float.isFinite(end) || start < 0f || start >= end || end > 1f) {
                throw new IllegalArgumentException("Invalid roughness range");
            }
        } catch (ParseException | IllegalArgumentException invalid) {
            roughnessValidation.setText(EditorMessages.text("GiSpecularRoughnessInvalid"));
            return;
        }
        roughnessValidation.setText("");
        boolean halfResolution = halfGi.isSelected();
        boolean fallback = fullFallback.isSelected();
        boolean single = singleVisibility.isSelected();
        boolean oct = octahedral.isSelected();
        boolean specular = specularOcclusion.isSelected();
        SceneRequest request = scene;
        if (request == null) {
            return;
        }
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            if (app.getCurrentSceneRequest() != request) {
                return null;
            }
            Spatial root = request.getRootNode();
            WorldSettings world = root.getControl(WorldSettings.class);
            if (world == null) {
                world = new WorldSettings();
                world.setDisplayOutput(WorldSettings.DisplayOutput.Application);
                root.addControl(world);
            }
            world.setGiStreaming(values);
            world.setHalfResolutionProbeGi(halfResolution);
            world.setProbeGiFullFallback(fallback);
            world.setSingleProbeVisibility(single);
            world.setOctahedralProbeIrradiance(oct);
            world.setGiSpecularOcclusionEnabled(specular);
            world.setGiSpecularOcclusionRoughnessRange(start, end);
            EventQueue.invokeLater(() -> request.getDataObject().setModified(true));
            return null;
        });
    }

    private void refresh() {
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            SceneRequest current = app.getCurrentSceneRequest();
            WorldSettings world = current == null || current.getRootNode() == null
                    ? null : current.getRootNode().getControl(WorldSettings.class);
            GiStreaming values = world == null ? GiStreaming.DEFAULTS : world.getGiStreaming();
            boolean halfResolution = world != null && world.isHalfResolutionProbeGi();
            boolean fallback = world == null || world.isProbeGiFullFallback();
            boolean single = world == null ? WorldSettings.DEFAULT_SINGLE_PROBE_VISIBILITY : world.isSingleProbeVisibility();
            boolean oct = world == null ? WorldSettings.DEFAULT_OCTAHEDRAL_PROBE_IRRADIANCE : world.isOctahedralProbeIrradiance();
            boolean specular = world != null && world.isGiSpecularOcclusionEnabled();
            float start = world == null ? WorldSettings.DEFAULT_GI_SPECULAR_OCCLUSION_ROUGHNESS_START
                    : world.getGiSpecularOcclusionRoughnessStart();
            float end = world == null ? WorldSettings.DEFAULT_GI_SPECULAR_OCCLUSION_ROUGHNESS_END
                    : world.getGiSpecularOcclusionRoughnessEnd();
            EventQueue.invokeLater(() -> {
                if (isDisplayable() && current == app.getCurrentSceneRequest()) {
                    scene = current;
                    showSettings(values, halfResolution, fallback, single, oct, specular, start, end);
                    setEditable(current != null && current.getDataObject() != null && current.getRootNode() != null);
                }
            });
            return null;
        });
    }

    private void updateRoughnessEnablement() {
        boolean enabled = specularOcclusion.isEnabled() && specularOcclusion.isSelected();
        roughnessStart.setEnabled(enabled);
        roughnessEnd.setEnabled(enabled);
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
