package com.jme3.gde.core.assets;

import com.jme3.anim.AnimComposer;
import com.jme3.anim.AnimTrack;
import com.jme3.anim.Joint;
import com.jme3.anim.TransformTrack;
import com.jme3.anim.graph.AnimationGraph;
import com.jme3.anim.graph.AnimationGraph.*;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Color;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.*;

/**
 * EDT-owned masked layer drafts. Apply commits one editor undo step; cancel leaves
 * the definition untouched. Parameters are shared with the controller, never copied
 * into a separate editable parameter table. Preview bone focus is temporary.
 * Node titles and captions are clipped and ellipsized; hover reveals full text.
 * <pre>
 * 第一步：Parameters 创建 IsAiming BOOLEAN 和 Shot TRIGGER。
 * 新层默认只有 Empty；选择有效骨骼遮罩即可先保存空层，稍后再添加动画状态。
 * 第二步：Animation layers 添加层，选胸椎分支，然后使用 Aim / Fire template。
 * 第三步：选择瞄准和开枪片段；Fire 非循环，Exit=-2 等待片段结束。
 * 第四步：Apply layer 后 Apply preview，保持 IsAiming=true 并触发 Shot。
 * 第五步：Save J3O；游戏 attach 后使用 setBoolean 和 trigger 驱动。
 * </pre>
 */
final class AnimationLayersPanel extends JPanel {
    private final Supplier<AnimComposer> composer;
    private final Supplier<List<Parameter>> parameters;
    private final Consumer<List<Layer>> commit;
    private final Consumer<List<String>> focus;
    private final DefaultListModel<Layer> model = new DefaultListModel<>();
    private final JList<Layer> list = new JList<>(model);

