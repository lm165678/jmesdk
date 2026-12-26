package com.jme3.gde.core.scene.vegetation;

import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.dnd.SpatialDataFlavor;
import com.jme3.gde.core.icons.EditorToolIcon;
import com.jme3.gde.core.icons.EditorWrapLayout;
import java.awt.BorderLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.TransferHandler;

/** Pure EDT view; scene traversal, model decoding and persistence belong to its host. */
final class VegetationEditorPanel extends JPanel implements javax.swing.Scrollable {
    interface Commands {
        void addModel();
        void loadType();
        void editType(VegetationStroke.BrushType type);
        void chooseLayer();
        void dropped(Transferable transferable);
        void changed(Settings settings);
        void exit();
    }

    record Settings(float radius, float strength, float collectionSize, int mode, boolean active,
                    List<VegetationStroke.BrushType> types, float fastCellSize) {
        Settings(float radius, float strength, float collectionSize, int mode, boolean active,
                List<VegetationStroke.BrushType> types) {
            this(radius, strength, collectionSize, mode, active, types, 0);
        }
    }

    private final DefaultListModel<VegetationStroke.BrushType> model = new DefaultListModel<>();
    final JList<VegetationStroke.BrushType> types = new JList<>(model) {
        @Override
        protected void processMouseEvent(MouseEvent event) {
            if (event.getID() == MouseEvent.MOUSE_PRESSED && event.getButton() == MouseEvent.BUTTON1) {
                int index = locationToIndex(event.getPoint());
                if (index >= 0 && getCellBounds(index, index).contains(event.getPoint())) {
                    if (isSelectedIndex(index)) {
                        removeSelectionInterval(index, index);
                    } else {
                        addSelectionInterval(index, index);
                    }
                    requestFocusInWindow();
                    event.consume();
                    return;
                }
            }
            super.processMouseEvent(event);
        }
    };
    private final JCheckBox active = new JCheckBox(WorldEditorMessages.text("vegetationActive"), false);
    private final JSpinner radius = new JSpinner(new SpinnerNumberModel(5.0, .1, 1000, .5));
    private final JSpinner strength = new JSpinner(new SpinnerNumberModel(1.0, .01, 1, .05));
    private final JSpinner collectionSize = new JSpinner(new SpinnerNumberModel(128.0, 1, 100_000, 16));
    final JComboBox<String> storage = new JComboBox<>(new String[]{
        WorldEditorMessages.text("fastOrdinary"), "FastInstancedNode"});
    final JSpinner cellSize = new JSpinner(new SpinnerNumberModel(16.0, .01, 100_000, 1));
    private final JComboBox<String> mode = new JComboBox<>(new String[]{WorldEditorMessages.text("vegetationPaint"),
        WorldEditorMessages.text("vegetation.ERASE"), WorldEditorMessages.text("vegetation.REPROJECT"), WorldEditorMessages.text("vegetation.CONVERT")});
    private final JTextArea status = textArea(WorldEditorMessages.text("vegetationHint"));
    private final Commands commands;

