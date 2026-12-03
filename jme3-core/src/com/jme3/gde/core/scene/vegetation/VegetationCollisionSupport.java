package com.jme3.gde.core.scene.vegetation;

import com.jme3.bullet.control.PhysicsControl;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.bullet.collision.shapes.CollisionShape;
import com.jme3.bullet.util.CollisionShapeFactory;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.post.WorldSettings;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.control.Control;
import com.jme3.scene.vegetation.VegetationCollisionNode;
import com.jme3.renderer.queue.RenderQueue;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.MessageFormat;

/**
 * Detached, worker-side model validation and collision preparation. Source assets
 * are never modified. SDK-saved WorldSettings are ignored during validation and
 * removed only from the detached render copy, never copied into each placement.
 * 第一步：检查干净的静态模型；第二步：分离碰撞副本；
 * 第三步：笔画创建时复制独立形状并按实例尺寸定位；第四步：保存随实例保留碰撞。
 * New collisions are immovable, spatial-driven bodies. No physics space is started
 * by the editor. Register/unregister saved scenes through the normal Bullet API.
 */
final class VegetationCollisionSupport {
    private static final String BASE_SCALE = "jme.vegetation.collisionBaseScale";

    private VegetationCollisionSupport() {
    }

    static void validateModel(Spatial model) {
        int[] geometryCount = {0};
        model.depthFirstTraversal(spatial -> {
            if (spatial instanceof com.jme3.environment.gi.GiProbeVolume
                    || spatial.getControl(com.jme3.environment.gi.ProbeLightmapControl.class) != null) {
                throw rejected(spatial, "vegetationRejectBakedLighting");
            }
            for (com.jme3.light.Light light : spatial.getLocalLightList()) {
                if (light instanceof com.jme3.light.LightProbe) {
                    throw rejected(spatial, "vegetationRejectBakedLighting");
                }
            }
            for (String key : spatial.getUserDataKeys()) {
                if (key.startsWith("jme.gi.") || key.startsWith("jme.lightmap.")) {
                    throw new IllegalArgumentException(MessageFormat.format(WorldEditorMessages.text("vegetationRejectLightingData"),
                            spatial.getName(), key));
                }
            }
            if (spatial instanceof Geometry && ((Geometry) spatial).getMaterial() != null) {
                validateLightingMaterial((Geometry) spatial);
            }
            if (spatial.getLocalLightList().size() != 0) {
                throw rejected(spatial, "vegetationRejectLights");
            }
            if (!spatial.getLocalMatParamOverrides().isEmpty()) {
                throw rejected(spatial, "vegetationRejectOverrides");
            }
            String definition = spatial instanceof Geometry && ((Geometry) spatial).getMaterial() != null
                    ? ((Geometry) spatial).getMaterial().getMaterialDef().getAssetName() : "";
            if (spatial.getQueueBucket() == RenderQueue.Bucket.Sky || definition != null
                    && (definition.startsWith("Common/MatDefs/Sky/") || definition.endsWith("/Sky.j3md")
                        || definition.endsWith("/SkyNonCube.j3md"))) {
                throw rejected(spatial, "vegetationRejectSky");
            }
            if (spatial.getClass() != Node.class && spatial.getClass() != Geometry.class) {
                throw rejected(spatial, "vegetationRejectSpatial");
            }
            for (int i = 0; i < spatial.getNumControls(); i++) {
                Control control = spatial.getControl(i);
                // SDK scene saves attach settings even to otherwise ordinary model roots.
                if (control != null && control.getClass() == WorldSettings.class) {
                    continue;
                }
                if (control == null || control.getClass() != RigidBodyControl.class) {
                    throw new IllegalArgumentException(MessageFormat.format(WorldEditorMessages.text("vegetationRejectControl"),
                            spatial.getName(), control == null ? "Unreadable control" : control.getClass().getSimpleName()));
                }
                RigidBodyControl body = (RigidBodyControl) control;
                if (body.getMass() != 0 || body.countJoints() != 0 || body.getCollisionShape() == null) {
                    throw rejected(spatial, "vegetationRejectDynamic");
                }
            }
            if (spatial instanceof Geometry) {
                Geometry geometry = (Geometry) spatial;
                if (geometry.getMesh() == null || geometry.getMesh().getVertexCount() == 0
                        || geometry.getMesh().getTriangleCount() == 0) {
                    throw rejected(spatial, "vegetationRejectEmpty");
                }
                if (geometry.getMesh().isAnimated() || geometry.getMesh().getMorphTargets().length != 0) {
                    throw rejected(spatial, "vegetationRejectAnimation");
                }
                geometryCount[0]++;
            }
        });
        if (geometryCount[0] == 0) {
            throw rejected(model, "vegetationRejectEmpty");
        }
    }

    private static void validateLightingMaterial(Geometry geometry) {
        var material = geometry.getMaterial();
        // Check actual material values, never merely the shader's declared receiver slots.
        for (String key : new String[]{"LightMap", "GiStaticLightmap", "GiDirectionalLightmap", "GiBakedDirect",
                "GiIrradiance", "GiMoments", "GiSkyVisibility", "GiVolumeData", "GiCaptureSkyDepth",
                "BakedShadowDepth"}) {
            if (key.equals("LightMap") && Boolean.TRUE.equals(material.getParamValue("LightMapAsAOMap"))) {
                // glTF occlusion textures share this slot; they are model AO, not baked scene GI.
                continue;
            }
            if (material.getParam(key) != null && material.getParam(key).getValue() != null) {
                throw new IllegalArgumentException(MessageFormat.format(WorldEditorMessages.text("vegetationRejectLightingData"),
                        geometry.getName(), key));
            }
        }
        for (String key : new String[]{"GiEnabled", "UseLightMap"}) {
            if (Boolean.TRUE.equals(material.getParamValue(key))) {
                throw new IllegalArgumentException(MessageFormat.format(WorldEditorMessages.text("vegetationRejectLightingData"),
                        geometry.getName(), key));
            }
        }
    }

