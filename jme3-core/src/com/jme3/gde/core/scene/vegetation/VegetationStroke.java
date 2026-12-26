package com.jme3.gde.core.scene.vegetation;

import com.jme3.collision.CollisionResults;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.math.Quaternion;
import com.jme3.math.Ray;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.InstancedGeometry;
import com.jme3.scene.instancing.FastInstancedNode;
import com.jme3.scene.vegetation.VegetationInstancedNode;
import com.jme3.scene.vegetation.VegetationType;
import com.jme3.terrain.geomipmap.TerrainPatch;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * Independent multi-type brush transaction for terrain and ordinary mesh surfaces.
 * 第一步：工作线程 prepare 类型模型；第二步：场景线程创建笔画并多次 dab；
 * 第三步：结束时将整个笔画登记到撤销管理器。每次最多512个候选，单笔最多8192个实例。
 * Standard collections have at most 4096 placements. Fast layers use pages of
 * transforms. All mutation/undo/redo runs on the scene thread. Hit filtering
 * happens before creation; a failed dab rolls back its own changes. No source
 * model/material or lighting implementation is modified.
 */
public final class VegetationStroke extends AbstractUndoableSceneEdit {
    /** A J3V brush or a direct reference to an existing fast layer in this scene. */
    public record BrushType(VegetationType type, String asset, Spatial prototype, FastInstancedNode destination) {
        public BrushType(VegetationType type, String asset, Spatial prototype) {
            this(type, asset, prototype, null);
        }

        /** Worker-side preparation; returned prototypes are read-only after publication. */
        public static BrushType prepare(VegetationType type, String asset, Spatial loadedModel) {
            Spatial prototype = VegetationCollisionSupport.prepare(loadedModel, type.isCollisionEnabled());
            prototype.depthFirstTraversal(spatial -> {
                if (spatial instanceof Geometry geometry && !(geometry instanceof InstancedGeometry)) {
                    if (geometry.getMaterial() == null || geometry.getMaterial().getMaterialDef().getMaterialParam("UseInstancing") == null) {
                        throw new IllegalArgumentException(WorldEditorMessages.text("vegetationStaticModel"));
                    }
                    geometry.getMaterial().setBoolean("UseInstancing", true);
                }
            });
            VegetationInstancedNode validation = new VegetationInstancedNode(type, asset, 0, 0, 128);
            Spatial sample = prototype.clone(false);
            validation.addInstance(sample, "preflight");
            validation.removeInstance("preflight");
            return new BrushType(type, asset, prototype);
        }
    }

    private final Node root;
    private final List<BrushType> types;
    private final float collectionSize;
    private final Runnable changed;
    private final SplittableRandom random;
    private final Map<String, Grid> spacing = new HashMap<>();
    private final Map<Key, List<VegetationInstancedNode>> collections = new HashMap<>();
    private final List<Placement> placements = new ArrayList<>();
    private final Map<VegetationInstancedNode, Node> created = new IdentityHashMap<>();
    private final FastVegetation fast;
    private boolean applied = true;

    public VegetationStroke(Node root, List<BrushType> selected, float collectionSize, long seed, Runnable changed) {
        this(root, selected, collectionSize, seed, changed, 0);
    }

