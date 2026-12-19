/*
 *  Copyright (c) 2009-2024 jMonkeyEngine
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
package com.jme3.gde.core.sceneexplorer;

import com.jme3.gde.core.assets.RefreshJmeSpatial;
import com.jme3.gde.core.icons.IconList;
import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeSpatial;
import com.jme3.gde.core.sceneviewer.SceneViewerTopComponent;
import com.jme3.gde.core.util.TerrainUtils;
import com.jme3.light.Light;
import com.jme3.renderer.Camera;
import com.jme3.scene.Spatial;
import java.beans.PropertyVetoException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.SwingUtilities;
import org.netbeans.api.settings.ConvertAsProperties;
import org.openide.actions.CopyAction;
import org.openide.actions.CutAction;
import org.openide.actions.DeleteAction;
import org.openide.actions.PasteAction;
import org.openide.awt.UndoRedo;
import org.openide.explorer.ExplorerManager;
import org.openide.explorer.ExplorerUtils;
import org.openide.explorer.view.BeanTreeView;
import org.openide.nodes.Node;
import org.openide.util.Exceptions;
import org.openide.util.HelpCtx;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;
import org.openide.util.actions.SystemAction;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/**
 * Top component which displays something.
 */
@ConvertAsProperties(dtd = "-//com.jme3.gde.core.sceneexplorer//SceneExplorer//EN",
autostore = false)
@SuppressWarnings({"unchecked", "rawtypes"})
public final class SceneExplorerTopComponent extends TopComponent implements ExplorerManager.Provider, SceneListener/*, LookupListener */ {

    private static final Logger logger = Logger.getLogger(SceneExplorerTopComponent.class.getName());
    private static SceneExplorerTopComponent instance;
    private static final String PREFERRED_ID = "SceneExplorerTopComponent";

    private AbstractSceneExplorerNode[] selectedSpatials;
    private AbstractSceneExplorerNode[] lastSelected;
    private final Map<String, MaterialChangeProvider> materialChangeProviders = new HashMap<>();
    private final Map<String, List<MaterialChangeListener>> materialChangeListeners = new HashMap<>();
    
    private final transient ExplorerManager explorerManager = new ExplorerManager();

