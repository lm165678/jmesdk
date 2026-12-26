package com.jme3.gde.scenecomposer;

import com.jme3.bounding.BoundingVolume;
import com.jme3.collision.CollisionResults;
import com.jme3.math.Matrix4f;
import com.jme3.math.Quaternion;
import com.jme3.math.Ray;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.FastInstancedNode;

/**
 * One detached transform target for the selected slot. Existing W/E/R gestures
 * and their undo actions keep this identity even after another slot is selected.
 * 第一步：在场景树选择快速层。第二步：在视口点击该层中的一株。
 * 第三步：拖动 W/E/R 手柄编辑该株，右键取消拖动。代理不会挂入场景或写入 J3O。
 */
final class FastInstanceTarget extends Geometry {
    final FastInstancedNode layer;
    final int id;
    private final FastInstancedNode.Batch source;
    private final Node frame = new Node("Instance coordinate frame");
    private long revision = -1;

    FastInstanceTarget(FastInstancedNode layer, int id) {
        this(layer, id, batch(layer));
    }

    private FastInstanceTarget(FastInstancedNode layer, int id, FastInstancedNode.Batch source) {
        super("Instance " + id, source.getMesh());
        this.layer = layer;
        this.id = id;
        this.source = source;
        setMaterial(source.getMaterial());
        frame.attachChild(this);
        sync();
    }

    private static FastInstancedNode.Batch batch(FastInstancedNode layer) {
        for (Spatial child : layer.getChildren()) {
            if (child instanceof FastInstancedNode.Batch batch) {
                return batch;
            }
        }
        throw new IllegalStateException("Missing fast instance batch");
    }

    // The detached handle cannot inherit the real layer's visibility.
    boolean visibleFrom(Vector3f eye) {
        if (!layer.hasInstance(id)) {
            return false;
        }
        for (Spatial part = source; part != null; part = part.getParent()) {
            if (part.getLocalCullHint() == CullHint.Always) {
                return false;
            }
        }
        float cutoff = source.getDistanceCull();
        if (cutoff <= 0) {
            return true;
        }
        Vector3f scale = getWorldScale();
        float extent = Math.max(Math.abs(scale.x), Math.max(Math.abs(scale.y), Math.abs(scale.z)));
        float radius = cutoff + source.modelRadius() * extent;
        return getWorldTranslation().distanceSquared(eye) <= radius * radius;
    }

    void sync() {
        boolean moved = !frame.getLocalTransform().equals(source.getWorldTransform());
        if (moved) {
            frame.setLocalTransform(source.getWorldTransform());
        }
        if (revision != layer.getInstanceRevision() || moved) {
            super.setLocalTransform(layer.getInstanceTransform(id, null));
            revision = layer.getInstanceRevision();
            frame.updateGeometricState();
        }
    }

    private void write() {
        layer.setInstanceTransform(id, getLocalTransform());
        revision = layer.getInstanceRevision();
        frame.updateGeometricState();
    }

    @Override
    public void setLocalTranslation(Vector3f value) {
        sync();
        super.setLocalTranslation(value);
        write();
    }

    @Override
    public void setLocalRotation(Quaternion value) {
        sync();
        super.setLocalRotation(value);
        write();
    }

    @Override
    public void setLocalScale(Vector3f value) {
        sync();
        super.setLocalScale(value);
        write();
    }

    record Hit(int id, float distance) {
    }

    /** Only issued on a click. The page test precedes precise shared-mesh ray tests. */
    static Hit pick(FastInstancedNode layer, Ray ray, Vector3f eye) {
        FastInstancedNode.Batch batch = batch(layer);
        for (Spatial part = batch; part != null; part = part.getParent()) {
            if (part.getLocalCullHint() == CullHint.Always || part instanceof com.jme3.scene.AssetLinkNode) {
                return null;
            }
        }
        if (layer.getInstanceCount() == 0 || !batch.getWorldBound().intersects(ray)) {
            return null;
        }
        var mesh = batch.getMesh();
        var parent = batch.getWorldTransform();
        var world = new Transform();
        var matrix = new Matrix4f();
        BoundingVolume bound = mesh.getBound().clone();
        var results = new CollisionResults();
        Hit[] closest = new Hit[1];
        layer.forEachInstanceAlongRay(ray, eye, slot -> {
            layer.getInstanceTransform(slot, world).combineWithParent(parent);
            mesh.getBound().transform(world, bound);
            if (bound.intersects(ray)) {
                results.clear();
                mesh.collideWith(ray, world.toTransformMatrix(matrix), bound, results);
                var hit = results.getClosestCollision();
                if (hit != null && hit.getDistance() <= ray.getLimit()
                        && (closest[0] == null || hit.getDistance() < closest[0].distance)) {
                    closest[0] = new Hit(slot, hit.getDistance());
                }
            }
        });
        return closest[0];
    }
}
