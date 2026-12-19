package com.jme3.gde.core.scene.instances;

import static com.jme3.gde.core.assets.WorldEditorMessages.text;
import com.jme3.gde.core.scene.SceneCopyIdentity;
import com.jme3.gde.core.scene.SceneGraphUpdates;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.math.Transform;
import com.jme3.scene.Geometry;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.ClusteredInstancedNode;
import com.jme3.scene.instancing.InstancedGeometry;
import com.jme3.scene.instancing.InstancedNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A user instance is a direct authored child, possibly a multi-part model.
 * No draw packets or vegetation placements are exposed as editable instances.
 * 第一步：点击实例或在树中选择所属节点。第二步：Ctrl 选择同组同型对象。
 * 第三步：Shift+W 轴拖动复制，Delete 删除，Ctrl+Z 恢复。
 * Mutations and the transient last-source cache belong to the scene thread.
 */
public final class InstanceItems {
    private static final Map<InstancedNode, Spatial> EMPTY_TEMPLATES = new WeakHashMap<>();

    private InstanceItems() {
    }

    public static boolean editable(Spatial spatial) {
        return spatial != null && (spatial.getClass() == InstancedNode.class
                || spatial.getClass() == ClusteredInstancedNode.class);
    }

    public static Spatial item(Spatial hit) {
        if (hit instanceof InstancedGeometry) {
            return null;
        }
        for (Spatial cursor = hit; cursor != null; cursor = cursor.getParent()) {
            if (editable(cursor.getParent())) {
                return cursor;
            }
        }
        return null;
    }

    public static List<Spatial> children(InstancedNode owner) {
        return owner.getChildren().stream().filter(s -> !(s instanceof InstancedGeometry)).toList();
    }

    private static List<Geometry> parts(Spatial source) {
        List<Geometry> parts = new ArrayList<>();
        source.depthFirstTraversal(spatial -> {
            if (spatial instanceof Geometry geometry && !(geometry instanceof InstancedGeometry)) {
                parts.add(geometry);
            }
        });
        return parts;
    }

    /** Ordinary selections stay unrestricted. Mixed owners and mixed draw types are rejected. */
    public static boolean compatible(List<Spatial> selection) {
        if (selection.size() < 2) {
            return true;
        }
        Spatial first = item(selection.get(0));
        if (first == null) {
            return selection.stream().noneMatch(s -> item(s) != null);
        }
        List<Geometry> reference = parts(first);
        for (Spatial candidate : selection) {
            if (candidate.getParent() != first.getParent() || item(candidate) != candidate) {
                return false;
            }
            List<Geometry> other = parts(candidate);
            if (reference.isEmpty() || other.size() != reference.size()) {
                return false;
            }
            for (int i = 0; i < reference.size(); i++) {
                Geometry a = reference.get(i);
                Geometry b = other.get(i);
                if (a.getMesh() != b.getMesh() || a.getMaterial() != b.getMaterial()
                        || a.getLodLevel() != b.getLodLevel()) {
                    return false;
                }
            }
        }
        return true;
    }

    public static Spatial copy(Spatial source) {
        Spatial copy = source.clone(false);
        SceneCopyIdentity.renew(copy);
        copy.setName((source.getName() == null ? "Instance" : source.getName()) + " Copy");
        return copy;
    }

    public static void attach(InstancedNode owner, Spatial child, int index) {
        owner.attachChildAt(child, Math.min(index, owner.getQuantity()));
        try {
            owner.instance(child);
        } catch (RuntimeException error) {
            child.removeFromParent();
            throw error;
        }
    }

    public static boolean hasTemplate(InstancedNode owner) {
        return EMPTY_TEMPLATES.containsKey(owner);
    }

    public static AbstractUndoableSceneEdit add(InstancedNode owner, Spatial template, Runnable changed) {
        if (template == null) {
            template = EMPTY_TEMPLATES.get(owner);
        } else {
            check(owner, template);
        }
        if (template == null || !editable(owner)) {
            throw InstanceSceneEdit.rejected();
        }
        Spatial added = copy(template);
        return edit("instanceAdd", owner, changed, () -> attach(owner, added, owner.getQuantity()), added::removeFromParent);
    }

    private static void check(InstancedNode owner, Spatial source) {
        if (!editable(owner) || source.getParent() != owner || item(source) != source) {
            throw InstanceSceneEdit.rejected();
        }
    }

    public static AbstractUndoableSceneEdit remove(InstancedNode owner, List<Spatial> selection, Runnable changed) {
        if (selection.isEmpty() || !compatible(selection)) {
            throw InstanceSceneEdit.rejected();
        }
        for (Spatial source : selection) {
            check(owner, source);
        }
        List<Spatial> before = children(owner);
        var removing = java.util.Set.copyOf(selection);
        List<Spatial> deleted = before.stream().filter(removing::contains).toList();
        if (deleted.size() != selection.size()) {
            throw InstanceSceneEdit.rejected();
        }
        return edit("instanceDelete", owner, changed, () -> {
            if (deleted.size() == before.size()) {
                EMPTY_TEMPLATES.put(owner, copy(deleted.get(0)));
            }
            deleted.forEach(Spatial::removeFromParent);
        }, () -> {
            // Draw packets can move when the final member is removed. Restore
            // relative to authored siblings, never a stale packet index.
            for (int i = before.size() - 1; i >= 0; i--) {
                Spatial child = before.get(i);
                if (removing.contains(child)) {
                    int index = i + 1 == before.size() ? owner.getQuantity() : owner.getChildIndex(before.get(i + 1));
                    attach(owner, child, index);
                }
            }
            EMPTY_TEMPLATES.remove(owner);
        });
    }

    public static AbstractUndoableSceneEdit transform(InstancedNode owner, Spatial source, Transform transform,
            Runnable changed) {
        check(owner, source);
        Transform before = source.getLocalTransform().clone();
        Transform after = transform.clone();
        return edit("instanceList", owner, changed, () -> source.setLocalTransform(after),
                () -> source.setLocalTransform(before));
    }

    public static AbstractUndoableSceneEdit configure(ClusteredInstancedNode owner, InstanceOptions options,
            Runnable changed) {
        InstanceOptions before = new InstanceOptions(InstanceSceneEdit.Mode.CLUSTERED,
                owner.getLeafCapacity(), owner.isCpuClusterCullingEnabled());
        return edit("instanceRebuild", owner, changed, () -> options.configure(owner), () -> before.configure(owner));
    }

    private static AbstractUndoableSceneEdit edit(String title, InstancedNode owner, Runnable changed,
            Runnable redo, Runnable undo) {
        return new AbstractUndoableSceneEdit() {
            private void apply(Runnable operation) {
                operation.run();
                SceneGraphUpdates.update(owner);
                changed.run();
            }

            @Override
            public void sceneRedo() {
                apply(redo);
            }

            @Override
            public void sceneUndo() {
                apply(undo);
            }

            @Override
            public String getPresentationName() {
                return text(title);
            }
        };
    }
}
