/*
 * Copyright (c) 2009-2018 jMonkeyEngine
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 * * Redistributions of source code must retain the above copyright
 *   notice, this list of conditions and the following disclaimer.
 *
 * * Redistributions in binary form must reproduce the above copyright
 *   notice, this list of conditions and the following disclaimer in the
 *   documentation and/or other materials provided with the distribution.
 *
 * * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *   may be used to endorse or promote products derived from this software
 *   without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 * TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 * PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.ConnectionEndpoint;
import com.jme3.gde.core.editor.nodes.Connection;
import com.jme3.gde.core.editor.nodes.NodeEditor;
import com.jme3.gde.core.editor.nodes.Diagram;
import com.jme3.gde.core.editor.nodes.NodePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.errorreport.ExceptionPanel;
import com.jme3.gde.materialdefinition.EditableMatDefFile;
import com.jme3.gde.materialdefinition.MatDefDataObject;
import com.jme3.gde.materialdefinition.MatDefMetaData;
import com.jme3.gde.materialdefinition.editor.ShaderNodePanel.NodeType;
import com.jme3.gde.materialdefinition.editor.util.MatDefEditorUtil;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.MatDefParseException;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.TechniqueBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.MappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.WorldParamBlock;
import com.jme3.gde.materialdefinition.navigator.MatDefNavigatorPanel;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.gde.materialdefinition.utils.ShaderNodeConstants;
import com.jme3.gde.materialdefinition.utils.ShaderNodeMathAssets;
import com.jme3.gde.materialdefinition.utils.MaterialUtils;
import com.jme3.gde.materialdefinition.utils.PbrDeferredTechnique;
import com.jme3.gde.materialdefinition.utils.GBufferOutputNode;
import com.jme3.material.Material;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Dimension;
import java.awt.Point;
import java.beans.PropertyVetoException;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.Action;
import javax.swing.SwingUtilities;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.StyledDocument;
import javax.swing.undo.AbstractUndoableEdit;
import org.netbeans.api.editor.document.CustomUndoDocument;
import org.openide.text.NbDocument;
import org.netbeans.core.spi.multiview.CloseOperationState;
import org.netbeans.core.spi.multiview.MultiViewElement;
import org.netbeans.core.spi.multiview.MultiViewElementCallback;
import org.netbeans.core.spi.multiview.text.MultiViewEditorElement;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.awt.UndoRedo;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.nodes.Children;
import org.openide.nodes.Node;
import org.openide.util.Exceptions;
import org.openide.util.Lookup;
import org.openide.util.LookupListener;
import org.openide.util.NbBundle.Messages;
import org.openide.util.RequestProcessor;
import org.openide.util.WeakListeners;
import org.openide.util.lookup.InstanceContent;
import org.openide.windows.TopComponent;

@MultiViewElement.Registration(
        displayName = "#LBL_MatDef_EDITOR",
        iconBase = "com/jme3/gde/core/editor/icons/matdef.png",
        mimeType = "text/jme-materialdefinition",
        persistenceType = TopComponent.PERSISTENCE_ONLY_OPENED,
        preferredID = "MatDefVisual",
        position = 2000)
@Messages("LBL_MatDef_EDITOR=Editor")
public final class MatDefEditorlElement extends JPanel implements 
        MultiViewElement, NodeEditor {
    protected MatDefDataObject obj;
    private final MatDefEditorToolBar toolbar = new MatDefEditorToolBar();
    private transient MultiViewElementCallback callback;
    InstanceContent content;
    Selectable prevNode;
    MatDefMetaData metaData;
    private final RequestProcessor.Task metadataSave = RequestProcessor.getDefault().create(() -> metaData.save());
    private final Map<String, String> previewValues = new HashMap<>();
    private Lookup.Result<Material> previewMaterials;
    private final LookupListener previewListener = event -> refresh();
    private int previewRevision;
    private boolean editingGraphLayout;
    private Lookup.Result<Selectable> navigatorSelection;
    private final LookupListener navigatorListener = event -> {
        Iterator<? extends Selectable> selection = navigatorSelection.allInstances().iterator();
        if (selection.hasNext()) {
            Selectable selected = selection.next();
            if (prevNode == null || !selected.getKey().equals(prevNode.getKey())) {
                prevNode = this.diagram1.select(selected.getKey());
            }
        }
    };
    private StyledDocument observedDocument;
    private String layoutRequestedFor;
    private boolean documentReloadQueued;
    private final DocumentListener documentListener = new DocumentListener() {
        @Override
        public void insertUpdate(DocumentEvent event) {
            documentChanged();
        }

        @Override
        public void removeUpdate(DocumentEvent event) {
            documentChanged();
        }

        @Override
        public void changedUpdate(DocumentEvent event) {
        }
    };

    @SuppressWarnings("LeakingThisInConstructor")
    public MatDefEditorlElement(final Lookup lkp) {
        initComponents();
        jScrollPane1.setViewportView(ShaderGraphZoom.create(diagram1));
        jScrollPane1.getViewport().setScrollMode(javax.swing.JViewport.SIMPLE_SCROLL_MODE);
        jScrollPane1.getViewport().setBackground(diagram1.getBackground());
        jScrollPane1.addComponentListener(diagram1);
        obj = lkp.lookup(MatDefDataObject.class);
        metaData = lkp.lookup(MatDefMetaData.class);
        if (obj == null) { // This happens when there was an error or maybe the object
            // has already been freed
            throw new IllegalArgumentException("Cannot build MatDefEditorlElement: obj null");
        }
        
        final EditableMatDefFile file = obj.getEditableFile();
        shaderEditPanel1.setVisible(false);
        shaderEditPanel1.setParent(this);
        file.loadForGraph(lkp);

        if (!file.isLoaded()) {
            throw new IllegalArgumentException("Cannot build MatDefEditorlElement: Failed at loading the EditableMatDefFile");
        }
        previewMaterials = lkp.lookupResult(Material.class);
        previewMaterials.addLookupListener(previewListener);
        toolbar.setParent(this);
        reload(file, lkp);
    }

    private void initDiagram(Lookup lkp) throws NumberFormatException {
        MatDefParseException parseError = obj.getEditableFile().getParseError();
        if (parseError != null) {
            String msg = "The material definition could not be fully parsed: " + parseError.getMessage()
                    + "\n\nThe diagram below may be incomplete. Please fix the file in the text editor.";
            DialogDisplayer.getDefault().notifyLater(
                    new NotifyDescriptor.Message(msg, NotifyDescriptor.WARNING_MESSAGE));
        }
        initDiagramInternal(lkp);
    }

    private void initDiagramInternal(Lookup lkp) throws NumberFormatException {
        /* Note: I don't know if the following could also be done by calling
         * {@link ShaderNodeDiagram#addNodesFromDefs()} etc
         */
        
        diagram1.clear();
        prevNode = null;
        diagram1.setEditorParent(this);

        ProjectAssetManager manager = obj.getLookup().lookup(ProjectAssetManager.class);
        final MatDefBlock matDef = obj.getLookup().lookup(MatDefBlock.class);
        TechniqueBlock technique = getTechnique();
        if (technique == null) {
            // Partial parse: no technique could be built, nothing to draw.
            diagram1.setCurrentTechniqueName(null);
            return;
        }

        diagram1.setCurrentTechniqueName(technique.getName());

        List<ShaderNodeVariable> vertexGlobals = new ArrayList<ShaderNodeVariable>();
        List<ShaderNodeVariable> fragmentGlobals = new ArrayList<ShaderNodeVariable>();
        List<ShaderNodeVariable> attributes = new ArrayList<ShaderNodeVariable>();
        List<ShaderNodeVariable> uniforms = new ArrayList<ShaderNodeVariable>();
        initData(technique, manager, vertexGlobals, fragmentGlobals, attributes, matDef, uniforms);
        ensureGlobal(vertexGlobals, "position");
        ensureGlobal(fragmentGlobals, "color");

        int i = 0;
        for (ShaderNodeBlock sn : technique.getShaderNodes()) {
            ShaderNodeDefinition def = MaterialUtils.loadShaderNodeDefinition(sn, manager);
            NodePanel np = new ShaderNodePanel(sn, def);
            diagram1.addNode(np);
            Point position = getPositionFromMetaData(np.getKey(), 150 * i + 20, 190);
            np.setLocation(position);
            i++;
        }
        int outputX = 20;
        for (ShaderNodeBlock sn : technique.getShaderNodes()) {
            NodePanel node = diagram1.getNodePanel(technique.getName() + "/" + sn.getName());
            outputX = Math.max(outputX, node.getX() + node.getWidth() + 60);
        }

        boolean deferred = PbrDeferredTechnique.isGBuffer(technique);
        ShaderOutputPanel vertexOutput = null;
        ShaderOutputPanel fragmentOutput = null;
        boolean hasNodes = !technique.getShaderNodes().isEmpty();
        if (hasNodes || metaData.getProperty(technique.getName() + "/VSOutput", null) != null) {
            vertexOutput = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            vertexGlobals.forEach(vertexOutput::addGlobal);
            vertexOutput.setLocation(getPositionFromMetaData(vertexOutput.getKey(), outputX, 125));
        }
        if (!deferred && (hasNodes || metaData.getProperty(technique.getName() + "/FSOutput", null) != null)) {
            fragmentOutput = new ShaderOutputPanel(Shader.ShaderType.Fragment);
            fragmentGlobals.forEach(fragmentOutput::addGlobal);
            fragmentOutput.setLocation(getPositionFromMetaData(fragmentOutput.getKey(), outputX + 300, 125));
        }
        diagram1.setStageOutputs(vertexOutput, fragmentOutput, deferred);
        i = 0;
        for (ShaderNodeVariable shaderNodeVariable : attributes) {
            NodePanel np = diagram1.getNodePanel(shaderNodeVariable.getNameSpace() + "." + shaderNodeVariable.getName());
            if (np == null) {
                np = new ShaderNodePanel(shaderNodeVariable, NodeType.Attribute);
                diagram1.addNode(np);
                Point position = getPositionFromMetaData(np.getKey(), 150 * i + 20, 5);
                np.setLocation(position);
                i++;
            }
        }
        i = 0;
        for (ShaderNodeVariable shaderNodeVariable : uniforms) {
            NodePanel np = diagram1.getNodePanel(shaderNodeVariable.getNameSpace() + "." + shaderNodeVariable.getName());
            if (np == null) {
                if (shaderNodeVariable.getNameSpace().equals("MatParam")) {
                    MatParamBlock param = matDef.getMatParam(shaderNodeVariable.getName());
                    np = new ShaderNodePanel(shaderNodeVariable, NodeType.MatParam, manager,
                            "Color".equals(param.getType()));
                } else {
                    np = new ShaderNodePanel(shaderNodeVariable, NodeType.WorldParam);
                }
                diagram1.addNode(np);
                Point position = getPositionFromMetaData(np.getKey(), 150 * i + 20, 65);
                np.setLocation(position);

                i++;
            }
        }

        diagram1.loadComments(metaData.getProperty(
                diagram1.getCurrentTechniqueName() + "/__comments", ""));


        diagram1.loadParameterLayout(metaData.getProperty(technique.getName() + "/__parameterReferences", ""));
        diagram1.loadInterpolatorLayout(metaData.getProperty(technique.getName() + "/__interpolators", ""));

        for (ShaderNodeBlock shaderNode : technique.getShaderNodes()) {
            ShaderNodePanel panel = (ShaderNodePanel) diagram1.getNodePanel(
                    technique.getName() + "/" + shaderNode.getName());
            List<InputMappingBlock> inputs = shaderNode.getInputs();
            if (inputs != null) {
                for (InputMappingBlock mapping : inputs) {
                    if (!mapping.isBuiltinSamplerFallback()) {
                        makeConnection(mapping, panel.shaderType);
                    }
                }
            }
            List<OutputMappingBlock> outputs = shaderNode.getOutputs();
            if (outputs != null) {
                for (OutputMappingBlock mapping : outputs) {
                    makeConnection(mapping, panel.shaderType);
                }
            }
        }

        if (technique.getName().equals(layoutRequestedFor) || !hasSavedGraphLayout(technique)) {
            layoutRequestedFor = null;
            diagram1.autoLayout();
            metaData.setProperty(technique.getName() + "/__layoutInitialized", "true");
            metadataSave.schedule(150);
        }
        diagram1.fixSize();
        refresh();
        if (navigatorSelection == null) {
            MatDefNavigatorPanel nav = obj.getLookup().lookup(MatDefNavigatorPanel.class);
            if (nav != null) {
                navigatorSelection = nav.getLookup().lookupResult(Selectable.class);
                navigatorSelection.addLookupListener(navigatorListener);
            }
        }
    }

    private boolean hasSavedGraphLayout(TechniqueBlock technique) {
        String prefix = technique.getName() + "/";
        if (metaData.hasStoredProperty(prefix + "__layoutInitialized")) {
            return true;
        }
        for (java.awt.Component component : diagram1.getComponents()) {
            if (component instanceof Selectable selectable
                    && metaData.hasStoredProperty(prefix + selectable.getKey())) {
                return true;
            }
        }
        return false;
    }

    public void switchTechnique(TechniqueBlock tech) {
        obj.getEditableFile().setCurrentTechnique(tech);        
        reload(obj.getEditableFile(), obj.getLookup());
    }

    public Diagram getDiagram() {
        return diagram1;
    }
    
    

    @Override
    public String getName() {
        return "MatDefVisualElement";
    }

    @Override
    public void selectionChanged(Selectable selectable) {
        MatDefNavigatorPanel nav = obj.getLookup().lookup(MatDefNavigatorPanel.class);
        //It's possible that the navigator is null if it's collapsed in the ui.
        //In that case we early return to avoid further issues
        if(nav == null){
            return;
        }
        try {
            Node n = findNode(nav.getExplorerManager().getRootContext(), selectable.getKey());
            if (n == null) {
                n = nav.getExplorerManager().getRootContext();
            }
            prevNode = selectable;
            nav.getExplorerManager().setSelectedNodes(new Node[]{n});
            //FIXME this is hackish, each time it's used it spits a warning in the log.
            //without this line selecting a node in the editor select it in 
            //the navigator explorer but does not displays its property sheet.
            //the warning says to manipulate the MultiViewElement lookup, but it just voids the tree view             
            callback.getTopComponent().setActivatedNodes(new Node[]{n});

        } catch (PropertyVetoException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    public void refresh() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::refresh);
            return;
        }
        int revision = ++previewRevision;
        if (previewMaterials == null) {
            return;
        }
        TechniqueBlock technique = getTechnique();
        Material material = obj.getLookup().lookup(Material.class);
        if (technique == null || material == null) {
            return;
        }
        String techniqueName = technique.getName();
        if (previewValues.isEmpty()) {
            diagram1.refreshPreviews(material, techniqueName);
            return;
        }

        MatDefBlock graph = obj.getLookup().lookup(MatDefBlock.class);
        if (graph == null) {
            return;
        }
        String source = graph.toString();
        Map<String, String> overrides = Map.copyOf(previewValues);
        ProjectAssetManager assets = getAssetManager();
        String path = assets.getRelativeAssetPath(obj.getPrimaryFile().getPath());
        RequestProcessor.getDefault().post(() -> {
            try {
                Material preview = ShaderGraphPreviewMaterial.create(assets, path, source, overrides);
                SwingUtilities.invokeLater(() -> {
                    if (revision == previewRevision) {
                        diagram1.refreshPreviews(preview, techniqueName);
                    }
                });
            } catch (IOException | RuntimeException ex) {
                Logger.getLogger(MatDefEditorlElement.class.getName()).log(Level.WARNING,
                        "Could not apply shader graph preview values", ex);
            }
        });
    }

    void setPreviewValue(String parameter, String value) {
        previewValues.put(parameter, value);
        diagram1.synchronizeParameterValue(parameter, value);
        refresh();
    }

    public void setModified() {
        obj.setModified(true);
    }

    public ProjectAssetManager getAssetManager() {
        return obj.getLookup().lookup(ProjectAssetManager.class);
    }

    public void showShaderEditor(String nodeName, ShaderNodePanel.NodeType type, List<String> pathList) {

        try {
            ShaderNodeSourceFiles.Sources sources = ShaderNodeSourceFiles.resolve(getAssetManager(), pathList);
            shaderEditPanel1.setFiles(nodeName, type, sources.editable(), sources.readOnly());
        } catch (IOException exception) {
            Exceptions.printStackTrace(exception);
            return;
        }
        shaderEditPanel1.revalidate();
        if (!shaderEditPanel1.isVisible() || jSplitPane.getDividerLocation() == jSplitPane.getMinimumDividerLocation()) {
            shaderEditPanel1.setVisible(true);
            int width = jSplitPane.getWidth();
            int divider = width > 0 ? Math.round(width * 0.55f) : 650;
            if (width > 0) {
                divider = Math.min(divider, Math.max(200, width - 300));
            }
            jSplitPane.setDividerLocation(divider);
        }

    }

    public ShaderEditPanel getShaderEditor() {
        return shaderEditPanel1;
    }

    private Node findNode(Node root, String key) {
        if (root instanceof Selectable) {
            Selectable s = (Selectable) root;
            if (s.getKey().equals(key)) {
                return root;
            } else if (root.getChildren() != Children.LEAF) {
                Node n;
                for (Node node : root.getChildren().getNodes()) {
                    n = findNode(node, key);
                    if (n != null) {
                        return n;
                    }
                }
            }
        }

        return null;

    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        jSplitPane = new javax.swing.JSplitPane();
        shaderEditPanel1 = new com.jme3.gde.materialdefinition.editor.ShaderEditPanel();
        jScrollPane1 = new javax.swing.JScrollPane();
        diagram1 = new com.jme3.gde.materialdefinition.editor.ShaderNodeDiagram();

        jSplitPane.setDividerLocation(1);
        jSplitPane.setDividerSize(6);

        shaderEditPanel1.setMinimumSize(new java.awt.Dimension(0, 0));
        jSplitPane.setLeftComponent(shaderEditPanel1);

        jScrollPane1.setMinimumSize(new java.awt.Dimension(0, 0));
        jScrollPane1.setName(""); // NOI18N

        diagram1.setBackground(new java.awt.Color(102, 102, 102));

        javax.swing.GroupLayout diagram1Layout = new javax.swing.GroupLayout(diagram1);
        diagram1.setLayout(diagram1Layout);
        diagram1Layout.setHorizontalGroup(
            diagram1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 1591, Short.MAX_VALUE)
        );
        diagram1Layout.setVerticalGroup(
            diagram1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 782, Short.MAX_VALUE)
        );

        jScrollPane1.setViewportView(diagram1);

        jSplitPane.setRightComponent(jScrollPane1);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jSplitPane, javax.swing.GroupLayout.DEFAULT_SIZE, 470, Short.MAX_VALUE)
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jSplitPane, javax.swing.GroupLayout.Alignment.TRAILING, javax.swing.GroupLayout.DEFAULT_SIZE, 333, Short.MAX_VALUE)
        );
    }// </editor-fold>//GEN-END:initComponents
    // Variables declaration - do not modify//GEN-BEGIN:variables
    private com.jme3.gde.materialdefinition.editor.ShaderNodeDiagram diagram1;
    private javax.swing.JScrollPane jScrollPane1;
    private javax.swing.JSplitPane jSplitPane;
    private com.jme3.gde.materialdefinition.editor.ShaderEditPanel shaderEditPanel1;
    // End of variables declaration//GEN-END:variables

    @Override
    public JComponent getVisualRepresentation() {
        return this;
    }

    @Override
    public JComponent getToolbarRepresentation() {
        return toolbar;
    }

    @Override
    public Action[] getActions() {
        return new Action[0];
    }

    @Override
    public Lookup getLookup() {
        return obj.getLookup();
    }

    @Override
    public void componentOpened() {
        boolean reopenPreviews = diagram1.reopenPreviews();
        obj.getEditableFile().setGraphRejectedHandler(this::reloadCurrentDocument);
        if (observedDocument == null) {
            try {
                observedDocument = obj.getLookup().lookup(EditorCookie.class).openDocument();
                observedDocument.addDocumentListener(documentListener);
            } catch (IOException ex) {
                Exceptions.printStackTrace(ex);
            }
        }
        if (previewMaterials == null) {
            previewMaterials = obj.getLookup().lookupResult(Material.class);
            previewMaterials.addLookupListener(previewListener);
        }
        if (!obj.getEditableFile().isLoaded()) {
            obj.getEditableFile().load(obj.getLookup());
            reload(obj.getEditableFile(), obj.getLookup());
        } else if (reopenPreviews) {
            // A reused multiview element needs fresh private renderers after close.
            reload(obj.getEditableFile(), obj.getLookup());
        }
    }

    @Override
    public void componentClosed() {
        if (sourceUndoRouting != null) {
            sourceUndoRouting.dispose();
            sourceUndoRouting = null;
        }
        shaderEditPanel1.disposeSourceHistory();
        metadataSave.schedule(0);
        obj.getEditableFile().setGraphRejectedHandler(null);
        if (navigatorSelection != null) {
            navigatorSelection.removeLookupListener(navigatorListener);
            navigatorSelection = null;
        }
        if (observedDocument != null) {
            observedDocument.removeDocumentListener(documentListener);
            observedDocument = null;
        }
        ++previewRevision;
        if (previewMaterials != null) {
            previewMaterials.removeLookupListener(previewListener);
            previewMaterials = null;
        }
        diagram1.cleanup();
    }

    @Override
    public void componentShowing() {
        if (!obj.getEditableFile().isLoaded()) {
            obj.getEditableFile().load(obj.getLookup());
            reload(obj.getEditableFile(), obj.getLookup());
        }
    }

    @Override
    public void componentHidden() {
    }

    @Override
    public void componentActivated() {
        if (!obj.getEditableFile().isLoaded()) {
            obj.getEditableFile().load(obj.getLookup());
            reload(obj.getEditableFile(), obj.getLookup());
        }
    }

    @Override
    public void componentDeactivated() {
    }

    private ShaderEditorUndoRedo sourceUndoRouting;

    private UndoRedo graphUndoRedo() {
        MultiViewEditorElement text = obj.getLookup().lookup(MultiViewEditorElement.class);
        return text == null ? UndoRedo.NONE : text.getUndoRedo();
    }

    @Override
    public UndoRedo getUndoRedo() {
        if (sourceUndoRouting == null) {
            sourceUndoRouting = new ShaderEditorUndoRedo(this, shaderEditPanel1, this::graphUndoRedo);
        }
        return sourceUndoRouting;
    }

    @Override
    public void setMultiViewCallback(MultiViewElementCallback callback) {
        this.callback = callback;
    }

    @Override
    public CloseOperationState canCloseElement() {
        return CloseOperationState.STATE_OK;
    }

    @Override
    public void makeMapping(Connection conn) {
        MatDefEditorUtil.makeMapping(conn, diagram1.getCurrentTechniqueName());
    }

    @Override
    public void notifyRemoveConnection(Connection conn) {
        InOut startNode = (InOut) conn.getStart().getNode();
        InOut endNode = (InOut) conn.getEnd().getNode();
        if (conn.getMapping() instanceof OutputMappingBlock) {
            startNode.removeOutputMapping((OutputMappingBlock) conn.getMapping());
        } else {
            endNode.removeInputMapping((InputMappingBlock) conn.getMapping());
        }
    }

    boolean staticSwitchEnabled(String parameter) {
        MatDefBlock material = obj.getEditableFile().getMatDefStructure();
        MatParamBlock value = material == null ? null : material.getMatParam(parameter);
        return value != null && Boolean.parseBoolean(value.getDefaultValue());
    }

    void addStaticSwitch(ShaderNodeBlock node, ShaderNodeDefinition type, Point position) throws IOException {
        MatDefBlock material = obj.getEditableFile().getMatDefStructure();
        String parameter = "SdkStaticSwitch0";
        int index = 0;
        while (material.getMatParam(parameter) != null) {
            parameter = "SdkStaticSwitch" + ++index;
        }
        final String toggle = parameter;
        String path = ShaderNodeMathAssets.prepareStaticSwitch(
                getAssetManager().getAssetFolder(), type, toggle);
        ShaderNodeDefinition definition = BuiltinShaderNodeAssets.loadForSelection(getAssetManager(), path).getFirst();
        node.setDefinition(definition.getName(), path);
        node.addBuiltinInputDefaults(definition);
        runConnectionEdit(() -> {
            material.addMatParam(new MatParamBlock("Boolean", toggle, null, "false"));
            getTechnique().addDefine(new com.jme3.gde.materialdefinition.fileStructure.leaves.DefineBlock(toggle, toggle));
            diagram1.addPreparedShaderNode(node, definition, position);
        });
    }

    void upgradeAlphaDiscard(ShaderNodeBlock node, String type) throws IOException {
        ProjectAssetManager assets = getAssetManager();
        String path = BuiltinShaderNodeAssets.prepare(assets, assets.getAssetFolder(),
                ShaderNodeMathAssets.alphaDiscardPath(type));
        ShaderNodeDefinition definition = BuiltinShaderNodeAssets.loadForSelection(assets, path).getFirst();
        runConnectionEdit(() -> {
            List<InputMappingBlock> mappings = node.getInputs();
            if (mappings != null) {
                for (InputMappingBlock mapping : mappings) {
                    if ("threshold".equals(mapping.getLeftVar())) {
                        mapping.setLeftVar("cutoff");
                    }
                }
            }
            node.setDefinition(definition.getName(), path);
            node.addBuiltinInputDefaults(definition);
        });
        reloadCurrentDocument();
    }

    void prepareBuiltinInputs(ShaderNodeBlock node, ShaderNodeDefinition definition) throws java.io.IOException {
        ShaderNodeConstants.Type constant = ShaderNodeConstants.type(definition, node.getDefinition().getPath());
        if (constant != null) {
            ShaderNodeConstants.setValue(node, constant, constant.initialValue());
        }
        if (GBufferOutputNode.isWriter(node)) {
            throw new IOException("Use the GBuffer technique's output menu to add its single writer.");
        }
        MatDefBlock material = obj.getEditableFile().getMatDefStructure();
        BuiltinShaderNodeAssets.addSkinningDefaults(material, getTechnique(), node, definition);
        node.addBuiltinInputDefaults(definition);
        BuiltinShaderNodeAssets.addSamplerDefaults(getAssetManager().getAssetFolder(), material, node, definition);
    }

    public void notifyAddNode(ShaderNodeBlock node, ShaderNodeDefinition def) {
        TechniqueBlock technique = getTechnique();
        if (def.getType() == Shader.ShaderType.Vertex) {
            technique.addVertexShaderNode(node);
        } else if (def.getType() == Shader.ShaderType.Fragment) {
            technique.addFragmentShaderNode(node);
        }
    }

    void setConstantValue(ShaderNodeBlock node, ShaderNodeConstants.Type type, String expression) {
        runConnectionEdit(() -> ShaderNodeConstants.setValue(node, type, expression));
    }

    public void notifyAddTechnique(TechniqueBlock tech) {
        MatDefEditorUtil.notifyAddTechnique(getAssetManager(), tech);
        obj.getEditableFile().getMatDefStructure().addTechnique(tech);     
        
    }

    /**
     * 第一步：打开以 PBRLighting 为最终输出的 Forward 节点图。
     * 第二步：在空白处右键选择 Create PBR GBuffer，生成单独的 GBuffer Technique。
     * 第三步：生成后自动布局，编辑表面输入并保存，运行时由延迟管线选择它。
     */
    public void createPbrGBuffer() {
        EditableMatDefFile file = obj.getEditableFile();
        try {
            TechniqueBlock gbuffer = PbrDeferredTechnique.create(getAssetManager(), getAssetManager().getAssetFolder(),
                    file.getMatDefStructure(), file.getCurrentTechnique());
            layoutRequestedFor = gbuffer.getName();
            switchTechnique(gbuffer);
        } catch (IOException | RuntimeException ex) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    ex.getMessage(), NotifyDescriptor.WARNING_MESSAGE));
        }
    }

    boolean hasGBufferOutput() {
        TechniqueBlock technique = getTechnique();
        return technique != null && technique.getShaderNodes().stream().anyMatch(GBufferOutputNode::isWriter);
    }

    /**
     * 第一步：打开 GBuffer Technique。第二步：右键选择 GBufferOutput 或 GBufferWorldNormal。
     * 第三步：原始输出接五组 vec4，世界法线输出单独连接 worldNormal 和 gbuffer1W。
     */
    void addGBufferOutput(Point location, boolean worldNormal) {
        EditableMatDefFile file = obj.getEditableFile();
        TechniqueBlock technique = file.getCurrentTechnique();
        if (technique == null || !PbrDeferredTechnique.isGBuffer(technique) || hasGBufferOutput()) {
            return;
        }
        try {
            file.runGraphEdit(() -> {
                try {
                    GBufferOutputNode.add(getAssetManager(), getAssetManager().getAssetFolder(),
                            file.getMatDefStructure(), technique, worldNormal);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure.getMessage(), failure);
                }
            });
            ShaderNodeBlock output = technique.getFragmentShaderNodes().stream()
                    .filter(GBufferOutputNode::isWriter).findFirst().orElseThrow();
            savePositionToMetaData(output.getName(), location.x, location.y);
            reload(file, obj.getLookup());
        } catch (RuntimeException ex) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    ex.getMessage(), NotifyDescriptor.WARNING_MESSAGE));
        }
    }

    public void autoLayout(){
        diagram1.autoLayout();
        metaData.setProperty(diagram1.getCurrentTechniqueName() + "/__layoutInitialized", "true");
        metadataSave.schedule(150);
    }
    
    public void notifyAddMapParam(String type, String name) {
        MatDefBlock matDef = obj.getLookup().lookup(MatDefBlock.class);
        MatParamBlock param = new MatParamBlock(type, name, null, null);
        matDef.addMatParam(param);
    }

    public void notifyAddWorldParam(String name) {
        WorldParamBlock param = new WorldParamBlock(name);
        getTechnique().addWorldParam(param);
    }

    @Override
    public void notifyRemoveNode(NodePanel node) {
        MatDefBlock matDef = obj.getLookup().lookup(MatDefBlock.class);
        if (node instanceof ShaderNodePanel && 
                ((ShaderNodePanel)node).getType() != null) {
            switch (((ShaderNodePanel)node).getType()) {
                case Fragment:
                case Vertex:
                    TechniqueBlock technique = getTechnique();
                    for (ShaderNodeBlock shaderNodeBlock : technique.getShaderNodes()) {
                        if (shaderNodeBlock.getName().equals(node.getName())) {
                            technique.removeShaderNode(shaderNodeBlock);
                        }
                    }   break;
                case MatParam:
                    // Removing a visual reference keeps the shared material parameter available.
                    break;
                case WorldParam:
                    getTechnique().removeWorldParam(new WorldParamBlock(node.getKey().replaceAll("WorldParam.", "")));
                    break;
                case Attribute:
                    getTechnique().cleanupMappings("Attr", node.getKey().replaceAll("Attr.", ""));
                    break;
                default:
                    break;
            }
        }
    }
    
    @Override
    public void notifyDefaultValueUpdated(String matParamName, String value) {
        MatDefBlock matDef = obj.getLookup().lookup(MatDefBlock.class);
        MatParamBlock param = matDef.getMatParam(matParamName);
        if (param != null) {
            // Older graphs can declare a parameter more than once. The loader uses the last declaration.
            try {
                obj.getEditableFile().runGraphEdit(() -> matDef.updateMatParam(param, value));
            } catch (IllegalArgumentException rejected) {
                return;
            }
            previewValues.remove(matParamName);
            diagram1.synchronizeParameterValue(matParamName, param.getDefaultValue());
            refresh();
        }
    }

    ShaderNodePanel createParameterPanel(String name, String referenceId) {
        MatDefBlock material = obj.getEditableFile().getMatDefStructure();
        MatParamBlock parameter = material == null ? null : material.getMatParam(name);
        if (parameter == null) {
            return null;
        }
        ShaderNodeVariable variable = new ShaderNodeVariable(MaterialUtils.getMatParamType(parameter), "MatParam", name);
        variable.setDefaultValue(previewValues.getOrDefault(name, parameter.getDefaultValue()));
        return new ShaderNodePanel(variable, NodeType.MatParam, getAssetManager(),
                "Color".equals(parameter.getType()), referenceId);
    }

    List<String> materialParameterNames() {
        MatDefBlock material = obj.getEditableFile().getMatDefStructure();
        return material == null ? List.of() : material.getMatParams().stream().map(MatParamBlock::getName).toList();
    }

    void removeMaterialParameter(String name) {
        MatDefBlock material = obj.getEditableFile().getMatDefStructure();
        MatParamBlock parameter = material == null ? null : material.getMatParam(name);
        if (parameter != null) {
            previewValues.remove(name);
            material.removeMatParam(parameter);
        }
    }

    private ConnectionEndpoint findConnectPoint(String namespace, String name, boolean input, Shader.ShaderType stage) {
        if ("Global".equals(namespace)) {
            return diagram1.findGlobalPort(stage, name, input);
        }
        String key = switch (namespace) {
            case "MatParam", "WorldParam", "Attr" -> namespace + "." + name;
            default -> diagram1.getCurrentTechniqueName() + "/" + namespace;
        };
        NodePanel panel = diagram1.getNodePanel(key);
        if (panel == null) {
            return null;
        }
        return input ? panel.getInputConnectPoint(name) : panel.getOutputConnectPoint(name);
    }

    private void makeConnection(MappingBlock mapping, Shader.ShaderType stage) {
        ConnectionEndpoint target = findConnectPoint(mapping.getLeftNameSpace(), mapping.getLeftVar(), true, stage);
        if (!(target instanceof ShaderNodeDot targetDot)) {
            return;
        }
        ConnectionEndpoint source = mapping instanceof InputMappingBlock input && input.getRightExpression() != null
                ? null : findConnectPoint(mapping.getRightNameSpace(), mapping.getRightVar(), false, stage);
        Connection connection = diagram1.connectStored((ShaderNodeDot) source, targetDot, mapping);
        if (connection != null) {
            mapping.addPropertyChangeListener(WeakListeners.propertyChange(connection, mapping));
            connection.makeKey(mapping, diagram1.getCurrentTechniqueName());
        }
    }

    boolean canConnectNodes(String source, String target) {
        return getTechnique().canConnectNodes(source, target);
    }

    private void ensureGlobal(List<ShaderNodeVariable> globals, String name) {
        for (ShaderNodeVariable global : globals) {
            if (name.equals(global.getName())) {
                return;
            }
        }
        globals.add(0, new ShaderNodeVariable("vec4", name));
    }

    private void initData(TechniqueBlock technique, ProjectAssetManager manager, List<ShaderNodeVariable> vertexGlobals, List<ShaderNodeVariable> fragmentGlobals, List<ShaderNodeVariable> attributes, MatDefBlock matDef, List<ShaderNodeVariable> uniforms) {
        for (ShaderNodeBlock sn : technique.getShaderNodes()) {
            ShaderNodeDefinition def = MaterialUtils.loadShaderNodeDefinition(sn, manager);
            List<InputMappingBlock> in = sn.getInputs();
            if (in != null) {
                for (InputMappingBlock map : in) {
                    if (map.getRightExpression() != null || map.isBuiltinSamplerFallback()) {
                        continue;
                    }
                    ShaderNodeVariable var = new ShaderNodeVariable("", map.getRightNameSpace(), map.getRightVar());
                    if (var.getNameSpace().equals("Global")) {
                        var.setType("vec4");
                        if (def.getType() == Shader.ShaderType.Vertex) {
                            if (!MaterialUtils.contains(vertexGlobals, var)) {
                                vertexGlobals.add(var);
                            }
                        } else {
                            if (!MaterialUtils.contains(fragmentGlobals, var)) {
                                fragmentGlobals.add(var);
                            }
                        }
                    } else if (var.getNameSpace().equals("Attr")) {
                        ShaderNodeVariable left = MaterialUtils.getVar(def.getInputs(), map.getLeftVar());
                        var.setType(MaterialUtils.guessType(map, left));
                        attributes.add(var);
                    }
                }
            }
            List<OutputMappingBlock> out = sn.getOutputs();
            if (out != null) {
                for (OutputMappingBlock map : out) {
                    ShaderNodeVariable var = new ShaderNodeVariable("", map.getLeftNameSpace(), map.getLeftVar());
                    if (var.getNameSpace().equals("Global")) {
                        var.setType("vec4");
                        if (def.getType() == Shader.ShaderType.Vertex) {
                            if (!MaterialUtils.contains(vertexGlobals, var)) {
                                vertexGlobals.add(var);
                            }
                        } else {
                            if (!MaterialUtils.contains(fragmentGlobals, var)) {
                                fragmentGlobals.add(var);
                            }
                        }
                    }
                }
            }

        }

        for (WorldParamBlock worldParamBlock : technique.getWorldParams()) {
            ShaderNodeVariable var = new ShaderNodeVariable("", "WorldParam", worldParamBlock.getName());
            var.setType(MaterialUtils.getWorldParamType(var.getName()));
            uniforms.add(var);
        }

        for (MatParamBlock matParamBlock : matDef.getMatParams()) {
            if (matParamBlock.getName().startsWith(InputMappingBlock.BUILTIN_SAMPLER_PREFIX)) {
                continue;
            }
            ShaderNodeVariable var = new ShaderNodeVariable("", "MatParam", matParamBlock.getName());
            var.setDefaultValue(previewValues.getOrDefault(matParamBlock.getName(), matParamBlock.getDefaultValue()));
            var.setType(MaterialUtils.getMatParamType(matParamBlock));
            uniforms.add(var);
        }

    }

    private TechniqueBlock getTechnique() {
        TechniqueBlock technique = obj.getEditableFile().getCurrentTechnique();
        return technique;
    }

    @Override
    public Point getPositionFromMetaData(String key, int defaultx, int defaulty) throws NumberFormatException {
        Point position = new Point();
        String pos = metaData.getProperty(diagram1.getCurrentTechniqueName() + "/" + key, defaultx + "," + defaulty);

        if (pos != null) {
            String[] coordinates = pos.split(",");
            if (coordinates.length == 2) {
                try {
                    position.x = Math.max(0, Integer.parseInt(coordinates[0].trim()));
                    position.y = Math.max(0, Integer.parseInt(coordinates[1].trim()));
                    return position;
                } catch (NumberFormatException ex) {
                    // A stale layout cannot prevent opening the material.
                }
            }
            position.setLocation(defaultx, defaulty);
        }
        return position;
    }

    @Override
    public void savePositionToMetaData(String key, int x, int y) throws NumberFormatException {
        metaData.setProperty(diagram1.getCurrentTechniqueName() + "/" + key, x + "," + y);
        if (!editingGraphLayout) {
            metadataSave.schedule(150);
        }
    }

    private static String constantNameSuffix(String name) {
        return "__constantNames/" + name;
    }

    String getConstantDisplayName(String technique, String name) {
        return metaData.getProperty(technique + "/" + constantNameSuffix(name), "");
    }

    void renameConstant(ShaderNodePanel node, String displayName) {
        String technique = diagram1.getCurrentTechniqueName();
        String suffix = constantNameSuffix(node.getName());
        runGraphLayoutEdit(suffix, "Rename Constant", () -> {
            storeGraphLayout(technique + "/" + suffix, displayName);
            node.setConstantDisplayName(displayName);
        });
    }

    void runInterpolatorEdit(Runnable mutation) {
        runGraphLayoutEdit("__interpolators", "Shader interpolators", mutation);
    }

    void runParameterEdit(Runnable mutation) {
        runGraphLayoutEdit("__parameterReferences", "Shader parameter references", mutation);
    }

    void saveParameterLayout(String encoded) {
        storeGraphLayout(diagram1.getCurrentTechniqueName() + "/__parameterReferences", encoded);
    }

    void runConnectionEdit(Runnable mutation) {
        runGraphLayoutEdit("__interpolators", "Shader connection", mutation);
    }

    private Map<String, String> graphLayoutSnapshot(String technique, String suffix) {
        Map<String, String> snapshot = new java.util.LinkedHashMap<>();
        for (String part : List.of(suffix, "__interpolators", "__parameterReferences")) {
            String key = technique + "/" + part;
            snapshot.put(key, metaData.getProperty(key, ""));
        }
        return snapshot;
    }

    private void runGraphLayoutEdit(String suffix, String label, Runnable mutation) {
        if (editingGraphLayout) {
            mutation.run();
            return;
        }
        String technique = diagram1.getCurrentTechniqueName();
        Map<String, String> before = graphLayoutSnapshot(technique, suffix);
        try {
            StyledDocument document = obj.getLookup().lookup(EditorCookie.class).openDocument();
            editingGraphLayout = true;
            NbDocument.runAtomicAsUser(document, () -> {
                obj.getEditableFile().runGraphEdit(mutation);
                Map<String, String> after = graphLayoutSnapshot(technique, suffix);
                if (!before.equals(after)) {
                    AbstractUndoableEdit layout = new AbstractUndoableEdit() {
                        @Override
                        public String getPresentationName() {
                            return label;
                        }

                        @Override
                        public void undo() {
                            super.undo();
                            restore(before);
                        }

                        @Override
                        public void redo() {
                            super.redo();
                            restore(after);
                        }

                        private void restore(Map<String, String> values) {
                            values.forEach(MatDefEditorlElement.this::storeGraphLayout);
                            SwingUtilities.invokeLater(() -> {
                                if (technique.equals(diagram1.getCurrentTechniqueName())) {
                                    reloadCurrentDocument();
                                }
                            });
                        }
                    };
                    if (document instanceof CustomUndoDocument custom) {
                        custom.addUndoableEdit(layout);
                    } else if (graphUndoRedo() instanceof UndoRedo.Manager manager) {
                        manager.addEdit(layout);
                    }
                }
            });
        } catch (IOException | javax.swing.text.BadLocationException | RuntimeException ex) {
            before.forEach(this::storeGraphLayout);
            reloadCurrentDocument();
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    ex.getMessage(), NotifyDescriptor.WARNING_MESSAGE));
        } finally {
            editingGraphLayout = false;
            metadataSave.schedule(150);
        }
    }

    void saveInterpolatorLayout(String encoded, boolean undoable) {
        String technique = diagram1.getCurrentTechniqueName();
        String key = technique + "/__interpolators";
        String previous = metaData.getProperty(key, "");
        if (previous.equals(encoded)) {
            return;
        }
        storeGraphLayout(key, encoded);
        if (undoable && !editingGraphLayout && graphUndoRedo() instanceof UndoRedo.Manager manager) {
            manager.addEdit(new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Shader graph interpolator";
                }

                @Override
                public void undo() {
                    super.undo();
                    restore(previous);
                }

                @Override
                public void redo() {
                    super.redo();
                    restore(encoded);
                }

                private void restore(String layout) {
                    storeGraphLayout(key, layout);
                    if (technique.equals(diagram1.getCurrentTechniqueName())) {
                        reloadCurrentDocument();
                    }
                }
            });
        }
    }

    void saveCommentsToMetaData(String encodedComments, Map<String, Point> before, Map<String, Point> after) {
        String technique = diagram1.getCurrentTechniqueName();
        String key = technique + "/__comments";
        String previous = metaData.getProperty(key, "");
        String normalized = ShaderCommentPanel.encodeComments(ShaderCommentPanel.decodeComments(previous));
        if (normalized.equals(encodedComments) && before.isEmpty()) {
            return;
        }
        storeGraphLayout(key, encodedComments);
        if (graphUndoRedo() instanceof UndoRedo.Manager manager) {
            manager.addEdit(new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return before.isEmpty() ? "Shader graph comment" : "Move shader graph items";
                }

                @Override
                public void undo() {
                    super.undo();
                    restore(previous, before);
                }

                @Override
                public void redo() {
                    super.redo();
                    restore(encodedComments, after);
                }

                private void restore(String layout, Map<String, Point> positions) {
                    boolean current = technique.equals(diagram1.getCurrentTechniqueName());
                    positions.forEach((node, position) -> {
                        metaData.setProperty(technique + "/" + node, position.x + "," + position.y);
                        if (current) {
                            diagram1.restoreLayoutPosition(node, position);
                        }
                    });
                    storeGraphLayout(key, layout);
                    if (current) {
                        diagram1.loadComments(layout);
                        diagram1.persistInterpolatorLayout(false);
                        diagram1.fixSize();
                    }
                }
            });
        }
    }

    private void storeGraphLayout(String key, String layout) {
        metaData.setProperty(key, layout);
        if (!editingGraphLayout) {
            metadataSave.schedule(150);
        }
    }

    public void reload() {
        try {
            obj.getLookup().lookup(EditorCookie.class).saveDocument();
            obj.getEditableFile().load(obj.getLookup());
            reload(obj.getEditableFile(), obj.getLookup());
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    private void documentChanged() {
        EditableMatDefFile file = obj.getEditableFile();
        if (file.isApplyingGraphEdit() || documentReloadQueued) {
            return;
        }
        documentReloadQueued = true;
        SwingUtilities.invokeLater(() -> {
            documentReloadQueued = false;
            if (observedDocument == null) {
                return;
            }
            file.setLoaded(false);
            if (isShowing()) {
                reloadCurrentDocument();
            }
        });
    }

    private void reloadCurrentDocument() {
        EditableMatDefFile file = obj.getEditableFile();
        file.load(obj.getLookup());
        reload(file, obj.getLookup());
    }

    private void reload(final EditableMatDefFile file, final Lookup lkp) throws NumberFormatException {
        if (file.isLoaded()) {
            MatDefBlock structure = file.getMatDefStructure();
            toolbar.loadTechniques(structure == null ? List.of() : structure.getTechniques(),
                    file.getCurrentTechnique());
            initDiagram(lkp);
            MatDefNavigatorPanel nav = obj.getLookup().lookup(MatDefNavigatorPanel.class);
            if (nav != null) {
                nav.updateData(obj);
            }
        } else {
            diagram1.clear();
            ExceptionPanel ep = new ExceptionPanel("Please see the error log and fix it in the text editor", false);
            DialogDescriptor d = new DialogDescriptor(ep, "Cannot load material definition", true, new Object[] { DialogDescriptor.OK_OPTION }, DialogDescriptor.DEFAULT_OPTION, DialogDescriptor.DEFAULT_ALIGN, null, null);
            DialogDisplayer.getDefault().notifyLater(d);
            
        }
    }
}
