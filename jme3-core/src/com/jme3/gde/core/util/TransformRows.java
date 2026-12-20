/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.util;

import com.jme3.gde.core.properties.SceneExplorerProperty;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.HashMap;
import java.util.Map;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.TableModel;
import org.openide.explorer.propertysheet.PropertySheet;
import org.openide.windows.TopComponent;

/**
 * Hosts editable controls over the two columns of a local transform property.
 * The sheet owns sorting, category expansion and the underlying property model.
 * Unrecognized tables and multi-selection proxy properties retain their editors.
 */
final class TransformRows {
    private final JTable table;
    private final Map<Integer, TransformRow> rows = new HashMap<>();
    private final Map<String, Boolean> expanded = new HashMap<>();
    private boolean pending;

    static void install() {
        TopComponent.Registry registry = TopComponent.getRegistry();
        registry.getOpened().forEach(TransformRows::attach);
        registry.addPropertyChangeListener(event -> {
            if (TopComponent.Registry.PROP_TC_OPENED.equals(event.getPropertyName())
                    && event.getNewValue() instanceof TopComponent opened) {
                SwingUtilities.invokeLater(() -> attach(opened));
            }
        });
    }

    static void attach(Container root) {
        if (root instanceof JTable table && SwingUtilities.getAncestorOfClass(PropertySheet.class, table) != null
                && table.getClientProperty(TransformRows.class) == null) {
            table.putClientProperty(TransformRows.class, new TransformRows(table));
            return;
        }
        for (Component child : root.getComponents()) {
            if (child instanceof Container container) {
                attach(container);
            }
        }
    }

    private TransformRows(JTable table) {
        this.table = table;
        table.getModel().addTableModelListener(event -> schedule());
        table.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                schedule();
            }
        });
        table.addPropertyChangeListener("rowHeight", event -> schedule());
        table.addPropertyChangeListener("UI", event -> schedule());
        table.addPropertyChangeListener("tableCellEditor", event -> schedule());
        schedule();
    }

    private void schedule() {
        if (!pending) {
            pending = true;
            SwingUtilities.invokeLater(this::layout);
        }
    }

    private SceneExplorerProperty<?> property(int index) {
        TableModel model = table.getModel();
        if (index >= table.getRowCount() || table.getColumnCount() != 2) {
            return null;
        }
        Object item = model.getValueAt(table.convertRowIndexToModel(index), 0);
        if (item instanceof SceneExplorerProperty<?> property && TransformRow.supports(property)) {
            return property;
        }
        return null;
    }

    private void layout() {
        pending = false;
        // NetBeans can reuse a row number for a different selection or category.
        rows.entrySet().removeIf(entry -> {
            int index = entry.getKey();
            TransformRow row = entry.getValue();
            if (property(index) == row.property) {
                return false;
            }
            row.detach();
            table.remove(row);
            if (index < table.getRowCount()) {
                table.setRowHeight(index, table.getRowHeight());
            }
            return true;
        });
        for (int i = 0; i < table.getRowCount(); i++) {
            SceneExplorerProperty<?> property = property(i);
            if (property == null) {
                continue;
            }
            TransformRow row = rows.get(i);
            if (row == null) {
                String name = property.getName();
                row = new TransformRow(property, expanded.getOrDefault(name, false), open -> {
                    expanded.put(name, open);
                    schedule();
                });
                rows.put(i, row);
                table.add(row);
            }
            row.setVisible(table.getEditingRow() != i);
            int height = row.getPreferredSize().height;
            if (table.getRowHeight(i) != height) {
                table.setRowHeight(i, height);
            }
            Rectangle bounds = table.getCellRect(i, 0, true).union(table.getCellRect(i, 1, true));
            row.setBounds(bounds);
        }
    }
}
