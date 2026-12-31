package com.jme3.gde.core.scene.lightmapper;

import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.environment.gi.ProbeLightmapAsset;
import com.jme3.material.Material;
import com.jme3.math.Transform;
import com.jme3.scene.*;
import com.jme3.scene.instancing.*;
import com.jme3.texture.Texture2D;
import java.util.*;
import java.util.function.Consumer;

/**
 * Scene-thread transaction shared by Probe GI and Radiosity. No bake proxy
 * enters the authored scene. The caller owns cancellation until publication.
 * <pre>{@code
 * // 第一步：采集接收体，按原流程为每个代理计算光照。
 * InstanceReceivers batch = new InstanceReceivers();
 * root.depthFirstTraversal(s -> batch.visit(s, candidates::add));
 * // 第二步：暂存结果，提交前检查源对象。失败时不改动实例。
 * batch.stage(proxy, uvMesh, indirect, direction);
 * batch.publish(root);
 * // 第三步：后续提交失败时恢复。
 * batch.rollback();
 * }</pre>
 */
public final class InstanceReceivers {
    private record Target(Node owner, Geometry source, int id, long revision, Transform world,
            Mesh mesh, Material material, long materialRevision, InstanceLightmaps previous) {
    }

    private record Result(Geometry target, Mesh mesh, ProbeLightmapAsset indirect, Texture2D direction) {
    }

    private final Map<Geometry, Target> targets = new IdentityHashMap<>();
    private final Map<FastInstancedNode, List<Geometry>> layers = new IdentityHashMap<>();
    private final List<Result> results = new ArrayList<>();
    private final Map<Node, InstanceLightmaps> previous = new IdentityHashMap<>();
    private final Set<Geometry> requested = Collections.newSetFromMap(new IdentityHashMap<>());

    private static boolean movable(Spatial source) {
        for (Spatial cursor = source; cursor != null; cursor = cursor.getParent()) {
            var body = cursor.getControl(RigidBodyControl.class);
            if (body != null && (body.getMass() != 0f || body.isKinematic())) {
                return true;
            }
        }
        return source.getMobility() != Mobility.Static;
    }

    private static boolean supported(Geometry g) {
        Material material = g.getMaterial();
        return material != null && material.getMaterialDef().getMaterialParam("UseInstanceLightmap") != null
                && !material.isTransparent() && g.getQueueBucket() == com.jme3.renderer.queue.RenderQueue.Bucket.Opaque;
    }

    /** Visits source receivers and detached fast proxies. Excludes all generated draws. */
    public void visit(Spatial spatial, Consumer<Geometry> visitor) {
        if (spatial instanceof FastInstancedNode layer && !movable(layer)) {
            List<Geometry> proxies = layers.computeIfAbsent(layer, this::expand);
            proxies.forEach(visitor);
        }
        if (!(spatial instanceof Geometry g) || g instanceof InstancedGeometry) {
            return;
        }
        if (g.isGrouped()) {
            if (!supported(g) || movable(g)) {
                return;
            }
            for (Node parent = g.getParent(); parent != null; parent = parent.getParent()) {
                if (parent instanceof InstancedNode group && parent.getClass() == InstancedNode.class
                        && group.getInstanceBatch(g) != null) {
                    targets.putIfAbsent(g, snapshot(group, g, -1, 0, g.getWorldTransform()));
                    visitor.accept(g);
                    return;
                }
            }
            return;
        }
        visitor.accept(g);
    }

    private Target snapshot(Node owner, Geometry source, int id, long revision, Transform world) {
        return new Target(owner, source, id, revision, world.clone(), source.getMesh(), source.getMaterial(),
                source.getMaterial().getContentRevision(), InstanceLightmaps.get(owner));
    }