    VegetationEditorPanel(Commands commands) {
        super(new BorderLayout(8, 10));
        this.commands = commands;
        JPanel toolbar = new JPanel(new EditorWrapLayout());
        button(toolbar, "vegetationAddModel", "add", commands::addModel);
        button(toolbar, "vegetationLoadType", "load", commands::loadType);
        button(toolbar, "vegetationEditType", "instance", () -> {
            if (types.getSelectedValue() != null) {
                commands.editType(types.getSelectedValue());
            }
        });
        button(toolbar, "vegetationRemoveType", "remove", () -> {
            int[] selected = types.getSelectedIndices();
            for (int i = selected.length - 1; i >= 0; i--) {
                model.remove(selected[i]);
            }
            publish();
        });
        button(toolbar, "vegetationExit", "exit", commands::exit);
        button(toolbar, "fastPickLayer", "instance", commands::chooseLayer);
        add(toolbar, BorderLayout.NORTH);
        types.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        types.setFixedCellHeight(34);
        types.setCellRenderer((list, brush, index, selected, focus) -> {
            String prefix = brush.destination() == null ? "" : WorldEditorMessages.text("fastDirect") + " ";
            JCheckBox label = new JCheckBox(prefix + brush.type().getName(), selected);
            label.setOpaque(true);
            label.setFont(list.getFont());
            label.setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            label.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
            label.setToolTipText(brush.type().getModel());
            return label;
        });
        types.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                publish();
            }
        });
        TransferHandler imports = new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(SpatialDataFlavor.instance) || support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                        || org.openide.nodes.NodeTransfer.node(support.getTransferable(), org.openide.nodes.NodeTransfer.DND_COPY_OR_MOVE) != null;
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) {
                    return false;
                }
                commands.dropped(support.getTransferable());
                return true;
            }
        };
        types.setTransferHandler(imports);
        JScrollPane list = new JScrollPane(types);
        list.setBorder(javax.swing.BorderFactory.createTitledBorder(WorldEditorMessages.text("vegetationTypes")));
        list.setMinimumSize(new java.awt.Dimension(0, 80));
        list.setPreferredSize(new java.awt.Dimension(0, 160));
        JPanel settings = new JPanel(new java.awt.GridLayout(0, 2, 10, 8));
        addSetting(settings, "vegetationMode", mode);
        addSetting(settings, "fastStorage", storage);
        addSetting(settings, "fastNewCellSize", cellSize);
        cellSize.setEnabled(false);
        cellSize.setToolTipText(WorldEditorMessages.text("fastBrushHelp"));
        addSetting(settings, "vegetationRadius", radius);
        addSetting(settings, "vegetationStrength", strength);
        addSetting(settings, "vegetationCollectionSize", collectionSize);
        settings.add(active);
        settings.add(new JLabel(" "));
        JPanel center = new JPanel(new BorderLayout(8, 10));
        center.add(list, BorderLayout.CENTER);
        center.add(settings, BorderLayout.SOUTH);
        add(center, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        active.addActionListener(event -> publish());
        storage.addActionListener(event -> {
            if (storage.getSelectedIndex() == 0) {
                for (int i = 0; i < model.size(); i++) {
                    if (model.get(i).destination() != null) {
                        types.removeSelectionInterval(i, i);
                    }
                }
            }
            status(WorldEditorMessages.text(storage.getSelectedIndex() == 0 ? "vegetationHint" : "fastBrushHelp"));
            publish();
        });
        mode.addActionListener(event -> publish());
        for (JSpinner spinner : new JSpinner[]{radius, strength, collectionSize, cellSize}) {
            spinner.addChangeListener(event -> publish());
        }
    }

    void install(VegetationStroke.BrushType brush) {
        for (int index = 0; index < model.size(); index++) {
            if (model.get(index).destination() == brush.destination()
                    && model.get(index).type().getId().equals(brush.type().getId())) {
                model.set(index, brush);
                publish();
                return;
            }
        }
        model.addElement(brush);
        types.addSelectionInterval(model.size() - 1, model.size() - 1);
    }

    void useLayer(VegetationStroke.BrushType brush, float size) {
        storage.setSelectedIndex(1);
        types.clearSelection();
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).destination() == brush.destination()) {
                types.setSelectedIndex(i);
                status(WorldEditorMessages.text("fastDirect") + " " + brush.type().getName()
                        + " · " + WorldEditorMessages.text("fastCellSize") + " " + size);
                return;
            }
        }
        install(brush);
        status(WorldEditorMessages.text("fastDirect") + " " + brush.type().getName()
                + " · " + WorldEditorMessages.text("fastCellSize") + " " + size);
    }

    void status(String text) {
        status.setText(text);
    }

    void deactivate() {
        active.setSelected(false);
        publish();
    }

    void clear() {
        model.clear();
        active.setSelected(false);
        publish();
    }

    private void publish() {
        var selected = List.copyOf(types.getSelectedValuesList());
        boolean fast = storage.getSelectedIndex() == 1;
        cellSize.setEnabled(fast && mode.getSelectedIndex() == 0
                && (selected.isEmpty() || selected.stream().anyMatch(brush -> brush.destination() == null)));
        commands.changed(new Settings(((Number) radius.getValue()).floatValue(), ((Number) strength.getValue()).floatValue(),
                ((Number) collectionSize.getValue()).floatValue(), mode.getSelectedIndex(), active.isSelected(), selected,
                fast ? ((Number) cellSize.getValue()).floatValue() : 0));
    }

    private static void button(JPanel parent, String key, String icon, Runnable command) {
        JButton button = new JButton(WorldEditorMessages.text(key), new EditorToolIcon(icon));
        button.addActionListener(event -> command.run());
        parent.add(button);
    }

    private static void addSetting(JPanel parent, String key, javax.swing.JComponent component) {
        JLabel label = new JLabel(WorldEditorMessages.text(key));
        label.setLabelFor(component);
        component.setMinimumSize(new java.awt.Dimension(64, 24));
        parent.add(label);
        parent.add(component);
    }

    private static JTextArea textArea(String text) {
        JTextArea area = new JTextArea(text, 4, 0);
        area.setEditable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return area;
    }

    @Override
    public java.awt.Dimension getPreferredScrollableViewportSize() {
        return new java.awt.Dimension(420, 480);
    }

    @Override
    public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) {
        return 24;
    }

    @Override
    public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) {
        return Math.max(24, visible.height - 24);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() != null && getParent().getHeight() > getPreferredSize().height;
    }
}