    public SceneExplorerTopComponent() {
        initComponents();
        initActions();
        ((BeanTreeView) explorerScrollPane).setSelectionMode(
                javax.swing.tree.TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        explorerManager.addVetoableChangeListener(event -> {
            if (ExplorerManager.PROP_SELECTED_NODES.equals(event.getPropertyName())
                    && event.getNewValue() instanceof Node[] nodes && nodes.length > 1) {
                var sources = com.jme3.gde.core.scene.instances.InstanceSceneAction.treeSelection(nodes);
                if (!com.jme3.gde.core.scene.instances.InstanceItems.compatible(sources)) {
                    throw new java.beans.PropertyVetoException(
                            com.jme3.gde.core.assets.WorldEditorMessages.text("instanceMixed"), event);
                }
            }
        });
        setName(NbBundle.getMessage(SceneExplorerTopComponent.class, "CTL_SceneExplorerTopComponent"));
        setToolTipText(NbBundle.getMessage(SceneExplorerTopComponent.class, "HINT_SceneExplorerTopComponent"));
        setIcon(IconList.jmeLogo.getImage());
        associateLookup(ExplorerUtils.createLookup(explorerManager, getActionMap()));
    }

    /** Double-click frames the clicked scene object's bounds without changing it. */
    private void focusSceneNode(org.openide.nodes.Node node) {
        com.jme3.scene.Spatial target = node.getLookup().lookup(com.jme3.scene.Spatial.class);
        while (target == null && node.getParentNode() != null) {
            node = node.getParentNode();
            target = node.getLookup().lookup(com.jme3.scene.Spatial.class);
        }
        if (target == null) {
            return;
        }
        final com.jme3.scene.Spatial selected = target;
        var app = com.jme3.gde.core.scene.SceneApplication.getApplication();
        app.enqueue(() -> {
            var request = app.getCurrentSceneRequest();
            if (request == null) {
                return null;
            }
            com.jme3.scene.Spatial scene = request.getRootNode();
            if (selected != scene && (!(scene instanceof com.jme3.scene.Node)
                    || !selected.hasAncestor((com.jme3.scene.Node) scene))) {
                return null;
            }
            com.jme3.scene.Spatial top = scene;
            while (top.getParent() != null) {
                top = top.getParent();
            }
            top.updateGeometricState();
            var bound = selected.getWorldBound();
            com.jme3.math.Vector3f center = bound == null ? selected.getWorldTranslation().clone() : bound.getCenter().clone();
            float radius = 1;
            if (bound instanceof com.jme3.bounding.BoundingBox box) {
                radius = box.getExtent(null).length();
            } else if (bound instanceof com.jme3.bounding.BoundingSphere sphere) {
                radius = sphere.getRadius();
            }
            if (!Float.isFinite(radius)) {
                return null;
            }
            radius = Math.max(radius, .1f);
            var camera = app.getCamera();
            float tangent = Math.min(Math.abs(camera.getFrustumTop()), Math.abs(camera.getFrustumRight()))
                    / Math.max(.0001f, camera.getFrustumNear());
            float distance = radius * 1.15f / (float) Math.sin(Math.atan(Math.max(.01f, tangent)));
            distance = Math.max(distance, radius + camera.getFrustumNear() * 2);
            camera.setLocation(center.subtract(camera.getDirection().mult(distance)));
            if (camera.isParallelProjection()) {
                float halfHeight = radius * 1.15f;
                float aspect = (float) camera.getWidth() / Math.max(1, camera.getHeight());
                halfHeight /= Math.min(1f, aspect);
                camera.setFrustum(camera.getFrustumNear(), camera.getFrustumFar(),
                        -halfHeight * aspect, halfHeight * aspect, halfHeight, -halfHeight);
            }
            if (app.getActiveCameraController() != null) {
                app.getActiveCameraController().doSetCamFocus(center, false);
            }
            return null;
        });
    }

    private void initActions() {
        CutAction cut = SystemAction.get(CutAction.class);
        getActionMap().put(cut.getActionMapKey(), ExplorerUtils.actionCut(explorerManager));
        CopyAction copy = SystemAction.get(CopyAction.class);
        getActionMap().put(copy.getActionMapKey(), ExplorerUtils.actionCopy(explorerManager));
        PasteAction paste = SystemAction.get(PasteAction.class);
        getActionMap().put(paste.getActionMapKey(), ExplorerUtils.actionPaste(explorerManager));
        DeleteAction delete = SystemAction.get(DeleteAction.class);
        getActionMap().put(delete.getActionMapKey(), ExplorerUtils.actionDelete(explorerManager, true));
    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        explorerScrollPane = new BeanTreeView() {
            {
                tree.addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override
                    public void mouseClicked(java.awt.event.MouseEvent event) {
                        if (event.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(event)) {
                            javax.swing.tree.TreePath path = tree.getPathForLocation(event.getX(), event.getY());
                            if (path != null) {
                                focusSceneNode(org.openide.explorer.view.Visualizer.findNode(path.getLastPathComponent()));
                            }
                        }
                    }
                });
            }
        };
        jToolBar1 = new javax.swing.JToolBar();
        jButton1 = new javax.swing.JButton();

        jToolBar1.setFloatable(false);
        jToolBar1.setRollover(true);

