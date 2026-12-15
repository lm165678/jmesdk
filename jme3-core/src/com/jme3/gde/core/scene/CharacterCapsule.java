package com.jme3.gde.core.scene;

import com.jme3.bullet.collision.shapes.CapsuleCollisionShape;
import com.jme3.bullet.collision.shapes.CollisionShape;
import com.jme3.bullet.collision.shapes.ConvexShape;
import com.jme3.bullet.collision.shapes.MultiSphere;
import com.jme3.bullet.control.CharacterControl;
import com.jme3.math.Vector3f;

/**
 * Shared character capsule editor. Offsets are absolute, unscaled local
 * coordinates of the lowest point. Keep the actor's pivot, scale, controller
 * and movement settings intact. Edit on the owning scene thread between steps.
 * <pre>
 * // 第一步：在场景树选中 CharacterControl，确认角色使用竖直胶囊。
 * if (CharacterCapsule.supportsOffset(control)) {
 *     CharacterCapsule capsule = new CharacterCapsule(control);
 *     // 第二步：调整 Capsule bottom Y。鞋底悬空时向上调，穿地时向下调。
 *     float oldY = capsule.getBottomOffsetY();
 *     capsule.setBottomOffsetY(oldY + 0.01f);
 *     // 第三步：还原时写回 oldY。编辑器中使用 Ctrl+Z 撤销和 Ctrl+S 保存。
 * }
 * </pre>
 */
public final class CharacterCapsule {
    private final CharacterControl control;

    /** Unscaled radius, cylinder length, principal axis and lowest point. */
    public record Dimensions(float radius, float height, int axis, Vector3f foot) {
    }

    public CharacterCapsule(CharacterControl control) {
        this.control = control;
    }

    /** Horizontal capsules and arbitrary multi-spheres cannot be moved with this editor. */
    public static boolean supportsOffset(CharacterControl control) {
        Dimensions dims = inspect(control.getCharacter().getCollisionShape());
        return dims != null && dims.axis() == 1 && dims.height() > 0f;
    }

    /** Recognizes both a legacy centered capsule and the importer’s vertical two-sphere hull. */
    public static Dimensions inspect(CollisionShape shape) {
        if (shape instanceof CapsuleCollisionShape centered) {
            float y = -centered.getRadius();
            if (centered.getAxis() == 1) {
                y -= centered.getHeight() * .5f;
            }
            return new Dimensions(centered.getRadius(), centered.getHeight(), centered.getAxis(),
                    new Vector3f(0f, y, 0f));
        }
        if (!(shape instanceof MultiSphere spheres) || spheres.countSpheres() != 2
                || spheres.getRadius(0) != spheres.getRadius(1)) {
            return null;
        }
        Vector3f a = spheres.copyCenter(0, null);
        Vector3f b = spheres.copyCenter(1, null);
        if (a.x != b.x || a.z != b.z || a.y == b.y) {
            return null;
        }
        float radius = spheres.getRadius(0);
        Vector3f foot = new Vector3f(a.x, Math.min(a.y, b.y) - radius, a.z);
        return new Dimensions(radius, Math.abs(a.y - b.y), 1, foot);
    }

    /**
     * Returns a new shape without changing the source. New vertical capsules
     * normally use bottomY = 0 for a foot pivot. Existing horizontal capsules
     * keep their axis and centered pivot on resize.
     */
    public static ConvexShape rebuild(CollisionShape previous, float radius, float height, float bottomY) {
        if (!(radius > 0f && height > 0f) || !Float.isFinite(radius) || !Float.isFinite(height)
                || !Float.isFinite(bottomY)) {
            throw new IllegalArgumentException("Enter positive capsule dimensions and a finite bottom Y.");
        }
        Dimensions old = inspect(previous);
        if (previous != null && old == null) {
            throw new IllegalArgumentException("Custom character shape. Select a standard capsule.");
        }
        ConvexShape result;
        if (old != null && old.axis() != 1) {
            result = new CapsuleCollisionShape(radius, height, old.axis());
        } else if (!(previous instanceof MultiSphere) && bottomY == -radius - .5f * height) {
            result = new CapsuleCollisionShape(radius, height);
        } else {
            Vector3f low = old == null ? new Vector3f() : old.foot().clone();
            low.y = bottomY + radius;
            float highY = low.y + height;
            if (!Float.isFinite(highY) || highY <= low.y) {
                throw new IllegalArgumentException("Capsule bottom Y is outside the usable range.");
            }
            result = new MultiSphere(new Vector3f[]{low, low.add(0f, height, 0f)}, radius, radius);
            if (previous instanceof MultiSphere) {
                result.setMargin(previous.getMargin());
            }
        }
        if (previous != null) {
            result.setScale(previous.getScale(null));
        }
        return result;
    }

    public float getBottomOffsetY() {
        return verticalCapsule().foot().y;
    }

    private Dimensions verticalCapsule() {
        Dimensions dims = inspect(control.getCharacter().getCollisionShape());
        if (dims == null || dims.axis() != 1 || dims.height() <= 0f) {
            throw new IllegalStateException("Select a vertical character capsule.");
        }
        return dims;
    }

    /** The physics object must leave its space before a native shape change. */
    public void setBottomOffsetY(float y) {
        Dimensions dims = verticalCapsule();
        if (dims.foot().y == y) {
            return;
        }
        var body = control.getCharacter();
        CollisionShape previous = body.getCollisionShape();
        ConvexShape next = rebuild(previous, dims.radius(), dims.height(), y);
        var space = control.getPhysicsSpace();
        control.setPhysicsSpace(null);
        try {
            body.setCollisionShape(next);
            control.setPhysicsSpace(space);
        } catch (RuntimeException ex) {
            control.setPhysicsSpace(null);
            body.setCollisionShape(previous);
            control.setPhysicsSpace(space);
            throw ex;
        }
    }
}
