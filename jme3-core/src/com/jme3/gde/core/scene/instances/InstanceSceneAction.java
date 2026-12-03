package com.jme3.gde.core.scene.instances;

import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.icons.EditorToolIcon;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.sceneexplorer.SceneExplorerTopComponent;
import com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.scene.Spatial;
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import javax.swing.AbstractAction;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.Lookup;

/** Explicit scene-tree operation; all source preflight/mutation runs on the scene thread. */
public final class InstanceSceneAction extends AbstractAction {
    private final Spatial clicked;

    public InstanceSceneAction(Spatial clicked) {
        super(WorldEditorMessages.text("instanceTools"), new EditorToolIcon("instance"));
        this.clicked = clicked;
        setEnabled(!WorldEditorSupport.isManagedContainer(clicked));
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        var selected = SceneExplorerTopComponent.getDefault().getExplorerManager().getSelectedNodes();
        var scene = SceneApplication.getApplication().getCurrentSceneRequest();
        if (scene == null || scene.getDataObject() == null) {
            return;
        }
        ArrayList<Spatial> sources = new ArrayList<>();
        for (var node : selected) {
            Spatial spatial = node.getLookup().lookup(Spatial.class);
            if (!(node instanceof AbstractSceneExplorerNode wrapper) || wrapper.isReadOnly() || spatial == null) {
                WorldEditorSupport.error(new IllegalArgumentException(WorldEditorMessages.text("instanceSelectionInvalid")));
                return;
            }
            sources.add(spatial);
        }
        if (sources.size() < 2 || !sources.contains(clicked)) {
            WorldEditorSupport.error(new IllegalArgumentException(WorldEditorMessages.text("instanceSelectionInvalid")));
            return;
        }
        JComboBox<String> mode = new JComboBox<>(new String[]{WorldEditorMessages.text("mergeGeometry"),
            WorldEditorMessages.text("instances"), WorldEditorMessages.text("clusteredInstances")});
        JPanel form = new JPanel(new BorderLayout(8, 12));
        JTextArea hint = new JTextArea(WorldEditorMessages.text("instanceToolsHint"), 6, 44);
        hint.setEditable(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setOpaque(false);
        form.add(mode, BorderLayout.NORTH);
        form.add(hint, BorderLayout.CENTER);
        if (DialogDisplayer.getDefault().notify(new NotifyDescriptor.Confirmation(form,
                WorldEditorMessages.text("instanceTools"), NotifyDescriptor.OK_CANCEL_OPTION)) != NotifyDescriptor.OK_OPTION) {
            return;
        }
        InstanceSceneEdit.Mode operation = InstanceSceneEdit.Mode.values()[mode.getSelectedIndex()];
        SceneApplication.getApplication().enqueue(() -> {
            try {
                if (SceneApplication.getApplication().getCurrentSceneRequest() != scene) {
                    return null;
                }
                for (Spatial source : sources) {
                    Spatial root = source;
                    while (root != null && root != scene.getRootNode()) {
                        root = root.getParent();
                    }
                    if (root == null) {
                        throw new IllegalArgumentException(WorldEditorMessages.text("instanceSelectionInvalid"));
                    }
                }
                SceneUndoRedoManager undo = Lookup.getDefault().lookup(SceneUndoRedoManager.class);
                if (undo == null) {
                    throw new IllegalStateException("Scene undo service is unavailable");
                }
                InstanceSceneEdit edit = InstanceSceneEdit.prepare(sources, operation, () -> {
                    scene.getDataObject().setModified(true);
                    java.awt.EventQueue.invokeLater(() -> {
                        if (SceneApplication.getApplication().getCurrentSceneRequest() == scene) {
                            scene.getJmeNode().refresh(true);
                        }
                    });
                });
                edit.sceneRedo();
                undo.addEdit(this, edit);
            } catch (RuntimeException failure) {
                WorldEditorSupport.error(failure);
            }
            return null;
        });
    }
}
