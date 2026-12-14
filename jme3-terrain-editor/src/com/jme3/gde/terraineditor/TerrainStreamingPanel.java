/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.terraineditor;

import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.scene.Node;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.vt.VirtualTerrain;
import java.awt.Component;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import javax.swing.*;

/**
 * 第一步：在地形编辑器打开 RVT / AVT，选择使用归一化 UV 的地表颜色槽。
 * 第二步：动态绘制指定独立的投影源，或留空使用磁盘页。按需勾选 AVT。
 * 第三步：保存 J3O，重启 VT 预览。清除两项并保存可恢复普通地形。
 */
final class TerrainStreamingPanel {
    private TerrainStreamingPanel() {
    }

    private record Settings(String slot, String source, float extent, float altitude, int resolution, int budget) {
    }

    static void open(Component parent, TerrainEditorController controller, SceneRequest request,
            BooleanSupplier current) {
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            if (!current.getAsBoolean() || !(controller.getTerrain(null) instanceof TerrainQuad terrain)) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(parent, "Select a terrain first."));
                return;
            }
            var material = terrain.getMaterial();
            var slots = new ArrayList<String>();
            for (var param : material.getMaterialDef().getMaterialParams()) {
                String name = param.getName();
                if (param.getVarType() == com.jme3.shader.VarType.Texture2D
                        && material.getMaterialDef().getMaterialParam("Vt" + name) != null
                        && !name.startsWith("Gi") && !name.contains("Normal")
                        && !name.contains("Metallic") && !name.contains("Alpha")) {
                    slots.add(name);
                }
            }
            slots.sort(String::compareTo);
            var names = new ArrayList<String>();
            names.add("");
            request.getRootNode().depthFirstTraversal(spatial -> {
                if (spatial != terrain && !spatial.hasAncestor(terrain)
                        && !(spatial instanceof Node node && terrain.hasAncestor(node))
                        && spatial.getName() != null && !spatial.getName().isBlank()) {
                    names.add(spatial.getName());
                }
            });
            Settings old = new Settings(VirtualTerrain.slot(terrain), VirtualTerrain.source(terrain),
                    VirtualTerrain.extent(terrain), VirtualTerrain.altitude(terrain),
                    VirtualTerrain.resolution(terrain), VirtualTerrain.priority(terrain));
            SwingUtilities.invokeLater(() -> {
                if (!current.getAsBoolean()) {
                    return;
                }
                Settings result = edit(parent, old, slots.toArray(String[]::new), names.toArray(String[]::new));
                if (result != null && current.getAsBoolean()) {
                    app.enqueue(() -> {
                        if (current.getAsBoolean() && controller.getTerrain(null) == terrain) {
                            VirtualTerrain.set(terrain, result.slot(), result.source(), result.extent(),
                                    result.altitude(), result.resolution(), result.budget());
                            controller.setNeedsSave(true);
                        }
                    });
                }
            });
        });
    }

    private static Settings edit(Component parent, Settings old, String[] slots, String[] names) {
        if (slots.length == 0) {
            JOptionPane.showMessageDialog(parent, "This material has no VT color slots.");
            return null;
        }
        JComboBox<String> slot = new JComboBox<>(slots);
        if (old.slot() != null) {
            slot.setSelectedItem(old.slot());
        }
        JComboBox<String> source = new JComboBox<>(names);
        if (old.source() != null) {
            source.setSelectedItem(old.source());
        }
        JCheckBox adaptive = new JCheckBox("Adaptive terrain (AVT)", old.budget() > 0);
        JSpinner extent = new JSpinner(new SpinnerNumberModel((double) old.extent(), .01, 1e9, 1));
        JSpinner height = new JSpinner(new SpinnerNumberModel((double) old.altitude(), .01, 1e9, 1));
        JSpinner pages = new JSpinner(new SpinnerNumberModel(old.budget() > 0 ? old.budget() : 61, 1, 2048, 1));
        JComboBox<Integer> resolution = new JComboBox<>(new Integer[]{
            256, 512, 1024, 2048, 4096, 8192, 16384, 32768, 65536, 131072, 262144
        });
        resolution.setSelectedItem(old.resolution());
        JPanel fields = new JPanel(new GridLayout(0, 2, 8, 5));
        fields.add(new JLabel("Color slot"));
        fields.add(slot);
        fields.add(new JLabel("RVT source (blank for disk)"));
        fields.add(source);
        fields.add(new JLabel("World width"));
        fields.add(extent);
        fields.add(new JLabel("Projection altitude"));
        fields.add(height);
        fields.add(new JLabel("Max resolution"));
        fields.add(resolution);
        fields.add(adaptive);
        fields.add(new JLabel("Priority pages"));
        fields.add(new JLabel("AVT page budget"));
        fields.add(pages);
        Object[] contents = {fields, "Use a centered square and normalized UVs. For PBR macro color enable surface features.",
            "Choose a unique source name. Hide the source with Cull Hint Always. Save and restart VT preview."};
        if (JOptionPane.showConfirmDialog(parent, contents, "Terrain virtual textures",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return null;
        }
        return new Settings((String) slot.getSelectedItem(), (String) source.getSelectedItem(),
                ((Number) extent.getValue()).floatValue(), ((Number) height.getValue()).floatValue(),
                (Integer) resolution.getSelectedItem(), adaptive.isSelected() ? (Integer) pages.getValue() : 0);
    }
}
