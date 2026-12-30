/*
 * Copyright (c) 2009-2022 jMonkeyEngine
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
package com.jme3.gde.scenecomposer;

import com.jme3.asset.AssetManager;
import com.jme3.collision.CollisionResult;
import com.jme3.collision.CollisionResults;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.controller.SceneToolController;
import com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeLight;
import com.jme3.gde.core.sceneexplorer.nodes.JmeLightProbe;
import com.jme3.gde.core.sceneexplorer.nodes.JmeMotionEvent;
import com.jme3.gde.core.sceneexplorer.nodes.JmeMotionPath;
import com.jme3.gde.core.sceneexplorer.nodes.JmeNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeVector3f;
import com.jme3.gde.core.scene.instances.FastInstanceProperties;
import com.jme3.gde.scenecomposer.gizmo.GizmoFactory;
import com.jme3.gde.scenecomposer.gizmo.light.LightProbeGizmo;
import com.jme3.gde.scenecomposer.tools.PickManager;
import com.jme3.gde.scenecomposer.tools.shortcuts.ShortcutManager;
import com.jme3.input.event.KeyInputEvent;
import com.jme3.light.Light;
import com.jme3.math.FastMath;
import com.jme3.math.Quaternion;
import com.jme3.math.Ray;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.openide.util.Lookup;

/**
 *
 * @author Brent Owens
 */
public class SceneComposerToolController extends SceneToolController {

    private JmeNode rootNode;
    private Spatial sceneRoot;
    private SceneEditTool editTool;
    private final EditorShortcutPolicy shortcuts = new EditorShortcutPolicy();
    private boolean selectingWithPrimary;
    private boolean emptySelectionPress;
    private SceneEditorController editorController;
    private ViewPort overlayView;
    private Node onTopToolsNode;
    private Node nonSpatialMarkersNode;
    private final Node motionPathTools = new Node("MotionPath tools");
    private JmeMotionPath selectedPath;
    private SelectionHighlight selectionHighlight;
    private volatile FastInstanceProperties requestedLayer;
    private FastInstanceProperties activeLayer;
    private FastInstanceTarget instanceTarget;
    private volatile boolean selectionHighlightEnabled = true;
    private final ConcurrentHashMap<AbstractSceneExplorerNode, Spatial> nonSpatialMarkers = new ConcurrentHashMap<>();

    private volatile boolean snapToGrid = false;
    private volatile boolean snapToScene = false;
    private volatile boolean selectTerrain = false;
    private volatile boolean selectGeometries = true;
    private TransformationType transformationType = TransformationType.local;
    
    private final float fifteenDegs = FastMath.HALF_PI / 6f;

    public enum TransformationType {
        local, global, camera
    }

    public SceneComposerToolController(final Node toolsNode, AssetManager manager, JmeNode rootNode) {
        super(toolsNode, manager);
        this.rootNode = rootNode;
        sceneRoot = rootNode == null ? null : rootNode.getLookup().lookup(Spatial.class);
        nonSpatialMarkersNode = new Node("lightMarkersNode");
        SceneApplication.getApplication().enqueue(new Callable<Object>() {

            public Object call() throws Exception {
                nonSpatialMarkersNode.addControl(new com.jme3.scene.control.AbstractControl() {
                    private int appliedMask = -1;
                    @Override
                    protected void controlUpdate(float tpf) {
                        int mask = SceneApplication.getApplication().getHiddenLightGizmos();
                        if (mask != appliedMask) {
                            refreshMarkerVisibility();
                            appliedMask = mask;
                        }
                    }
                    @Override
                    protected void controlRender(com.jme3.renderer.RenderManager rm,
                            com.jme3.renderer.ViewPort vp) {
                    }
                });
                toolsNode.attachChild(nonSpatialMarkersNode);
                motionPathTools.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
                toolsNode.attachChild(motionPathTools);
                return null;
            }
        });
        setShowGrid(showGrid);
    }

    public SceneComposerToolController(AssetManager manager) {
        super(manager);
    }

    public void setEditorController(SceneEditorController editorController) {
        this.editorController = editorController;
    }

    public void createOnTopToolNode() {
        // a node in a viewport that will always render on top
        overlayView = SceneApplication.getApplication().getOverlayView();
        SceneApplication.getApplication().enqueue(new Callable<Void>() {

            public Void call() throws Exception {
                onTopToolsNode = new Node("OverlayNode");
                onTopToolsNode.updateGeometricState();
                overlayView.attachScene(onTopToolsNode);
                return null;
            }
        });
    }

