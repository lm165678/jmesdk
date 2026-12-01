/*
 *  Copyright (c) 2009-2018 jMonkeyEngine
 *  All rights reserved.
 * 
 *  Redistribution and use in source and binary forms, with or without
 *  modification, are permitted provided that the following conditions are
 *  met:
 * 
 *  * Redistributions of source code must retain the above copyright
 *    notice, this list of conditions and the following disclaimer.
 * 
 *  * Redistributions in binary form must reproduce the above copyright
 *    notice, this list of conditions and the following disclaimer in the
 *    documentation and/or other materials provided with the distribution.
 * 
 *  * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *    may be used to endorse or promote products derived from this software
 *    without specific prior written permission.
 * 
 *  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 *  "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 *  TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 *  PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 *  CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 *  EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 *  PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 *  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 *  LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 *  NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 *  SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.ConnectionEndpoint;
import com.jme3.gde.core.editor.nodes.NodePanel;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.DefinitionBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.gde.core.editor.icons.Icons;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.materialdefinition.editor.previews.BasePreview;
import com.jme3.gde.materialdefinition.editor.previews.PreviewFactory;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.gde.materialdefinition.utils.ShaderNodeConstants;
import com.jme3.gde.materialdefinition.utils.ShaderNodeMathAssets;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Color;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.GroupLayout;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.WeakListeners;

/**
 * The ShaderNodePanel is the ShaderNode specific implementation of 
 * {@link NodePanel}. 
 * @author MeFisto94
 */
