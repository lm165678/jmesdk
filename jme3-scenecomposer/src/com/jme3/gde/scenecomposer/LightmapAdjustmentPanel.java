package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.math.ColorRGBA;
import com.jme3.post.WorldSettings;
import com.jme3.scene.Spatial;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.GridLayout;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import org.openide.util.Lookup;

/**
 * 第一步：在 Baked Lightmaps 中拖动 Intensity 或输入数值。
 * 第二步：调整线性 RGB；一次拖动对应一次撤销，不改烘焙文件。
 * 第三步：保存场景保留设置，Reset 恢复白色和 1 倍强度。
 * Controls belong to the EDT. Only the scene thread edits WorldSettings.
 */
final class LightmapAdjustmentPanel extends JPanel {
    record Values(float intensity, float red, float green, float blue) {
        static Values read(WorldSettings world) {
            if (world == null) {
                return DEFAULTS;
            }
            ColorRGBA rgb = world.getLightmapIndirectColor();
            return new Values(world.getLightmapIndirectIntensity(), rgb.r, rgb.g, rgb.b);
        }

        void write(WorldSettings world) {
            world.setLightmapIndirect(intensity, new ColorRGBA(red, green, blue, 1f));
        }
    }

    private static final Values DEFAULTS = new Values(1f, 1f, 1f, 1f);
    private final JSpinner[] numbers = new JSpinner[4];
    private final JSlider[] sliders = new JSlider[4];
    private final JButton reset = new JButton("Reset indirect light");
    private boolean refreshing;
    private SceneRequest scene;
    private Gesture gesture;

    LightmapAdjustmentPanel() {
        super(new GridLayout(0, 1, 0, 2));
        String[] labels = {"Intensity", "Red", "Green", "Blue"};
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            var row = new JPanel(new BorderLayout(4, 0));
            var label = new JLabel(labels[i]);
            label.setPreferredSize(new Dimension(75, label.getPreferredSize().height));
            JSlider slider = sliders[i] = new JSlider(0, i == 0 ? 400 : 200, 100);
            slider.setPreferredSize(new Dimension(90, slider.getPreferredSize().height));
            slider.setMinimumSize(new Dimension(12, 12));
            JSpinner number = numbers[i] = new JSpinner(new SpinnerNumberModel(1d, 0d, (double) Float.MAX_VALUE, .01d));
            number.setEditor(new JSpinner.NumberEditor(number, "0.00##"));
            ((JSpinner.NumberEditor) number.getEditor()).getTextField().setColumns(6);
            number.setToolTipText("Baked indirect light only. Linear values. Type a value for a wider range.");
            label.setLabelFor(number);
            slider.addChangeListener(e -> {
                if (!refreshing) {
                    refreshing = true;
                    number.setValue(slider.getValue() / 100d);
                    refreshing = false;
                    submit(slider.getValueIsAdjusting());
                }
            });
            number.addChangeListener(e -> {
                if (!refreshing) {
                    refreshing = true;
                    slider.setValue(Math.round(value(index) * 100));
                    refreshing = false;
                    submit(false);
                }
            });
            row.add(label, BorderLayout.WEST);
            row.add(slider, BorderLayout.CENTER);
            row.add(number, BorderLayout.EAST);
            add(row);
        }
        reset.addActionListener(e -> {
            display(DEFAULTS);
            submit(false);
        });
        add(reset);
        bind(null, DEFAULTS);
    }

    private float value(int index) {
        return ((Number) numbers[index].getValue()).floatValue();
    }

    void bind(SceneRequest request, Values values) {
        if (gesture != null) {
            gesture.finish();
            gesture = null;
        }
        scene = request;
        display(values);
        reset.setEnabled(request != null);
        for (int i = 0; i < numbers.length; i++) {
            numbers[i].setEnabled(request != null);
            sliders[i].setEnabled(request != null);
        }
    }

    private void display(Values values) {
        refreshing = true;
        float[] components = {values.intensity(), values.red(), values.green(), values.blue()};
        for (int i = 0; i < numbers.length; i++) {
            numbers[i].setValue((double) components[i]);
            sliders[i].setValue(Math.round(components[i] * 100));
        }
        refreshing = false;
    }

    private void submit(boolean dragging) {
        if (scene == null) {
            return;
        }
        Values values = new Values(value(0), value(1), value(2), value(3));
        if (!Float.isFinite(values.intensity() * Math.max(values.red(), Math.max(values.green(), values.blue())))) {
            java.awt.Toolkit.getDefaultToolkit().beep();
            return;
        }
        if (gesture == null) {
            gesture = new Gesture(scene);
        }
        gesture.offer(values);
        if (!dragging) {
            gesture.finish();
            gesture = null;
        }
    }

    private void changed(SceneRequest request, Values values) {
        request.getDataObject().setModified(true);
        if (scene == request && gesture == null) {
            display(values);
        }
    }

    private final class Gesture {
        private final SceneRequest request;
        private final AtomicReference<Values> pending = new AtomicReference<>();
        private WorldSettings world;
        private Values before;
        private boolean created;

        Gesture(SceneRequest request) {
            this.request = request;
        }

        void offer(Values latest) {
            if (pending.getAndSet(latest) != null) {
                return;
            }
            SceneApplication app = SceneApplication.getApplication();
            app.enqueue(() -> {
                Values values = pending.getAndSet(null);
                if (app.getCurrentSceneRequest() != request || request.getJmeNode() == null
                        || request.getJmeNode().isReadOnly()) {
                    return null;
                }
                Spatial root = request.getRootNode();
                if (before == null) {
                    world = root.getControl(WorldSettings.class);
                    before = Values.read(world);
                    created = world == null;
                }
                if (world == null && !before.equals(values)) {
                    world = new WorldSettings();
                    world.setDisplayOutput(WorldSettings.DisplayOutput.Application);
                    root.addControl(world);
                }
                if (world != null) {
                    values.write(world);
                }
                return null;
            });
        }

        void finish() {
            SceneApplication app = SceneApplication.getApplication();
            app.enqueue(() -> {
                if (world == null || app.getCurrentSceneRequest() != request) {
                    return null;
                }
                Spatial root = request.getRootNode();
                Values after = Values.read(world);
                if (before.equals(after)) {
                    if (created) {
                        root.removeControl(world);
                    }
                    return null;
                }
                Lookup.getDefault().lookup(SceneUndoRedoManager.class).addEdit(LightmapAdjustmentPanel.this,
                        new AbstractUndoableSceneEdit() {
                            @Override
                            public void sceneUndo() {
                                before.write(world);
                                if (created) {
                                    root.removeControl(world);
                                }
                            }

                            @Override
                            public void sceneRedo() {
                                if (created) {
                                    root.addControl(world);
                                }
                                after.write(world);
                            }

                            @Override
                            public void awtUndo() {
                                changed(request, before);
                            }

                            @Override
                            public void awtRedo() {
                                changed(request, after);
                            }
                        });
                EventQueue.invokeLater(() -> request.getDataObject().setModified(true));
                return null;
            });
        }
    }
}