    @Override
    public void cleanup() {
        selectMotionPath(null);
        super.cleanup();
        editorController = null;
        SceneApplication.getApplication().enqueue(new Callable<Void>() {

            public Void call() throws Exception {
                requestedLayer = null;
                syncFastSelection();
                if (selectionHighlight != null) {
                    selectionHighlight.close();
                }
                motionPathTools.removeFromParent();
                overlayView.detachScene(onTopToolsNode);
                onTopToolsNode.detachAllChildren();
                return null;
            }
        });
    }

    @Override
    public void update(float tpf) {
        clearDetachedSelection();
        if (requestedLayer != null || activeLayer != null) {
            syncFastSelection();
        }
        super.update(tpf);
        // The property sheet can change a selected box into a sphere in place.
        if (editTool instanceof com.jme3.gde.scenecomposer.tools.RotateTool
                && !canRotate(selected)) {
            doEnableEditTool(new com.jme3.gde.scenecomposer.tools.MoveTool());
        }
        if (editTool != null) {
            editTool.setCamera(editCamera());
            editTool.doUpdateToolsTransformation();
        }
        if (onTopToolsNode != null) {
            onTopToolsNode.updateLogicalState(tpf);
        }
    }

    @Override
    public void render(RenderManager rm) {
        super.render(rm);
        if (selectionHighlightEnabled && selected != null && selected != sceneRoot
                && sceneRoot instanceof Node root && selected.hasAncestor(root)
                && SceneApplication.getApplication().isEditorHelpersVisible()) {
            if (selectionHighlight == null) {
                SceneApplication app = SceneApplication.getApplication();
                selectionHighlight = new SelectionHighlight(manager, app.getEditorToolsView(), app.getViewPort());
            }
            if (hasFastTarget()) {
                selectionHighlight.update(List.of(instanceTarget));
            } else {
                List<Spatial> highlighted = getSelectedSpatials().stream()
                        .filter(spatial -> spatial.hasAncestor(root)).toList();
                selectionHighlight.update(highlighted.contains(selected) ? highlighted : List.of(selected));
            }
        } else if (selectionHighlight != null) {
            selectionHighlight.close();
            selectionHighlight = null;
        }
        // SceneApplication finalizes all overlay roots immediately before drawing.
        // A controller callback cannot guarantee that it runs last in the frame.
    }

    /**
     * Enables the selection outline and fast layer tint by default. The next
     * rendered frame picks up the Swing setting. G suppresses both without
     * changing the preference or the selected slot.
     * 第一步：打开 Selection highlight，选中物体或快速层中的一株。
     * 第二步：按 G 隐藏所有辅助显示，再按 G 恢复原设置。
     */
    void setSelectionHighlightEnabled(boolean enabled) {
        selectionHighlightEnabled = enabled;
    }

    void setFastProperties(FastInstanceProperties properties) {
        requestedLayer = properties;
    }

    private void syncFastSelection() {
        FastInstanceProperties next = requestedLayer;
        if (next != null && (next.layer() != selected || getSelectedSpatials().size() != 1)) {
            next = null;
        }
        if (activeLayer != next) {
            if (activeLayer != null) {
                activeLayer.select(-1);
            }
            instanceTarget = null;
            activeLayer = next;
        }
        if (next == null) {
            return;
        }
        next.sync();
        if (next.id() < 0) {
            instanceTarget = null;
        } else if (instanceTarget == null || instanceTarget.id != next.id()) {
            instanceTarget = new FastInstanceTarget(next.layer(), next.id());
        } else {
            instanceTarget.sync();
        }
    }

    /** The layer stays selected in Explorer. Only the transform tools target the slot. */
    public Spatial getTransformTarget() {
        return hasFastTarget() ? instanceTarget : getSelectedSpatial();
    }

    public boolean hasFastTarget() {
        return instanceTarget != null && selected == instanceTarget.layer;
    }

    /** Render-thread press in a single editable layer, clipped at the closest ordinary object. */
    public boolean pickFastInstance(Camera camera, Vector2f point, float distance) {
        if (requestedLayer == null || requestedLayer.layer() != selected) {
            return false;
        }
        syncFastSelection();
        if (activeLayer == null) {
            return false;
        }
        Ray ray = SceneEditTool.pickRay(camera, point);
        ray.setLimit(Math.min(distance, camera.getWorldCoordinates(point, 1f).distance(ray.getOrigin())));
        var hit = FastInstanceTarget.pick(activeLayer.layer(), ray, camera.getLocation());
        if (hit == null) {
            return false;
        }
        activeLayer.select(hit.id());
        syncFastSelection();
        recordOrbitPick(selected, ray.getDirection().mult(hit.distance()).addLocal(ray.getOrigin()));
        selectedSpatialTransformed();
        return true;
    }

    public boolean isEditToolEnabled() {
        return editTool != null;
    }

    /**
     * If the current tool overrides camera zoom/pan controls
     *
     * @return
     */
    public boolean isOverrideCameraControl() {
        if (editTool != null) {
            return editTool.isOverrideCameraControl();
        } else {
            return false;
        }
    }

