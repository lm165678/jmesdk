/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.editor.icons.Icons;
import com.jme3.gde.materialdefinition.dialog.AddMaterialParameterDialog;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.gde.materialdefinition.utils.ShaderNodeConstants;
import com.jme3.scene.VertexBuffer;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import com.jme3.shader.UniformBinding;
import com.jme3.shader.VarType;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;

/**
 * Searches every kind of graph addition from the existing Add popup.
 *
 * <p>第一步：在画布空白处右键，输入 Texture2D、Tex 或多个关键词。
 * 第二步：在分类结果中点击项目，或用上下键选择并按 Enter 添加。
 * 第三步：清空输入恢复原菜单，Esc 关闭；索引只在后台读取节点定义。</p>
 */
final class ShaderAddSearch {
    private static final Logger LOG = Logger.getLogger(ShaderAddSearch.class.getName());

    static final class Entry {
        final String category;
        final String label;
        final String fields;
        final Icon icon;
        final BooleanSupplier enabled;
        final Consumer<Point> action;
        final ShaderWireAdd.Candidate candidate;

        Entry(String category, String label, String fields, Icon icon,
                BooleanSupplier enabled, Consumer<Point> action) {
            this(category, label, fields, icon, enabled, action, null);
        }

        Entry(String category, String label, String fields, Icon icon,
                BooleanSupplier enabled, Consumer<Point> action, ShaderWireAdd.Candidate candidate) {
            this.category = category;
            this.label = label;
            this.fields = (category + " " + label + " " + fields).toLowerCase(Locale.ROOT);
            this.icon = icon;
            this.enabled = enabled;
            this.action = action;
            this.candidate = candidate;
        }

        boolean isHeader() {
            return action == null;
        }

        boolean canActivate() {
            return !isHeader() && enabled.getAsBoolean();
        }
    }

    private final ShaderNodeDiagram diagram;
    private final JPopupMenu popup;
    private final Supplier<Point> clickPosition;
    private final Supplier<ProjectAssetManager> assetManager;
    private final List<Component> originalItems;
    private final JTextField field = new JTextField();
    private final JLabel status = new JLabel();
    private final DefaultListModel<Entry> model = new DefaultListModel<>();
    private final JList<Entry> results = new JList<>(model);
    private final JScrollPane scroll = new JScrollPane(results);
    private List<Entry> basicEntries = List.of();
    private List<Entry> shaderEntries = List.of();
    private SwingWorker<List<Entry>, Void> index;
    private ProjectAssetManager indexedManager;
    private ShaderNodeDot wireOrigin;
    private String wireTechnique;
    private boolean openingWire;
    private final Map<Entry, List<ShaderWireAdd.Port>> wirePorts = new LinkedHashMap<>();

    static void showForWire(ShaderNodeDiagram diagram, JPopupMenu popup, ShaderNodeDot origin, Point point) {
        if (!(popup.getClientProperty(ShaderAddSearch.class) instanceof ShaderAddSearch search)) {
            return;
        }
        search.wireOrigin = origin;
        search.wireTechnique = diagram.getCurrentTechniqueName();
        search.openingWire = true;
        popup.show(diagram, (int) Math.round(point.x * diagram.getZoom()),
                (int) Math.round(point.y * diagram.getZoom()));
    }

    static void install(ShaderNodeDiagram diagram, JPopupMenu popup, Supplier<Point> clickPosition) {
        new ShaderAddSearch(diagram, popup, clickPosition);
    }

    ShaderAddSearch(ShaderNodeDiagram diagram, JPopupMenu popup, Supplier<Point> clickPosition) {
        this(diagram, popup, clickPosition, () -> diagram.getEditorParent() instanceof MatDefEditorlElement editor
                ? editor.getAssetManager() : null);
    }

