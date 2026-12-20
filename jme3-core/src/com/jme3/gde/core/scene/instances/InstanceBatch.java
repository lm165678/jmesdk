package com.jme3.gde.core.scene.instances;

import com.jme3.gde.core.assets.ModelConversionAnalysis;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.material.Material;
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

/**
 * Scene-thread batch planner. Compare the complete vertex streams, LOD indices
 * and material state before sharing references. Never reparent across owners.
 * 第一步：选择同级静态物体，可同时包含多组模型。
 * 第二步：右键 Batch 合并网格或 Instance 保留源物体，单件保留在原位。
 * 第三步：Ctrl+Z 一次还原所有组、网格和原始材质引用。
 */
public final class InstanceBatch extends AbstractUndoableSceneEdit {
    private final List<InstanceSceneEdit> edits = new ArrayList<>();
    private final java.util.function.Consumer<List<Spatial>> changed;

    private InstanceBatch(java.util.function.Consumer<List<Spatial>> changed) {
        this.changed = changed;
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

        Planner(InstanceOptions options) {
            this.options = options;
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
                if (!draws.isEmpty() && draws.stream().allMatch(draw -> draw.shadow() == draws.get(0).shadow())) {
                    grouped.computeIfAbsent(draws, key -> new ArrayList<>()).add(source);
                }
            }
            for (List<Spatial> group : grouped.values()) {
                if (group.size() > 1 && (only == null || group.contains(only))) {
                    InstanceSceneEdit edit = InstanceSceneEdit.prepareMatched(group, options.mode());
                    if (edit.getResult() instanceof com.jme3.scene.instancing.ClusteredInstancedNode hism) {
                        options.configure(hism);
                    }
                    batch.edits.add(edit);
                }
            }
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
    public static InstanceBatch prepare(List<Spatial> selection, InstanceOptions options, java.util.function.Consumer<List<Spatial>> changed) {
        InstanceBatch batch = new InstanceBatch(changed);
        Planner planner = new Planner(options);
        if (selection.size() == 1 && !planner.merge) {
            Spatial target = selection.get(0);
            for (Spatial cursor = target; cursor != null; cursor = cursor.getParent()) {
                if (cursor instanceof com.jme3.scene.AssetLinkNode
                        || cursor instanceof com.jme3.scene.GeometryGroupNode
                        || WorldEditorSupport.isManagedContainer(cursor)) {
                    throw InstanceSceneEdit.rejected();
                }
            }
            if (target instanceof Node node) {
                planner.descend(node, batch);
            } else if (target instanceof Geometry geometry && target.getParent() != null) {
                planner.group(target.getParent().getChildren(), batch, true, geometry);
            }
            if (batch.edits.isEmpty()) {
                throw new IllegalArgumentException(WorldEditorMessages.text("instanceNoMatches"));
            }
            return batch;
        }
        var parents = new LinkedHashMap<Node, List<Spatial>>();
        for (Spatial spatial : selection) {
            if (spatial.getParent() == null || InstanceItems.item(spatial) != null) {
                throw InstanceSceneEdit.rejected();
            }
            for (Node ancestor = spatial.getParent(); ancestor != null; ancestor = ancestor.getParent()) {
                if (selection.contains(ancestor) || ancestor instanceof com.jme3.scene.AssetLinkNode) {
                    throw InstanceSceneEdit.rejected();
                }
            }
            parents.computeIfAbsent(spatial.getParent(), key -> new ArrayList<>()).add(spatial);
        }
        for (List<Spatial> siblings : parents.values()) {
            planner.group(siblings, batch, false, null);
        }
        if (batch.edits.isEmpty()) {
            if (!planner.merge) {
                throw new IllegalArgumentException(WorldEditorMessages.text("instanceNoMatches"));
            }
            throw InstanceSceneEdit.rejected();
        }
        return batch;
    }

    /** Import owns a detached copy. Leave animation targets and unmatched branches intact. */
    public static int convert(Spatial root, InstanceOptions options) {
        if (options == null || !(root instanceof Node node) || ModelConversionAnalysis.inspect(root).dynamic()) {
            return 0;
        }
        InstanceBatch batch = new InstanceBatch(selection -> { });
        new Planner(options).descend(node, batch);
        batch.sceneRedo();
        return batch.edits.size();
    }

    public List<Spatial> results() {
        return edits.stream().map(InstanceSceneEdit::getResult).toList();
    }

    @Override
    public void sceneRedo() {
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