    /**
     * Positive fastCellSize selects transform-only layers. Zero retains the ordinary brush.
     * The size only affects layers created by this stroke. Run on the scene thread.
     * <pre>{@code
     * // 第一步：选择支持实例化的静态单网格类型，关闭逐株碰撞。
     * var grass = BrushType.prepare(type, "Vegetation/Grass.j3v", model);
     * // 第二步：启用快速笔刷，指定 16 单位分块。原有类型仍可用普通笔刷绘制。
     * var stroke = new VegetationStroke(root, List.of(grass), 128, 42, markDirty, 16);
     * stroke.dab(center, 5, 1);
     * // 第三步：将一次拖动登记为一个撤销项。撤销按逆序释放槽位。
     * stroke.sceneUndo();
     * stroke.sceneRedo();
     * }</pre>
     */
    public VegetationStroke(Node root, List<BrushType> selected, float collectionSize, long seed, Runnable changed,
            float fastCellSize) {
        this.root = java.util.Objects.requireNonNull(root);
        this.types = List.copyOf(selected);
        this.collectionSize = collectionSize;
        this.changed = java.util.Objects.requireNonNull(changed);
        random = new SplittableRandom(seed);
        if (types.isEmpty() || !Float.isFinite(collectionSize) || collectionSize < 1 || collectionSize > 100_000) {
            throw new IllegalArgumentException(WorldEditorMessages.text("vegetationSettingsInvalid"));
        }
        for (BrushType type : types) {
            if (spacing.put(type.type().getId(), new Grid(type.type().getMinimumSpacing())) != null) {
                throw new IllegalArgumentException("Duplicated brush type");
            }
        }
        com.jme3.gde.core.scene.SceneGraphUpdates.update(root);
        fast = fastCellSize == 0 ? null : new FastVegetation(root, types, collectionSize, fastCellSize, changed);
        if (fast == null) {
            if (types.stream().anyMatch(type -> type.destination() != null)) {
                throw new IllegalArgumentException(WorldEditorMessages.text("fastLayerOnly"));
            }
            collect(root);
        }
    }

    public int getPlacementCount() {
        return fast == null ? placements.size() : fast.count();
    }

    public boolean isEmpty() {
        return getPlacementCount() == 0;
    }

    public void dab(Vector3f center, float radius, float strength) {
        if (!applied || !Vector3f.isValidVector(center) || !Float.isFinite(radius) || radius <= 0
                || !Float.isFinite(strength) || strength <= 0 || strength > 1) {
            throw new IllegalArgumentException(WorldEditorMessages.text("vegetationSettingsInvalid"));
        }
        if (!WorldEditorSupport.areaReady(root, center.x - radius, center.z - radius, center.x + radius, center.z + radius)) {
            throw new IllegalStateException(WorldEditorMessages.text("vegetationLoadRegions"));
        }
        int attempts = 0;
        Map<BrushType, Integer> counts = new java.util.LinkedHashMap<>();
        for (BrushType brush : types) {
            double amount = Math.PI * radius * radius * brush.type().getDensity() * strength;
            if (!Double.isFinite(amount) || amount > 512) {
                throw new IllegalArgumentException(WorldEditorMessages.text("vegetationStrokeLimit"));
            }
            int count = (int) amount + (random.nextDouble() < amount % 1 ? 1 : 0);
            attempts += count;
            counts.put(brush, count);
        }
        if (attempts > 512 || getPlacementCount() + attempts > 8192) {
            throw new IllegalArgumentException(WorldEditorMessages.text("vegetationStrokeLimit"));
        }
        List<Planned> planned = new ArrayList<>();
        Map<String, Grid> pendingSpacing = new HashMap<>();
        for (var entry : counts.entrySet()) {
            BrushType brush = entry.getKey();
            VegetationType type = brush.type();
            if (fast != null) {
                Grid local = new Grid(type.getMinimumSpacing());
                fast.nearby(brush, center, radius + type.getMinimumSpacing(), local::add);
                spacing.put(type.getId(), local);
            }
            Grid pending = pendingSpacing.computeIfAbsent(type.getId(), key -> new Grid(type.getMinimumSpacing()));
            for (int i = 0; i < entry.getValue(); i++) {
                double angle = random.nextDouble() * Math.PI * 2;
                double distance = Math.sqrt(random.nextDouble()) * radius;
                float x = center.x + (float) (Math.cos(angle) * distance);
                float z = center.z + (float) (Math.sin(angle) * distance);
                Hit hit = surface(root, type, x, center.y, z);
                if (hit == null || spacing.get(type.getId()).occupied(hit.position()) || pending.occupied(hit.position())) {
                    continue;
                }
                float yaw = (float) random.nextDouble(Math.PI * 2);
                float scale = type.getMinimumScale() + random.nextFloat() * (type.getMaximumScale() - type.getMinimumScale());
                planned.add(new Planned(brush, hit, yaw, scale));
                pending.add(hit.position());
            }
        }
        if (fast != null) {
            fast.paint(planned);
            return;
        }
        List<Placement> installed = new ArrayList<>();
        List<VegetationInstancedNode> newCollections = new ArrayList<>();
        try {
            for (Planned plan : planned) {
                VegetationInstancedNode collection = collection(plan, newCollections);
                Node placement = new Node(plan.brush().type().getName());
                placement.attachChild(VegetationCollisionSupport.copyInstance(plan.brush().prototype()));
                placement.setUserData("jme.vegetation.yaw", plan.yaw());
                setPlacementTransform(placement, collection, plan.hit(), plan.brush().type(), plan.yaw(), plan.scale());
                String id = UUID.randomUUID().toString();
                collection.addInstance(placement, id);
                installed.add(new Placement(collection, placement, id));
            }
        } catch (RuntimeException failure) {
            for (Placement placement : installed) {
                placement.collection().removeInstance(placement.id());
            }
            for (VegetationInstancedNode collection : newCollections) {
                collection.removeFromParent();
                created.remove(collection);
                collections.values().forEach(values -> values.remove(collection));
            }
            throw failure;
        }
        placements.addAll(installed);
        for (Planned plan : planned) {
            spacing.get(plan.brush().type().getId()).add(plan.hit().position());
        }
        if (!installed.isEmpty()) {
            com.jme3.gde.core.scene.SceneGraphUpdates.update(root);
            for (Placement placement : installed) {
                VegetationCollisionSupport.synchronize(placement.root());
            }
            changed.run();
        }
    }

