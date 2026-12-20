package com.jme3.gde.scenecomposer;

import com.jme3.app.SimpleApplication;
import com.jme3.gde.core.scene.instances.InstanceBatch;
import com.jme3.gde.core.scene.instances.InstanceItems;
import com.jme3.gde.core.scene.instances.InstanceListPanel;
import com.jme3.gde.core.scene.instances.InstanceOptions;
import com.jme3.gde.core.scene.instances.InstanceSceneEdit;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderPath;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.ClusteredInstancedNode;
import com.jme3.scene.instancing.InstancedNode;
import com.jme3.scene.shape.Box;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.util.BufferUtils;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/** Isolated AWT and native OpenGL or -Dviewer.vulkan=true, without the SDK window system. */
public final class InstanceViewerSmoke extends SimpleApplication {
    private final CompletableFuture<Void> done = new CompletableFuture<>();

    private InstanceViewerSmoke() {
        super(new com.jme3.app.state.AppState[0]);
    }

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                var form = new InstanceOptions.Form();
                frame.add(form, java.awt.BorderLayout.NORTH);
                frame.add(new InstanceListPanel());
                frame.pack();
                ((JComboBox<?>) form.getComponent(0)).setSelectedIndex(1);
                if (form.value().mode() != InstanceSceneEdit.Mode.CLUSTERED || form.value().leafCapacity() != 32) {
                    throw new AssertionError("HISM form");
                }
            } catch (java.text.ParseException error) {
                throw new AssertionError(error);
            } finally {
                frame.dispose();
            }
        });
        // The isolated renderer has no physics and needs no Bullet extraction.
        com.jme3.system.JmeSystem.setLowPermissions(true);
        var app = new InstanceViewerSmoke();
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(Boolean.getBoolean("viewer.vulkan") ? AppSettings.VULKAN_13 : AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        settings.setResolution(320, 160);
        settings.setUseInput(false);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
        try {
            app.done.get(45, TimeUnit.SECONDS);
        } finally {
            app.stop(true);
        }
        System.out.println("INSTANCE_VIEWER_PASS native pixels, selection colors + AWT");
    }

    @Override
    public void simpleInitApp() {
    }

    @Override
    public void simpleUpdate(float tpf) {
        if (done.isDone()) {
            return;
        }
        try {
            verify(InstanceSceneEdit.Mode.INSTANCE);
            verify(InstanceSceneEdit.Mode.CLUSTERED);
            done.complete(null);
        } catch (Throwable error) {
            done.completeExceptionally(error);
        }
    }

    private void verify(InstanceSceneEdit.Mode mode) {
        var camera = new Camera(320, 160);
        camera.setFrustumPerspective(45, 2f, .1f, 100);
        camera.setLocation(new Vector3f(0, 0, 5));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        var output = new FrameBuffer(320, 160, 1);
        output.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth));
        output.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.RGBA8));
        var view = new ViewPort("Test", camera);
        view.setRenderPath(RenderPath.Forward);
        view.setOutputFrameBuffer(output);
        view.setClearFlags(true, true, false);
        Node scene = new Node("Root");
        view.attachScene(scene);
        Material material = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        material.setColor("Color", ColorRGBA.Cyan);
        for (int i = -1; i <= 1; i += 2) {
            var geometry = new Geometry("Box", new Box(.45f, .45f, .45f));
            geometry.setLocalTranslation(i * 1.5f, 0, 0);
            geometry.setMaterial(material);
            scene.attachChild(geometry);
        }
        scene.updateGeometricState();
        verifyOutline(view, scene.getChildren());
        InstanceBatch.convert(scene, new InstanceOptions(mode, 8, true));
        InstancedNode owner = (InstancedNode) scene.getChild(0);
        try {
            verifyOutline(view, InstanceItems.children(owner));
            pixels(view, true);
            var left = InstanceItems.children(owner).get(0);
            left.move(-10, 0, 0);
            scene.updateGeometricState();
            pixels(view, false);
            left.move(10, 0, 0);
            scene.updateGeometricState();
            pixels(view, true);
            var remove = InstanceItems.remove(owner, List.of(InstanceItems.children(owner).get(0)), () -> { });
            remove.sceneRedo();
            pixels(view, false);
            remove.sceneUndo();
            pixels(view, true);
            if (owner instanceof ClusteredInstancedNode hism) {
                long count = hism.getHierarchyRebuildCount();
                InstanceItems.configure(hism, new InstanceOptions(mode, 12, true), () -> { }).sceneRedo();
                pixels(view, true);
                if (hism.getHierarchyRebuildCount() <= count) {
                    throw new AssertionError("Tree not rebuilt");
                }
            }
        } finally {
            renderer.setFrameBuffer(null);
            renderer.deleteFrameBuffer(output);
        }
    }

    private void verifyOutline(ViewPort scene, List<Spatial> items) {
        var tools = new ViewPort("Outline", scene.getCamera());
        tools.setRenderPath(RenderPath.Forward);
        tools.setOutputFrameBuffer(scene.getOutputFrameBuffer());
        var outline = new SelectionHighlight(assetManager, tools);
        try {
            for (var selection : List.of(List.of(items.get(0)), items, List.of(items.get(1)))) {
                renderManager.renderViewPort(scene, 0f);
                outline.update(selection);
                renderManager.renderViewPort(tools, 0f);
                var data = BufferUtils.createByteBuffer(320 * 160 * 4);
                renderer.readFrameBufferWithFormat(scene.getOutputFrameBuffer(), data, Image.Format.RGBA8);
                int[] colored = new int[2];
                for (int pixel = 0; pixel < 320 * 160; pixel++) {
                    int r = data.get(pixel * 4) & 255;
                    int g = data.get(pixel * 4 + 1) & 255;
                    int b = data.get(pixel * 4 + 2) & 255;
                    boolean green = g > 200 && r < 100 && b < 150;
                    boolean yellow = r > 180 && g > 70 && b < 100;
                    if (selection.size() > 1 ? green : yellow) {
                        colored[pixel % 320 / 160]++;
                    }
                }
                for (int i = 0; i < 2; i++) {
                    if ((colored[i] > 50) != selection.contains(items.get(i))) {
                        throw new AssertionError("Selection " + selection + " color coverage "
                                + java.util.Arrays.toString(colored));
                    }
                }
            }
        } finally {
            outline.close();
        }
    }

    private void pixels(ViewPort view, boolean both) {
        renderManager.renderViewPort(view, 0f);
        var data = BufferUtils.createByteBuffer(320 * 160 * 4);
        renderer.readFrameBufferWithFormat(view.getOutputFrameBuffer(), data, Image.Format.RGBA8);
        int left = 0;
        int right = 0;
        for (int pixel = 0; pixel < 320 * 160; pixel++) {
            if ((data.get(pixel * 4 + 1) & 255) > 128) {
                if (pixel % 320 < 160) {
                    left++;
                } else {
                    right++;
                }
            }
        }
        if (Math.max(left, right) < 400 || both != (Math.min(left, right) > 400)) {
            throw new AssertionError("Unexpected coverage " + left + "/" + right);
        }
    }
}