    /**
     * Scene composer edit tool activated. Pass in null to remove tools.
     *
     * @param sceneEditTool pass in null to hide any existing tool markers
     */
    public void showEditTool(final SceneEditTool sceneEditTool) {
        SceneApplication.getApplication().enqueue(new Callable<Object>() {

            public Object call() throws Exception {
                clearDetachedSelection();
                doEnableEditTool(sceneEditTool);
                return null;
            }
        });
    }

    private void doEnableEditTool(SceneEditTool sceneEditTool) {
        if (sceneEditTool instanceof com.jme3.gde.scenecomposer.tools.RotateTool && !canRotate(selected)) {
            SceneEditTool active = editTool;
            java.awt.EventQueue.invokeLater(() -> SceneComposerTopComponent.findInstance().showSelectedTool(active));
            return;
        }
        if (editTool != null) {
            editTool.hideMarker();
        }
        editTool = sceneEditTool;
        if (editTool != null) {
            editTool.setCamera(editCamera());
            editTool.activate(manager, toolsNode, onTopToolsNode, selected, this);
        }
        java.awt.EventQueue.invokeLater(() -> SceneComposerTopComponent.findInstance().showSelectedTool(sceneEditTool));
    }

    private Camera editCamera() {
        return overlayView != null ? overlayView.getCamera() : SceneApplication.getApplication().getCamera();
    }

    private static boolean canRotate(Spatial spatial) {
        return !(spatial instanceof com.jme3.environment.gi.GiProbeVolume)
                && (!(spatial instanceof LightProbeGizmo probe) || probe.supportsRotation());
    }

    public void selectedSpatialTransformed() {
        if (editTool != null) {
            editTool.updateToolsTransformation();
        }
    }

    @Override
    public void doUpdateSelection(Spatial spatial) {
        if (spatial != null && !isInScene(spatial)) {
            clearDetachedSelection();
            notifySelectionRemoved(spatial, getSelectedSpatials());
            return;
        }
        super.doUpdateSelection(spatial);
        if (editTool instanceof com.jme3.gde.scenecomposer.tools.RotateTool && !canRotate(spatial)) {
            doEnableEditTool(new com.jme3.gde.scenecomposer.tools.MoveTool());
        } else if (editTool != null) {
            editTool.doUpdateToolsTransformation();
        }
    }

    private boolean isInScene(Spatial spatial) {
        if (sceneRoot == null) {
            return true;
        }
        for (Spatial ancestor = spatial; ancestor != null; ancestor = ancestor.getParent()) {
            if (ancestor == sceneRoot || ancestor == nonSpatialMarkersNode || ancestor == motionPathTools) {
                return true;
            }
        }
        return nonSpatialMarkers.containsValue(spatial);
    }

    private void clearDetachedSelection() {
        List<Spatial> previous = selectedSpatials.get();
        boolean pruned = previous.stream().anyMatch(spatial -> !isInScene(spatial))
                && selectedSpatials.compareAndSet(previous, previous.stream().filter(this::isInScene).toList());
        Spatial removed = selected;
        boolean primaryRemoved = removed != null && !isInScene(removed);
        if (!primaryRemoved && !pruned) {
            return;
        }
        int transform = activeTransform();
        if (editTool != null) {
            // Discard the gesture without rolling back a transform on the removed object.
            editTool.detachMarker();
            editTool = null;
            PickManager picker = Lookup.getDefault().lookup(PickManager.class);
            if (picker != null) {
                picker.reset();
            }
        }
        selectingWithPrimary = false;
        emptySelectionPress = false;
        if (primaryRemoved) {
            List<Spatial> survivors = selectedSpatials.get().stream().filter(this::isInScene).toList();
            doUpdateSelection(survivors.isEmpty() ? null : survivors.get(0));
            notifySelectionRemoved(removed, survivors);
        }
        if (transform != -1) {
            doEnableEditTool(createTransform(transform));
        }
    }

    private void notifySelectionRemoved(Spatial removed, List<Spatial> survivors) {
        if (editorController != null) {
            java.awt.EventQueue.invokeLater(() -> SceneComposerTopComponent.findInstance()
                    .selectionRemoved(this, removed, survivors));
        }
    }

    public void setSelected(Spatial selected) {
        this.selected = selected;
        if (editTool instanceof com.jme3.gde.scenecomposer.tools.RotateTool && !canRotate(selected)) {
            doEnableEditTool(new com.jme3.gde.scenecomposer.tools.MoveTool());
        }
    }

    public void setNeedsSave(boolean needsSave) {
        editorController.setNeedsSave(needsSave);
    }