    private VegetationInstancedNode collection(Planned plan, List<VegetationInstancedNode> newCollections) {
        Key key = new Key(plan.brush().type().getId(), cell(plan.hit().position().x), cell(plan.hit().position().z));
        List<VegetationInstancedNode> local = collections.computeIfAbsent(key, ignored -> new ArrayList<>());
        for (VegetationInstancedNode collection : local) {
            if (collection.getPlacementCount() < 4096) {
                return collection;
            }
        }
        VegetationInstancedNode collection = new VegetationInstancedNode(plan.brush().type(), plan.brush().asset(), key.x(), key.z(), collectionSize);
        Vector3f origin = new Vector3f(key.x() * collectionSize, 0, key.z() * collectionSize);
        Vector3f parentScale = root.getWorldScale();
        if (parentScale.x <= 0 || parentScale.y <= 0 || parentScale.z <= 0) {
            throw new IllegalArgumentException(WorldEditorMessages.text("vegetationSettingsInvalid"));
        }
        collection.setLocalTranslation(root.worldToLocal(origin, null));
        collection.setLocalScale(1 / parentScale.x, 1 / parentScale.y, 1 / parentScale.z);
        collection.setLocalRotation(root.getWorldRotation().inverse());
        Node owner = WorldEditorSupport.attachObject(root, collection);
        created.put(collection, owner);
        newCollections.add(collection);
        local.add(collection);
        com.jme3.gde.core.scene.SceneGraphUpdates.update(root);
        return collection;
    }

    private long cell(float coordinate) {
        return (long) Math.floor((double) coordinate / collectionSize);
    }

