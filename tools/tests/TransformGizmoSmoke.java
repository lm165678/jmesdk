package com.jme3.gde.scenecomposer.tools;

import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.sceneexplorer.SceneExplorerTopComponent;
import com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeDirectionalLight;
import com.jme3.gde.core.sceneexplorer.nodes.JmeNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeSpatialChildren;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.gde.scenecomposer.SceneComposerToolController;
import com.jme3.gde.scenecomposer.SceneComposerTopComponent;
import com.jme3.gde.scenecomposer.SceneEditTool;
import com.jme3.gde.scenecomposer.tools.shortcuts.ShortcutManager;
import com.jme3.input.KeyInput;
import com.jme3.input.event.KeyInputEvent;
import com.jme3.light.DirectionalLight;
import com.jme3.light.Light;
import com.jme3.light.LightProbe;
import com.jme3.light.OrientedBoxProbeArea;
import com.jme3.light.PointLight;
import com.jme3.light.SpotLight;
import com.jme3.math.Transform;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.renderer.Caps;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.netbeans.core.startup.preferences.PreferencesProviderImpl;
import org.openide.util.svg.SVGLoaderImpl;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Angle and native AWT regressions for the editor's transform handles. */
public final class TransformGizmoSmoke {
    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            verifyDrag();
            verifyRotationDrag();
            verifySkySelection();
            verifyAwt();
            System.out.println("TRANSFORM_GIZMO_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(TransformGizmoSmoke.class.getClassLoader(), new SVGLoaderImpl(),
                    new PreferencesProviderImpl(), new org.netbeans.modules.openide.util.NbMutexEventProvider(),
                    new PickManager(), new ShortcutManager(), new SceneUndoRedoManager()));
        }
    }

    private static void verifyDrag() {
        Camera camera = new Camera(800, 600);
        camera.setFrustumPerspective(45, 800f / 600f, .1f, 200);
        Vector2f press = new Vector2f(400, 300);
        Vector2f up = press.add(new Vector2f(0, 36));
        for (int side : new int[]{-1, 1}) {
            camera.setLocation(new Vector3f(side * 10, 0, 0));
            camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
            var drag = new AxisTranslationDrag(camera, Vector3f.ZERO, Vector3f.UNIT_X, press);
            check(drag.translation(press).equals(Vector3f.ZERO), "Press moved the object");
            Vector3f delta = drag.translation(up);
            check(delta.x * -side > .45f && delta.y == 0 && delta.z == 0, "End-on axis locked: " + delta);
            check(drag.translation(press.add(new Vector2f(0, -36))).add(delta).length() < .001f,
                    "Reversing drag did not return");
        }
        camera.setLocation(new Vector3f(10, 0, .2f));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        var near = new AxisTranslationDrag(camera, Vector3f.ZERO, Vector3f.UNIT_X, press);
        check(near.translation(up).x < -.45f && near.translation(up).length() < .6f, "Near end-on gain");
        camera.setLocation(new Vector3f(0, 0, 10));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        Vector3f diagonal = new Vector3f(1, 1, 0).normalizeLocal();
        var oblique = new AxisTranslationDrag(camera, Vector3f.ZERO, diagonal, press);
        var screen = camera.getScreenCoordinates(diagonal).subtractLocal(camera.getScreenCoordinates(Vector3f.ZERO));
        Vector3f delta = oblique.translation(press.add(new Vector2f(screen.x, screen.y)));
        check(delta.distance(diagonal) < .001f, "Drag did not follow the rotated local axis");
        camera.setParallelProjection(true);
        camera.setFrustum(.1f, 200f, -8f, 8f, 6f, -6f);
        var ortho = new AxisTranslationDrag(camera, Vector3f.ZERO, Vector3f.UNIT_Z, press);
        check(Math.abs(ortho.translation(up).z + .72f) < .001f, "Orthographic depth movement");
        System.out.println("AXIS_DRAG_PASS");
        camera.setParallelProjection(false);
        camera.setFrustumPerspective(45f, 800f / 600f, .1f, 200f);
        for (float side : new float[]{-10f, 10f}) {
            camera.setLocation(new Vector3f(side, 0f, .1f));
            camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
            var scale = AxisTranslationDrag.forScale(camera, Vector3f.ZERO, Vector3f.UNIT_X, press);
            check(scale.distance(press) == 0f && scale.distance(up) > .45f, "End-on scale did not increase");
            check(Math.abs(scale.distance(up) + scale.distance(press.add(new Vector2f(0f, -36f)))) < .001f,
                    "End-on scale was not reversible");
        }
        for (float offset : new float[]{-0.02f, 0f, .02f}) {
            camera.setLocation(new Vector3f(10f, 0f, offset));
            camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
            var plane = new PlaneTranslationDrag(camera, Vector3f.ZERO,
                    Vector3f.UNIT_Z, Vector3f.UNIT_X, press);
            check(plane.translation(press).lengthSquared() == 0f, "Plane press changed position");
            Vector3f vertical = plane.translation(up);
            Vector3f across = plane.translation(press.add(new Vector2f(36f, 0f)));
            check(vertical.y > .45f && vertical.length() < .6f, "Edge-on plane vertical gain " + vertical);
            check(Math.abs(across.x) > .45f && across.length() < .6f
                    && across.z == 0f, "Edge-on plane horizontal gain " + across);
        }
        camera.setLocation(new Vector3f(0f, 0f, 10f));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        var faceOn = new PlaneTranslationDrag(camera, Vector3f.ZERO,
                Vector3f.UNIT_Z, Vector3f.UNIT_X, press);
        Vector3f expected = new Vector3f(.7f, .4f, 0f);
        Vector3f projected = camera.getScreenCoordinates(expected);
        check(faceOn.translation(new Vector2f(projected.x, projected.y)).distance(expected) < .001f,
                "Face-on plane did not match the pointer");
        System.out.println("PLANE_DRAG_AND_AXIS_SCALE_PASS");
    }

    private static void verifyRotationDrag() {
        Camera camera = new Camera(800, 600);
        camera.setFrustumPerspective(45, 800f / 600f, .1f, 200);
        for (boolean orthographic : new boolean[]{false, true}) {
            if (orthographic) {
                camera.setParallelProjection(true);
                camera.setFrustum(.1f, 200f, -8f, 8f, 6f, -6f);
            }
            for (float depth : new float[]{0f, .03f, -.03f}) {
                camera.setLocation(new Vector3f(12f, 0f, depth));
                camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
                var press = screen(camera, Vector3f.UNIT_Y.mult(.5f));
                var rotation = new AxisRotationDrag(camera, Vector3f.ZERO, Vector3f.UNIT_Z, 1f, press);
                check(rotation.update(press) == 0f, "Collapsed ring moved on press");
                float first = rotation.update(press.add(new Vector2f(0f, 35f)));
                float second = rotation.update(press.add(new Vector2f(0f, 70f)));
                check(first > .2f && first < 1.5f && Math.abs(second - 2f * first) < .001f,
                        "Edge-on rotation reversed or jumped: " + first + ", " + second);
                check(Math.abs(rotation.update(press)) < .001f, "Undoing pointer motion did not return to zero");
            }
        }
        camera.setParallelProjection(false);
        camera.setFrustumPerspective(45, 800f / 600f, .1f, 200);
        camera.setLocation(new Vector3f(0f, 0f, 12f));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        var rotation = new AxisRotationDrag(camera, Vector3f.ZERO, Vector3f.UNIT_Z, 1f,
                screen(camera, Vector3f.UNIT_X));
        for (int index = 1; index <= 16; index++) {
            float angle = index * com.jme3.math.FastMath.PI / 6f;
            Vector3f pointer = new Vector3f((float) Math.cos(angle), (float) Math.sin(angle), 0f);
            check(Math.abs(rotation.update(screen(camera, pointer)) - angle) < .001f,
                    "Face-on ring failed to wrap across a full turn");
        }
        float before = rotation.update(screen(camera, Vector3f.ZERO));
        float after = rotation.update(screen(camera, Vector3f.UNIT_X));
        check(Math.abs(after - before) < .001f, "Passing through the pivot added a half-turn");
        System.out.println("EDGE_ON_ROTATION_DRAG_PASS");
    }

    private static Vector2f screen(Camera camera, Vector3f world) {
        var projected = camera.getScreenCoordinates(world);
        return new Vector2f(projected.x, projected.y);
    }

    private static void verifyRotationHandle(Camera camera, SceneComposerToolController controller,
            JmeNode explorer, java.lang.reflect.Field toolField, java.lang.reflect.Field markerField) throws Exception {
        camera.setLocation(new Vector3f(15f, 0f, .05f));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        controller.doKeyPressed(new KeyInputEvent(KeyInput.KEY_E, '\0', true, false));
        var rotate = (RotateTool) toolField.get(controller);
        var marker = (Node) markerField.get(rotate);
        marker.getParent().updateGeometricState();
        var ring = marker.getChild("circleXY");
        var press = screen(camera, ring.localToWorld(new Vector3f((float) Math.sqrt(3), 1f, 0f), null));
        var spatial = controller.getSelectedSpatial();
        var before = spatial.getLocalRotation().clone();
        rotate.actionPrimary(press, true, explorer, null);
        check(rotate.getDragDegrees() == 0f, "Collapsed blue ring could not be grabbed");
        rotate.draggedPrimary(press.add(new Vector2f(0f, 26f)), true, explorer, null);
        float first = rotate.getDragDegrees();
        rotate.draggedPrimary(press.add(new Vector2f(0f, 52f)), true, explorer, null);
        float second = rotate.getDragDegrees();
        check(Math.abs(first) > 8f && Math.abs(second - 2f * first) < .1f,
                "Collapsed blue ring changed direction: " + first + ", " + second);
        var expected = before.mult(new com.jme3.math.Quaternion().fromAngleAxis(
                second * com.jme3.math.FastMath.DEG_TO_RAD, Vector3f.UNIT_Z));
        check(Math.abs(spatial.getLocalRotation().dot(expected)) > .9999f,
                "The blue ring changed the wrong axis");
        rotate.actionSecondary(press, true, explorer, null);
        check(spatial.getLocalRotation().equals(before) && Float.isNaN(rotate.getDragDegrees()),
                "Right-click did not cancel the edge-on rotation");
        controller.doKeyPressed(new KeyInputEvent(KeyInput.KEY_E, '\0', false, false));
        System.out.println("GIZMO_EDGE_ON_ROTATION_AWT_PASS");
    }

    private static void verifySkySelection() {
        var camera = new Camera(800, 600);
        camera.setFrustumPerspective(45f, 4f / 3f, .01f, 500f);
        camera.setLocation(new Vector3f(0f, 0f, 10f));
        camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        Node scene = new Node("Sky picking fixture");
        Geometry model = new Geometry("Visible model", new Box(1f, 1f, 1f));
        Geometry sky = new Geometry("Sky", new Box(2f, 2f, 2f));
        sky.setQueueBucket(com.jme3.renderer.queue.RenderQueue.Bucket.Sky);
        sky.setLocalTranslation(0f, 0f, 5f);
        Node hidden = new Node("Hidden parent");
        hidden.setCullHint(Spatial.CullHint.Always);
        Geometry hiddenMesh = new Geometry("Hidden model", new Box(1f, 1f, 1f));
        hiddenMesh.setCullHint(Spatial.CullHint.Never);
        hidden.setLocalTranslation(0f, 0f, 3f);
        hidden.attachChild(hiddenMesh);
        scene.attachChild(model);
        scene.attachChild(sky);
        scene.attachChild(hidden);
        scene.updateGeometricState();
        var explorer = new JmeNode(scene, new JmeSpatialChildren(scene));
        var center = new Vector2f(400f, 300f);
        check(SceneEditTool.pickWorldSpatial(camera, center, explorer) == model,
                "Sky or a hidden subtree stole the visible model hit");
        scene.detachChild(model);
        scene.updateGeometricState();
        check(SceneEditTool.pickWorldSpatial(camera, center, explorer) == null,
                "An empty view selected the background Sky");
        System.out.println("VIEWPORT_SKIP_SKY_SELECTION_PASS");
    }

    private static void verifyAwt() throws Exception {
        SceneApplication app = SceneApplication.getApplication();
        JFrame[] window = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                window[0] = new JFrame("Transform gizmo smoke");
                window[0].setUndecorated(true);
                window[0].setFocusableWindowState(false);
                window[0].add(app.getMainPanel());
                window[0].setSize(800, 600);
                window[0].setLocation(-10000, -10000);
                window[0].setVisible(true);
            });
            var root = new Node("Test scene");
            app.enqueue(() -> {
                var toggle = SceneApplication.class.getDeclaredMethod("setEditorHelpersVisibleInThread", boolean.class);
                toggle.setAccessible(true);
                boolean toolsEnabled = app.getEditorToolsView().isEnabled();
                boolean overlayEnabled = app.getOverlayView().isEnabled();
                toggle.invoke(app, false);
                check(!app.getEditorToolsView().isEnabled() && !app.getOverlayView().isEnabled(),
                        "G left a helper viewport enabled");
                toggle.invoke(app, true);
                check(app.getEditorToolsView().isEnabled() == toolsEnabled
                        && app.getOverlayView().isEnabled() == overlayEnabled, "G did not restore viewports");
                var startType = Class.forName("com.jme3.gde.scenecomposer.gizmo.StartGizmo");
                var create = startType.getDeclaredMethod("create", com.jme3.asset.AssetManager.class, com.jme3.scene.Start.class);
                create.setAccessible(true);
                Node start = (Node) create.invoke(null, app.getAssetManager(), new com.jme3.scene.Start());
                check(start.getChild("Start camera") != null, "Missing camera icon");
                Node axes = (Node) start.getChild("Start axes");
                for (String name : new String[]{"Forward", "Up"}) {
                    Node arrow = (Node) axes.getChild(name);
                    check(arrow.getChild("shaft") instanceof Geometry && arrow.getChild("tip") instanceof Geometry,
                            "Start arrow is not solid: " + name);
                    var expected = name.equals("Forward") ? com.jme3.math.ColorRGBA.Cyan : com.jme3.math.ColorRGBA.Green;
                    check(expected.equals(((Geometry) arrow.getChild("shaft")).getMaterial().getParam("Color").getValue()),
                            "Start axis color changed");
                }
                System.out.println("EDITOR_HELPER_VISIBILITY_AND_START_PASS");
                return null;
            }).get(30, TimeUnit.SECONDS);
            if (Boolean.getBoolean("jme.test.helpersOnly")) {
                return;
            }
            var branch = new Node("Model");
            var pivot = new Geometry("Selected test pivot", new Box(1, 1, 1));
            var survivor = new Geometry("Another selected model", new Box(1, 1, 1));
            var explorer = new JmeNode(root, new JmeSpatialChildren(root));
            var controller = app.enqueue(() -> {
                check(app.getRenderer().getCaps().contains(Caps.OpenGL33), "No OpenGL 3.3 context");
                root.attachChild(branch);
                branch.attachChild(pivot);
                root.attachChild(survivor);
                root.updateGeometricState();
                var tools = new SceneComposerToolController(new Node("Test tools"), app.getAssetManager(), explorer) {
                    @Override
                    public void setNeedsSave(boolean needsSave) {
                        // This fixture has no scene file.
                    }
                };
                tools.doSetShowSelection(true);
                tools.doUpdateSelection(pivot);
                tools.createOnTopToolNode();
                return tools;
            }).get(30, TimeUnit.SECONDS);
            com.jme3.gde.scenecomposer.FastInstanceViewportSmoke.verifyToggle(app, controller, root, pivot);
            var toolField = SceneComposerToolController.class.getDeclaredField("editTool");
            toolField.setAccessible(true);
            var markerField = SceneEditTool.class.getDeclaredField("axisMarker");
            markerField.setAccessible(true);
            var pickType = SceneEditTool.class.getDeclaredField("axisPickType");
            pickType.setAccessible(true);
            var pick = SceneEditTool.class.getDeclaredMethod("pickAxisMarker", Camera.class, Vector2f.class,
                    pickType.getType());
            pick.setAccessible(true);
            app.enqueue(() -> {
                Camera camera = app.getOverlayView().getCamera();
                camera.setParallelProjection(false);
                camera.setFrustumPerspective(45f, (float) camera.getWidth() / camera.getHeight(), .1f, 350f);
                com.jme3.gde.scenecomposer.FastInstanceViewportSmoke.verify(
                        app.getAssetManager(), controller, camera, root, pivot);
                for (int key : new int[]{KeyInput.KEY_Q, KeyInput.KEY_W, KeyInput.KEY_E, KeyInput.KEY_R}) {
                    camera.setLocation(new Vector3f(0, 0, 15));
                    camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
                    controller.doKeyPressed(new KeyInputEvent(key, '\0', true, false));
                    var tool = (SceneEditTool) toolField.get(controller);
                    var marker = (Node) markerField.get(tool);
                    check(tool.getCamera() == camera, "Tool had no viewport camera before mouse event");
                    check(Math.abs(screenRadius(camera, marker, app.getMainPanel().getHeight()) - 80) < 1f,
                            "Initial screen size after switch " + key);
                    if (key == KeyInput.KEY_Q || key == KeyInput.KEY_W) {
                        check(marker.getChild("coneX") != null && marker.getChild("coneY") != null
                                && marker.getChild("coneZ") != null, "Missing axis arrowheads in mode " + key);
                    }
                    if (key != KeyInput.KEY_Q) {
                        marker.getParent().updateGeometricState();
                        var center = camera.getScreenCoordinates(marker.getWorldTranslation());
                        float pixels = (float) camera.getHeight() / app.getMainPanel().getHeight();
                        boolean rotate = key == KeyInput.KEY_E;
                        var nearby = new Vector2f(center.x + (rotate ? 60 : 55) * pixels,
                                center.y + (rotate ? 60 : -5) * pixels);
                        var expected = rotate ? new Vector3f(1, 1, 0) : Vector3f.UNIT_X;
                        Object hit = pick.invoke(tool, camera, nearby, pickType.get(tool));
                        check(expected.equals(hit), "Missed a pointer next to handle " + key + ": " + hit);
                    }
                    camera.setLocation(new Vector3f(0, 0, 30));
                    controller.update(0);
                    check(Math.abs(screenRadius(camera, marker, app.getMainPanel().getHeight()) - 80) < 1f,
                            "Camera motion without pointer input " + key);
                    controller.doKeyPressed(new KeyInputEvent(key, '\0', false, false));
                }
                verifyRotationHandle(camera, controller, explorer, toolField, markerField);
                camera.setLocation(new Vector3f(15, 0, .25f));
                camera.lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
                controller.doKeyPressed(new KeyInputEvent(KeyInput.KEY_R, '\0', true, false));
                var scale = (ScaleTool) toolField.get(controller);
                var scaleMarker = (Node) markerField.get(scale);
                scaleMarker.getParent().updateGeometricState();
                var box = camera.getScreenCoordinates(scaleMarker.getChild("boxX").getWorldTranslation());
                var scalePress = new Vector2f(box.x, box.y);
                var startScale = pivot.getLocalScale().clone();
                scale.actionPrimary(scalePress, true, explorer, null);
                scale.draggedPrimary(scalePress.add(new Vector2f(0, 25)), true, explorer, null);
                scale.mouseMoved(scalePress, explorer, null);
                scale.draggedPrimary(scalePress.add(new Vector2f(0, 50)), true, explorer, null);
                var enlarged = pivot.getLocalScale();
                check(enlarged.x > startScale.x + .4f && enlarged.y == startScale.y && enlarged.z == startScale.z,
                        "Near end-on drag did not scale the red handle: " + enlarged);
                scale.actionSecondary(scalePress, true, explorer, null);
                check(pivot.getLocalScale().equals(startScale), "Right-click did not cancel scale");
                controller.doKeyPressed(new KeyInputEvent(KeyInput.KEY_R, '\0', false, false));
                controller.doKeyPressed(new KeyInputEvent(KeyInput.KEY_W, '\0', true, false));
                var move = (MoveTool) toolField.get(controller);
                var moveMarker = (Node) markerField.get(move);
                moveMarker.getParent().updateGeometricState();
                var cone = camera.getScreenCoordinates(moveMarker.getChild("coneX").getWorldTranslation());
                var press = new Vector2f(cone.x, cone.y);
                move.actionPrimary(press, true, explorer, null);
                move.draggedPrimary(press.add(new Vector2f(0, 30)), true, explorer, null);
                move.mouseMoved(press, explorer, null);
                move.draggedPrimary(press.add(new Vector2f(0, 50)), true, explorer, null);
                var position = pivot.getLocalTranslation().clone();
                check(position.x < -.8f && position.y == 0f && position.z == 0f,
                        "Near end-on pointer motion did not move along the red handle: " + position);
                var oldTool = (SceneEditTool) toolField.get(controller);
                var oldMarker = (Node) markerField.get(oldTool);
                check(controller.getSelectionShape() != null, "Selection wireframe was never created");
                controller.setSelectedSpatials(List.of(pivot, survivor));
                branch.removeFromParent();
                controller.update(0);
                check(pivot.getLocalTranslation().equals(position), "Deletion rolled back a detached model");
                check(controller.getSelectedSpatial() == survivor, "Removing a selected child lost its surviving peer");
                check(controller.getSelectedSpatials().equals(List.of(survivor)), "Removed descendants remained selected");
                check(oldMarker.getParent() == null, "Old gesture marker was still attached");
                survivor.removeFromParent();
                controller.update(0);
                var idleTool = (SceneEditTool) toolField.get(controller);
                var idleMarker = (Node) markerField.get(idleTool);
                check(controller.getSelectedSpatial() == null && controller.getSelectedSpatials().isEmpty(),
                        "Detached model remained a transform target");
                check(controller.getSelectionShape() == null, "Selection wireframe remained after deletion");
                check(idleMarker.getCullHint() == Spatial.CullHint.Always, "Handles remained visible with no selection");
                controller.doEditToolDraggedPrimary(press, true, camera);
                controller.doEditToolActivatedPrimary(press, false, camera);
                controller.doUpdateSelection(pivot);
                check(controller.getSelectedSpatial() == null, "Queued selection resurrected a removed model");
                root.attachChild(branch);
                controller.update(0);
                check(controller.getSelectedSpatial() == null, "Restoration resurrected the stale selection");
                controller.doUpdateSelection(pivot);
                controller.update(0);
                check(idleMarker.getLocalCullHint() == Spatial.CullHint.Inherit, "Handles failed to return on reselection");
                var empty = new Vector2f(0, 0);
                controller.doEditToolActivatedPrimary(empty, true, camera);
                check(controller.getSelectedSpatial() == pivot, "Empty press deselected before click release");
                var finishClick = SceneComposerToolController.class.getDeclaredMethod("finishSelectionClick");
                finishClick.setAccessible(true);
                finishClick.invoke(controller);
                controller.doEditToolActivatedPrimary(empty, false, camera);
                check(controller.getSelectedSpatial() == null && controller.getSelectionShape() == null,
                        "Clicking empty space did not clear the active selection");
                com.jme3.gde.scenecomposer.SelectionOutlineSmoke.verify(app);
                com.jme3.gde.scenecomposer.SelectionOutlineSmoke.verifySpotProperties();
                return null;
            }).get(30, TimeUnit.SECONDS);
            verifyMarkerCreationWithDirtyParent(app, controller, root);
            verifyAddedLights(app, controller, explorer, root, toolField, markerField);
            System.out.println("GIZMO_KEYBOARD_AWT_PASS");
            System.out.println("GIZMO_DELETE_AWT_PASS");
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (window[0] != null) {
                    window[0].dispose();
                }
            });
            app.stop();
        }
    }

    private static void verifyMarkerCreationWithDirtyParent(SceneApplication app, SceneComposerToolController controller,
            Node root) throws Exception {
        var parentField = SceneComposerToolController.class.getDeclaredField("nonSpatialMarkersNode");
        parentField.setAccessible(true);
        var createMarker = SceneComposerToolController.class.getDeclaredMethod("getOrCreateMarker", AbstractSceneExplorerNode.class);
        createMarker.setAccessible(true);
        var light = new DirectionalLight();
        var node = new JmeDirectionalLight(root, light);
        app.enqueue(() -> {
            root.addLight(light);
            var parent = (Node) parentField.get(controller);
            // Marker creation can run before the tools root processes inherited lights.
            parent.addLight(light);
            parent.removeLight(light);
            try {
                var marker = (Spatial) createMarker.invoke(controller, node);
                check(marker != null && marker.getParent() == parent, "Created light marker was not attached");
            } finally {
                root.removeLight(light);
            }
            return null;
        }).get(15, TimeUnit.SECONDS);
        System.out.println("GIZMO_DIRTY_PARENT_LIGHT_PASS");
    }

    private static void verifyAddedLights(SceneApplication app, SceneComposerToolController controller,
            JmeNode explorerRoot, Node root, java.lang.reflect.Field toolField,
            java.lang.reflect.Field markerField) throws Exception {
        var composerType = SceneComposerTopComponent.class;
        var controllerField = composerType.getDeclaredField("toolController");
        controllerField.setAccessible(true);
        var requestField = composerType.getDeclaredField("currentRequest");
        requestField.setAccessible(true);
        var listenerField = composerType.getDeclaredField("explorerSelectionListener");
        listenerField.setAccessible(true);
        var listener = new java.beans.PropertyChangeListener[1];
        var explorerRef = new java.util.concurrent.atomic.AtomicReference<SceneExplorerTopComponent>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                var explorer = SceneExplorerTopComponent.findInstance();
                explorerRef.set(explorer);
                var composer = new SceneComposerTopComponent();
                var request = new SceneRequest(composer, explorerRoot, null);
                request.setDisplayed(true);
                requestField.set(composer, request);
                controllerField.set(composer, controller);
                listener[0] = (java.beans.PropertyChangeListener) listenerField.get(composer);
                explorer.getExplorerManager().setRootContext(explorerRoot);
                explorer.getExplorerManager().addPropertyChangeListener(listener[0]);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        });
        var explorer = explorerRef.get();
        var location = new Vector3f(3, 2, -4);
        try {
            var sphere = new LightProbe();
            sphere.setPosition(location.clone());
            sphere.getArea().setRadius(3f);
            var box = new LightProbe();
            box.setAreaType(LightProbe.AreaType.OrientedBox);
            box.setPosition(location.clone());
            ((OrientedBoxProbeArea) box.getArea()).setExtent(new Vector3f(2, 3, 4));
            for (Light light : List.of(new DirectionalLight(), new PointLight(location),
                    new SpotLight(location, Vector3f.UNIT_Z), sphere, box)) {
                app.enqueue(() -> {
                    root.addLight(light);
                    return null;
                }).get(15, TimeUnit.SECONDS);
                SwingUtilities.invokeAndWait(() -> {
                    check(!app.getMainPanel().isFocusOwner(), "Regression requires an unfocused viewport");
                    explorerRoot.refresh(true);
                    explorer.selectAddedObject(explorerRoot, light);
                    var selection = explorer.getExplorerManager().getSelectedNodes();
                    check(selection.length == 1 && selection[0].getLookup().lookup(Light.class) == light,
                            "New light was not selected in the Explorer: " + light.getType());
                });
                app.enqueue(() -> null).get(15, TimeUnit.SECONDS);
                SwingUtilities.invokeAndWait(() -> {});
                app.enqueue(() -> {
                    var selected = controller.getSelectedSpatial();
                    var marker = (Node) markerField.get(toolField.get(controller));
                    check(selected != null && marker.getLocalCullHint() == Spatial.CullHint.Inherit,
                            "Selected light requires a second click or pointer event: " + light.getType());
                    String gizmo = light instanceof LightProbe ? "LightProbeGizmo" : light.getType() + "LightGizmo";
                    check(selected.getClass().getSimpleName().equals(gizmo),
                            "Previous transform target survived selection of " + light.getType());
                    check(marker.getLocalTranslation().equals(selected.getWorldTranslation()), "Wrong handle pivot");
                    if (light instanceof PointLight || light instanceof SpotLight || light instanceof LightProbe) {
                        check(location.equals(marker.getLocalTranslation()), "Handle did not use the drop position");
                    }
                    return null;
                }).get(15, TimeUnit.SECONDS);
                if (light instanceof PointLight || light instanceof SpotLight || light instanceof LightProbe) {
                    verifyLightDrag(app, controller, explorerRoot, toolField, markerField, light);
                }
                if (light instanceof LightProbe probe) {
                    verifyProbeAreaDrag(app, controller, explorerRoot, toolField, markerField, probe, KeyInput.KEY_R);
                    if (probe.getArea() instanceof OrientedBoxProbeArea) {
                        verifyProbeAreaDrag(app, controller, explorerRoot, toolField, markerField, probe, KeyInput.KEY_E);
                    }
                }
            }
        } finally {
            SwingUtilities.invokeAndWait(() ->
                    explorer.getExplorerManager().removePropertyChangeListener(listener[0]));
        }
        System.out.println("GIZMO_ADDED_LIGHT_SELECTION_PASS");
    }

    private static void verifyLightDrag(SceneApplication app, SceneComposerToolController controller,
            JmeNode explorer, java.lang.reflect.Field toolField, java.lang.reflect.Field markerField,
            Light light) throws Exception {
        Vector3f start = lightPosition(light).clone();
        Vector3f moved = app.enqueue(() -> {
            Camera camera = app.getOverlayView().getCamera();
            camera.setLocation(start.add(0, 0, 15));
            camera.lookAt(start, Vector3f.UNIT_Y);
            if (light instanceof LightProbe probe) {
                var center = screen(camera, start);
                var hit = controller.pickReflectionProbe(camera, center, Float.POSITIVE_INFINITY);
                check(hit != null && hit.getLightProbe() == probe, "Clicking the probe center missed it");
                check(controller.pickReflectionProbe(camera, center, 1f) == null,
                        "Probe intercepted a click through nearer scene geometry");
                var outsideIcon = screen(camera, start.add(-2f, 0, 0));
                check(controller.pickReflectionProbe(camera, outsideIcon, Float.POSITIVE_INFINITY) == null,
                        "Probe influence volume intercepted a click outside its icon");
                var toggle = SceneApplication.class.getDeclaredMethod("setEditorHelpersVisibleInThread", boolean.class);
                toggle.setAccessible(true);
                toggle.invoke(app, false);
                try {
                    check(controller.pickReflectionProbe(camera, center, Float.POSITIVE_INFINITY) == null,
                            "Hidden probe center was still pickable");
                } finally {
                    toggle.invoke(app, true);
                }
            }
            controller.doKeyPressed(new KeyInputEvent(KeyInput.KEY_W, '\0', true, false));
            var move = (MoveTool) toolField.get(controller);
            var marker = (Node) markerField.get(move);
            marker.getParent().updateGeometricState();
            Vector3f screen = camera.getScreenCoordinates(marker.localToWorld(new Vector3f(1.5f, 0, 0), null));
            Vector2f press = new Vector2f(screen.x, screen.y);
            Vector2f release = press.add(new Vector2f(48, 0));
            move.actionPrimary(press, true, explorer, null);
            move.draggedPrimary(release, true, explorer, null);
            move.actionPrimary(release, false, explorer, null);
            Spatial selected = controller.getSelectedSpatial();
            selected.updateLogicalState(0);
            controller.update(0);
            Vector3f position = lightPosition(light).clone();
            check(position.distance(start) > .1f, "Light position reverted after release: " + light.getType());
            check(position.distance(marker.getLocalTranslation()) < .001f, "Handle and light ended at different positions");
            controller.doKeyPressed(new KeyInputEvent(KeyInput.KEY_W, '\0', false, false));
            return position;
        }).get(15, TimeUnit.SECONDS);

        var history = Lookup.getDefault().lookup(SceneUndoRedoManager.class);
        SwingUtilities.invokeAndWait(history::undo);
        app.enqueue(() -> {
            check(lightPosition(light).distance(start) < .001f, "Undo did not restore the light position");
            return null;
        }).get(15, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(history::redo);
        app.enqueue(() -> {
            check(lightPosition(light).distance(moved) < .001f, "Redo did not restore the dragged light position");
            return null;
        }).get(15, TimeUnit.SECONDS);
        System.out.println("GIZMO_LIGHT_DRAG_PASS " + light.getType());
    }

    private static Vector3f lightPosition(Light light) {
        if (light instanceof LightProbe probe) {
            return probe.getPosition();
        }
        return light instanceof PointLight point ? point.getPosition() : ((SpotLight) light).getPosition();
    }

    private static void verifyProbeAreaDrag(SceneApplication app, SceneComposerToolController controller,
            JmeNode explorer, java.lang.reflect.Field toolField, java.lang.reflect.Field markerField,
            LightProbe probe, int key) throws Exception {
        Transform before = probeTransform(probe);
        Transform after = app.enqueue(() -> {
            Camera camera = app.getOverlayView().getCamera();
            camera.setLocation(probe.getPosition().add(0, 0, 15));
            camera.lookAt(probe.getPosition(), Vector3f.UNIT_Y);
            controller.doKeyPressed(new KeyInputEvent(key, '\0', true, false));
            var tool = (SceneEditTool) toolField.get(controller);
            var marker = (Node) markerField.get(tool);
            marker.getParent().updateGeometricState();
            Vector2f press;
            Vector2f release;
            if (key == KeyInput.KEY_R) {
                press = screen(camera, marker.getChild("boxX").getWorldTranslation());
                release = press.add(new Vector2f(48, 0));
            } else {
                var ring = marker.getChild("circleXY");
                float diagonal = (float) Math.sqrt(2);
                press = screen(camera, ring.localToWorld(new Vector3f(diagonal, diagonal, 0), null));
                release = screen(camera, ring.localToWorld(new Vector3f(-diagonal, diagonal, 0), null));
            }
            tool.actionPrimary(press, true, explorer, null);
            tool.draggedPrimary(release, true, explorer, null);
            tool.actionPrimary(release, false, explorer, null);
            controller.getSelectedSpatial().updateLogicalState(0);
            controller.update(0);
            Transform changed = probeTransform(probe);
            check(changed.getTranslation().equals(before.getTranslation()), "Resizing or rotating moved the probe");
            if (key == KeyInput.KEY_R) {
                check(changed.getScale().x > before.getScale().x + .01f, "Scale drag did not resize the probe");
                if (probe.getArea() instanceof OrientedBoxProbeArea) {
                    check(before.getScale().y == changed.getScale().y && before.getScale().z == changed.getScale().z,
                            "Dragging one box axis changed the other extents");
                }
            } else {
                check(Math.abs(changed.getRotation().dot(before.getRotation())) < .99f, "Box rotation was discarded");
                check(changed.getScale().equals(before.getScale()), "Box rotation changed the extents");
            }
            controller.doKeyPressed(new KeyInputEvent(key, '\0', false, false));
            return changed;
        }).get(15, TimeUnit.SECONDS);
        var history = Lookup.getDefault().lookup(SceneUndoRedoManager.class);
        SwingUtilities.invokeAndWait(history::undo);
        app.enqueue(() -> {
            check(probeTransform(probe).equals(before), "Undo did not restore the probe influence area");
            return null;
        }).get(15, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(history::redo);
        app.enqueue(() -> {
            check(probeTransform(probe).equals(after), "Redo did not restore the probe influence area");
            var restored = com.jme3.export.binary.BinaryExporter.saveAndLoad(app.getAssetManager(), probe);
            check(restored.getAreaType() == probe.getAreaType() && probeTransform(restored).equals(after),
                    "The edited probe influence area failed its J3O round trip");
            return null;
        }).get(15, TimeUnit.SECONDS);
        System.out.println("REFLECTION_PROBE_TRANSFORM_PASS " + probe.getAreaType() + " key=" + key);
    }

    private static Transform probeTransform(LightProbe probe) {
        var result = new Transform(probe.getPosition());
        if (probe.getArea() instanceof OrientedBoxProbeArea box) {
            result.setRotation(box.getRotation());
            result.setScale(box.getExtent());
        } else {
            result.setScale(probe.getArea().getRadius());
        }
        return result;
    }

    private static float screenRadius(Camera camera, Node marker, int logicalHeight) {
        Vector3f pivot = marker.getLocalTranslation();
        var tip = camera.getScreenCoordinates(pivot.add(0, marker.getLocalScale().y * 2f, 0));
        return Math.abs(tip.y - camera.getScreenCoordinates(pivot).y) * logicalHeight / camera.getHeight();
    }

    private static void check(boolean condition, String text) {
        if (!condition) {
            throw new AssertionError(text);
        }
    }
}
