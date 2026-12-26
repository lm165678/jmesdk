/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.scene.plugins.sdf.SDFGISettings;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JOptionPane;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import static com.jme3.gde.core.j2seproject.PsoPropertiesPanelProvider.message;

/**
 * Compact EDT inspector for sparse J3O overrides. A checked row owns its
 * value even if it happens to equal the current project default.
 * <pre>
 * 第一步：在 WorldSetting → RayFlux 选择软件光追预设，或逐项覆盖项目参数。
 * 预设固定软件光追的覆盖范围、网格和照明选项，其他值与项目相同时继续继承。此时还未修改场景。
 * 悬停在左列可查看参数作用和继承规则，右列也会显示参数说明。
 * 需要更细的距离场时，单独勾选 Finest cell size 并填 0.0625。GPU 近场可将 GPU grid size 设为 128。
 * 可见度与距离场分辨率可独立覆盖。距离按钮只覆盖探针间距和格长，其他值仍可继承。
 * 如要单独启用缓存反弹，勾选 Cached bounces 的覆盖和值，设置反弹次数 2 至 4。
 * 第二步：Apply 后保存 J3O。未勾选的值跟随项目，勾选的开关可在右列明确关闭。
 * 如需按场景启用统一积分，开启环境光，勾选“天光与反弹光统一 SH 积分”的覆盖和值并 Apply。
 * 室外可勾选“开放距离场边界”的覆盖和值，Apply 后保存。默认关闭，取消覆盖恢复继承。
 * 使用独立 GPU 近场、开放边界且无 CPU 远场时，勾选“平滑距离过渡”的覆盖和值，Apply 后保存 J3O。
 * 取消右侧勾选可单独关闭距离过渡，取消左侧勾选可恢复项目设置。
 * 勾选“自动追踪步数”的覆盖和值可按射线距离追踪，取消右侧的勾选恢复手动步数。
 * 第三步：取消勾选并 Apply 恢复单项继承，用 Inherit all 恢复所有项目值。
 * </pre>
 */
public final class SdfGiSceneFields extends JPanel {
    private static final Set<String> PRESET_OVERRIDES = Set.of(
            "sdfgi.enabled", "sdfgi.baseProbeSpacing", "sdfgi.minCellSize", "sdfgi.gpuGridSize",
            "sdfgi.gpuDistanceFieldCascades", "sdfgi.linkDistanceFieldCascades",
            "sdfgi.probeCascades", "sdfgi.halfJumpFlood", "sdfgi.visibilityGridSize", "sdfgi.halfVisibility",
            "sdfgi.useOcclusion", "sdfgi.readSkyLight", "sdfgi.unifiedSkySH", "sdfgi.cachedBounces",
            "sdfgi.bounceCount", "sdfgi.bounceFeedback", "sdfgi.intensity", "sdfgi.gpuDistanceField",
            "sdfgi.automaticVoxelLod", "sdfgi.voxelLodBias", "sdfgi.surfaceCards", "sdfgi.voxelOcclusion",
            "sdfgi.shaderVoxelization", "sdfgi.triangleColor", "sdfgi.incrementalTransforms", "sdfgi.asyncFarField");
    private final Properties project = new Properties();
    private final Map<String, Row> rows = new LinkedHashMap<>();
    private final JButton preset = new JButton(message("Render.sdfgi.preset"));
    private final JButton first = SdfGiFields.distanceButton(false);
    private final JButton last = SdfGiFields.distanceButton(true);
    private boolean editable;

    private record Row(JCheckBox override, JComponent value, String id) {
        void showValue(String text) {
            if (value instanceof SdfGiFields.TraceMode mode) {
                mode.setSoftware(Boolean.parseBoolean(text));
            } else if (value instanceof JCheckBox flag) {
                flag.setSelected(Boolean.parseBoolean(text));
            } else if (value instanceof JComboBox<?> choice) {
                choice.setSelectedItem(text);
            } else if (value instanceof SdfGiFields.SpacingField spacing) {
                spacing.loadManual(text);
            } else {
                ((JTextField) value).setText(text);
            }
        }

        String readValue() {
            if (value instanceof SdfGiFields.TraceMode mode) {
                return Boolean.toString(mode.software());
            }
            if (value instanceof JCheckBox flag) {
                return Boolean.toString(flag.isSelected());
            }
            if (value instanceof JComboBox<?> choice) {
                return (String) choice.getSelectedItem();
            }
            String text = (value instanceof SdfGiFields.SpacingField spacing
                    ? spacing.manualText() : ((JTextField) value).getText()).strip();
            return "sdfgi.worldIndex".equals(value.getName()) ? text : text.replace(',', '.');
        }
    }

