package com.jme3.gde.core.assets;

import com.jme3.anim.AnimComposer;
import com.jme3.anim.CharacterRig;
import com.jme3.anim.CharacterRig.Constraint;
import com.jme3.anim.CharacterRig.GroundMode;
import com.jme3.anim.CharacterRig.Kind;
import com.jme3.anim.CharacterRig.Space;
import com.jme3.anim.FootIkSetup;
import com.jme3.anim.Joint;
import com.jme3.anim.SkinningControl;
import com.jme3.anim.graph.AnimationGraph;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.sceneexplorer.nodes.ClipboardSpatial;
import com.jme3.math.FastMath;
import com.jme3.math.Vector3f;
import com.jme3.scene.Spatial;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.tree.*;
import org.openide.nodes.NodeTransfer;
import org.openide.util.RequestProcessor;

/**
 * EDT-owned, copy-on-write rig drafts. The shared editor history holds each
 * published definition. Pose reads and attachment changes use the preview clone.
 * <pre>
 * 第一步：Rig / IK 选择手或脚的末端关节，点 Two Bone。选择头部可点 Look At。
 * 第二步：拖动绿色目标、紫色 Pole，或输入 XYZ。旋转为角度。可拖骨骼到链字段。
 * 第三步：NODE 可选场景节点，SLOT 填挂点根名称和子路径；预览道具不会存入角色。
 * 第四步：可绑定 Parameters 的 BOOLEAN 或 FLOAT，Apply preview 后用实时参数验证。
 * 第五步：上下移动调整执行顺序。Ctrl+Z 撤销，Save J3O 保存。删除全部约束可恢复普通播放。
 * Import / Export Rig 单独读写预设，导入后仍需保存角色。默认不拉伸、不跟随末端旋转。
 *
 * 双脚贴地示例（本页在 EDT 编辑草稿，在预览线程读取骨架）：
 * 第一步：点 + Foot IK，同一角色拆分的匹配骨架会一起配置。多个角色时先选目标骨架的任一关节。
 * 第二步：检查标题中的骨架数、每套骨架的 Root / Mid / Tip 与 Sole height。
 * 多套蒙皮会补齐缺失的脚，并为旧版未调参的 Auto 双脚估算鞋底与骨盆补偿。手调过的参数会保留。
 * 第三步：两脚默认使用 Auto。需要限定地面时逐脚选择 Ground Mode，Custom Node 使用相对路径。
 * 第四步：Save J3O 后把角色放到可检测的地面附近。取消 Enabled 或撤销即可停用。
 * </pre>
 */