    ShaderAddSearch(ShaderNodeDiagram diagram, JPopupMenu popup, Supplier<Point> clickPosition,
            Supplier<ProjectAssetManager> assetManager) {
        this.diagram = diagram;
        this.popup = popup;
        this.clickPosition = clickPosition;
        this.assetManager = assetManager;
        popup.putClientProperty(ShaderAddSearch.class, this);
        originalItems = List.of(popup.getComponents());
        JPanel search = new JPanel(new java.awt.BorderLayout(4, 3));
        search.setBorder(BorderFactory.createEmptyBorder(4, 5, 4, 5));
        field.putClientProperty("JTextField.placeholderText", "Search all additions...");
        field.setToolTipText("Search names, types and descriptions, for example Texture2D");
        field.getAccessibleContext().setAccessibleName("Search shader graph additions");
        search.add(field, java.awt.BorderLayout.CENTER);
        search.add(status, java.awt.BorderLayout.SOUTH);
        status.setVisible(false);
        popup.insert(search, 0);
        popup.insert(scroll, 1);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setVisible(false);
        results.setFocusable(false);
        results.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        results.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value,
                    int row, boolean selected, boolean focused) {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, row, selected, focused);
                Entry entry = (Entry) value;
                label.setText(entry.label);
                label.setIcon(entry.icon);
                label.setEnabled(entry.isHeader() || entry.canActivate());
                label.setToolTipText(entry.fields);
                label.setBorder(BorderFactory.createEmptyBorder(4, entry.isHeader() ? 6 : 18, 4, 8));
                label.setFont(label.getFont().deriveFont(entry.isHeader() ? Font.BOLD : Font.PLAIN));
                if (entry.isHeader()) {
                    label.setBackground(list.getBackground());
                    label.setForeground(list.getForeground());
                }
                return label;
            }
        });
        results.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent event) {
                int row = results.locationToIndex(event.getPoint());
                if (SwingUtilities.isLeftMouseButton(event) && row >= 0
                        && results.getCellBounds(row, row).contains(event.getPoint())) {
                    results.setSelectedIndex(row);
                    activateSelection();
                }
            }
        });
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                refresh();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                refresh();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                refresh();
            }
        });
        bind(KeyEvent.VK_DOWN, "nextAddition", () -> navigate(1));
        bind(KeyEvent.VK_UP, "previousAddition", () -> navigate(-1));
        bind(KeyEvent.VK_ENTER, "activateAddition", this::activateSelection);
        bind(KeyEvent.VK_ESCAPE, "closeAdditions", () -> {
            MenuSelectionManager.defaultManager().clearSelectedPath();
            popup.setVisible(false);
        });
        popup.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
                if (!openingWire) {
                    wireOrigin = null;
                    wireTechnique = null;
                }
                openingWire = false;
                wirePorts.clear();
                basicEntries = collectBasicEntries();
                field.setText("");
                refresh();
                startIndex();
                SwingUtilities.invokeLater(() -> {
                    if (popup.isVisible()) {
                        field.requestFocusInWindow();
                    }
                });
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {
                cancelIndex();
                wireOrigin = null;
                wireTechnique = null;
                wirePorts.clear();
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent event) {
                cancelIndex();
                wireOrigin = null;
                wireTechnique = null;
                wirePorts.clear();
            }
        });
    }

    private void bind(int key, String name, Runnable action) {
        field.getInputMap().put(KeyStroke.getKeyStroke(key, 0), name);
        field.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                action.run();
            }
        });
    }

    private List<Entry> collectBasicEntries() {
        List<Entry> entries = new ArrayList<>();
        for (Component component : originalItems) {
            if (component instanceof JMenuItem item) {
                Object aliases = item.getClientProperty("shader.search.aliases");
                entries.add(new Entry("Actions", item.getText(), aliases == null ? "" : aliases.toString(), item.getIcon(),
                        item::isEnabled, point -> item.doClick(0)));
            }
        }
        entries.add(materialType("Color", "vec4 color colour"));
        for (VarType type : VarType.values()) {
            entries.add(materialType(type.name(), aliases(type.getGlslType())));
        }
        for (UniformBinding binding : UniformBinding.values()) {
            entries.add(new Entry("WorldParam", binding.name(), "world parameter uniform " + aliases(binding.getGlslType()),
                    Icons.world, () -> true, point -> diagram.addWorldParam(binding, point),
                    new ShaderWireAdd.Provider(new ShaderNodeVariable(binding.getGlslType(), binding.name()),
                            ShaderNodePanel.NodeType.WorldParam)));
        }
        for (VertexBuffer.Type attribute : VertexBuffer.Type.values()) {
            String type = attributeType(attribute);
            if (type != null) {
                String name = "in" + attribute.name();
                entries.add(new Entry("Attribute / Input", name, "vertex input " + aliases(type),
                        Icons.attrib, () -> true, point -> diagram.addAttribute(name, type, point),
                        new ShaderWireAdd.Provider(new ShaderNodeVariable(type, "Attr", name),
                                ShaderNodePanel.NodeType.Attribute)));
            }
        }
        if (diagram.getEditorParent() instanceof MatDefEditorlElement editor) {
            MatDefBlock definition = editor.obj.getLookup().lookup(MatDefBlock.class);
            if (definition != null) {
                for (MatParamBlock parameter : definition.getMatParams()) {
                    entries.add(new Entry("MaterialParam", parameter.getName() + "  (" + parameter.getType() + " reference)",
                            "material parameter reference " + parameter.getType() + " "
                                    + aliases(com.jme3.gde.materialdefinition.utils.MaterialUtils.getMatParamType(parameter)),
                            Icons.mat, () -> true, point -> {
                                ShaderNodePanel source = editor.createParameterPanel(parameter.getName(), null);
                                if (source != null) {
                                    try {
                                        diagram.duplicateParameterView(source, point);
                                    } finally {
                                        source.cleanup();
                                    }
                                }
                            }, new ShaderWireAdd.Provider(new ShaderNodeVariable(
                                    com.jme3.gde.materialdefinition.utils.MaterialUtils.getMatParamType(parameter),
                                    "MatParam", parameter.getName()), ShaderNodePanel.NodeType.MatParam)));
                }
            }
        }
        return entries;
    }

    private Entry materialType(String type, String fields) {
        return new Entry("MaterialParam", "New " + type, "material parameter " + type + " " + fields,
                Icons.mat, () -> true, point -> {
                    AddMaterialParameterDialog dialog = new AddMaterialParameterDialog(null, true, diagram, point, type);
                    dialog.setLocationRelativeTo(diagram);
                    dialog.setVisible(true);
                });
    }

    private void startIndex() {
        cancelIndex();
        ProjectAssetManager manager = assetManager.get();
        if (manager == null) {
            return;
        }
        if (manager != indexedManager) {
            shaderEntries = List.of();
            indexedManager = manager;
        }
        status.setText("Loading shader nodes...");
        status.setVisible(!field.getText().isBlank());
        index = new SwingWorker<>() {
            @Override
            protected List<Entry> doInBackground() {
                LinkedHashSet<String> paths = new LinkedHashSet<>();
                for (String path : manager.getProjectShaderNodeDefs()) {
                    if (!path.startsWith("Shaders/ShaderNodeBuiltins/")) {
                        paths.add(path);
                    }
                }
                paths.addAll(manager.getDependenciesShaderNodeDefs());
                paths.addAll(BuiltinShaderNodeAssets.additionalDefinitions());
                List<Entry> entries = new ArrayList<>();
                for (String path : paths) {
                    if (isCancelled()) {
                        break;
                    }
                    try {
                        for (ShaderNodeDefinition definition : BuiltinShaderNodeAssets.loadForSelection(manager, path)) {
                            String stage = definition.getType() == com.jme3.shader.Shader.ShaderType.Vertex ? "VS" : "FS";
                            ShaderNodeConstants.Type constant = ShaderNodeConstants.type(definition, path);
                            String category = constant != null ? "Constant"
                                    : path.contains("/MathLibrary/")
                                            ? path.contains("Texture") || path.contains("UV")
                                                    ? "Texture" : "Math"
                                            : "ShaderNode";
                            entries.add(new Entry(category,
                                    "[" + stage + "] " + (constant == null ? definition.getName() : constant.glsl),
                                    shaderFields(path, definition) + (constant == null ? "" : " literal constant " + constant.glsl),
                                    definition.getType() == com.jme3.shader.Shader.ShaderType.Vertex ? Icons.vert : Icons.frag,
                                    () -> true, point -> addDefinition(manager, path, definition, point),
                                    new ShaderWireAdd.Definition(definition, path)));
                        }
                    } catch (Exception failure) {
                        LOG.log(Level.FINE, "Could not index shader node " + path, failure);
                    }
                }
                return entries;
            }

            @Override
            protected void done() {
                if (index != this || isCancelled()) {
                    return;
                }
                try {
                    shaderEntries = get();
                } catch (CancellationException ignored) {
                    return;
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException failure) {
                    LOG.log(Level.WARNING, "Could not index graph additions", failure.getCause());
                    status.setText("Some shader nodes could not be loaded.");
                } finally {
                    index = null;
                }
                refresh();
            }
        };
        index.execute();
    }

    private void addDefinition(ProjectAssetManager manager, String path, ShaderNodeDefinition selected, Point point) {
        try {
            String prepared = BuiltinShaderNodeAssets.prepare(manager, manager.getAssetFolder(), path);
            ShaderNodeDefinition actual = prepared.equals(path) ? selected
                    : BuiltinShaderNodeAssets.loadForSelection(manager, prepared).stream()
                            .filter(item -> item.getName().equals(selected.getName()) && item.getType() == selected.getType())
                            .findFirst().orElseThrow(() -> new IllegalStateException("Prepared node definition is missing"));
            diagram.addNodesFromDefs(List.of(actual), prepared, point);
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Could not add shader node " + path, failure);
            DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(
                    "Could not add shader node " + selected.getName() + ": " + failure.getMessage(),
                    NotifyDescriptor.ERROR_MESSAGE));
        }
    }

    private void cancelIndex() {
        if (index != null) {
            index.cancel(true);
            index = null;
        }
    }

    static String shaderFields(String path, ShaderNodeDefinition definition) {
        StringBuilder fields = new StringBuilder(path).append(' ').append(definition.getName())
                .append(' ').append(definition.getType()).append(' ')
                .append(definition.getDocumentation() == null ? "" : definition.getDocumentation());
        if (definition.getType() == com.jme3.shader.Shader.ShaderType.Vertex) {
            fields.append(" VS vertex");
        } else if (definition.getType() == com.jme3.shader.Shader.ShaderType.Fragment) {
            fields.append(" PS FS pixel fragment");
        }
        for (ShaderNodeVariable variable : definition.getInputs()) {
            fields.append(' ').append(variable.getName()).append(' ').append(aliases(variable.getType()));
        }
        for (ShaderNodeVariable variable : definition.getOutputs()) {
            fields.append(' ').append(variable.getName()).append(' ').append(aliases(variable.getType()));
        }
        return fields.toString();
    }

    static String aliases(String type) {
        return switch (type == null ? "" : type) {
            case "sampler2D" -> "sampler2D Texture2D texture sample";
            case "samplerCube" -> "samplerCube TextureCubeMap texture cube";
            case "sampler2DArray" -> "sampler2DArray TextureArray texture";
            case "vec2" -> "vec2 Vector2";
            case "vec3" -> "vec3 Vector3";
            case "vec4" -> "vec4 Vector4 Color colour";
            case "mat3" -> "mat3 Matrix3 Matrix3f";
            case "mat4" -> "mat4 Matrix4 Matrix4f";
            case "bool" -> "bool Boolean";
            default -> type == null ? "" : type;
        };
    }

    private static String attributeType(VertexBuffer.Type type) {
        return switch (type) {
            case BindPosePosition, BindPoseTangent, Tangent, Color -> "vec4";
            case Position, Normal, BindPoseNormal, Binormal -> "vec3";
            case Size -> "float";
            case BoneWeight, HWBoneWeight -> "vec4";
            case BoneIndex, HWBoneIndex -> "uvec4";
            case TexCoord, TexCoord2, TexCoord3, TexCoord4, TexCoord5, TexCoord6, TexCoord7, TexCoord8 -> "vec2";
            default -> null;
        };
    }

    static List<Entry> groupedMatches(List<Entry> entries, String query) {
        String[] terms = query.toLowerCase(Locale.ROOT).strip().split("\\s+");
        Map<String, List<Entry>> groups = new LinkedHashMap<>();
        for (Entry entry : entries) {
            boolean matches = true;
            for (String term : terms) {
                if (!entry.fields.contains(term)) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                groups.computeIfAbsent(entry.category, key -> new ArrayList<>()).add(entry);
            }
        }
        List<Entry> grouped = new ArrayList<>();
        groups.forEach((category, matches) -> {
            grouped.add(new Entry(category, category, "", null, () -> false, null));
            matches.sort(Comparator.comparing(entry -> entry.label.toLowerCase(Locale.ROOT)));
            grouped.addAll(matches);
        });
        return grouped;
    }

    void replaceCatalog(List<Entry> entries) {
        basicEntries = List.copyOf(entries);
        shaderEntries = List.of();
        refresh();
    }

    JTextField searchField() {
        return field;
    }

    List<Entry> visibleEntries() {
        return java.util.Collections.list(model.elements());
    }

    private void refresh() {
        boolean searching = wireOrigin != null || !field.getText().isBlank();
        for (Component component : originalItems) {
            component.setVisible(!searching);
        }
        scroll.setVisible(searching);
        status.setVisible(searching && index != null);
        Entry selected = results.getSelectedValue();
        List<Entry> entries = new ArrayList<>(basicEntries);
        entries.addAll(shaderEntries);
        if (wireOrigin != null) {
            entries = wireEntries(entries, wireOrigin, wireTechnique);
        }
        model.clear();
        for (Entry entry : groupedMatches(entries, field.getText())) {
            model.addElement(entry);
        }
        if (searching && model.isEmpty()) {
            model.addElement(new Entry("", "No matching additions", "", null, () -> false, null));
        }
        int previous = selected == null ? -1 : model.indexOf(selected);
        results.setSelectedIndex(previous);
        if (previous < 0) {
            navigate(1);
        }
        scroll.setPreferredSize(new Dimension(460, Math.min(14, Math.max(2, model.size())) * 27));
        if (popup.isVisible()) {
            popup.pack();
        }
    }

    private void navigate(int direction) {
        if (wireOrigin == null && field.getText().isBlank()) {
            return;
        }
        int row = results.getSelectedIndex();
        if (row < 0) {
            row = direction > 0 ? -1 : model.size();
        }
        for (int count = 0; count < model.size(); count++) {
            row += direction;
            if (row < 0 || row >= model.size()) {
                return;
            }
            if (model.get(row).canActivate()) {
                results.setSelectedIndex(row);
                results.ensureIndexIsVisible(row);
                return;
            }
        }
    }

    void activateSelection() {
        if (wireOrigin == null && field.getText().isBlank()) {
            return;
        }
        Entry entry = results.getSelectedValue();
        if (entry == null || !entry.canActivate()) {
            return;
        }
        Point location = new Point(clickPosition.get());
        MenuSelectionManager.defaultManager().clearSelectedPath();
        popup.setVisible(false);
        SwingUtilities.invokeLater(() -> entry.action.accept(location));
    }

    private List<Entry> wireEntries(List<Entry> entries, ShaderNodeDot origin, String technique) {
        List<Entry> result = new ArrayList<>();
        if (!ShaderWireAdd.valid(diagram, origin, technique)) {
            return result;
        }
        for (Entry entry : entries) {
            if (entry.candidate == null) {
                continue;
            }
            List<ShaderWireAdd.Port> compatible = wirePorts.computeIfAbsent(entry,
                    value -> ShaderWireAdd.compatible(origin, value.candidate));
            for (ShaderWireAdd.Port port : compatible) {
                result.add(new Entry(entry.category, entry.label + "  -> " + port.name() + " (" + port.type() + ")",
                        entry.fields, entry.icon, () -> entry.canActivate() && ShaderWireAdd.valid(diagram, origin, technique),
                        point -> {
                            try {
                                ShaderWireAdd.createAndConnect(diagram, origin, technique, port, () -> entry.action.accept(point));
                            } catch (java.io.IOException failure) {
                                DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                                        failure.getMessage(), NotifyDescriptor.WARNING_MESSAGE));
                            }
                        }));
            }
        }
        return result;
    }
}

