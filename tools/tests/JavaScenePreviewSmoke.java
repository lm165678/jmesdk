package com.jme3.gde.core.scene;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.math.Vector3f;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Node;
import com.jme3.scene.control.AbstractControl;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** Isolated graph and J3O persistence check, independent of the NetBeans UI. */
public final class JavaScenePreviewSmoke {
    public static final class RotationControl extends AbstractControl {
        @Override
        protected void controlUpdate(float tpf) {
            spatial.rotate(0, tpf, 0);
            spatial.setUserData("runtime", true);
        }

        @Override
        protected void controlRender(RenderManager manager, ViewPort view) {
        }
    }

    public static void main(String[] args) throws Exception {
        var manager = new DesktopAssetManager(true);
        var preview = new JavaScenePreview();
        Node scene = new Node("viewer");
        Node asset = new Node("asset");
        Node actor = new Node("actor");
        asset.attachChild(actor);
        scene.attachChild(asset);
        actor.rotate(0, 0.4f, 0);
        var rotation = actor.getLocalRotation().clone();
        preview.open(scene, asset, manager);
        if (preview.sync(false)) {
            throw new AssertionError("Ordinary editing should not start a simulation");
        }
        RotationControl control = new RotationControl();
        actor.addControl(control);
        if (!preview.sync(false)) {
            throw new AssertionError("Control insertion");
        }
        scene.updateLogicalState(0.5f);
        if (rotation.equals(scene.getChild("actor").getLocalRotation()) || preview.sync(false)) {
            throw new AssertionError("Runtime did not advance independently");
        }
        actor.setLocalTranslation(7, 8, 9);
        preview.sync(true);
        Node simulation = preview.root(scene);
        simulation.attachChild(new Node("temporary"));
        simulation.getChild("actor").setLocalTranslation(1, 2, 3);
        scene.updateLogicalState(0.5f);
        var out = new ByteArrayOutputStream();
        new BinaryExporter().save(asset, out);
        var importer = new BinaryImporter();
        importer.setAssetManager(manager);
        Node saved = (Node) importer.load(new ByteArrayInputStream(out.toByteArray()));
        var child = saved.getChild("actor");
        if (saved.getChild("temporary") != null || child.getUserData("runtime") != null
                || child.getControl(RotationControl.class) == null || !rotation.equals(child.getLocalRotation())
                || !child.getLocalTranslation().equals(new Vector3f(7, 8, 9))) {
            throw new AssertionError("Runtime leaked into saved asset or editor changes were lost");
        }
        actor.removeControl(control);
        preview.sync(false);
        if (scene.getChild("asset") != asset || scene.getChild("temporary") != null) {
            throw new AssertionError("Undo did not restore the authored scene");
        }
        preview.sync(true);
        preview.root(scene).getChild("actor").rotate(0, 0.1f, 0);
        preview.close();
        if (scene.getChild("actor") != actor || !rotation.equals(actor.getLocalRotation())) {
            throw new AssertionError("AppState-only preview");
        }
        var camera = new com.jme3.renderer.Camera(320, 240);
        var app = new FakeApplication(scene, new Node("gui"), manager, null);
        app.bindPreviewCamera(camera);
        if (app.getCamera() != camera) {
            throw new AssertionError("AppState camera missing after viewer initialization");
        }
        System.out.println("JAVA_SCENE_PREVIEW_PASS");
    }
}