        org.openide.awt.Mnemonics.setLocalizedText(jButton1, org.openide.util.NbBundle.getMessage(SceneExplorerTopComponent.class, "SceneExplorerTopComponent.jButton1.text")); // NOI18N
        jButton1.setFocusable(false);
        jButton1.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        jButton1.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        jButton1.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                jButton1ActionPerformed(evt);
            }
        });
        jToolBar1.add(jButton1);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jToolBar1, javax.swing.GroupLayout.DEFAULT_SIZE, 400, Short.MAX_VALUE)
            .addComponent(explorerScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, 400, Short.MAX_VALUE)
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addComponent(jToolBar1, javax.swing.GroupLayout.PREFERRED_SIZE, 25, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(explorerScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, 267, Short.MAX_VALUE))
        );
    }// </editor-fold>//GEN-END:initComponents

    private void jButton1ActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_jButton1ActionPerformed
        if (selectedSpatials == null) {
            return;
        }
        for (AbstractSceneExplorerNode node: selectedSpatials) {
            node.refresh(false);
        }
    }//GEN-LAST:event_jButton1ActionPerformed
    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JScrollPane explorerScrollPane;
    private javax.swing.JButton jButton1;
    private javax.swing.JToolBar jToolBar1;
    // End of variables declaration//GEN-END:variables

    /**
     * Gets default instance. Do not use directly: reserved for *.settings files
     * only, i.e. deserialization routines; otherwise you could get a
     * non-deserialized instance. To obtain the singleton instance, use
     * {@link #findInstance}.
     * @return 
     */
    public static synchronized SceneExplorerTopComponent getDefault() {
        if (instance == null) {
            instance = new SceneExplorerTopComponent();
        }
        return instance;
    }

    /**
     * Obtain the SceneExplorerTopComponent instance. Never call
     * {@link #getDefault} directly!
     * @return 
     */
    public static synchronized SceneExplorerTopComponent findInstance() {
        TopComponent window = WindowManager.getDefault().findTopComponent(PREFERRED_ID);
        if (window == null) {
            logger.warning(
                    "Cannot find " + PREFERRED_ID + " component. It will not be located properly in the window system.");
            return getDefault();
        }
        if (window instanceof SceneExplorerTopComponent sceneExplorerTopComponent) {
            return sceneExplorerTopComponent;
        }
        logger.warning(
                "There seem to be multiple components with the '" + PREFERRED_ID
                + "' ID. That is a potential source of errors and unexpected behavior.");
        return getDefault();
    }

    @Override
    public int getPersistenceType() {
        return TopComponent.PERSISTENCE_ALWAYS;
    }

    @Override
    public HelpCtx getHelpCtx() {
        HelpCtx ctx = new HelpCtx("sdk.scene_explorer");
        //this call is for single components:
        //HelpCtx.setHelpIDString(this, "com.jme3.gde.core.sceneviewer");
        return ctx;
    }

    @Override
    public void componentOpened() {
        SceneApplication.getApplication().addSceneListener(this);
        // TODO add custom code on component opening
    }

    @Override
    public void componentClosed() {
        SceneApplication.getApplication().removeSceneListener(this);
        // TODO add custom code on component closing
    }
    
    void writeProperties(java.util.Properties p) {
        // Required. Do not remove.
        p.setProperty("version", "1.0");
    }
    
    Object readProperties(java.util.Properties p) {
        // Required. Do not remove.
        if (instance == null) {
            instance = this;
        }
        return instance;
    }

    @Override
    protected String preferredID() {
        return PREFERRED_ID;
    }

    @Override
    public UndoRedo getUndoRedo() {
        return Lookup.getDefault().lookup(UndoRedo.class);
    }

    @Override
    public ExplorerManager getExplorerManager() {
        return explorerManager;
    }

    /**
     * Selects and reveals the displayed scene's canonical nodes without moving
     * keyboard focus away from the 3D viewer. Calls from workers are queued on EDT.
     * 第一步：3DViewer 拾取物体；第二步：同步选择并展开 SceneExplorer 中的父级路径。
     * Duplicate explorer wrappers are resolved by spatial identity, never by name.
     */
    public void setSelectedNode(AbstractSceneExplorerNode[] nodes) {
        if (!SwingUtilities.isEventDispatchThread()) {
            AbstractSceneExplorerNode[] copy = nodes == null ? null : nodes.clone();
            SwingUtilities.invokeLater(() -> setSelectedNode(copy));
            return;
        }
        Node displayedRoot = explorerManager.getRootContext();
        List<AbstractSceneExplorerNode> resolved = new ArrayList<>();
        if (nodes != null) {
            for (AbstractSceneExplorerNode candidate : nodes) {
                Node ancestor = candidate;
                while (ancestor.getParentNode() != null) {
                    ancestor = ancestor.getParentNode();
                }
                AbstractSceneExplorerNode canonical = candidate;
                if (ancestor != displayedRoot) {
                    Spatial spatial = candidate instanceof JmeSpatial
                            ? candidate.getLookup().lookup(Spatial.class) : null;
                    canonical = displayedRoot instanceof JmeSpatial scene && spatial != null
                            ? scene.getChild(spatial) : null;
                }
                if (canonical != null && !resolved.contains(canonical)) {
                    resolved.add(canonical);
                }
            }
            if (nodes.length > 0 && resolved.isEmpty()) {
                return;
            }
        }
        AbstractSceneExplorerNode[] selection = resolved.toArray(AbstractSceneExplorerNode[]::new);
        try {
            explorerManager.setSelectedNodes(selection);
            selectedSpatials = selection;
            if (nodes != null) {
                lastSelected = selection;
            }
            SwingUtilities.invokeLater(() -> {
                if (selectedSpatials != selection || explorerManager.getRootContext() != displayedRoot
                        || selection.length == 0) {
                    return;
                }
                List<Object> path = new ArrayList<>();
                Node current = selection[0];
                while (current != null) {
                    path.add(0, org.openide.explorer.view.Visualizer.findVisualizer(current));
                    current = current.getParentNode();
                }
                if (explorerScrollPane.getViewport().getView() instanceof javax.swing.JTree tree) {
                    tree.scrollPathToVisible(new javax.swing.tree.TreePath(path.toArray()));
                }
            });
        } catch (PropertyVetoException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    /**
     * Selects a newly added spatial or light after its parent has been refreshed on the EDT.
     * 第一步：在渲染线程添加物体。第二步：在 EDT 刷新父节点，再用原对象实例选中它。
     * Selection is skipped when the parent no longer belongs to the displayed scene.
     */
    public void selectAddedObject(JmeSpatial parent, Object added) {
        Node root = parent;
        while (root.getParentNode() != null) {
            root = root.getParentNode();
        }
        if (root != explorerManager.getRootContext()) {
            return;
        }
        Class<?> type = added instanceof Light ? Light.class : Spatial.class;
        for (Node child : parent.getChildren().getNodes(true)) {
            if (child instanceof AbstractSceneExplorerNode sceneNode
                    && child.getLookup().lookup(type) == added) {
                AbstractSceneExplorerNode[] selection = {sceneNode};
                setSelectedNode(selection);
                if (TopComponent.getRegistry().getActivated() instanceof SceneViewerTopComponent viewer) {
                    viewer.setActivatedNodes(selection);
                }
                return;
            }
        }
    }

    @Override
    public void sceneOpened(SceneRequest request) {
        final JmeNode node = request.getJmeNode();
        for (MaterialChangeProvider provider : materialChangeProviders.values()) {
            provider.clearMaterialChangeListeners();
        }
        if (node != null) {
            explorerManager.setRootContext(node);
            explorerManager.getRootContext().setDisplayName(node.getName());
            setActivatedNodes(new Node[]{node});
            requestVisible();
            try {
                explorerManager.setSelectedNodes(new Node[]{node});
            } catch (PropertyVetoException ex) {
                Exceptions.printStackTrace(ex);
            }
            setTerrainLodCamera(node);
        }
    }

    @Override
    public void sceneClosed(SceneRequest request) {
        explorerManager.setRootContext(Node.EMPTY);
    }

    @Override
    public void previewCreated(PreviewRequest request) {
    }
    
    /**
     * @return the selectedSpatial
     */
    public AbstractSceneExplorerNode[] getLastSelected() {
        return lastSelected;
    }

    public void addMaterialChangeProvider(MaterialChangeProvider provider) {
        logger.log(Level.FINE, "New materail provider registered for: {0}", provider.getKey());
        materialChangeProviders.put(provider.getKey(), provider);
        List<MaterialChangeListener> listeners = materialChangeListeners.get(provider.getKey());
        if (listeners == null) {
            return;
        }
        provider.addAllMaterialChangeListener(listeners);
    }

    public void removeMaterialChangeProvider(MaterialChangeProvider provider) {
        logger.log(Level.FINE, "Removing material provider for :  {0}", provider.getKey());
        materialChangeProviders.remove(provider.getKey());
    }

    public void addMaterialChangeListener(MaterialChangeListener listener) {

        if (listener.getKey() != null) {
            logger.log(Level.FINE, "New material listener for : {0}", listener.getKey());
            List<MaterialChangeListener> listeners = materialChangeListeners.get(listener.getKey());
            if (listeners == null) {
                listeners = new ArrayList<>();
                materialChangeListeners.put(listener.getKey(), listeners);
            }
            listeners.add(listener);

            MaterialChangeProvider provider = materialChangeProviders.get(listener.getKey());
            if (provider != null) {
                provider.addMaterialChangeListener(listener);
            }
        }
    }

    public void removeMaterialChangeListener(MaterialChangeListener listener) {
        logger.log(Level.FINE, "Removing material listener for: {0}", listener.getKey());
        List<MaterialChangeListener> listeners = materialChangeListeners.get(listener.getKey());
        if (listeners == null) {
            return;
        }
        listeners.remove(listener);

        MaterialChangeProvider provider = materialChangeProviders.get(listener.getKey());
        if (provider != null) {
            provider.removeMaterialChangeListener(listener);
        }
    }

    public void swapMaterialChangeListener(MaterialChangeListener listener, String oldKey, String newKey) {
        logger.log(Level.FINE, "Swaping material listeners : {0} -> {1}", new Object[]{oldKey, newKey});
        if (oldKey != null) {
            List<MaterialChangeListener> listeners = materialChangeListeners.get(oldKey);
            if (listeners != null) {
                listeners.remove(listener);
            }

            MaterialChangeProvider provider = materialChangeProviders.get(oldKey);
            if (provider != null) {
                provider.removeMaterialChangeListener(listener);
            }
        }

        if (newKey != null) {
            //  assert newKey.equals(listener.getKey());
            List<MaterialChangeListener> listeners = materialChangeListeners.get(newKey);
            if (listeners == null) {
                listeners = new ArrayList<>();
                materialChangeListeners.put(newKey, listeners);
            }
            listeners.add(listener);

            MaterialChangeProvider provider = materialChangeProviders.get(newKey);
            if (provider != null) {
                provider.addMaterialChangeListener(listener);
            }
        }
    }

    /**
     * Terrain has a LOD control that requires the camera to function.
     * @param jmeRootNode
     */
    protected void setTerrainLodCamera(JmeNode jmeRootNode) {
        Camera camera = SceneApplication.getApplication().getCamera();
        com.jme3.scene.Node root = jmeRootNode.getLookup().lookup(com.jme3.scene.Node.class);
        TerrainUtils.enableLodControl(camera, root);
    }
}