    /** Reuses the project control labels, help and engine validation. */
    public SdfGiSceneFields() {
        super(new GridBagLayout());
        SDFGISettings.load(null, true).writeTo(project);
        add(new JLabel(message("Render.sdfgi.override")), cell(0, 0));
        add(new JLabel(message("Render.sdfgi.value")), cell(1, 0));
        row("enabled", "enabled");
        row("linkProbeSpacing", "linkProbeSpacing");
        row("baseProbeSpacing", "spacing");
        row("minCellSize", "minCellSize");
        row("gpuGridSize", "gpuGridSize");
        row("probeCascades", "cascades");
        row("linkDistanceFieldCascades", "linkDistanceFieldCascades");
        row("gpuDistanceFieldCascades", "gpuDistanceFieldCascades");
        row("halfJumpFlood", "halfJumpFlood");
        row("visibilityGridSize", "visibilityGridSize");
        row("halfVisibility", "halfVisibility");
        row("propagationCells", "propagationCells");
        row("useOcclusion", "useOcclusion");
        row("readSkyLight", "readSkyLight");
        row("unifiedSkySH", "unifiedSkySH");
        row("matchSkyIntensity", "matchSkyIntensity");
        row("openBoundary", "openBoundary");
        row("smoothDistanceTransition", "smoothDistanceTransition");
        row("cachedBounces", "cachedBounces");
        row("bounceCount", "bounceCount");
        row("bounceFeedback", "bounceFeedback");
        row("probeBias", "probeBias");
        row("yScale", "yScale");
        row("updateFrames", "updateFrames");
        row("convergenceFrames", "convergenceFrames");
        row("intensity", "intensity");
        row("normalBias", "normalBias");
        row("maxProbesPerFrame", "probes");
        row("raysPerProbe", "rays");
        row("automaticTraceSteps", "automaticTraceSteps");
        row("maxTraceSteps", "steps");
        row("hysteresis", "hysteresis");
        row("gpuTargetMs", "gpuTargetMs");
        row("halfResolution", "half");
        row("fastReconstruction", "fastReconstruction");
        row("gpuDistanceField", "gpuDistanceField");
        row("automaticVoxelLod", "automaticVoxelLod");
        row("nearBudgetPolicy", "nearBudgetPolicy");
        row("voxelLodBias", "voxelLodBias");
        row("surfaceCards", "surfaceCards");
        row("voxelOcclusion", "voxelOcclusion");
        row("sharedVoxelization", "sharedVoxelization");
        row("shaderVoxelization", "shaderVoxelization");
        row("triangleColor", "triangleColor");
        row("incrementalTransforms", "incrementalTransforms");
        row("farField", "farField");
        row("asyncFarField", "asyncFarField");
        row("sdfShadows", "sdfShadows");
        row("worldIndex", "worldIndex");
        row("streamMiB", "streamMiB");
        add(first, cell(0, rows.size() + 1));
        add(last, cell(1, rows.size() + 1));
        preset.setName("softwarePreset");
        preset.setToolTipText(message("Render.sdfgi.preset.tip"));
        GridBagConstraints placement = cell(0, rows.size() + 2);
        placement.gridwidth = 2;
        add(preset, placement);
        preset.addActionListener(event -> loadSoftwarePreset());
        showSettings(false);
        first.addActionListener(event -> editDistance(false));
        last.addActionListener(event -> editDistance(true));
        JTextField vertical = (JTextField) rows.get("sdfgi.yScale").value;
        var listener = new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent event) {
                updateGridOptions();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent event) {
                updateGridOptions();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent event) {
                updateGridOptions();
            }
        };
        vertical.getDocument().addDocumentListener(listener);
        JTextField pitch = (JTextField) rows.get("sdfgi.minCellSize").value;
        pitch.getDocument().addDocumentListener(listener);
        load(new Properties(), false);
    }

    private void loadSoftwarePreset() {
        Properties values = new Properties();
        SdfGiFields.softwarePreset().writeTo(values);
        // Also override conflicting project values, e.g. linked spacing or CPU far field.
        values.entrySet().removeIf(entry -> !PRESET_OVERRIDES.contains(entry.getKey())
                && entry.getValue().equals(project.get(entry.getKey())));
        load(values, editable);
    }

    private void editDistance(boolean outer) {
        try {
            Properties local = snapshot();
            Properties effective = new Properties();
            effective.putAll(project);
            effective.putAll(local);
            SDFGISettings settings = SDFGISettings.fromProperties(effective);
            if (SdfGiFields.changeDistance(this, settings, outer)) {
                local.setProperty("sdfgi.baseProbeSpacing", Float.toString(settings.getBaseProbeSpacing()));
                local.setProperty("sdfgi.minCellSize", Float.toString(settings.getMinCellSize()));
                load(local, editable);
            }
        } catch (IllegalArgumentException error) {
            JOptionPane.showMessageDialog(this, error.getMessage());
        }
    }

    private static GridBagConstraints cell(int x, int y) {
        GridBagConstraints cell = new GridBagConstraints();
        cell.gridx = x;
        cell.gridy = y;
        cell.anchor = GridBagConstraints.LINE_START;
        cell.fill = GridBagConstraints.HORIZONTAL;
        cell.insets = new Insets(2, 3, 2, 3);
        cell.weightx = x == 0 ? 0.7 : 0.3;
        return cell;
    }

    private void row(String property, String label) {
        String key = "sdfgi." + property;
        String id = "Render.sdfgi." + label;
        JCheckBox override = new JCheckBox(message(id));
        override.setName("override." + key);
        // A narrow Scene Detail dock must still leave space to edit the value.
        override.setMinimumSize(new Dimension(86, override.getPreferredSize().height));
        override.setToolTipText(SdfGiFields.tooltip(label, true));
        String defaultValue = project.getProperty(key);
        JComponent value;
        if ("enabled".equals(property)) {
            SdfGiFields.TraceMode mode = new SdfGiFields.TraceMode();
            mode.addActionListener(event -> showSettings(mode.software()));
            value = mode;
        } else if ("nearBudgetPolicy".equals(property)) {
            value = SdfGiFields.policyChoice();
        } else if ("gpuGridSize".equals(property) || "visibilityGridSize".equals(property)) {
            JComboBox<String> choice = SdfGiFields.gridSizeChoice();
            choice.addActionListener(event -> updateGridOptions());
            value = choice;
        } else if ("true".equals(defaultValue) || "false".equals(defaultValue)) {
            JCheckBox flag = new JCheckBox();
            flag.addActionListener(event -> updateGridOptions());
            value = flag;
        } else {
            value = "baseProbeSpacing".equals(property) ? new SdfGiFields.SpacingField() : new JTextField(6);
        }
        value.setMinimumSize(new Dimension(56, value.getPreferredSize().height));
        value.setName(key);
        value.getAccessibleContext().setAccessibleName(override.getText());
        value.setToolTipText(SdfGiFields.tooltip(label, false));
        Row row = new Row(override, value, id);
        rows.put(key, row);
        add(override, cell(0, rows.size()));
        add(value, cell(1, rows.size()));
        override.addActionListener(event -> {
            if (!override.isSelected()) {
                row.showValue(project.getProperty(key));
            }
            value.setEnabled(editable && override.isSelected());
            updateGridOptions();
        });
    }

    private void showSettings(boolean visible) {
        rows.forEach((key, row) -> {
            if (!"sdfgi.enabled".equals(key)) {
                row.override.setVisible(visible);
                row.value.setVisible(visible);
            }
        });
        first.setVisible(visible);
        last.setVisible(visible);
        revalidate();
        repaint();
    }

    private boolean checked(String property) {
        return ((JCheckBox) rows.get("sdfgi." + property).value).isSelected();
    }

    private void updateGridOptions() {
        boolean gpu = checked("gpuDistanceField");
        Row steps = rows.get("sdfgi.maxTraceSteps");
        steps.value.setEnabled(editable && steps.override.isSelected() && !checked("automaticTraceSteps"));
        Row budget = rows.get("sdfgi.nearBudgetPolicy");
        budget.value.setEnabled(editable && budget.override.isSelected() && checked("automaticVoxelLod"));
        boolean fine = "128".equals(rows.get("sdfgi.visibilityGridSize").readValue());
        boolean linked = checked("linkProbeSpacing");
        Row spacing = rows.get("sdfgi.baseProbeSpacing");
        spacing.override.setEnabled(editable && !linked);
        spacing.value.setEnabled(editable && !linked && spacing.override.isSelected());
        ((SdfGiFields.SpacingField) spacing.value).display(linked, rows.get("sdfgi.minCellSize").readValue());
        Row unified = rows.get("sdfgi.unifiedSkySH");
        unified.value.setEnabled(editable && unified.override.isSelected() && checked("readSkyLight"));
        Row match = rows.get("sdfgi.matchSkyIntensity");
        match.value.setEnabled(editable && match.override.isSelected()
                && checked("readSkyLight") && checked("unifiedSkySH"));
        Row sharing = rows.get("sdfgi.sharedVoxelization");
        Row shader = rows.get("sdfgi.shaderVoxelization");
        shader.value.setEnabled(editable && gpu && shader.override.isSelected());
        boolean sampling = gpu && checked("shaderVoxelization");
        Row triangle = rows.get("sdfgi.triangleColor");
        triangle.value.setEnabled(editable && sampling && triangle.override.isSelected());
        Row incremental = rows.get("sdfgi.incrementalTransforms");
        incremental.value.setEnabled(editable && sampling && checked("triangleColor")
                && incremental.override.isSelected());
        sharing.value.setEnabled(editable && !linked && !sampling && sharing.override.isSelected());
        boolean shared = !sampling && !linked && gpu && checked("voxelOcclusion") && checked("sharedVoxelization")
                && !fine && SdfGiFields.cubic(rows.get("sdfgi.yScale").readValue());
        Row transition = rows.get("sdfgi.smoothDistanceTransition");
        transition.value.setEnabled(editable && transition.override.isSelected()
                && gpu && !shared && checked("openBoundary"));
        first.setEnabled(editable && !linked);
        last.setEnabled(editable && !linked);
        Row jump = rows.get("sdfgi.halfJumpFlood");
        Row visibility = rows.get("sdfgi.halfVisibility");
        visibility.value.setEnabled(editable && visibility.override.isSelected() && checked("voxelOcclusion") && fine);
        Row cell = rows.get("sdfgi.minCellSize");
        Row countLink = rows.get("sdfgi.linkDistanceFieldCascades");
        countLink.value.setEnabled(editable && gpu && countLink.override.isSelected());
        Row count = rows.get("sdfgi.gpuDistanceFieldCascades");
        count.value.setEnabled(editable && gpu && count.override.isSelected() && !checked("linkDistanceFieldCascades"));
        Row grid = rows.get("sdfgi.gpuGridSize");
        jump.value.setEnabled(editable && jump.override.isSelected() && gpu && !shared
                && "128".equals(grid.readValue()));
        cell.value.setEnabled(editable && cell.override.isSelected() && !shared);
        grid.value.setEnabled(editable && grid.override.isSelected() && gpu && !shared);
    }

    /** Refresh inherited values after async project IO, retaining unsaved local edits. */
    public void setProjectDefaults(SDFGISettings settings) {
        settings.writeTo(project);
        rows.forEach((key, row) -> {
            if (!row.override.isSelected()) {
                row.showValue(project.getProperty(key));
            }
        });
        updateGridOptions();
    }

    /** Replace the scene selection. Empty properties inherit every project field. */
    public void load(Properties overrides, boolean allowEditing) {
        editable = allowEditing;
        preset.setEnabled(editable);
        rows.forEach((key, row) -> {
            boolean local = overrides.containsKey(key);
            row.override.setEnabled(editable);
            row.override.setSelected(local);
            row.showValue(overrides.getProperty(key, project.getProperty(key)));
            row.value.setEnabled(editable && local);
        });
        updateGridOptions();
    }

    /** Validate and normalize only selected keys, without expanding inherited defaults. */
    public Properties snapshot() {
        Properties values = new Properties();
        for (var entry : rows.entrySet()) {
            Row row = entry.getValue();
            if (row.override.isSelected()) {
                values.setProperty(entry.getKey(), row.readValue());
                try {
                    SDFGISettings.fromProperties(values);
                } catch (IllegalArgumentException error) {
                    row.value.requestFocusInWindow();
                    throw new IllegalArgumentException(message("Render.sdfgi.invalid",
                            row.override.getText(), message(row.id + ".tip")), error);
                }
            }
        }
        Properties normalized = new Properties();
        SDFGISettings.fromProperties(values).writeTo(normalized);
        normalized.keySet().retainAll(values.keySet());
        return normalized;
    }
}
