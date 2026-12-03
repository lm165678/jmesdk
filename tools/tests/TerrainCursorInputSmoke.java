package com.jme3.gde.terraineditor;

import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.input.InputManager;
import com.jme3.input.event.MouseMotionEvent;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;

/** Real terrain camera callbacks, no SDK application construction or graphics startup. */
public final class TerrainCursorInputSmoke {
    public static void main(String[] args) throws Exception {
        var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) field.get(null);
        SceneApplication app = (SceneApplication) unsafe.allocateInstance(SceneApplication.class);
        set(app, "inputManager", new InputManager(new com.jme3.input.dummy.DummyMouseInput(),
                new com.jme3.input.dummy.DummyKeyInput(), null, null));
        var singleton = SceneApplication.class.getDeclaredField("application");
        singleton.setAccessible(true);
        Object previous = singleton.get(null);
        singleton.set(null, app);
        try {
            Tool tool = (Tool) unsafe.allocateInstance(Tool.class);
            Controller controller = new Controller();
            controller.setToolController(tool);
            click(controller);
            check(tool.picks == 0, "Single click moved the cursor");
            click(controller);
            check(tool.picks == 1, "Double click did not move the cursor");
            Vector3f cameraBefore = controller.camera().getLocation().clone();
            click(controller);
            controller.onAction("MouseButtonLeft", true, .016f);
            controller.onMouseMotionEvent(new MouseMotionEvent(70, 80, 10, 0, 0, 0));
            controller.onAnalog("MouseAxisX", .02f, .016f);
            check(!cameraBefore.equals(controller.camera().getLocation()), "Drag did not exercise camera rotation");
            controller.update(.016f);
            controller.onAction("MouseButtonLeft", false, .016f);
            controller.update(.016f);
            check(tool.picks == 1, "Drag release moved the cursor in an idle release frame");
            click(controller);
            check(tool.picks == 1, "Drag was retained as the first click");
            click(controller);
            check(tool.picks == 2, "Click pair after dragging did not recover");
            controller.resetInputState();
            click(controller);
            controller.resetInputState();
            click(controller);
            check(tool.picks == 2, "Focus loss retained the first click");
            controller.resetInputState();
            tool.brush = true;
            click(controller);
            click(controller);
            check(tool.picks == 2 && tool.ends > 0, "Brush gesture changed cursor or lost release");
            tool.brush = false;
            controller.resetInputState();
            controller.miss = true;
            click(controller);
            click(controller);
            check(tool.picks == 2, "Missed double click moved the cursor");
            TerrainCursorGesture gate = new TerrainCursorGesture();
            gate.press(0, 10, 10);
            check(!gate.release(10, 10, 10, 5), "First click accepted");
            gate.press(600_000_000L, 10, 10);
            check(!gate.release(600_000_010L, 10, 10, 5), "Slow pair accepted");
            gate.press(600_000_020L, 40, 10);
            check(!gate.release(600_000_030L, 40, 10, 5), "Distant pair accepted");
            System.out.println("TERRAIN_CURSOR_INPUT_PASS double-click rotation idle-release reset brush miss interval distance");
        } finally {
            singleton.set(null, previous);
        }
    }

    private static void click(Controller controller) {
        controller.onAction("MouseButtonLeft", true, .016f);
        controller.update(.016f);
        controller.onAction("MouseButtonLeft", false, .016f);
        controller.update(.016f);
    }

    public static final class Tool extends TerrainToolController {
        int picks;
        int ends;
        boolean brush;
        public Tool() {
            super(null, null, null);
        }
        @Override
        public boolean isTerrainEditButtonEnabled() {
            return brush;
        }
        @Override
        public void setCursorLocation(Vector3f point) {
            picks++;
        }
        @Override
        public void doTerrainEditToolActionEnded() {
            ends++;
        }
        @Override
        public void setPrimary(boolean pressed) {
        }
    }

    private static final class Controller extends TerrainCameraController {
        boolean miss;
        Controller() {
            super(new Camera(640, 480));
            cam.setLocation(new Vector3f(0, 5, 10));
        }
        Camera camera() {
            return cam;
        }
        @Override
        protected void doRotateCamera(Vector3f axis, float amount) {
            // Exercise rotation input without the base class scheduling IDE toolbar UI.
            var rotation = new com.jme3.math.Quaternion().fromAngleAxis(amount, axis);
            cam.setLocation(rotation.mult(cam.getLocation()));
            cam.setRotation(rotation.mult(cam.getRotation()));
        }
        @Override
        protected Vector3f getTerrainCollisionPoint() {
            return miss ? null : new Vector3f(1, 2, 3);
        }
    }

    private static void set(Object target, String name, Object value) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                var field = type.getDeclaredField(name);
                field.setAccessible(true);
                field.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
