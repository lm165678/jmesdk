package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.util.EditorMessages;
import com.jme3.gde.core.util.InspectorColumns;
import com.jme3.post.WorldSettings.DisplayOutput;
import javax.swing.*;
import org.openide.util.NbBundle;

/**
 * Scene settings controls; updates are serialized with the scene root WorldSettings.
 * 第一步：在 Post processing 选择 Game display output，新场景默认 SDR。
 * 已保存的场景恢复原有选择；不支持 HDR 时自动使用 SDR。
 * 第二步：保存 J3O。游戏加载并挂载场景后，自动应用所选输出。
 * 第三步：Windows 兼容视口选 HDR 时直接预览。选 SDR 或跟随应用设置恢复 SDR 预览。
 * 第四步：使用 TAA 或时序超分时，在 Post processing 设置 Opaque velocity pass。
 * 默认 GBufferPass，选择 Separate Pass 单独绘制不透明物体速度，切回可恢复。
 * 保存 J3O 会记住时序重建方式共用的选择。
 * 第一步：选择 OpenGL 或 Vulkan，重启 SDK 后展开 Post processing 的 Upscaling。
 * 第二步：选择 SGSR2 或 Vulkan FSR3/FSR4，调整内部渲染比例。SGSR2 不使用 RCAS 锐化。
 * 第三步：FSR4 需要 Vulkan 1.2 或更高版本及可用的 ML 后端。不可用时该项置灰，已保存的 FSR4 暂停预览。
 * 第四步：保存 J3O 保留已选模式。选择 Off 恢复原生分辨率。
 * 第一步：在支持 Vulkan 1.3 或更高版本的 SDR 视口中选择 FSR3。
 * 第二步：勾选 Frame Generation（默认关闭）。勾选代表保存的偏好，旁边的状态表示当前视口是否在插帧。
 * 第三步：取消勾选即可恢复只显示真实帧。切换超分模式会暂停插帧，保留勾选状态。
 * 第一步：在 Exposure 中启用滤镜。旧场景缺少此项时默认开启。
 * 第二步：选择自动测光或关闭自动测光后手动调整 EV。关闭滤镜会保留测光设置。
 */
