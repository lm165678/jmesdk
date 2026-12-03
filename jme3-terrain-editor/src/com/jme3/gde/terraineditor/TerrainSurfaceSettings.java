package com.jme3.gde.terraineditor;

import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;

/**
 * Optional terrain surface controls. Read controls on EDT, apply on the scene thread.
 * 第一步：在 Terrain PBR settings 启用 Surface features；旧材质默认关闭。
 * 第二步：World mapping 使用每层 World tile size（世界单位），与网格尺寸无关。
 * 第三步：Surface layers 配置 Height；Height blend 使用其线性 R 通道。
 * 第四步：按需启用远近双尺度、宏观色差、去平铺或近处 POM。
 * Disabling Surface features restores the legacy ordered-alpha sampling path.
 * Missing height maps use 0.5. Legacy detail normals reuse the layer normal; optional
 * generated microdetail uses an independent RGB normal / A roughness-variation map.
 * POM changes only shading, not silhouettes, terrain heights or collision.
 * 第五步：Detail preservation 使用更窄的去重复过渡和重定向法线混合。
 * 每层 Roughness floor 限制干燥地面的最低粗糙度；0 不限制。
 * 关闭 Detail preservation 恢复原着色分支；不增加渲染 pass。
 * 独立 DetailMap 仅开启时在近处额外采样；基础改进不需要额外贴图。
 */
final class TerrainSurfaceSettings {
    private final Map<String, JCheckBox> toggles = new LinkedHashMap<>();
    private final Map<String, JTextField> numbers = new LinkedHashMap<>();
    private final Map<String, float[]> ranges = new LinkedHashMap<>();
    private final Map<String, JTextField> colors = new LinkedHashMap<>();
    private JComboBox<String> blend;
    private final JPanel panel;

    private TerrainSurfaceSettings(JPanel panel) {
        this.panel = panel;
    }

    static TerrainSurfaceSettings append(Material source, int layer, JPanel panel) {
        TerrainSurfaceSettings form = new TerrainSurfaceSettings(panel);
        if (source.getMaterialDef().getMaterialParam("TerrainSurfaceFeatures") == null) {
            return form;
        }
        if (layer >= 0) {
            String suffix = "_" + layer;
            form.number(source, "WorldTileSize" + suffix, "World tile size", 4f, 0.001f, 100000f);
            form.number(source, "NormalStrength" + suffix, "Normal strength", 1f, 0f, 8f);
            form.number(source, "DetailNormalStrength" + suffix, "Detail normal strength", 0f, 0f, 4f);
            form.number(source, "DetailNormalTiling" + suffix, "Detail tiling multiplier", 4f, 0.001f, 128f);
            if (source.getMaterialDef().getMaterialParam("DetailRoughnessStrength" + suffix) != null) {
                form.number(source, "DetailRoughnessStrength" + suffix, "Detail roughness variation", 0.15f, 0f, 1f);
                form.number(source, "MicroNormalStrength" + suffix, "Independent micro normal strength", 1f, 0f, 4f);
                form.number(source, "MicroDetailTiling" + suffix, "Independent micro tiling", 8f, .001f, 1024f);
                form.number(source, "HeightMapTiling" + suffix, "Height map tiling multiplier", 1f, .001f, 1024f);
            }
            form.number(source, "RoughnessContrast" + suffix, "Roughness contrast", 1f, 0f, 8f);
            form.number(source, "RoughnessBias" + suffix, "Roughness bias", 0f, -1f, 1f);
            if (source.getMaterialDef().getMaterialParam("RoughnessFloor" + suffix) != null) {
                form.number(source, "RoughnessFloor" + suffix, "Roughness floor (detail preservation)", 0f, 0f, 1f);
            }
            form.number(source, "AoStrength" + suffix, "AO strength", 1f, 0f, 1f);
            form.number(source, "HeightScale" + suffix, "Height contrast", 1f, 0f, 8f);
            form.number(source, "HeightBias" + suffix, "Height bias", 0f, -1f, 1f);
            form.number(source, "ParallaxDepth" + suffix, "POM depth (world units)", 0.035f, 0f, 10f);
            return form;
        }
        form.toggle(source, "TerrainSurfaceFeatures", "Enable terrain surface features", false);
        if (source.getMaterialDef().getMaterialParam("TerrainDetailPreservation") != null) {
            form.toggle(source, "TerrainDetailPreservation", "Detail preservation (sharper blends / normals)", false);
        }
        form.toggle(source, "TerrainWorldMapping", "World mapping (tile size in world units)", false);
        form.blend = new JComboBox<>(new String[]{"Ordered alpha (legacy)", "Normalized weights", "Height blend"});
        int mode = source.getParamValue("TerrainBlendMode") instanceof Number number ? number.intValue() : 0;
        form.blend.setSelectedIndex(Math.max(0, Math.min(2, mode)));
        form.row("Layer blending", form.blend);
        form.number(source, "TerrainHeightTransition", "Height blend transition", 0.2f, 0.001f, 1f);
        form.toggle(source, "TerrainMacroVariation", "Macro color variation", false);
        form.number(source, "TerrainMacroScale", "Macro frequency (1 / world units)", 0.005f, 0.000001f, 10f);
        form.number(source, "TerrainMacroStrength", "Macro strength", 0.25f, 0f, 1f);
        form.color(source, "TerrainMacroColorA", "Macro tint A (linear RGB)", new ColorRGBA(0.8f, 0.88f, 0.75f, 1f));
        form.color(source, "TerrainMacroColorB", "Macro tint B (linear RGB)", new ColorRGBA(1.05f, 1f, 0.92f, 1f));
        form.toggle(source, "TerrainDualScale", "Near / far dual scale", false);
        form.number(source, "TerrainNearDistance", "Dual scale start distance", 60f, 0f, 100000f);
        form.number(source, "TerrainFarDistance", "Dual scale end distance", 180f, 0.001f, 100000f);
        form.number(source, "TerrainFarScale", "Far UV scale multiplier", 0.25f, 0.001f, 8f);
        form.number(source, "TerrainFarNormalStrength", "Far normal strength", 0.65f, 0f, 4f);
        form.toggle(source, "TerrainDetailNormals", "Enable layer detail normals", false);
        if (source.getMaterialDef().getMaterialParam("TerrainMicroDetailDistance") != null) {
            form.number(source, "TerrainMicroDetailDistance", "Independent detail end distance", 12f, 0.01f, 1000f);
        }
        form.toggle(source, "TerrainDetile", "Stochastic tiling (extra texture reads)", false);
        if (source.getMaterialDef().getMaterialParam("TerrainDetileFar") != null) {
            form.toggle(source, "TerrainDetileFar", "Keep stochastic tiling at far distances", false);
        }
        form.number(source, "TerrainDetileDistance", "Stochastic tiling end distance", 64f, 0.001f, 100000f);
        form.toggle(source, "TerrainParallax", "Near POM (8-32 steps; extra texture reads)", false);
        form.number(source, "TerrainParallaxSteps", "POM steps (integer)", 16f, 8f, 32f);
        form.number(source, "TerrainParallaxDistance", "POM end distance", 25f, 0.001f, 100000f);
        return form;
    }

