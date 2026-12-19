package com.jme3.gde.core.scene.instances;

import static com.jme3.gde.core.assets.WorldEditorMessages.text;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.math.FastMath;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.ClusteredInstancedNode;
import com.jme3.scene.instancing.InstancedNode;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;

/**
 * EDT inspector backed by scene-owned snapshots. Values are local to the group.
 * 第一步：在属性面板 Instance List 选择一行，双击修改位置、欧拉角（度）或缩放。
 * 第二步：Add 复制该行，Delete 键或按钮删除选中行。最后一个模板仅在本次会话保留。
 * 第三步：ClusteredInstanceNode 可修改叶容量、CPU 剔除后点击 Rebuild Tree。引擎在下一次使用树时重建。
 */
public final class InstanceListPanel extends JPanel {
    private record Row(Spatial source, String name, float[] values) {
        static Row snapshot(Spatial source) {
            Transform transform = source.getLocalTransform();
            Vector3f t = transform.getTranslation();
            Vector3f s = transform.getScale();
            float[] r = transform.getRotation().toAngles(null);
            return new Row(source, source.getName(), new float[]{t.x, t.y, t.z,
                r[0] * FastMath.RAD_TO_DEG, r[1] * FastMath.RAD_TO_DEG, r[2] * FastMath.RAD_TO_DEG,
                s.x, s.y, s.z});
        }
    }

    private List<Row> rows = List.of();
    private final JTable table = new JTable(new Model());
    private final JButton addButton = new JButton(text("instanceAdd"));
    private final JButton deleteButton = new JButton(text("instanceDelete"));
    private final JPanel tree = new JPanel(new GridLayout(0, 2, 4, 2));
    private final JCheckBox cpu = new JCheckBox(text("instanceCpu"));
    private final JSpinner capacity = new JSpinner(new SpinnerNumberModel(32, 4, 1024, 1));
    private final JLabel label = new JLabel();
    private SceneRequest scene;
    private InstancedNode owner;
    private int revision;

    private final javax.swing.event.ChangeListener edits = event -> EventQueue.invokeLater(() -> {
        if (isShowing() && !table.isEditing()) {
            refreshRows();
        }
    });

    private void refreshRows() {
        if (owner != null) {
            showOwner(scene, owner, null);
        }
    }

