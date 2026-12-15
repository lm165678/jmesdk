package com.jme3.gde.core.assets;

import com.jme3.anim.SkinningControl;
import com.jme3.animation.SkeletonControl;
import com.jme3.bounding.BoundingBox;
import com.jme3.bullet.collision.shapes.MeshCollisionShape;
import com.jme3.bullet.collision.shapes.MultiSphere;
import com.jme3.bullet.collision.shapes.infos.IndexedMesh;
import com.jme3.bullet.control.CharacterControl;
import com.jme3.bullet.control.PhysicsControl;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.bullet.util.CollisionShapeFactory;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.UserData;
import com.jme3.scene.VertexBuffer;
import com.jme3.terrain.Terrain;
import com.jme3.util.BufferUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Conversion-only physics defaults. Existing controls/owned subtrees are kept.
 * Static subtrees use mesh shapes (the factory uses heightfields for terrains).
 * Mesh conversion fits one offset Y-up capsule to the skinned model by
 * default. Independent skin nodes may opt into separate controllers. This
 * takes precedence over static mesh splitting. Rigid accessories then follow
 * the actor. If authored physics prevents adding a root controller, keep
 * existing bodies and still process unowned static branches.
 * Use on an exclusively owned conversion model or on the scene update thread.
 * Imported controls start disabled, with collision-only mode selected.
 * Enable simulation explicitly to hand movement to Bullet during Play.
 * <pre>{@code
 * // 第一步：转换时选择 Mesh。默认只在角色根节点添加一个控制器。
 * ModelCollisionPreparation.addMissing(model, ModelConversionOptions.Collision.MESH, false, true);
 * // 第二步：需要多个独立角色时，在未加物理的原模型上将最后一个参数改为 false。
 * // 第三步：游戏中将角色放到地面附近，注册物理空间后启用。普通动画预览不需要这一步。
 * CharacterControl actor = model.getControl(CharacterControl.class);
 * if (actor != null) {
 *     // 仅碰撞时由角色动画或脚本移动，重力落地时才打开模拟。
 *     actor.setSimulationEnabled(true);
 *     actor.setPhysicsSpace(space);
 *     actor.setEnabled(true);
 *     // 第四步：退出物理时先停用，再解除注册。
 *     actor.setEnabled(false);
 *     actor.setPhysicsSpace(null);
 * }
 * }</pre>
 */
final class ModelCollisionPreparation {
    private static final Logger LOG = Logger.getLogger(ModelCollisionPreparation.class.getName());

    static void addMissing(Spatial spatial) {
        addMissing(spatial, ModelConversionOptions.Collision.MESH);
    }

    static void addMissing(Spatial spatial, ModelConversionOptions.Collision type) {
        addMissing(spatial, type, false);
    }

    static void addMissing(Spatial spatial, ModelConversionOptions.Collision type, boolean separate) {
        addMissing(spatial, type, separate, true);
    }

    static void addMissing(Spatial spatial, ModelConversionOptions.Collision type,
            boolean separate, boolean singleRootCharacter) {
        if (type == ModelConversionOptions.Collision.MESH && singleRootCharacter
                && addCharacter(spatial)) {
            return;
        }
        if (separate) {
            addSeparate(spatial, type, singleRootCharacter);
        } else {
            addCombined(spatial, type, singleRootCharacter);
        }
    }

