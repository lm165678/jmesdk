package com.jme3.gde.core.scene.vegetation;

import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.InstancedGeometry;
import com.jme3.scene.vegetation.VegetationInstancedNode;
import com.jme3.util.clone.Cloner;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Scene-thread erase, surface reprojection and conversion, each as one undo edit.
 * 第一步：prepare 筛选要处理的实例且不修改场景；第二步：sceneRedo 后登记撤销；
 * 第三步：sceneUndo 恢复原实例、类型、随机尺寸和稳定ID。交互副本保持原位置，
 * 脱离实例集合且使用关闭实例化的独立材质，之后可添加普通场景控制器。
 */
public final class VegetationSelectionEdit extends AbstractUndoableSceneEdit {
    public enum Mode { ERASE, REPROJECT, CONVERT }
    private final List<Change> changes;
    private final Mode mode;
    private final Runnable changed;
    private final java.util.Map<VegetationInstancedNode, Node> emptied = new java.util.IdentityHashMap<>();
    private boolean applied;

    private VegetationSelectionEdit(List<Change> changes, Mode mode, Runnable changed) {
        this.changes = List.copyOf(changes);
        this.mode = mode;
        this.changed = java.util.Objects.requireNonNull(changed);
    }

    public static VegetationSelectionEdit prepare(Node root, Set<String> types, Vector3f center, float radius,
            Mode mode, Runnable changed) {
        if (!Vector3f.isValidVector(center) || !Float.isFinite(radius) || radius <= 0) {
            throw new IllegalArgumentException(WorldEditorMessages.text("vegetationSettingsInvalid"));
        }
        if (!WorldEditorSupport.areaReady(root, center.x - radius, center.z - radius, center.x + radius, center.z + radius)) {
            throw new IllegalStateException(WorldEditorMessages.text("vegetationLoadRegions"));
        }
        com.jme3.gde.core.scene.SceneGraphUpdates.update(root);
        List<Change> changes = new ArrayList<>();
        collect(root, types, center, radius, mode, root, changes);
        return new VegetationSelectionEdit(changes, mode, changed);
    }

    public int getPlacementCount() {
        return changes.size();
    }

