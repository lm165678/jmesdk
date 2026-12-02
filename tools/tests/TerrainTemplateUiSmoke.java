package com.jme3.gde.terraineditor;

import java.lang.reflect.Field;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Isolated EDT checks; does not start the SDK or scene application. */
public final class TerrainTemplateUiSmoke {
    private static Object field(Object instance, String name) throws Exception {
        Field field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                com.formdev.flatlaf.FlatDarkLaf.setup();
                CreateTerrainVisualPanel1 size = new CreateTerrainVisualPanel1();
                if (!size.getAdvancedMaterialCheckBox().isSelected() || size.getLegacyMaterialCheckBox().isSelected()) {
                    throw new AssertionError("Advanced PBR must be the default");
                }
                size.getLegacyMaterialCheckBox().doClick();
                if (size.getAdvancedMaterialCheckBox().isEnabled()) {
                    throw new AssertionError("Legacy material must take priority");
                }
                size.getLegacyMaterialCheckBox().doClick();
                if (!size.getAdvancedMaterialCheckBox().isEnabled()) {
                    throw new AssertionError("Advanced choice did not restore");
                }
                TerrainEditorTopComponent editor = new TerrainEditorTopComponent();
                JTable table = (JTable) field(editor, "textureTable");
                JLabel target = (JLabel) field(editor, "paintTargetLabel");
                DefaultTableModel model = (DefaultTableModel) table.getModel();
                model.addRow(new Object[]{"Layer 1", 0, 0, 16f, 1f, 0f, 0});
                model.addRow(new Object[]{"Layer 2", 1, 1, 16f, 1f, 0f, 1});
                table.setRowSelectionInterval(1, 1);
                if (!target.getText().endsWith("Layer 2")) {
                    throw new AssertionError("Paint target follows selected row");
                }
                var button = table.prepareRenderer(table.getCellRenderer(1, 1), 1, 1);
                if (!button.getBackground().equals(table.getSelectionBackground())) {
                    throw new AssertionError("Texture button selection highlight");
                }
                table.clearSelection();
                if (!target.getText().contains("select a layer")) {
                    throw new AssertionError("Missing selection hint");
                }
                CreateTerrainVisualPanel2 wizard = new CreateTerrainVisualPanel2();
                wizard.getHeightmapTypeComboBox().setSelectedItem("Built-in template");
                JComboBox<?> choices = (JComboBox<?>) field(wizard, "templateChoice");
                if (choices.getItemCount() != TerrainTemplate.ALL.length) {
                    throw new AssertionError("Available templates");
                }
                for (int index = 0; index < choices.getItemCount(); index++) {
                    choices.setSelectedIndex(index);
                    TerrainTemplate.Heightmap height = wizard.templateHeightmap(257, 2f);
                    height.load();
                    if (height.getHeightMap().length != 257 * 257) {
                        throw new AssertionError("Requested height sample count");
                    }
                    TerrainTemplate template = (TerrainTemplate) choices.getSelectedItem();
                    if (template.preview().getIconWidth() <= 0) {
                        throw new AssertionError("Bundled template preview");
                    }
                }
                System.out.println("TERRAIN_TEMPLATE_UI_PASS: selected row, texture button, empty selection, available previews/heights");
            } catch (Exception exception) {
                throw new RuntimeException(exception);
            }
        });
        System.exit(0);
    }
}
