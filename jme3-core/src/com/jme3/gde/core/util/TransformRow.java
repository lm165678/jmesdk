/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.util;

import com.jme3.gde.core.properties.SceneExplorerProperty;
import com.jme3.gde.core.properties.ScenePropertyChangeListener;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.DefaultEditorKit;
import org.openide.util.Exceptions;

/**
 * Local transform editor on the EDT. SceneExplorerProperty owns render-thread
 * synchronization, undo and dirty notification. A drag commits once on release.
 * <pre>
 * 第一步：在场景树选择一个物体，点击 Properties 中的 Local Translation、Rotation 或 Scale。
 * 第二步：左右拖动轴值，在 3DViewer 中实时预览。Shift 微调，松开提交，Esc 还原。旋转使用度。
 * 第三步：点击复制按钮，在另一行按 Ctrl+V 粘贴 [1, 2, 3] 或 1,2,3。Ctrl+Z 撤销。
 * </pre>
 */
final class TransformRow extends JPanel {
    private static final Color[] COLORS = {new Color(0xf16b69), new Color(0x87cc72), new Color(0x62adf4)};
    final SceneExplorerProperty<?> property;
    private final boolean rotation;
    private final Supplier<Clipboard> clipboard;
    private final JTextField summary = new JTextField(1);
    private final JTextField[] axes = new JTextField[3];
    private final JPanel details = new JPanel(new GridLayout(1, 3, 6, 0));
    private final ScenePropertyChangeListener listener = (type, name, old, value) -> refresh();
    private final JButton toggle;
    private boolean detached;
    private float[] values;
    private JTextField editing;
    private String initial;
    private boolean dragging;
    private float[] dragBase;

    static boolean supports(SceneExplorerProperty<?> property) {
        return switch (property.getName()) {
            case "Local Translation", "Local Scale" -> property.getValueType() == Vector3f.class;
            case "Local Rotation" -> property.getValueType() == Quaternion.class;
            default -> false;
        };
    }

    TransformRow(SceneExplorerProperty<?> property, boolean open, Consumer<Boolean> onToggle) {
        this(property, open, onToggle, () -> Toolkit.getDefaultToolkit().getSystemClipboard());
    }

