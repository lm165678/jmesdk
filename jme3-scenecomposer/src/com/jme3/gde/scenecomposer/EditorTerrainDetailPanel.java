package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.gde.core.util.InspectorColumns;
import com.jme3.gde.core.util.EditorMessages;
import com.jme3.post.WorldSettings;
import java.awt.EventQueue;
import java.awt.GridLayout;
import javax.swing.*;
import org.openide.util.Lookup;

/**
 * 第一步：展开 World Settings / Terrain surface，启用细节保留。
 * 第二步：设置平铺倍率（0.5 为原尺寸的一半）和粗糙度下限并 Apply。
 * 第三步：保存 J3O，Java 挂载场景后自动恢复；无需逐个修改材质。
 * 第四步：取消勾选并 Apply 恢复原材质外观。一次 Apply 对应一次 Undo。
 * UI belongs to EDT; scene edits are queued to the owning render thread.
 */
final class EditorTerrainDetailPanel extends JPanel implements SceneListener {
    private record Settings(boolean enabled, float scale, float floor) {
        static Settings read(WorldSettings world) {
            return new Settings(world.isTerrainDetailPreservationEnabled(),
                    world.getTerrainDetailTileScale(), world.getTerrainDetailRoughnessFloor());
        }
        void write(WorldSettings world) {
            world.setTerrainDetailSettings(enabled, scale, floor);
        }
    }
    private static final Settings DEFAULTS = Settings.read(new WorldSettings());
    private final JCheckBox enabled = new JCheckBox(EditorMessages.text("TerrainDetailEnabled"));
    private final JSpinner scale = new JSpinner(new SpinnerNumberModel(1d, 0.05d, 20d, 0.05d));
    private final JSpinner floor = new JSpinner(new SpinnerNumberModel(0.55d, 0d, 1d, 0.05d));
    private final JButton apply = new JButton(EditorMessages.text("GiStreamingApply"));
    private final JButton defaults = new JButton(EditorMessages.text("GiStreamingDefaults"));
    private SceneRequest scene;

    EditorTerrainDetailPanel() {
        super(new GridLayout(0, 2, 4, 4));
        enabled.setToolTipText(EditorMessages.text("TerrainDetailHint"));
        add(enabled);
        add(new JLabel());
        add(new JLabel(EditorMessages.text("TerrainDetailScale")));
        scale.setToolTipText(EditorMessages.text("TerrainDetailScaleHint"));
        add(scale);
        add(new JLabel(EditorMessages.text("TerrainDetailFloor")));
        floor.setToolTipText(EditorMessages.text("TerrainDetailFloorHint"));
        add(floor);
        add(defaults);
        add(apply);
        InspectorColumns.install(this, "scene.terrainDetail");
        apply.addActionListener(event -> {
            try {
                scale.commitEdit();
                floor.commitEdit();
                submit(new Settings(enabled.isSelected(), ((Number) scale.getValue()).floatValue(),
                        ((Number) floor.getValue()).floatValue()));
            } catch (java.text.ParseException failure) {
                JOptionPane.showMessageDialog(this, failure.getMessage());
            }
        });
        defaults.addActionListener(event -> submit(DEFAULTS));
        showSettings(DEFAULTS, false);
    }

    private void submit(Settings after) {
        SceneRequest request = scene;
        if (!editable(request)) {
            return;
        }
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            if (request != app.getCurrentSceneRequest() || !editable(request)) {
                return null;
            }
            var root = request.getRootNode();
            WorldSettings world = root.getControl(WorldSettings.class);
            Settings before = world == null ? DEFAULTS : Settings.read(world);
            if (!before.equals(after)) {
                boolean created = world == null;
                if (world == null) {
                    world = new WorldSettings();
                    world.setDisplayOutput(WorldSettings.DisplayOutput.Application);
                    root.addControl(world);
                }
                WorldSettings edited = world;
                after.write(edited);
                Lookup.getDefault().lookup(SceneUndoRedoManager.class).addEdit(this, new AbstractUndoableSceneEdit() {
                    @Override public void sceneUndo() {
                        before.write(edited);
                        if (created) {
                            root.removeControl(edited);
                        }
                    }
                    @Override public void sceneRedo() {
                        if (created) {
                            root.addControl(edited);
                        }
                        after.write(edited);
                    }
                    @Override public void awtUndo() {
                        changed(request, before);
                    }
                    @Override public void awtRedo() {
                        changed(request, after);
                    }
                });
                EventQueue.invokeLater(() -> changed(request, after));
            } else {
                EventQueue.invokeLater(() -> showSettings(after, true));
            }
            return null;
        });
    }

    private void changed(SceneRequest request, Settings values) {
        request.getDataObject().setModified(true);
        if (scene == request && isDisplayable()) {
            showSettings(values, true);
        }
    }

    private void showSettings(Settings values, boolean editable) {
        enabled.setSelected(values.enabled());
        scale.setValue((double) values.scale());
        floor.setValue((double) values.floor());
        for (var control : new java.awt.Component[]{enabled, scale, floor, defaults, apply}) {
            control.setEnabled(editable);
        }
    }

    private static boolean editable(SceneRequest request) {
        return request != null && request.getRootNode() != null && request.getDataObject() != null
                && request.getJmeNode() != null && !request.getJmeNode().isReadOnly();
    }

    private void refresh() {
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            SceneRequest request = app.getCurrentSceneRequest();
            WorldSettings world = request == null || request.getRootNode() == null ? null
                    : request.getRootNode().getControl(WorldSettings.class);
            Settings values = world == null ? DEFAULTS : Settings.read(world);
            EventQueue.invokeLater(() -> {
                if (isDisplayable() && request == app.getCurrentSceneRequest()) {
                    scene = editable(request) ? request : null;
                    showSettings(values, scene != null);
                }
            });
            return null;
        });
    }

    @Override public void addNotify() {
        super.addNotify();
        SceneApplication.getApplication().addSceneListener(this);
        refresh();
    }
    @Override public void removeNotify() {
        SceneApplication.getApplication().removeSceneListener(this);
        scene = null;
        super.removeNotify();
    }
    @Override public void sceneOpened(SceneRequest request) {
        refresh();
    }
    @Override public void sceneClosed(SceneRequest request) {
        refresh();
    }
    @Override public void previewCreated(PreviewRequest request) {
    }
}
