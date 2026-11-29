package com.jme3.gde.core.assets;

import com.jme3.anim.AnimComposer;
import com.jme3.anim.Armature;
import com.jme3.anim.Joint;
import com.jme3.anim.SkinningControl;
import com.jme3.anim.graph.AnimationGraph;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.scene.Node;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Standalone regression using the SDK core and exported engine classpath.
 * No SDK window or renderer is launched.
 * 第一步：编译本测试及 AnimationTargetOverlay；第二步：运行本类，检查子树和多选。
 * Native dialog restoration and rasterized link colors are separate visual checks.
 */
public final class AnimationMaskBranchesSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) throws Exception {
        Node model = new Node("Actor");
        AnimComposer composer = new AnimComposer();
        model.addControl(composer);
        Joint hips = new Joint("Hips");
        Joint spine = new Joint("Spine");
        Joint hand = new Joint("Hand");
        Joint leg = new Joint("Leg");
        Joint foot = new Joint("Foot");
        hips.addChild(spine);
        spine.addChild(hand);
        hips.addChild(leg);
        leg.addChild(foot);
        Armature armature = new Armature(new Joint[]{hips, spine, hand, leg, foot});
        model.addControl(new SkinningControl(armature));
        AnimationTargetOverlay overlay = new AnimationTargetOverlay(
                new DesktopAssetManager(true), model, composer, 0.035f);
        Method focused = AnimationTargetOverlay.class.getDeclaredMethod("focused", Object.class);
        focused.setAccessible(true);

        overlay.focusBranches(List.of(AnimationGraph.jointPath(spine)), true);
        require((Boolean) focused.invoke(overlay, spine), "Selected joint");
        require((Boolean) focused.invoke(overlay, hand), "Selected descendants");
        require(!(Boolean) focused.invoke(overlay, leg), "Sibling excluded");

        overlay.focusBranches(List.of(AnimationGraph.jointPath(spine),
                AnimationGraph.jointPath(foot)), true);
        require((Boolean) focused.invoke(overlay, hand), "First selected subtree retained");
        require((Boolean) focused.invoke(overlay, foot), "Second selected subtree");
        require(!(Boolean) focused.invoke(overlay, leg), "Ancestor excluded");

        overlay.focus(null, true);
        require(!(Boolean) focused.invoke(overlay, hand), "Legacy null focus clears selection");
        overlay.focus(AnimationGraph.jointPath(leg), true);
        require((Boolean) focused.invoke(overlay, foot), "Root Motion single subtree retained");
        require(!(Boolean) focused.invoke(overlay, hand), "Old subtree replaced");
        overlay.focusBranches(List.of(), true);
        require(!(Boolean) focused.invoke(overlay, foot), "Empty multiselection clears focus");
        System.out.println("ANIMATION_MASK_BRANCHES_PASS");
    }
}