    /**
     * Primary button activated, send command to the tool for appropriate
     * action.
     *
     * @param mouseLoc
     * @param pressed
     * @param camera
     */
    public void doEditToolActivatedPrimary(Vector2f mouseLoc, boolean pressed, Camera camera) {
        doEditToolActivatedPrimary(mouseLoc, pressed, camera, isAdditiveSelection());
    }

    void doEditToolActivatedPrimary(Vector2f mouseLoc, boolean pressed, Camera camera, boolean toggle) {
        clearDetachedSelection();
        ShortcutManager scm = Lookup.getDefault().lookup(ShortcutManager.class);

        if (scm.isActive()) {
            scm.getActiveShortcut().setCamera(camera);
            scm.getActiveShortcut().actionPrimary(mouseLoc, pressed, rootNode, editorController.getCurrentDataObject());
        } else if (editTool != null) {
            editTool.setCamera(camera);
            if (pressed) {
                selectingWithPrimary = toggle || !SceneApplication.getApplication().isEditorHelpersVisible()
                        || editTool instanceof com.jme3.gde.scenecomposer.tools.SelectTool
                        || editTool.pickAxisMarker(camera, mouseLoc, editTool.axisPickType) == null;
            }
            if (selectingWithPrimary) {
                if (pressed) {
                    var selection = new com.jme3.gde.scenecomposer.tools.SelectTool();
                    emptySelectionPress = selection.selectAt(mouseLoc, camera, rootNode, this, toggle) && !toggle;
                }
            } else if (selected != null) {
                editTool.actionPrimary(mouseLoc, pressed, rootNode, editorController.getCurrentDataObject());
            }
            if (!pressed) {
                selectingWithPrimary = false;
                emptySelectionPress = false;
            }
        }
    }

    void finishSelectionClick() {
        if (emptySelectionPress) {
            setSelectedSpatials(List.of());
            doUpdateSelection(null);
            java.awt.EventQueue.invokeLater(() -> SceneComposerTopComponent.findInstance().clearViewportSelection(this));
        }
    }

    /**
     * Secondary button activated, send command to the tool for appropriate
     * action.
     *
     * @param mouseLoc
     * @param pressed
     * @param camera
     */
    public void doEditToolActivatedSecondary(Vector2f mouseLoc, boolean pressed, Camera camera) {
        clearDetachedSelection();
        ShortcutManager scm = Lookup.getDefault().lookup(ShortcutManager.class);

        if (scm.isActive()) {
            scm.getActiveShortcut().setCamera(camera);
            scm.getActiveShortcut().actionSecondary(mouseLoc, pressed, rootNode, editorController.getCurrentDataObject());
        } else if (editTool != null && (selected != null
                || editTool instanceof com.jme3.gde.scenecomposer.tools.SelectTool)) {
            editTool.setCamera(camera);
            editTool.actionSecondary(mouseLoc, pressed, rootNode, editorController.getCurrentDataObject());
        }
    }

    public void doEditToolMoved(Vector2f mouseLoc, Camera camera) {
        clearDetachedSelection();
        ShortcutManager scm = Lookup.getDefault().lookup(ShortcutManager.class);

        if (scm.isActive()) {
            scm.getActiveShortcut().setCamera(camera);
            scm.getActiveShortcut().mouseMoved(mouseLoc, rootNode, editorController.getCurrentDataObject());
        } else if (editTool != null && selected != null && editorController != null) {
            editTool.setCamera(camera);
            editTool.mouseMoved(mouseLoc, rootNode, editorController.getCurrentDataObject());
        }
    }

    /** Returns whether the primary gesture is selecting objects. */
    boolean allowsPrimaryOrbit() {
        ShortcutManager shortcuts = Lookup.getDefault().lookup(ShortcutManager.class);
        return !shortcuts.isActive() && (selectingWithPrimary || editTool == null);
    }

    public void doEditToolDraggedPrimary(Vector2f mouseLoc, boolean pressed, Camera camera) {
        clearDetachedSelection();
        if (selectingWithPrimary) {
            return;
        }
        ShortcutManager scm = Lookup.getDefault().lookup(ShortcutManager.class);

        if (scm.isActive()) {
            scm.getActiveShortcut().setCamera(camera);
            scm.getActiveShortcut().draggedPrimary(mouseLoc, pressed, rootNode, editorController.getCurrentDataObject());
        } else if (editTool != null && selected != null) {
            editTool.setCamera(camera);
            editTool.draggedPrimary(mouseLoc, pressed, rootNode, editorController.getCurrentDataObject());
        }
    }

