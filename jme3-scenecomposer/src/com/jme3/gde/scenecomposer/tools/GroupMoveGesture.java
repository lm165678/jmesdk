package com.jme3.gde.scenecomposer.tools;

import com.jme3.gde.scenecomposer.SceneComposerToolController;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Render-thread group translation; creation and movement share one undo entry.
 * 第一步：Ctrl+左键多选；第二步：W 平移，Shift+拖动复制；第三步：右键取消或 Ctrl+Z 整组撤销。
 * Parent/child selections are reduced to roots. Each copy keeps its original
 * parent; world displacement is converted separately through each parent.
 */
final class GroupMoveGesture {
    private final Consumer<List<Spatial>> select;
    private final Consumer<List<Spatial>> refresh;
    private final List<Spatial> sources = new ArrayList<>();
    private final List<Spatial> targets = new ArrayList<>();
    private final List<Node> parents = new ArrayList<>();
    private final List<Vector3f> before = new ArrayList<>();
    private final boolean duplicate;
    private boolean started;

    GroupMoveGesture(SceneComposerToolController controller, boolean duplicate) {
        this(controller.getRootNode().isReadOnly() ? List.of()
                : GroupTransformGesture.roots(controller.getRootNode().getLookup().lookup(Spatial.class),
                        controller.getSelectedSpatials()),
                duplicate, selection -> {
                    controller.setSelectedSpatials(selection);
                    controller.setSelected(selection.get(0));
                    controller.selectedSpatialTransformed();
                    controller.setNeedsSave(true);
                }, selection -> refresh(controller, selection));
    }

    GroupMoveGesture(List<Spatial> roots, boolean duplicate, Consumer<List<Spatial>> select,
            Consumer<List<Spatial>> refresh) {
        this.duplicate = duplicate;
        this.select = select;
        this.refresh = refresh;
        for (Spatial spatial : roots) {
            sources.add(spatial);
            parents.add(spatial.getParent());
            before.add(spatial.getLocalTranslation().clone());
        }
    }

    private void attach(Node parent, Spatial target) {
        if (com.jme3.gde.core.scene.instances.InstanceItems.editable(parent)) {
            com.jme3.gde.core.scene.instances.InstanceItems.attach(
                    (com.jme3.scene.instancing.InstancedNode) parent, target, parent.getQuantity());
        } else {
            parent.attachChild(target);
        }
    }

    void move(Vector3f delta) {
        if (!started) {
            if (sources.isEmpty() || delta.lengthSquared() <= 1e-10f) {
                return;
            }
            try {
                start();
            } catch (RuntimeException failure) {
                cancel();
                targets.clear();
                throw failure;
            }
            started = true;
        }
        for (int i = 0; i < targets.size(); i++) {
            Node parent = parents.get(i);
            Vector3f localDelta = parent.getWorldRotation().inverse().mult(delta).divideLocal(parent.getWorldScale());
            targets.get(i).setLocalTranslation(before.get(i).add(localDelta));
        }
        update(targets);
    }

    private void start() {
        for (int i = 0; i < sources.size(); i++) {
            Spatial source = sources.get(i);
            boolean instance = com.jme3.gde.core.scene.instances.InstanceItems.editable(parents.get(i));
            Spatial target = duplicate ? source.clone(!instance) : source;
            if (duplicate) {
                com.jme3.gde.core.scene.SceneCopyIdentity.renew(target);
                String base = (source.getName() == null ? "Object" : source.getName()) + " Copy";
                String name = base;
                int suffix = 2;
                while (parents.get(i).getChild(name) != null) {
                    name = base + " " + suffix++;
                }
                target.setName(name);
                attach(parents.get(i), target);
            }
            targets.add(target);
        }
    }

    private void update(List<Spatial> selection) {
        com.jme3.gde.core.scene.SceneGraphUpdates.update(parents.get(0));
        for (Spatial spatial : selection) {
            var rigid = spatial.getControl(com.jme3.bullet.control.RigidBodyControl.class);
            if (rigid != null) {
                rigid.setPhysicsLocation(spatial.getWorldTranslation());
            }
            var character = spatial.getControl(com.jme3.bullet.control.CharacterControl.class);
            if (character != null) {
                character.setPhysicsLocation(spatial.getWorldTranslation());
            }
        }
        select.accept(selection);
    }

    private static void refresh(SceneComposerToolController controller, List<Spatial> selection) {
        var sceneNode = controller.getRootNode();
        var parents = selection.stream().map(Spatial::getParent).distinct().toList();
        java.awt.EventQueue.invokeLater(() -> {
            sceneNode.refresh(true);
            for (Node parent : parents) {
                var node = sceneNode.getChild(parent);
                if (node != null) {
                    node.refresh(true);
                }
            }
            List<com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode> nodes = new ArrayList<>();
            for (Spatial spatial : selection) {
                var node = sceneNode.getChild(spatial);
                if (node != null) {
                    nodes.add(node);
                }
            }
            var selected = nodes.toArray(com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode[]::new);
            com.jme3.gde.core.sceneviewer.SceneViewerTopComponent.findInstance().setActivatedNodes(selected);
            com.jme3.gde.core.sceneexplorer.SceneExplorerTopComponent.findInstance().setSelectedNode(selected);
        });
    }

    void cancel() {
        if (targets.isEmpty()) {
            return;
        }
        for (int i = 0; i < targets.size(); i++) {
            if (duplicate) {
                targets.get(i).removeFromParent();
            } else {
                targets.get(i).setLocalTranslation(before.get(i));
            }
        }
        update(sources);
        refresh.accept(sources);
    }

    AbstractUndoableSceneEdit finish() {
        if (!started || targets.isEmpty()) {
            return null;
        }
        List<Vector3f> after = new ArrayList<>();
        for (Spatial spatial : targets) {
            after.add(spatial.getLocalTranslation().clone());
        }
        if (!duplicate && after.equals(before)) {
            return null;
        }
        refresh.accept(targets);
        return new AbstractUndoableSceneEdit() {
            @Override
            public void sceneUndo() {
                cancel();
            }
            @Override
            public void sceneRedo() {
                for (int i = 0; i < targets.size(); i++) {
                    if (duplicate) {
                        attach(parents.get(i), targets.get(i));
                    }
                    targets.get(i).setLocalTranslation(after.get(i));
                }
                update(targets);
                refresh.accept(targets);
            }
        };
    }
}
