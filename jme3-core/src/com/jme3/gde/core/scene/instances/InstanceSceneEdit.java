package com.jme3.gde.core.scene.instances;

import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.material.Material;
import com.jme3.math.Matrix3f;
import com.jme3.math.Matrix4f;
import com.jme3.math.Transform;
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
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import jme3tools.optimize.GeometryBatchFactory;

/**
 * Scene-thread transaction retaining exact authored objects for undo.
 * 第一步：从场景树选择同级对象，带独立刚体时使用 Instance 保留各自的碰撞与运动。
 * 第二步：prepare 完成兼容性预检而不移动源对象；
 * 第三步：sceneRedo 安装并登记到 SDK 撤销管理器；sceneUndo 恢复原对象与顺序。
 * 选中实例组后，平移、旋转和缩放作用于父节点。缩放按比例改变实例的世界缩放和相对支点的距离，
 * 保留每个实例的局部变换。单独调整实例时请选择子对象。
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
    private final List<Geometry> geometries = new ArrayList<>();
    private Spatial result;
    private final Mode mode;
    private final Runnable changed;
    private boolean applied;

    private InstanceSceneEdit(List<Spatial> selection, Mode mode, Runnable changed, boolean matched,
            Function<Spatial, Transform> authoredLocal) {
        this.mode = mode;
        this.changed = changed;
        if (selection == null || selection.size() < 2 || selection.size() > 100_000) {
            throw new BatchProblem(WorldEditorMessages.text("batchCount"));
        }
        parent = selection.get(0).getParent();
        if (parent == null) {
            throw problem(selection.get(0), "batchSiblings");
        }
        if (parent instanceof GeometryGroupNode) {
            throw problem(selection.get(0), "batchGrouped");
        }
        var unique = java.util.Collections.newSetFromMap(new IdentityHashMap<Spatial, Boolean>());
        for (Spatial source : selection) {
            if (WorldEditorSupport.isManagedContainer(source)) {
                throw problem(source, "batchLinked");
            }
            if (!unique.add(source) || source.getParent() != parent) {
                throw problem(source, "batchSiblings");
            }
        }
        // A clustered group can have thousands of siblings. Keep authored order without
        // doing a linear getChildIndex search for every sort comparison.
        sources = parent.getChildren().stream().filter(unique::contains).toList();
        if (sources.size() != selection.size()) {
            throw problem(selection.get(0), "batchDetached");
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
            throw problem(selection.get(0), "batchEmpty");
        }
        for (Geometry geometry : geometries) {
            originals.put(geometry, geometry.getMaterial());
        }
        if (mode == Mode.MERGE) {
            validateMerge(authoredLocal);
        }
    }

    // All groups must pass validation before the editor resets physics and
    // starts copying vertices, cloning materials or creating instance nodes.
    void buildResult() {
        if (result != null) {
            return;
        }
        if (mode == Mode.MERGE) {
            result = withCollisions(merge());
        } else {
            for (Geometry geometry : geometries) {
                Material material = representatives.get(geometry).getMaterial();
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
        geometries.clear();
    }

    static InstanceSceneEdit prepareMatched(List<Spatial> selection, Mode mode,
            Function<Spatial, Transform> authoredLocal) {
        return new InstanceSceneEdit(selection, mode, () -> { }, true, authoredLocal);
    }

    List<Spatial> sources() {
        return sources;
    }

    /** Preflights detached result preparation; call only with scene-thread ownership. */
    public static InstanceSceneEdit prepare(List<Spatial> selection, Mode mode, Runnable changed) {
        var edit = new InstanceSceneEdit(selection, java.util.Objects.requireNonNull(mode),
                java.util.Objects.requireNonNull(changed), false, null);
        edit.buildResult();
        return edit;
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
                    throw problem(spatial, body.isKinematic() ? "batchKinematic" : "batchMovingBody");
                }
            } else if (mode == Mode.MERGE || !(spatial instanceof Geometry && control instanceof LodControl)) {
                throw problem(spatial, "batchControl", control.getClass().getSimpleName());
            }
        }
        if (spatial.getLocalLightList().size() != 0 || !spatial.getLocalMatParamOverrides().isEmpty()) {
            throw problem(spatial, "batchOverride");
        }
        if (spatial instanceof GeometryGroupNode) {
            throw problem(spatial, "batchGrouped");
        }
        if (spatial.getCullHint() == Spatial.CullHint.Always || spatial.getBatchHint() == Spatial.BatchHint.Never) {
            throw problem(spatial, "batchHidden");
        }
        if (mode == Mode.MERGE && !spatial.getUserDataKeys().isEmpty()) {
            throw problem(spatial, "batchMetadata");
        }
        if (spatial.getClass() == Geometry.class) {
            Geometry geometry = (Geometry) spatial;
            Mesh mesh = geometry.getMesh();
            if (geometry.isGrouped()) {
                throw problem(geometry, "batchGrouped");
            }
            if (geometry.getMaterial() == null || mesh == null) {
                throw problem(geometry, "batchMissing");
            }
            if (mesh.isAnimated() || mesh.getMorphTargets().length > 0) {
                throw problem(geometry, "batchAnimated");
            }
            if (mesh.getMode() != Mesh.Mode.Triangles) {
                throw problem(geometry, "batchTriangles");
            }
            if (geometry.getMaterial().isTransparent() || geometry.getQueueBucket() != com.jme3.renderer.queue.RenderQueue.Bucket.Opaque
                    || geometry.getMaterial().getAdditionalRenderState().getBlendMode() != com.jme3.material.RenderState.BlendMode.Off) {
                throw problem(geometry, "batchOpaque");
            }
            if (mesh.getNumLodLevels() > 0 && mode == Mode.MERGE) {
                throw problem(geometry, "batchHasLod");
            }
            for (VertexBuffer buffer : mesh.getBufferList()) {
                boolean transform = switch (buffer.getBufferType()) {
                    case Position, Normal, Tangent, Binormal -> mode == Mode.MERGE;
                    default -> false;
                };
                if (buffer.isInstanced() || buffer.getData() == null || buffer.getData() instanceof java.nio.DoubleBuffer
                        || transform && (!(buffer.getData() instanceof FloatBuffer) || buffer.getNumComponents() < 3)) {
                    throw problem(geometry, "batchBuffer", buffer.getBufferType());
                }
            }
            if (mode != Mode.MERGE && geometry.getMaterial().getMaterialDef().getMaterialParam("UseInstancing") == null) {
                throw problem(geometry, "batchShader");
            }
            geometries.add(geometry);
        } else if (spatial.getClass() == Node.class) {
            for (Spatial child : ((Node) spatial).getChildren()) {
                validate(child, geometries, mode);
            }
        } else {
            throw problem(spatial, "batchType", spatial.getClass().getSimpleName());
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

    // Match Spatial.updateWorldTransforms without touching the live scene or
    // queuing collision synchronization when a later group fails validation.
    private static Transform worldPose(Spatial spatial, Function<Spatial, Transform> authoredLocal) {
        if (authoredLocal == null) {
            return spatial.getWorldTransform();
        }
        Transform local = authoredLocal.apply(spatial).clone();
        Node parent = spatial.getParent();
        return parent == null ? local : local.combineWithParent(worldPose(parent, authoredLocal));
    }

    private void validateMerge(Function<Spatial, Transform> authoredLocal) {
        Geometry first = geometries.get(0);
        long vertices = 0;
        for (Geometry geometry : geometries) {
            vertices += geometry.getVertexCount();
            if (vertices > 250_000) {
                throw problem(geometry, "batchVertices", vertices);
            }
            if (!geometry.getMaterial().contentEquals(first.getMaterial())) {
                throw problem(geometry, "batchMaterial", first.getName());
            }
            if (geometry.getShadowMode() != first.getShadowMode()) {
                throw problem(geometry, "batchShadow", first.getName());
            }
            if (geometry.getLodLevel() != first.getLodLevel()) {
                throw problem(geometry, "batchLod", first.getName());
            }
        }
        Matrix4f inverseParent = worldPose(parent, authoredLocal).toTransformMatrix().invert();
        for (Geometry geometry : geometries) {
            Matrix4f relative = inverseParent.mult(worldPose(geometry, authoredLocal).toTransformMatrix());
            float determinant = relative.determinant();
            if (!Float.isFinite(determinant) || determinant <= .000001f) {
                throw problem(geometry, "batchScale");
            }
        }
    }

    private Geometry merge() {
        Geometry first = geometries.get(0);
        Matrix4f inverseParent = parent.getWorldTransform().toTransformMatrix().invert();
        List<Geometry> temporary = new ArrayList<>();
        for (Geometry geometry : geometries) {
            Matrix4f relative = inverseParent.mult(geometry.getWorldTransform().toTransformMatrix());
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

    static final class BatchProblem extends IllegalArgumentException {
        BatchProblem(String message) {
            super(message);
        }
    }

    static BatchProblem problem(Spatial spatial, String key) {
        return problem(spatial, key, "");
    }

    static BatchProblem problem(Spatial spatial, String key, Object detail) {
        String name = spatial.getName() == null ? spatial.getClass().getSimpleName() : spatial.getName();
        return new BatchProblem(MessageFormat.format(WorldEditorMessages.text(key), name, detail));
    }

    static IllegalArgumentException rejected() {
        return new IllegalArgumentException(WorldEditorMessages.text("instanceSelectionInvalid"));
    }
}