    public void doEditToolDraggedSecondary(Vector2f mouseLoc, boolean pressed, Camera camera) {
        clearDetachedSelection();
        ShortcutManager scm = Lookup.getDefault().lookup(ShortcutManager.class);

        if (scm.isActive()) {
            scm.getActiveShortcut().setCamera(null);
            scm.getActiveShortcut().draggedSecondary(mouseLoc, pressed, rootNode, editorController.getCurrentDataObject());
        } else if (editTool != null && selected != null) {
            editTool.setCamera(camera);
            editTool.draggedSecondary(mouseLoc, pressed, rootNode, editorController.getCurrentDataObject());
        }
    }

    /**
     * Only unmodified Q/W/E/R switch handles. Clipboard/save/undo shortcuts stay
     * owned by NetBeans; legacy modal transform shortcuts are intentionally disabled.
     */
    public void doKeyPressed(KeyInputEvent kie) {
        doKeyPressed(kie, true);
    }

    private final AtomicReference<List<Spatial>> selectedSpatials = new AtomicReference<>(List.of());
    private boolean leftControl;
    private boolean rightControl;

    /** EDT selection snapshot; transform gestures consume it on the render thread. */
    public void setSelectedSpatials(List<Spatial> values) {
        selectedSpatials.set(List.copyOf(values));
    }

    public List<Spatial> getSelectedSpatials() {
        return selectedSpatials.get();
    }

    public boolean isAdditiveSelection() {
        return leftControl || rightControl;
    }

    private boolean leftShift;
    private boolean rightShift;

    /** Render-thread modifier state; Shift snaps rotation to one-degree increments. */
    public boolean isRotationSnapEnabled() {
        return leftShift || rightShift;
    }

    void doKeyPressed(KeyInputEvent kie, boolean allowSwitch) {
        if (kie.getKeyCode() == com.jme3.input.KeyInput.KEY_LSHIFT) {
            leftShift = kie.isPressed();
        } else if (kie.getKeyCode() == com.jme3.input.KeyInput.KEY_RSHIFT) {
            rightShift = kie.isPressed();
        }
        if (kie.getKeyCode() == com.jme3.input.KeyInput.KEY_LCONTROL) {
            leftControl = kie.isPressed();
        } else if (kie.getKeyCode() == com.jme3.input.KeyInput.KEY_RCONTROL) {
            rightControl = kie.isPressed();
        }
        int code = shortcuts.accept(kie);
        if (!allowSwitch) {
            return;
        }
        if (kie.getKeyCode() == com.jme3.input.KeyInput.KEY_DELETE && kie.isPressed() && !kie.isRepeating()) {
            deleteInstances();
            return;
        }
        if (kie.getKeyCode() == com.jme3.input.KeyInput.KEY_ESCAPE && kie.isPressed() && hasFastTarget()) {
            activeLayer.select(-1);
            syncFastSelection();
            selectedSpatialTransformed();
            return;
        }
        if (code == com.jme3.input.KeyInput.KEY_G) {
            SceneApplication.getApplication().toggleEditorHelpers();
            return;
        }
        selectTransform(code);
    }

    /** Delete only direct, matching sources. The owner remains available even when empty. */
    public boolean deleteInstances() {
        if (selected instanceof com.jme3.scene.instancing.FastInstancedNode) {
            syncFastSelection();
            if (hasFastTarget() && !getRootNode().isReadOnly()) {
                activeLayer.delete(SceneApplication.getApplication().getCurrentSceneRequest());
                syncFastSelection();
                selectedSpatialTransformed();
            }
            // Never let a repeated viewport Delete fall through to deleting the layer.
            return true;
        }
        var selection = getSelectedSpatials();
        if (selection.isEmpty() || com.jme3.gde.core.scene.instances.InstanceItems.item(selection.get(0)) == null) {
            return false;
        }
        if (!getRootNode().isReadOnly() && selection.get(0).getParent() instanceof com.jme3.scene.instancing.InstancedNode owner) {
            var scene = SceneApplication.getApplication().getCurrentSceneRequest();
            com.jme3.gde.core.scene.instances.InstanceSceneAction.edit(scene, owner,
                    changed -> com.jme3.gde.core.scene.instances.InstanceItems.remove(owner, selection, changed));
        }
        return true;
    }

    /** Render-thread entry point shared by keyboard and viewport buttons. */
    void selectTransform(int code) {
        SceneEditTool replacement = createTransform(code);
        if (replacement != null) {
            clearDetachedSelection();
            doEnableEditTool(replacement);
        }
    }

    private SceneEditTool createTransform(int code) {
        return switch (code) {
            case com.jme3.input.KeyInput.KEY_Q -> new com.jme3.gde.scenecomposer.tools.SelectTool();
            case com.jme3.input.KeyInput.KEY_W -> new com.jme3.gde.scenecomposer.tools.MoveTool();
            case com.jme3.input.KeyInput.KEY_E -> new com.jme3.gde.scenecomposer.tools.RotateTool();
            case com.jme3.input.KeyInput.KEY_R -> new com.jme3.gde.scenecomposer.tools.ScaleTool();
            default -> null;
        };
    }