    private static IllegalArgumentException rejected(Spatial spatial, String reason) {
        return new IllegalArgumentException(MessageFormat.format(WorldEditorMessages.text("vegetationRejectAt"),
                spatial.getName(), WorldEditorMessages.text(reason)));
    }

    static Spatial prepare(Spatial loadedModel, boolean collisions) {
        validateModel(loadedModel);
        Spatial visual = loadedModel.clone(true);
        VegetationCollisionNode collision = collisions ? new VegetationCollisionNode() : null;
        if (collisions) {
            collision.attachChild(collisionTree(visual));
        }
        visual.depthFirstTraversal(spatial -> {
            for (int i = spatial.getNumControls() - 1; i >= 0; i--) {
                Control control = spatial.getControl(i);
                if (control instanceof PhysicsControl || control.getClass() == WorldSettings.class) {
                    spatial.removeControl(control);
                }
            }
        });
        pruneEmptyNodes(visual);
        if (!collisions) {
            return visual;
        }
        Node prototype = new Node(loadedModel.getName());
        prototype.attachChild(visual);
        if (!hasBodies(collision)) {
            collision.detachAllChildren();
            // Identity wrapper makes all source transforms part of the generated mesh shape.
            collision.addControl(body(CollisionShapeFactory.createMeshShape(prototype), null));
            collision.setUserData(BASE_SCALE, collision.getControl(RigidBodyControl.class).getCollisionShape().getScale(new com.jme3.math.Vector3f()));
        }
        prototype.attachChild(collision);
        return prototype;
    }

    private static void pruneEmptyNodes(Spatial spatial) {
        if (spatial instanceof Node) {
            Node node = (Node) spatial;
            for (Spatial child : new java.util.ArrayList<>(node.getChildren())) {
                pruneEmptyNodes(child);
                if (child instanceof Node && ((Node) child).getQuantity() == 0) {
                    child.removeFromParent();
                }
            }
        }
    }

    private static Node collisionTree(Spatial source) {
        Node copy = new Node(source.getName());
        copy.setLocalTransform(source.getLocalTransform());
        RigidBodyControl authored = source.getControl(RigidBodyControl.class);
        if (authored != null) {
            copy.addControl(body(copyShape(authored.getCollisionShape()), authored));
            copy.setUserData(BASE_SCALE, authored.getCollisionShape().getScale(new com.jme3.math.Vector3f()));
        }
        if (source instanceof Node) {
            for (Spatial child : ((Node) source).getChildren()) {
                copy.attachChild(collisionTree(child));
            }
        }
        return copy;
    }

    private static RigidBodyControl body(CollisionShape shape, RigidBodyControl original) {
        RigidBodyControl body = new RigidBodyControl(shape, 0);
        body.setKinematic(true);
        body.setKinematicSpatial(true);
        if (original != null) {
            body.setFriction(original.getFriction());
            body.setRestitution(original.getRestitution());
            body.setCollisionGroup(original.getCollisionGroup());
            body.setCollideWithGroups(original.getCollideWithGroups());
        }
        return body;
    }

    private static boolean hasBodies(Spatial root) {
        boolean[] found = {false};
        root.depthFirstTraversal(spatial -> found[0] |= spatial.getControl(RigidBodyControl.class) != null);
        return found[0];
    }

    static Spatial copyInstance(Spatial prototype) {
        Spatial copy = prototype.clone(false);
        copy.depthFirstTraversal(spatial -> {
            if (insideCollision(spatial)) {
                RigidBodyControl body = spatial.getControl(RigidBodyControl.class);
                if (body != null) {
                    // JBullet control cloning shares shape objects; scales must not alias between instances.
                    body.setCollisionShape(copyShape(body.getCollisionShape()));
                }
            }
        });
        return copy;
    }

    static void synchronize(Spatial placement) {
        placement.depthFirstTraversal(spatial -> {
            if (insideCollision(spatial)) {
                RigidBodyControl body = spatial.getControl(RigidBodyControl.class);
                if (body != null) {
                    com.jme3.math.Vector3f base = spatial.getUserData(BASE_SCALE);
                    body.getCollisionShape().setScale(base.mult(placement.getWorldScale()));
                    body.setPhysicsLocation(spatial.getWorldTranslation());
                    body.setPhysicsRotation(spatial.getWorldRotation());
                }
            }
        });
    }

    private static boolean insideCollision(Spatial spatial) {
        for (Spatial current = spatial; current != null; current = current.getParent()) {
            if (current instanceof VegetationCollisionNode) {
                return true;
            }
        }
        return false;
    }

    private static CollisionShape copyShape(CollisionShape shape) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            BinaryExporter.getInstance().save(shape, bytes);
            BinaryImporter reader = new BinaryImporter();
            reader.setFailOnReadError(true);
            return (CollisionShape) reader.load(bytes.toByteArray());
        } catch (IOException failure) {
            throw new IllegalArgumentException("Cannot copy vegetation collision shape", failure);
        }
    }
}
