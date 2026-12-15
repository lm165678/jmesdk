/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.texture.Image;
import com.jme3.vt.ProjectPagePacks;
import com.jme3.vt.VtPoolSettings;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import static com.jme3.gde.core.j2seproject.PsoPropertiesPanelProvider.message;

/** Isolated Swing and project-settings smoke test. No IDE, renderer or user assets are needed. */
public final class VtPoolPanelSmoke {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("vt-pool-panel");
        Path marker = root.resolve(ProjectPagePacks.MARKER);
        try {
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "compute=false\nsparseHits=true\npoolSide.DXT1=9\n");
            var initial = new VtPoolSettings(16, 64, 12, true, 40, Map.of(Image.Format.DXT1, 9));
            var edited = new AtomicReference<VtPoolSettings>();
            SwingUtilities.invokeAndWait(() -> edited.set(edit(initial)));
            require(initial.sideFor(Image.Format.DXT1) == 9, "Original snapshot changed");
            require(ProjectPagePacks.apply(root, true, 128, -0.25f, edited.get()) == 0, "Unexpected repack");
            var values = ProjectPagePacks.settings(root);
            require(edited.get().equals(VtPoolSettings.from(values)), "Pool settings did not round-trip");
            require(!values.containsKey("poolSide.DXT1"), "Cleared override persisted");
            require("false".equals(values.getProperty("compute")) && "true".equals(values.getProperty("sparseHits")),
                    "Unrelated settings changed");
            System.out.println("PASS VT project controls, layout, estimates, overrides and settings round trip");
        } finally {
            Files.deleteIfExists(marker);
            Files.deleteIfExists(marker.getParent());
            Files.deleteIfExists(root);
        }
    }

    private static VtPoolSettings edit(VtPoolSettings initial) {
        var error = new AtomicReference<String>();
        var panel = new VtPoolPanel(error::set);
        panel.load(true, 128, -0.25f, initial);
        require(panel.enabledAtStartup() && panel.pageSize() == 128 && panel.lodBias() == -0.25f, "General options");
        require(panel.pools().equals(initial) && error.get() == null, "Initial snapshot");
        var general = (JScrollPane) panel.getComponentAt(0);
        var fields = (Container) general.getViewport().getView();
        var formats = (Container) panel.getComponentAt(1);
        var scroll = (JScrollPane) find(formats, JScrollPane.class, null);
        JTable table = (JTable) scroll.getViewport().getView();
        require(table.getRowCount() == VtPoolSettings.formats().size(), "Missing format rows");
        for (int[] size : new int[][]{{320, 240}, {640, 420}, {980, 660}, {320, 240}}) {
            panel.setSize(size[0], size[1]);
            panel.setSelectedIndex(0);
            layout(panel);
            require(fields.getHeight() <= general.getViewport().getHeight() || general.getVerticalScrollBar().isVisible(),
                    "General options are clipped at " + size[0]);
            panel.setSelectedIndex(1);
            layout(panel);
            require(scroll.getViewport().getHeight() > 0, "No room for table at " + size[0]);
            require(table.getWidth() >= table.getMinimumSize().width, "Clipped columns at " + size[0]);
            require(table.getWidth() <= scroll.getViewport().getWidth() || scroll.getHorizontalScrollBar().isVisible(),
                    "Missing horizontal scroll at " + size[0]);
        }
        int dxt1 = VtPoolSettings.formats().indexOf(Image.Format.DXT1);
        int rgba = VtPoolSettings.formats().indexOf(Image.Format.RGBA16F);
        require(table.getValueAt(dxt1, 1).equals(9), "Override did not load");
        require(table.getValueAt(rgba, 4).toString().endsWith("*"), "Budget warning missing");
        var pageSize = (JComboBox<?>) ((JLabel) find(fields, JLabel.class, "Vt.pageSize")).getLabelFor();
        require(!table.getValueAt(rgba, 3).toString().endsWith("*"), "Initial pool should fit");
        pageSize.setSelectedItem(256);
        require(table.getValueAt(rgba, 3).toString().endsWith("*"), "Estimate did not follow page size");
        pageSize.setSelectedItem(128);
        choose(table, dxt1, 0);
        require(panel.pools().overrides.isEmpty(), "Inherit did not clear override");
        choose(table, rgba, 48);
        require(error.get() != null, "Growth below an override should be rejected");
        var grow = (JCheckBox) find(fields, JCheckBox.class, "Vt.grow");
        grow.doClick(0);
        require(error.get() == null && !panel.pools().autoGrow, "Disabled growth should ignore maximum");
        grow.doClick(0);
        var label = (JLabel) find(fields, JLabel.class, "Vt.maxSide");
        var max = (JSpinner) label.getLabelFor();
        var input = ((JSpinner.DefaultEditor) max.getEditor()).getTextField();
        input.setText("65");
        require(error.get() != null, "Out-of-range input must not be saved");
        input.setText("56");
        require(error.get() == null, "Growth limit should accept the override");
        require(panel.pools().maxPoolSide == 56, "Typed maximum did not commit");
        require(panel.pools().sideFor(Image.Format.RGBA16F) == 48 && panel.pools().sideFor(Image.Format.DXT1) == 16,
                "Effective pool sizes");
        return panel.pools();
    }

    private static void choose(JTable table, int row, int side) {
        require(table.editCellAt(row, 1), "Override editor unavailable");
        var editor = (JComboBox<?>) table.getEditorComponent();
        editor.setSelectedItem(side == 0 ? message("Vt.inherit") : side);
        require(!table.isEditing(), "Override selection did not commit");
    }

    private static Component find(Container container, Class<?> type, String key) {
        for (Component child : container.getComponents()) {
            if (type.isInstance(child) && (key == null
                    || child instanceof JCheckBox box && message(key).equals(box.getText())
                    || child instanceof JLabel label && message(key).equals(label.getText()))) {
                return child;
            }
        }
        throw new AssertionError("Missing " + type + " " + key);
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof Container group) {
                layout(group);
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
