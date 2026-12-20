package com.jme3.gde.core.scene.instances;

import com.jme3.gde.core.assets.ModelConversionAnalysis;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.material.Material;
import com.jme3.math.Transform;
import com.jme3.renderer.queue.RenderQueue.ShadowMode;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.VertexBuffer;
import java.nio.Buffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import static com.jme3.gde.core.scene.instances.InstanceSceneEdit.problem;

/**
 * Scene-thread batch planner. Compare the complete vertex streams, LOD indices
 * and material state before sharing references. Never reparent across owners.
 * 第一步：选择同级静态物体，可同时包含多组模型。
 * 第二步：右键 Batch 合并网格或 Instance 保留源物体，单件保留在原位。
 * 第三步：Ctrl+Z 一次还原所有组、网格和原始材质引用。
 */
public final class InstanceBatch extends AbstractUndoableSceneEdit {
    private final List<InstanceSceneEdit> edits = new ArrayList<>();
    private final Consumer<List<Spatial>> changed;
    private final Runnable beforeChange;
    private final InstanceOptions options;

    private InstanceBatch(InstanceOptions options, Consumer<List<Spatial>> changed, Runnable beforeChange) {
        this.options = options;
        this.changed = changed;
        this.beforeChange = beforeChange;
    }

    private record Stream(VertexBuffer.Type type, VertexBuffer.Format format, int components,
            int stride, int offset, boolean normalized, Buffer data) {
        static Stream of(VertexBuffer buffer, boolean merge) {
            Buffer data = merge ? null : buffer.getDataReadOnly().rewind();
            return new Stream(buffer.getBufferType(), buffer.getFormat(), buffer.getNumComponents(),
                    buffer.getStride(), buffer.getOffset(), buffer.isNormalized(), data);
        }
    }

    private record Shape(List<Stream> streams, int hash) {
        @Override
        public int hashCode() {
            return hash;
        }

        static Shape of(Mesh mesh, boolean merge) {
            List<Stream> streams = new ArrayList<>();
            for (VertexBuffer buffer : mesh.getBufferList()) {
                if (!merge || buffer.getBufferType() != VertexBuffer.Type.Index) {
                    streams.add(Stream.of(buffer, merge));
                }
            }
            streams.sort(java.util.Comparator.comparing(Stream::type));
            for (int i = 0; i < mesh.getNumLodLevels(); i++) {
                streams.add(Stream.of(mesh.getLodLevel(i), false));
            }
            return new Shape(streams, streams.hashCode());
        }
    }

