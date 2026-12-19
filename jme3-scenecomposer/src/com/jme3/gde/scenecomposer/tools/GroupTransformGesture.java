package com.jme3.gde.scenecomposer.tools;

import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.scene.SceneGraphUpdates;
import com.jme3.gde.core.scene.instances.InstanceItems;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.scenecomposer.SceneComposerToolController;
import com.jme3.math.Quaternion;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.AssetLinkNode;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import java.util.ArrayList;
import java.util.List;

/**
 * Re-evaluate from the start of the drag. A selected ancestor already moves
 * its descendants. Nonuniform scaling is projected onto each object's TRS
 * axes since a Spatial cannot store shear.
 * 第一步：Ctrl 多选，当前操纵器位置是共同支点。第二步：E 旋转或 R 缩放。
 * 第三步：右键或 Esc 取消，松开鼠标提交一次撤销。
 */
final class GroupTransformGesture {
    private record Target(Spatial source, Node parent, Transform local, Transform world) {
    }

    private final List<Target> targets = new ArrayList<>();
    private final Vector3f pivot;
    private final Quaternion basis;
    private final Runnable refresh;

    static List<Spatial> roots(Spatial scene, List<Spatial> selected) {
        if (!(scene instanceof Node root) || !InstanceItems.compatible(selected)) {
            return List.of();
        }
        var chosen = new java.util.HashSet<>(selected);
        List<Spatial> result = new ArrayList<>();
        for (Spatial source : selected) {
            if (source == scene || !source.hasAncestor(root) || WorldEditorSupport.isManagedContainer(source)) {
                continue;
            }
            boolean nested = false;
            for (Spatial p = source; p != root; p = p.getParent()) {
                if (p instanceof AssetLinkNode || p != source && chosen.contains(p)) {
                    nested = true;
                    break;
                }
            }
            if (!nested) {
                result.add(source);
            }
        }
        return result;
    }

    static GroupTransformGesture begin(SceneComposerToolController controller) {
        var selected = controller.getSelectedSpatials();
        if (selected.size() < 2) {
            return null;
        }
        var scene = controller.getRootNode();
        List<Spatial> roots = scene.isReadOnly() ? List.of()
                : roots(scene.getLookup().lookup(Spatial.class), selected);
        return new GroupTransformGesture(roots, controller.getSelectedSpatial(), () -> {
            controller.selectedSpatialTransformed();
            controller.setNeedsSave(true);
        });
    }

    GroupTransformGesture(List<Spatial> roots, Spatial primary, Runnable refresh) {
        this.refresh = refresh;
        pivot = primary.getWorldTranslation().clone();
        basis = primary.getWorldRotation().clone();
        for (Spatial source : roots) {
            targets.add(new Target(source, source.getParent(), source.getLocalTransform().clone(),
                    source.getWorldTransform().clone()));
        }
    }

    void rotate(Quaternion localDelta) {
        Quaternion worldDelta = basis.mult(localDelta).multLocal(basis.inverse()).normalizeLocal();
        for (Target target : targets) {
            Vector3f offset = target.world.getTranslation().subtract(pivot);
            Vector3f position = worldDelta.mult(offset).addLocal(pivot);
            target.source.setLocalTranslation(target.parent.worldToLocal(position, null));
            target.source.setLocalRotation(target.parent.getWorldRotation().inverse().multLocal(worldDelta)
                    .multLocal(target.world.getRotation()).normalizeLocal());
        }
        update();
    }

    void scale(Vector3f start, Vector3f next) {
        Vector3f factors = new Vector3f();
        for (int i = 0; i < 3; i++) {
            float base = start.get(i);
            factors.set(i, Math.abs(base) > 1e-6f ? next.get(i) / base : 1f);
        }
        Quaternion inverse = basis.inverse();
        for (Target target : targets) {
            Vector3f offset = inverse.mult(target.world.getTranslation().subtract(pivot)).multLocal(factors);
            Vector3f position = basis.mult(offset).addLocal(pivot);
            target.source.setLocalTranslation(target.parent.worldToLocal(position, null));
            Quaternion relative = inverse.mult(target.world.getRotation());
            Vector3f scale = target.local.getScale().clone();
            for (int i = 0; i < 3; i++) {
                Vector3f axis = relative.getRotationColumn(i);
                scale.set(i, scale.get(i) * axis.dot(axis.mult(factors)));
            }
            target.source.setLocalScale(scale);
        }
        update();
    }

    private void update() {
        if (!targets.isEmpty()) {
            SceneGraphUpdates.update(targets.get(0).parent);
            for (Target target : targets) {
                var rigid = target.source.getControl(com.jme3.bullet.control.RigidBodyControl.class);
                if (rigid != null) {
                    rigid.setPhysicsLocation(target.source.getWorldTranslation());
                    rigid.setPhysicsRotation(target.source.getWorldRotation());
                }
                var character = target.source.getControl(com.jme3.bullet.control.CharacterControl.class);
                if (character != null) {
                    character.setPhysicsLocation(target.source.getWorldTranslation());
                }
            }
        }
    }

    void cancel() {
        for (Target target : targets) {
            target.source.setLocalTransform(target.local);
        }
        update();
    }

    AbstractUndoableSceneEdit finish() {
        if (targets.stream().allMatch(t -> t.local.equals(t.source.getLocalTransform()))) {
            return null;
        }
        List<Transform> after = targets.stream().map(t -> t.source.getLocalTransform().clone()).toList();
        refresh.run();
        return new AbstractUndoableSceneEdit() {
            @Override
            public void sceneUndo() {
                cancel();
                refresh.run();
            }

            @Override
            public void sceneRedo() {
                for (int i = 0; i < targets.size(); i++) {
                    targets.get(i).source.setLocalTransform(after.get(i));
                }
                update();
                refresh.run();
            }
        };
    }
}