    private List<Geometry> expand(FastInstancedNode layer) {
        List<Geometry> result = new ArrayList<>();
        Geometry prototype = null;
        for (Spatial child : layer.getChildren()) {
            if (child instanceof FastInstancedNode.Batch batch) {
                prototype = batch;
                break;
            }
        }
        if (prototype == null || !supported(prototype)) {
            return result;
        }
        for (int id = 0; id < layer.getSlotCount(); id++) {
            if (!layer.hasInstance(id)) {
                continue;
            }
            Geometry proxy = new Geometry(layer.getName() + " #" + id, prototype.getMesh());
            proxy.setMaterial(prototype.getMaterial());
            proxy.setLocalTransform(layer.getInstanceTransform(id, null).combineWithParent(layer.getWorldTransform()));
            proxy.setShadowMode(layer.getShadowMode());
            proxy.setMobility(Mobility.Static);
            proxy.updateGeometricState();
            targets.put(proxy, snapshot(layer, prototype, id, layer.getInstanceRevision(), proxy.getWorldTransform()));
            result.add(proxy);
        }
        return result;
    }

    /** Returns true for a grouped source or a detached bake proxy. */
    public boolean contains(Geometry receiver) {
        return targets.containsKey(receiver);
    }

    /** Tracks the required receivers before starting a potentially partial bake. */
    public void request(Geometry receiver) {
        if (contains(receiver)) {
            requested.add(receiver);
        }
    }

    /** Retains only the indirect tile and optional directional companion until publication. */
    public void stage(Geometry receiver, Mesh mesh, ProbeLightmapAsset indirect, Texture2D direction) {
        results.add(new Result(receiver, mesh, indirect, direction));
    }

    private void validate(Spatial root, Target t) {
        boolean attached = t.owner == root || root instanceof Node node && t.owner.hasAncestor(node);
        if (!attached || t.source.getMesh() != t.mesh || t.source.getMaterial() != t.material
                || t.material.getContentRevision() != t.materialRevision || movable(t.source)
                || InstanceLightmaps.get(t.owner) != t.previous) {
            throw new IllegalStateException("Instance receiver changed during bake");
        }
        if (t.owner instanceof FastInstancedNode layer) {
            if (layer.getInstanceRevision() != t.revision || !layer.hasInstance(t.id)
                    || !layer.getInstanceTransform(t.id, null).combineWithParent(layer.getWorldTransform()).equals(t.world)) {
                throw new IllegalStateException("Fast instance changed during bake");
            }
        } else if (!t.source.getWorldTransform().equals(t.world)
                || ((InstancedNode) t.owner).getInstanceBatch(t.source) == null) {
            throw new IllegalStateException("Instance changed during bake");
        }
    }

    /** Publishes complete layouts. A stale, failed or incomplete bake leaves all owners untouched. */
    public int publish(Spatial root) {
        if (requested.size() != results.size()) {
            throw new IllegalStateException("Incomplete instance bake. Previous instance Lightmaps retained.");
        }
        Map<Node, InstanceLightmapBuilder> builders = new LinkedHashMap<>();
        for (Result result : results) {
            Target t = targets.get(result.target);
            validate(root, t);
            InstanceLightmapBuilder builder = builders.computeIfAbsent(t.owner, n ->
                    new InstanceLightmapBuilder(n, 4096));
            if (t.id >= 0) {
                builder.add(t.id, result.mesh, result.indirect, result.direction);
            } else {
                builder.add(t.source, result.mesh, result.indirect, result.direction);
            }
        }
        Map<Node, InstanceLightmaps> next = new LinkedHashMap<>();
        builders.forEach((owner, builder) -> next.put(owner, builder.build()));
        try {
            next.forEach((owner, layout) -> {
                previous.put(owner, InstanceLightmaps.get(owner));
                InstanceLightmaps.install(owner, layout);
            });
        } catch (RuntimeException e) {
            rollback();
            throw e;
        }
        return results.size();
    }

    /** Restores the pre-commit layouts after a failed publication. */
    public void rollback() {
        previous.forEach(InstanceLightmaps::install);
        previous.clear();
    }
}