    AnimationLayersPanel(Supplier<AnimComposer> composer, Supplier<List<Parameter>> parameters,
            Consumer<List<Layer>> commit, Consumer<List<String>> focus) {
        super(new BorderLayout());
        this.composer = composer;
        this.parameters = parameters;
        this.commit = commit;
        this.focus = focus;
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> owner, Object value,
                    int index, boolean selected, boolean focused) {
                Layer layer = (Layer) value;
                return super.getListCellRendererComponent(owner,
                        layer.name + "  [" + layer.mode + ", " + layer.weight + "]", index, selected, focused);
            }
        });
        add(new JLabel("Shared parameters; layers apply from top to bottom. Later layers have priority."), BorderLayout.NORTH);
        add(new JScrollPane(list));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        button(buttons, "Add layer", () -> editLayer(-1));
        button(buttons, "Edit layer", () -> editLayer(list.getSelectedIndex()));
        button(buttons, "Remove", () -> {
            int index = list.getSelectedIndex();
            if (index >= 0) {
                List<Layer> next = values();
                next.remove(index);
                commit.accept(next);
            }
        });
        button(buttons, "Up", () -> move(-1));
        button(buttons, "Down", () -> move(1));
        add(buttons, BorderLayout.SOUTH);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && list.getSelectedIndex() >= 0) {
                    editLayer(list.getSelectedIndex());
                }
            }
        });
    }

    void setLayers(List<Layer> layers) {
        int index = list.getSelectedIndex();
        model.clear();
        layers.forEach(model::addElement);
        if (!layers.isEmpty()) {
            list.setSelectedIndex(Math.max(0, Math.min(index, layers.size() - 1)));
        }
    }

    private List<Layer> values() {
        return java.util.Collections.list(model.elements());
    }

    private void move(int direction) {
        int index = list.getSelectedIndex();
        int target = index + direction;
        if (index >= 0 && target >= 0 && target < model.size()) {
            List<Layer> next = values();
            java.util.Collections.swap(next, index, target);
            commit.accept(next);
            list.setSelectedIndex(target);
        }
    }

    private static void button(JPanel panel, String text, Runnable action) {
        JButton button = new JButton(text);
        button.addActionListener(event -> action.run());
        panel.add(button);
    }

    private void editLayer(int index) {
        AnimComposer owner = composer.get();
        if (owner == null || (index < 0 && model.size() >= 32)) {
            return;
        }
        Layer previous = index < 0 ? null : model.get(index);
        JTextField name = new JTextField(previous == null ? "UpperBody" + (model.size() + 1) : previous.name, 15);
        JTextField entry = new JTextField(previous == null ? "Empty" : previous.entry, 12);
        JComboBox<LayerMode> mode = new JComboBox<>(LayerMode.values());
        mode.setSelectedItem(previous == null ? LayerMode.OVERRIDE : previous.mode);
        JSpinner weight = new JSpinner(new SpinnerNumberModel((double) (previous == null ? 1 : previous.weight), 0, 1, .05));
        DefaultTableModel states = new DefaultTableModel(new String[]{"State", "Clips (| separated; blank = Empty)",
            "Float X", "Samples X or X,Y (| separated)", "Float Y", "Loop", "X", "Y"}, 0);
        DefaultTableModel edges = new DefaultTableModel(new String[]{"From", "To", "Parameter", "Operator",
            "Value", "Fade seconds", "Exit seconds (-1 immediate, -2 clip end)"}, 0);
        if (previous == null) {
            states.addRow(new Object[]{"Empty", "", "", "", "", "true", "20", "20"});
        } else {
            for (State state : previous.states) {
                List<String> samples = new ArrayList<>();
                for (int i = 0; i < state.clips.size(); i++) {
                    samples.add(state.threshold(i) + (state.isTwoDimensional() ? "," + state.sampleY(i) : ""));
                }
                states.addRow(new Object[]{state.name, String.join("|", state.clips), state.parameter,
                    String.join("|", samples), state.parameterY, state.loop, state.x, state.y});
            }
            previous.transitions.forEach(edge -> addEdge(edges, edge));
        }
        JTree mask = mask(owner);
        if (previous != null) {
            List<TreePath> paths = new ArrayList<>();
            var nodes = ((DefaultMutableTreeNode) mask.getModel().getRoot()).depthFirstEnumeration();
            while (nodes.hasMoreElements()) {
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) nodes.nextElement();
                if (node.getUserObject() instanceof Bone && previous.joints.contains(((Bone) node.getUserObject()).path)) {
                    paths.add(new TreePath(node.getPath()));
                }
            }
            mask.setSelectionPaths(paths.toArray(new TreePath[0]));
        }
        mask.addTreeSelectionListener(event -> focus.accept(selected(mask)));
        focus.accept(selected(mask));
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT));
        header.add(new JLabel("Layer"));
        header.add(name);
        header.add(new JLabel("Entry"));
        header.add(entry);
        header.add(mode);
        header.add(new JLabel("Weight"));
        header.add(weight);
        button(header, "Aim / Fire template", () -> template(owner, states, edges, entry));
        JTabbedPane tabs = new JTabbedPane();
        Graph graph = new Graph(states, edges);
        tabs.addTab("State graph", new JScrollPane(graph));
        JTable stateTable = new JTable(states);
        JTable edgeTable = new JTable(edges);
        JComboBox<String> clips = new JComboBox<>(owner.getAnimClipsNames().toArray(new String[0]));
        clips.setEditable(true);
        stateTable.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(clips));
        stateTable.getColumnModel().getColumn(5).setCellEditor(new DefaultCellEditor(new JComboBox<>(new String[]{"true", "false"})));
        edgeTable.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(new JComboBox<>(Operator.values())));
        tabs.addTab("States / blends", table(stateTable, () -> states.addRow(new Object[]{"State" + states.getRowCount(),
            "", "", "", "", "true", 20 + states.getRowCount() * 180, 100})));
        tabs.addTab("Transitions", table(edgeTable, () -> edges.addRow(new Object[]{"", "", "", "ALWAYS", 0, .15, -1})));
        states.addTableModelListener(event -> graph.repaint());
        edges.addTableModelListener(event -> graph.repaint());
        JPanel maskPanel = new JPanel(new BorderLayout());
        maskPanel.add(new JLabel("Selected joint subtrees (Ctrl: multiple)"), BorderLayout.NORTH);
        maskPanel.add(new JScrollPane(mask));
        maskPanel.setPreferredSize(new Dimension(240, 400));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, maskPanel, tabs);
        split.setResizeWeight(.25);
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(header, BorderLayout.NORTH);
        panel.add(split);
        panel.add(new JLabel("Empty passes through the base pose. Drag nodes to move; right-drag to connect. ADDITIVE references the initial local pose."), BorderLayout.SOUTH);
        panel.setPreferredSize(new Dimension(1050, 570));
        try {
            while (JOptionPane.showConfirmDialog(this, panel, "Animation layer", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
                try {
                    stop(stateTable);
                    stop(edgeTable);
                    List<State> ss = readStates(states);
                    List<Transition> ts = new ArrayList<>();
                    for (int i = 0; i < edges.getRowCount(); i++) {
                        ts.add(new Transition(cell(edges, i, 0), cell(edges, i, 1), cell(edges, i, 2),
                                Operator.valueOf(cell(edges, i, 3)), number(edges, i, 4), number(edges, i, 5), number(edges, i, 6)));
                    }
                    Layer layer = new Layer(name.getText().trim(), entry.getText().trim(), ss, ts,
                            selected(mask), (LayerMode) mode.getSelectedItem(), ((Number) weight.getValue()).floatValue());
                    List<Layer> next = values();
                    if (index < 0) {
                        next.add(layer);
                    } else {
                        next.set(index, layer);
                    }
                    new AnimationGraph("Base", parameters.get(), List.of(State.empty("Base", 0, 0)),
                            List.of(), null, null, next).validate(owner);
                    commit.accept(next);
                    break;
                } catch (RuntimeException exception) {
                    JOptionPane.showMessageDialog(this, exception.getMessage(), "Invalid layer", JOptionPane.ERROR_MESSAGE);
                }
            }
        } finally {
            focus.accept(List.of());
        }
    }

    private static JPanel table(JTable table, Runnable add) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(new JScrollPane(table));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        button(buttons, "Add", add);
        button(buttons, "Remove selected", () -> {
            if (table.getSelectedRow() >= 0) {
                ((DefaultTableModel) table.getModel()).removeRow(table.getSelectedRow());
            }
        });
        button(buttons, "Priority up", () -> {
            int row = table.getSelectedRow();
            if (row > 0) {
                ((DefaultTableModel) table.getModel()).moveRow(row, row, row - 1);
                table.setRowSelectionInterval(row - 1, row - 1);
            }
        });
        panel.add(buttons, BorderLayout.SOUTH);
        return panel;
    }

    private void template(AnimComposer owner, DefaultTableModel states, DefaultTableModel edges, JTextField entry) {
        try {
            List<Parameter> ps = parameters.get();
            JComboBox<String> aim = new JComboBox<>(owner.getAnimClipsNames().toArray(new String[0]));
            JComboBox<String> fire = new JComboBox<>(owner.getAnimClipsNames().toArray(new String[0]));
            JComboBox<String> aiming = new JComboBox<>(ps.stream().filter(p -> p.type == Type.BOOLEAN).map(p -> p.name).toArray(String[]::new));
            JComboBox<String> shot = new JComboBox<>(ps.stream().filter(p -> p.type == Type.TRIGGER || p.type == Type.BOOLEAN).map(p -> p.name).toArray(String[]::new));
            JPanel panel = new JPanel(new java.awt.GridLayout(0, 2, 8, 8));
            panel.add(new JLabel("Aim clip"));
            panel.add(aim);
            panel.add(new JLabel("Fire clip"));
            panel.add(fire);
            panel.add(new JLabel("IsAiming Boolean"));
            panel.add(aiming);
            panel.add(new JLabel("Shot Trigger (or held Boolean)"));
            panel.add(shot);
            if (JOptionPane.showConfirmDialog(this, panel, "Replace layer with Aim / Fire", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
                return;
            }
            if (aim.getSelectedItem() == null || fire.getSelectedItem() == null || aiming.getSelectedItem() == null || shot.getSelectedItem() == null) {
                throw new IllegalArgumentException("Create a Boolean aiming parameter and a Trigger shooting parameter first.");
            }
            states.setRowCount(0);
            states.addRow(new Object[]{"Empty", "", "", "", "", true, 30, 30});
            states.addRow(new Object[]{"Aim", aim.getSelectedItem(), "", "0", "", true, 240, 30});
            states.addRow(new Object[]{"Fire", fire.getSelectedItem(), "", "0", "", false, 240, 180});
            edges.setRowCount(0);
            String aimingName = (String) aiming.getSelectedItem();
            String shotName = (String) shot.getSelectedItem();
            Operator shoot = ps.stream().filter(p -> p.name.equals(shotName)).findFirst().get().type == Type.TRIGGER ? Operator.TRIGGER : Operator.TRUE;
            addEdge(edges, new Transition("Empty", "Fire", shotName, shoot, 0, .08f, -1));
            addEdge(edges, new Transition("Empty", "Aim", aimingName, Operator.TRUE, 0, .15f, -1));
            addEdge(edges, new Transition("Aim", "Fire", shotName, shoot, 0, .08f, -1));
            addEdge(edges, new Transition("Aim", "Empty", aimingName, Operator.FALSE, 0, .15f, -1));
            addEdge(edges, new Transition("Fire", "Aim", aimingName, Operator.TRUE, 0, .12f, AnimationGraph.EXIT_AT_END));
            addEdge(edges, new Transition("Fire", "Empty", aimingName, Operator.FALSE, 0, .12f, AnimationGraph.EXIT_AT_END));
            entry.setText("Empty");
        } catch (RuntimeException exception) {
            JOptionPane.showMessageDialog(this, exception.getMessage());
        }
    }

    private static void addEdge(DefaultTableModel model, Transition edge) {
        model.addRow(new Object[]{edge.from, edge.to, edge.parameter, edge.operator, edge.value, edge.duration, edge.exitTime});
    }

    static List<State> readStates(DefaultTableModel model) {
        List<State> result = new ArrayList<>();
        for (int i = 0; i < model.getRowCount(); i++) {
            if (cell(model, i, 1).isEmpty()) {
                result.add(State.empty(cell(model, i, 0), number(model, i, 6), number(model, i, 7)));
                continue;
            }
            List<String> clips = Arrays.asList(cell(model, i, 1).split("\\|"));
            String[] samples = cell(model, i, 3).split("\\|", -1);
            float[] x = new float[samples.length];
            String parameterY = cell(model, i, 4);
            float[] y = parameterY.isEmpty() ? new float[0] : new float[samples.length];
            for (int j = 0; j < samples.length; j++) {
                String[] xy = samples[j].split(",");
                x[j] = Float.parseFloat(xy[0].trim());
                if (!parameterY.isEmpty()) {
                    y[j] = Float.parseFloat(xy[1].trim());
                }
            }
            String loop = cell(model, i, 5);
            if (!loop.equals("true") && !loop.equals("false")) {
                throw new IllegalArgumentException("Loop must be true or false");
            }
            result.add(new State(cell(model, i, 0), cell(model, i, 2), parameterY, clips, x, y,
                    Boolean.parseBoolean(loop), number(model, i, 6), number(model, i, 7)));
        }
        return result;
    }

    private static void stop(JTable table) {
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) {
            throw new IllegalArgumentException("Finish editing the current cell");
        }
    }

    private static String cell(DefaultTableModel model, int row, int column) {
        Object value = model.getValueAt(row, column);
        return value == null ? "" : value.toString().trim();
    }

    private static float number(DefaultTableModel model, int row, int column) {
        return Float.parseFloat(cell(model, row, column));
    }

    private static JTree mask(AnimComposer composer) {
        Map<String, Joint> joints = new LinkedHashMap<>();
        for (String name : composer.getAnimClipsNames()) {
            for (AnimTrack<?> track : composer.getAnimClip(name).getTracks()) {
                if (track instanceof TransformTrack && ((TransformTrack) track).getTarget() instanceof Joint) {
                    for (Joint joint = (Joint) ((TransformTrack) track).getTarget(); joint != null; joint = joint.getParent()) {
                        joints.put(AnimationGraph.jointPath(joint), joint);
                    }
                }
            }
        }
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Joint subtrees");
        Map<String, DefaultMutableTreeNode> nodes = new LinkedHashMap<>();
        joints.forEach((path, joint) -> nodes.put(path, new DefaultMutableTreeNode(new Bone(path, joint.getName()))));
        joints.forEach((path, joint) -> {
            DefaultMutableTreeNode parent = joint.getParent() == null ? root : nodes.get(AnimationGraph.jointPath(joint.getParent()));
            parent.add(nodes.get(path));
        });
        JTree tree = new JTree(root);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        for (int row = 0; row < tree.getRowCount(); row++) {
            tree.expandRow(row);
        }
        return tree;
    }

    private static List<String> selected(JTree tree) {
        List<String> result = new ArrayList<>();
        if (tree.getSelectionPaths() != null) {
            for (TreePath path : tree.getSelectionPaths()) {
                Object value = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
                if (value instanceof Bone) {
                    result.add(((Bone) value).path);
                }
            }
        }
        return result;
    }

    private static final class Bone {
        final String path;
        final String name;
        Bone(String path, String name) {
            this.path = path;
            this.name = name;
        }
        @Override
        public String toString() {
            return name;
        }
    }

    private static final class Graph extends JPanel {
        final DefaultTableModel states;
        final DefaultTableModel edges;
        int active = -1;
        boolean connect;
        Graph(DefaultTableModel states, DefaultTableModel edges) {
            this.states = states;
            this.edges = edges;
            setPreferredSize(new Dimension(1000, 650));
            setToolTipText(" ");
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent event) {
                    active = hit(event.getX(), event.getY());
                    connect = SwingUtilities.isRightMouseButton(event);
                }
                @Override
                public void mouseDragged(MouseEvent event) {
                    if (active >= 0 && !connect) {
                        states.setValueAt(Math.max(0, event.getX() - 70), active, 6);
                        states.setValueAt(Math.max(0, event.getY() - 25), active, 7);
                    }
                }
                @Override
                public void mouseReleased(MouseEvent event) {
                    int target = hit(event.getX(), event.getY());
                    if (connect && active >= 0 && target >= 0 && target != active) {
                        edges.addRow(new Object[]{cell(states, active, 0), cell(states, target, 0), "", "ALWAYS", 0, .15, -1});
                    }
                    active = -1;
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }
        private int hit(int x, int y) {
            for (int i = states.getRowCount() - 1; i >= 0; i--) {
                if (new java.awt.Rectangle((int) number(states, i, 6), (int) number(states, i, 7), 150, 60).contains(x, y)) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public String getToolTipText(MouseEvent event) {
            try {
                int row = hit(event.getX(), event.getY());
                if (row >= 0) {
                    String detail = cell(states, row, 1).isEmpty()
                            ? "Empty (base passes through)" : cell(states, row, 1);
                    return "<html>" + html(cell(states, row, 0)) + "<br>" + html(detail) + "</html>";
                }
            } catch (RuntimeException invalidDraft) {
                // Numeric positions may be incomplete while editing the table.
            }
            return null;
        }

        private static String html(String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }

        private static String ellipsize(Graphics2D g, String text, int width) {
            if (g.getFontMetrics().stringWidth(text) <= width) {
                return text;
            }
            int end = text.length();
            while (end > 0 && g.getFontMetrics().stringWidth(text.substring(0, end) + "...") > width) {
                end = text.offsetByCodePoints(end, -1);
            }
            return text.substring(0, end) + "...";
        }
        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                for (int e = 0; e < edges.getRowCount(); e++) {
                    int from = -1;
                    int to = -1;
                    for (int i = 0; i < states.getRowCount(); i++) {
                        if (cell(states, i, 0).equals(cell(edges, e, 0))) {
                            from = i;
                        }
                        if (cell(states, i, 0).equals(cell(edges, e, 1))) {
                            to = i;
                        }
                    }
                    if (from >= 0 && to >= 0) {
                        int x = (int) number(states, from, 6) + 75;
                        int y = (int) number(states, from, 7) + 30;
                        int tx = (int) number(states, to, 6) + 75;
                        int ty = (int) number(states, to, 7) + 30;
                        g.setColor(Color.GRAY);
                        g.drawLine(x, y, tx, ty);
                        double angle = Math.atan2(ty - y, tx - x);
                        int mx = (x + tx) / 2;
                        int my = (y + ty) / 2;
                        for (double side : new double[]{-.5, .5}) {
                            g.drawLine(mx, my, mx - (int) (12 * Math.cos(angle + side)), my - (int) (12 * Math.sin(angle + side)));
                        }
                    }
                }
                for (int i = 0; i < states.getRowCount(); i++) {
                    int x = (int) number(states, i, 6);
                    int y = (int) number(states, i, 7);
                    g.setColor(new Color(55, 85, 110));
                    g.fillRoundRect(x, y, 150, 60, 12, 12);
                    Graphics2D label = (Graphics2D) g.create(x + 10, y, 130, 60);
                    try {
                        label.setColor(Color.WHITE);
                        label.drawString(ellipsize(label, cell(states, i, 0), 130), 0, 23);
                        String detail = cell(states, i, 1).isEmpty() ? "Empty (base passes through)" : "Clip / blend";
                        label.drawString(ellipsize(label, detail, 130), 0, 45);
                    } finally {
                        label.dispose();
                    }
                }
            } catch (RuntimeException invalidDraft) {
                // Incomplete numeric cells are validated when applying the draft.
            } finally {
                g.dispose();
            }
        }
    }
}
