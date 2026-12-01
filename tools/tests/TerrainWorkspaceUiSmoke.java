package com.jme3.gde.terraineditor;

import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

/** Native Swing layout check with synthetic layer rows; never launches the SDK. */
public final class TerrainWorkspaceUiSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]);
        Files.createDirectories(output);
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame("Terrain workspace isolated check");
            try {
                com.formdev.flatlaf.FlatDarkLaf.setup();
                TerrainEditorTopComponent editor = new TerrainEditorTopComponent();
                var pbr = TerrainEditorTopComponent.class.getDeclaredField("pbrTerrain");
                pbr.setAccessible(true);
                pbr.set(editor, true);
                JTable table = find(editor, JTable.class);
                var model = (javax.swing.table.DefaultTableModel) table.getModel();
                model.addRow(new Object[]{"Layer 1", 0, 0, 16f, 0.85f, 0f});
                var renderers = TerrainEditorTopComponent.class.getDeclaredMethod("clearTextureRenderers");
                renderers.setAccessible(true);
                renderers.invoke(editor);
                editor.updateTextureCountLabel(11);
                require(!model.isCellEditable(0, 0), "Layer label must not accept meaningless text");
                require(model.isCellEditable(0, 4), "PBR roughness editable");
                JTabbedPane tabs = find(editor, JTabbedPane.class);
                frame.setContentPane(editor);
                frame.setLocation(-10000, -10000);
                frame.setVisible(true);
                for (int width : new int[]{360, 720, 1280}) {
                    frame.setSize(width, 380);
                    frame.validate();
                    // Deliver the responsive grid update synchronously for this fixture.
                    for (Component component : editor.getComponents()) {
                        for (var listener : component.getComponentListeners()) {
                            listener.componentResized(new java.awt.event.ComponentEvent(component,
                                    java.awt.event.ComponentEvent.COMPONENT_RESIZED));
                        }
                    }
                    frame.validate();
                    for (int tab = 0; tab < tabs.getTabCount(); tab++) {
                        tabs.setSelectedIndex(tab);
                        frame.validate();
                        require(tabs.getWidth() <= editor.getWidth(), "Tabs fit width " + width);
                        save(editor, output.resolve("terrain-" + width + "-" + tab + ".png"));
                    }
                }
                CreateTerrainWizardPanel1 wizard = new CreateTerrainWizardPanel1();
                CreateTerrainVisualPanel1 panel = (CreateTerrainVisualPanel1) wizard.getComponent();
                require(!panel.getLegacyMaterialCheckBox().isSelected(), "Legacy material defaults off");
                require(panel.getLegacyMaterialCheckBox().getText().equals("Use legacy material"), "English SDK label");
                require(TerrainMessages.uiLocale(java.util.Locale.SIMPLIFIED_CHINESE, null,
                        path -> false).equals(java.util.Locale.ENGLISH), "English-only SDK on Chinese OS");
                require(TerrainMessages.uiLocale(java.util.Locale.SIMPLIFIED_CHINESE, null,
                        path -> path.endsWith("_zh_CN.properties")).equals(java.util.Locale.SIMPLIFIED_CHINESE),
                        "Installed Chinese SDK translation");
                require(java.util.ResourceBundle.getBundle("com.jme3.gde.terraineditor.TerrainMessages",
                        java.util.Locale.SIMPLIFIED_CHINESE, TerrainMessages.class.getClassLoader(),
                        java.util.ResourceBundle.Control.getNoFallbackControl(java.util.ResourceBundle.Control.FORMAT_PROPERTIES))
                        .getString("legacyMaterial").equals("使用遗留材质"), "Chinese label resource");
                require(find(panel, javax.swing.JLabel.class).getText().equals("Create terrain"), "Neutral creation title");
                require(wizard.isValid(), "Default terrain settings valid");
                panel.getTotalSizeField().setText("257");
                require(!wizard.isValid(), "Reject non-power-of-two quads");
                panel.getTotalSizeField().setText("256");
                panel.getVertexSpacingField().setText("NaN");
                require(!wizard.isValid(), "Reject invalid spacing");
                panel.getVertexSpacingField().setText("2");
                require(wizard.isValid(), "Scaled terrain valid");
                frame.setContentPane(panel);
                frame.setSize(600, 450);
                frame.validate();
                save(panel, output.resolve("terrain-wizard.png"));
                System.out.println("PASS: native Swing at 360/720/1280, layer label/PBR editing, wizard validation");
            } catch (Exception exception) {
                throw new RuntimeException(exception);
            } finally {
                frame.dispose();
            }
        });
        System.exit(0);
    }

    private static void save(Component component, Path path) throws Exception {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        component.paint(graphics);
        graphics.dispose();
        ImageIO.write(image, "png", path.toFile());
    }

    private static <T> T find(Container parent, Class<T> type) {
        for (Component component : parent.getComponents()) {
            if (type.isInstance(component)) {
                return type.cast(component);
            }
            if (component instanceof Container child) {
                T value = find(child, type);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