    public InstanceListPanel() {
        super(new BorderLayout(4, 4));
        JPanel actions = new JPanel(new BorderLayout(4, 0));
        JPanel buttons = new JPanel(new GridLayout(1, 2, 4, 0));
        buttons.add(addButton);
        buttons.add(deleteButton);
        actions.add(label, BorderLayout.CENTER);
        actions.add(buttons, BorderLayout.EAST);
        add(actions, BorderLayout.NORTH);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.putClientProperty("terminateEditOnFocusLost", true);
        table.getColumnModel().getColumn(0).setPreferredWidth(130);
        table.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "removeInstances");
        table.getActionMap().put("removeInstances", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                removeSelected();
            }
        });
        add(new JScrollPane(table), BorderLayout.CENTER);
        addButton.addActionListener(e -> {
            Spatial source = table.getSelectedRow() >= 0 ? rows.get(table.getSelectedRow()).source()
                    : rows.isEmpty() ? null : rows.get(0).source();
            InstancedNode target = owner;
            submit(changed -> InstanceItems.add(target, source, changed));
        });
        deleteButton.addActionListener(e -> removeSelected());
        tree.add(new JLabel(text("instanceCapacity")));
        tree.add(capacity);
        tree.add(cpu);
        JButton rebuild = new JButton(text("instanceRebuild"));
        rebuild.setToolTipText(text("instanceRebuildHint"));
        rebuild.addActionListener(e -> {
            try {
                capacity.commitEdit();
                var settings = new InstanceOptions(InstanceSceneEdit.Mode.CLUSTERED,
                        (Integer) capacity.getValue(), cpu.isSelected());
                var target = (ClusteredInstancedNode) owner;
                submit(changed -> InstanceItems.configure(target, settings, changed));
            } catch (java.text.ParseException invalid) {
                WorldEditorSupport.error(invalid);
            }
        });
        tree.add(rebuild);
        add(tree, BorderLayout.SOUTH);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        var undo = org.openide.util.Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class);
        if (undo != null) {
            undo.addChangeListener(edits);
        }
    }

    @Override
    public void removeNotify() {
        var undo = org.openide.util.Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class);
        if (undo != null) {
            undo.removeChangeListener(edits);
        }
        super.removeNotify();
    }

    private void removeSelected() {
        if (table.isEditing() || table.getSelectedRowCount() == 0) {
            return;
        }
        var sources = java.util.Arrays.stream(table.getSelectedRows()).mapToObj(i -> rows.get(i).source()).toList();
        InstancedNode target = owner;
        submit(changed -> InstanceItems.remove(target, sources, changed));
    }

    private void submit(Function<Runnable, AbstractUndoableSceneEdit> factory) {
        var request = scene;
        var target = owner;
        SceneApplication.getApplication().enqueue(() -> {
            InstanceSceneAction.edit(request, target, factory);
            return null;
        });
    }

    /** EDT only. Passing null clears all references when the scene closes. */
    public void showOwner(SceneRequest request, InstancedNode target, Spatial selected) {
        int ticket = ++revision;
        boolean reset = target != owner || request != scene;
        scene = request;
        owner = target;
        if (reset || target == null) {
            if (table.isEditing()) {
                table.getCellEditor().cancelCellEditing();
            }
            rows = List.of();
            ((Model) table.getModel()).fireTableDataChanged();
            tree.setVisible(false);
            addButton.setEnabled(false);
            deleteButton.setEnabled(false);
        }
        if (target == null) {
            return;
        }
        var previous = java.util.Arrays.stream(table.getSelectedRows())
                .mapToObj(i -> rows.get(i).source()).collect(java.util.stream.Collectors.toSet());
        SceneApplication.getApplication().enqueue(() -> {
            var snapshot = InstanceItems.children(target).stream().map(Row::snapshot).toList();
            boolean template = InstanceItems.hasTemplate(target);
            int leaf = target instanceof ClusteredInstancedNode hism ? hism.getLeafCapacity() : 0;
            boolean culling = target instanceof ClusteredInstancedNode hism && hism.isCpuClusterCullingEnabled();
            EventQueue.invokeLater(() -> {
                if (ticket != revision || SceneApplication.getApplication().getCurrentSceneRequest() != request) {
                    return;
                }
                rows = snapshot;
                label.setText(text("instanceList") + " (" + rows.size() + ")");
                addButton.setEnabled(!rows.isEmpty() || template);
                deleteButton.setEnabled(!rows.isEmpty());
                tree.setVisible(leaf > 0);
                if (leaf > 0) {
                    capacity.setValue(leaf);
                    cpu.setSelected(culling);
                }
                ((Model) table.getModel()).fireTableDataChanged();
                for (int i = 0; i < rows.size(); i++) {
                    Spatial source = rows.get(i).source();
                    if (source == selected || selected == null && previous.contains(source)) {
                        table.addRowSelectionInterval(i, i);
                        if (source == selected) {
                            table.scrollRectToVisible(table.getCellRect(i, 0, true));
                        }
                    }
                }
            });
            return null;
        });
    }

    private final class Model extends AbstractTableModel {
        private final String[] headers = {text("instanceName"), "X", "Y", "Z", "RX°", "RY°", "RZ°", "SX", "SY", "SZ"};

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return headers.length;
        }

        @Override
        public String getColumnName(int column) {
            return headers[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            Row entry = rows.get(row);
            return column == 0 ? entry.name() : entry.values()[column - 1];
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column > 0;
        }

        @Override
        public void setValueAt(Object input, int row, int column) {
            final float value;
            try {
                value = Float.parseFloat(input.toString());
                if (!Float.isFinite(value) || column >= 7 && value == 0f) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException error) {
                WorldEditorSupport.error(new IllegalArgumentException(text("instanceNumber")));
                return;
            }
            Spatial source = rows.get(row).source();
            InstancedNode target = owner;
            submit(changed -> {
                Transform next = source.getLocalTransform().clone();
                int axis = (column - 1) % 3;
                if (column <= 3) {
                    next.getTranslation().set(axis, value);
                } else if (column <= 6) {
                    float[] angles = next.getRotation().toAngles(null);
                    angles[axis] = value * FastMath.DEG_TO_RAD;
                    next.getRotation().fromAngles(angles);
                } else {
                    next.getScale().set(axis, value);
                }
                return InstanceItems.transform(target, source, next, changed);
            });
        }
    }
}
