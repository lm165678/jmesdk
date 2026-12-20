package com.jme3.gde.core.scene.instances;

import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.material.Material;
import com.jme3.math.Matrix3f;
import com.jme3.math.Matrix4f;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.GeometryGroupNode;
import com.jme3.scene.Mesh;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.VertexBuffer;
import com.jme3.scene.control.LodControl;
import com.jme3.scene.instancing.ClusteredInstancedNode;
import com.jme3.scene.instancing.InstancedNode;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import jme3tools.optimize.GeometryBatchFactory;

/**
 * Scene-thread transaction retaining exact authored objects for undo.
 * 第一步：从场景树选择同级对象，带独立刚体时使用 Instance 保留各自的碰撞与运动。
 * 第二步：prepare 完成兼容性预检而不移动源对象；
 * 第三步：sceneRedo 安装并登记到 SDK 撤销管理器；sceneUndo 恢复原对象与顺序。
 * Batch 只合并静态网格。带静态刚体时，移动整个合批节点以同时移动网格和碰撞。
 * No shader, lightmap or probe implementation changes. Unsupported bindings are
 * rejected before mutation. The common parent retains inherited light/overrides.
 */
public final class InstanceSceneEdit extends AbstractUndoableSceneEdit {
    public enum Mode { MERGE, INSTANCE, CLUSTERED }

    private final Node parent;
    private final List<Spatial> sources;
    private final List<Integer> indices = new ArrayList<>();
    private final Map<Geometry, Material> originals = new IdentityHashMap<>();
    private final Map<Material, Material> instanceMaterials = new IdentityHashMap<>();
    private final Map<Geometry, Mesh> originalMeshes = new IdentityHashMap<>();
    private final Map<Geometry, Geometry> representatives = new IdentityHashMap<>();
    private final List<StaticBody> staticBodies = new ArrayList<>();
    private final Spatial result;
    private final Mode mode;
    private final Runnable changed;
    private boolean applied;

    private InstanceSceneEdit(List<Spatial> selection, Mode mode, Runnable changed, boolean matched) {
        this.mode = mode;
        this.changed = changed;
        if (selection == null || selection.size() < 2 || selection.size() > 100_000) {
            throw rejected();
        }
        parent = selection.get(0).getParent();
        if (parent == null || parent instanceof GeometryGroupNode || WorldEditorSupport.isManagedContainer(selection.get(0))) {
            throw rejected();
        }
        var unique = java.util.Collections.newSetFromMap(new IdentityHashMap<Spatial, Boolean>());
        List<Geometry> geometries = new ArrayList<>();
        for (Spatial source : selection) {
            if (!unique.add(source) || source.getParent() != parent || WorldEditorSupport.isManagedContainer(source)) {
                throw rejected();
            }
        }
        // A clustered group can have thousands of siblings. Keep authored order without
        // doing a linear getChildIndex search for every sort comparison.
        sources = parent.getChildren().stream().filter(unique::contains).toList();
        if (sources.size() != selection.size()) {
            throw rejected();
        }
        List<Geometry> first = new ArrayList<>();
        for (Spatial source : sources) {
            List<Geometry> part = new ArrayList<>();
            validate(source, part, mode);
            if (first.isEmpty()) {
                first.addAll(part);
            }
            for (int i = 0; i < part.size(); i++) {
                Geometry geometry = part.get(i);
                representatives.put(geometry, matched ? first.get(i) : geometry);
                originalMeshes.put(geometry, geometry.getMesh());
            }
            geometries.addAll(part);
        }
        if (geometries.isEmpty()) {
            throw rejected();
        }
        for (Geometry geometry : geometries) {
            originals.put(geometry, geometry.getMaterial());
        }
        if (mode == Mode.MERGE) {
            result = withCollisions(merge(geometries));
        } else {
            for (Geometry geometry : geometries) {
                Material material = representatives.get(geometry).getMaterial();
                if (material.getMaterialDef().getMaterialParam("UseInstancing") == null) {
                    throw rejected();
                }
                instanceMaterials.computeIfAbsent(material, key -> {
                    Material copy = key.clone();
                    // Geometry.read prefers an external J3M over embedded params.
                    // Keep the instanced variant local without editing that asset.
                    copy.setKey(null);
                    copy.setBoolean("UseInstancing", true);
                    return copy;
                });
            }
            result = mode == Mode.CLUSTERED ? new ClusteredInstancedNode(WorldEditorMessages.text("clusteredInstances"))
                    : new InstancedNode(WorldEditorMessages.text("instances"));
            result.setShadowMode(geometries.get(0).getShadowMode());
        }
    }

    static InstanceSceneEdit prepareMatched(List<Spatial> selection, Mode mode) {
        return new InstanceSceneEdit(selection, mode, () -> { }, true);
    }

    List<Spatial> sources() {
        return sources;
    }

