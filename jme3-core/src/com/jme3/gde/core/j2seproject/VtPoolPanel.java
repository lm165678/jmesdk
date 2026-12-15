/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.texture.Image;
import com.jme3.vt.VtPoolSettings;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.text.DefaultFormatter;
import static com.jme3.gde.core.j2seproject.PsoPropertiesPanelProvider.message;

/** EDT-only project controls. Estimates describe one atlas, not the sum of unused formats. */
final class VtPoolPanel extends JTabbedPane {
    private final JCheckBox enabled = new JCheckBox(message("Vt.enable"));
    private final JComboBox<Integer> sizes = new JComboBox<>(new Integer[]{64, 128, 256});
    private final JSpinner bias = new JSpinner(new SpinnerNumberModel(0d, -8d, 8d, .25d));
    private final JSpinner side = new JSpinner(new SpinnerNumberModel(32, 2, 64, 1));
    private final JSpinner budget = new JSpinner(new SpinnerNumberModel(256, 1, Integer.MAX_VALUE, 1));
    private final JSpinner uploads = new JSpinner(new SpinnerNumberModel(8, 1, 128, 1));
    private final JCheckBox grow = new JCheckBox(message("Vt.grow"));
    private final JSpinner maximum = new JSpinner(new SpinnerNumberModel(64, 2, 64, 1));
    private final List<JSpinner> numbers = List.of(bias, side, budget, uploads, maximum);
    private final EnumMap<Image.Format, Integer> overrides = new EnumMap<>(Image.Format.class);
    private final String inherit = message("Vt.inherit");
    private final FormatModel model = new FormatModel();
    private final JTable table = new JTable(model);
    private final JTextArea summary = note("", 3);
    private final Consumer<String> validation;
    private boolean busy;

    VtPoolPanel(Consumer<String> validation) {
        this.validation = validation;
        addTab(message("Vt.general"), general());
        addTab(message("Vt.formats"), formats());
        setBusy(true);
        sizes.addActionListener(event -> refresh());
        grow.addActionListener(event -> refresh());
        for (JSpinner spinner : numbers) {
            var text = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
            ((DefaultFormatter) text.getFormatter()).setCommitsOnValidEdit(true);
            text.addPropertyChangeListener("editValid", event -> refresh());
            spinner.addChangeListener(event -> refresh());
        }
    }

    private JComponent general() {
        var fields = new JPanel(new GridBagLayout());
        fields.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        var row = new GridBagConstraints();
        row.anchor = GridBagConstraints.NORTHWEST;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.insets = new Insets(4, 4, 4, 4);
        row.gridx = 0;
        row.gridy = 0;
        row.gridwidth = 2;
        fields.add(enabled, row);
        addField(fields, row, "Vt.pageSize", sizes);
        addField(fields, row, "Vt.bias", bias);
        addField(fields, row, "Vt.side", side);
        addField(fields, row, "Vt.budget", budget);
        addField(fields, row, "Vt.uploads", uploads);
        row.gridy++;
        fields.add(grow, row);
        addField(fields, row, "Vt.maxSide", maximum);
        row.gridy++;
        row.weighty = 1;
        fields.add(note(message("Vt.hint"), 5), row);
        var scroll = new JScrollPane(fields);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(fields.getFontMetrics(fields.getFont()).getHeight());
        return scroll;
    }

    private static void addField(JPanel fields, GridBagConstraints row, String key, JComponent input) {
        row.gridy++;
        row.gridwidth = 1;
        JLabel label = new JLabel(message(key));
        label.setLabelFor(input);
        fields.add(label, row);
        row.gridx = 1;
        row.weightx = 1;
        fields.add(input, row);
        row.gridx = 0;
        row.weightx = 0;
        row.gridwidth = 2;
    }

    static JTextArea note(String text, int rows) {
        var area = new JTextArea(text, rows, 30);
        area.setEditable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(new JLabel().getFont());
        return area;
    }

