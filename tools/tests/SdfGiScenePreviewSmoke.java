/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.scene;

import com.jme3.app.state.AppStateManager;
import com.jme3.post.WorldSettings;
import com.jme3.renderer.Camera;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Node;
import com.jme3.scene.plugins.sdf.SDFGIAppState;
import com.jme3.scene.plugins.sdf.SDFGISettings;
import java.util.Properties;

/** Test the preview's settings and attachment decisions without initializing a renderer. */
public final class SdfGiScenePreviewSmoke {
    public static void main(String[] args) {
        SdfGiPreview preview = new SdfGiPreview();
        Node root = new Node("scene");
        ViewPort view = new ViewPort("preview", new Camera(640, 480));
        AppStateManager manager = new AppStateManager(null);
        SDFGISettings project = new SDFGISettings();
        preview.open(root);
        preview.configure(project);
        preview.sync(manager, view, true, false);
        check(!preview.isRunning(), "Default scene unexpectedly active");
        project.setEnabled(true);
        project.setBaseProbeSpacing(2f);
        project.setOpenBoundary(true);
        project.setSmoothDistanceTransition(true);
        preview.configure(project);
        preview.sync(manager, view, true, false);
        SDFGIAppState active = manager.getState(SDFGIAppState.class);
        check(active.getEffectiveSettings().getBaseProbeSpacing() == 2f, "Project Apply ignored");
        check(active.getEffectiveSettings().isSmoothDistanceTransition(), "Project transition ignored");
        WorldSettings world = new WorldSettings();
        root.addControl(world);
        Properties local = new Properties();
        local.setProperty("sdfgi.baseProbeSpacing", "0.5");
        local.setProperty("sdfgi.smoothDistanceTransition", "false");
        world.setSdfGiOverrides(local);
        preview.sync(manager, view, true, false);
        check(active.getEffectiveSettings().getBaseProbeSpacing() == .5f, "Wrong scene spacing");
        check(!active.getEffectiveSettings().isSmoothDistanceTransition()
                && active.getEffectiveSettings().isOpenBoundary(), "Scene override changed boundary handling");
        project.setBaseProbeSpacing(4f);
        project.setRaysPerProbe(40);
        preview.configure(project);
        preview.sync(manager, view, true, false);
        check(active.getEffectiveSettings().getBaseProbeSpacing() == .5f
                && active.getEffectiveSettings().getRaysPerProbe() == 40, "Project reload lost sparse edit");
        world.setEnabled(false);
        preview.sync(manager, view, true, false);
        check(active.getEffectiveSettings().getBaseProbeSpacing() == 4f, "Disabled world masked project spacing");
        check(active.getEffectiveSettings().isSmoothDistanceTransition(), "Disabled world masked project transition");
        world.setEnabled(true);
        preview.sync(manager, view, true, false);
        check(active.getEffectiveSettings().getBaseProbeSpacing() == .5f,
                "Re-enabling the same world failed to restore its spacing");
        check(!active.getEffectiveSettings().isSmoothDistanceTransition(), "Re-enabled world lost explicit off");
        local.remove("sdfgi.smoothDistanceTransition");
        world.setSdfGiOverrides(local);
        preview.sync(manager, view, true, false);
        check(active.getEffectiveSettings().isSmoothDistanceTransition(), "Clearing scene switch lost inheritance");
        local.setProperty("sdfgi.enabled", "false");
        world.setSdfGiOverrides(local);
        preview.sync(manager, view, true, false);
        check(manager.getState(SDFGIAppState.class) == null, "Scene disable did not detach");
        project.setEnabled(false);
        preview.configure(project);
        local.setProperty("sdfgi.enabled", "true");
        world.setSdfGiOverrides(local);
        preview.sync(manager, view, true, false);
        check(preview.isRunning() && manager.getState(SDFGIAppState.class) != active, "Scene enable did not attach");
        world.setEnabled(false);
        preview.sync(manager, view, true, false);
        check(manager.getState(SDFGIAppState.class) == null, "Disabled world retained scene enable");
        world.setEnabled(true);
        preview.sync(manager, view, true, false);
        check(preview.isRunning(), "Re-enabled world did not restore scene enable");
        world.setSdfGiOverrides(null);
        preview.sync(manager, view, true, false);
        check(!preview.isRunning(), "Inherit all did not restore project switch");
        project.setEnabled(true);
        preview.configure(project);
        preview.sync(manager, view, true, false);
        check(manager.getState(SDFGIAppState.class).getEffectiveSettings().getBaseProbeSpacing() == 4f,
                "Empty WorldSettings masked project settings");
        preview.close();
        check(manager.getState(SDFGIAppState.class) == null, "Closing retained the previous state");
        System.out.println("SDFGI_SCENE_PREVIEW_PASS");
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