    float rotationDragDegrees() {
        if (editTool instanceof com.jme3.gde.scenecomposer.tools.RotateTool rotate) {
            return rotate.getDragDegrees();
        }
        return Float.NaN;
    }

    int activeTransform() {
        if (editTool instanceof com.jme3.gde.scenecomposer.tools.SelectTool) {
            return com.jme3.input.KeyInput.KEY_Q;
        }
        if (editTool instanceof com.jme3.gde.scenecomposer.tools.MoveTool) {
            return com.jme3.input.KeyInput.KEY_W;
        }
        if (editTool instanceof com.jme3.gde.scenecomposer.tools.RotateTool) {
            return com.jme3.input.KeyInput.KEY_E;
        }
        if (editTool instanceof com.jme3.gde.scenecomposer.tools.ScaleTool) {
            return com.jme3.input.KeyInput.KEY_R;
        }
        return -1;
    }

    void resetShortcutState() {
        leftControl = false;
        rightControl = false;
        leftShift = false;
        rightShift = false;
        shortcuts.reset();
    }

    protected void refreshNonSpatialMarkers() {
        addMarkers();
    }

    // The primary selection owns one tools-only preview, including when editing a waypoint.
    void selectMotionPath(AbstractSceneExplorerNode selectedNode) {
        var candidate = selectedNode instanceof JmeVector3f ? selectedNode.getParentNode() : selectedNode;
        JmeMotionPath next = candidate instanceof JmeMotionPath path ? path : null;
        if (selectedPath != next) {
            if (selectedPath != null) {
                selectedPath.setPreviewParent(null);
            }
            selectedPath = next;
            if (next != null) {
                next.setPreviewParent(motionPathTools);
            }
        } else if (next != null && selectedNode instanceof JmeVector3f) {
            next.enableDebugShapes();
        }
    }

    boolean hasSelectedPath() {
        return selectedPath != null;
    }

    static void collectMarkerNodes(org.openide.nodes.Node node, List<AbstractSceneExplorerNode> list) {
        // Motion events contain no general-purpose gizmos. Never force their lazy children.
        if (node instanceof JmeMotionEvent || node instanceof JmeMotionPath || node instanceof JmeVector3f) {
            return;
        }
        if (node instanceof AbstractSceneExplorerNode) {
            list.add((AbstractSceneExplorerNode) node);
        }
        if (!node.isLeaf()) {
            for (org.openide.nodes.Node n : node.getChildren().getNodes(true)) {
                collectMarkerNodes(n, list);
            }
        }
    }

    private void addMarkers() {
        final List<AbstractSceneExplorerNode> nodes = new ArrayList<AbstractSceneExplorerNode>();
        // gather nodes, have to be in an other thread than the sceneApplication
        collectMarkerNodes(rootNode, nodes);
        
        // then update markers
        SceneApplication.getApplication().enqueue(new Callable<Void>() {
            @Override
            public Void call() throws Exception {
                
                Iterator<AbstractSceneExplorerNode> it = nonSpatialMarkers.keySet().iterator();
                while (it.hasNext()) {
                    AbstractSceneExplorerNode n = it.next();
                    if (nodes.contains(n)) {
                        // a node is already added
                        nodes.remove(n);
                    } else {
                        // a node is no more needed
                        nonSpatialMarkers.get(n).removeFromParent();
                        it.remove();
                        //nonSpatialMarkers.remove(n);
                    }
                }

                it = nodes.iterator();
                while (it.hasNext()) {
                    AbstractSceneExplorerNode n = it.next();
                    getOrCreateMarker(n);
                }
                return null;
            }
        });
    }

    private void refreshMarkerVisibility() {
        for (var entry : nonSpatialMarkers.entrySet()) {
            applyMarkerVisibility(entry.getKey(), entry.getValue());
        }
    }

    private void applyMarkerVisibility(AbstractSceneExplorerNode node, Spatial marker) {
        Light light = node.getLookup().lookup(Light.class);
        boolean visible = light == null
                || SceneApplication.getApplication().isLightGizmosVisible(light.getType());
        if (visible) {
            if (marker.getParent() != nonSpatialMarkersNode) {
                nonSpatialMarkersNode.attachChild(marker);
            }
        } else {
            // Detach also excludes hidden editor geometry from mouse picking.
            marker.removeFromParent();
        }
    }

    public Spatial getMarker(AbstractSceneExplorerNode node) {
        return node == null ? null : nonSpatialMarkers.get(node);
    }

