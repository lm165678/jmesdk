package com.jme3.gde.core.util;

import com.jme3.app.AppTask;
import com.jme3.app.LegacyApplication;
import com.jme3.app.SimpleApplication;
import com.jme3.gde.core.properties.SceneExplorerProperty;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderPath;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Box;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.util.BufferUtils;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.undo.UndoableEdit;

/** Exercise real Swing axis events against an isolated scene queue and offscreen renderer. */
public final class TransformDragSmoke extends SimpleApplication {
    private static final CaptureUndo UNDO = new CaptureUndo();
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private final ConcurrentLinkedQueue<AppTask<?>> tasks = new ConcurrentLinkedQueue<>();
    private final Geometry box = new Geometry("Box", new Box(.6f, .5f, .25f));
    private TransformRow row;
    private JTextField axis;
    private int changes;

    public static final class CaptureUndo extends SceneUndoRedoManager {
        private AbstractUndoableSceneEdit edit;
        private int count;

        @Override
        public void addEdit(Object source, UndoableEdit edit) {
            this.edit = (AbstractUndoableSceneEdit) edit;
            count++;
        }
    }

    public static final class TestLookup extends org.openide.util.lookup.ProxyLookup {
        public TestLookup() {
            super(org.openide.util.lookup.Lookups.fixed(UNDO, TransformDragSmoke.class.getClassLoader()),
                    org.openide.util.lookup.Lookups.metaInfServices(TransformDragSmoke.class.getClassLoader()));
        }
    }

