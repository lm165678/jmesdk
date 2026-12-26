package com.jme3.gde.core.scene.vegetation;

import static com.jme3.gde.core.assets.WorldEditorMessages.text;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.scene.SceneGraphUpdates;
import com.jme3.gde.core.scene.vegetation.VegetationSelectionEdit.Mode;
import com.jme3.gde.core.scene.vegetation.VegetationStroke.BrushType;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.math.Quaternion;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.FastInstancedNode;
import com.jme3.scene.instancing.InstancedNode;
import com.jme3.scene.vegetation.VegetationType;
import com.jme3.scene.world.WorldNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Scene-thread brush storage. A layer stores the type and the prototype transform
 * once. Each live placement is a slot, including after a J3O round trip.
 * 第一步：选快速实例模式和无碰撞的单网格类型，或直接选择场景中已有的快速层。
 * 第二步：绘制时只写局部变换，按类型和水平距离筛选擦除、重新贴合或转换的目标。
 * 第三步：松开鼠标后整笔可撤销。切回普通模式可继续编辑原植被集合。
 */
final class FastVegetation {
    private static final String TYPE = "jme.vegetation.fast.type";
    private static final String MODEL = "jme.vegetation.fast.modelTransform";
    private static final String REGION = "jme.vegetation.fast.region";
    private final Node root;
    private final float span;
    private final float cellSize;
    private final Map<String, List<FastInstancedNode>> layers = new HashMap<>();
    private final Map<String, Geometry> prototypes = new HashMap<>();
    private final Edit stroke;

    FastVegetation(Node root, List<BrushType> brushes, float span, float cellSize, Runnable changed) {
        this.root = root;
        this.span = span;
        this.cellSize = cellSize;
        this.stroke = new Edit(root, null, changed);
        if (!Float.isFinite(cellSize) || cellSize <= 0) {
            throw new IllegalArgumentException(text("vegetationSettingsInvalid"));
        }
        for (BrushType brush : brushes) {
            if (brush.type().isCollisionEnabled()) {
                throw new IllegalArgumentException(text("fastBrushModel"));
            }
            if (brush.destination() == null) {
                List<Geometry> meshes = new ArrayList<>();
                brush.prototype().depthFirstTraversal(s -> {
                    if (s instanceof Geometry geometry) {
                        meshes.add(geometry);
                    }
                });
                if (meshes.size() != 1 || meshes.get(0).getQueueBucket() != RenderQueue.Bucket.Opaque
                        || meshes.get(0).getMaterial().isTransparent() || meshes.get(0).getMesh().getBound() == null) {
                    throw new IllegalArgumentException(text("fastBrushModel"));
                }
                Geometry mesh = meshes.get(0);
                checkScale(mesh.getWorldScale());
                prototypes.put(brush.type().getId(), mesh);
            }
            layers.put(brush.type().getId(), new ArrayList<>());
        }
        scan(root, layer -> {
            for (BrushType brush : brushes) {
                VegetationType saved = layer.getUserData(TYPE);
                if (brush.destination() == layer || (brush.destination() == null && saved != null
                        && saved.getId().equals(brush.type().getId()))) {
                    checkScale(layer.getWorldScale());
                    layers.get(brush.type().getId()).add(layer);
                }
            }
        });
        for (BrushType brush : brushes) {
            if (brush.destination() != null && targets(brush).isEmpty()) {
                throw new IllegalStateException(text("fastStale"));
            }
        }
    }

    private static void checkScale(Vector3f scale) {
        if (!Vector3f.isValidVector(scale) || scale.x == 0 || scale.y == 0 || scale.z == 0) {
            throw new IllegalArgumentException(text("vegetationSettingsInvalid"));
        }
    }

    static void scan(Spatial spatial, Consumer<FastInstancedNode> visit) {
        if (spatial instanceof FastInstancedNode layer) {
            visit.accept(layer);
        } else if (spatial instanceof Node node && !(node instanceof InstancedNode)
                && !(node instanceof com.jme3.scene.AssetLinkNode)) {
            for (Spatial child : node.getChildren()) {
                scan(child, visit);
            }
        }
    }

    static VegetationType type(FastInstancedNode layer) {
        return layer.getUserData(TYPE);
    }

    private List<FastInstancedNode> targets(BrushType brush) {
        return layers.get(brush.type().getId());
    }

    private static Transform model(FastInstancedNode layer) {
        Transform value = layer.getUserData(MODEL);
        return value == null ? new Transform() : value;
    }

    private String region(Vector3f point) {
        if (root instanceof WorldNode) {
            return span + "/" + (long) Math.floor(point.x / span) + "/" + (long) Math.floor(point.z / span);
        }
        return "";
    }

