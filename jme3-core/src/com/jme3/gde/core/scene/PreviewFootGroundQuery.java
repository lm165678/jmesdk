package com.jme3.gde.core.scene;

import com.jme3.anim.FootGroundQuery;
import com.jme3.bullet.PhysicsSpace;
import com.jme3.bullet.collision.PhysicsRayTestResult;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.bullet.objects.PhysicsRigidBody;
import com.jme3.math.Ray;
import com.jme3.math.Vector3f;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.control.AbstractControl;
import java.util.ArrayList;
import java.util.List;

/** Shared by characters below the viewer root during a Minie physics preview. */
final class PreviewFootGroundQuery extends AbstractControl implements FootGroundQuery {
    private final PhysicsSpace space;
    private final Vector3f end = new Vector3f();
    private final List<PhysicsRayTestResult> hits = new ArrayList<>();

    PreviewFootGroundQuery(PhysicsSpace space) {
        this.space = space;
    }

    @Override
    public boolean cast(Spatial owner, Ray ray, Vector3f point, Vector3f normal) {
        if (!isEnabled() || spatial == null) {
            return false;
        }
        end.set(ray.getDirection()).multLocal(ray.getLimit()).addLocal(ray.getOrigin());
        try {
            // Minie sorts by distance and returns normals in physics space.
            space.rayTest(ray.getOrigin(), end, hits);
            for (PhysicsRayTestResult hit : hits) {
                if (!(hit.getCollisionObject() instanceof PhysicsRigidBody body)
                        || !body.isContactResponse() || !(body.getUserObject() instanceof Spatial surface)
                        || (body instanceof RigidBodyControl control && control.isApplyPhysicsLocal())
                        || surface == owner || (owner instanceof Node actor && surface.hasAncestor(actor))
                        || (surface instanceof Node parent && owner.hasAncestor(parent))) {
                    continue;
                }
                hit.getHitNormalLocal(normal);
                if (Vector3f.isValidVector(normal) && normal.normalizeLocal().y >= 0.25f) {
                    point.interpolateLocal(ray.getOrigin(), end, hit.getHitFraction());
                    return true;
                }
            }
            return false;
        } finally {
            hits.clear();
        }
    }

    @Override
    protected void controlUpdate(float tpf) {
        // The composer requests contacts after evaluating its animated pose.
    }

    @Override
    protected void controlRender(RenderManager rm, ViewPort vp) {
    }
}