    /** Preflights detached result preparation; call only with scene-thread ownership. */
    public static InstanceSceneEdit prepare(List<Spatial> selection, Mode mode, Runnable changed) {
        return new InstanceSceneEdit(selection, java.util.Objects.requireNonNull(mode), java.util.Objects.requireNonNull(changed), false);
    }

    public Spatial getResult() {
        return result;
    }

    static void validate(Spatial spatial, List<Geometry> geometries, Mode mode) {
        // A baked mesh cannot follow independently moving bodies.
        for (int i = 0; i < spatial.getNumControls(); i++) {
            var control = spatial.getControl(i);
            if (control instanceof RigidBodyControl body) {
                if (mode == Mode.MERGE && (body.getMass() != 0f || body.isKinematic())) {
                    throw new IllegalArgumentException(WorldEditorMessages.text("batchMovingBody"));
                }
            } else if (mode == Mode.MERGE || !(spatial instanceof Geometry && control instanceof LodControl)) {
                throw rejected();
            }
        }
        if (spatial.getLocalLightList().size() != 0
                || !spatial.getLocalMatParamOverrides().isEmpty() || spatial instanceof GeometryGroupNode
                || spatial.getCullHint() == Spatial.CullHint.Always || spatial.getBatchHint() == Spatial.BatchHint.Never
                || mode == Mode.MERGE && !spatial.getUserDataKeys().isEmpty()) {
            throw rejected();
        }
        if (spatial.getClass() == Geometry.class) {
            Geometry geometry = (Geometry) spatial;
            Mesh mesh = geometry.getMesh();
            if (geometry.isGrouped() || geometry.getMaterial() == null || mesh == null || mesh.isAnimated()
                    || mesh.getMorphTargets().length > 0 || mesh.getMode() != Mesh.Mode.Triangles
                    || geometry.getMaterial().isTransparent() || geometry.getQueueBucket() != com.jme3.renderer.queue.RenderQueue.Bucket.Opaque
                    || geometry.getMaterial().getAdditionalRenderState().getBlendMode() != com.jme3.material.RenderState.BlendMode.Off
                    || mesh.getNumLodLevels() > 0 && mode == Mode.MERGE) {
                throw rejected();
            }
            for (VertexBuffer buffer : mesh.getBufferList()) {
                if (buffer.isInstanced() || buffer.getData() == null
                        || buffer.getData() instanceof java.nio.DoubleBuffer) {
                    throw rejected();
                }
            }
            if (mode != Mode.MERGE && geometry.getMaterial().getMaterialDef().getMaterialParam("UseInstancing") == null) {
                throw rejected();
            }
            geometries.add(geometry);
        } else if (spatial.getClass() == Node.class) {
            for (Spatial child : ((Node) spatial).getChildren()) {
                validate(child, geometries, mode);
            }
        } else {
            throw rejected();
        }
    }

    private record StaticBody(Spatial source, Node target, RigidBodyControl body) {
        void transfer(boolean merging) {
            Spatial from = merging ? source : target;
            Spatial to = merging ? target : source;
            if (from.removeControl(body)) {
                to.addControl(body);
            }
        }
    }

    // Preserve only transform branches needed by the original physics shapes.
    // No hidden duplicate render meshes, and no control changes during preflight.
    private Spatial withCollisions(Geometry merged) {
        Node group = new Node(WorldEditorMessages.text("batchWithCollisions"));
        for (Spatial source : sources) {
            collectCollisions(source, group);
        }
        if (staticBodies.isEmpty()) {
            return merged;
        }
        group.attachChildAt(merged, 0);
        return group;
    }

    private void collectCollisions(Spatial source, Node destination) {
        int before = staticBodies.size();
        Node target = new Node(source.getName());
        target.setLocalTransform(source.getLocalTransform());
        for (int i = 0; i < source.getNumControls(); i++) {
            if (source.getControl(i) instanceof RigidBodyControl body) {
                staticBodies.add(new StaticBody(source, target, body));
            }
        }
        if (source instanceof Node branch) {
            for (Spatial child : branch.getChildren()) {
                collectCollisions(child, target);
            }
        }
        if (staticBodies.size() > before) {
            destination.attachChild(target);
        }
    }

