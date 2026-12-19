package com.jme3.gde.scenecomposer;

import com.jme3.collision.CollisionResults;
import com.jme3.gde.scenecomposer.tools.SelectTool;
import com.jme3.gde.core.scene.PreviewPanelsContext;
import com.jme3.input.InputManager;
import com.jme3.input.awt.AwtMouseInput;
import com.jme3.input.controls.MouseButtonTrigger;
import com.jme3.input.dummy.DummyKeyInput;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Sphere;
import java.awt.EventQueue;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;

/** AWT mouse -> engine input queue -> composer action -> ray pick. No SDK startup or key focus. */
public final class ViewportSelectionSmoke extends ComposerCameraController {
    private final Node scene = new Node();
    private final List<List<Spatial>> changes = new ArrayList<>();
    private List<Spatial> selected = List.of();

    private ViewportSelectionSmoke(InputManager input, Camera camera) {
        super(input, camera);
        camera.setFrustumPerspective(45, 1, .1f, 100);
        camera.setLocation(new Vector3f(0, 0, 6));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        for (int i = 0; i < 3; i++) {
            // Identical names must still toggle independently.
            var ball = new Geometry("Gold", new Sphere(12, 16, .45f));
            ball.setLocalTranslation(0, (i - 1) * 1.4f, 0);
            scene.attachChild(ball);
        }
        scene.updateGeometricState();
        input.addRawInputListener(this);
        input.addMapping("MouseButtonLeft", new MouseButtonTrigger(0));
        input.addListener(this, "MouseButtonLeft");
    }

    @Override
    void primaryClick(Vector2f point, boolean pressed, boolean toggle) {
        if (pressed) {
            var collisions = new CollisionResults();
            scene.collideWith(SceneEditTool.pickRay(cam, point), collisions);
            var hit = collisions.getClosestCollision().getGeometry();
            selected = SelectTool.selectionAfterClick(selected, hit, toggle);
            changes.add(selected);
        }
    }

    private void click(JPanel view, Spatial target, boolean control) {
        Vector3f pixel = cam.getScreenCoordinates(target.getWorldTranslation());
        int x = Math.round(pixel.x);
        int y = view.getHeight() - Math.round(pixel.y);
        int mask = InputEvent.BUTTON1_DOWN_MASK | (control ? InputEvent.CTRL_DOWN_MASK : 0);
        view.dispatchEvent(new MouseEvent(view, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                mask, x, y, 1, false, MouseEvent.BUTTON1));
        // Release Ctrl and move before the render frame drains the click.
        view.dispatchEvent(new MouseEvent(view, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(),
                0, x + 1, y, 1, false, MouseEvent.BUTTON1));
    }

    public static void main(String[] args) throws Exception {
        var mouse = (AwtMouseInput) new PreviewPanelsContext().getMouseInput();
        var keys = new DummyKeyInput();
        keys.initialize();
        mouse.initialize();
        InputManager input = new InputManager(mouse, keys, null, null);
        var viewer = new ViewportSelectionSmoke(input, new Camera(400, 400));
        var bottom = viewer.scene.getChild(0);
        var middle = viewer.scene.getChild(1);
        var top = viewer.scene.getChild(2);
        try {
            EventQueue.invokeAndWait(() -> {
                JPanel view = new JPanel();
                view.setSize(400, 400);
                mouse.setInputSource(view);
                EventQueue.invokeLater(() -> {
                    viewer.click(view, middle, false);
                    viewer.click(view, top, true);
                    viewer.click(view, bottom, true);
                    viewer.click(view, middle, true);
                    viewer.click(view, bottom, true);
                    viewer.click(view, top, true);
                    viewer.click(view, bottom, true);
                    viewer.click(view, top, false);
                });
            });
            EventQueue.invokeAndWait(() -> { });
            input.update(1f / 60);
            var expected = List.of(List.of(middle), List.of(top, middle), List.of(bottom, top, middle),
                    List.of(bottom, top), List.of(top), List.of(), List.of(bottom), List.of(top));
            if (!viewer.changes.equals(expected)) {
                throw new AssertionError("Unexpected click sequence " + viewer.changes);
            }
            System.out.println("VIEWPORT_SELECTION_PASS AWT, Ctrl before focus, 3 spheres, toggle, single, 8 clicks in one frame");
        } finally {
            mouse.destroy();
            keys.destroy();
        }
    }
}
