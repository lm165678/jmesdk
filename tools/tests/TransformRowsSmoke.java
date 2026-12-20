package com.jme3.gde.core.util;

import com.jme3.gde.core.properties.SceneExplorerProperty;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import org.openide.explorer.propertysheet.PropertySheet;
import org.openide.nodes.AbstractNode;
import org.openide.nodes.Children;
import org.openide.nodes.Sheet;

/** Isolated NetBeans sheet with an in-memory setter instead of a running game. */
public final class TransformRowsSmoke {
    private static final class Value extends SceneExplorerProperty<Object> {
        int changes;

        Value(String field, Class<?> type, Object initial) throws Exception {
            super(new Node(), type, "getLocal" + field, "setLocal" + field);
            setName("Local " + field);
            objectLocal = initial;
        }

        Object object() {
            return objectLocal;
        }

        @Override
        public void setValue(Object next) {
            objectLocal = next;
            changes++;
        }
    }

    private static final class Selection extends AbstractNode {
        final Value translation = new Value("Translation", Vector3f.class, new Vector3f(-8.309724f, 0.12309231f, 7.05319f));
        final Value rotation = new Value("Rotation", Quaternion.class, new Quaternion().fromAngles(-1.5707964f, 0, 0));
        final Value scale = new Value("Scale", Vector3f.class, new Vector3f(4.72689f, 4.541433f, 1.7659214f));

        Selection() throws Exception {
            super(Children.LEAF);
            Sheet sheet = new Sheet();
            Sheet.Set set = Sheet.createPropertiesSet();
            set.setDisplayName("Spatial");
            set.put(translation);
            set.put(rotation);
            set.put(scale);
            sheet.put(set);
            setSheet(sheet);
        }
    }

    private static <T> List<T> children(Container parent, Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child)) {
                result.add(type.cast(child));
            }
            if (child instanceof Container nested) {
                result.addAll(children(nested, type));
            }
        }
        return result;
    }

    private static void layout(Container root) {
        root.doLayout();
        for (Component child : root.getComponents()) {
            if (child instanceof Container nested) {
                layout(nested);
            }
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    private static PropertySheet sheet;
    private static Selection selection;

    private static void start() {
        try {
            com.formdev.flatlaf.FlatDarkLaf.setup();
            selection = new Selection();
            sheet = new PropertySheet();
            sheet.setSize(700, 480);
            TransformRows.attach(sheet);
            sheet.setNodes(new org.openide.nodes.Node[]{selection});
            layout(sheet);
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private static void expand() {
        var rows = children(sheet, TransformRow.class);
        check(rows.size() == 3, "Expected three local rows, got " + rows.size());
        for (TransformRow row : rows) {
            children(row, JButton.class).get(0).doClick(0);
        }
    }

    private static void edit() {
        layout(sheet);
        var rows = children(sheet, TransformRow.class);
        var row = rows.get(0);
        check(row.getHeight() > 40 && row.getY() + row.getHeight() <= rows.get(1).getY(), "Overlap");
        if (System.getProperty("output") != null) {
            var image = new java.awt.image.BufferedImage(700, 320, java.awt.image.BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            sheet.printAll(graphics);
            sheet.printAll(graphics);
            graphics.dispose();
            try {
                javax.imageio.ImageIO.write(image, "png", new java.io.File(System.getProperty("output")));
            } catch (java.io.IOException failure) {
                throw new RuntimeException(failure);
            }
        }
        JTextField vector = children(row, JTextField.class).get(0);
        vector.setText("[1, 2, 3]");
        vector.postActionEvent();
        check(selection.translation.object().equals(new Vector3f(1, 2, 3)), "Vector edit");
        JTextField x = children(row, JTextField.class).get(1);
        for (int event : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_RELEASED}) {
            boolean pressed = event == MouseEvent.MOUSE_PRESSED;
            x.dispatchEvent(new MouseEvent(x, event, 1, MouseEvent.BUTTON1_DOWN_MASK, 5, 5,
                    pressed ? 5 : 105, 5, 1, false, event == MouseEvent.MOUSE_DRAGGED ? 0 : 1));
        }
        check(selection.translation.changes == 2 && selection.translation.object().equals(new Vector3f(2, 2, 3)),
                "One drag should commit exactly once");
        var clipboard = new java.awt.datatransfer.Clipboard("test");
        var editor = new TransformRow(selection.translation, true, ignored -> {}, () -> clipboard);
        children(editor, JButton.class).get(1).doClick(0);
        var receiver = new TransformRow(selection.scale, true, ignored -> {}, () -> clipboard);
        receiver.getActionMap().get("pasteVector").actionPerformed(null);
        check(selection.scale.object().equals(selection.translation.object()), "Copy and paste triple");
        clipboard.setContents(new java.awt.datatransfer.StringSelection("1,2,3"), null);
        var z = children(receiver, JTextField.class).get(3);
        Object paste = z.getInputMap().get(KeyStroke.getKeyStroke("ctrl V"));
        z.getActionMap().get(paste).actionPerformed(null);
        check(selection.scale.object().equals(new Vector3f(1, 2, 3)), "Paste triple into axis");
        receiver.detach();
        editor.detach();
        JTextField rotation = children(rows.get(1), JTextField.class).get(0);
        rotation.setText("0,90,0");
        rotation.postActionEvent();
        check(Math.abs(((Quaternion) selection.rotation.object()).toAngles(null)[1] - Math.PI / 2) < 0.001, "Degrees");
        children(rows.get(2), JButton.class).get(3).doClick(0);
        check(selection.scale.changes == 3, "Scale arrow");
        sheet.setSize(310, 480);
        layout(sheet);
        for (String input : List.of("[1,2", "NaN,1,2", "0,Infinity,0", "1,2,3,4", "1,,3")) {
            try {
                TransformRow.parse(input);
                throw new AssertionError(input);
            } catch (IllegalArgumentException expected) {
                // Reject the entire triple.
            }
        }
    }

    private static void narrow() {
        layout(sheet);
        for (TransformRow row : children(sheet, TransformRow.class)) {
            for (var field : children(row, JTextField.class)) {
                check(field.getWidth() > 26, "Squeezed axis " + field.getName());
            }
        }
        sheet.setNodes(new org.openide.nodes.Node[0]);
    }

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(TransformRowsSmoke::start);
        Thread.sleep(500);
        SwingUtilities.invokeAndWait(TransformRowsSmoke::expand);
        SwingUtilities.invokeAndWait(TransformRowsSmoke::edit);
        SwingUtilities.invokeAndWait(TransformRowsSmoke::narrow);
        Thread.sleep(500);
        SwingUtilities.invokeAndWait(() -> check(children(sheet, TransformRow.class).isEmpty(), "Stale selection"));
        System.out.println("TRANSFORM_ROWS_PASS");
    }
}
