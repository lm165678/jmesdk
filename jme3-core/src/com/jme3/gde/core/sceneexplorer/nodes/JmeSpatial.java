/*
 *  Copyright (c) 2009-2010 jMonkeyEngine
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
package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.bounding.BoundingVolume;
import com.jme3.gde.core.properties.UserDataProperty;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.sceneexplorer.nodes.actions.AddUserDataAction;
import com.jme3.gde.core.sceneexplorer.nodes.actions.ControlsPopup;
import com.jme3.gde.core.sceneexplorer.nodes.actions.NewControlPopup;
import com.jme3.gde.core.sceneexplorer.nodes.actions.NewLightPopup;
import com.jme3.gde.core.sceneexplorer.nodes.actions.ToolPopup;
import com.jme3.light.LightList;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.renderer.queue.RenderQueue.ShadowMode;
import com.jme3.scene.Spatial;
import com.jme3.scene.Spatial.CullHint;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.IOException;
import java.util.Collection;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import javax.swing.Action;
import org.openide.actions.CopyAction;
import org.openide.actions.CutAction;
import org.openide.actions.DeleteAction;
import org.openide.actions.PasteAction;
import org.openide.actions.RenameAction;
import org.openide.awt.Actions;
import org.openide.loaders.DataObject;
import org.openide.nodes.Node;
import org.openide.nodes.Sheet;
import org.openide.util.Exceptions;
import org.openide.util.actions.SystemAction;

/**
 *
 * @author normenhansen
 */
@org.openide.util.lookup.ServiceProvider(service = SceneExplorerNode.class)
public class JmeSpatial extends AbstractSceneExplorerNode {

    protected Spatial spatial;
    /* DataFlavor is a kind of metadata/mime-type
     * (https://docs.oracle.com/javase/7/docs/api/java/awt/datatransfer/DataFlavor.html)
     */
    protected final DataFlavor SPATIAL_FLAVOR = new DataFlavor(ClipboardSpatial.class, "Spatial");

    public JmeSpatial() {
        super();
    }
    
    public JmeSpatial(Spatial spatial) {
        super();
        this.spatial = spatial;
        getLookupContents().add(spatial);
        getLookupContents().add(this);
        super.setName(spatial.getName());
    }

    public JmeSpatial(Spatial spatial, JmeSpatialChildren factory) {
        super(factory);
        this.spatial = spatial;
        getLookupContents().add(spatial);
        getLookupContents().add(this);
        super.setName(spatial.getName());
    }

