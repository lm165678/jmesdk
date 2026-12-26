/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.scene.plugins.sdf.SDFGISettings;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import static com.jme3.gde.core.j2seproject.PsoPropertiesPanelProvider.message;

/**
 * Project settings, owned by the EDT. Use the engine's validation and serialization
 * so a game and the editor apply the same limits, even when the editor has no scene.
 * <pre>
 * 第一步：在项目属性 → Render → RayFlux 使用软件光追预设。已有项目可点 Restore defaults 载入。
 * 默认 GI 水平范围 256，三级级联，探针间距 4，最小格长 0.5，关闭远景和异步更新。
 * 第二步：调整探针间距和级联数，用每帧探针数、每探针射线数和最大步数控制追踪量。
 * 勾选“自动追踪步数”后按射线到距离场边界的距离计算。默认关闭，取消勾选恢复原手动值。
 * 将鼠标停在名称或值上可查看作用、范围和生效条件。
 * 例如间距为 1 时，将 Finest cell size 设为 0.125，GPU grid size 选 128，开启 GPU near field。
 * 启用共享体素化时这两项暂停生效。取消共享可恢复设置，填 0.5 和选 128 可恢复默认值。
 * 如需降低屏幕采样成本，勾选 Half resolution。取消勾选恢复全分辨率。
 * 新配置默认勾选 Unified sky SH，旧项目保留原设置。开启环境光并勾选后，将天空和反弹光一起写入探针。取消勾选恢复分开计算。
 * 近景选择 GPU 后可继续用六向卡片，也可取消卡片改用网格材质色。远景由 CPU 和卡片负责。
 * 通过 Voxel visibility 比较体素和切比雪夫遮挡，Visualize → RayFlux → Visibility cells 查看遮挡单元，GPU near field distance cells 查看近景距离格。
 * 精细级联覆盖距离是首级水平半径，GI 范围是末级水平总宽度。两个按钮都会重算间距和格长。
 * 例如 3 级级联、间距 1 对应半径 8、总宽 64。只改间距时保留手动指定的格长。
 * 可见度和距离场可分别选择 128 格及 64 格加速。传播填 0 可覆盖整个距离场。
 * 更新帧数和收敛帧数设为 0 恢复手动预算与历史权重。
 * 可选：勾选 Cached bounces，设 2 至 4 次反弹，后续命中从上一批探针读取。
 * 默认开启缓存，反弹次数为 1 时不分配后续缓存。
 * 开启 GPU 近场后，SDK 默认勾选 GPU 材质体素化，保存后也对游戏生效。
 * 取消勾选并应用可切回 CPU 采样，再勾选可恢复。共享体素化只在 CPU 采样时可用。
 * 同时勾选 GPU near field 和 Voxel visibility 后，可用 Shared voxelization 比较共享体素化效果。
 * 取消勾选后分别生成，缺少前置条件时保留选择。近景表面卡片可独立切换。
 * 需要自动调整更新量时设置 GPU target，填 0 恢复固定预算。
 * “快速 GI 重建”默认关闭，可独立于“半分辨率”启用。取消并应用可恢复原采样方式。
 * 大世界使用独立代理时，在 World index 填相对资源键并设定 CPU 预算。普通场景留空。
 * 第三步：Apply 后在 3DViewer 选择 Lit，打开 Visualize → RayFlux 查看。
 * 室外可勾选“开放距离场边界”并应用。场外遮挡可能漏光，取消后恢复默认保守判定。
 * 需要平滑远处的 GI 时，启用 GPU 近场、关闭共享体素化和 CPU 远场，再勾选“平滑距离过渡”并 Apply。
 * 默认关闭。取消勾选并应用可恢复原采样方式，移动时的 0.5 秒渐变不受影响。
 * 第四步：选择关闭并应用可关闭功能。Restore defaults 只重置本组，应用后保存。
 * </pre>
 */