final class AnimationRigPanel extends JPanel {
    record Bone(String skin, String path, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    private final Supplier<List<AnimationGraph.Parameter>> parameters;
    private final Runnable changed;
    private final Consumer<Consumer<AnimationRigPreview>> enqueue;
    private final BiConsumer<String, Bone> previewProp;
    private final JTree tree = new JTree();
    private final JScrollPane skeleton = new JScrollPane(tree);
    private final JList<String> order = new JList<>();
    private final JPanel fields = new JPanel(new GridBagLayout());
    private final JScrollPane inspector = new JScrollPane(fields);
    private final JPanel viewport = new JPanel(new GridLayout(1, 1));
    private final JPanel liveDock = new JPanel(new GridLayout(1, 1));
    private final JLabel hint = new JLabel();
    private final JLabel warning = new JLabel();
    private final List<Bone> bones = new ArrayList<>();
    private Spatial model;
    private Spatial owner;
    private CharacterRig draft = new CharacterRig();
    private boolean refreshing;
    private boolean visibleRig;
    private int row;

    AnimationRigPanel(Supplier<List<AnimationGraph.Parameter>> parameters, Runnable changed,
            Consumer<Consumer<AnimationRigPreview>> enqueue, BiConsumer<String, Bone> previewProp) {
        super(new BorderLayout(4, 4));
        this.parameters = parameters;
        this.changed = changed;
        this.enqueue = enqueue;
        this.previewProp = previewProp;
        AnimationToolbar tools = new AnimationToolbar();
        tools.add(button("Import Rig…", () -> preset(false)));
        tools.add(button("Export Rig…", () -> preset(true)));
        tools.add(button("Preview prop…", this::chooseProp));
        tools.add(button("Clear prop", () -> enqueue.accept(p -> p.previewProp(null, null, null, null))));
        add(tools, BorderLayout.NORTH);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree t, Object value, boolean selected,
                    boolean expanded, boolean leaf, int index, boolean focus) {
                super.getTreeCellRendererComponent(t, value, selected, expanded, leaf, index, focus);
                Object item = ((DefaultMutableTreeNode) value).getUserObject();
                setToolTipText(item instanceof Bone b ? b.skin + " / " + b.path : item.toString());
                if (item instanceof Bone b && b.name != null) {
                    // Keep the full, escaped identity in the tooltip and chain fields.
                    String label = b.name.substring(b.name.lastIndexOf(':') + 1);
                    setText(label.length() > 26 ? label.substring(0, 23) + "…" : label);
                }
                return this;
            }
        });
        ToolTipManager.sharedInstance().registerComponent(tree);
        tree.addTreeSelectionListener(event -> {
            if (!refreshing && bone() != null) {
                sync(bone().path);
            }
        });
        tree.setTransferHandler(new TransferHandler() {
            @Override
            public int getSourceActions(JComponent source) {
                return COPY;
            }

            @Override
            protected Transferable createTransferable(JComponent source) {
                Bone b = bone();
                return b == null ? null : new StringSelection(b.path);
            }
        });
        if (!GraphicsEnvironment.isHeadless()) {
            tree.setDragEnabled(true);
        }
        skeleton.setToolTipText("Select a tip joint in the desired armature");
        skeleton.setPreferredSize(new Dimension(245, 450));
        skeleton.setMinimumSize(new Dimension(120, 80));
        order.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        order.setCellRenderer((list, name, index, active, focus) -> {
            JCheckBox box = new JCheckBox(name, index >= 0 && index < draft.constraints.size()
                    && draft.constraints.get(index).enabled);
            box.setOpaque(true);
            box.setBackground(active ? list.getSelectionBackground() : list.getBackground());
            box.setForeground(active ? list.getSelectionForeground() : list.getForeground());
            box.setFont(list.getFont());
            box.setBorder(BorderFactory.createEmptyBorder(3, 5, 3, 5));
            box.setToolTipText(name);
            return box;
        });
        ToolTipManager.sharedInstance().registerComponent(order);
        order.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                int i = order.locationToIndex(e.getPoint());
                if (SwingUtilities.isLeftMouseButton(e) && e.getX() < 26 && i >= 0
                        && order.getCellBounds(i, i).contains(e.getPoint())) {
                    order.setSelectedIndex(i);
                    mutate(c -> c.enabled = !c.enabled);
                }
            }
        });
        order.addListSelectionListener(event -> {
            if (!refreshing && !event.getValueIsAdjusting()) {
                inspect();
                sync(null);
            }
        });
        JPanel stack = new JPanel(new BorderLayout());
        stack.setBorder(BorderFactory.createTitledBorder("Constraints · solve order"));
        stack.setMinimumSize(new Dimension(190, 100));
        stack.setPreferredSize(new Dimension(410, 170));
        stack.add(new JScrollPane(order), BorderLayout.CENTER);
        AnimationToolbar actions = new AnimationToolbar();
        actions.add(button("+ Foot IK", this::addFeet));
        actions.add(button("+ Two Bone", () -> addChain(Kind.TWO_BONE)));
        actions.add(button("+ Look At / Aim", () -> addChain(Kind.LOOK_AT)));
        actions.add(button("+ FABRIK", () -> addChain(Kind.FABRIK)));
        actions.add(button("↑", () -> move(-1)));
        actions.add(button("↓", () -> move(1)));
        actions.add(button("Delete", this::removeChain));
        stack.add(actions, BorderLayout.SOUTH);
        viewport.setMinimumSize(new Dimension(180, 125));
        viewport.setPreferredSize(new Dimension(430, 390));
        viewport.setBorder(BorderFactory.createTitledBorder("3D preview · Target / Pole"));
        JSplitPane center = new JSplitPane(JSplitPane.VERTICAL_SPLIT, viewport, stack);
        center.setResizeWeight(0.82);
        inspector.getVerticalScrollBar().setUnitIncrement(32);
        inspector.setMinimumSize(new Dimension(225, 160));
        inspector.setPreferredSize(new Dimension(355, 485));
        inspector.setBorder(BorderFactory.createTitledBorder("Constraint properties"));
        liveDock.setMinimumSize(new Dimension(140, 50));
        liveDock.setPreferredSize(new Dimension(340, 140));
        JSplitPane right = new JSplitPane(JSplitPane.VERTICAL_SPLIT, inspector, liveDock);
        right.setResizeWeight(0.85);
        JSplitPane work = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, center, right);
        work.setResizeWeight(0.8);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, skeleton, work);
        split.setResizeWeight(0.14);
        add(split, BorderLayout.CENTER);
        JPanel footer = new JPanel(new CardLayout());
        footer.setPreferredSize(new Dimension(0, 24));
        footer.add(hint, "hint");
        footer.add(warning, "warning");
        add(footer, BorderLayout.SOUTH);
    }

    void showIssue(String issue) {
        if (!java.util.Objects.equals(issue, warning.getText())) {
            warning.setText(issue);
            warning.setToolTipText(issue);
            Container footer = warning.getParent();
            ((CardLayout) footer.getLayout()).show(footer, issue == null ? "hint" : "warning");
        }
    }

    void dock(JPanel preview, JScrollPane live) {
        viewport.setComponentZOrder(preview, 0);
        liveDock.add(live);
    }

    private void message(String text) {
        hint.setText(text);
        hint.setToolTipText(text);
    }

    private JButton button(String name, Runnable operation) {
        JButton button = new JButton(name);
        button.addActionListener(event -> {
            try {
                operation.run();
            } catch (RuntimeException error) {
                message(error.getMessage());
            }
        });
        return button;
    }

    void load(Spatial model, Spatial selected) {
        owner = selected;
        this.model = model;
        bones.clear();
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Rig");
        owner.depthFirstTraversal(node -> {
            SkinningControl skin = node.getControl(SkinningControl.class);
            if (skin == null) {
                return;
            }
            String path = CharacterRig.path(owner, node);
            DefaultMutableTreeNode group = new DefaultMutableTreeNode(path.equals(".") ? "Armature" : path);
            root.add(group);
            for (Joint joint : skin.getArmature().getRoots()) {
                append(group, path, joint);
            }
        });
        tree.setModel(new DefaultTreeModel(root));
        int count = root.getChildCount();
        skeleton.setBorder(BorderFactory.createTitledBorder("Skeleton · " + count
                + (count == 1 ? " armature" : " armatures")));
        if (count == 1) {
            for (int i = 0; i < tree.getRowCount(); i++) {
                tree.expandRow(i);
            }
        }
        // With several skins only reveal the selected constraint's branch below.
        CharacterRig stored = owner.getControl(AnimComposer.class).getRig();
        showDraft(stored == null ? new CharacterRig() : stored, 0);
    }

    private void append(DefaultMutableTreeNode parent, String skin, Joint joint) {
        Bone b = new Bone(skin, AnimationGraph.jointPath(joint), joint.getName());
        bones.add(b);
        DefaultMutableTreeNode node = new DefaultMutableTreeNode(b);
        parent.add(node);
        for (Joint child : joint.getChildren()) {
            append(node, skin, child);
        }
    }

    private Bone bone() {
        Object node = tree.getLastSelectedPathComponent();
        return node instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Bone b ? b : null;
    }

    CharacterRig draft() {
        return draft;
    }

    void activate(boolean active) {
        visibleRig = active;
        if (active) {
            inspect();
            sync(null);
        }
    }

    void sync(String focus) {
        if (visibleRig) {
            CharacterRig rig = draft;
            int index = order.getSelectedIndex();
            enqueue.accept(view -> view.display(rig, index, focus, this::fromDrag));
        }
    }

    private void fromDrag(CharacterRig expected, CharacterRig result) {
        if (isEnabled() && draft == expected) {
            publish(result, order.getSelectedIndex());
        } else {
            sync(null);
        }
    }

    void showDraft(CharacterRig value, int index) {
        refreshing = true;
        draft = value;
        String[] names = new String[value.constraints.size()];
        for (int i = 0; i < names.length; i++) {
            Constraint c = value.constraints.get(i);
            names[i] = (i + 1) + "   " + c.name;
        }
        order.setListData(names);
        if (names.length > 0) {
            order.setSelectedIndex(Math.max(0, Math.min(names.length - 1, index)));
            order.ensureIndexIsVisible(order.getSelectedIndex());
        }
        refreshing = false;
        inspect();
        sync(null);
    }

    private void publish(CharacterRig next, int index) {
        if (!isEnabled()) {
            return;
        }
        showDraft(next, index);
        changed.run();
    }

    private void mutate(Consumer<Constraint> change) {
        int i = order.getSelectedIndex();
        if (i >= 0 && !refreshing) {
            publish(edited(i, change), i);
        }
    }

    // A split character can have several skin controls animating the same ankle.
    // Link the ground selection for generated copies only, including typed paths.
    private static boolean sameGeneratedFoot(Constraint a, Constraint b) {
        return a.referenceScale > 0 && b.referenceScale > 0
                && a.space == Space.GROUND && b.space == Space.GROUND
                && a.tip.equals(b.tip) && a.mid.equals(b.mid) && a.root.equals(b.root)
                && !a.skin.equals(b.skin);
    }

    private CharacterRig edited(int index, Consumer<Constraint> change) {
        CharacterRig next = draft.clone();
        Constraint before = draft.constraints.get(index);
        Constraint after = next.constraints.get(index);
        change.accept(after);
        if (before.space == Space.GROUND && after.space == Space.GROUND
                && (before.groundMode != after.groundMode || !before.source.equals(after.source))) {
            for (Constraint peer : next.constraints) {
                if (sameGeneratedFoot(after, peer)) {
                    peer.groundMode = after.groundMode;
                    if (after.groundMode == GroundMode.CUSTOM_NODE) {
                        peer.source = after.source;
                    }
                }
            }
        }
        return next;
    }

    private void poseEdit(BiConsumer<AnimationRigPreview, CharacterRig> action, int index) {
        CharacterRig before = draft;
        CharacterRig next = draft.clone();
        enqueue.accept(view -> {
            action.accept(view, next);
            EventQueue.invokeLater(() -> {
                if (before == draft) {
                    publish(next, index);
                }
            });
        });
    }

    private void addChain(Kind kind) {
        Bone b = bone();
        if (b == null) {
            message("Select an end joint in the skeleton first");
            return;
        }
        poseEdit((view, next) -> appendConstraint(next, view.create(b.skin, b.path, kind)),
                draft.constraints.size());
    }

    private static void appendConstraint(CharacterRig next, Constraint c) {
        String base = c.name;
        int number = 2;
        while (next.constraints.stream().anyMatch(existing -> existing.name.equals(c.name))) {
            c.name = base + " " + number++;
        }
        next.constraints.add(c);
    }

    private void addFeet() {
        if (bones.isEmpty()) {
            message("No SkinningControl under this Composer");
            return;
        }
        Bone selection = bone();
        String skin = selection == null ? null : selection.skin;
        CharacterRig before = draft;
        enqueue.accept(view -> {
            List<Constraint> feet = view.createFeet(skin);
            EventQueue.invokeLater(() -> {
                if (before == draft) {
                    appendFeet(feet);
                }
            });
        });
    }

    private void appendFeet(List<Constraint> feet) {
        CharacterRig next = draft.clone();
        int first = next.constraints.size();
        int calibrated = FootIkSetup.calibrateLegacyPairs(next, feet);
        for (Constraint foot : feet) {
            if (next.constraints.stream().noneMatch(c -> c.skin.equals(foot.skin) && c.tip.equals(foot.tip))) {
                appendConstraint(next, foot);
            }
        }
        int added = next.constraints.size() - first;
        if (added == 0 && calibrated == 0) {
            message("All ankles already have constraints. Check their Target space and Ground Mode.");
            return;
        }
        // Publish both feet together so one undo also restores the previous rig.
        publish(next, added > 0 ? first : order.getSelectedIndex());
        if (calibrated > 0) {
            message("Calibrated " + calibrated + " default ankle constraints and added " + added
                    + " missing ankles. Check sole height. Undo restores the previous rig.");
        } else if (added < feet.size()) {
            message("Added missing feet. Check Target space on the existing ankle constraints.");
        }
    }

    private void move(int delta) {
        int i = order.getSelectedIndex();
        if (i >= 0 && i + delta >= 0 && i + delta < draft.constraints.size()) {
            CharacterRig next = draft.clone();
            java.util.Collections.swap(next.constraints, i, i + delta);
            publish(next, i + delta);
        }
    }

    private void removeChain() {
        int i = order.getSelectedIndex();
        if (i >= 0) {
            CharacterRig next = draft.clone();
            next.constraints.remove(i);
            publish(next, i);
        }
    }

    private void inspect() {
        fields.removeAll();
        row = 0;
        int i = order.getSelectedIndex();
        if (i < 0) {
            String info = bones.isEmpty() ? "No SkinningControl under this Composer"
                    : "Click + Foot IK or select a joint";
            fields.add(new JLabel(info));
            message(info);
        } else {
            Constraint c = draft.constraints.get(i);
            // Reveal the precise tip, even when another armature has identically named joints.
            var nodes = ((DefaultMutableTreeNode) tree.getModel().getRoot()).depthFirstEnumeration();
            while (nodes.hasMoreElements()) {
                var node = (DefaultMutableTreeNode) nodes.nextElement();
                if (node.getUserObject() instanceof Bone b && b.skin.equals(c.skin) && b.path.equals(c.tip)) {
                    var path = new TreePath(node.getPath());
                    refreshing = true;
                    tree.setSelectionPath(path);
                    tree.scrollPathToVisible(path);
                    refreshing = false;
                    break;
                }
            }
            message("Drag green Target or magenta Pole · XYZ · rotation in degrees");
            field("Name", c.name, (v, s) -> v.name = s);
            check("Enabled", c.enabled, (v, b) -> v.enabled = b);
            line("Type", new JLabel(switch (c.kind) {
                case TWO_BONE -> "Two Bone IK";
                case LOOK_AT -> "Look At / Aim";
                case FABRIK -> "FABRIK";
            }));
            if (c.kind != Kind.LOOK_AT) {
                jointField("Root", c.skin, c.root, (v, s) -> v.root = s);
                if (c.kind == Kind.TWO_BONE) {
                    jointField("Mid", c.skin, c.mid, (v, s) -> v.mid = s);
                }
            }
            jointField("Tip", c.skin, c.tip, (v, s) -> v.tip = s);
            JComboBox<Space> space = new JComboBox<>(Space.values());
            if (c.kind != Kind.TWO_BONE) {
                space.removeItem(Space.GROUND);
            }
            space.setSelectedItem(c.space);
            space.addActionListener(e -> mutate(v -> {
                if (space.getSelectedItem() == Space.GROUND && v.space != Space.GROUND) {
                    v.groundMode = GroundMode.AUTO;
                }
                v.space = (Space) space.getSelectedItem();
                v.source = switch (v.space) {
                    case NODE -> ".";
                    case SLOT -> "Prop";
                    case GROUND -> c.space == Space.GROUND ? v.source : "";
                    default -> "";
                };
                v.marker = "";
                if (v.space == Space.SLOT || v.space == Space.NODE) {
                    v.target.zero();
                    v.orientation.loadIdentity();
                }
            }));
            line("Target space", space);
            if (c.space == Space.NODE) {
                nodeField("Target", c.source, (v, s) -> v.source = s);
            } else if (c.space == Space.SLOT) {
                field("Slot", c.source, (v, s) -> v.source = s);
                field("Marker path", c.marker, (v, s) -> v.marker = s);
            }
            if (c.space == Space.GROUND) {
                groundMode(c);
                number("Sole height", c.soleHeight, Float.MAX_VALUE, (v, f) -> v.soleHeight = f);
                number("Ray distance", c.probeDistance, Float.MAX_VALUE, (v, f) -> v.probeDistance = f);
                number("Lift threshold", c.liftThreshold, Float.MAX_VALUE, (v, f) -> v.liftThreshold = f);
                number("Lock radius", c.lockRadius, Float.MAX_VALUE, (v, f) -> v.lockRadius = f);
                number("Pelvis drop", c.pelvisDrop, Float.MAX_VALUE, (v, f) -> v.pelvisDrop = f);
            } else {
                vector("Target XYZ", c.target, (v, p) -> v.target = p);
            }
            if (c.kind == Kind.LOOK_AT) {
                vector("Local axis", c.axis, (v, p) -> v.axis = p);
                number("Limit °", c.maxAngle, 180, (v, f) -> v.maxAngle = f);
            } else {
                if (c.space != Space.GROUND) {
                    float[] angles = c.orientation.toAngles(null);
                    vector("Rotation °", new Vector3f(angles[0], angles[1], angles[2]).multLocal(FastMath.RAD_TO_DEG),
                            (v, p) -> v.orientation.fromAngles(p.x * FastMath.DEG_TO_RAD,
                                    p.y * FastMath.DEG_TO_RAD, p.z * FastMath.DEG_TO_RAD));
                }
                nodeField("Pole / Hint", c.polePath, (v, s) -> {
                    v.polePath = s;
                    v.pole.zero();
                });
                vector("Pole XYZ", c.pole, (v, p) -> v.pole = p);
                number("Rotation weight", c.rotationWeight, 1, (v, f) -> v.rotationWeight = f);
                check("Stretch", c.stretch, (v, b) -> v.stretch = b);
            }
            number(c.kind == Kind.LOOK_AT ? "Aim weight" : "Position weight", c.positionWeight, 1,
                    (v, f) -> v.positionWeight = f);
            number("Weight", c.weight, 1, (v, f) -> v.weight = f);
            number("Fade seconds", c.fade, Float.MAX_VALUE, (v, f) -> v.fade = f);
            if (c.space != Space.GROUND) {
                check("Keep offset", c.maintainOffset, (v, b) -> v.maintainOffset = b);
            }
            JComboBox<String> parameter = new JComboBox<>();
            parameter.addItem("");
            try {
                for (var p : parameters.get()) {
                    if (p.type != AnimationGraph.Type.TRIGGER) {
                        parameter.addItem(p.name);
                    }
                }
            } catch (IllegalArgumentException ex) {
                message("Check the Parameters tab: " + ex.getMessage());
            }
            if (!c.parameter.isEmpty() && !contains(parameter, c.parameter)) {
                parameter.addItem(c.parameter);
                message("Unknown weight parameter: " + c.parameter);
            }
            parameter.setSelectedItem(c.parameter);
            parameter.addActionListener(e -> mutate(v -> v.parameter = (String) parameter.getSelectedItem()));
            line("Weight source", parameter);
            if (c.space != Space.GROUND) {
                line("Target", button("Align to tip", () -> poseEdit((view, next) ->
                        view.align(next.constraints.get(i)), i)));
            }
            if (c.kind != Kind.LOOK_AT) {
                line("Bend", button("Auto Pole", () -> poseEdit((view, next) -> {
                    Joint tip = view.joint(c.skin, c.tip);
                    if (tip.getParent() == null || tip.getParent().getParent() == null) {
                        throw new IllegalArgumentException("Select a tip with two parents");
                    }
                    next.constraints.get(i).polePath = "";
                    next.constraints.get(i).pole = CharacterRig.suggestPole(tip.getParent(), tip);
                }, i)));
            }
            line("Defaults", button("Reset constraint", () -> poseEdit((view, next) -> {
                Constraint reset = view.create(c.skin, c.tip, c.kind);
                reset.name = c.name;
                next.constraints.set(i, reset);
            }, i)));
            GridBagConstraints filler = new GridBagConstraints();
            filler.gridy = row;
            filler.weighty = 1;
            fields.add(Box.createVerticalGlue(), filler);
        }
        fields.revalidate();
        fields.repaint();
    }

    private void groundMode(Constraint c) {
        JComboBox<GroundMode> modes = new JComboBox<>(GroundMode.values());
        modes.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean selected, boolean focus) {
                String label = switch ((GroundMode) value) {
                    case AUTO -> "Auto";
                    case TERRAIN -> "Terrain";
                    case SCENE_COLLISION -> "Scene Collision";
                    case PHYSICS -> "Physics";
                    case CUSTOM_NODE -> "Custom Node";
                };
                return super.getListCellRendererComponent(list, label, index, selected, focus);
            }
        });
        modes.setSelectedItem(c.groundMode);
        modes.addActionListener(event -> mutate(v -> {
            v.groundMode = (GroundMode) modes.getSelectedItem();
            if (v.groundMode == GroundMode.CUSTOM_NODE && v.source.isBlank()) {
                v.source = "../Ground";
            }
        }));
        line("Ground Mode", modes);
        long peers = draft.constraints.stream().filter(other -> sameGeneratedFoot(c, other)).count();
        if (peers > 0) {
            line("Mode & path", new JLabel("Linked across " + (peers + 1) + " skins"));
        }
        if (c.groundMode == GroundMode.CUSTOM_NODE) {
            nodeField("Ground", c.source, (v, s) -> v.source = s);
        }
        String hintText = switch (c.groundMode) {
            case AUTO -> "Uses available physics, then scene surfaces. Place the actor near the ground.";
            case TERRAIN -> "Only terrain surfaces can support this foot.";
            case SCENE_COLLISION -> "Uses scene ray casts, including terrain and stairs.";
            case PHYSICS -> "Requires a physics query on the runtime AnimComposer.";
            case CUSTOM_NODE -> "Select a separate ground branch relative to the Composer.";
        };
        modes.setToolTipText(hintText);
        message(hintText);
    }

    private static boolean contains(JComboBox<String> box, String text) {
        for (int i = 0; i < box.getItemCount(); i++) {
            if (box.getItemAt(i).equals(text)) {
                return true;
            }
        }
        return false;
    }

    private void line(String label, JComponent input) {
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = row++;
        gbc.insets = new Insets(3, 5, 3, 5);
        gbc.anchor = GridBagConstraints.LINE_START;
        gbc.gridx = 0;
        JLabel caption = new JLabel(label);
        caption.setLabelFor(input);
        fields.add(caption, gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        fields.add(input, gbc);
    }

    private void jointField(String label, String skin, String value, BiConsumer<Constraint, String> change) {
        JComboBox<Bone> combo = new JComboBox<>(bones.stream().filter(b -> b.skin.equals(skin)).toArray(Bone[]::new));
        combo.setPrototypeDisplayValue(new Bone("", "", "Representative"));
        combo.setSelectedItem(bones.stream().filter(b -> b.skin.equals(skin) && b.path.equals(value))
                .findFirst().orElse(null));
        combo.setToolTipText(value);
        combo.addActionListener(e -> mutate(v -> change.accept(v, ((Bone) combo.getSelectedItem()).path)));
        combo.setTransferHandler(new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(DataFlavor.stringFlavor) && bone() != null
                        && skin.equals(bone().skin);
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) {
                    return false;
                }
                combo.setSelectedItem(bone());
                return true;
            }
        });
        line(label, combo);
    }

    private void nodeField(String label, String value, BiConsumer<Constraint, String> change) {
        JTextField path = input(value, change);
        path.setTransferHandler(new NodeDrop(change));
        JPanel group = new JPanel(new BorderLayout(3, 0));
        group.add(path, BorderLayout.CENTER);
        group.add(button("…", () -> {
            List<String> options = new ArrayList<>();
            model.depthFirstTraversal(node -> options.add(CharacterRig.path(owner, node)));
            Object result = JOptionPane.showInputDialog(this, "Path relative to Composer",
                    label, JOptionPane.PLAIN_MESSAGE, null, options.toArray(), value);
            if (result != null) {
                mutate(c -> change.accept(c, result.toString()));
            }
        }), BorderLayout.EAST);
        line(label, group);
    }

    private final class NodeDrop extends TransferHandler {
        private final DataFlavor flavor = new DataFlavor(ClipboardSpatial.class, "Spatial");
        private final BiConsumer<Constraint, String> change;

        NodeDrop(BiConsumer<Constraint, String> change) {
            this.change = change;
        }

        @Override
        public boolean canImport(TransferSupport drop) {
            if (drop.isDrop() && (drop.getSourceDropActions() & COPY) != 0) {
                drop.setDropAction(COPY);
            }
            return drop.isDataFlavorSupported(flavor)
                    || NodeTransfer.node(drop.getTransferable(), NodeTransfer.DND_COPY_OR_MOVE) != null;
        }

        @Override
        public boolean importData(TransferSupport drop) {
            var node = NodeTransfer.node(drop.getTransferable(), NodeTransfer.DND_COPY_OR_MOVE);
            Spatial target = node == null ? null : node.getLookup().lookup(Spatial.class);
            if (target == null && drop.isDataFlavorSupported(flavor)) {
                try {
                    ClipboardSpatial source = (ClipboardSpatial) drop.getTransferable().getTransferData(flavor);
                    target = source.getOriginalSpatial();
                } catch (IOException | UnsupportedFlavorException ex) {
                    message(ex.getMessage());
                    return false;
                }
            }
            if (target != null && AnimationGraph.nodePath(model, target) != null) {
                String path = CharacterRig.path(owner, target);
                mutate(c -> change.accept(c, path));
                return true;
            }
            message("Choose a target inside this scene");
            return false;
        }
    }

    private void check(String label, boolean value, BiConsumer<Constraint, Boolean> change) {
        JCheckBox box = new JCheckBox();
        box.setSelected(value);
        box.addActionListener(e -> mutate(v -> change.accept(v, box.isSelected())));
        line(label, box);
    }

    private void number(String label, float value, float max, BiConsumer<Constraint, Float> change) {
        field(label, Float.toString(value), (v, s) -> {
            float f = Float.parseFloat(s);
            if (!(f >= 0 && f <= max)) {
                throw new IllegalArgumentException("Expected 0 to " + max);
            }
            change.accept(v, f);
        });
    }

    private void vector(String label, Vector3f value, BiConsumer<Constraint, Vector3f> change) {
        field(label, value.x + ", " + value.y + ", " + value.z, (v, text) -> {
            String[] parts = text.split("[,\\s]+");
            if (parts.length != 3) {
                throw new IllegalArgumentException("Enter X, Y, Z");
            }
            Vector3f vector = new Vector3f(Float.parseFloat(parts[0]), Float.parseFloat(parts[1]),
                    Float.parseFloat(parts[2]));
            if (!Vector3f.isValidVector(vector)) {
                throw new IllegalArgumentException("Expected finite coordinates");
            }
            change.accept(v, vector);
        });
    }

    private void field(String label, String initial, BiConsumer<Constraint, String> change) {
        line(label, input(initial, change));
    }

    private JTextField input(String initial, BiConsumer<Constraint, String> change) {
        JTextField field = new JTextField(initial, 11);
        field.setCaretPosition(0);
        field.setToolTipText(initial);
        int index = order.getSelectedIndex();
        Runnable accept = new Runnable() {
            private String committed = initial;

            @Override
            public void run() {
                String value = field.getText().trim();
                if (!isEnabled() || !SwingUtilities.isDescendingFrom(field, fields)
                        || value.equals(committed) || refreshing) {
                    return;
                }
                try {
                    CharacterRig next = edited(index, c -> change.accept(c, value));
                    // Preserve the component receiving focus when tabbing between fields.
                    committed = value;
                    field.setToolTipText(value);
                    if (!next.constraints.get(index).name.equals(draft.constraints.get(index).name)) {
                        publish(next, order.getSelectedIndex());
                    } else {
                        draft = next;
                        sync(null);
                        changed.run();
                    }
                } catch (IllegalArgumentException ex) {
                    field.setText(committed);
                    message(ex.getMessage());
                }
            }
        };
        field.addActionListener(e -> accept.run());
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (!e.isTemporary()) {
                    accept.run();
                }
            }
        });
        field.putClientProperty("rigCommit", accept);
        return field;
    }

    void commitInput() {
        Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (focus instanceof JTextField field && SwingUtilities.isDescendingFrom(field, this)
                && field.getClientProperty("rigCommit") instanceof Runnable commit) {
            commit.run();
        }
    }

    private void chooseProp() {
        int i = order.getSelectedIndex();
        if (i < 0 || draft.constraints.get(i).space != Space.SLOT) {
            message("Select a SLOT constraint to preview an attachment");
            return;
        }
        Constraint c = draft.constraints.get(i);
        List<Bone> mounts = new ArrayList<>();
        mounts.add(new Bone(c.skin, null, "Model origin"));
        mounts.addAll(bones.stream().filter(b -> b.skin.equals(c.skin)).toList());
        Bone chosen = (Bone) JOptionPane.showInputDialog(this, "Temporary attachment joint",
                "Preview prop", JOptionPane.PLAIN_MESSAGE, null, mounts.toArray(), mounts.get(0));
        if (chosen != null) {
            previewProp.accept(c.source, chosen);
        }
    }

    private void preset(boolean write) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Character Rig (*.j3o)", "j3o"));
        int choice = write ? chooser.showSaveDialog(this) : chooser.showOpenDialog(this);
        if (choice != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path selected = chooser.getSelectedFile().toPath();
        Path path = selected.toString().endsWith(".j3o") ? selected : Path.of(selected + ".j3o");
        CharacterRig before = draft;
        RequestProcessor.getDefault().post(() -> {
            try {
                if (write) {
                    // Export only to a new asset. Never overwrite the open model.
                    try (var stream = Files.newOutputStream(path, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                        new BinaryExporter().save(before, stream);
                    }
                    EventQueue.invokeLater(() -> message("Exported " + path));
                } else {
                    if (!(new BinaryImporter().load(path.toFile()) instanceof CharacterRig imported)) {
                        throw new IOException("Select a CharacterRig J3O preset");
                    }
                    EventQueue.invokeLater(() -> {
                        if (draft == before) {
                            publish(imported, 0);
                        }
                    });
                }
            } catch (Exception ex) {
                AnimationEditorSupport.error(ex);
            }
        });
    }
}