    public JmeSpatial getChild(Spatial spat) {
        if (spat == null) {
            return null;
        }
        if (getLookup().lookup(spat.getClass()) == spat) {
            return this;
        }

        // Picking must resolve collapsed/asynchronously populated explorer nodes too.
        Node[] children = getChildren().getNodes(true);
        for (Node node: children) {
            if (node instanceof JmeSpatial) {
                JmeSpatial jmeSpatial = (JmeSpatial) node;
                JmeSpatial found = jmeSpatial.getChild(spat);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

//    protected SystemAction[] createActions() {
//        return new SystemAction[]{
//                    SystemAction.get(RenameAction.class),
//                    SystemAction.get(CopyAction.class),
//                    SystemAction.get(CutAction.class),
//                    SystemAction.get(PasteAction.class),
//                    SystemAction.get(DeleteAction.class)
//                };
//    }
    @Override
    public Action[] getActions(boolean context) {
//        return super.getActions(context);
        if (((JmeSpatialChildren) jmeChildren).readOnly) {
            return new Action[]{
                        SystemAction.get(CopyAction.class),
                        new ControlsPopup(this)
                };
        } else {
            return new Action[]{
                        com.jme3.gde.core.assets.AnimationEditorSupport.nodeAction(spatial),
                        com.jme3.gde.core.scene.TerrainEditorOpener.nodeAction(spatial),
                        new NewControlPopup(this),
                        new NewLightPopup(this),
                        new ControlsPopup(this),
                        Actions.alwaysEnabled(new AddUserDataAction(this), "Add User Data", "", false),
                        ToolPopup.SPATIAL,
                        com.jme3.gde.core.scene.vegetation.VegetationEditorTopComponent.nodeAction(),
                        SystemAction.get(RenameAction.class),
                        SystemAction.get(CopyAction.class),
                        SystemAction.get(CutAction.class),
                        SystemAction.get(PasteAction.class),
                        SystemAction.get(DeleteAction.class)
                    };
        }
    }

    @Override
    public boolean canCopy() {
        // @TODO: Is readOnly really relevant here?
        return !((JmeSpatialChildren) jmeChildren).readOnly
                && !com.jme3.gde.core.assets.WorldEditorSupport.isManagedContainer(spatial);
    }

    @Override
    public boolean canCut() {
        return canDestroy();
    }

    @Override
    public boolean canDestroy() {
        return !((JmeSpatialChildren) jmeChildren).readOnly && getParentNode() instanceof JmeNode
                && !com.jme3.gde.core.assets.WorldEditorSupport.isManagedContainer(spatial);
    }

    @Override
    public boolean canRename() {
        return !((JmeSpatialChildren) jmeChildren).readOnly;
    }

    /**
     * Warning this methods also changes the name of the spatial in the scene
     * it will mark the file as changed and will activate save button.     
     * @param s 
     */
    @Override    
    public void setName(final String s) {
        super.setName(s);
        try {            
            fireSave(true);
            SceneApplication.getApplication().enqueue(new Callable<Void>() {

                @Override
                public Void call() throws Exception {
                    spatial.setName(s);
                    return null;
                }
            }).get();
        } catch (InterruptedException ex) {
            Exceptions.printStackTrace(ex);
        } catch (ExecutionException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    /**
     * Queues initial deletion without waiting for the renderer on EDT.
     * 第一步：删除可写场景节点。第二步：撤销恢复同一对象和原父节点顺序。
     * Sky controls remove their paired environment light on detach and restore
     * it on undo. Closing or switching scenes rejects a still-queued deletion.
     */
    @Override
    public void destroy() throws IOException {
        if (!canDestroy()) {
            throw new IOException("The scene root cannot be deleted.");
        }
        final JmeNode parentExplorer = (JmeNode) getParentNode();
        final SceneApplication application = SceneApplication.getApplication();
        final com.jme3.gde.core.scene.SceneRequest request = application.getCurrentSceneRequest();
        application.enqueue(() -> {
            if (application.getCurrentSceneRequest() != request) {
                return null;
            }
            com.jme3.scene.Node parent = spatial.getParent();
            if (parent == null) {
                return null;
            }
            if (parent instanceof com.jme3.scene.instancing.InstancedNode owner
                    && com.jme3.gde.core.scene.instances.InstanceItems.editable(owner)) {
                com.jme3.gde.core.scene.instances.InstanceSceneAction.edit(request, owner,
                        changed -> com.jme3.gde.core.scene.instances.InstanceItems.remove(
                                owner, java.util.List.of(spatial), changed));
                return null;
            }
            int index = parent.getChildIndex(spatial);
            spatial.removeFromParent();
            org.openide.util.Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class)
                    .addEdit(this, new com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit() {
                @Override
                public void sceneUndo() {
                    parent.attachChildAt(spatial, Math.min(index, parent.getQuantity()));
                }
                @Override
                public void sceneRedo() {
                    spatial.removeFromParent();
                }
                @Override
                public void awtUndo() {
                    parentExplorer.refresh(false);
                    fireSave(true);
                }
                @Override
                public void awtRedo() {
                    awtUndo();
                }
            });
            java.awt.EventQueue.invokeLater(() -> {
                fireSave(true);
                parentExplorer.refresh(false);
            });
            return null;
        });
    }

    @Override
    public Transferable clipboardCopy() throws IOException {
        return captureClipboard(false);
    }

    @Override
    public Transferable clipboardCut() throws IOException {
        if (!canDestroy()) {
            throw new IOException("The scene root cannot be cut.");
        }
        return captureClipboard(true);
    }

    /** Capture once on the render thread; getTransferData must be side-effect free. */
    private Transferable captureClipboard(boolean cut) throws IOException {
        if (!canCopy()) {
            throw new IOException(com.jme3.gde.core.assets.WorldEditorMessages.text("internalData"));
        }
        final ClipboardSpatial captured;
        try {
            captured = SceneApplication.getApplication().enqueue(() ->
                    cut ? ClipboardSpatial.cut(spatial) : new ClipboardSpatial(spatial)).get();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException(error);
        } catch (ExecutionException error) {
            throw new IOException(error.getCause());
        }
        return new Transferable() {
            public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{SPATIAL_FLAVOR};
            }
            public boolean isDataFlavorSupported(DataFlavor flavor) {
                return SPATIAL_FLAVOR.equals(flavor);
            }
            public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                if (!isDataFlavorSupported(flavor)) {
                    throw new UnsupportedFlavorException(flavor);
                }
                return captured;
            }
        };
    }

    @Override
    protected Sheet createSheet() {
        Sheet sheet = super.createSheet();        

        //@TODO: multithreading.. but we only read
        Collection<String> dataKeys = spatial.getUserDataKeys();
        if (!dataKeys.isEmpty()) {
            Sheet.Set set = Sheet.createPropertiesSet();
            set.setDisplayName("User Data");
            set.setName(Spatial.class.getName() + "_UserData");
            for (String string : dataKeys) {
                UserDataProperty prop = new UserDataProperty(this, string);
                prop.addPropertyChangeListener(this);
                set.put(prop);
            }
            sheet.put(set);
        }
        
        Sheet.Set set = Sheet.createPropertiesSet();
        set.setDisplayName("Spatial");
        set.setName(Spatial.class.getName());
        Spatial obj = spatial;//getLookup().lookup(Spatial.class);
        if (obj == null) {
            return sheet;
        }
//        set.put(makeProperty(obj, String.class, "getName", "setName", "name"));

        set.put(makeProperty(obj, int.class, "getVertexCount", "Vertexes"));
        set.put(makeProperty(obj, int.class, "getTriangleCount", "Triangles"));

//        set.put(makeProperty(obj, Transform.class,"getWorldTransform","world transform"));
        set.put(makeProperty(obj, Vector3f.class, "getWorldTranslation", "World Translation"));
        set.put(makeProperty(obj, Quaternion.class, "getWorldRotation", "World Rotation"));
        set.put(makeProperty(obj, Vector3f.class, "getWorldScale", "World Scale"));

        if (com.jme3.gde.core.assets.WorldEditorSupport.isManagedContainer(obj)) {
            set.put(makeProperty(obj, Vector3f.class, "getLocalTranslation", "Local Translation"));
            set.put(makeProperty(obj, Quaternion.class, "getLocalRotation", "Local Rotation"));
            set.put(makeProperty(obj, Vector3f.class, "getLocalScale", "Local Scale"));
        } else {
            set.put(makeProperty(obj, Vector3f.class, "getLocalTranslation", "setLocalTranslation", "Local Translation"));
            set.put(makeProperty(obj, Quaternion.class, "getLocalRotation", "setLocalRotation", "Local Rotation"));
            set.put(makeProperty(obj, Vector3f.class, "getLocalScale", "setLocalScale", "Local Scale"));
        }

        set.put(makeProperty(obj, BoundingVolume.class, "getWorldBound", "World Bound"));

        /* Global CullHint and ShadowMode disabled because: A) they are confusing
         * as users expect the local version to be shown and B) if the local mode
         * is updated, the global property isn't automatically. This code has to
         * be implemented if one wants the read-only globals.
        */
        //set.put(makeProperty(obj, CullHint.class, "getCullHint", "Cull Hint"));
        set.put(makeProperty(obj, CullHint.class, "getLocalCullHint", "setCullHint", "Local Cull Hint"));
        //set.put(makeProperty(obj, ShadowMode.class, "getShadowMode", "Shadow Mode"));
        set.put(makeProperty(obj, ShadowMode.class, "getLocalShadowMode", "setShadowMode", "Local Shadow Mode"));
        // 第一步：在场景树选中物体或实例化节点，设置 Distance Cull，例如 32。
        // 第二步：保存 J3O。设为 -1 恢复继承，设为 0 关闭本级距离限制。
        var distanceCull = makeProperty(obj, float.class, "getLocalDistanceCull", "setDistanceCull", "Distance Cull");
        distanceCull.setShortDescription("Maximum distance in world units. -1 inherits from the parent (default, "
                + "off at the root), 0 disables the local limit. Set the distance on the instancing node for all instances.");
        set.put(distanceCull);
        set.put(makeProperty(obj, com.jme3.scene.Mobility.class, "getLocalMobility", "setMobility", "Mobility"));
        // 第一步：在场景树选择节点，设置 RayFlux Mode 并保存 J3O。
        // 第二步：移动遮挡物选 Dynamic，只接收间接光选 Disabled，恢复继承选 Inherit。
        set.put(makeProperty(obj, com.jme3.scene.RayFluxMode.class,
                "getLocalRayFluxMode", "setRayFluxMode", "RayFlux Mode"));
        set.put(makeProperty(obj, LightList.class, "getWorldLightList", "World Light List"));

        set.put(makeProperty(obj, RenderQueue.Bucket.class, "getQueueBucket", "setQueueBucket", "Queue Bucket"));

        sheet.put(set);
        return sheet;

    }

    @Override
    public Class<?> getExplorerObjectClass() {
        return Spatial.class;
    }

    @Override
    public Class<?> getExplorerNodeClass() {
        return JmeSpatial.class;
    }

    @Override
    public Node[] createNodes(Object key, DataObject key2, boolean cookie) {
        JmeSpatialChildren children = new JmeSpatialChildren((com.jme3.scene.Spatial) key);
        children.setReadOnly(cookie);
        children.setDataObject(key2);
        return new Node[]{new JmeSpatial((Spatial) key, children).setReadOnly(cookie)};
    }
    
    /**
     * This method will call {@link JmeControl#setEnabled(boolean) } for all children nodes of this.
     * It will enabled/disable the Controls from the Scene Graph and hence being run.
     * Note: There is no isEnabled because it's only passed on to the Controls and they could have several states.
     * @param enable 
     */
    public void setControlsEnabled(boolean enable) {
        for (Node n : getChildren().getNodes()) {
            if (n instanceof JmeSpatial) {
                ((JmeSpatial)n).setControlsEnabled(enable);
            } else if (n instanceof JmeControl) {
                ((JmeControl)n).setEnabled(enable);
            }
        }
    }
}