    private static void addSeparate(Spatial spatial, ModelConversionOptions.Collision type,
            boolean singleRootCharacter) {
        if (hasPhysics(spatial) || Boolean.TRUE.equals(spatial.getUserData(UserData.JME_PHYSICSIGNORE))) {
            return;
        }
        if (isSkinned(spatial) || spatial instanceof Terrain) {
            addCombined(spatial, type, singleRootCharacter);
        } else if (spatial instanceof Geometry geometry && hasTriangles(geometry)) {
            addStatic(geometry, type);
        } else if (spatial instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                addSeparate(child, type, singleRootCharacter);
            }
        }
    }

    private static void addCombined(Spatial spatial, ModelConversionOptions.Collision type,
            boolean singleRootCharacter) {
        if (hasPhysics(spatial) || Boolean.TRUE.equals(spatial.getUserData(UserData.JME_PHYSICSIGNORE))) {
            return;
        }
        if (type == ModelConversionOptions.Collision.MESH && isSkinned(spatial)) {
            if (!singleRootCharacter) {
                addCharacter(spatial);
            }
            return;
        }
        boolean[] specialChild = {false};
        spatial.depthFirstTraversal(child -> {
            if (child != spatial && (hasPhysics(child) || isSkinned(child))) {
                specialChild[0] = true;
            }
        });
        if (specialChild[0] && spatial instanceof Node node) {
            for (Spatial child : node.getChildren()) {
                addCombined(child, type, singleRootCharacter);
            }
            return;
        }
        boolean[] triangles = {false};
        spatial.depthFirstTraversal(child -> {
            if (child instanceof Geometry geometry && hasTriangles(geometry)) {
                triangles[0] = true;
            }
        });
        if (triangles[0]) {
            addStatic(spatial, type);
        }
    }

    private static boolean addCharacter(Spatial owner) {
        CharacterFit fit = new CharacterFit();
        fit.collect(owner, owner);
        if (!fit.skinned) {
            return false;
        }
        // A root body would also drive branches already owned by authored controls.
        if (fit.owned || fit.bounds == null) {
            LOG.info("Skipping character generation for " + owner.getName()
                    + (fit.owned ? " (existing physics)" : " (no skinned bounds)"));
            return false;
        }
        BoundingBox box = fit.bounds;
        float height = Math.max(.02f, box.getYExtent() * 2);
        // Outstretched arms and hand-held props must not determine torso girth.
        float radius = Math.max(.005f, Math.min(height * .18f, Math.max(box.getXExtent(), box.getZExtent())));
        float bottom = box.getCenter().y - height * .5f;
        float x = Math.abs(box.getCenter().x) <= box.getXExtent() ? 0f : box.getCenter().x;
        float z = Math.abs(box.getCenter().z) <= box.getZExtent() ? 0f : box.getCenter().z;
        // Two equal spheres form a convex capsule. Minie's CharacterControl
        // needs a convex shape, and CapsuleCollisionShape has no pivot offset.
        var centers = new Vector3f[]{
            new Vector3f(x, bottom + radius, z),
            new Vector3f(x, bottom + height - radius, z)
        };
        var shape = new MultiSphere(centers, radius, radius);
        Vector3f scale = owner.getWorldScale();
        shape.setScale(new Vector3f(Math.max(.0001f, Math.abs(scale.x)),
                Math.max(.0001f, Math.abs(scale.y)), Math.max(.0001f, Math.abs(scale.z))));
        float worldRadius = radius * Math.max(.0001f, Math.abs(scale.y));
        CharacterControl character = new CharacterControl(shape, worldRadius * .2f);
        // Limit ground penetration relative to the character, without changing
        // global sweep settings or shifting the authored pivot.
        var body = character.getCharacter();
        body.setMaxPenetrationDepth(Math.min(body.getMaxPenetrationDepth(), worldRadius * .01f));
        character.setSimulationEnabled(false);
        character.setEnabled(false);
        owner.addControl(character);
        LOG.info("Generated character capsule (review dimensions/pivot): " + owner.getName());
        return true;
    }

    private static final class CharacterFit {
        private BoundingBox bounds;
        private boolean owned;
        private boolean skinned;

        void collect(Spatial spatial, Spatial owner) {
            if (Boolean.TRUE.equals(spatial.getUserData(UserData.JME_PHYSICSIGNORE))) {
                return;
            }
            owned |= hasPhysics(spatial);
            skinned |= isSkinned(spatial);
            if (spatial instanceof Geometry geometry && geometry.getMesh() != null
                    && geometry.getMesh().getBuffer(VertexBuffer.Type.BoneWeight) != null && !owned) {
                // Only skinned meshes need an owner-relative transform. Avoid
                // allocating one per scene node on static imports.
                Transform relative = new Transform();
                for (Spatial part = geometry; part != owner; part = part.getParent()) {
                    relative.combineWithParent(part.getLocalTransform());
                }
                var shape = SkinnedPreviewBounds.skinnedBounds(geometry, relative);
                if (shape == null && geometry.getMesh().getBound() != null) {
                    // Older SkeletonControl assets may only expose the mesh bound.
                    var fallback = geometry.getMesh().getBound().transform(relative, null);
                    shape = new BoundingBox(fallback.getCenter(), 0f, 0f, 0f);
                    shape.mergeLocal(fallback);
                }
                if (bounds == null) {
                    bounds = shape;
                } else if (shape != null) {
                    bounds.mergeLocal(shape);
                }
            }
            if (spatial instanceof Node node) {
                for (Spatial child : node.getChildren()) {
                    collect(child, owner);
                }
            }
        }
    }

    private static boolean hasTriangles(Geometry geometry) {
        Mesh mesh = geometry.getMesh();
        return mesh != null && (mesh.getMode() == Mesh.Mode.Triangles || mesh.getMode() == Mesh.Mode.TriangleStrip
                || mesh.getMode() == Mesh.Mode.TriangleFan) && mesh.getTriangleCount() > 0;
    }

    private static void addStatic(Spatial spatial, ModelConversionOptions.Collision type) {
        var shape = type == ModelConversionOptions.Collision.MESH ? createMeshShape(spatial)
                : ModelCollisionShapes.create(spatial, type == ModelConversionOptions.Collision.SPHERE);
        if (shape != null) {
            spatial.addControl(new RigidBodyControl(shape, 0));
        }
    }

    private static com.jme3.bullet.collision.shapes.CollisionShape createMeshShape(Spatial owner) {
        List<Geometry> geometries = new ArrayList<>();
        if (!collectCollisionMeshes(owner, geometries)) {
            return CollisionShapeFactory.createMeshShape(owner);
        }
        // RigidBodyControl applies the owner's world translation and rotation.
        // Bake the signed transforms into collision vertices and keep native scale positive.
        var inverseRotation = owner.getWorldRotation().inverse();
        Vector3f origin = owner.getWorldTranslation();
        Vector3f ownerScale = owner.getWorldScale();
        Vector3f nativeScale = new Vector3f(Math.max(.0001f, Math.abs(ownerScale.x)),
                Math.max(.0001f, Math.abs(ownerScale.y)), Math.max(.0001f, Math.abs(ownerScale.z)));
        var meshes = new ArrayList<IndexedMesh>(geometries.size());
        var vertex = new Vector3f();
        int[] triangle = new int[3];
        for (Geometry geometry : geometries) {
            Mesh mesh = geometry.getMesh();
            var source = mesh.getFloatBuffer(VertexBuffer.Type.Position);
            var positions = BufferUtils.createFloatBuffer(mesh.getVertexCount() * 3);
            for (int i = 0; i < mesh.getVertexCount(); i++) {
                int offset = 3 * i;
                vertex.set(source.get(offset), source.get(offset + 1), source.get(offset + 2));
                geometry.getWorldTransform().transformVector(vertex, vertex);
                vertex.subtractLocal(origin);
                inverseRotation.mult(vertex, vertex);
                vertex.divideLocal(nativeScale);
                positions.put(vertex.x).put(vertex.y).put(vertex.z);
            }
            positions.flip();
            Vector3f scale = geometry.getWorldScale();
            boolean reverseWinding = scale.x * scale.y * scale.z < 0f;
            var indices = BufferUtils.createIntBuffer(mesh.getTriangleCount() * 3);
            for (int i = 0; i < mesh.getTriangleCount(); i++) {
                mesh.getTriangle(i, triangle);
                indices.put(triangle[0]).put(triangle[reverseWinding ? 2 : 1]).put(triangle[reverseWinding ? 1 : 2]);
            }
            indices.flip();
            Mesh collisionMesh = new Mesh();
            collisionMesh.setBuffer(VertexBuffer.Type.Position, 3, positions);
            collisionMesh.setBuffer(VertexBuffer.Type.Index, 3, indices);
            // Minie's Mesh constructor selects the same index width as its clone path.
            meshes.add(new IndexedMesh(collisionMesh));
        }
        var shape = new MeshCollisionShape(true, meshes);
        shape.setScale(nativeScale);
        return shape;
    }

    private static boolean collectCollisionMeshes(Spatial spatial, List<Geometry> geometries) {
        if (Boolean.TRUE.equals(spatial.getUserData(UserData.JME_PHYSICSIGNORE))) {
            return false;
        }
        Vector3f scale = spatial.getWorldScale();
        boolean mirrored = scale.x < 0f || scale.y < 0f || scale.z < 0f;
        if (spatial instanceof Geometry geometry && hasTriangles(geometry)) {
            geometries.add(geometry);
            return mirrored;
        }
        if (spatial instanceof Node node) {
            int previousSize = geometries.size();
            for (Spatial child : node.getChildren()) {
                mirrored |= collectCollisionMeshes(child, geometries);
            }
            return mirrored && geometries.size() > previousSize;
        }
        return false;
    }

    private static boolean hasPhysics(Spatial spatial) {
        for (int i = 0; i < spatial.getNumControls(); i++) {
            if (spatial.getControl(i) instanceof PhysicsControl) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSkinned(Spatial spatial) {
        return spatial.getControl(SkinningControl.class) != null
                || spatial.getControl(SkeletonControl.class) != null
                || (spatial instanceof Geometry geometry && geometry.getMesh() != null
                && geometry.getMesh().getBuffer(VertexBuffer.Type.BoneWeight) != null);
    }
}
