package com.jme3.gde.core.assets;

import com.jme3.anim.AnimComposer;
import com.jme3.anim.CharacterRig;
import com.jme3.anim.CharacterRig.Constraint;
import com.jme3.anim.CharacterRig.Kind;
import com.jme3.anim.CharacterRig.Space;
import com.jme3.anim.FootIkSetup;
import com.jme3.anim.Joint;
import com.jme3.anim.SkinningControl;
import com.jme3.anim.graph.AnimationGraph;
import com.jme3.math.Transform;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import java.awt.EventQueue;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Owned by the private preview render thread. A drag edits only the preview
 * copy until release. A new selection cancels any in-flight gesture.
 */
final class AnimationRigPreview {
    private final AnimComposer composer;
    private final Spatial owner;
    private final Camera camera;
    private final AnimationTargetOverlay overlay;
    private CharacterRig draft;
    private int selected = -1;
    private CharacterRig gesture;
    private boolean draggingPole;
    private Vector3f grab;
    private Spatial prop;
    private String slot;
    private BiConsumer<CharacterRig, CharacterRig> commit;

    AnimationRigPreview(AnimComposer composer, Camera camera, AnimationTargetOverlay overlay) {
        this.composer = composer;
        owner = composer.getSpatial();
        this.camera = camera;
        this.overlay = overlay;
    }

    void apply(CharacterRig rig) {
        composer.setRig(rig);
        draft = rig;
        gesture = null;
    }

    void display(CharacterRig rig, int index, String focus, BiConsumer<CharacterRig, CharacterRig> action) {
        if (draft != rig || gesture != null) {
            composer.setRig(rig);
        }
        draft = rig;
        gesture = null;
        selected = index;
        commit = action;
        overlay.rig = this;
        Constraint c = selection();
        String root = c == null ? null : c.kind == Kind.LOOK_AT ? c.tip : c.root;
        overlay.focus(focus == null ? root : focus, true);
        overlay.show(true);
    }

    String issue() {
        return overlay.rig == this ? composer.getRigIssue() : null;
    }

    void hide() {
        if (gesture != null) {
            composer.setRig(draft);
            gesture = null;
        }
        overlay.rig = null;
        selected = -1;
    }

    Constraint selection() {
        CharacterRig current = gesture == null ? draft : gesture;
        return selected < 0 || current == null || selected >= current.constraints.size()
                ? null : current.constraints.get(selected);
    }

    Spatial skin(String path) {
        Spatial node = CharacterRig.resolve(owner, path);
        if (node == null || node.getControl(SkinningControl.class) == null) {
            throw new IllegalArgumentException("Armature not available in preview: " + path);
        }
        return node;
    }

