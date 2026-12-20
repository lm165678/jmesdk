package com.jme3.gde.modelimporter;

import com.jme3.app.SimpleApplication;
import com.jme3.gde.core.scene.instances.InstanceOptions;
import com.jme3.gde.core.scene.instances.InstanceSceneEdit;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.RenderManager;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Box;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import java.awt.BorderLayout;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import org.openide.WizardDescriptor;

/** AWT with OpenGL or -Dwizard.vulkan=true. Optional -Dwizard.model=path/to/scene.gltf. */
public final class InstanceWizardSmoke extends SimpleApplication {
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private Preview preview;
    private Path capture;

    private static final class Preview extends ImportPreview {
        Preview(ConcurrentLinkedQueue<Runnable> tasks) {
            super(tasks::add);
        }

        void open(RenderManager manager) {
            startPreview(manager);
        }

        void close() {
            releasePreview();
        }
    }

    private InstanceWizardSmoke() {
        super(new com.jme3.app.state.AppState[0]);
    }

    public static void main(String[] args) throws Exception {
        com.jme3.system.JmeSystem.setLowPermissions(true);
        var app = new InstanceWizardSmoke();
        if (args.length > 0) {
            app.capture = Path.of(args[0]);
        }
        SwingUtilities.invokeAndWait(() -> {
            verifyWizard();
            app.preview = new Preview(app.tasks);
            app.preview.setSize(320, 320);
        });
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(Boolean.getBoolean("wizard.vulkan") ? AppSettings.VULKAN_13 : AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        settings.setUseInput(false);
        settings.setResolution(320, 320);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
        try {
            app.done.get(45, TimeUnit.SECONDS);
        } finally {
            app.stop(true);
        }
        System.out.println("INSTANCE_WIZARD_PASS wizard, lights, orbit, zoom, fit, readback, cleanup");
    }

    private static void verifyWizard() {
        var panel = new ModelImporterWizardPanel4();
        var page = (JPanel) panel.getComponent();
        var options = (JPanel) ((BorderLayout) page.getLayout()).getLayoutComponent(BorderLayout.SOUTH);
        var check = (JCheckBox) options.getComponent(0);
        var form = (InstanceOptions.Form) options.getComponent(1);
        var type = (JComboBox<?>) form.getComponent(0);
        var wizard = new WizardDescriptor(new WizardDescriptor.Panel[]{panel});
        wizard.putProperty("destpath", "Models/Props/");
        wizard.putProperty("mainkey", new com.jme3.asset.ModelKey("props.glb"));
        panel.readSettings(wizard);
        check(!check.isSelected() && !type.isEnabled(), "opt-in default");
        check("ClusteredInstanceNode".equals(type.getItemAt(1)), "shared scene / import label");
        check.doClick();
        type.setSelectedIndex(1);
        ((JSpinner) ((JPanel) form.getComponent(1)).getComponent(1)).setValue(19);
        ((JCheckBox) form.getComponent(2)).setSelected(false);
        try {
            panel.validate();
            panel.storeSettings(wizard);
            var saved = (InstanceOptions) wizard.getProperty("instanceOptions");
            check(saved.mode() == InstanceSceneEdit.Mode.CLUSTERED && saved.leafCapacity() == 19
                    && !saved.cpuCulling(), "wizard HISM settings");
            check.doClick();
            panel.validate();
            panel.storeSettings(wizard);
            check(wizard.getProperty("instanceOptions") == null, "fresh options after toggle");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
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
            preview.open(renderManager);
            preview.getViewPort().setBackgroundColor(new ColorRGBA(.6f, .1f, .02f, 1f));
            Geometry box = new Geometry("Offset", new Box(.007f, .006f, .004f));
            box.setLocalTranslation(78, -35, 20);
            var material = new Material(assetManager, "Common/MatDefs/Light/Lighting.j3md");
            material.setBoolean("UseMaterialColors", true);
            material.setColor("Diffuse", ColorRGBA.White);
            material.setColor("Ambient", ColorRGBA.White);
            box.setMaterial(material);
            preview.showModel(box);
            drain();
            var camera = preview.getCamera();
            check(preview.getRootNode().getLocalLightList().size() == 3 && box.getLocalLightList().size() == 0,
                    "preview light ownership");
            var focus = box.getWorldTranslation();
            float distance = camera.getLocation().distance(focus);
            var direction = camera.getDirection().clone();
            check(distance < .05f && distance > .01f, "small offset object fit");
            SwingUtilities.invokeAndWait(() -> {
                preview.dispatchEvent(new MouseEvent(preview, MouseEvent.MOUSE_PRESSED, 1, 0, 20, 20,
                        1, false, MouseEvent.BUTTON1));
                preview.dispatchEvent(new MouseEvent(preview, MouseEvent.MOUSE_DRAGGED, 2,
                        MouseEvent.BUTTON1_DOWN_MASK, 100, 50, 0, false));
                preview.dispatchEvent(new MouseWheelEvent(preview, MouseEvent.MOUSE_WHEEL, 3,
                        0, 100, 50, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -3));
            });
            drain();
            check(direction.dot(camera.getDirection()) < .95f, "drag rotation");
            check(camera.getLocation().distance(focus) < distance * .8f, "wheel zoom");
            direction = camera.getDirection().clone();
            SwingUtilities.invokeAndWait(preview::fit);
            drain();
            check(Math.abs(camera.getLocation().distance(focus) - distance) < .00002f
                    && direction.dot(camera.getDirection()) > .999f, "fit keeps orientation");
            BufferedImage image = paintPreview(capture);
            int background = image.getRGB(0, 0);
            check(((background >> 16) & 255) > (background & 255) + 60, "RGBA channel order");
            check((image.getRGB(160, 160) & 255) > (image.getRGB(0, 0) & 255) + 12, "lit model pixels");
            check(image.getRGB(160, 160) != image.getRGB(160, 70), "clipped planar detail");
            var pbr = new Material(assetManager, "Common/MatDefs/Light/PBRLighting.j3md");
            pbr.setColor("BaseColor", ColorRGBA.White);
            pbr.setFloat("Metallic", 0f);
            pbr.setFloat("Roughness", .7f);
            box.setMaterial(pbr);
            preview.showModel(box);
            drain();
            image = paintPreview(capture == null ? null : capture.resolveSibling("pbr.png"));
            check((image.getRGB(160, 160) & 255) > 55, "PBR lighting");
            renderer.setFrameBuffer(null);
            preview.close();
            preview.open(renderManager);
            preview.showModel(box);
            drain();
            check(preview.getRootNode().getLocalLightList().size() == 3, "no light duplication");
            if (System.getProperty("wizard.model") != null) {
                Path path = Path.of(System.getProperty("wizard.model")).toAbsolutePath();
                assetManager.registerLocator(path.getParent().toString(), com.jme3.asset.plugins.FileLocator.class);
                var model = assetManager.loadModel(path.getFileName().toString());
                var cull = model.getLocalCullHint();
                preview.showModel(model);
                drain();
                check(model.getParent() == null && model.getLocalCullHint() == cull, "preview isolation");
                image = paintPreview(capture == null ? null : capture.resolveSibling("model.png"));
                check(image.getRGB(160, 160) != image.getRGB(0, 0), "model preview center");
                renderer.setFrameBuffer(null);
            }
            preview.close();
            check(preview.getViewPort() == null, "release");
            done.complete(null);
        } catch (Throwable error) {
            renderer.setFrameBuffer(null);
            preview.close();
            done.completeExceptionally(error);
        }
    }

    private BufferedImage paintPreview(Path output) throws Exception {
        renderManager.renderViewPort(preview.getViewPort(), 0f);
        BufferedImage image = new BufferedImage(320, 320, BufferedImage.TYPE_INT_RGB);
        SwingUtilities.invokeAndWait(() -> {
            var graphics = image.createGraphics();
            try {
                preview.paint(graphics);
            } finally {
                graphics.dispose();
            }
        });
        if (output != null) {
            javax.imageio.ImageIO.write(image, "png", output.toFile());
        }
        return image;
    }

    private void drain() {
        while (!tasks.isEmpty()) {
            tasks.remove().run();
        }
    }

    private static void check(boolean value, String reason) {
        if (!value) {
            throw new AssertionError(reason);
        }
    }
}