final class EditorPostProcessingPanel extends JPanel implements com.jme3.gde.core.scene.SceneListener {
    private final java.util.Map<String, JComponent> inputs = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, Double> defaults = new java.util.LinkedHashMap<>();
    private boolean refreshing;
    private final JButton resetExposure = new JButton(EditorMessages.text("PostResetExposure"));
    private final JCheckBox virtualTextures = new JCheckBox();
    private final JCheckBox frameGeneration = new JCheckBox();
    private java.util.Map<String, Double> frameStatus = java.util.Map.of();
    private boolean readingFrameStatus;
    private final Timer previewStats = new Timer(750, event -> {
        if (virtualTextures.isSelected()) {
            virtualTextures.setToolTipText(SceneApplication.getApplication().getVtPreviewStatus());
        }
        refreshFrameStatus();
    });
    private boolean postProcessingSupported = true;
    private boolean upscalingSupported = true;
    private final JComboBox<UpscaleMode> upscaleMode = new JComboBox<>() {
        @Override
        public void setSelectedItem(Object item) {
            // Reject both mouse and keyboard selections before they can mark the scene dirty.
            if (item instanceof UpscaleMode mode && !mode.available()) {
                return;
            }
            super.setSelectedItem(item);
        }
    };
    private boolean separateLegacyTaaVelocity;
    private final JComboBox<String> opaqueVelocityPass = new JComboBox<>(new String[]{
        EditorMessages.text("PostOpaqueVelocityPassBase"),
        EditorMessages.text("PostOpaqueVelocityPassSeparate")
    });
    private final JPanel aaCards = new JPanel(new java.awt.CardLayout()) {
        @Override
        public java.awt.Dimension getPreferredSize() {
            for (java.awt.Component child : getComponents()) {
                if (child.isVisible()) {
                    return child.getPreferredSize();
                }
            }
            return new java.awt.Dimension();
        }
    };
    EditorPostProcessingPanel() {
        super(new java.awt.BorderLayout());
        JPanel stack = new JPanel();
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        JPanel global = new InspectorColumns("scene.postprocessing");
        toggle(global, "Enabled", true);
        toggle(global, "LegacyPipeline", false);
        toggle(global, "ShaderSrgbOutput", true);
        toggle(global, "SrgbOutputDithering", true);
        row(global, "VirtualTextures", virtualTextures);
        virtualTextures.addActionListener(event -> {
            SceneApplication.getApplication().setVtPreviewEnabled(virtualTextures.isSelected());
            virtualTextures.setToolTipText(EditorMessages.text("PostVirtualTexturesTip"));
        });
        JComboBox<String> gameOutput = new JComboBox<>(new String[]{
            EditorMessages.text("PostGameDisplayOutputApplication"),
            EditorMessages.text("PostGameDisplayOutputSdr"),
            EditorMessages.text("PostGameDisplayOutputHdr")
        });
        String gameVtKey = com.jme3.post.WorldSettings.GAME_VIRTUAL_TEXTURES;
        JComboBox<String> gameVt = new JComboBox<>(new String[]{
            EditorMessages.text("PostVtProject"), EditorMessages.text("PostVtOn"), EditorMessages.text("PostVtOff")
        });
        inputs.put(gameVtKey, gameVt);
        defaults.put(gameVtKey, 0d);
        row(global, gameVtKey, gameVt);
        gameVt.addActionListener(event -> send(gameVtKey, gameVt.getSelectedIndex()));
        inputs.put("GameDisplayOutput", gameOutput);
        defaults.put("GameDisplayOutput", (double) DisplayOutput.Sdr.ordinal());
        gameOutput.setSelectedIndex(DisplayOutput.Sdr.ordinal());
        row(global, "GameDisplayOutput", gameOutput);
        gameOutput.addActionListener(event -> send("GameDisplayOutput", gameOutput.getSelectedIndex()));
        inputs.put("OpaqueVelocityPass", opaqueVelocityPass);
        defaults.put("OpaqueVelocityPass", 0d);
        row(global, "OpaqueVelocityPass", opaqueVelocityPass);
        opaqueVelocityPass.addActionListener(event -> {
            if (!refreshing) {
                separateLegacyTaaVelocity = false;
                send("OpaqueVelocityPass", opaqueVelocityPass.getSelectedIndex());
            }
        });
        stack.add(global);
        JPanel upscaling = section(stack, "Upscaling");
        upscaleMode.setRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value,
                    int index, boolean selected, boolean focus) {
                boolean available = !(value instanceof UpscaleMode mode) || mode.available();
                super.getListCellRendererComponent(list, value, index, selected && available, focus && available);
                setEnabled(available && list.isEnabled());
                return this;
            }
        });
        loadUpscaling(java.util.Map.of());
        inputs.put("Upscaling", upscaleMode);
        defaults.put("Upscaling", 0d);
        row(upscaling, "Upscaling", upscaleMode);
        upscaleMode.addActionListener(event -> {
            if (upscaleMode.getSelectedItem() instanceof UpscaleMode mode && mode.available()) {
                send("Upscaling", mode.id());
            }
        });
        inputs.put("FrameGeneration", frameGeneration);
        defaults.put("FrameGeneration", 0d);
        JLabel frameLabel = new JLabel(frameText("Label"));
        frameLabel.setLabelFor(frameGeneration);
        frameLabel.setToolTipText(frameText("Tip"));
        upscaling.add(frameLabel);
        upscaling.add(frameGeneration);
        frameGeneration.addActionListener(event -> send("FrameGeneration", frameGeneration.isSelected() ? 1 : 0));
        number(upscaling, "UpscalingScale", 2d / 3d, .25, 1, .01);
        number(upscaling, "UpscalingSharpness", .2, 0, 1, .05);
        JPanel exposure = section(stack, "Exposure");
        toggle(exposure, "Exposure", true);
        toggle(exposure, "AutomaticExposure", true);
        toggle(exposure, "HistogramExposure", false);
        number(exposure, "MinBrightness", .03, .00001, 65504, .01);
        number(exposure, "MaxBrightness", 2, .00001, 65504, .1);
        number(exposure, "HistogramMin", -8, -16, 23, .25);
        number(exposure, "HistogramMax", 4, -15.99, 24, .25);
        number(exposure, "LowPercent", .1, 0, .98, .01);
        number(exposure, "HighPercent", .9, .01, 1, .01);
        number(exposure, "TransitionDistance", 1.5, .1, 10, .1);
        resetExposure.addActionListener(event -> send("ResetExposure", 1));
        row(exposure, "ResetExposure", resetExposure);
        number(exposure, "ExposureCompensation", 0, -16, 16, 0.25);
        number(exposure, "ExposureMin", -8, -16, 16, 0.25);
        number(exposure, "ExposureMax", 8, -16, 16, 0.25);
        number(exposure, "ExposureSpeedUp", 3, 0.01, 100, 0.1);
        number(exposure, "ExposureSpeedDown", 1, 0.01, 100, 0.1);
        JPanel bloom = section(stack, "Bloom");
        toggle(bloom, "Bloom", true);
        number(bloom, "BloomIntensity", 0.08, 0, 10, 0.01);
        number(bloom, "BloomThreshold", 1, 0, 100, 0.1);
        number(bloom, "BloomSoftKnee", 0.5, 0, 1, 0.05);
        number(bloom, "BloomScatter", 0.7, 0, 1, 0.05);
        JPanel tonemap = section(stack, "ToneMap");
        toggle(tonemap, "ToneMap", true);
        toggle(tonemap, "FilmicCurve", false);
        toggle(tonemap, "FilmLutTonemap", false);
        number(tonemap, "FilmSlope", .88, .05, 1, .01);
        number(tonemap, "FilmToe", .55, 0, .95, .01);
        number(tonemap, "FilmShoulder", .26, 0, .95, .01);
        number(tonemap, "FilmBlackClip", 0, 0, .2, .01);
        number(tonemap, "FilmWhiteClip", .04, 0, .2, .01);
        number(tonemap, "Temperature", 6500, 2000, 15000, 100);
        number(tonemap, "Tint", 0, -1, 1, .01);
        number(tonemap, "BlueCorrection", .6, 0, 1, .05);
        number(tonemap, "ExpandGamut", 1, 0, 1, .05);
        JPanel grading = section(stack, "CombineLUTs");
        for (String channel : new String[]{"Red", "Green", "Blue"}) {
            number(grading, "GradingGamma" + channel, 1, .1, 4, .05);
            number(grading, "GradingOffset" + channel, 0, -1, 1, .01);
            number(grading, "ShadowGain" + channel, 1, 0, 4, .05);
            number(grading, "MidtoneGain" + channel, 1, 0, 4, .05);
            number(grading, "HighlightGain" + channel, 1, 0, 4, .05);
        }
        number(tonemap, "WhitePoint", 11.2, 1, 100, 0.1);
        number(tonemap, "Saturation", 1, 0, 2, 0.05);
        number(tonemap, "Contrast", 1, 0.25, 2, 0.05);
        number(tonemap, "GainRed", 1, 0, 4, 0.05);
        number(tonemap, "GainGreen", 1, 0, 4, 0.05);
        number(tonemap, "GainBlue", 1, 0, 4, 0.05);
        JPanel aa = section(stack, "AntiAliasing", aaCards);
        JComboBox<String> mode = new JComboBox<>(new String[]{
            EditorMessages.text("PostAAOff"), "FXAA", "TAA"});
        mode.setSelectedIndex(1);
        inputs.put("AntiAliasing", mode);
        defaults.put("AntiAliasing", 1d);
        row(aa, "AntiAliasing", mode);
        mode.addActionListener(event -> send("AntiAliasing", mode.getSelectedIndex()));
        aaCards.add(new JPanel(), "0");
        JPanel fxaa = new InspectorColumns("scene.postprocessing.FXAA");
        aaCards.add(fxaa, "1");
        JPanel taa = new InspectorColumns("scene.postprocessing.TAA");
        aaCards.add(taa, "2");
        number(taa, "TAACurrentWeight", .1, .01, 1, .01);
        toggle(taa, "TAAHdrWeighting", true);
        toggle(taa, "TAATransparentVelocity", true);
        number(taa, "TAAAlphaThreshold", .5, 0, 1, .05);
        number(fxaa, "FXAASubPixelShift", 0.25, 0, 1, 0.01);
        number(fxaa, "FXAASpanMax", 8, 1, 32, 1);
        number(fxaa, "FXAAReduceMul", 0.125, 0.001, 1, 0.01);
        number(fxaa, "FXAAVxOffset", 0, 0, 1, 0.01);
        JPanel shadows = section(stack, "ScreenSpaceShadow");
        toggle(shadows, "ScreenSpaceShadow", false);
        number(shadows, "ContactLength", 0.5, 0.01, 20, 0.05);
        number(shadows, "ContactThickness", 0.1, 0.001, 5, 0.01);
        number(shadows, "ContactStrength", 1, 0, 1, 0.05);
        number(shadows, "ContactSteps", 12, 1, 64, 1);
        JPanel ssgi = section(stack, "SSGI");
        toggle(ssgi, "SSGI", false);
        toggle(ssgi, "SsgiHalfResolution", true);
        toggle(ssgi, "DiffuseGI", true);
        number(ssgi, "SsgiRadius", 2, 0.01, 100, 0.1);
        number(ssgi, "SsgiIntensity", 1, 0, Float.MAX_VALUE, 0.05);
        number(ssgi, "SsgiDenoise", 1, 0, 8, 1);
        toggle(ssgi, "SsgiTemporalDiffuse", true);
        toggle(ssgi, "SpecularGI", true);
        toggle(ssgi, "SsgiHiZ", false);
        toggle(ssgi, "SsgiTemporal", true);
        number(ssgi, "SsgiDistance", 50, 0.1, 1000, 1);
        number(ssgi, "SsgiSteps", 32, 1, 128, 1);
        JPanel ssao = section(stack, "SSAO");
        toggle(ssao, "SSAO", false);
        number(ssao, "SSAORadius", 1, 0.001, 100, 0.1);
        number(ssao, "SSAOIntensity", 0.7, 0, 4, 0.1);
        number(ssao, "SSAOBias", 0.1, 0, 0.9, 0.01);
        toggle(ssao, "SSAOOnly", false);
        JPanel fog = section(stack, "Fog");
        toggle(fog, "Fog", false);
        number(fog, "FogDensity", 0.7, 0, 5, 0.01);
        number(fog, "FogDistance", 1000, 0.01, 100000, 10);
        number(fog, "FogRed", 1, 0, 1, 0.01);
        number(fog, "FogGreen", 1, 0, 1, 0.01);
        number(fog, "FogBlue", 1, 0, 1, 0.01);
        JPanel depthoffield = section(stack, "DepthOfField");
        toggle(depthoffield, "DepthOfField", false);
        number(depthoffield, "FocusDistance", 50, 0, 100000, 1);
        number(depthoffield, "FocusRange", 10, 0.001, 100000, 1);
        number(depthoffield, "DofBlurScale", 1, 0, 10, 0.1);
        number(depthoffield, "DofBlurThreshold", 0.2, 0, 1, 0.01);
        toggle(depthoffield, "DofDebug", false);
        add(stack, java.awt.BorderLayout.NORTH);
        updateModeControls();
    }

    private JPanel section(JPanel stack, String key) {
        return section(stack, key, null);
    }

    private JPanel section(JPanel stack, String key, JComponent extra) {
        JPanel rows = new InspectorColumns("scene.postprocessing." + key);
        JPanel body = rows;
        if (extra != null) {
            body = new JPanel(new java.awt.BorderLayout());
            body.add(rows, java.awt.BorderLayout.NORTH);
            body.add(extra, java.awt.BorderLayout.CENTER);
        }
        stack.add(new InspectorSection(EditorMessages.text("Post" + key), body, false,
                EditorMessages.text("Post" + key + "Tip")));
        return rows;
    }

    private void toggle(JPanel rows, String key, boolean initial) {
        JCheckBox input = new JCheckBox();
        input.setSelected(initial);
        inputs.put(key, input);
        defaults.put(key, initial ? 1d : 0d);
        input.addActionListener(event -> send(key, input.isSelected() ? 1 : 0));
        row(rows, key, input);
        if (java.util.Set.of("Exposure", "Bloom", "ToneMap", "FXAA", "ScreenSpaceShadow", "SSGI", "SSAO", "Fog", "DepthOfField").contains(key)) {
            ((JLabel) rows.getComponent(rows.getComponentCount() - 2)).setText(EditorMessages.text("PostEffectEnabled"));
        }
    }

    private void number(JPanel rows, String key, double initial, double min, double max, double step) {
        JSpinner input = new JSpinner(new SpinnerNumberModel(initial, min, max, step));
        inputs.put(key, input);
        defaults.put(key, initial);
        input.addChangeListener(event -> send(key, ((Number) input.getValue()).doubleValue()));
        row(rows, key, input);
    }

    private void row(JPanel rows, String key, JComponent input) {
        String label = EditorMessages.text("Post" + key);
        String tip = EditorMessages.text("Post" + key + "Tip");
        JLabel name = new JLabel(label);
        name.setToolTipText(tip);
        input.setToolTipText(tip);
        name.setLabelFor(input);
        rows.add(name);
        rows.add(input);
    }

    // SGSR2 can be available without FSR3, so the menu index is not the saved ID.
    private record UpscaleMode(int id, String label, boolean available) {
        @Override
        public String toString() {
            return available ? label : label + " (" + EditorMessages.text("SdfGiOFF") + ")";
        }
    }

    private void loadUpscaling(java.util.Map<String, Double> values) {
        int saved = values.getOrDefault("Upscaling", 0d).intValue();
        var model = new DefaultComboBoxModel<UpscaleMode>();
        for (var mode : java.util.List.of(
                new UpscaleMode(0, EditorMessages.text("PostAAOff"), true),
                new UpscaleMode(1, "FSR1", true),
                new UpscaleMode(2, "FSR2", true),
                new UpscaleMode(3, "FSR3 (Vulkan)", values.getOrDefault("Fsr3Supported", 0d) != 0),
                new UpscaleMode(4, "SGSR2", values.getOrDefault("Sgsr2Supported", 0d) != 0),
                new UpscaleMode(5, "FSR4 (Vulkan)", values.getOrDefault("Fsr4Supported", 0d) != 0))) {
            if (mode.available() || mode.id() == 5) {
                model.addElement(mode);
            }
            // Restore the saved ID even if this device cannot currently preview it.
            if (mode.id() == saved) {
                model.setSelectedItem(mode);
            }
        }
        upscaleMode.setModel(model);
    }

    private static String frameText(String key, Object... args) {
        return NbBundle.getMessage(EditorPostProcessingPanel.class, "FrameGeneration." + key, args);
    }

    // Only the checkbox is saved. Its caption reports the live state of the active viewport.
    private void updateFrameGeneration() {
        var mode = (UpscaleMode) upscaleMode.getSelectedItem();
        boolean fsr3 = mode.id() == 3;
        boolean enabled = ((JCheckBox) inputs.get("Enabled")).isSelected();
        boolean legacy = ((JCheckBox) inputs.get("LegacyPipeline")).isSelected();
        boolean available = fsr3 && mode.available() && postProcessingSupported && upscalingSupported && enabled && !legacy;
        boolean requested = frameGeneration.isSelected();
        boolean supported = frameStatus.getOrDefault("FrameGenerationSupported", 0d) != 0;
        int reason = frameStatus.getOrDefault("FrameGenerationReason", supported ? 0d : 4d).intValue();
        // A saved request can always be cleared on a different machine or renderer.
        frameGeneration.setEnabled(requested || (available && supported));
        String status;
        if (!fsr3) {
            status = frameText("Reason1");
        } else if (!enabled) {
            status = frameText("EnableFpp");
        } else if (legacy) {
            status = frameText("Legacy");
        } else if (reason >= 1 && reason <= 8) {
            status = frameText("Reason" + reason);
        } else if (!available || !supported) {
            status = frameText("Reason5");
        } else if (!requested) {
            status = frameText("Off");
        } else if (frameStatus.getOrDefault("FrameGenerationActive", 0d) != 0) {
            status = frameText("Active", frameStatus.getOrDefault("FrameGenerationGenerated", 0d).longValue(),
                    frameStatus.getOrDefault("FrameGenerationPresented", 0d).longValue());
        } else {
            status = frameText("Starting");
        }
        frameGeneration.setText(status);
        frameGeneration.setToolTipText(status + " — " + frameText("Tip"));
    }

    private void refreshFrameStatus() {
        if (readingFrameStatus || !frameGeneration.isShowing()
                || !(upscaleMode.getSelectedItem() instanceof UpscaleMode mode) || mode.id() != 3) {
            return;
        }
        readingFrameStatus = true;
        SceneApplication.getApplication().readEditorPostProcessing(values -> {
            readingFrameStatus = false;
            if (frameGeneration.isShowing()) {
                // A poll must never reset an in-progress edit or mark the scene dirty.
                frameStatus = values;
                updateFrameGeneration();
            }
        });
    }

    private void updateModeControls() {
        inputs.get("SrgbOutputDithering").setEnabled(((JCheckBox) inputs.get("ShaderSrgbOutput")).isSelected());
        if (!inputs.containsKey("FilmLutTonemap")) {
            return;
        }
        int aaMode = ((JComboBox<?>) inputs.get("AntiAliasing")).getSelectedIndex();
        boolean legacy = ((JCheckBox) inputs.get("LegacyPipeline")).isSelected();
        var mode = (UpscaleMode) upscaleMode.getSelectedItem();
        boolean temporalUpscaling = mode.available() && mode.id() >= 2;
        boolean anyUpscaling = mode.available() && mode.id() != 0;
        boolean enabled = ((JCheckBox) inputs.get("Enabled")).isSelected();
        opaqueVelocityPass.setEnabled(postProcessingSupported && enabled && !legacy
                && (temporalUpscaling ? upscalingSupported : aaMode == 2));
        int legacyPass = temporalUpscaling ? 0 : 1;
        if (separateLegacyTaaVelocity && opaqueVelocityPass.getSelectedIndex() != legacyPass) {
            boolean wasRefreshing = refreshing;
            refreshing = true;
            try {
                opaqueVelocityPass.setSelectedIndex(legacyPass);
            } finally {
                refreshing = wasRefreshing;
            }
        }
        inputs.get("Upscaling").setEnabled(!legacy && upscalingSupported);
        updateFrameGeneration();
        inputs.get("UpscalingScale").setEnabled(!legacy && upscalingSupported && anyUpscaling);
        inputs.get("UpscalingSharpness").setEnabled(!legacy && upscalingSupported && anyUpscaling && mode.id() != 4);
        inputs.get("AntiAliasing").setEnabled(!legacy && !temporalUpscaling);
        ((java.awt.CardLayout) aaCards.getLayout()).show(aaCards, Integer.toString(legacy || temporalUpscaling ? 0 : aaMode));
        aaCards.revalidate();
        aaCards.repaint();
        boolean exposure = ((JCheckBox) inputs.get("Exposure")).isSelected();
        boolean automatic = exposure && ((JCheckBox) inputs.get("AutomaticExposure")).isSelected();
        boolean histogram = ((JCheckBox) inputs.get("HistogramExposure")).isSelected();
        inputs.get("AutomaticExposure").setEnabled(exposure);
        inputs.get("ExposureCompensation").setEnabled(exposure);
        inputs.get("HistogramExposure").setEnabled(automatic);
        inputs.get("ExposureSpeedUp").setEnabled(automatic);
        inputs.get("ExposureSpeedDown").setEnabled(automatic);
        resetExposure.setEnabled(automatic);
        boolean film = ((JCheckBox) inputs.get("FilmLutTonemap")).isSelected();
        for (var entry : inputs.entrySet()) {
            String key = entry.getKey();
            if (java.util.Set.of("MinBrightness", "MaxBrightness", "HistogramMin", "HistogramMax", "TransitionDistance").contains(key)) {
                entry.getValue().setEnabled(automatic && histogram);
            } else if (key.equals("ExposureMin") || key.equals("ExposureMax")) {
                entry.getValue().setEnabled(automatic && !histogram);
            } else if (key.equals("LowPercent") || key.equals("HighPercent")) {
                entry.getValue().setEnabled(automatic);
            } else if (key.equals("FilmicCurve") || key.equals("WhitePoint")) {
                entry.getValue().setEnabled(!film);
            } else if (key.equals("FilmLutTonemap")) {
                entry.getValue().setEnabled(true);
            } else if (key.startsWith("Film") || key.equals("Temperature") || key.equals("Tint") || key.equals("BlueCorrection") || key.equals("ExpandGamut")
                    || key.startsWith("Grading") || key.startsWith("ShadowGain") || key.startsWith("MidtoneGain") || key.startsWith("HighlightGain")) {
                entry.getValue().setEnabled(film);
            }
        }
    }

    private void send(String key, double value) {
        if (!refreshing) {
            SceneApplication.getApplication().configureEditorPostProcessing(key, value);
            updateModeControls();
            if (key.equals("Upscaling") || key.equals("FrameGeneration")) {
                refreshFrameStatus();
            }
        }
    }
    private void refreshSettings() {
        SceneApplication.getApplication().readEditorPostProcessing(values -> {
            if (!isDisplayable()) {
                return;
            }
            applySettings(values);
        });
    }

    private void applySettings(java.util.Map<String, Double> values) {
        postProcessingSupported = values.getOrDefault("PostProcessingSupported", 1d) != 0;
        upscalingSupported = values.getOrDefault("UpscalingSupported", 1d) != 0;
        // The engine discards queued snapshots belonging to the previous scene.
        readingFrameStatus = false;
        frameStatus = values;
        separateLegacyTaaVelocity = !values.containsKey("OpaqueVelocityPass")
                && values.getOrDefault("TAABaseVelocity", 1d) == 0;
        refreshing = true;
        try {
            inputs.forEach((key, input) -> {
                double value = values.getOrDefault(key, defaults.get(key));
                if (input == upscaleMode) {
                    loadUpscaling(values);
                } else if (input instanceof JCheckBox box) {
                    box.setSelected(value != 0);
                } else if (input instanceof JComboBox<?> combo) {
                    double fallback = key.equals("AntiAliasing")
                            ? (values.getOrDefault("TAA", 0d) != 0 ? 2d : values.getOrDefault("FXAA", 1d) != 0 ? 1d : 0d)
                            : defaults.get(key);
                    int selected = values.getOrDefault(key, fallback).intValue();
                    combo.setSelectedIndex(Math.max(0, Math.min(combo.getItemCount() - 1, selected)));
                } else if (input instanceof JSpinner spinner) {
                    spinner.setValue(value);
                }
            });
            updateModeControls();
        } finally {
            refreshing = false;
        }
    }

    @Override
    public void addNotify() {
        super.addNotify();
        SceneApplication.getApplication().addSceneListener(this);
        virtualTextures.setSelected(SceneApplication.getApplication().isVtPreviewEnabled());
        previewStats.start();
        refreshSettings();
    }

    @Override
    public void removeNotify() {
        SceneApplication.getApplication().removeSceneListener(this);
        previewStats.stop();
        readingFrameStatus = false;
        super.removeNotify();
    }

    @Override
    public void sceneOpened(com.jme3.gde.core.scene.SceneRequest request) {
        refreshSettings();
    }

    @Override
    public void sceneClosed(com.jme3.gde.core.scene.SceneRequest request) {
    }

    @Override
    public void previewCreated(com.jme3.gde.core.scene.PreviewRequest request) {
    }
}