    Joint joint(String skin, String path) {
        var control = skin(skin).getControl(SkinningControl.class);
        return control.getArmature().getJointList().stream()
                .filter(j -> AnimationGraph.jointPath(j).equals(path)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Rebind missing joint: " + path));
    }

    Constraint create(String skin, String path, Kind kind) {
        return CharacterRig.create(owner, skin(skin), joint(skin, path), kind);
    }

    List<Constraint> createFeet(String skinPath) {
        return FootIkSetup.createForModel(owner, skinPath == null ? null : skin(skinPath));
    }

    private Transform frame(Constraint c) {
        Spatial binding = c.source.equals(slot) ? prop : null;
        Spatial attachment = CharacterRig.attachment(owner, c, binding);
        return CharacterRig.frame(skin(c.skin), c, attachment);
    }

    void align(Constraint c) {
        Transform frame = frame(c);
        if (frame == null) {
            throw new IllegalArgumentException("Choose a target or preview slot instance first");
        }
        Transform pose = joint(c.skin, c.tip).getModelTransform();
        Spatial skin = skin(c.skin);
        Vector3f local = pose.getTranslation().clone();
        if (c.kind == Kind.LOOK_AT) {
            local.addLocal(pose.getRotation().mult(c.axis.normalize()));
        }
        frame.transformInverseVector(skin.localToWorld(local, null), c.target);
        c.orientation.set(frame.getRotation().inverse()).multLocal(skin.getWorldRotation())
                .multLocal(pose.getRotation()).normalizeLocal();
    }

    void previewProp(Spatial model, String name, String skinPath, String bone) {
        if (prop != null) {
            prop.removeFromParent();
            composer.bindRigTarget(slot, null);
            prop = null;
            slot = null;
        }
        if (model == null) {
            return;
        }
        new AnimationPreviewResources().isolate(model);
        model.depthFirstTraversal(spatial -> {
            for (int i = spatial.getNumControls() - 1; i >= 0; i--) {
                if (!(spatial.getControl(i) instanceof SkinningControl)) {
                    spatial.removeControl(spatial.getControl(i));
                }
            }
        });
        Spatial skin = skin(skinPath);
        Node mount;
        if (bone == null) {
            mount = skin instanceof Node node ? node : skin.getParent();
        } else {
            Joint joint = joint(skinPath, bone);
            var control = skin.getControl(SkinningControl.class);
            if (control.getArmature().getJoint(joint.getName()) != joint) {
                throw new IllegalArgumentException("Ambiguous attachment name: " + bone);
            }
            mount = control.getAttachmentsNode(joint.getName());
        }
        mount.attachChild(model);
        prop = model;
        slot = name;
        composer.bindRigTarget(slot, prop);
    }

    Vector3f handle(boolean pole) {
        Constraint c = selection();
        if (c == null || (pole && c.kind == Kind.LOOK_AT)) {
            return null;
        }
        Spatial skin = CharacterRig.resolve(owner, c.skin);
        if (skin == null || skin.getControl(SkinningControl.class) == null) {
            return null;
        }
        if (pole) {
            Spatial hint = c.polePath.isEmpty() ? skin : CharacterRig.resolve(owner, c.polePath);
            return hint == null ? null : hint.localToWorld(c.pole, null);
        }
        Transform frame = frame(c);
        return frame == null ? null : frame.transformVector(c.target, null);
    }

    Vector3f anchor(boolean pole) {
        Constraint c = selection();
        if (c == null) {
            return null;
        }
        String path = pole ? (c.kind == Kind.TWO_BONE ? c.mid : c.root) : c.tip;
        try {
            return skin(c.skin).localToWorld(joint(c.skin, path).getModelTransform().getTranslation(), null);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    void press(float x, float y) {
        if (overlay.rig != this) {
            return;
        }
        float nearest = 14 * 14;
        for (boolean pole : new boolean[]{false, true}) {
            Vector3f world = handle(pole);
            if (world == null) {
                continue;
            }
            Vector3f screen = camera.getScreenCoordinates(world);
            float dx = screen.x - x * camera.getWidth();
            float dy = screen.y - y * camera.getHeight();
            if (screen.z >= 0 && screen.z <= 1 && dx * dx + dy * dy < nearest) {
                nearest = dx * dx + dy * dy;
                grab = new Vector3f(dx, dy, screen.z);
                draggingPole = pole;
                gesture = draft.clone();
            }
        }
    }

    boolean drag(float x, float y) {
        if (gesture == null) {
            return false;
        }
        Vector2f mouse = new Vector2f(x * camera.getWidth() + grab.x, y * camera.getHeight() + grab.y);
        Vector3f point = camera.getWorldCoordinates(mouse, grab.z);
        Constraint c = selection();
        if (draggingPole) {
            Spatial hint = c.polePath.isEmpty() ? skin(c.skin) : CharacterRig.resolve(owner, c.polePath);
            if (hint != null) {
                hint.worldToLocal(point, c.pole);
            }
        } else {
            Transform frame = frame(c);
            if (frame != null) {
                frame.transformInverseVector(point, c.target);
            }
        }
        composer.setRig(gesture);
        return true;
    }

    void release() {
        if (gesture == null) {
            return;
        }
        var original = draft;
        var result = gesture;
        var action = commit;
        gesture = null;
        Constraint old = original.constraints.get(selected);
        Constraint changed = result.constraints.get(selected);
        if (!old.pole.equals(changed.pole) || !old.target.equals(changed.target)) {
            draft = result;
            EventQueue.invokeLater(() -> action.accept(original, result));
        }
    }
}
