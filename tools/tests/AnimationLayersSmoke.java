package com.jme3.gde.core.assets;

import com.jme3.anim.*;
import com.jme3.anim.graph.*;
import com.jme3.anim.graph.AnimationGraph.*;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.ArrayList;
import java.util.HashSet;
import javax.swing.*;
import javax.swing.tree.*;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.UniFileLoader;

/** Standalone native Swing check; no SDK application/build or source assets required. */
public final class AnimationLayersSmoke {
    static final List<Layer> result = new ArrayList<>();
    static Throwable failure;
    static int stage;
    static int ticks;
    static boolean emptyDraftChecked;
    public static void main(String[] args) throws Exception {
        Node actor = new Node("Actor");
        AnimComposer composer = new AnimComposer();
        actor.addControl(composer);
        Joint hips = new Joint("Hips");
        Joint chest = new Joint("Chest");
        Joint arm = new Joint("Arm");
        Joint leg = new Joint("Leg");
        hips.addChild(chest);
        hips.addChild(leg);
        chest.addChild(arm);
        Armature rig = new Armature(new Joint[]{hips, chest, arm, leg});
        rig.saveBindPose();
        rig.saveInitialPose();
        actor.addControl(new SkinningControl(rig));
        for (String name : List.of("Move", "Aim", "Fire")) {
            AnimClip clip = new AnimClip(name);
            float x = name.equals("Move") ? 2 : name.equals("Aim") ? 10 : 20;
            clip.setTracks(new AnimTrack[]{new TransformTrack(arm, new float[]{0, 1},
                new Vector3f[]{new Vector3f(x, 0, 0), new Vector3f(x, 0, 0)}, null, null)});
            composer.addAnimClip(clip);
        }
        List<Parameter> ps = List.of(new Parameter("IsAiming", Type.BOOLEAN, 0), new Parameter("Shot", Type.TRIGGER, 0));
        List<String> focus = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            AnimationLayersPanel panel = new AnimationLayersPanel(() -> composer, () -> ps, layers -> {
                result.clear();
                result.addAll(layers);
            }, paths -> {
                focus.clear();
                focus.addAll(paths);
            });
            Timer timer = new Timer(100, event -> {
                try {
                    if (++ticks > 100) {
                        throw new AssertionError("Dialog automation timed out at " + stage);
                    }
                    for (Window window : Window.getWindows()) {
                        if (!(window instanceof JDialog) || !window.isVisible()) {
                            continue;
                        }
                        JDialog dialog = (JDialog) window;
                        if (stage == 0 && dialog.getTitle().equals("Animation layer")) {
                            JTree mask = find(dialog, JTree.class).get(0);
                            for (int row = 0; row < mask.getRowCount(); row++) {
                                if (mask.getPathForRow(row).getLastPathComponent().toString().equals("Chest")) {
                                    mask.setSelectionRow(row);
                                }
                            }
                            require(!focus.isEmpty(), "Mask focus");
                            if (!emptyDraftChecked) {
                                verifyNodeLabels(dialog);
                                stage = 3;
                                find(dialog, JOptionPane.class).get(0).setValue(JOptionPane.OK_OPTION);
                                continue;
                            }
                            stage = 1;
                            SwingUtilities.invokeLater(() -> click(dialog, "Aim / Fire template"));
                        } else if (stage == 1 && dialog.getTitle().equals("Replace layer with Aim / Fire")) {
                            List<JComboBox> combos = find(dialog, JComboBox.class);
                            combos.get(0).setSelectedItem("Aim");
                            combos.get(1).setSelectedItem("Fire");
                            combos.get(2).setSelectedItem("IsAiming");
                            combos.get(3).setSelectedItem("Shot");
                            stage = 2;
                            find(dialog, JOptionPane.class).get(0).setValue(JOptionPane.OK_OPTION);
                        } else if (stage == 2 && dialog.getTitle().equals("Animation layer")) {
                            List<JTable> tables = find(dialog, JTable.class);
                            require(tables.stream().anyMatch(table -> table.getRowCount() == 6), "Template transitions");
                            stage = 3;
                            find(dialog, JOptionPane.class).get(0).setValue(JOptionPane.OK_OPTION);
                        } else if (dialog.getTitle().equals("Invalid layer")) {
                            throw new AssertionError("Layer validation unexpectedly failed");
                        }
                    }
                } catch (Throwable error) {
                    failure = error;
                    ((Timer) event.getSource()).stop();
                    for (Window window : Window.getWindows()) {
                        window.dispose();
                    }
                }
            });
            timer.start();
            click(panel, "Add layer");
            timer.stop();
            require(failure == null && result.size() == 1 && result.get(0).states.size() == 1
                    && result.get(0).states.get(0).clips.isEmpty(), "Save new Empty layer before assigning clips");
            emptyDraftChecked = true;
            panel.setLayers(result);
            stage = 0;
            ticks = 0;
            timer.restart();
            click(panel, "Edit layer");
            timer.stop();
        });
        if (failure != null) {
            throw new AssertionError(failure);
        }
        require(stage == 3 && result.size() == 1 && focus.isEmpty(), "Apply and focus restoration");
        AnimationGraph graph = new AnimationGraph("Move", ps, List.of(new State("Move", "", List.of("Move"),
                new float[]{0}, true, 0, 0)), List.of(), null, null, result);
        actor.setUserData(AnimationGraph.USER_DATA, graph.encode());
        java.io.File dir = new java.io.File(args[0]);
        dir.mkdirs();
        org.openide.filesystems.LocalFileSystem fs = new org.openide.filesystems.LocalFileSystem();
        fs.setRootDirectory(dir.getAbsoluteFile());
        var file = fs.getRoot().getFileObject("Layers.j3o");
        if (file == null) {
            file = fs.getRoot().createData("Layers.j3o");
        }
        Class<?> loaderType = Class.forName("com.jme3.gde.core.assets.AnimationEditorSmoke$Loader");
        Constructor<?> ctor = loaderType.getDeclaredConstructor();
        ctor.setAccessible(true);
        UniFileLoader loader = (UniFileLoader) ctor.newInstance();
        BinaryModelDataObject data = (BinaryModelDataObject) loader.findDataObject(file, new HashSet<>());
        Method setModel = data.getClass().getDeclaredMethod("model", Node.class);
        setModel.setAccessible(true);
        setModel.invoke(data, actor);
        SwingUtilities.invokeAndWait(() -> {
            try {
                AnimationEditorTopComponent editor = new AnimationEditorTopComponent(data, actor, List.of(actor));
                Method read = AnimationEditorTopComponent.class.getDeclaredMethod("graph");
                read.setAccessible(true);
                require(((AnimationGraph) read.invoke(editor)).encode().equals(graph.encode()), "Editor round trip");
                AnimationLayersPanel panel = (AnimationLayersPanel) field(editor, "layersPanel");
                click(panel, "Remove");
                require(((AnimationGraph) read.invoke(editor)).layers.isEmpty(), "Remove layer");
                editor.getUndoRedo().undo();
                require(((AnimationGraph) read.invoke(editor)).encode().equals(graph.encode()), "Undo restores layer");
                editor.getUndoRedo().redo();
                require(((AnimationGraph) read.invoke(editor)).layers.isEmpty(), "Redo removes layer");
                editor.getUndoRedo().undo();
                AnimationEditorSupport.saveSnapshot(data, actor);
                ((Timer) field(editor, "timer")).stop();
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        });
        Node loaded = (Node) new BinaryImporter().load(new java.io.File(dir, "Layers.j3o"));
        loaded.updateLogicalState(.01f);
        try (AnimationGraphPlayer player = AnimationGraphPlayer.attach(loaded)) {
            player.setBoolean("IsAiming", true);
            loaded.updateLogicalState(.01f);
            loaded.updateLogicalState(.2f);
            require(player.getLayerStateName(result.get(0).name).equals("Aim"), "Aim");
            player.trigger("Shot");
            loaded.updateLogicalState(.01f);
            require(player.getLayerStateName(result.get(0).name).equals("Fire"), "Fire");
            loaded.updateLogicalState(.2f);
            loaded.updateLogicalState(1.1f);
            require(player.getLayerStateName(result.get(0).name).equals("Aim"), "Fire completes and returns to Aim");
        }
        System.out.println("ANIMATION_LAYERS_NATIVE_EMPTY_TEMPLATE_SAVE_UNDO_RUNTIME_PASS");
        System.exit(0);
    }
    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void verifyNodeLabels(Component dialog) throws Exception {
        JComponent graph = find(dialog, JPanel.class).stream()
                .filter(panel -> panel.getClass().getName().endsWith("$Graph")).findFirst().orElseThrow();
        var states = (javax.swing.table.DefaultTableModel) field(graph, "states");
        Object original = states.getValueAt(0, 0);
        String longName = "A very long upper body state name <full text>";
        try {
            states.setValueAt(longName, 0, 0);
            int x = Integer.parseInt(states.getValueAt(0, 6).toString());
            int y = Integer.parseInt(states.getValueAt(0, 7).toString());
            String tooltip = graph.getToolTipText(new java.awt.event.MouseEvent(graph,
                    java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, x + 15, y + 25, 0, false));
            require(tooltip.contains("A very long upper body state name &lt;full text&gt;")
                    && tooltip.contains("Empty (base passes through)"), "Full escaped node tooltip");
            var image = new java.awt.image.BufferedImage(700, 200, java.awt.image.BufferedImage.TYPE_INT_RGB);
            graph.setSize(700, 200);
            java.awt.Graphics2D graphics = image.createGraphics();
            try {
                graph.paint(graphics);
                Method fit = graph.getClass().getDeclaredMethod("ellipsize", java.awt.Graphics2D.class, String.class, int.class);
                fit.setAccessible(true);
                graphics.setFont(graph.getFont());
                String fitted = (String) fit.invoke(null, graphics, longName, 130);
                require(fitted.endsWith("...") && graphics.getFontMetrics().stringWidth(fitted) <= 130,
                        "Long node label uses ellipsis within width");
            } finally {
                graphics.dispose();
            }
            int background = graph.getBackground().getRGB() & 0xffffff;
            for (int yy = y; yy < y + 60; yy++) {
                for (int xx = x + 150; xx < x + 400; xx++) {
                    require((image.getRGB(xx, yy) & 0xffffff) == background, "Node text stays inside node bounds");
                }
            }
            require(graph.getToolTipText(new java.awt.event.MouseEvent(graph,
                    java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, 650, 180, 0, false)) == null,
                    "No node tooltip outside a node");
        } finally {
            states.setValueAt(original, 0, 0);
        }
    }
    private static <T> List<T> find(Component component, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (type.isInstance(component)) {
            found.add(type.cast(component));
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                found.addAll(find(child, type));
            }
        }
        return found;
    }
    private static void click(Component root, String label) {
        for (JButton button : find(root, JButton.class)) {
            if (button.getText().equals(label)) {
                button.doClick(0);
                return;
            }
        }
        throw new AssertionError("Missing button " + label);
    }
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