final class SdfGiFields extends JPanel {
    private final TraceMode mode = field("enabled", 0, 0, new TraceMode());
    private final JCheckBox halfResolution = option("half", 2, 11);
    private final JCheckBox fastReconstruction = option("fastReconstruction", 2, 24);
    private final JCheckBox gpuDistanceField = option("gpuDistanceField", 0, 8);
    private final JCheckBox automaticVoxelLod = option("automaticVoxelLod", 0, 22);
    private final JCheckBox shaderVoxelization = option("shaderVoxelization", 2, 22);
    private final JCheckBox triangleColor = option("triangleColor", 0, 23);
    // 第一步：启用 GPU 近场、材质体素化和每三角形单色。第二步：勾选增量更新并应用。
    // 第三步：取消勾选可恢复全量更新。场景覆盖也可取消左侧勾选，恢复项目设置。
    private final JCheckBox incrementalTransforms = option("incrementalTransforms", 0, 24);
    private final JCheckBox openBoundary = option("openBoundary", 2, 23);
    private final JCheckBox smoothDistanceTransition = option("smoothDistanceTransition", 2, 26);
    private final JCheckBox automaticTraceSteps = option("automaticTraceSteps", 0, 26);
    private final JComboBox<String> nearBudgetPolicy = field("nearBudgetPolicy", 0, 21, policyChoice());
    private final JTextField voxelLodBias = field("voxelLodBias", 2, 21);
    private final JCheckBox surfaceCards = option("surfaceCards", 2, 8);
    private final JCheckBox farField = option("farField", 0, 9);
    private final JCheckBox asyncFarField = option("asyncFarField", 2, 9);
    private final JCheckBox voxelOcclusion = option("voxelOcclusion", 0, 10);
    private final JCheckBox sdfShadows = option("sdfShadows", 2, 10);
    private final JCheckBox sharedVoxelization = option("sharedVoxelization", 0, 11);
    private final JButton defaults = new JButton(message("Render.sdfgi.defaults"));
    private final JCheckBox cachedBounces = option("cachedBounces", 2, 18);
    private final JCheckBox linkProbeSpacing = option("linkProbeSpacing", 0, 18);
    private final SpacingField spacing = field("spacing", 0, 1, new SpacingField());
    private final JButton[] distances = {distanceButton(false), distanceButton(true)};
    // 第一步，在项目 Render 页设置手动 GPU 级数，旧项目默认两级。
    // 第二步，勾选联动后只改 Probe cascades，取消联动恢复手动值。
    private final JTextField gpuDistanceFieldCascades = field("gpuDistanceFieldCascades", 0, 25);
    private final JCheckBox linkDistanceFieldCascades = option("linkDistanceFieldCascades", 2, 25);
    private final JTextField cascades = field("cascades", 0, 2);
    private final JTextField intensity = field("intensity", 0, 3);
    private final JTextField bias = field("normalBias", 0, 4);
    private final JTextField probes = field("probes", 2, 1);
    private final JTextField rays = field("rays", 2, 2);
    private final JTextField steps = field("steps", 2, 3);
    private final JTextField history = field("hysteresis", 2, 4);
    private final JTextField minCellSize = field("minCellSize", 0, 5);
    private final JComboBox<String> gpuGridSize = field("gpuGridSize", 2, 5, gridSizeChoice());
    private final JTextField worldIndex = field("worldIndex", 0, 6);
    private final JTextField streamMiB = field("streamMiB", 0, 7);
    private final JTextField gpuTargetMs = field("gpuTargetMs", 2, 7);
    private final JCheckBox halfJumpFlood = option("halfJumpFlood", 0, 12);
    private final JComboBox<String> visibilityGridSize = field("visibilityGridSize", 2, 12, gridSizeChoice());
    private final JCheckBox halfVisibility = option("halfVisibility", 0, 13);
    private final JTextField propagationCells = field("propagationCells", 2, 13);
    private final JCheckBox useOcclusion = option("useOcclusion", 0, 14);
    private final JCheckBox readSkyLight = option("readSkyLight", 2, 14);
    private final JCheckBox unifiedSkySH = option("unifiedSkySH", 0, 19);
    private final JCheckBox matchSkyIntensity = option("matchSkyIntensity", 2, 19);
    private final JTextField bounceCount = field("bounceCount", 0, 15);
    private final JTextField bounceFeedback = field("bounceFeedback", 2, 15);
    private final JTextField probeBias = field("probeBias", 0, 16);
    private final JTextField yScale = field("yScale", 2, 16);
    private final JTextField updateFrames = field("updateFrames", 0, 17);
    private final JTextField convergenceFrames = field("convergenceFrames", 2, 17);
    private boolean changing;

