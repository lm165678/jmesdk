package com.jme3.gde.core.scene;

import com.jme3.asset.AssetManager;
import com.jme3.environment.gi.GiProbeVolume;
import com.jme3.environment.gi.ProbeLightmapControl;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.material.Material;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Renderer;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mobility;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;
import java.io.ByteArrayOutputStream;

/** Run inside ProbeDisplaySmoke's native preview, before splitting its baked volume. */
public final class GiPreviewBindingSmoke {
    private static void check(boolean ok, String reason) {
        if (!ok) {
            throw new AssertionError(reason);
        }
    }

    public static void verify(Renderer renderer, AssetManager assets, GiProbeVolume volume) throws Exception {
        Node scene = new Node();
        Geometry receiver = new Geometry("receiver", new Box(1, 1, 1));
        Material original = new Material(assets, "Common/MatDefs/Light/PBRLighting.j3md");
        original.setFloat("GiBias", 0.17f);
        receiver.setMaterial(original);
        receiver.setMobility(Mobility.Dynamic);
        scene.attachChild(receiver);
        scene.updateGeometricState();
        try (GiPreview preview = new GiPreview()) {
            Runnable frame = () -> preview.update(scene, null, assets, renderer, Vector3f.ZERO);
            long clean = original.getContentRevision();
            frame.run();
            frame.run();
            check(clean == original.getContentRevision() && !preview.hasBindings(), "Empty scene changed material");
            ProbeLightmapControl control = new ProbeLightmapControl();
            receiver.addControl(control);
            frame.run();
            check(preview.getStatus().contains("lightmaps only"), "Lightmap-only scene skipped");
            receiver.removeControl(control);
            scene.attachChild(volume);
            scene.updateGeometricState();
            for (int i = 0; i < 100 && !preview.hasBindings(); i++) {
                frame.run();
            }
            check(preview.hasBindings() && original.getParam("GiIrradiance") != null, "No active atlas");
            long revision = original.getContentRevision();
            for (int i = 0; i < 60; i++) {
                frame.run();
            }
            check(revision == original.getContentRevision(), "Stable frames changed material");
            preview.restoreMaterial(original);
            check(!preview.hasBindings(), "VT discovery did not restore material");
            frame.run();
            check(preview.hasBindings(), "Failed to resume after VT discovery");
            preview.beforeSceneTask();
            check(original.getParam("GiIrradiance") == null, "Leaked preview atlas");
            check(Float.valueOf(0.17f).equals(original.getParam("GiBias").getValue()), "Lost user parameter");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            BinaryExporter.getInstance().save(receiver, bytes);
            BinaryImporter importer = BinaryImporter.getInstance();
            importer.setAssetManager(assets);
            Geometry saved = (Geometry) importer.load(bytes.toByteArray());
            check(saved.getMaterial().getParam("GiIrradiance") == null, "Serialized preview atlas");
            frame.run();
            check(preview.hasBindings(), "Failed to resume after save");
            Material next = saved.getMaterial();
            receiver.setMaterial(next);
            frame.run();
            check(original.getParam("GiIrradiance") == null && next.getParam("GiIrradiance") != null,
                    "Material replacement did not move binding");
            receiver.setMobility(Mobility.Static);
            frame.run();
            check(!preview.hasBindings(), "Static receiver retained probe binding");
            receiver.setMobility(Mobility.Dynamic);
            frame.run();
            check(preview.hasBindings(), "Dynamic receiver lost probe binding");
            scene.detachChild(volume);
            frame.run();
            check(!preview.hasBindings() && next.getParam("GiIrradiance") == null, "Removed volume left bindings");
            scene.attachChild(volume);
            scene.updateGeometricState();
            for (int i = 0; i < 100 && !preview.hasBindings(); i++) {
                frame.run();
            }
            check(preview.hasBindings(), "Reattached volume did not bind");
            preview.update(new Node(), null, assets, renderer, Vector3f.ZERO);
            check(next.getParam("GiIrradiance") == null, "Switched scene left bindings");
            System.out.println("GI_PREVIEW_BINDING_PASS stableFrames=60");
        } finally {
            volume.removeFromParent();
            volume.updateGeometricState();
        }
    }
}
