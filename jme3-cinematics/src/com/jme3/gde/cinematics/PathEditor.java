package com.jme3.gde.cinematics;

import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.math.Vector3f;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.Collection;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import org.openide.filesystems.FileObject;

/**
 * Path authoring on EDT. Geometry edits and timing edits use the same movie
 * history. The Viewer overlay works on a separate snapshot during each drag.
 * <pre>
 * 第一步：保存场景，添加 PATH 轨道，选择角色移动根节点或 Output camera。
 * 第二步：在 Path options 选择曲线和可选地形。打开 Edit in Viewer，单击添加，
 * 拖动修改，Shift 单击在选中点后插入，Alt 单击删除，紫色手柄调整贝塞尔曲线。
 * 第三步：在时间线上拖动进度关键帧，在 Edit key 设置路程百分比和加减速。
 * 第四步：关闭 Edit in Viewer 恢复常规选取，保存独立电影 J3O。撤销或删除轨道即可还原。
 * </pre>
 */
final class PathEditor extends JPanel {
    private final DefaultTableModel rows = new DefaultTableModel(new String[]{
            "Point", "World X", "World Y", "World Z", "Bézier in Δ", "Bézier out Δ"}, 0);
    private final JTable table = new JTable(rows);
    private final JToggleButton edit = new JToggleButton("Edit in Viewer");
    private final JLabel info = new JLabel();
    private final Consumer<Runnable> change;
    private final Consumer<String> status;
    private final Collection<String> targets;
    private final Collection<String> terrains;
    private MovieSequence.Track track;
    private ViewerPathTool tool;
    private FileObject source;
    private boolean refreshing;
    private int frame;
    private int selection = -1;