    private Geometry merge(List<Geometry> geometries) {
        Geometry first = geometries.get(0);
        long vertices = 0;
        for (Geometry geometry : geometries) {
            vertices += geometry.getVertexCount();
            if (vertices > 250_000 || !geometry.getMaterial().contentEquals(first.getMaterial())
                    || geometry.getShadowMode() != first.getShadowMode() || geometry.getLodLevel() != first.getLodLevel()) {
                throw rejected();
            }
        }
        Matrix4f inverseParent = parent.getWorldTransform().toTransformMatrix().invert();
        List<Geometry> temporary = new ArrayList<>();
        for (Geometry geometry : geometries) {
            Matrix4f relative = inverseParent.mult(geometry.getWorldTransform().toTransformMatrix());
            if (!Float.isFinite(relative.determinant()) || relative.determinant() <= .000001f) {
                throw rejected();
            }
            Mesh copy = geometry.getMesh().deepClone();
            transform(copy, relative);
            Geometry detached = new Geometry(geometry.getName(), copy);
            detached.updateGeometricState();
            temporary.add(detached);
        }
        Mesh merged = new Mesh();
        GeometryBatchFactory.mergeGeometries(temporary, merged);
        merged.updateBound();
        Geometry geometry = new Geometry(WorldEditorMessages.text("mergedGeometry"), merged);
        geometry.setMaterial(first.getMaterial());
        geometry.setShadowMode(first.getShadowMode());
        geometry.setQueueBucket(first.getQueueBucket());
        return geometry;
    }

    private static void transform(Mesh mesh, Matrix4f matrix) {
        Matrix3f normalMatrix = matrix.toRotationMatrix().invertLocal().transposeLocal();
        for (VertexBuffer.Type type : new VertexBuffer.Type[]{VertexBuffer.Type.Position, VertexBuffer.Type.Normal,
            VertexBuffer.Type.Tangent, VertexBuffer.Type.Binormal}) {
            VertexBuffer buffer = mesh.getBuffer(type);
            if (buffer == null) {
                continue;
            }
            if (!(buffer.getData() instanceof FloatBuffer data) || buffer.getNumComponents() < 3) {
                throw rejected();
            }
            int components = buffer.getNumComponents();
            Vector3f vector = new Vector3f();
            for (int vertex = 0; vertex < buffer.getNumElements(); vertex++) {
                int offset = vertex * components;
                vector.set(data.get(offset), data.get(offset + 1), data.get(offset + 2));
                if (type == VertexBuffer.Type.Position) {
                    matrix.mult(vector, vector);
                } else if (type == VertexBuffer.Type.Normal) {
                    normalMatrix.mult(vector, vector).normalizeLocal();
                } else {
                    matrix.multNormal(vector, vector).normalizeLocal();
                }
                data.put(offset, vector.x);
                data.put(offset + 1, vector.y);
                data.put(offset + 2, vector.z);
            }
            buffer.setUpdateNeeded();
        }
        mesh.updateBound();
    }

    @Override
    public void sceneRedo() {
        if (applied || result.getParent() != null) {
            throw rejected();
        }
        // Previous groups can already have reduced this same sibling list.
        indices.clear();
        for (int i = 0; i < parent.getQuantity() && indices.size() < sources.size(); i++) {
            if (parent.getChild(i) == sources.get(indices.size())) {
                indices.add(i);
            }
        }
        if (indices.size() != sources.size()) {
            throw rejected();
        }
        try {
            for (int i = indices.size() - 1; i >= 0; i--) {
                parent.detachChildAt(indices.get(i));
            }
            if (result instanceof InstancedNode instances) {
                for (Spatial source : sources) {
                    instances.attachChild(source);
                }
                representatives.forEach((geometry, representative) -> {
                    Mesh mesh = originalMeshes.get(representative);
                    if (geometry.getMesh() != mesh) {
                        geometry.setMesh(mesh);
                    }
                    geometry.setMaterial(instanceMaterials.get(originals.get(representative)));
                });
                instances.instance();
            }
            parent.attachChildAt(result, Math.min(indices.get(0), parent.getQuantity()));
            com.jme3.gde.core.scene.SceneGraphUpdates.update(parent);
            for (StaticBody binding : staticBodies) {
                binding.transfer(true);
            }
            applied = true;
        } catch (RuntimeException failure) {
            restore();
            throw failure;
        }
        changed.run();
    }

    @Override
    public void sceneUndo() {
        if (!applied || result.getParent() != parent) {
            throw rejected();
        }
        restore();
        applied = false;
        changed.run();
    }

    private void restore() {
        result.removeFromParent();
        for (Spatial source : sources) {
            source.removeFromParent();
        }
        originals.forEach(Geometry::setMaterial);
        originalMeshes.forEach((geometry, mesh) -> {
            if (geometry.getMesh() != mesh) {
                geometry.setMesh(mesh);
            }
        });
        for (int i = 0; i < sources.size(); i++) {
            parent.attachChildAt(sources.get(i), Math.min(indices.get(i), parent.getQuantity()));
        }
        com.jme3.gde.core.scene.SceneGraphUpdates.update(parent);
        for (StaticBody binding : staticBodies) {
            binding.transfer(false);
        }
    }

    @Override
    public String getPresentationName() {
        return WorldEditorMessages.text(mode == Mode.MERGE ? "mergeGeometry" : mode == Mode.CLUSTERED ? "clusteredInstances" : "instances");
    }

    static IllegalArgumentException rejected() {
        return new IllegalArgumentException(WorldEditorMessages.text("instanceSelectionInvalid"));
    }
}
