package com.jme3.gde.core.assets;

import com.jme3.anim.*;
import com.jme3.anim.graph.AnimationGraph;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.editor.SceneApplication;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import org.openide.filesystems.LocalFileSystem;
import org.openide.loaders.UniFileLoader;

/** Standalone editor, AWT presentation and real J3O checks. No SDK product launch. */
public final class AnimationRigSmoke {
    private static SceneApplication app;
    private static AnimationEditorTopComponent editor;
    private static AnimationRigPanel panel;
    private static AnimationRigPreview view;
    private static JFrame window;
    private static JTabbedPane documents;
    private static final Color CODE = new Color(32, 71, 109);
    private static final boolean SCREEN = Boolean.getBoolean("jme.test.rigScreen");
    private static final File dir = new File("build/animation-smoke/rig").getAbsoluteFile();

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private static Field field(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static JButton button(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton b && b.getText().equals(text)) {
                return b;
            }
            if (child instanceof Container container) {
                JButton result = button(container, text);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    private static void settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            app.enqueue(() -> null).get(10, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    public static void main(String[] args) throws Exception {
        try {
            run(args);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        dir.mkdirs();
        var type = Class.forName(AnimationEditorTopComponent.class.getName() + "$Preview");
        var constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        app = (SceneApplication) constructor.newInstance();
        try {
            app.start();
            app.enqueue(() -> null).get(30, TimeUnit.SECONDS);
            Node actor = new Node("actor");
            Joint root = new Joint("Upper");
            Joint mid = new Joint("Mid");
            Joint tip = new Joint("Tip");
            root.addChild(mid);
            mid.addChild(tip);
            root.setLocalTranslation(new Vector3f(-1, 0, 0));
            mid.setLocalTranslation(new Vector3f(1, 0.4f, 0));
            tip.setLocalTranslation(new Vector3f(1, -0.4f, 0));
            var joints = new java.util.ArrayList<>(List.of(root, mid, tip));
            Joint hips = new Joint("Hips");
            hips.setLocalTranslation(new Vector3f(0, 1, 0));
            joints.add(hips);
            for (String side : List.of("Left", "Right")) {
                Joint thigh = new Joint(side + "UpLeg");
                Joint knee = new Joint(side + "Leg");
                Joint ankle = new Joint(side + "Foot");
                hips.addChild(thigh);
                thigh.addChild(knee);
                knee.addChild(ankle);
                thigh.setLocalTranslation(new Vector3f(side.equals("Left") ? 0.12f : -0.12f, 0, 0));
                knee.setLocalTranslation(new Vector3f(0, -0.45f, 0.08f));
                ankle.setLocalTranslation(new Vector3f(0, -0.45f, -0.08f));
                joints.addAll(List.of(thigh, knee, ankle));
            }
            Armature armature = new Armature(joints.toArray(Joint[]::new));
            armature.saveBindPose();
            armature.saveInitialPose();
            actor.addControl(new AnimComposer());
            actor.addControl(new SkinningControl(armature));
            LocalFileSystem fs = new LocalFileSystem();
            fs.setRootDirectory(dir);
            var file = fs.getRoot().getFileObject("Actor.j3o");
            if (file == null) {
                file = fs.getRoot().createData("Actor.j3o");
            }
            var ctor = Class.forName(AnimationEditorSmoke.class.getName() + "$Loader").getDeclaredConstructor();
            ctor.setAccessible(true);
            UniFileLoader loader = (UniFileLoader) ctor.newInstance();
            BinaryModelDataObject data = (BinaryModelDataObject) loader.findDataObject(file, new HashSet<>());
            var model = data.getClass().getDeclaredMethod("model", Node.class);
            model.setAccessible(true);
            model.invoke(data, actor);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    editor = new AnimationEditorTopComponent(data, actor, List.of(actor));
                    field(editor, "preview").set(editor, app);
                    ((JPanel) field(editor, "previewPanel").get(editor)).add(app.getPanel());
                    panel = (AnimationRigPanel) field(editor, "rigPanel").get(editor);
                    window = new JFrame("IK check");
                    documents = new JTabbedPane();
                    documents.addTab("Animation", editor);
                    JPanel code = new JPanel();
                    code.setBackground(CODE);
                    documents.addTab("Main.java", code);
                    window.add(documents);
                    window.setSize(1320, 740);
                    if (SCREEN) {
                        window.setAlwaysOnTop(true);
                        window.setLocationRelativeTo(null);
                    } else {
                        window.setLocation(-10000, -10000);
                    }
                    window.setFocusableWindowState(false);
                    window.setVisible(true);
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            var install = type.getDeclaredMethod("install", Spatial.class, AnimationGraph.class);
            install.setAccessible(true);
            app.enqueue(() -> {
                install.invoke(app, actor.clone(true), null);
                app.getCamera().setLocation(new Vector3f(0, 0, 4));
                app.getCamera().lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
                view = (AnimationRigPreview) field(app, "rig").get(app);
                return null;
            }).get(20, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    JTabbedPane tabs = (JTabbedPane) field(editor, "tabs").get(editor);
                    require(tabs.getTitleAt(1).equals("Parameters") && tabs.getTitleAt(4).equals("Animation layers"),
                            "Existing tabs lost");
                    tabs.setSelectedComponent(panel);
                    JTree tree = (JTree) field(panel, "tree").get(panel);
                    var skeleton = (JScrollPane) field(panel, "skeleton").get(panel);
                    var border = (javax.swing.border.TitledBorder) skeleton.getBorder();
                    require(border.getTitle().contains("1 armature") && tree.isExpanded(0),
                            "A single armature must still open expanded");
                    tree.setSelectionRow(tree.getRowCount() - 1);
                    button(panel, "+ Two Bone").doClick();
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            settle();
            SwingUtilities.invokeAndWait(() -> {
                require(panel.draft().constraints.size() == 1, "Add from tip");
                require(panel.draft().constraints.get(0).mid.equals("Upper/Mid"), "Auto chain");
                window.validate();
                var image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics();
                panel.printAll(graphics);
                graphics.dispose();
                try {
                    javax.imageio.ImageIO.write(image, "png", new File(dir, "editor.png"));
                    verifyColumns();
                    JTabbedPane tabs = (JTabbedPane) field(editor, "tabs").get(editor);
                    for (int i = 0; i < 3; i++) {
                        tabs.setSelectedIndex(i);
                        window.validate();
                        require(!SwingUtilities.isDescendingFrom(app.getPanel(), panel), "Original right-hand preview");
                        tabs.setSelectedComponent(panel);
                        window.validate();
                        verifyColumns();
                    }
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            settle();
            drag(false, -0.08f, 0.1f);
            drag(true, 0.03f, 0.05f);
            CharacterRig[] authored = new CharacterRig[1];
            SwingUtilities.invokeAndWait(() -> {
                authored[0] = panel.draft();
                Vector3f position = authored[0].constraints.get(0).target;
                require(position.distance(Vector3f.UNIT_X) > 0.01f, "Target moved");
                editor.getUndoRedo().undo();
                require(panel.draft().constraints.get(0).target.equals(position), "Separate pole drag");
                editor.getUndoRedo().undo();
                require(panel.draft().constraints.get(0).target.distance(Vector3f.UNIT_X) < 0.0001f, "Undo drag");
                editor.getUndoRedo().redo();
                editor.getUndoRedo().redo();
                button(panel, "+ Look At / Aim").doClick();
            });
            settle();
            SwingUtilities.invokeAndWait(() -> {
                require(panel.draft().constraints.size() == 2, "Add look at");
                button(panel, "↑").doClick();
                require(panel.draft().constraints.get(0).kind == CharacterRig.Kind.LOOK_AT, "Order");
                button(panel, "Delete").doClick();
                require(panel.draft().constraints.size() == 1, "Delete");
                editor.getUndoRedo().undo();
                require(panel.draft().constraints.size() == 2, "Undo delete");
                editor.getUndoRedo().redo();
                authored[0] = panel.draft();
            });
            settle();
            authored[0] = verifyFeet();
            verifyHandles(capture());
            if (args.length == 0) {
                verifyDocuments();
            }
            app.enqueue(() -> {
                require(actor.getControl(AnimComposer.class).getRig() == null, "Preview modified source");
                authored[0].validate(actor, List.of());
                actor.getControl(AnimComposer.class).setRig(authored[0]);
                AnimationEditorSupport.saveSnapshot(data, actor);
                app.getAssetManager().registerLocator(dir.toString(), FileLocator.class);
                Spatial loaded = app.getAssetManager().loadModel("Actor.j3o");
                require(AnimationEditorSupport.owners(loaded).equals(List.of(loaded)), "Rig-only editor reopen");
                var saved = loaded.getControl(AnimComposer.class).getRig().constraints;
                require(saved.size() == 3 && saved.get(1).groundMode == CharacterRig.GroundMode.AUTO
                        && saved.get(2).groundMode == CharacterRig.GroundMode.AUTO, "Saved foot modes");
                loaded.updateLogicalState(0.016f);
                Vector3f end = loaded.getControl(SkinningControl.class).getArmature().getJoint("Tip")
                        .getModelTransform().getTranslation();
                require(end.distance(authored[0].constraints.get(0).target) < 0.001f, "Runtime auto solve " + end);
                System.out.println("IK_NO_CLIP_UI_HISTORY_SAVE_LOADMODEL_PASS " + end);
                return null;
            }).get(60, TimeUnit.SECONDS);
            verifyPreviewBinding();
            if (args.length == 2) {
                verifyAsset(args[0], args[1]);
            }
        } finally {
            if (window != null) {
                SwingUtilities.invokeAndWait(() -> {
                    editor.componentHidden();
                    window.dispose();
                });
            }
            app.stop(true);
        }
        System.exit(0);
    }

    private static CharacterRig verifyFeet() throws Exception {
        CharacterRig[] pair = new CharacterRig[1];
        SwingUtilities.invokeAndWait(() -> button(panel, "+ Foot IK").doClick());
        settle();
        SwingUtilities.invokeAndWait(() -> {
            pair[0] = panel.draft();
            require(pair[0].constraints.size() == 3, "Two feet appended after the existing constraint");
            var foot = pair[0].constraints.get(1);
            require(foot.space == CharacterRig.Space.GROUND && foot.groundMode == CharacterRig.GroundMode.AUTO
                    && foot.tip.endsWith("LeftFoot") && foot.probeDistance > 0, "Automatic foot setup");
            button(panel, "+ Foot IK").doClick();
        });
        settle();
        SwingUtilities.invokeAndWait(() -> {
            require(panel.draft() == pair[0], "Double click added duplicate feet or history");
            for (var mode : CharacterRig.GroundMode.values()) {
                ((JComboBox<?>) property("Ground Mode")).setSelectedItem(mode);
                require(panel.draft().constraints.get(1).groundMode == mode, "Ground mode " + mode);
                if (mode == CharacterRig.GroundMode.CUSTOM_NODE) {
                    var group = (JPanel) property("Ground");
                    var path = (JTextField) group.getComponent(0);
                    require(path.getText().equals("../Ground"), "Initial custom path");
                    path.setText("../Walkable");
                    path.postActionEvent();
                    require(panel.draft().constraints.get(1).source.equals("../Walkable"), "Edit ground path");
                }
            }
            while (panel.draft() != pair[0] && editor.getUndoRedo().canUndo()) {
                editor.getUndoRedo().undo();
            }
            editor.getUndoRedo().undo();
            require(panel.draft().constraints.size() == 1, "Both feet undo as one edit");
            editor.getUndoRedo().redo();
            require(panel.draft() == pair[0], "Both feet redo as one edit");
            System.out.println("IK_FOOT_PAIR_MODES_HISTORY_PASS");
        });
        settle();
        return pair[0];
    }

    private static JComponent property(String name) {
        try {
            Container form = (Container) field(panel, "fields").get(panel);
            for (Component child : form.getComponents()) {
                if (child instanceof JLabel label && name.equals(label.getText())) {
                    return (JComponent) label.getLabelFor();
                }
            }
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
        throw new AssertionError("Missing property " + name);
    }

    private static void verifyPreviewBinding() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ((JComboBox<?>) property("Target space")).setSelectedItem(CharacterRig.Space.SLOT);
            JTextField source = (JTextField) property("Slot");
            JTextField path = (JTextField) property("Marker path");
            source.setText("Accessory");
            source.postActionEvent();
            path.setText("Handle");
            path.postActionEvent();
            var constraint = panel.draft().constraints.get(0);
            require(constraint.source.equals("Accessory") && constraint.marker.equals("Handle"), "Slot editor");
        });
        settle();
        app.enqueue(() -> {
            Node prop = new Node("Preview");
            Node handle = new Node("Handle");
            handle.setLocalTranslation(0.5f, 0.3f, 0);
            prop.attachChild(handle);
            view.previewProp(prop, "Accessory", ".", "Upper/Mid/Tip");
            app.getRootNode().updateLogicalState(0.25f);
            require(view.issue() != null && view.issue().contains("later IK chain"), "Cycle warning");
            view.previewProp(prop, "Accessory", ".", null);
            app.getRootNode().updateLogicalState(0.25f);
            require(view.issue() == null && view.anchor(false).distance(handle.getWorldTranslation()) < 0.001f,
                    "Preview attachment");
            view.previewProp(null, null, null, null);
            app.getRootNode().updateLogicalState(0.25f);
            require(prop.getParent() == null && view.issue() != null && view.issue().contains("Waiting for slot"),
                    "Temporary slot cleanup");
            System.out.println("IK_SLOT_EDIT_PREVIEW_CYCLE_CLEAR_PASS");
            return null;
        }).get(10, TimeUnit.SECONDS);
    }

    private static void verifyColumns() throws Exception {
        Component tree = (Component) field(panel, "tree").get(panel);
        Component order = (Component) field(panel, "order").get(panel);
        Component inspector = (Component) field(panel, "inspector").get(panel);
        var left = SwingUtilities.convertPoint(tree, 0, 0, panel);
        var center = SwingUtilities.convertPoint(app.getPanel(), 0, 0, panel);
        var right = SwingUtilities.convertPoint(inspector, 0, 0, panel);
        var below = SwingUtilities.convertPoint(order, 0, 0, panel);
        System.out.println("IK_LAYOUT " + panel.getSize() + " viewport=" + app.getPanel().getSize()
                + " " + left + " " + center + " " + right + " " + below);
        require(panel.getWidth() > 0.95 * editor.getWidth() && left.x < center.x && center.x < right.x
                && Math.abs(center.x - below.x) < 20 && below.y > center.y
                && app.getPanel().getWidth() > 250 && app.getPanel().isShowing(), "Three column IK layout");
    }

    private static void drag(boolean pole, float dx, float dy) throws Exception {
        app.enqueue(() -> {
            var camera = app.getCamera();
            Vector3f point = camera.getScreenCoordinates(view.handle(pole));
            float x = point.x / camera.getWidth();
            float y = point.y / camera.getHeight();
            view.press(x, y);
            require(view.drag(x + dx, y + dy), "Pick " + pole + " " + point);
            view.release();
            return null;
        }).get(10, TimeUnit.SECONDS);
        settle();
    }

    // A second viewport can render perfectly even when the editor reads a black buffer.
    private static BufferedImage capture() throws Exception {
        settle();
        var canvas = app.getPanel();
        if (SCREEN) {
            canvas.awaitFramePresentation().get(10, TimeUnit.SECONDS);
            return screen(viewBounds());
        }
        BufferedImage[] frame = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            double sx = canvas.getFramebufferScaleX();
            double sy = canvas.getFramebufferScaleY();
            frame[0] = new BufferedImage((int) Math.round(canvas.getWidth() * sx),
                    (int) Math.round(canvas.getHeight() * sy), BufferedImage.TYPE_INT_RGB);
            var graphics = frame[0].createGraphics();
            graphics.scale(sx, sy);
            canvas.paint(graphics);
            graphics.dispose();
        });
        return frame[0];
    }

    private static Rectangle viewBounds() throws Exception {
        Rectangle bounds = new Rectangle();
        SwingUtilities.invokeAndWait(() -> {
            bounds.setLocation(app.getPanel().getLocationOnScreen());
            bounds.setSize(app.getPanel().getSize());
        });
        return bounds;
    }

    private static BufferedImage screen(Rectangle bounds) throws Exception {
        Robot robot = new Robot();
        robot.waitForIdle();
        robot.delay(150);
        // Inspect the native pixels so HiDPI resampling cannot erase thin handles.
        return (BufferedImage) robot.createMultiResolutionScreenCapture(bounds).getResolutionVariants().getLast();
    }

    private static void verifyHandles(BufferedImage image) {
        int green = 0;
        int pink = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                int b = rgb & 255;
                int g = (rgb >> 8) & 255;
                int r = (rgb >> 16) & 255;
                if (g > 180 && b < 70 && r < 70) {
                    green++;
                }
                if (r > 180 && b > 180 && g < 70) {
                    pink++;
                }
            }
        }
        require(green > 5 && pink > 5, "Missing handle pixels " + green + "/" + pink
                + " background=" + Integer.toHexString(image.getRGB(4, 4))
                + " center=" + Integer.toHexString(image.getRGB(image.getWidth() / 2, image.getHeight() / 2)));
        System.out.println("IK_MOUNTED_HANDLES_PASS green=" + green + " magenta=" + pink);
    }

    private static void verifyDocuments() throws Exception {
        Rectangle bounds = viewBounds();
        SwingUtilities.invokeAndWait(() -> {
            editor.componentHidden();
            require(!app.getPanel().isShowing(), "Inactive editor retained its native preview");
            documents.setSelectedIndex(1);
            window.validate();
            require(!app.getPanel().isShowing(), "Preview still showing over code");
        });
        settle();
        if (SCREEN) {
            BufferedImage code = screen(bounds);
            for (int y = 5; y < code.getHeight() - 5; y += 8) {
                for (int x = 5; x < code.getWidth() - 5; x += 8) {
                    require(code.getRGB(x, y) == CODE.getRGB(), "IK obscures code at " + x + "," + y);
                }
            }
        }
        SwingUtilities.invokeAndWait(() -> {
            documents.setSelectedIndex(0);
            editor.componentShowing();
            window.validate();
        });
        verifyHandles(capture());
        System.out.println("IK_DOCUMENT_SWITCH_PASS screen=" + SCREEN);
    }

    private static void verifyAsset(String folder, String path) throws Exception {
        var source = app.enqueue(() -> loadAndSolve(folder, path)).get(60, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> {
            panel.load(source.model(), source.owner());
            window.validate();
        });
        var pages = (JTabbedPane) field(editor, "tabs").get(editor);
        SwingUtilities.invokeAndWait(() -> pages.setSelectedIndex(0));
        BufferedImage normal = capture();
        int background = normal.getRGB(4, 4);
        int modelPixels = 0;
        for (int y = 0; y < normal.getHeight(); y++) {
            for (int x = 0; x < normal.getWidth(); x++) {
                if (Math.abs((normal.getRGB(x, y) & 255) - (background & 255)) > 20) {
                    modelPixels++;
                }
            }
        }
        require((background & 255) > 10 && modelPixels > 200, "Black or empty animation preview "
                + normal.getWidth() + "x" + normal.getHeight() + " background="
                + Integer.toHexString(background) + " pixels=" + modelPixels);
        System.out.println("ANIMATION_MOUNTED_MODEL_PASS pixels=" + modelPixels);
        SwingUtilities.invokeAndWait(() -> pages.setSelectedComponent(panel));
        BufferedImage render = capture();
        verifyHandles(render);
        for (int i = 0; i < 3; i++) {
            verifyDocuments();
        }
        SwingUtilities.invokeAndWait(() -> {
            try {
                verifyColumns();
                var tree = (JTree) field(panel, "tree").get(panel);
                var root = (javax.swing.tree.DefaultMutableTreeNode) tree.getModel().getRoot();
                if (root.getChildCount() > 1) {
                    var skeleton = (JScrollPane) field(panel, "skeleton").get(panel);
                    var border = (javax.swing.border.TitledBorder) skeleton.getBorder();
                    require(border.getTitle().contains(root.getChildCount() + " armatures"), "Armature count");
                    int expanded = 0;
                    for (int i = 0; i < root.getChildCount(); i++) {
                        var child = (javax.swing.tree.DefaultMutableTreeNode) root.getChildAt(i);
                        if (tree.isExpanded(new javax.swing.tree.TreePath(child.getPath()))) {
                            expanded++;
                        }
                    }
                    require(expanded <= 1, "Unrelated armatures opened automatically");
                }
                JTabbedPane tabs = (JTabbedPane) field(editor, "tabs").get(editor);
                var location = SwingUtilities.convertPoint(app.getPanel(), 0, 0, tabs);
                var image = new BufferedImage(tabs.getWidth(), tabs.getHeight(), BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics();
                tabs.printAll(graphics);
                // Heavyweight peers do not participate in Swing printing.
                graphics.drawImage(render, location.x, location.y, app.getPanel().getWidth(), app.getPanel().getHeight(), null);
                graphics.dispose();
                javax.imageio.ImageIO.write(image, "png", new File(dir, "robot-ik.png"));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
        var hand = source.owner().getControl(AnimComposer.class).getRig().constraints.get(0);
        var skin = CharacterRig.resolve(source.owner(), hand.skin);
        var joints = skin.getControl(SkinningControl.class).getArmature().getJointList();
        if (joints.stream().anyMatch(j -> j.getName() != null && j.getName().endsWith("LeftFoot"))
                && joints.stream().anyMatch(j -> j.getName() != null && j.getName().endsWith("RightFoot"))) {
            verifyAssetFeet(source);
        }
    }

    private static void verifyAssetFeet(AnimationEditorSupport.PreviewModel source) throws Exception {
        CharacterRig[] authored = new CharacterRig[1];
        var legacy = app.enqueue(() -> {
            var detected = com.jme3.anim.FootIkSetup.createForModel(source.owner(), null);
            if (detected.size() <= 2) {
                return null;
            }
            CharacterRig draft = source.owner().getControl(AnimComposer.class).getRig();
            for (var foot : detected.subList(0, 2)) {
                Spatial skin = CharacterRig.resolve(source.owner(), foot.skin);
                var armature = skin.getControl(SkinningControl.class).getArmature();
                var joint = armature.getJointList().stream()
                        .filter(j -> AnimationGraph.jointPath(j).equals(foot.tip)).findFirst().orElseThrow();
                var old = CharacterRig.create(source.owner(), skin, joint, CharacterRig.Kind.TWO_BONE);
                old.space = CharacterRig.Space.GROUND;
                old.groundMode = CharacterRig.GroundMode.AUTO;
                draft.constraints.add(old);
            }
            return draft;
        }).get(30, TimeUnit.SECONDS);
        if (legacy != null) {
            SwingUtilities.invokeAndWait(() -> panel.showDraft(legacy, 1));
            settle();
        }
        SwingUtilities.invokeAndWait(() -> button(panel, "+ Foot IK").doClick());
        settle();
        SwingUtilities.invokeAndWait(() -> {
            var constraints = panel.draft().constraints;
            require(constraints.size() >= 3 && constraints.size() % 2 == 1, "Expected complete pairs");
            require(constraints.get(0).name.equals("LeftHandGrip"), "Existing hand was replaced");
            if (legacy != null) {
                require(constraints.get(1).rotationWeight == 1 && constraints.get(2).referenceScale > 0,
                        "Existing default feet not upgraded");
                require(legacy.constraints.get(1).rotationWeight == 0, "Changed the previous undo snapshot");
                try {
                    ((javax.swing.JList<?>) field(panel, "order").get(panel)).setSelectedIndex(1);
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            }
            ((JComboBox<?>) property("Ground Mode")).setSelectedItem(CharacterRig.GroundMode.CUSTOM_NODE);
            var ground = (JTextField) ((JPanel) property("Ground")).getComponent(0);
            ground.setText("../Rocks");
            ground.postActionEvent();
            for (int i = 1; i < constraints.size(); i += 2) {
                var left = panel.draft().constraints.get(i);
                var right = panel.draft().constraints.get(i + 1);
                require(left.groundMode == CharacterRig.GroundMode.CUSTOM_NODE && left.source.equals("../Rocks"),
                        "Link matching left feet across skins");
                require(right.groundMode == CharacterRig.GroundMode.AUTO, "Changed the other foot");
            }
            ((JComboBox<?>) property("Ground Mode")).setSelectedItem(CharacterRig.GroundMode.AUTO);
            authored[0] = panel.draft();
        });
        settle();
        app.enqueue(() -> {
            authored[0].validate(source.owner(), List.of());
            source.owner().getControl(AnimComposer.class).setRig(authored[0]);
            new com.jme3.export.binary.BinaryExporter().save(source.model(), new File(dir, "Feet.j3o"));
            Spatial copy = app.getAssetManager().loadModel("Feet.j3o");
            var owner = AnimationEditorSupport.owners(copy).stream()
                    .filter(s -> s.getControl(AnimComposer.class).getRig() != null).findFirst().orElseThrow();
            int count = owner.getControl(AnimComposer.class).getRig().constraints.size();
            require(count == authored[0].constraints.size(), "Foot IK save and load");
            System.out.println("IK_REAL_FOOT_MODES_RELOAD_PASS feet=" + (count - 1));
            return null;
        }).get(30, TimeUnit.SECONDS);
    }

    private static AnimationEditorSupport.PreviewModel loadAndSolve(String folder, String path) throws Exception {
        com.jme3.system.NativeLibraryLoader.loadNativeLibrary("bulletjme", false);
        app.getAssetManager().registerLocator(folder, FileLocator.class);
        Spatial model = app.getAssetManager().loadModel(path);
        for (Spatial owner : AnimationEditorSupport.owners(model)) {
            AnimComposer composer = owner.getControl(AnimComposer.class);
            List<Spatial> skins = new java.util.ArrayList<>();
            owner.depthFirstTraversal(s -> {
                if (s.getControl(SkinningControl.class) != null) {
                    skins.add(s);
                }
            });
            for (Spatial skin : skins) {
                var armature = skin.getControl(SkinningControl.class).getArmature();
                Joint tip = armature.getJointList().stream().filter(j -> j.getName().endsWith("LeftHand"))
                        .findFirst().orElse(null);
                if (tip == null) {
                    continue;
                }
                model.updateLogicalState(0);
                CharacterRig rig = new CharacterRig();
                var chain = CharacterRig.create(owner, skin, tip, CharacterRig.Kind.TWO_BONE);
                chain.name = "LeftHandGrip";
                Vector3f start = tip.getParent().getParent().getModelTransform().getTranslation();
                chain.target.interpolateLocal(start, 0.25f);
                rig.constraints.add(chain);
                composer.setRig(rig);
                model.updateLogicalState(0.016f);
                float error = tip.getModelTransform().getTranslation().distance(chain.target);
                require(error < tip.getLocalTranslation().length() * 0.001f, "Real asset IK error " + error);
                System.out.println("IK_REAL_ASSET_PASS " + chain.tip + " error=" + error);
                var snapshot = AnimationEditorSupport.cloneForPreview(model, owner);
                new com.jme3.export.binary.BinaryExporter().save(snapshot.model(), new File(dir, "Robot.j3o"));
                Spatial loaded = app.getAssetManager().loadModel("Robot.j3o");
                loaded.updateLogicalState(0.016f);
                Spatial reloaded = AnimationEditorSupport.owners(loaded).stream()
                        .filter(s -> s.getControl(AnimComposer.class).getRig() != null).findFirst().orElseThrow();
                Joint hand = CharacterRig.resolve(reloaded, chain.skin).getControl(SkinningControl.class)
                        .getArmature().getJoint(tip.getName());
                float after = hand.getModelTransform().getTranslation().distance(chain.target);
                require(after < tip.getLocalTranslation().length() * 0.001f, "Reload error " + after);
                System.out.println("IK_REAL_RELOAD_PASS error=" + after);
                var preview = AnimationEditorSupport.cloneForPreview(loaded, reloaded);
                var install = app.getClass().getDeclaredMethod("install", Spatial.class, Spatial.class, AnimationGraph.class);
                install.setAccessible(true);
                install.invoke(app, preview.model(), preview.owner(), null);
                return new AnimationEditorSupport.PreviewModel(loaded, reloaded);
            }
        }
        throw new AssertionError("Expected a skinned model with LeftHand");
    }
}