    private void collect(Spatial spatial) {
        if (spatial instanceof VegetationInstancedNode collection) {
            String type = collection.getType().getId();
            Grid grid = spacing.get(type);
            if (grid != null) {
                for (Spatial child : collection.getChildren()) {
                    if (!(child instanceof InstancedGeometry)) {
                        grid.add(child.getWorldTranslation());
                    }
                }
                if (collection.getCellSize() == collectionSize) {
                    collections.computeIfAbsent(new Key(type, collection.getCellX(), collection.getCellZ()), key -> new ArrayList<>()).add(collection);
                }
            }
        } else if (spatial instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                collect(child);
            }
        }
    }

    /** Loaded terrain patches may still have bounds computed before parent transforms were read. */
    static void prepareSurfaces(Spatial root) {
        refreshTerrain(root);
        com.jme3.gde.core.scene.SceneGraphUpdates.update(root);
    }

    private static void refreshTerrain(Spatial spatial) {
        if (spatial instanceof com.jme3.terrain.geomipmap.TerrainQuad terrain) {
            terrain.forceRefresh(true, true, false);
        } else if (spatial instanceof Node node && !(node instanceof FastInstancedNode)
                && !(node instanceof com.jme3.scene.instancing.InstancedNode)) {
            for (Spatial child : node.getChildren()) {
                refreshTerrain(child);
            }
        }
    }

    /** Finds the first eligible downward hit, skipping all vegetation sources. */
    static Hit surface(Node root, VegetationType type, float x, float aroundY, float z) {
        CollisionResults results = new CollisionResults();
        Ray ray = new Ray(new Vector3f(x, aroundY + 10_000, z), new Vector3f(0, -1, 0));
        ray.setLimit(20_000);
        collideSurfaces(root, ray, results);
        Hit nearest = null;
        float nearestDistance = Float.POSITIVE_INFINITY;
        for (var collision : results) {
            Geometry geometry = collision.getGeometry();
            if (geometry == null || insideVegetation(geometry) || geometry.getCullHint() == Spatial.CullHint.Always
                    || geometry instanceof TerrainPatch && !type.isTerrainSurfaces()
                    || !(geometry instanceof TerrainPatch) && !type.isMeshSurfaces()) {
                continue;
            }
            Vector3f normal = collision.getContactNormal();
            Vector3f position = collision.getContactPoint();
            if (!Vector3f.isValidVector(normal) || normal.lengthSquared() < .0001f || !Vector3f.isValidVector(position)) {
                continue;
            }
            normal = normal.normalize();
            float slope = (float) Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, normal.y))));
            if (position.y < type.getMinimumHeight() || position.y > type.getMaximumHeight()
                    || slope < type.getMinimumSlope() || slope > type.getMaximumSlope() || !tagMatches(geometry, type.getSurfaceTag())) {
                continue;
            }
            float distance = Math.abs(position.y - aroundY);
            if (distance < nearestDistance) {
                nearest = new Hit(position.clone(), normal);
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    static boolean insideVegetation(Spatial spatial) {
        for (Spatial owner = spatial; owner != null; owner = owner.getParent()) {
            if (owner instanceof VegetationInstancedNode || owner instanceof FastInstancedNode) {
                return true;
            }
        }
        return false;
    }

    /** Rejects complete vegetation subtrees before collision, rather than testing every instance. */
    static void collideSurfaces(Spatial spatial, Ray ray, CollisionResults results) {
        if (spatial instanceof VegetationInstancedNode || spatial instanceof FastInstancedNode || spatial instanceof InstancedGeometry
                || spatial.getCullHint() == Spatial.CullHint.Always
                || spatial.getWorldBound() != null && !spatial.getWorldBound().intersects(ray)) {
            return;
        }
        if (spatial instanceof com.jme3.terrain.geomipmap.TerrainQuad terrain) {
            // TerrainPatch deliberately returns no ray hits; the outer quad owns heightfield picking.
            terrain.collideWith(ray, results);
            for (Spatial child : terrain.getChildren()) {
                if (!(child instanceof com.jme3.terrain.geomipmap.TerrainQuad) && !(child instanceof TerrainPatch)) {
                    collideSurfaces(child, ray, results);
                }
            }
        } else if (spatial instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                collideSurfaces(child, ray, results);
            }
        } else {
            spatial.collideWith(ray, results);
        }
    }

    private static boolean tagMatches(Spatial spatial, String tag) {
        if (tag.isEmpty()) {
            return true;
        }
        for (Spatial owner = spatial; owner != null; owner = owner.getParent()) {
            if (tag.equals(owner.getUserData(VegetationType.SURFACE_TAG))) {
                return true;
            }
        }
        return false;
    }

    static void setPlacementTransform(Spatial placement, VegetationInstancedNode collection, Hit hit, VegetationType type, float yaw, float scale) {
        placement.setLocalTranslation(collection.worldToLocal(hit.position(), null));
        Quaternion rotation = orientation(hit, type, yaw);
        placement.setLocalRotation(collection.getWorldRotation().inverse().mult(rotation));
        Vector3f parentScale = collection.getWorldScale();
        placement.setLocalScale(scale / parentScale.x, scale / parentScale.y, scale / parentScale.z);
    }

    static Quaternion orientation(Hit hit, VegetationType type, float yaw) {
        Quaternion rotation = new Quaternion().fromAngleAxis(yaw, Vector3f.UNIT_Y);
        if (type.isAlignToNormal() && hit.normal().y < .999999f) {
            Vector3f axis = Vector3f.UNIT_Y.cross(hit.normal()).normalizeLocal();
            rotation = new Quaternion().fromAngleAxis((float) Math.acos(hit.normal().y), axis).mult(rotation);
        }
        return rotation;
    }

    @Override
    public void sceneUndo() {
        if (!applied) {
            throw new IllegalStateException("Vegetation stroke is already undone");
        }
        if (fast != null) {
            fast.undo();
            applied = false;
            return;
        }
        for (Placement placement : placements) {
            if (placement.root().getParent() != placement.collection()) {
                throw new IllegalStateException("Vegetation placement changed ownership");
            }
        }
        for (Placement placement : placements) {
            placement.collection().removeInstance(placement.id());
        }
        for (VegetationInstancedNode collection : created.keySet()) {
            if (collection.getPlacementCount() == 0) {
                collection.removeFromParent();
            }
        }
        applied = false;
        com.jme3.gde.core.scene.SceneGraphUpdates.update(root);
        changed.run();
    }

    @Override
    public void sceneRedo() {
        if (applied) {
            throw new IllegalStateException("Vegetation stroke is already applied");
        }
        if (fast != null) {
            fast.redo();
            applied = true;
            return;
        }
        for (var entry : created.entrySet()) {
            if (entry.getKey().getParent() == null) {
                entry.getValue().attachChild(entry.getKey());
            }
        }
        for (Placement placement : placements) {
            placement.collection().addInstance(placement.root(), placement.id());
        }
        applied = true;
        com.jme3.gde.core.scene.SceneGraphUpdates.update(root);
        changed.run();
    }

    @Override
    public String getPresentationName() {
        return WorldEditorMessages.text("vegetationPaint");
    }

    record Hit(Vector3f position, Vector3f normal) { }
    private record Key(String type, long x, long z) { }
    record Planned(BrushType brush, Hit hit, float yaw, float scale) { }
    private record Placement(VegetationInstancedNode collection, Node root, String id) { }

    private static final class Grid {
        private final float distance;
        private final Map<GridKey, List<Vector3f>> points = new HashMap<>();

        Grid(float distance) {
            this.distance = distance;
        }

        private GridKey key(Vector3f position) {
            return new GridKey((long) Math.floor(position.x / distance), (long) Math.floor(position.z / distance));
        }

        void add(Vector3f position) {
            points.computeIfAbsent(key(position), ignored -> new ArrayList<>()).add(position.clone());
        }

        boolean occupied(Vector3f position) {
            GridKey key = key(position);
            for (long z = key.z() - 1; z <= key.z() + 1; z++) {
                for (long x = key.x() - 1; x <= key.x() + 1; x++) {
                    for (Vector3f other : points.getOrDefault(new GridKey(x, z), List.of())) {
                        double dx = position.x - other.x;
                        double dz = position.z - other.z;
                        if (dx * dx + dz * dz < distance * distance) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }

    private record GridKey(long x, long z) { }
}
