package com.jme3.gde.core.scene.instances;

import static com.jme3.gde.core.assets.WorldEditorMessages.text;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneGraphUpdates;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.math.FastMath;
import com.jme3.math.Transform;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.FastInstancedNode;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;

/**
 * Constant-size editor for large static layers. No instance children or table model.
 * 第一步：右键普通静态 Geometry，选择 Tools 中的创建命令。保留原模型，创建同级空层。
 * 第二步：按局部坐标输入位置、角度、缩放并新增。已有层可直接右键打开实例编辑器。
 * 第三步：输入 ID 并读取，再修改或删除。关闭面板后可撤销、重做并保存 J3O。
 * 第四步：默认分块边长 16。输入新边长后单击“应用分块”，仅重建当前层，撤销恢复。
 * 新层沿用原模型的距离设置，仅接收阴影，不参与 RayFlux 体素化。
 */
public final class FastInstanceAction extends AbstractAction {
    private final Spatial source;
    private final SceneRequest request;

    public FastInstanceAction(Spatial source) {
        super(text(source instanceof FastInstancedNode ? "fastEdit" : "fastCreate"));
        this.source = source;
        request = SceneApplication.getApplication().getCurrentSceneRequest();
        setEnabled(InstanceSceneAction.active(request));
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        SceneApplication.getApplication().enqueue(() -> {
            if (!InstanceSceneAction.active(request)) {
                return null;
            }
            try {
                InstanceSceneAction.check(request, source);
                FastInstancedNode target;
                if (source instanceof FastInstancedNode layer) {
                    target = layer;
                } else {
                    Geometry mesh = (Geometry) source;
                    Node parent = mesh.getParent();
                    if (parent == null || mesh.isGrouped() || mesh.getMesh() == null
                            || mesh.getMesh().isAnimated() || mesh.getMesh().getMorphTargets().length != 0
                            || mesh.getMaterial() == null || mesh.getMaterial().isTransparent()
                            || mesh.getQueueBucket() != RenderQueue.Bucket.Opaque
                            || mesh.getMaterial().getMaterialDef().getMaterialParam("UseInstancing") == null) {
                        throw new IllegalArgumentException(text("fastSource"));
                    }
                    target = new FastInstancedNode(mesh.getName() + " (Fast)", mesh.getMesh(), mesh.getMaterial());
                    target.setDistanceCull(mesh.getLocalDistanceCull());
                    InstanceSceneAction.install(request, new AbstractUndoableSceneEdit() {
                        @Override
                        public void sceneRedo() {
                            parent.attachChild(target);
                            SceneGraphUpdates.update(parent);
                            InstanceSceneAction.refresh(request, List.of(parent), List.of(target));
                        }

                        @Override
                        public void sceneUndo() {
                            target.removeFromParent();
                            SceneGraphUpdates.update(parent);
                            InstanceSceneAction.refresh(request, List.of(parent), List.of(mesh));
                        }

                        @Override
                        public String getPresentationName() {
                            return text("fastCreate");
                        }
                    });
                }
                Transform seed = source == target ? new Transform() : source.getLocalTransform().clone();
                EventQueue.invokeLater(() -> {
                    if (InstanceSceneAction.active(request)) {
                        new Editor(request, target, seed).open();
                    }
                });
            } catch (RuntimeException failure) {
                WorldEditorSupport.error(failure);
            }
            return null;
        });
    }

    enum Operation {
        LOAD, ADD, APPLY, DELETE, RESIZE
    }

    static final class Resize extends AbstractUndoableSceneEdit {
        private final FastInstancedNode layer;
        private final float before;
        private final float after;
        private final Runnable changed;

        Resize(FastInstancedNode layer, float after, Runnable changed) {
            this.layer = layer;
            before = layer.getCellSize();
            this.after = after;
            this.changed = changed;
        }

        private void resize(float size) {
            layer.setCellSize(size);
            SceneGraphUpdates.update(layer);
            changed.run();
        }

        @Override
        public void sceneRedo() {
            resize(after);
        }

        @Override
        public void sceneUndo() {
            resize(before);
        }

        @Override
        public String getPresentationName() {
            return text("fastResize");
        }
    }

    static final class Change extends AbstractUndoableSceneEdit {
        private final FastInstancedNode layer;
        private final Transform before;
        private final Transform after;
        private final Runnable changed;
        private int id;