    PathEditor(Consumer<Runnable> change, Consumer<String> status, Collection<String> targets,
            Collection<String> terrains, Runnable progressKey) {
        super(new BorderLayout(4, 3));
        this.change = change;
        this.status = status;
        this.targets = targets;
        this.terrains = terrains;
        table.setDefaultEditor(Object.class, null);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!refreshing && !e.getValueIsAdjusting()) {
                selection = table.getSelectedRow();
                overlay();
            }
        });
        add(new JScrollPane(table), BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        button(buttons, "Path options", this::options);
        edit.addActionListener(e -> toggle());
        buttons.add(edit);
        button(buttons, "Capture point", this::capture);
        button(buttons, "Add XYZ", () -> pointDialog(true));
        button(buttons, "Edit point", () -> pointDialog(false));
        button(buttons, "Delete", this::delete);
        button(buttons, "↑", () -> move(-1));
        button(buttons, "↓", () -> move(1));
        button(buttons, "Progress key", progressKey);
        JScrollPane actions = new JScrollPane(buttons, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
                JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        actions.setPreferredSize(new java.awt.Dimension(200, buttons.getPreferredSize().height + 20));
        add(actions, BorderLayout.NORTH);
        add(info, BorderLayout.SOUTH);
        info.setText("Select a PATH track to edit its waypoints.");
    }

    private void button(JPanel panel, String name, Runnable action) {
        JButton button = new JButton(name);
        button.addActionListener(e -> {
            if (track != null) {
                action.run();
            }
        });
        panel.add(button);
    }

    void refresh(MovieSequence.Track next, FileObject file, int at) {
        if (next != null && next.path == null) {
            next = null;
        }
        if (track != next) {
            stop();
            selection = -1;
        }
        source = file;
        track = next;
        refreshing = true;
        try {
            rows.setRowCount(0);
            edit.setEnabled(next != null);
            if (next == null) {
                info.setText("Select a PATH track to edit its waypoints.");
                return;
            }
            for (var p : next.path.points) {
                rows.addRow(new Object[]{rows.getRowCount() + 1, p.position().x, p.position().y,
                        p.position().z, handle(p.incoming()), handle(p.outgoing())});
            }
            selection = Math.min(selection, rows.getRowCount() - 1);
            if (selection >= 0) {
                table.setRowSelectionInterval(selection, selection);
                table.scrollRectToVisible(table.getCellRect(selection, 0, true));
            }
        } finally {
            refreshing = false;
        }
        cursor(at);
    }

    private static String handle(Vector3f offset) {
        return offset == null ? "Auto" : offset.toString();
    }

    void cursor(int at) {
        frame = at;
        if (track != null) {
            info.setText(String.format(Locale.ROOT, "  %s   ·   %s   ·   %.1f%%   ·   %s   ·   %s",
                    track.path.curve, track.path.facing, MoviePath.progress(track, frame) * 100,
                    track.path.terrain.isEmpty() ? "Free XYZ" : "Ground Y + " + track.path.clearance,
                    track.target));
            overlay();
        }
    }

    private void overlay() {
        if (tool != null) {
            tool.show(track.path.copy(), selection, MoviePath.progress(track, frame));
        }
    }

    void stop() {
        if (tool != null) {
            tool.close();
            tool = null;
        }
        edit.setSelected(false);
    }

    private void toggle() {
        if (!edit.isSelected() || track == null) {
            stop();
            status.accept("Viewer selection restored");
            return;
        }
        try {
            tool = new ViewerPathTool(source, result -> {
                selection = result.selected();
                if (result.changedPath() != null) {
                    change.accept(() -> track.path.replacePoints(result.changedPath()));
                } else if (selection >= 0) {
                    table.setRowSelectionInterval(selection, selection);
                }
            }, message -> {
                stop();
                status.accept(message);
            });
            status.accept("Click to add · Drag to move · Shift-click to insert · Alt-click to delete · Ctrl-drag for height");
            overlay();
        } catch (RuntimeException ex) {
            stop();
            status.accept(ex.getMessage());
        }
    }

    private void capture() {
        SceneApplication app = SceneApplication.getExistingApplication();
        MovieSequence.Track owner = track;
        try {
            var request = ViewerPathTool.requireScene(app, source);
            app.enqueue(() -> {
                try {
                    if (app.getCurrentSceneRequest() != request) {
                        return null;
                    }
                    Vector3f point = MoviePath.CAMERA.equals(owner.target) ? app.getCamera().getLocation().clone()
                            : MoviePlayback.resolve(request.getRootNode(), owner.target).getWorldTranslation().clone();
                    EventQueue.invokeLater(() -> {
                        if (owner == track && app.getCurrentSceneRequest() == request) {
                            append(new MoviePath.Point(point));
                        }
                    });
                } catch (RuntimeException ex) {
                    EventQueue.invokeLater(() -> status.accept(ex.getMessage()));
                }
                return null;
            });
        } catch (RuntimeException ex) {
            status.accept(ex.getMessage());
        }
    }

    private void append(MoviePath.Point point) {
        selection = track.path.points.size();
        change.accept(() -> track.path.points.add(point));
    }

    private void delete() {
        if (selection >= 0) {
            change.accept(() -> track.path.points.remove(selection));
        }
    }

    private void move(int direction) {
        int old = selection;
        int next = old + direction;
        if (old >= 0 && next >= 0 && next < rows.getRowCount()) {
            selection = next;
            change.accept(() -> java.util.Collections.swap(track.path.points, old, next));
        }
    }

    private static JSpinner number(float value) {
        return new JSpinner(new SpinnerNumberModel((double) value, -10000000, 10000000, .1));
    }

    private static float value(JSpinner field) {
        return ((Number) field.getValue()).floatValue();
    }

    private static void row(JPanel panel, String label, JComponent component) {
        panel.add(new JLabel(label));
        panel.add(component);
    }

    /** Limit the layout cost of long scene paths and allow searching by node name. */
    static JTextField targetFilter(Collection<String> choices, JComboBox<String> box) {
        box.setPrototypeDisplayValue("./000:Scene/000:Character/000:Target");
        String[] paths = choices.toArray(String[]::new);
        box.setModel(new DefaultComboBoxModel<>(paths));
        JTextField field = new JTextField();
        field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void filter() {
                String query = field.getText().strip().toLowerCase(Locale.ROOT);
                Object previous = box.getSelectedItem();
                String[] matches = query.isEmpty() ? paths : java.util.Arrays.stream(paths)
                        .filter(value -> value.toLowerCase(Locale.ROOT).contains(query))
                        .toArray(String[]::new);
                box.setModel(new DefaultComboBoxModel<>(matches));
                if (java.util.Arrays.asList(matches).contains(previous)) {
                    box.setSelectedItem(previous);
                }
            }

            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent event) {
                filter();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent event) {
                filter();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent event) {
                filter();
            }
        });
        box.addPropertyChangeListener("enabled", event -> field.setEnabled(box.isEnabled()));
        return field;
    }

    private void options() {
        MoviePath p = track.path;
        boolean camera = MoviePath.CAMERA.equals(track.target);
        JPanel panel = new JPanel(new GridLayout(0, 2, 8, 7));
        JComboBox<MoviePath.Curve> curve = new JComboBox<>(MoviePath.Curve.values());
        curve.setSelectedItem(p.curve);
        row(panel, "Curve", curve);
        JComboBox<MoviePath.Facing> facing = new JComboBox<>(MoviePath.Facing.values());
        if (!camera) {
            facing.removeItem(MoviePath.Facing.LOOK_AT);
        }
        facing.setSelectedItem(p.facing);
        row(panel, "Orientation", facing);
        JComboBox<String> ground = new JComboBox<>();
        ground.addItem("Free XYZ");
        terrains.forEach(ground::addItem);
        if (!p.terrain.isEmpty()) {
            ground.setSelectedItem(p.terrain);
        }
        row(panel, "Follow terrain", ground);
        JSpinner height = number(p.clearance);
        row(panel, "Height above ground", height);
        JComboBox<String> look = new JComboBox<>();
        JSpinner aim = number(p.lookHeight);
        JSpinner yaw = number(p.yaw);
        if (camera) {
            row(panel, "Find look-at node", targetFilter(targets, look));
            if (!p.lookAt.isEmpty()) {
                look.setSelectedItem(p.lookAt);
            }
            row(panel, "LOOK_AT target", look);
            row(panel, "Aim above target", aim);
        } else {
            row(panel, "Heading offset (degrees)", yaw);
        }
        if (JOptionPane.showConfirmDialog(this, panel, "Path options", JOptionPane.OK_CANCEL_OPTION)
                == JOptionPane.OK_OPTION) {
            change.accept(() -> {
                p.curve = (MoviePath.Curve) curve.getSelectedItem();
                p.facing = (MoviePath.Facing) facing.getSelectedItem();
                p.terrain = ground.getSelectedIndex() == 0 ? "" : (String) ground.getSelectedItem();
                p.clearance = value(height);
                p.yaw = value(yaw);
                p.lookAt = camera ? java.util.Objects.toString(look.getSelectedItem(), "") : "";
                p.lookHeight = value(aim);
            });
        }
    }

    private static JSpinner[] xyz(JPanel panel, String title, Vector3f vector) {
        JSpinner[] fields = {number(vector.x), number(vector.y), number(vector.z)};
        for (int i = 0; i < 3; i++) {
            row(panel, title + " " + "XYZ".charAt(i), fields[i]);
        }
        return fields;
    }

    private static Vector3f vector(JSpinner[] fields) {
        return new Vector3f(value(fields[0]), value(fields[1]), value(fields[2]));
    }

    private void pointDialog(boolean add) {
        if (!add && selection < 0) {
            return;
        }
        MoviePath p = track.path;
        JPanel panel = new JPanel(new GridLayout(0, 2, 8, 5));
        MoviePath.Point point = add ? new MoviePath.Point(new Vector3f()) : p.points.get(selection);
        var position = xyz(panel, "World", point.position());
        position[1].setEnabled(p.terrain.isEmpty());
        JCheckBox autoIn = new JCheckBox("Auto", point.incoming() == null);
        JCheckBox autoOut = new JCheckBox("Auto", point.outgoing() == null);
        boolean handles = !add && p.curve == MoviePath.Curve.BEZIER;
        JSpinner[] in = null;
        JSpinner[] out = null;
        if (handles) {
            row(panel, "Incoming handle", autoIn);
            in = xyz(panel, "Incoming Δ", PathSampler.handle(p, selection, false));
            row(panel, "Outgoing handle", autoOut);
            out = xyz(panel, "Outgoing Δ", PathSampler.handle(p, selection, true));
        }
        if (JOptionPane.showConfirmDialog(this, panel, "World point", JOptionPane.OK_CANCEL_OPTION)
                == JOptionPane.OK_OPTION) {
            if (add) {
                append(new MoviePath.Point(vector(position)));
            } else {
                MoviePath.Point replacement = new MoviePath.Point(vector(position),
                        handles ? (autoIn.isSelected() ? null : vector(in)) : point.incoming(),
                        handles ? (autoOut.isSelected() ? null : vector(out)) : point.outgoing());
                change.accept(() -> p.points.set(selection, replacement));
            }
        }
    }
}