    SdfGiFields(Runnable validate) {
        super(new GridBagLayout());
        setBorder(BorderFactory.createTitledBorder(message("Render.sdfgi.category")));
        GridBagConstraints reset = constraints(2, 0);
        reset.gridwidth = 2;
        reset.anchor = GridBagConstraints.LINE_END;
        defaults.setToolTipText(tooltip("defaults", false));
        add(defaults, reset);
        for (int i = 0; i < 2; i++) {
            boolean outer = i == 1;
            JButton distance = distances[i];
            distance.addActionListener(event -> editDistance(outer));
            GridBagConstraints cell = constraints(2 * i, 20);
            cell.gridwidth = 2;
            add(distance, cell);
        }
        DocumentListener listener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                if (!changing) {
                    updateOptions();
                    validate.run();
                }
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                insertUpdate(event);
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                insertUpdate(event);
            }
        };
        for (var component : getComponents()) {
            if (component instanceof JTextField input) {
                input.getDocument().addDocumentListener(listener);
            }
        }
        mode.addActionListener(event -> showSettings());
        showSettings();
        linkProbeSpacing.addActionListener(event -> {
            updateOptions();
            validate.run();
        });
        linkDistanceFieldCascades.addActionListener(event -> {
            updateOptions();
            validate.run();
        });
        gpuGridSize.addActionListener(event -> updateOptions());
        visibilityGridSize.addActionListener(event -> updateOptions());
        automaticVoxelLod.addActionListener(event -> updateOptions());
        automaticTraceSteps.addActionListener(event -> updateOptions());
        openBoundary.addActionListener(event -> updateOptions());
        gpuDistanceField.addActionListener(event -> updateOptions());
        voxelOcclusion.addActionListener(event -> updateOptions());
        sharedVoxelization.addActionListener(event -> updateOptions());
        shaderVoxelization.addActionListener(event -> updateOptions());
        triangleColor.addActionListener(event -> updateOptions());
        farField.addActionListener(event -> updateOptions());
        readSkyLight.addActionListener(event -> updateOptions());
        unifiedSkySH.addActionListener(event -> updateOptions());
        defaults.addActionListener(event -> {
            load(softwarePreset());
            validate.run();
        });
    }

    // Editor preset only. Keep project loading and game-side fallback semantics separate.
    static SDFGISettings softwarePreset() {
        SDFGISettings settings = new SDFGISettings();
        settings.setShaderVoxelization(true);
        settings.setEnabled(true);
        settings.setAsyncFarField(false);
        settings.setMaxDistance(256f);
        return settings;
    }

    private static GridBagConstraints constraints(int x, int y) {
        GridBagConstraints cell = new GridBagConstraints();
        cell.gridx = x;
        cell.gridy = y;
        cell.insets = new Insets(3, 6, 3, 6);
        cell.anchor = GridBagConstraints.LINE_START;
        return cell;
    }

    // Keep wrapping local to Swing tooltips. Validation also uses the plain bundle text.
    static String tooltip(String key, boolean override) {
        String id = "Render.sdfgi." + key;
        String note = override ? "<br><br>" + message("Render.sdfgi.override.tip") : "";
        return "<html><div style='width: 240px'><b>" + message(id) + "</b><br>"
                + message(id + ".tip") + note + "</div></html>";
    }

    private JCheckBox option(String key, int column, int row) {
        JCheckBox box = new JCheckBox(message("Render.sdfgi." + key));
        box.setName(key);
        box.setToolTipText(tooltip(key, false));
        GridBagConstraints cell = constraints(column, row);
        cell.gridwidth = 2;
        add(box, cell);
        return box;
    }

    static JButton distanceButton(boolean outer) {
        String key = outer ? "maxDistance" : "cascade0Distance";
        JButton button = new JButton(message("Render.sdfgi." + key));
        button.setName(key);
        button.setToolTipText(tooltip(key, false));
        return button;
    }

    static boolean changeDistance(JComponent owner, SDFGISettings settings, boolean outer) {
        String key = outer ? "maxDistance" : "cascade0Distance";
        String value = JOptionPane.showInputDialog(owner, tooltip(key, false),
                Float.toString(outer ? settings.getMaxDistance() : settings.getCascade0Distance()));
        if (value == null) {
            return false;
        }
        float distance = Float.parseFloat(value.strip().replace(',', '.'));
        if (outer) {
            settings.setMaxDistance(distance);
        } else {
            settings.setCascade0Distance(distance);
        }
        return true;
    }

    private void editDistance(boolean outer) {
        try {
            SDFGISettings settings = snapshot();
            if (changeDistance(this, settings, outer)) {
                spacing.setText(Float.toString(settings.getBaseProbeSpacing()));
                minCellSize.setText(Float.toString(settings.getMinCellSize()));
            }
        } catch (IllegalArgumentException error) {
            JOptionPane.showMessageDialog(this, error.getMessage());
        }
    }

    static boolean cubic(String text) {
        try {
            return Float.parseFloat(text.strip().replace(',', '.')) == 1f;
        } catch (NumberFormatException pending) {
            return false;
        }
    }

    // 第一步：指定最细格长。第二步：勾选联动，间距和两个范围按钮只读。
    // 第三步：取消勾选，恢复手动值。场景和项目都保留之前的输入。
    static final class SpacingField extends JTextField {
        private String manual;

        SpacingField() {
            super(7);
        }

        String manualText() {
            return manual == null ? getText() : manual;
        }

        void loadManual(String text) {
            if (manual == null) {
                setText(text);
            } else {
                manual = text;
            }
        }

        void display(boolean linked, String pitch) {
            if (!linked) {
                if (manual != null) {
                    String value = manual;
                    manual = null;
                    setText(value);
                }
                return;
            }
            if (manual == null) {
                manual = getText();
            }
            String value;
            try {
                SDFGISettings preview = new SDFGISettings();
                preview.setMinCellSize(Float.parseFloat(pitch.strip().replace(',', '.')));
                preview.setLinkProbeSpacing(true);
                value = Float.toString(preview.getBaseProbeSpacing());
            } catch (IllegalArgumentException incomplete) {
                value = "";
            }
            if (!value.equals(getText())) {
                setText(value);
            }
        }
    }

    private void updateOptions() {
        boolean linked = linkProbeSpacing.isSelected();
        spacing.setEnabled(mode.isEnabled() && !linked);
        for (JButton distance : distances) {
            distance.setEnabled(spacing.isEnabled());
        }
        if (!changing) {
            changing = true;
            try {
                spacing.display(linked, minCellSize.getText());
            } finally {
                changing = false;
            }
        }
        linkDistanceFieldCascades.setEnabled(mode.isEnabled() && gpuDistanceField.isSelected());
        gpuDistanceFieldCascades.setEnabled(linkDistanceFieldCascades.isEnabled()
                && !linkDistanceFieldCascades.isSelected());
        surfaceCards.setEnabled(mode.isEnabled() && gpuDistanceField.isSelected());
        automaticVoxelLod.setEnabled(mode.isEnabled() && (gpuDistanceField.isSelected() || voxelOcclusion.isSelected()));
        nearBudgetPolicy.setEnabled(automaticVoxelLod.isEnabled() && automaticVoxelLod.isSelected());
        voxelLodBias.setEnabled(automaticVoxelLod.isEnabled());
        shaderVoxelization.setEnabled(mode.isEnabled() && gpuDistanceField.isSelected());
        triangleColor.setEnabled(shaderVoxelization.isEnabled() && shaderVoxelization.isSelected());
        incrementalTransforms.setEnabled(triangleColor.isEnabled() && triangleColor.isSelected());
        sharedVoxelization.setEnabled(mode.isEnabled() && !linked && gpuDistanceField.isSelected()
                && !shaderVoxelization.isSelected()
                && voxelOcclusion.isSelected() && "64".equals(visibilityGridSize.getSelectedItem())
                && cubic(yScale.getText()));
        asyncFarField.setEnabled(mode.isEnabled() && farField.isSelected());
        unifiedSkySH.setEnabled(mode.isEnabled() && readSkyLight.isSelected());
        matchSkyIntensity.setEnabled(unifiedSkySH.isEnabled() && unifiedSkySH.isSelected());
        openBoundary.setEnabled(mode.isEnabled());
        automaticTraceSteps.setEnabled(mode.isEnabled());
        steps.setEnabled(mode.isEnabled() && !automaticTraceSteps.isSelected());
        boolean shared = sharedVoxelization.isEnabled() && sharedVoxelization.isSelected();
        minCellSize.setEnabled(mode.isEnabled() && !shared);
        gpuGridSize.setEnabled(minCellSize.isEnabled() && gpuDistanceField.isSelected());
        // Only the renderer knows whether a requested CPU far field is actually in use.
        smoothDistanceTransition.setEnabled(gpuGridSize.isEnabled() && openBoundary.isSelected());
        halfJumpFlood.setEnabled(gpuGridSize.isEnabled() && "128".equals(gpuGridSize.getSelectedItem()));
        halfVisibility.setEnabled(mode.isEnabled() && voxelOcclusion.isSelected()
                && "128".equals(visibilityGridSize.getSelectedItem()));
    }

    // The two current choices map directly to the existing project and J3O flag.
    static final class TraceMode extends JComboBox<String> {
        TraceMode() {
            super(new String[]{message("Render.sdfgi.off"), message("Render.sdfgi.software")});
        }

        void setSoftware(boolean active) {
            setSelectedIndex(active ? 1 : 0);
        }

        boolean software() {
            return getSelectedIndex() == 1;
        }
    }

    private void showSettings() {
        for (var component : getComponents()) {
            if (component != mode && component != defaults
                    && !(component instanceof JLabel label && label.getLabelFor() == mode)) {
                component.setVisible(mode.software());
            }
        }
        revalidate();
        repaint();
    }

    static JComboBox<String> policyChoice() {
        return new JComboBox<>(java.util.Arrays.stream(SDFGISettings.NearBudgetPolicy.values())
                .map(Enum::name).toArray(String[]::new));
    }

    static JComboBox<String> gridSizeChoice() {
        return new JComboBox<>(new String[]{"64", "128"});
    }

    private JTextField field(String key, int column, int row) {
        return field(key, column, row, new JTextField(7));
    }

    private <T extends JComponent> T field(String key, int column, int row, T value) {
        JLabel label = new JLabel(message("Render.sdfgi." + key));
        label.setLabelFor(value);
        value.setName(key);
        String tip = tooltip(key, false);
        label.setToolTipText(tip);
        value.setToolTipText(tip);
        add(label, constraints(column, row));
        GridBagConstraints cell = constraints(column + 1, row);
        if ("worldIndex".equals(key)) {
            cell.gridwidth = 3;
        }
        cell.weightx = 1;
        cell.fill = GridBagConstraints.HORIZONTAL;
        add(value, cell);
        return value;
    }

    void setEditable(boolean editable) {
        for (var component : getComponents()) {
            component.setEnabled(editable);
        }
        updateOptions();
    }

    void load(SDFGISettings settings) {
        changing = true;
        try {
            mode.setSoftware(settings.isEnabled());
            halfResolution.setSelected(settings.isHalfResolution());
            fastReconstruction.setSelected(settings.isFastReconstruction());
            gpuDistanceField.setSelected(settings.isGpuDistanceField());
            surfaceCards.setSelected(settings.isSurfaceCards());
            automaticVoxelLod.setSelected(settings.isAutomaticVoxelLod());
            nearBudgetPolicy.setSelectedItem(settings.getNearBudgetPolicy().name());
            voxelLodBias.setText(Integer.toString(settings.getVoxelLodBias()));
            farField.setSelected(settings.isFarField());
            asyncFarField.setSelected(settings.isAsyncFarField());
            voxelOcclusion.setSelected(settings.isVoxelOcclusion());
            sharedVoxelization.setSelected(settings.isSharedVoxelization());
            shaderVoxelization.setSelected(settings.isShaderVoxelization());
            triangleColor.setSelected(settings.isTriangleColor());
            incrementalTransforms.setSelected(settings.isIncrementalTransforms());
            sdfShadows.setSelected(settings.isSdfShadows());
            halfJumpFlood.setSelected(settings.isHalfJumpFlood());
            visibilityGridSize.setSelectedItem(String.valueOf(settings.getVisibilityGridSize()));
            halfVisibility.setSelected(settings.isHalfVisibility());
            propagationCells.setText(String.valueOf(settings.getPropagationCells()));
            useOcclusion.setSelected(settings.isUseOcclusion());
            readSkyLight.setSelected(settings.isReadSkyLight());
            unifiedSkySH.setSelected(settings.isUnifiedSkySH());
            matchSkyIntensity.setSelected(settings.isMatchSkyIntensity());
            openBoundary.setSelected(settings.isOpenBoundary());
            smoothDistanceTransition.setSelected(settings.isSmoothDistanceTransition());
            automaticTraceSteps.setSelected(settings.isAutomaticTraceSteps());
            cachedBounces.setSelected(settings.isCachedBounces());
            bounceCount.setText(String.valueOf(settings.getBounceCount()));
            bounceFeedback.setText(String.valueOf(settings.getBounceFeedback()));
            probeBias.setText(String.valueOf(settings.getProbeBias()));
            yScale.setText(String.valueOf(settings.getYScale()));
            updateFrames.setText(String.valueOf(settings.getUpdateFrames()));
            convergenceFrames.setText(String.valueOf(settings.getConvergenceFrames()));
            linkProbeSpacing.setSelected(settings.isLinkProbeSpacing());
            spacing.loadManual(Float.toString(settings.getManualProbeSpacing()));
            minCellSize.setText(Float.toString(settings.getMinCellSize()));
            gpuGridSize.setSelectedItem(Integer.toString(settings.getGpuGridSize()));
            linkDistanceFieldCascades.setSelected(settings.isLinkDistanceFieldCascades());
            gpuDistanceFieldCascades.setText(Integer.toString(settings.getGpuDistanceFieldCascades()));
            cascades.setText(Integer.toString(settings.getProbeCascades()));
            probes.setText(Integer.toString(settings.getMaxProbesPerFrame()));
            rays.setText(Integer.toString(settings.getRaysPerProbe()));
            steps.setText(Integer.toString(settings.getMaxTraceSteps()));
            intensity.setText(Float.toString(settings.getIntensity()));
            history.setText(Float.toString(settings.getHysteresis()));
            bias.setText(Float.toString(settings.getNormalBias()));
            worldIndex.setText(settings.getWorldIndex());
            streamMiB.setText(Integer.toString(settings.getStreamMiB()));
            gpuTargetMs.setText(Float.toString(settings.getGpuTargetMs()));
        } finally {
            changing = false;
        }
        updateOptions();
    }

    SDFGISettings snapshot() {
        SDFGISettings settings = new SDFGISettings();
        settings.setLinkProbeSpacing(linkProbeSpacing.isSelected());
        settings.setHalfJumpFlood(halfJumpFlood.isSelected());
        settings.setVisibilityGridSize(Integer.parseInt((String) visibilityGridSize.getSelectedItem()));
        settings.setHalfVisibility(halfVisibility.isSelected());
        read(propagationCells, value -> settings.setPropagationCells(Integer.parseInt(value)));
        settings.setUseOcclusion(useOcclusion.isSelected());
        settings.setReadSkyLight(readSkyLight.isSelected());
        settings.setUnifiedSkySH(unifiedSkySH.isSelected());
        settings.setMatchSkyIntensity(matchSkyIntensity.isSelected());
        settings.setOpenBoundary(openBoundary.isSelected());
        settings.setSmoothDistanceTransition(smoothDistanceTransition.isSelected());
        settings.setAutomaticTraceSteps(automaticTraceSteps.isSelected());
        settings.setCachedBounces(cachedBounces.isSelected());
        read(bounceCount, value -> settings.setBounceCount(Integer.parseInt(value)));
        read(bounceFeedback, value -> settings.setBounceFeedback(Float.parseFloat(value)));
        read(probeBias, value -> settings.setProbeBias(Float.parseFloat(value)));
        read(yScale, value -> settings.setYScale(Float.parseFloat(value)));
        read(updateFrames, value -> settings.setUpdateFrames(Integer.parseInt(value)));
        read(convergenceFrames, value -> settings.setConvergenceFrames(Integer.parseInt(value)));
        settings.setEnabled(mode.software());
        settings.setHalfResolution(halfResolution.isSelected());
        settings.setFastReconstruction(fastReconstruction.isSelected());
        settings.setGpuDistanceField(gpuDistanceField.isSelected());
        settings.setSurfaceCards(surfaceCards.isSelected());
        settings.setAutomaticVoxelLod(automaticVoxelLod.isSelected());
        settings.setNearBudgetPolicy(SDFGISettings.NearBudgetPolicy.valueOf((String) nearBudgetPolicy.getSelectedItem()));
        read(voxelLodBias, value -> settings.setVoxelLodBias(Integer.parseInt(value)));
        settings.setFarField(farField.isSelected());
        settings.setAsyncFarField(asyncFarField.isSelected());
        settings.setVoxelOcclusion(voxelOcclusion.isSelected());
        settings.setSharedVoxelization(sharedVoxelization.isSelected());
        settings.setShaderVoxelization(shaderVoxelization.isSelected());
        settings.setTriangleColor(triangleColor.isSelected());
        settings.setIncrementalTransforms(incrementalTransforms.isSelected());
        settings.setSdfShadows(sdfShadows.isSelected());
        read(spacing, value -> settings.setBaseProbeSpacing(Float.parseFloat(value)));
        read(minCellSize, value -> settings.setMinCellSize(Float.parseFloat(value)));
        settings.setGpuGridSize(Integer.parseInt((String) gpuGridSize.getSelectedItem()));
        settings.setLinkDistanceFieldCascades(linkDistanceFieldCascades.isSelected());
        read(gpuDistanceFieldCascades, value -> settings.setGpuDistanceFieldCascades(Integer.parseInt(value)));
        read(cascades, value -> settings.setProbeCascades(Integer.parseInt(value)));
        read(probes, value -> settings.setMaxProbesPerFrame(Integer.parseInt(value)));
        read(rays, value -> settings.setRaysPerProbe(Integer.parseInt(value)));
        read(steps, value -> settings.setMaxTraceSteps(Integer.parseInt(value)));
        read(intensity, value -> settings.setIntensity(Float.parseFloat(value)));
        read(history, value -> settings.setHysteresis(Float.parseFloat(value)));
        read(bias, value -> settings.setNormalBias(Float.parseFloat(value)));
        read(worldIndex, settings::setWorldIndex);
        read(streamMiB, value -> settings.setStreamMiB(Integer.parseInt(value)));
        read(gpuTargetMs, value -> settings.setGpuTargetMs(Float.parseFloat(value)));
        return settings;
    }

    private static void read(JTextField field, java.util.function.Consumer<String> setter) {
        try {
            String value = (field instanceof SpacingField input ? input.manualText() : field.getText()).strip();
            setter.accept("worldIndex".equals(field.getName()) ? value : value.replace(',', '.'));
        } catch (IllegalArgumentException error) {
            String id = "Render.sdfgi." + field.getName();
            throw new IllegalArgumentException(message("Render.sdfgi.invalid",
                    message(id), message(id + ".tip")), error);
        }
    }
}