    private record Surface(Material material) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Surface surface && material.contentEquals(surface.material);
        }

        @Override
        public int hashCode() {
            // contentEquals also equates an implicit default technique with an active default.
            return material.getMaterialDef().hashCode();
        }
    }

    private record Draw(Shape shape, Surface surface, int lod, ShadowMode shadow) {
    }

    private static final class Planner {
        private final Map<Mesh, Shape> shapes = new IdentityHashMap<>();
        private final InstanceOptions options;
        private final boolean merge;
        private final Function<Spatial, Transform> authoredLocal;
        private IllegalArgumentException firstUnsupported;
        private IllegalArgumentException mismatch;

        Planner(InstanceOptions options, Function<Spatial, Transform> authoredLocal) {
            this.options = options;
            this.authoredLocal = authoredLocal;
            merge = options.mode() == InstanceSceneEdit.Mode.MERGE;
        }

        void group(List<Spatial> siblings, InstanceBatch batch, boolean skipUnsupported, Geometry only) {
            var grouped = new LinkedHashMap<List<Draw>, List<Spatial>>();
            for (Spatial source : siblings) {
                if (only != null && !(source instanceof Geometry)) {
                    continue;
                }
                List<Geometry> geometries = new ArrayList<>();
                try {
                    InstanceSceneEdit.validate(source, geometries, options.mode());
                } catch (IllegalArgumentException unsupported) {
                    if (firstUnsupported == null) {
                        firstUnsupported = unsupported;
                    }
                    if (!skipUnsupported || source == only) {
                        throw unsupported;
                    }
                    continue;
                }
                List<Draw> draws = new ArrayList<>();
                for (Geometry geometry : geometries) {
                    Shape shape = shapes.computeIfAbsent(geometry.getMesh(), key -> Shape.of(key, merge));
                    draws.add(new Draw(shape, new Surface(geometry.getMaterial()),
                            geometry.getLodLevel(), geometry.getShadowMode()));
                }
                if (draws.isEmpty() || draws.stream().anyMatch(draw -> draw.shadow() != draws.get(0).shadow())) {
                    if (firstUnsupported == null || source == only) {
                        firstUnsupported = problem(source, draws.isEmpty() ? "batchEmpty" : "batchMixedShadows");
                    }
                    if (source == only) {
                        throw firstUnsupported;
                    }
                    continue;
                }
                grouped.computeIfAbsent(draws, key -> new ArrayList<>()).add(source);
            }
            for (List<Spatial> group : grouped.values()) {
                if (group.size() > 1 && (only == null || group.contains(only))) {
                    batch.edits.add(InstanceSceneEdit.prepareMatched(group, options.mode(), authoredLocal));
                }
            }
            if (mismatch == null && grouped.size() > 1 && batch.edits.isEmpty()) {
                var entries = grouped.entrySet().iterator();
                var first = entries.next();
                var second = entries.next();
                if (only != null && !first.getValue().contains(only)) {
                    for (var entry : grouped.entrySet()) {
                        if (entry.getValue().contains(only)) {
                            second = entry;
                            break;
                        }
                    }
                }
                mismatch = problem(first.getValue().get(0), difference(first.getKey(), second.getKey()),
                        second.getValue().get(0).getName());
            }
        }

        private String difference(List<Draw> a, List<Draw> b) {
            if (a.size() != b.size()) {
                return "batchParts";
            }
            for (int i = 0; i < a.size(); i++) {
                Draw left = a.get(i);
                Draw right = b.get(i);
                if (!left.surface().equals(right.surface())) {
                    return "batchMaterial";
                }
                if (left.shadow() != right.shadow()) {
                    return "batchShadow";
                }
                if (left.lod() != right.lod()) {
                    return "batchLod";
                }
                if (!left.shape().equals(right.shape())) {
                    return merge ? "batchLayout" : "batchMesh";
                }
            }
            throw new IllegalStateException("Distinct groups have identical draw keys");
        }

        IllegalArgumentException noMatch(Spatial source) {
            if (mismatch != null) {
                return mismatch;
            }
            return firstUnsupported != null ? firstUnsupported : problem(source, "batchSiblings");
        }

        void descend(Node parent, InstanceBatch batch) {
            if (parent.getClass() != Node.class || WorldEditorSupport.isManagedContainer(parent)) {
                return;
            }
            List<Spatial> children = new ArrayList<>(parent.getChildren());
            int start = batch.edits.size();
            if (children.size() > 1) {
                group(children, batch, true, null);
            }
            var matched = new java.util.HashSet<Spatial>();
            for (int i = start; i < batch.edits.size(); i++) {
                matched.addAll(batch.edits.get(i).sources());
            }
            for (Spatial child : children) {
                if (child instanceof Node node && !matched.contains(child) && child.getNumControls() == 0) {
                    descend(node, batch);
                }
            }
        }
    }

    /**
     * Preflight on the scene thread. A single Instance target scopes an automatic
     * search. A multi-selection restricts the operation to those exact sources.
     * 第一步：在场景根或普通节点右键 Tools / Instance，按父节点递归分组。
     * 单选几何体只找同级同类。第二步：选择模式，所有组共用同一套聚类参数。
     * 第三步：确认后保留实例子树。Ctrl+Z 一次撤销本次全部分组。
     */
    public static InstanceBatch prepare(List<Spatial> selection, InstanceOptions options, Consumer<List<Spatial>> changed) {
        InstanceBatch batch = prepare(selection, options, changed, null, () -> { });
        batch.buildResults();
        return batch;
    }

    /**
     * Editor preview integration. Only the planner reads the optional local pose
     * lookup. The undo history retains the reset callback, never the pose snapshot.
     * Use SceneApplication.prepareSceneBatch for a live editor scene.
     */
    public static InstanceBatch prepare(List<Spatial> selection, InstanceOptions options,
            Consumer<List<Spatial>> changed, Function<Spatial, Transform> authoredLocal, Runnable beforeChange) {
        if (selection.isEmpty()) {
            throw new InstanceSceneEdit.BatchProblem(WorldEditorMessages.text("batchCount"));
        }
        InstanceBatch batch = new InstanceBatch(options, changed, beforeChange);
        Planner planner = new Planner(options, authoredLocal);
        if (selection.size() == 1 && !planner.merge) {
            Spatial target = selection.get(0);
            for (Spatial cursor = target; cursor != null; cursor = cursor.getParent()) {
                if (cursor instanceof com.jme3.scene.GeometryGroupNode) {
                    throw problem(target, "batchGrouped");
                }
                if (cursor instanceof com.jme3.scene.AssetLinkNode || WorldEditorSupport.isManagedContainer(cursor)) {
                    throw problem(target, "batchLinked");
                }
            }
            if (target instanceof Node node) {
                planner.descend(node, batch);
            } else if (target instanceof Geometry geometry && target.getParent() != null) {
                planner.group(target.getParent().getChildren(), batch, true, geometry);
            }
            if (batch.edits.isEmpty()) {
                throw planner.noMatch(target);
            }
            return batch;
        }
        var parents = new LinkedHashMap<Node, List<Spatial>>();
        for (Spatial spatial : selection) {
            if (spatial.getParent() == null) {
                throw problem(spatial, "batchSiblings");
            }
            if (InstanceItems.item(spatial) != null) {
                throw problem(spatial, "batchGrouped");
            }
            for (Node ancestor = spatial.getParent(); ancestor != null; ancestor = ancestor.getParent()) {
                if (selection.contains(ancestor)) {
                    throw problem(spatial, "batchNested", ancestor.getName());
                }
                if (ancestor instanceof com.jme3.scene.AssetLinkNode) {
                    throw problem(spatial, "batchLinked");
                }
            }
            parents.computeIfAbsent(spatial.getParent(), key -> new ArrayList<>()).add(spatial);
        }
        for (List<Spatial> siblings : parents.values()) {
            planner.group(siblings, batch, false, null);
        }
        if (batch.edits.isEmpty()) {
            throw planner.noMatch(selection.get(0));
        }
        return batch;
    }

    /** Import owns a detached copy. Leave animation targets and unmatched branches intact. */
    public static int convert(Spatial root, InstanceOptions options) {
        if (options == null || !(root instanceof Node node) || ModelConversionAnalysis.inspect(root).dynamic()) {
            return 0;
        }
        InstanceBatch batch = new InstanceBatch(options, selection -> { }, () -> { });
        new Planner(options, null).descend(node, batch);
        batch.sceneRedo();
        return batch.edits.size();
    }

    private void buildResults() {
        for (InstanceSceneEdit edit : edits) {
            if (edit.getResult() == null) {
                edit.buildResult();
                if (edit.getResult() instanceof com.jme3.scene.instancing.ClusteredInstancedNode clustered) {
                    options.configure(clustered);
                }
            }
        }
    }

    /** Live editor batches have results after the first sceneRedo. */
    public List<Spatial> results() {
        if (!edits.isEmpty() && edits.get(0).getResult() == null) {
            return List.of();
        }
        return edits.stream().map(InstanceSceneEdit::getResult).toList();
    }

    @Override
    public void sceneRedo() {
        beforeChange.run();
        buildResults();
        int installed = 0;
        try {
            for (InstanceSceneEdit edit : edits) {
                edit.sceneRedo();
                installed++;
            }
        } catch (RuntimeException error) {
            while (installed > 0) {
                edits.get(--installed).sceneUndo();
            }
            throw error;
        }
        changed.accept(results());
    }

    @Override
    public void sceneUndo() {
        beforeChange.run();
        for (int i = edits.size() - 1; i >= 0; i--) {
            edits.get(i).sceneUndo();
        }
        changed.accept(edits.stream().flatMap(edit -> edit.sources().stream()).toList());
    }

    @Override
    public String getPresentationName() {
        return edits.get(0).getPresentationName();
    }
}
