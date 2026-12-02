package com.jme3.gde.terraineditor;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.material.Material;
import java.awt.GridLayout;
import java.lang.reflect.Field;
import java.util.Map;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Isolated material-settings validation and undo check; does not start SDK. */
public final class TerrainSurfaceSettingsSmoke {
    private static Object field(Object object, String name) throws Exception {
        Field member = object.getClass().getDeclaredField(name);
        member.setAccessible(true);
        return member.get(object);
    }

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                DesktopAssetManager assets = new DesktopAssetManager(true);
                Material material = new Material(assets, "Common/MatDefs/Terrain/AdvancedPBRTerrain.j3md");
                material.setBoolean("EnvironmentLighting", false);
                JPanel panel = new JPanel(new GridLayout(0, 2));
                TerrainSurfaceSettings form = TerrainSurfaceSettings.append(material, -1, panel);
                Map<String, JCheckBox> flags = (Map<String, JCheckBox>) field(form, "toggles");
                if (flags.get("TerrainSurfaceFeatures").isSelected()) {
                    throw new AssertionError("Legacy material must retain its default path");
                }
                flags.get("TerrainSurfaceFeatures").setSelected(true);
                flags.get("TerrainWorldMapping").setSelected(true);
                ((JComboBox<?>) field(form, "blend")).setSelectedIndex(2);
                Map<String, JTextField> values = (Map<String, JTextField>) field(form, "numbers");
                values.get("TerrainParallaxSteps").setText("24");
                TerrainMaterialSettingsEdit edit = new TerrainMaterialSettingsEdit(material, form.readOrWarn(), () -> { });
                edit.sceneRedo();
                if (!Boolean.TRUE.equals(material.getParamValue("TerrainSurfaceFeatures"))
                        || !Integer.valueOf(24).equals(material.getParamValue("TerrainParallaxSteps"))
                        || !"WorldTileSize_3".equals(TerrainMaterialSupport.scale(material, 3))) {
                    throw new AssertionError("Surface settings did not apply");
                }
                material.setFloat("GiBias", 2f);
                edit.sceneUndo();
                if (Boolean.TRUE.equals(material.getParamValue("TerrainSurfaceFeatures"))
                        || !Float.valueOf(2f).equals(material.getParamValue("GiBias"))
                        || !Boolean.FALSE.equals(material.getParamValue("EnvironmentLighting"))) {
                    throw new AssertionError("Undo touched unrelated lighting parameters");
                }
                edit.sceneRedo();
                JPanel layer = new JPanel(new GridLayout(0, 2));
                TerrainSurfaceSettings layerForm = TerrainSurfaceSettings.append(material, 2, layer);
                Map<String, JTextField> layerValues = (Map<String, JTextField>) field(layerForm, "numbers");
                layerValues.get("NormalStrength_2").setText("0.7");
                layerValues.get("WorldTileSize_2").setText("12");
                layerForm.readOrWarn().accept(material);
                if (!Float.valueOf(0.7f).equals(material.getParamValue("NormalStrength_2"))
                        || !Float.valueOf(12f).equals(material.getParamValue("WorldTileSize_2"))) {
                    throw new AssertionError("Layer controls did not apply");
                }
                System.out.println("TERRAIN_SURFACE_SETTINGS_PASS: defaults, global/layer values, world scale, undo/redo");
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        System.exit(0);
    }
}