    /**
     * Picks visible reflection probe centers in front of the nearest scene hit.
     * Called on the render thread. Pass positive infinity if the ray missed the scene.
     * <pre>
     * 第一步：显示编辑辅助和反射探针，点击探针中心球选中探针。
     * 第二步：球形区域用 W 平移、R 调整半径。切换为盒形后可用 E 旋转范围。
     * </pre>
     */
    public JmeLightProbe pickReflectionProbe(Camera camera, Vector2f pointer, float sceneHitDistance) {
        if (nonSpatialMarkers.isEmpty()) {
            return null;
        }
        SceneApplication app = SceneApplication.getApplication();
        if (!app.isEditorHelpersVisible() || !app.isLightGizmosVisible(Light.Type.Probe)) {
            return null;
        }
        Ray ray = SceneEditTool.pickRay(camera, pointer);
        JmeLightProbe nearest = null;
        CollisionResults hits = new CollisionResults();
        for (var entry : nonSpatialMarkers.entrySet()) {
            if (entry.getKey() instanceof JmeLightProbe node && entry.getValue() instanceof LightProbeGizmo marker
                    && marker.getParent() == nonSpatialMarkersNode && isAttachedLight(node)) {
                hits.clear();
                marker.getPickGeometry().collideWith(ray, hits);
                CollisionResult hit = hits.getClosestCollision();
                if (hit != null && hit.getDistance() < sceneHitDistance) {
                    nearest = node;
                    sceneHitDistance = hit.getDistance();
                }
            }
        }
        return nearest;
    }

    // A newly selected light can arrive before the Explorer's marker refresh.
    void resolveSelectionMarker(AbstractSceneExplorerNode node, Consumer<Spatial> result) {
        SceneApplication.getApplication().enqueue(() -> {
            Spatial marker = getOrCreateMarker(node);
            java.awt.EventQueue.invokeLater(() -> result.accept(marker));
            return null;
        });
    }

    private Spatial getOrCreateMarker(AbstractSceneExplorerNode node) {
        if (node instanceof JmeLight lightNode
                && !isAttachedLight(lightNode)) {
            return null;
        }
        Spatial marker = nonSpatialMarkers.get(node);
        if (marker == null) {
            marker = GizmoFactory.createGizmo(manager, node);
            if (marker != null) {
                nonSpatialMarkers.put(node, marker);
                applyMarkerVisibility(node, marker);
                if (node instanceof JmeLight) {
                    // Initialize the pose before selection. The scene root updates
                    // geometry and inherited lights in parent-first order.
                    marker.updateLogicalState(0);
                }
            }
        }
        return marker;
    }

    private boolean isAttachedLight(JmeLight node) {
        Spatial owner = node.getSpatial();
        if (owner == null || !isInScene(owner)) {
            return false;
        }
        Light light = node.getLookup().lookup(Light.class);
        for (var attached : owner.getLocalLightList()) {
            if (attached == light) {
                return true;
            }
        }
        return false;
    }

    public boolean isSnapToGrid() {
        return snapToGrid;
    }

    public void setSnapToGrid(boolean snapToGrid) {
        this.snapToGrid = snapToGrid;
    }

    public void setSnapToScene(boolean snapToScene) {
        this.snapToScene = snapToScene;
    }

    public boolean isSnapToScene() {
        return snapToScene;
    }

    public boolean isSelectTerrain() {
        return selectTerrain;
    }

    public void setSelectTerrain(boolean selectTerrain) {
        this.selectTerrain = selectTerrain;
    }

    private Spatial orbitPickedSpatial;
    private Vector3f orbitPickedPoint;

    /**
     * Records a viewport selection pivot on the render thread. Null uses the
     * selected object's world bounds center. This is editor state, never serialized.
     * <pre>
     * 第一步：点击模型，记录命中点；第二步：左键拖动围绕该点旋转。
     * 第三步：从树选择其他物体则使用包围盒中心；右键仍自由漫游。
     * </pre>
     */
    public void recordOrbitPick(Spatial spatial, Vector3f point) {
        orbitPickedSpatial = spatial;
        orbitPickedPoint = point == null ? null : point.clone();
        if (point != null && camController != null) {
            camController.doSetCamFocus(point, false);
        }
    }

    // Render-thread pick result, independent of asynchronous Explorer selection.
    Spatial getOrbitPickedSpatial() {
        return orbitPickedSpatial;
    }

    /** Enqueues pivot synchronization from Swing selection without moving the camera. */
    public void focusSelectionPivot(Spatial spatial) {
        SceneApplication.getApplication().enqueue(() -> {
            if (spatial != null && camController != null) {
                Spatial root = spatial;
                while (root.getParent() != null) {
                    root = root.getParent();
                }
                root.updateGeometricState();
                Vector3f point;
                if (spatial == orbitPickedSpatial && orbitPickedPoint != null) {
                    point = orbitPickedPoint;
                } else {
                    orbitPickedSpatial = null;
                    orbitPickedPoint = null;
                    point = spatial.getWorldBound() == null ? spatial.getWorldTranslation()
                            : spatial.getWorldBound().getCenter();
                }
                camController.doSetCamFocus(point, false);
            }
            return null;
        });
    }