    Consumer<Material> readOrWarn() {
        Map<String, Object> values = new LinkedHashMap<>();
        try {
            toggles.forEach((name, field) -> values.put(name, field.isSelected()));
            numbers.forEach((name, field) -> {
                float value = Float.parseFloat(field.getText().trim());
                float[] range = ranges.get(name);
                if (!Float.isFinite(value) || value < range[0] || value > range[1]) {
                    throw new IllegalArgumentException(name + " must be between " + range[0] + " and " + range[1]);
                }
                if (name.equals("TerrainParallaxSteps")) {
                    if (value != Math.floor(value)) {
                        throw new IllegalArgumentException("POM steps must be an integer.");
                    }
                    values.put(name, (int) value);
                } else {
                    values.put(name, value);
                }
            });
            colors.forEach((name, field) -> {
                String[] components = field.getText().trim().split("[,\\s]+");
                if (components.length != 3) {
                    throw new IllegalArgumentException("Macro tints need three nonnegative linear RGB values.");
                }
                float[] rgb = new float[3];
                for (int i = 0; i < 3; i++) {
                    rgb[i] = Float.parseFloat(components[i]);
                    if (!Float.isFinite(rgb[i]) || rgb[i] < 0f) {
                        throw new IllegalArgumentException("Macro tint components must be finite and nonnegative.");
                    }
                }
                values.put(name, new ColorRGBA(rgb[0], rgb[1], rgb[2], 1f));
            });
            if (blend != null) {
                values.put("TerrainBlendMode", blend.getSelectedIndex());
                if ((Float) values.get("TerrainFarDistance") <= (Float) values.get("TerrainNearDistance")) {
                    throw new IllegalArgumentException("Dual scale end must be greater than its start distance.");
                }
            }
        } catch (IllegalArgumentException failure) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    "Invalid terrain surface settings: " + failure.getMessage(), NotifyDescriptor.INFORMATION_MESSAGE));
            return null;
        }
        return material -> values.forEach((name, value) -> {
            if (value instanceof Boolean flag) {
                material.setBoolean(name, flag);
            } else if (value instanceof Integer integer) {
                material.setInt(name, integer);
            } else if (value instanceof ColorRGBA color) {
                material.setColor(name, color);
            } else {
                material.setFloat(name, (Float) value);
            }
        });
    }

    private void row(String name, JComponent input) {
        JLabel label = new JLabel(name);
        label.setLabelFor(input);
        panel.add(label);
        panel.add(input);
    }

    private void toggle(Material source, String name, String label, boolean fallback) {
        JCheckBox field = new JCheckBox(label, source.getParamValue(name) instanceof Boolean value ? value : fallback);
        toggles.put(name, field);
        row("", field);
    }

    private void number(Material source, String name, String label, float fallback, float min, float max) {
        float initial = source.getParamValue(name) instanceof Number value ? value.floatValue() : fallback;
        JTextField field = new JTextField(Float.toString(initial), 10);
        field.setToolTipText(min + " .. " + max);
        numbers.put(name, field);
        ranges.put(name, new float[]{min, max});
        row(label, field);
    }

    private void color(Material source, String name, String label, ColorRGBA fallback) {
        ColorRGBA initial = source.getParamValue(name) instanceof ColorRGBA value ? value : fallback;
        JTextField field = new JTextField(initial.r + ", " + initial.g + ", " + initial.b, 16);
        colors.put(name, field);
        row(label, field);
    }
}