public class ShaderNodePanel extends NodePanel implements InOut, 
        PropertyChangeListener {
    private NodeType type = NodeType.Vertex;
    private boolean subtractSelection;
    private ShaderNodeVariable materialParameter;
    private ProjectAssetManager parameterAssets;
    private boolean colorParameter;
    private String parameterReferenceId;
    private ShaderNodeDefinition tooltipDefinition;
    private String nodeTooltip;
    private boolean constant;
    private String staticSwitchParameter;
    private javax.swing.JCheckBox staticSwitchToggle;
    private String constantDisplayName = "";
    protected Shader.ShaderType shaderType;
    // The Name of the currently active Technique
    private String techName;
    // Required for the Editor
    protected List<String> filePaths = new ArrayList<String>();
    
    public enum NodeType {
        Vertex(new Color(220, 220, 70)),//yellow
        Fragment(new Color(114, 200, 255)),//bleue
        Attribute(Color.WHITE),
        MatParam(new Color(70, 220, 70)),//green
        WorldParam(new Color(220, 70, 70)); //red
        private Color color;

        private NodeType() {
        }

        private NodeType(Color color) {
            this.color = color;
        }

        public Color getColor() {
            return color;
        }
    }

    public ShaderNodePanel(ShaderNodeBlock node, ShaderNodeDefinition def) {
        super();
        tooltipDefinition = def;
        nodeTooltip = ShaderNodeTooltips.definition(def);
        
        shaderType = def.getType();
        if (shaderType == Shader.ShaderType.Vertex) {
            type = NodeType.Vertex;
        } else {
            type = NodeType.Fragment;
        }
        node.addPropertyChangeListener(WeakListeners.propertyChange(this, node));
        this.addPropertyChangeListener(WeakListeners.propertyChange(node, this));
        
        String defPath = node.getDefinition().getPath();
        ShaderNodeConstants.Type literalType = ShaderNodeConstants.type(def, defPath);
        BasePreview literal = null;
        constant = literalType != null;
        if (constant) {
            try {
                String value = ShaderNodeConstants.value(node, literalType);
                literal = new ShaderConstantValue(literalType, value, updated -> {
                    if (getDiagram() != null && getDiagram().getEditorParent() instanceof MatDefEditorlElement editor) {
                        editor.setConstantValue(node, literalType, updated);
                    }
                });
            } catch (IllegalArgumentException customExpression) {
                // Hand-edited nonliteral mappings retain the ordinary visible input.
            }
        }
        boolean literalOnly = literal != null;
        int switchMarker = def.getName().indexOf("__SdkStaticSwitch");
        if (switchMarker >= 0 && defPath.startsWith("Shaders/ShaderNodeBuiltins/")
                && def.getName().matches("(Vertex|Fragment)StaticSwitch[A-Za-z0-9]+__SdkStaticSwitch[0-9]+")) {
            staticSwitchParameter = def.getName().substring(switchMarker + 2);
            literal = new BasePreview(new ShaderNodeVariable("bool", staticSwitchParameter)) { };
            staticSwitchToggle = new javax.swing.JCheckBox("Enable macro");
            staticSwitchToggle.setToolTipText(staticSwitchParameter);
            staticSwitchToggle.addActionListener(event -> {
                if (getDiagram() != null && getDiagram().getEditorParent() instanceof MatDefEditorlElement editor) {
                    editor.notifyDefaultValueUpdated(staticSwitchParameter, Boolean.toString(staticSwitchToggle.isSelected()));
                    refreshStaticSwitch(editor);
                }
            });
            literal.add(staticSwitchToggle);
            literal.setSize(literal.getPreferredSize());
        }
        init(literalOnly ? List.of() : def.getInputs(), def.getOutputs(), null, false, literal);
        setToolbar(new ShaderNodeToolBar(this));
        refresh(node);
        if (constant) {
            installConstantNameMenu();
        } else if (BuiltinShaderNodeAssets.isLegacyAlphaDiscard(def, defPath)) {
            installAlphaDiscardUpgradeMenu(node);
        }

        filePaths.addAll(def.getShadersPath());
        filePaths.add(defPath);    
    }

    public ShaderNodePanel(ShaderNodeVariable singleOut, NodeType type) {
        this(singleOut, type, null, false);
    }

    public ShaderNodePanel(ShaderNodeVariable singleOut, NodeType type, ProjectAssetManager assets, boolean color) {
        this(singleOut, type, assets, color, null);
    }

    public ShaderNodePanel(ShaderNodeVariable singleOut, NodeType type, ProjectAssetManager assets, boolean color,
            String referenceId) {
        super();
        this.type = type;
        nodeTooltip = ShaderNodeTooltips.variable(singleOut, type);
        if (type == NodeType.MatParam) {
            materialParameter = singleOut;
            parameterAssets = assets;
            colorParameter = color;
            parameterReferenceId = referenceId;
        }
        init(List.of(), List.of(singleOut), assets, color);
        setToolTipText(nodeTooltip);
        header.setToolTipText(nodeTooltip);
        setToolbar(new ShaderNodeToolBar(this));
        if (materialParameter != null) {
            installParameterMenu();
        }
    }

    String materialParameterName() {
        return materialParameter == null ? null : materialParameter.getName();
    }

    @Override
    public void setTitle(String title) {
        boolean named = constant && !constantDisplayName.isEmpty();
        super.setTitle(named ? constantDisplayName : title);
        if (named) {
            header.setToolTipText(constantDisplayName);
            setToolTipText(nodeTooltip);
        } else if (nodeTooltip != null) {
            setToolTipText(nodeTooltip);
            header.setToolTipText(nodeTooltip);
        }
    }

    void refreshStaticSwitch(MatDefEditorlElement editor) {
        if (staticSwitchToggle != null) {
            staticSwitchToggle.setSelected(editor.staticSwitchEnabled(staticSwitchParameter));
        }
    }

    boolean isConstant() {
        return constant;
    }

    void setConstantDisplayName(String displayName) {
        constantDisplayName = displayName;
        setTitle(getName());
    }

    /**
     * 第一步：右键常量节点，选择 Rename Constant…，输入用途名称。
     * 第二步：确认后图中显示该名称。留空恢复默认标题，Ctrl+Z 可撤销。
     * 名称随材质图布局保存，着色器标识符与连线使用原有节点名称。
     */
    private void installConstantNameMenu() {
        JMenuItem rename = new JMenuItem("Rename Constant…");
        rename.addActionListener(event -> {
            if (getDiagram() instanceof ShaderNodeDiagram graph
                    && graph.getEditorParent() instanceof MatDefEditorlElement editor) {
                NotifyDescriptor.InputLine dialog = new NotifyDescriptor.InputLine(
                        "Display name (empty restores the default)", "Rename Constant");
                dialog.setInputText(constantDisplayName);
                if (DialogDisplayer.getDefault().notify(dialog) == NotifyDescriptor.OK_OPTION) {
                    editor.renameConstant(this, dialog.getInputText().strip());
                }
            }
        });
        JPopupMenu menu = new JPopupMenu();
        menu.add(rename);
        setComponentPopupMenu(menu);
        header.setInheritsPopupMenu(true);
    }

    /**
     * 第一步：右键旧版 AlphaDiscard，选择 Upgrade AlphaDiscard 并指定值类型。
     * 第二步：将上游数据接入 value，再把 result 接入消费它的片元节点。
     * 旧 alpha 和 threshold 输入会保留在 alpha 和 cutoff 上。
     */
    private void installAlphaDiscardUpgradeMenu(ShaderNodeBlock node) {
        JMenuItem upgrade = new JMenuItem("Upgrade AlphaDiscard…");
        upgrade.addActionListener(event -> {
            if (getDiagram() instanceof ShaderNodeDiagram graph
                    && graph.getEditorParent() instanceof MatDefEditorlElement editor) {
                Object type = JOptionPane.showInputDialog(graph.dialogAnchor(),
                        "Choose the type of value and result. Connect result to the output path after upgrading.",
                        "Upgrade AlphaDiscard", JOptionPane.QUESTION_MESSAGE, null,
                        ShaderNodeMathAssets.alphaDiscardTypes().toArray(), "vec4");
                if (type instanceof String valueType) {
                    try {
                        editor.upgradeAlphaDiscard(node, valueType);
                    } catch (IOException failure) {
                        DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(
                                failure.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
                    }
                }
            }
        });
        JPopupMenu menu = new JPopupMenu();
        menu.add(upgrade);
        setComponentPopupMenu(menu);
        header.setInheritsPopupMenu(true);
    }

    String parameterReferenceId() {
        return parameterReferenceId;
    }

    ShaderNodePanel parameterCopy(String referenceId) {
        ShaderNodeVariable copy = new ShaderNodeVariable(materialParameter.getType(), "MatParam",
                materialParameter.getName(), materialParameter.getMultiplicity());
        copy.setDefaultValue(materialParameter.getDefaultValue());
        return new ShaderNodePanel(copy, NodeType.MatParam, parameterAssets, colorParameter, referenceId);
    }

    void synchronizeParameterValue(String value) {
        if (materialParameter == null || Objects.equals(value, materialParameter.getDefaultValue())) {
            return;
        }
        materialParameter.setDefaultValue(value);
        if (!previews.isEmpty()) {
            BasePreview previous = (BasePreview) previews.getFirst();
            BasePreview preview = PreviewFactory.createPreviewComponent(materialParameter, parameterAssets, colorParameter);
            preview.enablePreviewMenu();
            preview.addPropertyChangeListener(this);
            ((GroupLayout) content.getLayout()).replace(previous, preview);
            previews.set(0, preview);
            previous.removePropertyChangeListener(this);
            previous.cleanup();
            revalidate();
            repaint();
        }
    }

    private void installParameterMenu() {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem copy = new JMenuItem("Add Parameter Reference");
        copy.addActionListener(event -> {
            if (getDiagram() instanceof ShaderNodeDiagram shaderDiagram) {
                shaderDiagram.duplicateParameterView(this, new Point(getX() + getWidth() + 35, getY() + 25));
            }
        });
        menu.add(copy);
        JMenuItem remove = new JMenuItem("Remove Material Parameter…");
        remove.addActionListener(event -> {
            if (getDiagram() instanceof ShaderNodeDiagram shaderDiagram) {
                shaderDiagram.removeMaterialParameter(materialParameterName());
            }
        });
        menu.add(remove);
        setComponentPopupMenu(menu);
        header.setInheritsPopupMenu(true);
    }
    
    private void init(List<ShaderNodeVariable> inputs, List<ShaderNodeVariable> outputs,
            ProjectAssetManager assets, boolean color) {
        init(inputs, outputs, assets, color, null);
    }

    private void init(List<ShaderNodeVariable> inputs, List<ShaderNodeVariable> outputs,
            ProjectAssetManager assets, boolean color, BasePreview literal) {
        if(outputs.size() == 1 && outputs.get(0).getType().startsWith("sampler")){
            setBounds(0, 0, 120, 80);
        } else if(type == NodeType.WorldParam || type == NodeType.Attribute){
            setBounds(0, 0, 120, 45);
        } else {
            setBounds(0, 0, 120, 40 + inputs.size() * 20 + outputs.size() * 20);
        }
        

        for (ShaderNodeVariable input : inputs) {
            JLabel label = createLabel(input.getType(), input.getName(), ConnectionEndpoint.ParamType.Input);
            ShaderNodeDot dot = createConnectionEndpoint(input.getType(), ConnectionEndpoint.ParamType.Input, input.getName());
            dot.setMultiplicity(input.getMultiplicity());
            inputLabels.add(label);
            inputDots.add(dot);
        }
        int index = 0;
        for (ShaderNodeVariable output : outputs) {
            String outName = output.getName();
            JLabel label = createLabel(output.getType(), outName, ConnectionEndpoint.ParamType.Output);
            ShaderNodeDot dot = createConnectionEndpoint(output.getType(), ConnectionEndpoint.ParamType.Output, outName);
            dot.setMultiplicity(output.getMultiplicity());
            dot.setIndex(index++);
            
            outputLabels.add(label);
            outputDots.add(dot);
            if(type == NodeType.MatParam){
                BasePreview c = PreviewFactory.createPreviewComponent(output, assets, color);
                
                if(c != null){
                    c.enablePreviewMenu();
                    c.addPropertyChangeListener(this);
                    previews.add(c);
                }
            }
            
        }
        if (literal != null) {
            previews.add(literal);
            setSize(Math.max(getWidth(), literal.getWidth() + 24), Math.max(getHeight(), literal.getHeight() + 38));
        }
        initComponents();
        // GroupLayout can add the labels first. Give ports priority for overlapping hits.
        for (ConnectionEndpoint dot : inputDots) {
            content.setComponentZOrder(dot, 0);
        }
        for (ConnectionEndpoint dot : outputDots) {
            content.setComponentZOrder(dot, 0);
        }
        updateType();
        setOpaque(true);
    }

    @Override
    public void keyPressed(java.awt.event.KeyEvent event) {
        if (event.getKeyCode() == java.awt.event.KeyEvent.VK_DELETE) {
            event.consume();
            ((ShaderNodeDiagram) getDiagram()).deleteSelectedItems();
        } else {
            super.keyPressed(event);
        }
    }

    @Override
    public void mousePressed(MouseEvent event) {
        if (!SwingUtilities.isLeftMouseButton(event)) {
            return;
        }
        subtractSelection = event.isShiftDown() && diagram.getSelectedItems().remove(this);
        if (subtractSelection) {
            diagram.repaint();
            event.consume();
            return;
        }
        super.mousePressed(event);
        ((ShaderNodeDiagram) diagram).beginPanelDrag(this, event);
    }

    @Override
    public void mouseDragged(MouseEvent event) {
        if (!subtractSelection && SwingUtilities.isLeftMouseButton(event)) {
            ((ShaderNodeDiagram) diagram).dragPanel(this, event);
        }
    }

    @Override
    public void mouseReleased(MouseEvent event) {
        if (!SwingUtilities.isLeftMouseButton(event)) {
            return;
        }
        if (subtractSelection) {
            subtractSelection = false;
            return;
        }
        // The controller may already have committed this gesture on a wheel zoom.
        ((ShaderNodeDiagram) diagram).endPanelDrag(this);
    }


    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        if (evt.getSource() instanceof BasePreview preview && evt.getNewValue() instanceof String value) {
            if (BasePreview.PREVIEW_VALUE.equals(evt.getPropertyName())) {
                ((MatDefEditorlElement) diagram.getEditorParent()).setPreviewValue(preview.parameterName(), value);
            } else if (BasePreview.MATERIAL_DEFAULT.equals(evt.getPropertyName())) {
                diagram.updateDefaultValue(preview.parameterName(), value);
            }
        } else if (evt.getPropertyName().equals("name")) {
            refresh((ShaderNodeBlock) evt.getSource());
        }
    }
    
    @Override
    /**
     * Keys are important for Selectable
     */
    public String getKey() {
        switch (type) {
            case Attribute:
                return "Attr." + outputLabels.get(0).getText();
            case WorldParam:
                return "WorldParam." + outputLabels.get(0).getText();
            case MatParam:
                return materialParameterKey(materialParameterName(), parameterReferenceId);
            default:
                return techName + "/" + name;
        }
    }
    
    static String materialParameterKey(String name, String referenceId) {
        String canonical = "MatParam." + name;
        return referenceId == null ? canonical : canonical + "/ref/" + referenceId;
    }

    public NodeType getType() {
        return type;
    }
    
    public void setTechName(String techName) {
        this.techName = techName;
    }
    
    /**
     * This methods is responsible for setting the correct icon and text
     * in the header-bar of the node. Call this from your constructor,
     * _after_ components have been inited.
     */
    protected void updateType() {
        switch (type) {
            case Vertex:
                header.setIcon(Icons.vert);
                break;
            case Fragment:
                header.setIcon(Icons.frag);
                break;
            case Attribute:
                header.setIcon(Icons.attrib);
                name = "Attr";
                setTitle(outputLabels.get(0).getText() ); // sets text _and_ tooltip the same
                break;
            case WorldParam:
                header.setIcon(Icons.world);
                name = "WorldParam";
                setTitle(outputLabels.get(0).getText());
                break;
            case MatParam:
                header.setIcon(Icons.mat);
                name = "MatParam";
                setTitle(outputLabels.get(0).getText());
                break;
        }
        color = type.getColor();
    }
    
    /**
     * Utility method to update the node text when the underlying ShaderNode
     * has been changed (called by PropertyChangeListeners)
     * @param node The source shadernode
     */
    protected final void refresh(ShaderNodeBlock node) {
        setNameAndTitle(node.getName());
        if (getDiagram() instanceof ShaderNodeDiagram diagram) {
            diagram.refreshInterpolatorLabels(this);
        }
    }
    
    @Override
    public void cleanup() {
        for (javax.swing.JComponent preview : previews) {
            ((BasePreview) preview).cleanup();
        }
        super.cleanup();
    }

    @Override
    protected boolean canEdit() {
        return (type == NodeType.Fragment || type == NodeType.Vertex);
    }
    
    /**
     * Create a Label for a given ShaderNodes' Input/Output
     * @param glslType The Type (class) of this variable
     * @param txt The Name of this variable
     * @param type Whether this is the input or output
     * @return The IO Label
     */
    protected JLabel createLabel(String glslType, String txt, ConnectionEndpoint.ParamType type) {
        JLabel label = super.createLabel(txt, type);
        label.setToolTipText(ShaderNodeTooltips.port(type.toString(), glslType, txt, tooltipDefinition, this.type));
        return label;
    }
    
    @Override
    public ShaderNodeDot createConnectionEndpoint(String type,
            ConnectionEndpoint.ParamType paramType, String paramName) {
        ShaderNodeDot dot1 = new ShaderNodeDot();
        dot1.setShaderType(shaderType);
        dot1.setNode(this);
        dot1.setText(paramName);
        dot1.setParamType(paramType);
        dot1.setType(type);
        dot1.setToolTipText(ShaderNodeTooltips.port(paramType.toString(), type, paramName, tooltipDefinition, this.type));
        return dot1;
    }
    
    // Callbacks when Connections are formed and released
    @Override
    public void addInputMapping(InputMappingBlock block) {
        firePropertyChange(ShaderNodeBlock.INPUT, null, block);
    }

    @Override
    public void removeInputMapping(InputMappingBlock block) {
        firePropertyChange(ShaderNodeBlock.INPUT, block, null);
    }

    @Override
    public void addOutputMapping(OutputMappingBlock block) {
        firePropertyChange(ShaderNodeBlock.OUTPUT, null, block);
    }

    @Override
    public void removeOutputMapping(OutputMappingBlock block) {
        firePropertyChange(ShaderNodeBlock.OUTPUT, block, null);
    }
    
}
