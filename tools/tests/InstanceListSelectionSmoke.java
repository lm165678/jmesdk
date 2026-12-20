package com.jme3.gde.core.scene.instances;

import com.jme3.scene.Geometry;
import com.jme3.scene.Spatial;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

/** Standalone EDT test of the Instance List selection passed to the scene explorer and viewer. */
public final class InstanceListSelectionSmoke {
    private final Spatial first = new Geometry("Box");
    private final Spatial second = new Geometry("Box");
    private final List<List<Spatial>> events = new ArrayList<>();
    private InstanceListPanel panel;
    private JTable table;

    public static void main(String[] args) throws Exception {
        new InstanceListSelectionSmoke().verify();
        System.out.println("INSTANCE_LIST_SELECTION_PASS");
    }

    private void verify() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            panel = new InstanceListPanel((scene, sources) -> events.add(sources));
            var layout = (BorderLayout) panel.getLayout();
            var scroll = (JScrollPane) layout.getLayoutComponent(BorderLayout.CENTER);
            table = (JTable) scroll.getViewport().getView();
            refresh(List.of());
            table.changeSelection(0, 0, false, false);
        });
        SwingUtilities.invokeAndWait(() -> {
            expect(List.of(first));
            table.changeSelection(1, 0, false, false);
        });
        SwingUtilities.invokeAndWait(() -> {
            expect(List.of(second));
            table.changeSelection(0, 0, true, false);
        });
        SwingUtilities.invokeAndWait(() -> {
            expect(List.of(first, second));
            refresh(List.of(first, second));
            if (table.getSelectedRowCount() != 2 || !panel.displays(second)) {
                throw new AssertionError("Refresh lost instance rows");
            }
        });
        SwingUtilities.invokeAndWait(() -> {
            if (!events.isEmpty()) {
                throw new AssertionError("Selection feedback loop");
            }
            table.changeSelection(0, 0, true, false);
        });
        SwingUtilities.invokeAndWait(() -> {
            expect(List.of(second));
            table.setRowSelectionInterval(0, 0);
            table.setRowSelectionInterval(1, 1);
        });
        SwingUtilities.invokeAndWait(() -> {
            expect(List.of(second));
            table.setRowSelectionInterval(0, 0);
            panel.showOwner(null, null, null);
        });
        SwingUtilities.invokeAndWait(() -> {
            if (!events.isEmpty() || table.getRowCount() != 0) {
                throw new AssertionError("Selection escaped a closed scene");
            }
        });
    }

    private void refresh(List<Spatial> selection) {
        panel.replaceRows(List.of(InstanceListPanel.Row.snapshot(first),
                InstanceListPanel.Row.snapshot(second)), selection);
    }

    private void expect(List<Spatial> expected) {
        if (!events.equals(List.of(expected))) {
            throw new AssertionError("Unexpected instances " + events);
        }
        events.clear();
    }
}