    public boolean isSelectGeometries() {
        return selectGeometries;
    }

    /**
     * Chooses leaf geometry (default true) or its model parent. This flag is
     * shared by Swing and render-thread picking; the inspector synchronizes it
     * when creating a controller for a reopened scene.
     * <pre>
     * 第一步：默认开启 Geometry，点击模型选择命中的 Geometry。
     * 第二步：关闭 Geometry 后选择模型父节点；独立 Geometry 资产仍可选择自身。
     * 第三步：重新打开场景时按钮状态同步给新控制器，无需关闭再开启。
     * </pre>
     */
    public void setSelectGeometries(boolean selectGeometries) {
        this.selectGeometries = selectGeometries;
    }

    public void setTransformationType(String type) {
        if (type != null) {
            switch (type) {
                case "Local" -> setTransformationType(TransformationType.local);
                case "Global" -> setTransformationType(TransformationType.global);
                case "Camera" -> setTransformationType(TransformationType.camera);
                default -> {
                }
            }
        }
    }

    /**
     * @param type the transformationType to set
     */
    public void setTransformationType(TransformationType type) {
        if (type != this.transformationType) {
            this.transformationType = type;
            if (editTool != null) {
                //update the transform type of the tool
                editTool.setTransformType(transformationType);
            }
        }
    }

    /**
     * @return the transformationType
     */
    public TransformationType getTransformationType() {
        return transformationType;
    }
     
    public JmeNode getRootNode() {
        return rootNode;
    }
    
    /**
     * Update the selected spatial with translation from user input
     * 
     * @param translation absolute translation
     * @param constraints axes affected
     */
    public void updateSelectedTranslation(final Vector3f translation, 
            final Vector3f constraints) {
        if (isSnapToScene()) {
            translation.set(snapToScene(translation));
        }
        if (isSnapToGrid()) {
            if (constraints.x != 0f) {
                translation.setX((int) translation.x);
            }
            if (constraints.y != 0f) {
                translation.setY((int) translation.y);
            }
            if (constraints.z != 0f) {
                translation.setZ((int) translation.z);
            }
        }
        getTransformTarget().setLocalTranslation(translation);
    }
    
    /**
     * Update the selected spatial with rotation from user input
     * 
     * @param rotation absolute rotation
     * @param constraints axes affected
     */
    public void updateSelectedRotation(final Quaternion rotation, 
            final Vector3f constraints) {
        if (isSnapToGrid()) {
            final float[] angles = new float[3];
            rotation.toAngles(angles);
            
            if (constraints.y != 0f) {
                angles[1] = Math.round(angles[1] / FastMath.HALF_PI) 
                        * fifteenDegs;
            }
            if (constraints.x != 0f) {
                angles[0] = Math.round(angles[0] / FastMath.HALF_PI) 
                        * fifteenDegs;
            }
            if (constraints.z != 0f) {
                angles[2] = Math.round(angles[2] / FastMath.HALF_PI) 
                        * fifteenDegs;
            }
            rotation.fromAngles(angles);
        }
        getTransformTarget().setLocalRotation(rotation);
    }
    
    /**
     * Update the selected spatial with scale from user input
     * 
     * @param scale absolute scale
     * @param constraints axes affected 
     */
    public void updateSelectedScale(final Vector3f scale, 
            final Vector3f constraints) {
        if (isSnapToGrid()) {
            if (constraints.x != 0f) {
                scale.setX((int) Math.max(scale.x, 1));
            }
            if (constraints.y != 0f) {
                scale.setY((int) Math.max(scale.y, 1));
            }
            if (constraints.z != 0f) {
                scale.setZ((int) Math.max(scale.z, 1));
            }
        }
        if (selected instanceof com.jme3.environment.gi.GiProbeVolume) {
            scale.set(Math.max(0.001f, scale.x), Math.max(0.001f, scale.y), Math.max(0.001f, scale.z));
        }
        getTransformTarget().setLocalScale(scale);
    }

    private Vector3f snapToScene(final Vector3f position) {
        final Ray ray = new Ray(position, Vector3f.UNIT_Y.negate());
        final CollisionResults collisionResults = new CollisionResults();
        final Node root = getRootNode().getLookup().lookup(Node.class);
        root.collideWith(ray, collisionResults);
        for (CollisionResult r : collisionResults) {
            if (r.getGeometry() != selected) {
                position.y = r.getContactPoint().y;
                break;
            }
        }
        return position;
    }

}