    TransformRow(SceneExplorerProperty<?> property, boolean open, Consumer<Boolean> onToggle,
            Supplier<Clipboard> clipboard) {
        super(new BorderLayout());
        this.clipboard = clipboard;
        this.property = property;
        rotation = property.getValueType() == Quaternion.class;
        setName(property.getName());
        JPanel header = new JPanel(new BorderLayout(6, 0));
        toggle = button("", "Expand or collapse " + getName());
        toggle.addActionListener(event -> {
            expand(!details.isVisible());
            onToggle.accept(details.isVisible());
        });
        toggle.setHorizontalAlignment(JButton.LEADING);
        header.add(toggle, BorderLayout.WEST);
        summary.setBorder(BorderFactory.createEmptyBorder(3, 3, 3, 3));
        summary.setOpaque(false);
        configure(summary, -1);
        header.add(summary, BorderLayout.CENTER);
        JButton copy = button("\u29c9", "Copy " + getName());
        copy.setName("copy");
        copy.addActionListener(event -> {
            if (values != null) {
                try {
                    clipboard.get().setContents(new StringSelection(vector(values)), null);
                } catch (IllegalStateException busy) {
                    Toolkit.getDefaultToolkit().beep();
                }
            }
        });
        header.add(copy, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        details.setBorder(BorderFactory.createEmptyBorder(3, 6, 7, 6));
        for (int i = 0; i < 3; i++) {
            details.add(axis(i));
        }
        add(details, BorderLayout.CENTER);
        expand(open);
        setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Table.gridColor")));
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(
                KeyStroke.getKeyStroke(KeyEvent.VK_C, ActionEvent.CTRL_MASK), "copyVector");
        getActionMap().put("copyVector", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                copy.doClick(0);
            }
        });
        if (property.canWrite()) {
            getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(
                    KeyStroke.getKeyStroke(KeyEvent.VK_V, ActionEvent.CTRL_MASK), "pasteVector");
            getActionMap().put("pasteVector", summary.getActionMap().get(DefaultEditorKit.pasteAction));
        }
        property.addPropertyChangeListener(listener);
        refresh();
    }

    @Override
    public void doLayout() {
        // Align the three vector summaries, leaving enough space in a narrow dock.
        int width = Math.max(toggle.getFontMetrics(toggle.getFont()).stringWidth("Local Translation") + 32,
                getWidth() * 36 / 100);
        if (toggle.getPreferredSize().width != width) {
            toggle.setPreferredSize(new java.awt.Dimension(width, toggle.getPreferredSize().height));
        }
        super.doLayout();
    }

    private void expand(boolean open) {
        details.setVisible(open);
        toggle.setText((open ? "\u25be  " : "\u25b8  ") + getName());
    }

    private static JButton button(String text, String tip) {
        JButton button = new JButton(text);
        button.setToolTipText(tip);
        button.setMargin(new Insets(3, 4, 3, 4));
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        return button;
    }

    private JPanel axis(int index) {
        String name = "XYZ".substring(index, index + 1);
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(UIManager.getColor("TextField.background"));
        panel.setBorder(BorderFactory.createLineBorder(UIManager.getColor("Table.gridColor")));
        JButton minus = button("\u25c2 " + name, "Decrease " + name);
        minus.setForeground(COLORS[index]);
        JButton plus = button("\u25b8", "Increase " + name);
        minus.setEnabled(property.canWrite());
        plus.setEnabled(property.canWrite());
        minus.addActionListener(event -> step(index, -1));
        plus.addActionListener(event -> step(index, 1));
        panel.add(minus, BorderLayout.WEST);
        panel.add(plus, BorderLayout.EAST);
        JTextField field = new JTextField(1);
        axes[index] = field;
        field.setHorizontalAlignment(JTextField.CENTER);
        field.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        configure(field, index);
        if (property.canWrite()) {
            field.setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
            MouseAdapter drag = new MouseAdapter() {
                private int start;

                @Override
                public void mousePressed(MouseEvent event) {
                    if (!detached && SwingUtilities.isLeftMouseButton(event) && values != null) {
                        start = event.getXOnScreen();
                        dragBase = values.clone();
                    }
                }

                @Override
                public void mouseDragged(MouseEvent event) {
                    int pixels = event.getXOnScreen() - start;
                    if (dragBase == null || (!dragging && Math.abs(pixels) < 3)) {
                        return;
                    }
                    dragging = true;
                    float[] next = dragBase.clone();
                    next[index] += pixels * stepSize() * (event.isShiftDown() ? 0.1f : 1f);
                    if (Float.isFinite(next[index])) {
                        preview(next);
                        display(next);
                        field.setCaretPosition(0);
                    }
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    if (!SwingUtilities.isLeftMouseButton(event)) {
                        return;
                    }
                    if (dragging) {
                        editing = null;
                        // A round trip through Euler angles can change an untouched quaternion.
                        if (values[index] == dragBase[index]) {
                            cancelDrag();
                            refresh();
                        } else {
                            dragging = false;
                            if (!property.finishPreview(true)) {
                                commit(values);
                            }
                        }
                        toggle.requestFocusInWindow();
                    }
                    dragBase = null;
                }
            };
            field.addMouseListener(drag);
            field.addMouseMotionListener(drag);
        }
        panel.add(field);
        return panel;
    }

    private void configure(JTextField field, int axis) {
        field.setName(axis < 0 ? "vector" : "XYZ".substring(axis, axis + 1));
        field.getAccessibleContext().setAccessibleName(getName() + " " + field.getName());
        field.setEditable(property.canWrite());
        if (!property.canWrite()) {
            return;
        }
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent event) {
                if (values != null && !dragging) {
                    editing = field;
                    initial = axis < 0 ? vector(values) : number(values[axis]);
                    field.setText(initial);
                    field.selectAll();
                }
            }

            @Override
            public void focusLost(FocusEvent event) {
                if (editing == field && !dragging) {
                    finish(field, axis);
                }
            }
        });
        field.addActionListener(event -> {
            finish(field, axis);
            toggle.requestFocusInWindow();
        });
        field.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancelTransform");
        field.getActionMap().put("cancelTransform", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                editing = null;
                cancelDrag();
                refresh();
                toggle.requestFocusInWindow();
            }
        });
        field.getActionMap().put(DefaultEditorKit.pasteAction, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                try {
                    String text = (String) clipboard.get().getData(DataFlavor.stringFlavor);
                    if (axis >= 0 && !text.contains(",") && !text.contains("[")) {
                        field.replaceSelection(text.strip());
                        return;
                    }
                    float[] parsed = parse(text);
                    editing = null;
                    commit(parsed);
                    toggle.requestFocusInWindow();
                } catch (java.io.IOException | java.awt.datatransfer.UnsupportedFlavorException
                        | IllegalStateException | IllegalArgumentException invalid) {
                    Toolkit.getDefaultToolkit().beep();
                }
            }
        });
    }

    private float stepSize() {
        return rotation ? 1f : 0.01f;
    }

    private void step(int index, int direction) {
        if (values != null) {
            float[] next = values.clone();
            next[index] += direction * stepSize();
            commit(next);
        }
    }

    private void finish(JTextField field, int axis) {
        if (detached || values == null || dragging) {
            return;
        }
        editing = null;
        try {
            String text = field.getText();
            if (text.equals(initial)) {
                display(values);
            } else if (axis < 0 || text.contains(",")) {
                commit(parse(text));
            } else {
                float[] next = values.clone();
                next[axis] = scalar(text);
                commit(next);
            }
        } catch (IllegalArgumentException invalid) {
            Toolkit.getDefaultToolkit().beep();
            refresh();
        }
    }

    static float[] parse(String input) {
        String text = input.strip();
        if (text.startsWith("[") && text.endsWith("]")) {
            text = text.substring(1, text.length() - 1);
        }
        String[] parts = text.split(",", -1);
        if (parts.length != 3) {
            throw new IllegalArgumentException("Expected x, y, z");
        }
        return new float[]{scalar(parts[0]), scalar(parts[1]), scalar(parts[2])};
    }

    private static float scalar(String text) {
        float value = Float.parseFloat(text.strip().replaceFirst("°$", ""));
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("Expected a finite number");
        }
        return value;
    }

    private Object sceneValue(float[] next) {
        if (rotation) {
            return new Quaternion().fromAngles((float) Math.toRadians(next[0]),
                    (float) Math.toRadians(next[1]), (float) Math.toRadians(next[2]));
        }
        return new Vector3f(next[0], next[1], next[2]);
    }

    @SuppressWarnings("unchecked")
    private void preview(float[] next) {
        ((SceneExplorerProperty<Object>) property).previewValue(sceneValue(next));
    }

    private void cancelDrag() {
        dragBase = null;
        if (dragging) {
            dragging = false;
            property.finishPreview(false);
        }
    }

    @SuppressWarnings("unchecked")
    private void commit(float[] next) {
        if (detached || !property.canWrite()) {
            return;
        }
        Object value = sceneValue(next);
        try {
            if (!value.equals(property.getValue())) {
                ((SceneExplorerProperty<Object>) property).setValue(value);
            }
            display(next);
        } catch (ReflectiveOperationException | IllegalArgumentException failure) {
            Exceptions.printStackTrace(failure);
            refresh();
        }
    }

    private void refresh() {
        if (detached || dragging) {
            return;
        }
        try {
            Object value = property.getValue();
            if (value instanceof Vector3f vector) {
                display(new float[]{vector.x, vector.y, vector.z});
            } else if (value instanceof Quaternion quaternion) {
                float[] angles = quaternion.toAngles(null);
                for (int i = 0; i < 3; i++) {
                    angles[i] = (float) Math.toDegrees(angles[i]);
                }
                display(angles);
            }
        } catch (ReflectiveOperationException failure) {
            Exceptions.printStackTrace(failure);
        }
    }

    private void display(float[] next) {
        values = next;
        if (editing != summary || dragging) {
            summary.setText(vector(next));
            summary.setCaretPosition(0);
        }
        for (int i = 0; i < 3; i++) {
            if (editing != axes[i] || dragging) {
                axes[i].setText(String.format(Locale.ROOT, "%.4f", next[i]) + (rotation ? "°" : ""));
            }
        }
    }

    private static String vector(float[] value) {
        return "[" + number(value[0]) + ", " + number(value[1]) + ", " + number(value[2]) + "]";
    }

    private static String number(float value) {
        String text = Float.toString(value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    void detach() {
        cancelDrag();
        detached = true;
        property.removePropertyChangeListener(listener);
    }
}