    private FastInstancedNode target(BrushType brush, Vector3f point) {
        if (brush.destination() != null) {
            return brush.destination();
        }
        String region = region(point);
        for (FastInstancedNode layer : targets(brush)) {
            if (region.equals(layer.getUserData(REGION))) {
                return layer;
            }
        }
        Geometry mesh = prototypes.get(brush.type().getId());
        checkScale(root.getWorldScale());
        var layer = new FastInstancedNode(brush.type().getName() + " (Fast)", mesh.getMesh(),
                mesh.getMaterial(), cellSize);
        layer.setUserData(TYPE, brush.type());
        layer.setUserData(MODEL, mesh.getWorldTransform().clone());
        layer.setUserData(REGION, region);
        // Preserve explicit zero on a model parent when flattening the hierarchy.
        for (Spatial part = mesh; part != null; part = part.getParent()) {
            if (part.getLocalDistanceCull() >= 0) {
                layer.setDistanceCull(part.getLocalDistanceCull());
                break;
            }
        }
        if (root instanceof WorldNode) {
            Vector3f origin = new Vector3f((float) Math.floor(point.x / span) * span, 0,
                    (float) Math.floor(point.z / span) * span);
            layer.setLocalTranslation(root.worldToLocal(origin, null));
        }
        Node parent = WorldEditorSupport.attachObject(root, layer);
        stroke.created.put(layer, parent);
        targets(brush).add(layer);
        return layer;
    }

    private static Vector3f pivot(Transform model) {
        return model.transformInverseVector(Vector3f.ZERO, null);
    }

    void nearby(BrushType brush, Vector3f center, float radius, Consumer<Vector3f> consumer) {
        for (FastInstancedNode layer : targets(brush)) {
            Vector3f pivot = pivot(model(layer));
            Transform value = new Transform();
            Vector3f point = new Vector3f();
            layer.forEachInstanceInCylinder(center, radius, pivot, id -> {
                layer.getInstanceTransform(id, value).transformVector(pivot, point);
                consumer.accept(layer.localToWorld(point, point));
            });
        }
    }

    private static Transform local(FastInstancedNode layer, Transform world) {
        return new Transform(layer.worldToLocal(world.getTranslation(), null),
                layer.getWorldRotation().inverse().mult(world.getRotation()),
                world.getScale().divide(layer.getWorldScale()));
    }

    void paint(List<VegetationStroke.Planned> plans) {
        if (plans.isEmpty()) {
            return;
        }
        int start = count();
        int created = stroke.created.size();
        try {
            for (var plan : plans) {
                var layer = target(plan.brush(), plan.hit().position());
                Quaternion rotation = VegetationStroke.orientation(plan.hit(), plan.brush().type(), plan.yaw());
                Transform placement = new Transform(plan.hit().position(), rotation);
                placement.setScale(plan.scale());
                Transform value = local(layer, model(layer).clone().combineWithParent(placement));
                int id = layer.addInstance(value);
                stroke.slots.add(new Slot(layer, id, null, value, null, layer.getParent()));
            }
        } catch (RuntimeException error) {
            for (int i = count() - 1; i >= start; i--) {
                Slot slot = stroke.slots.remove(i);
                slot.layer.removeInstance(slot.id);
            }
            var added = new ArrayList<>(stroke.created.keySet());
            for (int i = created; i < added.size(); i++) {
                var layer = added.get(i);
                layer.removeFromParent();
                stroke.created.remove(layer);
                layers.get(type(layer).getId()).remove(layer);
            }
            SceneGraphUpdates.update(root);
            throw error;
        }
        stroke.applied = true;
        stroke.refresh();
    }

    int count() {
        return stroke.slots.size();
    }

    void undo() {
        stroke.sceneUndo();
    }

    void redo() {
        stroke.sceneRedo();
    }