        Change(FastInstancedNode layer, int id, Transform value, Runnable changed) {
            this.layer = layer;
            this.id = id;
            this.before = id < 0 ? null : layer.getInstanceTransform(id, null);
            this.after = value == null ? null : value.clone();
            this.changed = changed;
        }

        int slot() {
            return id;
        }

        private void apply(Transform from, Transform to) {
            if (to == null) {
                layer.removeInstance(id);
            } else if (from == null) {
                int restored = layer.addInstance(to);
                if (id >= 0 && restored != id) {
                    layer.removeInstance(restored);
                    throw new IllegalStateException(text("fastStale"));
                }
                id = restored;
            } else {
                layer.setInstanceTransform(id, to);
            }
            SceneGraphUpdates.update(layer);
            changed.run();
        }

        @Override
        public void sceneRedo() {
            apply(before, after);
        }

        @Override
        public void sceneUndo() {
            apply(after, before);
        }

        @Override
        public String getPresentationName() {
            return text("fastEdit");
        }
    }

    private static final class Editor extends JPanel {
        private final SceneRequest request;
        private final FastInstancedNode layer;
        private final JTextField slot = new JTextField("0", 8);
        private final JTextField cellSize = new JTextField(8);
        private final JButton resize = new JButton(text("fastResize"));
        private final JTextField[] numbers = new JTextField[9];
        private final JLabel status = new JLabel(" ");
        private final JButton load = new JButton(text("fastLoad"));
        private final JButton add = new JButton(text("instanceAdd"));
        private final JButton apply = new JButton(text("fastApply"));
        private final JButton delete = new JButton(text("instanceDelete"));
        private long version;
        private int loaded = -1;
        private Transform original;
        private boolean open;

        Editor(SceneRequest request, FastInstancedNode layer, Transform seed) {
            super(new BorderLayout(8, 8));
            this.request = request;
            this.layer = layer;
            JPanel top = new JPanel();
            top.add(new JLabel("ID"));
            top.add(slot);
            top.add(load);
            top.add(status);
            JPanel grid = new JPanel();
            grid.add(new JLabel(text("fastCellSize")));
            grid.add(cellSize);
            grid.add(resize);
            resize.setToolTipText(text("fastResizeHelp"));
            resize.addActionListener(event -> submit(Operation.RESIZE));
            JPanel header = new JPanel(new GridLayout(2, 1));
            header.add(top);
            header.add(grid);
            add(header, BorderLayout.NORTH);
            JPanel fields = new JPanel(new GridLayout(4, 4, 6, 6));
            for (String axis : List.of("", "X", "Y", "Z")) {
                fields.add(new JLabel(axis, JLabel.CENTER));
            }
            int index = 0;
            for (String label : List.of("fastPosition", "fastAngles", "fastSize")) {
                fields.add(new JLabel(text(label)));
                for (int i = 0; i < 3; i++) {
                    numbers[index] = new JTextField(10);
                    fields.add(numbers[index++]);
                }
            }
            add(fields, BorderLayout.CENTER);
            JPanel bottom = new JPanel(new BorderLayout());
            bottom.add(new JLabel(text("fastHelp")), BorderLayout.NORTH);
            JPanel buttons = new JPanel();
            buttons.add(add);
            buttons.add(apply);
            buttons.add(delete);
            bottom.add(buttons, BorderLayout.SOUTH);
            add(bottom, BorderLayout.SOUTH);
            load.addActionListener(e -> submit(Operation.LOAD));
            slot.addActionListener(e -> submit(Operation.LOAD));
            add.addActionListener(e -> submit(Operation.ADD));
            apply.addActionListener(e -> submit(Operation.APPLY));
            delete.addActionListener(e -> submit(Operation.DELETE));
            display(seed);
        }

        void open() {
            open = true;
            submit(Operation.LOAD);
            try {
                DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(this, NotifyDescriptor.PLAIN_MESSAGE));
            } finally {
                open = false;
            }
        }

        private void display(Transform value) {
            original = value;
            float[] angles = value.getRotation().toAngles(null);
            for (int i = 0; i < 3; i++) {
                numbers[i].setText(Float.toString(value.getTranslation().get(i)));
                numbers[i + 3].setText(Float.toString(angles[i] * FastMath.RAD_TO_DEG));
                numbers[i + 6].setText(Float.toString(value.getScale().get(i)));
            }
        }