    private static void collect(Spatial spatial, Set<String> types, Vector3f center, float radius, Mode mode,
            Node root, List<Change> changes) {
        if (spatial instanceof VegetationInstancedNode collection) {
            if (!types.contains(collection.getType().getId())) {
                return;
            }
            for (Spatial source : collection.getChildren()) {
                if (source instanceof InstancedGeometry) {
                    continue;
                }
                Vector3f position = source.getWorldTranslation();
                double dx = position.x - center.x;
                double dz = position.z - center.z;
                if (dx * dx + dz * dz > (double) radius * radius) {
                    continue;
                }
                if (changes.size() >= 8192) {
                    throw new IllegalArgumentException(WorldEditorMessages.text("vegetationSelectionLimit"));
                }
                Transform before = source.getLocalTransform().clone();
                Transform after = null;
                Spatial interactive = null;
                if (mode == Mode.REPROJECT) {
                    VegetationStroke.Hit hit = VegetationStroke.surface(root, collection.getType(), position.x, position.y, position.z);
                    if (hit == null) {
                        continue;
                    }
                    Float yaw = source.getUserData("jme.vegetation.yaw");
                    Node target = new Node();
                    VegetationStroke.setPlacementTransform(target, collection, hit, collection.getType(), yaw == null ? 0 : yaw, source.getWorldScale().x);
                    after = target.getLocalTransform().clone();
                    // Surface fitting changes pose; user-authored nonuniform scale remains intact.
                    after.setScale(before.getScale());
                    if (after.equals(before)) {
                        continue;
                    }
                } else if (mode == Mode.CONVERT) {
                    interactive = interactiveCopy(source, collection);
                }
                changes.add(new Change(collection, source, source.getUserData(VegetationInstancedNode.INSTANCE_ID),
                        before, after, interactive, collection.getParent()));
            }
        } else if (spatial instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                collect(child, types, center, radius, mode, root, changes);
            }
        }
    }

    private static Spatial interactiveCopy(Spatial source, VegetationInstancedNode collection) {
        Cloner cloner = new Cloner();
        cloner.setClonedValue(collection, null);
        source.depthFirstTraversal(spatial -> {
            if (spatial instanceof Geometry geometry) {
                cloner.setClonedValue(geometry.getMesh(), geometry.getMesh());
            }
        });
        Spatial copy = cloner.clone(source);
        copy.depthFirstTraversal(spatial -> {
            if (spatial instanceof Geometry geometry && geometry.getMaterial().getMaterialDef().getMaterialParam("UseInstancing") != null) {
                geometry.getMaterial().setBoolean("UseInstancing", false);
            }
        });
        copy.setUserData(VegetationInstancedNode.INSTANCE_ID, null);
        copy.setUserData("jme.vegetation.convertedFrom", collection.getCollectionId() + "/" + source.getUserData(VegetationInstancedNode.INSTANCE_ID));
        Transform world = source.getWorldTransform();
        Node parent = collection.getParent();
        copy.setLocalTranslation(parent.worldToLocal(world.getTranslation(), null));
        copy.setLocalRotation(parent.getWorldRotation().inverse().mult(world.getRotation()));
        copy.setLocalScale(world.getScale().divide(parent.getWorldScale()));
        return copy;
    }

    @Override
    public void sceneRedo() {
        if (applied) {
            throw new IllegalStateException("Vegetation edit is already applied");
        }
        for (Change change : changes) {
            if (change.source().getParent() != change.collection() || change.parent() != change.collection().getParent()
                    || mode == Mode.CONVERT && change.interactive().getParent() != null) {
                throw new IllegalStateException("Vegetation placement changed ownership");
            }
        }
        for (Change change : changes) {
            if (mode == Mode.REPROJECT) {
                change.source().setLocalTransform(change.after());
            } else {
                change.collection().removeInstance(change.id());
                if (mode == Mode.CONVERT) {
                    change.parent().attachChild(change.interactive());
                }
            }
        }
        emptied.clear();
        if (mode != Mode.REPROJECT) {
            for (Change change : changes) {
                if (change.collection().getPlacementCount() == 0 && change.collection().getParent() != null) {
                    emptied.put(change.collection(), change.parent());
                    change.collection().removeFromParent();
                }
            }
        }
        updateParents();
        applied = true;
        if (!changes.isEmpty()) {
            changed.run();
        }
    }

    @Override
    public void sceneUndo() {
        if (!applied) {
            throw new IllegalStateException("Vegetation edit is already undone");
        }
        for (Change change : changes) {
            if (mode == Mode.REPROJECT && change.source().getParent() != change.collection()
                    || mode != Mode.REPROJECT && change.source().getParent() != null
                    || mode == Mode.CONVERT && change.interactive().getParent() != change.parent()
                    || mode != Mode.REPROJECT && change.collection().findInstance(change.id()) != null
                    || change.collection().getParent() != change.parent()
                        && !(change.collection().getParent() == null && emptied.get(change.collection()) == change.parent())) {
                throw new IllegalStateException("Vegetation placement changed ownership");
            }
        }
        emptied.forEach((collection, parent) -> parent.attachChild(collection));
        for (Change change : changes) {
            if (mode == Mode.REPROJECT) {
                change.source().setLocalTransform(change.before());
            } else {
                if (mode == Mode.CONVERT) {
                    change.interactive().removeFromParent();
                }
                change.collection().addInstance(change.source(), change.id());
            }
        }
        updateParents();
        applied = false;
        if (!changes.isEmpty()) {
            changed.run();
        }
    }

    @Override
    public String getPresentationName() {
        return WorldEditorMessages.text("vegetation." + mode.name());
    }

    private void updateParents() {
        Set<Node> parents = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Change change : changes) {
            parents.add(change.parent());
        }
        for (Node parent : parents) {
            com.jme3.gde.core.scene.SceneGraphUpdates.update(parent);
        }
        for (Change change : changes) {
            VegetationCollisionSupport.synchronize(change.source());
            if (change.interactive() != null) {
                VegetationCollisionSupport.synchronize(change.interactive());
            }
        }
    }

    private record Change(VegetationInstancedNode collection, Spatial source, String id, Transform before,
            Transform after, Spatial interactive, Node parent) { }
}