    private TransformDragSmoke() {
        super(new com.jme3.app.state.AppState[0]);
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        com.jme3.system.JmeSystem.setLowPermissions(true);
        var app = new TransformDragSmoke();
        var settings = new AppSettings(true);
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
        System.out.println("TRANSFORM_DRAG_PASS");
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
            verify();
            done.complete(null);
        } catch (Throwable failure) {
            done.completeExceptionally(failure);
        }
    }

    private void verify() throws Exception {
        // Bypass the SDK constructor, which would start another renderer.
        var unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        var app = (SceneApplication) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(SceneApplication.class);
        var queue = LegacyApplication.class.getDeclaredField("taskQueue");
        queue.setAccessible(true);
        queue.set(app, tasks);
        var preview = SceneApplication.class.getDeclaredField("vtPreview");
        preview.setAccessible(true);
        var constructor = preview.getType().getDeclaredConstructor();
        constructor.setAccessible(true);
        preview.set(app, constructor.newInstance());
        var request = SceneApplication.class.getDeclaredField("currentSceneRequest");
        request.setAccessible(true);
        request.set(app, new SceneRequest(this, null));
        var singleton = SceneApplication.class.getDeclaredField("application");
        singleton.setAccessible(true);
        check(singleton.get(null) == null, "Expected an isolated JVM");

        var camera = new Camera(320, 160);
        camera.setFrustumPerspective(45, 2f, .1f, 100);
        camera.setLocation(new Vector3f(0, 0, 5));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        var output = new FrameBuffer(320, 160, 1);
        output.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth));
        output.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.RGBA8));
        var view = new ViewPort("Preview", camera);
        view.setRenderPath(RenderPath.Forward);
        view.setOutputFrameBuffer(output);
        view.setClearFlags(true, true, false);
        var material = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        material.setColor("Color", ColorRGBA.Cyan);
        box.setMaterial(material);
        view.attachScene(box);
        singleton.set(null, app);
        try {
            for (String name : new String[]{"Translation", "Rotation", "Scale"}) {
                box.setLocalTranslation(0, 0, 0);
                box.setLocalRotation(new Quaternion());
                box.setLocalScale(1);
                verifyAxis(view, name);
            }
        } finally {
            singleton.set(null, null);
            renderer.setFrameBuffer(null);
            output.dispose();
        }
    }

    private void verifyAxis(ViewPort view, String name) throws Exception {
        var property = new SceneExplorerProperty<Object>(box, name.equals("Rotation") ? Quaternion.class : Vector3f.class,
                "getLocal" + name, "setLocal" + name, (type, key, before, after) -> {
                    if (SceneExplorerProperty.PROP_USER_CHANGE.equals(type)) {
                        changes++;
                    }
                });
        property.setName("Local " + name);
        property.syncValue();
        var axes = TransformRow.class.getDeclaredField("axes");
        axes.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> {
            row = new TransformRow(property, true, ignored -> {});
            try {
                axis = ((JTextField[]) axes.get(row))[1];
            } catch (IllegalAccessException failure) {
                throw new AssertionError(failure);
            }
        });
        int count = UNDO.count;
        int dirty = changes;
        byte[] baseline = pixels(view);
        var original = box.getLocalTransform().clone();
        SwingUtilities.invokeAndWait(() -> {
            mouse(MouseEvent.MOUSE_PRESSED, 0);
            for (int x = 1; x <= 60; x++) {
                mouse(MouseEvent.MOUSE_DRAGGED, x);
            }
        });
        check(tasks.size() == 1, "Coalescing");
        drain();
        property.syncValue();
        check(!Arrays.equals(baseline, pixels(view)), name + " pixels did not change before release");
        check(UNDO.count == count && changes == dirty, "Early edit");
        SwingUtilities.invokeAndWait(() -> {
            mouse(MouseEvent.MOUSE_DRAGGED, 90);
            mouse(MouseEvent.MOUSE_RELEASED, 90);
        });
        drain();
        var end = box.getLocalTransform().clone();
        check(switch (name) {
            case "Translation" -> Math.abs(end.getTranslation().y - .9f) < .00001f;
            case "Scale" -> Math.abs(end.getScale().y - 1.9f) < .00001f;
            default -> Math.abs(end.getRotation().getY() - Math.sqrt(.5)) < .00001f;
        }, "Final value " + end);
        check(UNDO.count == count + 1 && changes == dirty + 1, "Commit count");
        UNDO.edit.sceneUndo();
        check(original.equals(box.getLocalTransform()), "Undo");
        UNDO.edit.sceneRedo();
        check(end.equals(box.getLocalTransform()), "Redo");
        drain();
        dirty = changes;
        for (String cancel : new String[]{"return", "escape", "detach"}) {
            SwingUtilities.invokeAndWait(() -> {
                mouse(MouseEvent.MOUSE_PRESSED, 0);
                mouse(MouseEvent.MOUSE_DRAGGED, -30);
            });
            drain();
            check(!end.equals(box.getLocalTransform()), "Next preview");
            SwingUtilities.invokeAndWait(() -> {
                if (cancel.equals("return")) {
                    mouse(MouseEvent.MOUSE_DRAGGED, 0);
                    mouse(MouseEvent.MOUSE_RELEASED, 0);
                    return;
                }
                if (cancel.equals("detach")) {
                    row.detach();
                } else {
                    axis.getActionMap().get("cancelTransform").actionPerformed(null);
                }
                mouse(MouseEvent.MOUSE_DRAGGED, 15);
                mouse(MouseEvent.MOUSE_RELEASED, 15);
            });
            drain();
            check(end.equals(box.getLocalTransform()) && changes == dirty && UNDO.count == count + 1, "Cancel");
        }
        System.out.println(name + " live pixels, commit, undo/redo, return, Esc and detach OK");
    }

    private void mouse(int event, int offset) {
        axis.dispatchEvent(new MouseEvent(axis, event, 1, MouseEvent.BUTTON1_DOWN_MASK, 5, 5,
                5 + offset, 5, 1, false, event == MouseEvent.MOUSE_DRAGGED ? 0 : 1));
    }

    private void drain() throws Exception {
        while (!tasks.isEmpty()) {
            var task = tasks.remove();
            task.invoke();
            task.get();
        }
        SwingUtilities.invokeAndWait(() -> {});
    }

    private byte[] pixels(ViewPort view) {
        box.updateGeometricState();
        renderManager.renderViewPort(view, 0f);
        var data = BufferUtils.createByteBuffer(320 * 160 * 4);
        renderer.readFrameBufferWithFormat(view.getOutputFrameBuffer(), data, Image.Format.RGBA8);
        byte[] result = new byte[data.capacity()];
        data.rewind().get(result);
        return result;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