        private Transform input() {
            float[] v = new float[9];
            for (int i = 0; i < v.length; i++) {
                v[i] = Float.parseFloat(numbers[i].getText().trim());
                if (!Float.isFinite(v[i]) || (i >= 6 && v[i] == 0f)) {
                    throw new NumberFormatException();
                }
            }
            Transform result = original.clone();
            result.setTranslation(v[0], v[1], v[2]);
            result.setScale(v[6], v[7], v[8]);
            float[] angles = original.getRotation().toAngles(null);
            if (v[3] != angles[0] * FastMath.RAD_TO_DEG || v[4] != angles[1] * FastMath.RAD_TO_DEG
                    || v[5] != angles[2] * FastMath.RAD_TO_DEG) {
                result.getRotation().fromAngles(v[3] * FastMath.DEG_TO_RAD,
                        v[4] * FastMath.DEG_TO_RAD, v[5] * FastMath.DEG_TO_RAD);
            }
            return result;
        }

        private void busy(boolean value) {
            cellSize.setEnabled(!value);
            resize.setEnabled(!value);
            load.setEnabled(!value);
            slot.setEnabled(!value);
            add.setEnabled(!value);
            apply.setEnabled(!value && loaded >= 0);
            delete.setEnabled(!value && loaded >= 0);
            for (JTextField field : numbers) {
                field.setEnabled(!value);
            }
        }

        private void submit(Operation op) {
            int requested;
            Transform value;
            float size;
            try {
                size = op == Operation.RESIZE ? Float.parseFloat(cellSize.getText().trim()) : 16f;
                if (!Float.isFinite(size) || size <= 0) {
                    throw new NumberFormatException();
                }
                requested = switch (op) {
                    case ADD -> -1;
                    case RESIZE -> Math.max(0, loaded);
                    default -> Integer.parseInt(slot.getText().trim());
                };
                if ((op == Operation.APPLY || op == Operation.DELETE) && requested != loaded) {
                    status.setText(text("fastStale"));
                    return;
                }
                value = op == Operation.ADD || op == Operation.APPLY ? input() : null;
            } catch (NumberFormatException invalid) {
                status.setText(text("instanceNumber"));
                return;
            }
            long expected = version;
            busy(true);
            SceneApplication.getApplication().enqueue(() -> {
                try {
                    if (!InstanceSceneAction.active(request)) {
                        throw new IllegalStateException(text("fastStale"));
                    }
                    InstanceSceneAction.check(request, layer);
                    int id = requested;
                    if (op != Operation.LOAD) {
                        if (layer.getInstanceRevision() != expected) {
                            throw new IllegalStateException(text("fastStale"));
                        }
                        Runnable dirty = () -> request.getDataObject().setModified(true);
                        if (op == Operation.RESIZE) {
                            if (size != layer.getCellSize()) {
                                InstanceSceneAction.install(request, new Resize(layer, size, dirty));
                            }
                        } else {
                            Change change = new Change(layer, id, value, dirty);
                            InstanceSceneAction.install(request, change);
                            id = change.slot();
                        }
                    }
                    int selected = id;
                    Transform result = layer.hasInstance(id) ? layer.getInstanceTransform(id, null) : null;
                    long current = layer.getInstanceRevision();
                    int count = layer.getInstanceCount();
                    int limit = layer.getSlotCount();
                    float currentSize = layer.getCellSize();
                    EventQueue.invokeLater(() -> {
                        if (open) {
                            version = current;
                            loaded = result == null ? -1 : selected;
                            slot.setText(Integer.toString(selected));
                            if (op == Operation.LOAD || op == Operation.RESIZE) {
                                cellSize.setText(Float.toString(currentSize));
                            }
                            status.setText(text("fastLive") + " " + count + " / " + limit
                                    + (result == null ? "  " + text("fastEmpty") : ""));
                            if (result != null) {
                                display(result);
                            }
                            busy(false);
                        }
                    });
                } catch (RuntimeException failure) {
                    EventQueue.invokeLater(() -> {
                        busy(false);
                        status.setText(failure.getMessage());
                    });
                }
                return null;
            });
        }
    }
}
