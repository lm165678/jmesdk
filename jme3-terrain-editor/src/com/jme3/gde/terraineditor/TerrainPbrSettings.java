package com.jme3.gde.terraineditor;

import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import java.awt.GridLayout;
import java.util.function.Consumer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;

/** Swing controls for the ordinary PBR terrain material. Applies changes on the scene thread. */
final class TerrainPbrSettings {

    private TerrainPbrSettings() {
    }

    static Consumer<Material> show(Material snapshot, int layer) {
        if (layer >= 0) {
            return showLayer(snapshot, layer);
        }
        JCheckBox environment = new JCheckBox("Receive environment light",
                !Boolean.FALSE.equals(snapshot.getParamValue("EnvironmentLighting")));
        JCheckBox specularAa = new JCheckBox("Specular anti-aliasing",
                !Boolean.FALSE.equals(snapshot.getParamValue("UseSpecularAA")));
        JComboBox<String> normalType = new JComboBox<>(new String[]{"DirectX (−Y)", "OpenGL (+Y)"});
        normalType.setSelectedIndex(snapshot.getParamValue("NormalType") instanceof Number normal
                && normal.floatValue() > 0f ? 1 : 0);
        environment.setEnabled(snapshot.getMaterialDef().getMaterialParam("EnvironmentLighting") != null);
        JTextField sigma = new JTextField(Float.toString(param(snapshot, "SpecularAASigma", 1f)), 8);
        JTextField kappa = new JTextField(Float.toString(param(snapshot, "SpecularAAKappa", 0.18f)), 8);
        JPanel form = new JPanel(new GridLayout(0, 2, 12, 6));
        addRow(form, "Environment", environment);
        addRow(form, "Specular", specularAa);
        addRow(form, "Specular AA variance", sigma);
        addRow(form, "Specular AA threshold", kappa);
        addRow(form, "Normal convention", normalType);
        TerrainSurfaceSettings surface = TerrainSurfaceSettings.append(snapshot, layer, form);
        if (!confirm(form, "Terrain PBR settings")) {
            return null;
        }
        Consumer<Material> surfaceEdit = surface.readOrWarn();
        if (surfaceEdit == null) {
            return null;
        }
        final float variance;
        final float threshold;
        try {
            variance = readNonnegative(sigma);
            threshold = readNonnegative(kappa);
            if (variance > 1f || threshold > 1f) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException exception) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    "Specular AA values must be between 0 and 1.", NotifyDescriptor.INFORMATION_MESSAGE));
            return null;
        }
        boolean receiveEnvironment = environment.isSelected();
        boolean useSpecularAa = specularAa.isSelected();
        float convention = normalType.getSelectedIndex() == 1 ? 1f : -1f;
        return material -> {
            surfaceEdit.accept(material);
            if (material.getMaterialDef().getMaterialParam("EnvironmentLighting") != null) {
                material.setBoolean("EnvironmentLighting", receiveEnvironment);
            }
            material.setBoolean("UseSpecularAA", useSpecularAa);
            material.setFloat("SpecularAASigma", variance);
            material.setFloat("SpecularAAKappa", threshold);
            material.setFloat("NormalType", convention);
        };
    }

    private static Consumer<Material> showLayer(Material snapshot, int layer) {
        String emissionParam = "EmissiveColor_" + layer;
        String projectionParam = "UseTriPlanarMapping_" + layer;
        ColorRGBA value = snapshot.getParamValue(emissionParam) instanceof ColorRGBA emission
                ? emission : new ColorRGBA(0f, 0f, 0f, 0f);
        JCheckBox triPlanar = new JCheckBox("Use triplanar projection",
                Boolean.TRUE.equals(snapshot.getParamValue(projectionParam)));
        triPlanar.setToolTipText("The material-wide Tri-planar switch can also enable this projection.");
        JTextField red = new JTextField(Float.toString(value.r), 8);
        JTextField green = new JTextField(Float.toString(value.g), 8);
        JTextField blue = new JTextField(Float.toString(value.b), 8);
        JTextField maskGain = new JTextField(Float.toString(value.a == 0f && value.r == 0f
                && value.g == 0f && value.b == 0f ? 1f : value.a), 8);
        JPanel form = new JPanel(new GridLayout(0, 2, 12, 6));
        addRow(form, "Mapping", triPlanar);
        addRow(form, "Emissive red (linear)", red);
        addRow(form, "Emissive green (linear)", green);
        addRow(form, "Emissive blue (linear)", blue);
        addRow(form, "Emissive mask gain", maskGain);
        maskGain.setToolTipText("Scales the emissive mask in the Surface map alpha channel.");
        TerrainSurfaceSettings surface = TerrainSurfaceSettings.append(snapshot, layer, form);
        if (!confirm(form, "Terrain layer " + (layer + 1))) {
            return null;
        }
        Consumer<Material> surfaceEdit = surface.readOrWarn();
        if (surfaceEdit == null) {
            return null;
        }
        final ColorRGBA emission;
        try {
            emission = new ColorRGBA(readNonnegative(red), readNonnegative(green),
                    readNonnegative(blue), readNonnegative(maskGain));
        } catch (NumberFormatException exception) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    "Emissive values must be finite and non-negative.", NotifyDescriptor.INFORMATION_MESSAGE));
            return null;
        }
        boolean useTriplanar = triPlanar.isSelected();
        return material -> {
            surfaceEdit.accept(material);
            material.setColor(emissionParam, emission);
            material.setBoolean(projectionParam, useTriplanar);
        };
    }

    private static float param(Material material, String name, float fallback) {
        return material.getParamValue(name) instanceof Number number ? number.floatValue() : fallback;
    }

    private static float readNonnegative(JTextField field) {
        float value = Float.parseFloat(field.getText().trim());
        if (!Float.isFinite(value) || value < 0f) {
            throw new NumberFormatException();
        }
        return value;
    }

    private static void addRow(JPanel panel, String text, javax.swing.JComponent input) {
        JLabel label = new JLabel(text);
        label.setLabelFor(input);
        panel.add(label);
        panel.add(input);
    }

    private static boolean confirm(JPanel content, String title) {
        javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(content);
        scroll.setBorder(null);
        scroll.setPreferredSize(new java.awt.Dimension(640, Math.min(content.getPreferredSize().height + 10,
                Math.max(240, java.awt.Toolkit.getDefaultToolkit().getScreenSize().height * 2 / 3))));
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        return DialogDisplayer.getDefault().notify(new NotifyDescriptor.Confirmation(
                scroll, title, NotifyDescriptor.OK_CANCEL_OPTION)) == NotifyDescriptor.OK_OPTION;
    }
}