    private JComponent formats() {
        var panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        panel.add(summary, BorderLayout.NORTH);
        var options = new JComboBox<Object>();
        options.addItem(inherit);
        for (int n = 2; n <= 64; n++) {
            options.addItem(n);
        }
        table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(options));
        table.putClientProperty("terminateEditOnFocusLost", true);
        table.setRowHeight(Math.max(table.getRowHeight(), options.getPreferredSize().height));
        table.getTableHeader().setReorderingAllowed(false);
        table.setFillsViewportHeight(true);
        var metrics = table.getFontMetrics(table.getFont());
        var header = table.getTableHeader();
        var headerMetrics = header.getFontMetrics(header.getFont());
        String[] samples = {"SIGNED_RGTC2", inherit + "   ", "64 × 64", "9999.99 *", "9999.99 *"};
        int width = 0;
        for (int i = 0; i < samples.length; i++) {
            int pixels = Math.max(metrics.stringWidth(samples[i]), headerMetrics.stringWidth(model.getColumnName(i))) + 16;
            var column = table.getColumnModel().getColumn(i);
            column.setMinWidth(pixels);
            column.setPreferredWidth(pixels);
            width += pixels;
        }
        table.setPreferredScrollableViewportSize(new Dimension(width, 8 * table.getRowHeight()));
        var scroll = new JScrollPane(table);
        scroll.getViewport().addChangeListener(event -> {
            int mode = scroll.getViewport().getWidth() < table.getMinimumSize().width
                    ? JTable.AUTO_RESIZE_OFF : JTable.AUTO_RESIZE_ALL_COLUMNS;
            if (table.getAutoResizeMode() != mode) {
                table.setAutoResizeMode(mode);
            }
        });
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    void load(boolean startup, int size, float lodBias, VtPoolSettings settings) {
        enabled.setSelected(startup);
        sizes.setSelectedItem(size);
        bias.setValue((double) lodBias);
        side.setValue(settings.poolSide);
        budget.setValue(settings.budgetMiB);
        uploads.setValue(settings.uploadsPerFrame);
        grow.setSelected(settings.autoGrow);
        maximum.setValue(settings.maxPoolSide);
        overrides.clear();
        overrides.putAll(settings.overrides);
        setBusy(false);
    }

    void setBusy(boolean busy) {
        this.busy = busy;
        enabled.setEnabled(!busy);
        sizes.setEnabled(!busy);
        grow.setEnabled(!busy);
        table.setEnabled(!busy);
        for (JSpinner spinner : numbers) {
            spinner.setEnabled(!busy);
        }
        refresh();
    }

    boolean enabledAtStartup() {
        return enabled.isSelected();
    }

    int pageSize() {
        return (Integer) sizes.getSelectedItem();
    }

    float lodBias() {
        return ((Number) bias.getValue()).floatValue();
    }

    VtPoolSettings pools() {
        return new VtPoolSettings((Integer) side.getValue(), (Integer) budget.getValue(),
                (Integer) uploads.getValue(), grow.isSelected(), (Integer) maximum.getValue(), overrides);
    }

    private void refresh() {
        if (busy) {
            return;
        }
        maximum.setEnabled(grow.isSelected());
        summary.setText(message("Vt.estimates", pageSize(), side.getValue(), budget.getValue()));
        model.fireTableDataChanged();
        for (JSpinner spinner : numbers) {
            if (spinner.isEnabled() && !((JSpinner.DefaultEditor) spinner.getEditor()).getTextField().isEditValid()) {
                validation.accept(message("Vt.invalidNumber"));
                return;
            }
        }
        int largest = (Integer) side.getValue();
        for (int size : overrides.values()) {
            largest = Math.max(largest, size);
        }
        validation.accept(grow.isSelected() && largest > (Integer) maximum.getValue()
                ? message("Vt.invalidMax", largest) : null);
    }

    private final class FormatModel extends AbstractTableModel {
        private final List<Image.Format> formats = VtPoolSettings.formats();
        private final String[] headings = {message("Vt.format"), message("Vt.override"),
            message("Vt.slots"), message("Vt.initialMiB"), message("Vt.maxMiB")};

        @Override
        public int getColumnCount() {
            return headings.length;
        }

        @Override
        public String getColumnName(int column) {
            return headings[column];
        }

        @Override
        public int getRowCount() {
            return formats.size();
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 1;
        }

        @Override
        public Object getValueAt(int row, int column) {
            Image.Format format = formats.get(row);
            int initial = overrides.getOrDefault(format, (Integer) side.getValue());
            return switch (column) {
                case 0 -> format.name();
                case 1 -> overrides.containsKey(format) ? overrides.get(format) : inherit;
                case 2 -> initial + " × " + initial;
                case 3 -> estimate(format, initial);
                case 4 -> grow.isSelected() ? estimate(format, (Integer) maximum.getValue()) : "—";
                default -> throw new IndexOutOfBoundsException(column);
            };
        }

        private String estimate(Image.Format format, int poolSide) {
            long bytes = VtPoolSettings.estimateBytes(format, pageSize(), poolSide);
            String value = message("Vt.mib", bytes / 1048576d);
            return bytes > ((long) (Integer) budget.getValue() << 20) ? value + " *" : value;
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (value instanceof Integer n) {
                overrides.put(formats.get(row), n);
            } else {
                overrides.remove(formats.get(row));
            }
            refresh();
        }
    }
}
