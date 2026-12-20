package com.jme3.gde.core.scene.instances;

import static com.jme3.gde.core.assets.WorldEditorMessages.text;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.icons.EditorToolIcon;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.sceneexplorer.SceneExplorerTopComponent;
import com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeSpatial;
import com.jme3.gde.core.sceneviewer.SceneViewerTopComponent;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.InstancedNode;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import java.util.List;
import java.util.function.Function;
import javax.swing.AbstractAction;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.Lookup;

/** Both popup presenters use a frozen selection. Revalidate after modal dialogs on the scene thread. */
public final class InstanceSceneAction extends AbstractAction {
    private final boolean merge;
    private final List<Spatial> sources;
    private final SceneRequest scene;

    public InstanceSceneAction(boolean merge, List<Spatial> sources) {
        super(text(merge ? "instanceBatch" : "instanceMenu"), new EditorToolIcon("instance"));
        this.merge = merge;
        this.sources = List.copyOf(sources);
        scene = SceneApplication.getApplication().getCurrentSceneRequest();
        setEnabled(sources.size() >= (merge ? 2 : 1) && scene != null && scene.getJmeNode() != null
                && !scene.getJmeNode().isReadOnly());
    }

    public static List<Spatial> treeSelection(org.openide.nodes.Node[] nodes) {
        for (var node : nodes) {
            if (!(node instanceof JmeSpatial wrapper) || wrapper.isReadOnly()
                    || node.getLookup().lookup(Spatial.class) == null) {
                return List.of();
            }
        }
        return java.util.Arrays.stream(nodes).map(n -> n.getLookup().lookup(Spatial.class)).toList();
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        InstanceOptions options = merge ? new InstanceOptions(InstanceSceneEdit.Mode.MERGE, 32, true) : ask();
        if (options == null) {
            return;
        }
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            if (active(scene)) {
                try {
                    sources.forEach(source -> check(scene, source));
                    boolean subtree = sources.size() == 1 && sources.get(0) instanceof com.jme3.scene.Node;
                    InstanceBatch batch = app.prepareSceneBatch(scene, sources, options, selected -> {
                        // Undo reports restored siblings, redo reports new groups.
                        // Refresh actual owners and avoid selecting thousands of items on a root scan.
                        var parents = selected.stream().map(Spatial::getParent).distinct().map(Spatial.class::cast).toList();
                        refresh(scene, parents, subtree ? sources : selected);
                    });
                    install(scene, batch);
                } catch (InstanceSceneEdit.BatchProblem problem) {
                    DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor(problem.getMessage(),
                            text("batchRejected"), NotifyDescriptor.DEFAULT_OPTION, NotifyDescriptor.WARNING_MESSAGE,
                            new Object[]{NotifyDescriptor.OK_OPTION}, NotifyDescriptor.OK_OPTION));
                } catch (RuntimeException failure) {
                    WorldEditorSupport.error(failure);
                }
            }
            return null;
        });
    }

    private InstanceOptions ask() {
        var settings = new InstanceOptions.Form();
        JPanel form = new JPanel(new BorderLayout(8, 12));
        String scope = sources.size() > 1 ? "" : text(sources.get(0) instanceof com.jme3.scene.Node
                ? "instanceSubtreeHint" : "instanceSiblingHint") + " ";
        JTextArea hint = new JTextArea(scope + text("instanceToolsHint"), 7, 44);
        hint.setEditable(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setOpaque(false);
        form.add(settings, BorderLayout.NORTH);
        form.add(hint, BorderLayout.CENTER);
        while (DialogDisplayer.getDefault().notify(new NotifyDescriptor.Confirmation(form,
                text("instanceMenu"), NotifyDescriptor.OK_CANCEL_OPTION)) == NotifyDescriptor.OK_OPTION) {
            try {
                return settings.value();
            } catch (java.text.ParseException invalid) {
                WorldEditorSupport.error(invalid);
            }
        }
        return null;
    }

    private static boolean active(SceneRequest scene) {
        return scene != null && SceneApplication.getApplication().getCurrentSceneRequest() == scene
                && scene.getDataObject() != null && scene.getJmeNode() != null && !scene.getJmeNode().isReadOnly();
    }

    private static void check(SceneRequest scene, Spatial source) {
        for (Spatial cursor = source; cursor != null; cursor = cursor.getParent()) {
            if (cursor instanceof com.jme3.scene.AssetLinkNode || WorldEditorSupport.isManagedContainer(cursor)) {
                throw InstanceSceneEdit.problem(source, "batchLinked");
            }
            if (cursor == scene.getRootNode()) {
                return;
            }
        }
        throw InstanceSceneEdit.problem(source, "batchDetached");
    }

    private static void install(SceneRequest scene, AbstractUndoableSceneEdit edit) {
        SceneUndoRedoManager undo = Lookup.getDefault().lookup(SceneUndoRedoManager.class);
        if (undo == null) {
            throw new IllegalStateException("Scene undo service is unavailable");
        }
        edit.sceneRedo();
        undo.addEdit(scene, edit);
    }

    /** Scene thread only. A stale list or a detached owner must not edit the next scene. */
    public static void edit(SceneRequest scene, InstancedNode owner, Function<Runnable, AbstractUndoableSceneEdit> factory) {
        if (active(scene)) {
            try {
                check(scene, owner);
                install(scene, factory.apply(() -> refresh(scene, List.of(owner), List.of(owner))));
            } catch (RuntimeException failure) {
                WorldEditorSupport.error(failure);
            }
        }
    }

    private static void refresh(SceneRequest scene, List<Spatial> parents, List<Spatial> selected) {
        scene.getDataObject().setModified(true);
        EventQueue.invokeLater(() -> {
            if (!active(scene)) {
                return;
            }
            var root = scene.getJmeNode();
            for (Spatial parent : parents) {
                var node = root.getChild(parent);
                if (node != null) {
                    node.refresh(true);
                }
            }
            select(scene, selected);
        });
    }

    /** EDT only. Selection alone must not rebuild the tree, dirty the scene or add an undo step. */
    static void select(SceneRequest scene, List<Spatial> selected) {
        if (!active(scene)) {
            return;
        }
        var nodes = selected.stream().map(scene.getJmeNode()::getChild)
                .toArray(AbstractSceneExplorerNode[]::new);
        for (var node : nodes) {
            if (node == null) {
                return;
            }
        }
        SceneViewerTopComponent.findInstance().setActivatedNodes(nodes);
        SceneExplorerTopComponent.findInstance().setSelectedNode(nodes);
    }
}