    static Edit select(Node root, VegetationEditorPanel.Settings settings, Vector3f center,
            Mode mode, Runnable changed) {
        float r = settings.radius();
        if (!WorldEditorSupport.areaReady(root, center.x - r, center.z - r, center.x + r, center.z + r)) {
            throw new IllegalStateException(text("vegetationLoadRegions"));
        }
        SceneGraphUpdates.update(root);
        var fast = new FastVegetation(root, settings.types(), settings.collectionSize(), settings.fastCellSize(), changed);
        var edit = new Edit(root, mode, changed);
        for (BrushType brush : settings.types()) {
            for (FastInstancedNode layer : fast.targets(brush)) {
                Transform model = model(layer);
                Vector3f pivot = pivot(model);
                layer.forEachInstanceInCylinder(center, r, pivot, id -> {
                    if (edit.slots.size() >= 8192) {
                        throw new IllegalArgumentException(text("vegetationSelectionLimit"));
                    }
                    Transform before = layer.getInstanceTransform(id, null);
                    Transform after = null;
                    Geometry copy = null;
                    if (mode == Mode.REPROJECT) {
                        Transform world = before.clone().combineWithParent(layer.getWorldTransform());
                        Vector3f p = world.transformVector(pivot, null);
                        var hit = VegetationStroke.surface(root, brush.type(), p.x, p.y, p.z);
                        if (hit == null) {
                            return;
                        }
                        if (brush.type().isAlignToNormal()) {
                            Quaternion heading = world.getRotation().mult(model.getRotation().inverse());
                            Vector3f up = heading.mult(Vector3f.UNIT_Y);
                            // Remove the old tilt while retaining the twist about the vertical axis.
                            if (up.y > -.9999f) {
                                Quaternion tilt = new Quaternion().fromAngleAxis(
                                        (float) Math.acos(Math.min(1, up.y)), Vector3f.UNIT_Y.cross(up).normalizeLocal());
                                Quaternion aligned = VegetationStroke.orientation(hit, brush.type(), 0);
                                world.setRotation(aligned.mult(tilt.inverse()).mult(world.getRotation()));
                            }
                        }
                        world.setTranslation(hit.position().subtract(world.getRotation().mult(pivot.mult(world.getScale()))));
                        after = local(layer, world);
                        after.setScale(before.getScale());
                    } else if (mode == Mode.CONVERT) {
                        Geometry batch = (Geometry) layer.getChild(0);
                        copy = new Geometry(brush.type().getName(), batch.getMesh());
                        copy.setMaterial(batch.getMaterial().clone());
                        copy.getMaterial().setBoolean("UseInstancing", false);
                        copy.setLocalTransform(before.clone().combineWithParent(layer.getLocalTransform()));
                    }
                    edit.slots.add(new Slot(layer, id, before, after, copy, layer.getParent()));
                });
            }
        }
        return edit;
    }

    private record Slot(FastInstancedNode layer, int id, Transform before, Transform after,
                        Geometry copy, Node parent) {
        void apply(boolean redo) {
            Transform value = redo ? after : before;
            if (value == null) {
                layer.removeInstance(id);
                if (copy != null) {
                    parent.attachChild(copy);
                }
            } else if (before == null || after == null) {
                int allocated = layer.addInstance(value);
                if (allocated != id) {
                    layer.removeInstance(allocated);
                    throw new IllegalStateException(text("fastStale"));
                }
                if (copy != null) {
                    copy.removeFromParent();
                }
            } else {
                layer.setInstanceTransform(id, value);
            }
        }
    }

    static final class Edit extends AbstractUndoableSceneEdit {
        private final Node root;
        private final Mode mode;
        private final Runnable changed;
        private final List<Slot> slots = new ArrayList<>();
        private final Map<FastInstancedNode, Node> created = new LinkedHashMap<>();
        private boolean applied;

        Edit(Node root, Mode mode, Runnable changed) {
            this.root = root;
            this.mode = mode;
            this.changed = changed;
        }

        int count() {
            return slots.size();
        }

        private void refresh() {
            SceneGraphUpdates.update(root);
            changed.run();
        }

        private void replay(boolean redo) {
            if (applied == redo) {
                throw new IllegalStateException(text("fastStale"));
            }
            for (Slot slot : slots) {
                if (slot.layer.getParent() != slot.parent
                        && !(redo && created.containsKey(slot.layer) && slot.layer.getParent() == null)
                        || slot.layer.hasInstance(slot.id) != ((redo ? slot.before : slot.after) != null)
                        || slot.copy != null && slot.copy.getParent() != (redo ? null : slot.parent)) {
                    throw new IllegalStateException(text("fastStale"));
                }
            }
            if (redo) {
                created.forEach((layer, parent) -> parent.attachChild(layer));
            }
            int done = 0;
            try {
                // LIFO free slots make the reverse traversal essential for restoring the exact IDs.
                for (; done < slots.size(); done++) {
                    slots.get(redo ? done : slots.size() - 1 - done).apply(redo);
                }
            } catch (RuntimeException failure) {
                while (done > 0) {
                    done--;
                    slots.get(redo ? done : slots.size() - 1 - done).apply(!redo);
                }
                if (redo) {
                    detachEmpty();
                }
                SceneGraphUpdates.update(root);
                throw failure;
            }
            if (!redo) {
                detachEmpty();
            }
            applied = redo;
            refresh();
        }

        private void detachEmpty() {
            for (var layer : created.keySet()) {
                if (layer.getInstanceCount() == 0) {
                    layer.removeFromParent();
                }
            }
        }

        @Override
        public void sceneUndo() {
            replay(false);
        }

        @Override
        public void sceneRedo() {
            replay(true);
        }

        @Override
        public String getPresentationName() {
            return text(mode == null ? "vegetationPaint" : "vegetation." + mode.name());
        }
    }
}
