/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.j2seproject.SdfGiSceneFields;
import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.gde.core.util.EditorMessages;
import com.jme3.post.WorldSettings;
import com.jme3.scene.Spatial;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.GridLayout;
import java.beans.PropertyChangeListener;
import java.util.Properties;
import java.util.function.Consumer;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import org.openide.util.Lookup;

/**
 * 第一步：在 SceneComposer 展开 WorldSetting → RayFlux。默认全部继承 Render → RayFlux。
 * 第二步：勾选要单独调整的参数，在右列修改，点击 Apply，在 Lit 模式下预览。
 * 第三步：保存 J3O。取消单项勾选后 Apply 恢复继承，Inherit all 直接恢复全部继承。
 * Each apply is a single scene edit. The inspector owns no live world references on the EDT.
 */
final class EditorSdfGiPanel extends JPanel implements SceneListener {
    private final SdfGiSceneFields fields = new SdfGiSceneFields();
    private final JButton apply = new JButton(EditorMessages.text("GiStreamingApply"));
    private final JButton inherit = new JButton(EditorMessages.text("SdfGiInherit"));
    private final PropertyChangeListener projectListener = event -> updateProject();
    private SceneRequest scene;

    EditorSdfGiPanel() {
        super(new BorderLayout(0, 4));
        add(fields, BorderLayout.CENTER);
        JPanel actions = new JPanel(new GridLayout(1, 2, 4, 0));
        inherit.setMargin(new java.awt.Insets(2, 4, 2, 4));
        inherit.setToolTipText(EditorMessages.text("SdfGiInheritTip"));
        apply.setToolTipText(EditorMessages.text("SdfGiApplyTip"));
        actions.add(inherit);
        actions.add(apply);
        add(actions, BorderLayout.SOUTH);
        apply.addActionListener(event -> {
            try {
                submit(fields.snapshot());
            } catch (IllegalArgumentException invalid) {
                JOptionPane.showMessageDialog(this, invalid.getMessage(), "RayFlux", JOptionPane.WARNING_MESSAGE);
            }
        });
        inherit.addActionListener(event -> submit(new Properties()));
        showSettings(null, new Properties());
    }

    private static boolean editable(SceneRequest request) {
        return request != null && request.getRootNode() != null && request.getDataObject() != null
                && request.getJmeNode() != null && !request.getJmeNode().isReadOnly();
    }

    private void updateProject() {
        fields.setProjectDefaults(SceneApplication.getApplication().getSdfGiPreview().getProjectDefaults());
    }

    private void showSettings(SceneRequest request, Properties overrides) {
        scene = editable(request) ? request : null;
        fields.load(overrides, scene != null);
        apply.setEnabled(scene != null);
        inherit.setEnabled(scene != null);
    }

    private void submit(Properties values) {
        SceneRequest request = scene;
        if (!editable(request)) {
            return;
        }
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            if (request != app.getCurrentSceneRequest() || !editable(request)) {
                return null;
            }
            AbstractUndoableSceneEdit edit = applyOverrides(request.getRootNode(), values,
                    settings -> changed(request, settings));
            if (edit != null) {
                Lookup.getDefault().lookup(SceneUndoRedoManager.class).addEdit(this, edit);
                EventQueue.invokeLater(() -> changed(request, values));
            } else {
                EventQueue.invokeLater(() -> {
                    if (scene == request) {
                        showSettings(request, values);
                    }
                });
            }
            return null;
        });
    }

    // Render thread only. Inherited scenes stay free of a control until the first actual edit.
    static AbstractUndoableSceneEdit applyOverrides(Spatial root, Properties after, Consumer<Properties> changed) {
        WorldSettings existing = root.getControl(WorldSettings.class);
        Properties before = existing == null ? new Properties() : existing.getSdfGiOverrides();
        if (before.equals(after)) {
            return null;
        }
        WorldSettings world = existing == null ? new WorldSettings() : existing;
        if (existing == null) {
            world.setDisplayOutput(WorldSettings.DisplayOutput.Application);
        }
        AbstractUndoableSceneEdit edit = new AbstractUndoableSceneEdit() {
            @Override
            public void sceneUndo() {
                world.setSdfGiOverrides(before);
                if (existing == null) {
                    root.removeControl(world);
                }
            }

            @Override
            public void sceneRedo() {
                world.setSdfGiOverrides(after);
                if (existing == null) {
                    root.addControl(world);
                }
            }

            @Override
            public void awtUndo() {
                changed.accept(before);
            }

            @Override
            public void awtRedo() {
                changed.accept(after);
            }
        };
        edit.sceneRedo();
        return edit;
    }

    private void changed(SceneRequest request, Properties values) {
        request.getDataObject().setModified(true);
        if (scene == request && isDisplayable()) {
            showSettings(request, values);
        }
    }

    private void refresh() {
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            SceneRequest request = app.getCurrentSceneRequest();
            WorldSettings world = request == null || request.getRootNode() == null ? null
                    : request.getRootNode().getControl(WorldSettings.class);
            Properties values = world == null ? new Properties() : world.getSdfGiOverrides();
            EventQueue.invokeLater(() -> {
                if (isDisplayable() && request == app.getCurrentSceneRequest()) {
                    updateProject();
                    showSettings(request, values);
                }
            });
            return null;
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        SceneApplication app = SceneApplication.getApplication();
        app.addSceneListener(this);
        app.getSdfGiPreview().addProjectListener(projectListener);
        refresh();
    }

    @Override
    public void removeNotify() {
        SceneApplication app = SceneApplication.getApplication();
        app.getSdfGiPreview().removeProjectListener(projectListener);
        app.removeSceneListener(this);
        scene = null;
        super.removeNotify();
    }

    @Override
    public void sceneOpened(SceneRequest request) {
        refresh();
    }

    @Override
    public void sceneClosed(SceneRequest request) {
        refresh();
    }

    @Override
    public void previewCreated(PreviewRequest request) {
    }
}
