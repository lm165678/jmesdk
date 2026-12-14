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

import com.jme3.gde.core.editor.nodes.Connection;
import com.jme3.gde.core.editor.nodes.ConnectionEndpoint;
import com.jme3.gde.core.editor.nodes.ConnectionEndpoint.ParamType;
import com.jme3.gde.core.editor.nodes.DraggablePanel;
import com.jme3.gde.core.editor.nodes.Diagram;
import com.jme3.gde.core.editor.nodes.NodePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.materialdefinition.dialog.AddAttributeDialog;
import com.jme3.gde.materialdefinition.dialog.AddMaterialParameterDialog;
import com.jme3.gde.materialdefinition.dialog.AddNodeDialog;
import com.jme3.gde.materialdefinition.dialog.AddWorldParameterDialog;
import com.jme3.gde.materialdefinition.editor.ShaderNodePanel.NodeType;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.MappingBlock;
import com.jme3.gde.core.editor.icons.Icons;
import com.jme3.gde.materialdefinition.utils.GBufferOutputNode;
import com.jme3.gde.materialdefinition.utils.MaterialUtils;
import com.jme3.material.Material;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import com.jme3.shader.UniformBinding;
import com.jme3.shader.VarType;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentEvent;
import java.awt.event.ComponentListener;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JMenuItem;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/**
 * The Diagram is the main canvas where all nodes {@link DraggablePanel} and
 * their connections {@link ConnectionEndpoint} {@link Connection} are added onto.
 *
 * <p>第一步：从画布空白处拖框，选择普通节点及输出／插值节点。
 * 第二步：拖动任一选中节点的标题，整组一起移动；Ctrl 点击追加选择，
 * Shift 点击移除选中项。拖到四边可继续扩充空间，停在边缘会自动滚动。
 * 所有操作在 Swing EDT 上执行。</p>
 *
 * @author Nehon
 */
public class ShaderNodeDiagram extends Diagram implements ComponentListener {

    private static final BasicStroke CONNECTION_STROKE = new BasicStroke(2, BasicStroke.CAP_ROUND,
            BasicStroke.JOIN_ROUND);
    private ShaderOutputPanel vertexOutput;
    private ShaderOutputPanel fragmentOutput;
    private ShaderOutputPanel vertexGlobalReads;
    private ShaderOutputPanel fragmentGlobalReads;
    private ShaderInterpolatorState interpolatorState = new ShaderInterpolatorState();
    private ShaderParameterViewState parameterViews = new ShaderParameterViewState();
    private final Map<String, ShaderOutputPanel> interpolatorReaders = new LinkedHashMap<>();
    private final Map<String, ShaderNodeDot> interpolatorProviders = new LinkedHashMap<>();
    private final List<ShaderOutputPanel> stageCards = new ArrayList<>();
    private Point connectionPointer;
    private JMenuItem outputColorItem;
    private JMenuItem vertexOutputItem;
    private JMenuItem pixelOutputItem;
    private JMenuItem gBufferOutputItem;
    private JMenuItem gBufferNormalItem;
    private boolean deferredTechnique;
    private String currentTechniqueName;
    private BackdropPanel backDrop = new BackdropPanel();
    private boolean liveUpdates = true;
    private boolean previewReady;
    private boolean previewDisposed;
    private final javax.swing.Timer livePreviewTimer = new javax.swing.Timer(50,
            event -> refreshLivePreviews());
    private final List<ShaderCommentPanel> comments = new ArrayList<ShaderCommentPanel>();
    private int commentSequence;
    private Point marqueeOrigin;
    private Rectangle marqueeBounds;
    private final ShaderGraphDrag panelDrag = new ShaderGraphDrag(this);

    @SuppressWarnings("LeakingThisInConstructor")
    public ShaderNodeDiagram() {
        super();
        setFocusable(true);
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) {
                updateLivePreviewTimer();
            }
        });
        javax.swing.KeyStroke commentKey = javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_C, 0);
        getInputMap(WHEN_FOCUSED).put(commentKey, "createComment");
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(commentKey, "createComment");
        javax.swing.KeyStroke deleteKey = javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_DELETE, 0);
        getInputMap(WHEN_FOCUSED).put(deleteKey, "deleteSelection");
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(deleteKey, "deleteSelection");
        getActionMap().put("deleteSelection", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                deleteSelectedItems();
            }
        });
        getActionMap().put("createComment", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                java.awt.Component focusOwner = java.awt.KeyboardFocusManager
                        .getCurrentKeyboardFocusManager().getFocusOwner();
                if (!(focusOwner instanceof javax.swing.text.JTextComponent)) {
                    createCommentFromSelection();
                }
            }
        });
    }

    void beginPanelDrag(DraggablePanel panel, MouseEvent event) {
        panelDrag.begin(panel, event);
    }

    void dragPanel(DraggablePanel panel, MouseEvent event) {
        panelDrag.drag(panel, event);
    }

    boolean endPanelDrag(DraggablePanel panel) {
        return panelDrag.finish(panel);
    }

    void persistPanelDrag(Map<String, Point> before, Map<String, Point> after) {
        if (getEditorParent() != null) {
            after.forEach((key, point) -> getEditorParent().savePositionToMetaData(key, point.x, point.y));
        }
        persistInterpolatorLayout(false);
        persistComments(before, after);
    }

    @Override
    public void removeNotify() {
        panelDrag.cancel();
        livePreviewTimer.stop();
        super.removeNotify();
    }

    @Override
    public void fixSize() {
        java.awt.Dimension previous = getPreferredSize();
        super.fixSize();
        java.awt.Dimension content = getPreferredSize();
        // Keep space opened during a drag; viewport layout must not shrink it back.
        setPreferredSize(new java.awt.Dimension(Math.max(previous.width, content.width),
                Math.max(previous.height, content.height)));
    }

    @Override
    public void repaint(long delay, int x, int y, int width, int height) {
        java.awt.Container ancestor = javax.swing.SwingUtilities.getAncestorOfClass(
                com.jme3.gde.core.editor.nodes.DiagramZoomLayer.class, this);
        if (ancestor instanceof com.jme3.gde.core.editor.nodes.DiagramZoomLayer zoom
                && zoom.getZoom() != 1.0) {
            zoom.repaint(delay, 0, 0, zoom.getWidth(), zoom.getHeight());
        } else {
            super.repaint(delay, x, y, width, height);
        }
    }

    @Override
    protected boolean mouseLMBPrePressedEvent(MouseEvent event) {
        marqueeOrigin = null;
        marqueeBounds = null;
        for (Connection connection : connections) {
            MouseEvent connectionEvent = SwingUtilities.convertMouseEvent(this, event, connection);
            connection.select(connectionEvent);
            if (connectionEvent.isConsumed()) {
                return true;
            }
        }
        if (!event.isControlDown() && !event.isShiftDown()) {
            selectedItems.clear();
        }
        marqueeOrigin = event.getPoint();
        marqueeBounds = new Rectangle(marqueeOrigin);
        requestFocusInWindow();
        repaint();
        return true;
    }

    @Override
    public void mouseDragged(MouseEvent event) {
        if (marqueeBounds != null && SwingUtilities.isLeftMouseButton(event)) {
            updateMarquee(event.getPoint());
            repaint();
        } else {
            super.mouseDragged(event);
        }
    }

    @Override
    public void mouseReleased(MouseEvent event) {
        if (marqueeBounds != null && SwingUtilities.isLeftMouseButton(event)) {
            updateMarquee(event.getPoint());
            for (NodePanel node : nodes) {
                selectMarqueePanel(node);
            }
            for (ShaderOutputPanel card : stageCards) {
                selectMarqueePanel(card);
            }
            // A marquee inside a comment selects its nodes; enclosing the frame also selects the comment.
            for (ShaderCommentPanel comment : comments) {
                if (comment.isVisible() && marqueeBounds.contains(comment.getBounds())) {
                    select(comment, true);
                }
            }
            marqueeOrigin = null;
            marqueeBounds = null;
            repaint();
        }
        super.mouseReleased(event);
    }

    private void updateMarquee(Point point) {
        marqueeBounds.setBounds(Math.min(marqueeOrigin.x, point.x),
                Math.min(marqueeOrigin.y, point.y),
                Math.abs(point.x - marqueeOrigin.x), Math.abs(point.y - marqueeOrigin.y));
    }

    private void selectMarqueePanel(DraggablePanel panel) {
        if (panel.isVisible() && panel instanceof Selectable selectable
                && marqueeBounds.intersects(panel.getBounds())) {
            select(selectable, true);
        }
    }

    @Override
    public void addConnection(Connection connection) {
        super.addConnection(connection);
        if (!comments.isEmpty()) {
            setComponentZOrder(connection, getComponentZOrder(comments.get(0)));
        }
    }

    @Override
    protected void draggingDot(MouseEvent event) {
        if (draggedFrom instanceof ShaderNodeDot source) {
            boolean forward = source.getParamType() == ParamType.Output;
            ShaderNodeDot target = portAt(event.getPoint(), forward ? ParamType.Input : ParamType.Output);
            if (draggedTo != null && draggedTo != target) {
                draggedTo.reset();
            }
            draggedTo = target;
            connectionPointer = event.getPoint();
            boolean allowed = target != null && (forward ? source.canConnect(target) : target.canConnect(source));
            source.setIcon(target == null ? Icons.imgOrange : allowed ? Icons.imgGreen : Icons.imgRed);
            if (target != null) {
                target.setIcon(allowed ? Icons.imgGreen : Icons.imgRed);
            }
            repaint();
        }
    }

    void finishConnection(ShaderNodeDot origin, MouseEvent event) {
        if (draggedFrom != origin) {
            return;
        }
        boolean forward = origin.getParamType() == ParamType.Output;
        ShaderNodeDot opposite = portAt(event.getPoint(), forward ? ParamType.Input : ParamType.Output);
        if (draggedTo != null) {
            draggedTo.reset();
        }
        draggedTo = null;
        draggedFrom = null;
        connectionPointer = null;
        if (opposite != null) {
            ShaderNodeDot source = forward ? origin : opposite;
            ShaderNodeDot target = forward ? opposite : origin;
            if (source.canConnect(target)) {
                if (target.isInterpolatorTarget()) {
                    bindInterpolator(target.channelId(), source);
                } else {
                    connectUserPorts(source, target);
                }
            } else {
                notifyConnectionRejected(source, target);
            }
            target.reset();
            source.reset();
        } else {
            java.awt.Component hit = SwingUtilities.getDeepestComponentAt(this, event.getX(), event.getY());
            if (hit == this || hit instanceof Connection) {
                clickLoc.setLocation(event.getPoint());
                ShaderAddSearch.showForWire(this, contextMenu, origin, event.getPoint());
            }
        }
        origin.reset();
        repaint();
        event.consume();
    }

    /**
     * Replaces an input wire as one document/layout edit. Numeric casts remain
     * ordinary saved nodes, so application loading needs no custom generator.
     */
    void connectUserPorts(ShaderNodeDot source, ShaderNodeDot target) {
        if (!source.canConnect(target)) {
            notifyConnectionRejected(source, target);
            return;
        }
        if (!(parent instanceof MatDefEditorlElement editor)) {
            disconnectIncoming(target);
            notifyMappingCreation(connect(source, target));
            return;
        }
        try {
            ShaderNodeNumericConversions.Prepared prepared = source.needsNumericConversion(target)
                    ? ShaderNodeNumericConversions.prepare(editor.getAssetManager(), source.getType(),
                            target.getType(), target.stage()) : null;
            editor.runConnectionEdit(() -> {
                disconnectIncoming(target);
                if (prepared == null) {
                    notifyMappingCreation(connect(source, target));
                } else {
                    ShaderNodeDefinition definition = prepared.definition();
                    ShaderNodeBlock converted = new ShaderNodeBlock(definition, prepared.path());
                    converted.setName(fixNodeName(converted.getName()));
                    converted.addBuiltinInputDefaults(definition);
                    ShaderNodePanel panel = new ShaderNodePanel(converted, definition);
                    placeConversion(panel, source.getNode(), target.getNode());
                    addNode(panel);
                    editor.notifyAddNode(converted, definition);
                    notifyMappingCreation(connect(source, (ShaderNodeDot) panel.getInputConnectPoint("value")));
                    notifyMappingCreation(connect((ShaderNodeDot) panel.getOutputConnectPoint("result"), target));
                    editor.savePositionToMetaData(panel.getKey(), panel.getX(), panel.getY());
                }
                fixSize();
                repaint();
            });
        } catch (java.io.IOException failure) {
            org.openide.DialogDisplayer.getDefault().notifyLater(new org.openide.NotifyDescriptor.Message(
                    failure.getMessage(), org.openide.NotifyDescriptor.WARNING_MESSAGE));
        }
    }

    private void disconnectIncoming(ShaderNodeDot target) {
        for (Connection connection : new ArrayList<>(connections)) {
            if (connection.getEnd() == target) {
                removeSelectedConnection(connection);
            }
        }
    }

    private void placeConversion(ShaderNodePanel panel, DraggablePanel source, DraggablePanel target) {
        Rectangle bounds = new Rectangle(Math.max(20, (source.getX() + target.getX()) / 2),
                Math.max(20, (source.getY() + target.getY()) / 2), panel.getWidth(), panel.getHeight());
        boolean overlap;
        do {
            overlap = false;
            for (java.awt.Component component : getComponents()) {
                if (component instanceof NodePanel || component instanceof ShaderOutputPanel) {
                    if (bounds.intersects(component.getBounds())) {
                        bounds.y = component.getY() + component.getHeight() + 24;
                        overlap = true;
                    }
                }
            }
        } while (overlap);
        panel.setLocation(bounds.getLocation());
    }

    private ShaderNodeDot portAt(Point location, ParamType direction) {
        java.awt.Component component = SwingUtilities.getDeepestComponentAt(this, location.x, location.y);
        if (component instanceof ShaderNodeDot dot && dot.getParamType() == direction) {
            return dot;
        }
        return null;
    }

    boolean canConnectNodes(String source, String target) {
        return !(parent instanceof MatDefEditorlElement editor) || editor.canConnectNodes(source, target);
    }

    @Override
    public Connection connect(ConnectionEndpoint first, ConnectionEndpoint second) {
        ShaderNodeDot output = (ShaderNodeDot) (first.getParamType() == ParamType.Output ? first : second);
        ShaderNodeDot target = (ShaderNodeDot) (output == first ? second : first);
        return connectPorts(output, target, null);
    }

    Connection connectStored(ShaderNodeDot source, ShaderNodeDot target, MappingBlock mapping) {
        String key = makeKeyForConnection(null, mapping);
        if (mapping instanceof InputMappingBlock && "MatParam".equals(mapping.getRightNameSpace())) {
            source = parameterSourceForMapping(key, mapping.getRightVar(), source);
        }
        return connectPorts(source, target, key);
    }

    private ShaderNodeDot parameterSourceForMapping(String key, String name, ShaderNodeDot canonical) {
        String reference = parameterViews.source(key, name);
        NodePanel chosen = reference == null ? null : getNodePanel(ShaderNodePanel.materialParameterKey(name, reference));
        if (chosen == null && canonical != null) {
            return canonical;
        }
        if (chosen == null) {
            chosen = parameterPanels(name).stream().findFirst().orElse(null);
        }
        if (chosen == null && parent instanceof MatDefEditorlElement editor) {
            // A J3MD edited outside the canvas can acquire a new mapping even
            // after its last visual reference was removed.
            chosen = editor.createParameterPanel(name, null);
            if (chosen != null) {
                parameterViews.hidden().remove(name);
                addParameterPanel((ShaderNodePanel) chosen, new Point(20, 65));
            }
        }
        return chosen == null ? null : (ShaderNodeDot) chosen.getOutputConnectPoint(name);
    }

    private Connection connectPorts(ShaderNodeDot output, ShaderNodeDot target, String mappingKey) {
        ShaderNodeDot source = output == null ? null : output.logicalSource();
        ShaderNodeDot visualSource = output;
        if (mappingKey != null) {
            for (ShaderInterpolatorState.Binding binding : interpolatorState.bindings()) {
                if (mappingKey.equals(binding.mappingKey())) {
                    ShaderOutputPanel reader = interpolatorReaders.get(binding.readerId());
                    ShaderNodeDot port = reader == null ? null : reader.channelPort(binding.channelId());
                    if (port != null && (source == null && port.getSourceExpression() != null
                            || port.logicalSource() == source)) {
                        visualSource = port;
                        break;
                    }
                }
            }
        }
        if (source != null && ShaderInterpolatorState.TYPES.contains(source.getType()) && source.crossesStage(target)
                && (visualSource == null || visualSource.readerId() == null) && vertexOutput != null) {
            ShaderInterpolatorState.Channel channel = channelForSource(source);
            ShaderOutputPanel reader = interpolatorReaders.isEmpty()
                    ? addInterpolatorReader(new Point(Math.max(10, target.getNode().getX() - 265),
                            Math.max(10, target.getNode().getY() + 85)))
                    : interpolatorReaders.values().iterator().next();
            visualSource = reader.channelPort(channel.id());
        }
        if (visualSource == null) {
            return null;
        }
        if (source == null) {
            source = visualSource;
        }
        ShaderGraphConnection connection = new ShaderGraphConnection(source, target, visualSource);
        source.connect(connection);
        target.connect(connection);
        if (visualSource.readerId() != null) {
            visualSource.setInterpolatorConnected(true);
        }
        addConnection(connection);
        fixSize();
        return connection;
    }

    @Override
    public void notifyMappingCreation(Connection connection) {
        if (connection.getStart().getNode() instanceof ShaderNodePanel panel && panel.materialParameterName() != null) {
            editParameterViews(() -> {
                super.notifyMappingCreation(connection);
                if (connection.getMapping() != null) {
                    parameterViews.bind(connection.getKey(), panel.parameterReferenceId());
                }
            });
        } else {
            super.notifyMappingCreation(connection);
            if (connection instanceof ShaderGraphConnection route && connection.getMapping() != null) {
                recordInterpolatorBinding(route);
            }
        }
    }

    void recordInterpolatorBinding(ShaderGraphConnection connection) {
        ShaderNodeDot visual = connection.visibleSource();
        if (visual.readerId() == null) {
            return;
        }
        String key = connection.getKey();
        interpolatorState.bindings().removeIf(binding -> key.equals(binding.mappingKey()));
        interpolatorState.bindings().add(new ShaderInterpolatorState.Binding(key, visual.channelId(), visual.readerId()));
        persistInterpolatorLayout(false);
    }

    void updateInterpolatorBindingKey(ShaderGraphConnection connection, String previousKey) {
        if (connection.visibleSource().readerId() != null && !previousKey.equals(connection.getKey())) {
            interpolatorState.bindings().removeIf(binding -> previousKey.equals(binding.mappingKey()));
            recordInterpolatorBinding(connection);
        }
    }


    void refreshConnectionRoutes() {
        for (Connection connection : connections) {
            if (connection instanceof ShaderGraphConnection route) {
                route.updateRoute();
            }
        }
        repaint();
    }

    @Override
    public void componentMoved(ComponentEvent event) {
        if (event.getComponent() instanceof ShaderOutputPanel) {
            refreshConnectionRoutes();
        } else if (vertexOutput != null && !interpolatorProviders.isEmpty()) {
            repaint();
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(CONNECTION_STROKE);
        if (vertexOutput != null) {
            g.setColor(ShaderGraphConnection.INTERPOLATOR_EDGE);
            for (Map.Entry<String, ShaderNodeDot> provider : interpolatorProviders.entrySet()) {
                ShaderNodeDot channel = vertexOutput.channelPort(provider.getKey());
                g.draw(ShaderGraphConnection.route(provider.getValue(), channel.getEndLocation(), vertexOutput.getBounds()));
            }
        }
        if (draggedFrom != null && connectionPointer != null) {
            Point cursor = draggedTo == null ? connectionPointer : draggedTo.getEndLocation();
            Rectangle targetBounds = draggedTo == null ? null : draggedTo.getNode().getBounds();
            g.setColor(Color.WHITE);
            g.draw(ShaderGraphConnection.route(draggedFrom, cursor, targetBounds));
        }
        if (marqueeBounds != null) {
            g.setColor(new Color(100, 150, 255, 45));
            g.fill(marqueeBounds);
            g.setColor(new Color(160, 200, 255, 220));
            g.setStroke(new BasicStroke(1));
            g.draw(marqueeBounds);
        }
        g.dispose();
    }

    @Override
    protected void removeSelectedConnection(Selectable selected) {
        if (connections.contains(selected)) {
            super.removeSelectedConnection(selected);
            synchronizeInterpolatorPorts();
        }
    }

    @Override
    public void removeNode(NodePanel node) {
        if (node instanceof ShaderNodePanel panel && panel.materialParameterName() != null) {
            editParameterViews(() -> removeParameterView(panel));
            return;
        }
        boolean provider = interpolatorProviders.values().stream().anyMatch(dot -> dot.getNode() == node);
        if (!provider) {
            super.removeNode(node);
            synchronizeInterpolatorPorts();
            return;
        }
        editInterpolatorState(() -> {
            for (ShaderInterpolatorState.Channel channel : new ArrayList<>(interpolatorState.channels())) {
                ShaderNodeDot dot = interpolatorProviders.get(channel.id());
                if (dot != null && dot.getNode() == node) {
                    removeInterpolatorLinks(channel.id(), null);
                    replaceChannel(new ShaderInterpolatorState.Channel(channel.id(), channel.name(), channel.type(), null, null));
                }
            }
            super.removeNode(node);
        });
    }

    public void refreshPreviews(Material mat, String technique) {
        if (mat == null) {
            return;
        }
        String previewTechnique = deferredTechnique ? "Default" : technique;
        for (ShaderOutputPanel output : stageOutputs()) {
            output.updatePreview(mat, previewTechnique);
        }
        if (backDrop.isVisible()) {
            backDrop.showMaterial(mat, previewTechnique);
        }
        previewReady = true;
        updateLivePreviewTimer();
    }

    public void displayBackdrop() {
        if (backDrop.getParent() == null) {
            add(backDrop);
            getViewport().addChangeListener(backDrop);
        }

        backDrop.setVisible(true);
        backDrop.update(getViewport());
    }

    public void setCurrentTechniqueName(String currentTechniqueName) {
        this.currentTechniqueName = currentTechniqueName;
    }

    public String getCurrentTechniqueName() {
        return currentTechniqueName;
    }

    @Override
    protected void notifyConnectionRejected(com.jme3.gde.core.editor.nodes.ConnectionEndpoint start,
            com.jme3.gde.core.editor.nodes.ConnectionEndpoint end) {
        String message = ShaderEditorMessages.text("ShaderNodeDiagram.connectionRejected", start.getText(), end.getText());
        org.openide.DialogDisplayer.getDefault().notifyLater(
                new org.openide.NotifyDescriptor.Message(message, org.openide.NotifyDescriptor.WARNING_MESSAGE));
    }

    @Override
    protected void showEdit(NodePanel node) {
        if (node instanceof ShaderNodePanel &&
                parent instanceof MatDefEditorlElement) {
            ((MatDefEditorlElement)parent).showShaderEditor(node.getName(),
                    ((ShaderNodePanel)node).getType(),
                    ((ShaderNodePanel)node).filePaths);
        }
    }

    @Override
    public void addNode(NodePanel node) {
        super.addNode(node);
        if (node instanceof ShaderNodePanel panel) {
            panel.setTechName(currentTechniqueName);
            if (getEditorParent() instanceof MatDefEditorlElement editor) {
                if (panel.isConstant()) {
                    panel.setConstantDisplayName(editor.getConstantDisplayName(currentTechniqueName, node.getName()));
                }
                panel.refreshStaticSwitch(editor);
            }
        }
    }

    public void setStageOutputs(ShaderOutputPanel vertex, ShaderOutputPanel fragment) {
        setStageOutputs(vertex, fragment, vertex != null && fragment == null);
    }

    void setStageOutputs(ShaderOutputPanel vertex, ShaderOutputPanel fragment, boolean deferred) {
        vertexOutput = vertex;
        fragmentOutput = fragment;
        deferredTechnique = deferred;
        if (vertex != null) {
            addStageCard(vertex);
            if (deferred) {
                vertex.useForwardSurfacePreview();
            }
        }
        if (fragment != null) {
            addStageCard(fragment);
        }
        updateOutputMenu();
        fixSize();
    }

    private void addStageOutput(Shader.ShaderType stage, Point location) {
        boolean vertex = stage == Shader.ShaderType.Vertex;
        if (vertex ? vertexOutput != null : fragmentOutput != null || deferredTechnique) {
            return;
        }
        ShaderOutputPanel output = new ShaderOutputPanel(stage);
        output.addGlobal(new ShaderNodeVariable("vec4", vertex ? "position" : "color"));
        output.setLocation(location);
        if (vertex) {
            vertexOutput = output;
            if (deferredTechnique) {
                output.useForwardSurfacePreview();
            }
        } else {
            fragmentOutput = output;
        }
        interpolatorState.hiddenCards().remove(output.getKey());
        addStageCard(output);
        persistInterpolatorLayout(true);
        if (getEditorParent() != null) {
            getEditorParent().savePositionToMetaData(output.getKey(), output.getX(), output.getY());
        }
        synchronizeInterpolatorPorts();
        updateOutputMenu();
    }

    private void updateOutputMenu() {
        boolean hasTechnique = getCurrentTechniqueName() != null;
        vertexOutputItem.setEnabled(hasTechnique && vertexOutput == null);
        pixelOutputItem.setEnabled(hasTechnique && !deferredTechnique && fragmentOutput == null);
        boolean allowWriter = hasTechnique && deferredTechnique
                && getEditorParent() instanceof MatDefEditorlElement editor && !editor.hasGBufferOutput();
        gBufferOutputItem.setEnabled(allowWriter);
        gBufferNormalItem.setEnabled(allowWriter);
        outputColorItem.setVisible(fragmentOutput != null);
    }

    private void addStageCard(ShaderOutputPanel card) {
        card.setDiagram(this);
        card.addComponentListener(this);
        stageCards.add(card);
        add(card);
        setComponentZOrder(card, 0);
    }

    void refreshInterpolatorLabels(ShaderNodePanel node) {
        boolean changed = false;
        List<ShaderInterpolatorState.Channel> channels = interpolatorState.channels();
        for (int index = 0; index < channels.size(); index++) {
            ShaderInterpolatorState.Channel channel = channels.get(index);
            ShaderNodeDot provider = interpolatorProviders.get(channel.id());
            if (provider != null && provider.getNode() == node && !node.getName().equals(channel.sourceNode())) {
                channels.set(index, new ShaderInterpolatorState.Channel(
                        channel.id(), channel.name(), channel.type(), node.getName(), provider.getText()));
                changed = true;
            }
        }
        if (changed) {
            synchronizeInterpolatorPorts();
            persistInterpolatorLayout(false);
        }
    }

    /**
     * 第一步：在 VertexShaderOutput 点击 Add Interpolator，输入变量名称并选择类型。
     * 第二步：将顶点节点的同类型输出连到该变量输入。
     * 第三步：在片段节点附近右键添加 VsToFsInterpolator，从它连接片段输入。
     */
    void editInterpolator(String id) {
        ShaderInterpolatorState.Channel old = channel(id);
        javax.swing.JTextField name = new javax.swing.JTextField(old == null ? "" : old.name(), 18);
        javax.swing.JComboBox<String> type = new javax.swing.JComboBox<>(
                ShaderInterpolatorState.TYPES.toArray(String[]::new));
        type.setSelectedItem(old == null ? "vec2" : old.type());
        javax.swing.JPanel fields = new javax.swing.JPanel(new java.awt.GridLayout(0, 2, 8, 6));
        fields.add(new javax.swing.JLabel("Name"));
        fields.add(name);
        fields.add(new javax.swing.JLabel("Type"));
        fields.add(type);
        if (javax.swing.JOptionPane.showConfirmDialog(dialogAnchor(), fields, "Interpolator",
                javax.swing.JOptionPane.OK_CANCEL_OPTION, javax.swing.JOptionPane.PLAIN_MESSAGE)
                == javax.swing.JOptionPane.OK_OPTION) {
            String variable = name.getText().strip();
            if (!variable.matches("[A-Za-z_][A-Za-z0-9_]*") || "Position".equalsIgnoreCase(variable)
                    || "ScreenPosition".equalsIgnoreCase(variable) || "Depth".equalsIgnoreCase(variable) || interpolatorState.channels().stream()
                            .anyMatch(other -> !other.id().equals(id) && other.name().equalsIgnoreCase(variable))) {
                javax.swing.JOptionPane.showMessageDialog(this, "Enter a unique shader variable name.");
                return;
            }
            configureInterpolator(id, variable, (String) type.getSelectedItem());
        }
    }

    ShaderInterpolatorState.Channel configureInterpolator(String id, String name, String type) {
        ShaderInterpolatorState.Channel old = channel(id);
        boolean sameType = old != null && old.type().equals(type);
        ShaderInterpolatorState.Channel next = new ShaderInterpolatorState.Channel(
                old == null ? UUID.randomUUID().toString() : id, name, type,
                sameType ? old.sourceNode() : null, sameType ? old.sourcePort() : null);
        editInterpolatorState(() -> {
            if (old != null && !sameType) {
                removeInterpolatorLinks(old.id(), null);
            }
            replaceChannel(next);
        });
        return next;
    }

    void bindInterpolator(String id, ShaderNodeDot source) {
        ShaderInterpolatorState.Channel old = channel(id);
        if (old == null || !old.type().equals(source.getType()) || old.sourceNode() != null
                && old.sourceNode().equals(source.getNode().getName()) && source.getText().equals(old.sourcePort())) {
            return;
        }
        editInterpolatorState(() -> {
            interpolatorState.bindings().removeIf(binding -> id.equals(binding.channelId()));
            replaceChannel(new ShaderInterpolatorState.Channel(id, old.name(), old.type(),
                    source.getNode().getName(), source.getText()));
            for (Connection connection : connections) {
                if (connection instanceof ShaderGraphConnection route
                        && id.equals(route.visibleSource().channelId())
                        && connection.getMapping() instanceof InputMappingBlock mapping) {
                    route.retargetLogicalSource(source);
                    mapping.setRightVar(source.getText());
                    mapping.setRightNameSpace(source.getNode().getName());
                    recordInterpolatorBinding(route);
                }
            }
        });
    }

    void disconnectInterpolator(String id) {
        ShaderInterpolatorState.Channel old = channel(id);
        if (old != null && old.sourceNode() != null) {
            editInterpolatorState(() -> {
                removeInterpolatorLinks(id, null);
                replaceChannel(new ShaderInterpolatorState.Channel(id, old.name(), old.type(), null, null));
            });
        }
    }

    void removeInterpolator(String id) {
        editInterpolatorState(() -> {
            removeInterpolatorLinks(id, null);
            interpolatorState.channels().removeIf(channel -> channel.id().equals(id));
        });
    }

    ShaderOutputPanel createInterpolatorReader(Point location) {
        ShaderOutputPanel[] added = new ShaderOutputPanel[1];
        editInterpolatorState(() -> added[0] = addInterpolatorReader(location));
        return added[0];
    }

    private ShaderOutputPanel addInterpolatorReader(Point location) {
        ShaderInterpolatorState.Reader reader = new ShaderInterpolatorState.Reader(
                UUID.randomUUID().toString(), location.x, location.y);
        interpolatorState.readers().add(reader);
        ShaderOutputPanel panel = addInterpolatorReader(reader);
        synchronizeInterpolatorPorts();
        return panel;
    }

    private ShaderOutputPanel addInterpolatorReader(ShaderInterpolatorState.Reader reader) {
        ShaderOutputPanel panel = ShaderOutputPanel.interpolatorReader(reader.id());
        Point location = getEditorParent() == null ? new Point(reader.x(), reader.y())
                : getEditorParent().getPositionFromMetaData(panel.getKey(), reader.x(), reader.y());
        panel.setLocation(location);
        interpolatorReaders.put(reader.id(), panel);
        addStageCard(panel);
        return panel;
    }

    private void removeInterpolatorReader(ShaderOutputPanel card) {
        String id = card.readerId();
        editInterpolatorState(() -> {
            removeInterpolatorLinks(null, id);
            interpolatorState.readers().removeIf(reader -> reader.id().equals(id));
            interpolatorReaders.remove(id);
            detachStageCard(card);
        });
    }

    private void removeStageCard(ShaderOutputPanel card) {
        editInterpolatorState(() -> {
            if (card == vertexOutput) {
                for (ShaderInterpolatorState.Channel channel : new ArrayList<>(interpolatorState.channels())) {
                    removeInterpolatorLinks(channel.id(), null);
                    replaceChannel(new ShaderInterpolatorState.Channel(
                            channel.id(), channel.name(), channel.type(), null, null));
                }
            }
            for (Connection connection : new ArrayList<>(connections)) {
                if (connection.getStart().getNode() == card || connection.getEnd().getNode() == card) {
                    removeSelectedConnection(connection);
                }
            }
            interpolatorState.hiddenCards().add(card.getKey());
            detachStageCard(card);
        });
    }

    private void detachStageCard(ShaderOutputPanel card) {
        if (card == vertexOutput) {
            vertexOutput = null;
        }
        if (card == fragmentOutput) {
            fragmentOutput = null;
        }
        if (card == vertexGlobalReads) {
            vertexGlobalReads = null;
        }
        if (card == fragmentGlobalReads) {
            fragmentGlobalReads = null;
        }
        stageCards.remove(card);
        selectedItems.remove(card);
        card.removeComponentListener(this);
        remove(card);
        card.cleanup();
        updateOutputMenu();
        revalidate();
    }

    private void removeInterpolatorLinks(String channelId, String readerId) {
        for (Connection connection : new ArrayList<>(connections)) {
            if (connection instanceof ShaderGraphConnection route) {
                ShaderNodeDot visual = route.visibleSource();
                if (visual.readerId() != null && (channelId == null || channelId.equals(visual.channelId()))
                        && (readerId == null || readerId.equals(visual.readerId()))) {
                    super.removeSelectedConnection(connection);
                }
            }
        }
        interpolatorState.bindings().removeIf(binding ->
                (channelId == null || channelId.equals(binding.channelId()))
                        && (readerId == null || readerId.equals(binding.readerId())));
    }

    private void editInterpolatorState(Runnable mutation) {
        Runnable update = () -> {
            mutation.run();
            synchronizeInterpolatorPorts();
            persistInterpolatorLayout(true);
        };
        if (getEditorParent() instanceof MatDefEditorlElement editor) {
            editor.runInterpolatorEdit(update);
        } else {
            update.run();
        }
    }

    private void replaceChannel(ShaderInterpolatorState.Channel next) {
        List<ShaderInterpolatorState.Channel> channels = interpolatorState.channels();
        for (int index = 0; index < channels.size(); index++) {
            if (channels.get(index).id().equals(next.id())) {
                channels.set(index, next);
                return;
            }
        }
        channels.add(next);
    }

    private ShaderInterpolatorState.Channel channel(String id) {
        if (id != null) {
            for (ShaderInterpolatorState.Channel value : interpolatorState.channels()) {
                if (id.equals(value.id())) {
                    return value;
                }
            }
        }
        return null;
    }

    private ShaderInterpolatorState.Channel channelForSource(ShaderNodeDot source) {
        for (ShaderInterpolatorState.Channel channel : interpolatorState.channels()) {
            if (source.getNode().getName().equals(channel.sourceNode()) && source.getText().equals(channel.sourcePort())) {
                return channel;
            }
        }
        String name = uniqueInterpolatorName(source.getText());
        ShaderInterpolatorState.Channel channel = new ShaderInterpolatorState.Channel(
                UUID.randomUUID().toString(), name, source.getType(), source.getNode().getName(), source.getText());
        interpolatorState.channels().add(channel);
        synchronizeInterpolatorPorts();
        return channel;
    }

    ShaderNodeDot resolveInterpolatorSource(ShaderInterpolatorState.Channel channel) {
        if (channel.sourceNode() != null) {
            NodePanel node = getNodePanel(getCurrentTechniqueName() + "/" + channel.sourceNode());
            if (node instanceof ShaderNodePanel shaderNode && shaderNode.getType() == NodeType.Vertex
                    && node.getOutputConnectPoint(channel.sourcePort()) instanceof ShaderNodeDot dot
                    && channel.type().equals(dot.getType())) {
                return dot;
            }
        }
        return null;
    }

    String interpolatorExpression(String channelId) {
        if (ShaderInterpolatorState.POSITION_ID.equals(channelId)) {
            return "gl_FragCoord";
        }
        return ShaderInterpolatorState.DEPTH_ID.equals(channelId) ? "gl_FragCoord.z" : null;
    }

    private void synchronizeInterpolatorPorts() {
        for (ShaderNodeDot former : interpolatorProviders.values()) {
            former.setInterpolatorConnected(false);
        }
        interpolatorProviders.clear();
        for (ShaderInterpolatorState.Channel channel : interpolatorState.channels()) {
            ShaderNodeDot provider = resolveInterpolatorSource(channel);
            if (provider != null) {
                provider.setInterpolatorConnected(true);
                interpolatorProviders.put(channel.id(), provider);
            }
        }
        if (vertexOutput != null) {
            vertexOutput.synchronizeChannels(interpolatorState.channels());
        }
        List<ShaderInterpolatorState.Channel> visible = new ArrayList<>();
        visible.add(new ShaderInterpolatorState.Channel(ShaderInterpolatorState.POSITION_ID, "ScreenPosition", "vec4", null, null));
        visible.add(new ShaderInterpolatorState.Channel(ShaderInterpolatorState.DEPTH_ID, "Depth", "float", null, null));
        visible.addAll(interpolatorState.channels());
        for (ShaderOutputPanel reader : interpolatorReaders.values()) {
            reader.synchronizeChannels(visible);
            for (ShaderInterpolatorState.Channel channel : visible) {
                reader.channelPort(channel.id()).setInterpolatorConnected(connections.stream()
                        .anyMatch(connection -> connection instanceof ShaderGraphConnection route
                                && route.visibleSource() == reader.channelPort(channel.id())));
            }
        }
        refreshConnectionRoutes();
        fixSize();
    }

    void loadInterpolatorLayout(String encoded) {
        interpolatorState = ShaderInterpolatorState.decode(encoded);
        if (encoded.indexOf('\t') >= 0) {
            readLegacyInterpolatorLayout(encoded);
        }
        for (ShaderOutputPanel card : new ArrayList<>(stageCards)) {
            if (interpolatorState.hiddenCards().contains(card.getKey())) {
                detachStageCard(card);
            }
        }
        for (ShaderInterpolatorState.Reader reader : interpolatorState.readers()) {
            addInterpolatorReader(reader);
        }
        synchronizeInterpolatorPorts();
    }

    private void readLegacyInterpolatorLayout(String encoded) {
        for (String line : encoded.lines().toList()) {
            String[] fields = line.split("\\t", -1);
            if (fields.length != 3) {
                continue;
            }
            NodePanel node = getNodePanel(getCurrentTechniqueName() + "/" + fields[0]);
            if (!(node instanceof ShaderNodePanel shaderNode) || shaderNode.getType() != NodeType.Vertex
                    || !(node.getOutputConnectPoint(fields[1]) instanceof ShaderNodeDot source)
                    || !ShaderInterpolatorState.TYPES.contains(source.getType())) {
                continue;
            }
            try {
                String alias = new String(java.util.Base64.getUrlDecoder().decode(fields[2]),
                        java.nio.charset.StandardCharsets.UTF_8);
                String name = uniqueInterpolatorName(alias.isBlank() ? fields[1] : alias);
                interpolatorState.channels().add(new ShaderInterpolatorState.Channel(
                        UUID.randomUUID().toString(), name, source.getType(), fields[0], fields[1]));
            } catch (IllegalArgumentException ex) {
                Logger.getLogger(ShaderNodeDiagram.class.getName()).log(Level.FINE, "Invalid old interpolator layout", ex);
            }
        }
    }

    private String uniqueInterpolatorName(String value) {
        String name = value.replaceAll("[^a-zA-Z0-9_]", "_");
        if (!name.matches("[A-Za-z_].*") || "Position".equalsIgnoreCase(name) || "ScreenPosition".equalsIgnoreCase(name) || "Depth".equalsIgnoreCase(name)) {
            name = "varying_" + name;
        }
        String candidate = name;
        int suffix = 2;
        while (interpolatorNameExists(candidate)) {
            candidate = name + suffix++;
        }
        return candidate;
    }

    private boolean interpolatorNameExists(String name) {
        return interpolatorState.channels().stream().anyMatch(channel -> channel.name().equalsIgnoreCase(name));
    }

    String interpolatorLayout() {
        List<ShaderInterpolatorState.Reader> readers = interpolatorState.readers();
        for (int index = 0; index < readers.size(); index++) {
            ShaderInterpolatorState.Reader item = readers.get(index);
            ShaderOutputPanel panel = interpolatorReaders.get(item.id());
            if (panel != null) {
                readers.set(index, new ShaderInterpolatorState.Reader(item.id(), panel.getX(), panel.getY()));
            }
        }
        return interpolatorState.encode();
    }

    void persistInterpolatorLayout(boolean undoable) {
        if (getEditorParent() instanceof MatDefEditorlElement editor) {
            editor.saveInterpolatorLayout(interpolatorLayout(), undoable);
        }
    }


    private List<ShaderOutputPanel> stageOutputs() {
        if (vertexOutput == null) {
            return fragmentOutput == null ? List.of() : List.of(fragmentOutput);
        }
        return fragmentOutput == null ? List.of(vertexOutput) : List.of(vertexOutput, fragmentOutput);
    }

    ShaderNodeDot findGlobalPort(Shader.ShaderType stage, String name, boolean input) {
        boolean vertex = stage == Shader.ShaderType.Vertex;
        if (input) {
            ShaderOutputPanel output = vertex ? vertexOutput : fragmentOutput;
            return output == null ? null : output.globalPort(name, true);
        }
        // J3MD Global reads remain mutable stage state. Keep them distinct
        // from clip-position/color writes and from VS-to-FS interpolators.
        ShaderOutputPanel reader = vertex ? vertexGlobalReads : fragmentGlobalReads;
        if (reader == null) {
            reader = ShaderOutputPanel.globalReader(stage);
            int defaultY = vertex ? 105 : 305;
            Point position = getEditorParent() == null ? new Point(20, defaultY)
                    : getEditorParent().getPositionFromMetaData(reader.getKey(), 20, defaultY);
            reader.setLocation(position);
            addStageCard(reader);
            if (vertex) {
                vertexGlobalReads = reader;
            } else {
                fragmentGlobalReads = reader;
            }
        }
        reader.addGlobal(new ShaderNodeVariable("vec4", name));
        return reader.globalPort(name, false);
    }

    /** Adds a view of the stage's mutable Global state without declaring a varying. */
    void showGlobalReads(Shader.ShaderType stage, Point location) {
        if (getCurrentTechniqueName() == null) {
            return;
        }
        String name = stage == Shader.ShaderType.Vertex ? "position" : "color";
        ShaderOutputPanel reader = (ShaderOutputPanel) findGlobalPort(stage, name, false).getNode();
        reader.setLocation(location);
        if (getEditorParent() != null) {
            getEditorParent().savePositionToMetaData(reader.getKey(), reader.getX(), reader.getY());
        }
        fixSize();
    }

    void saveMovedPositions(boolean outputsOnly) {
        for (Selectable selected : selectedItems) {
            boolean isSaveable = selected instanceof ShaderOutputPanel
                    || !outputsOnly && selected instanceof ShaderNodePanel;
            if (isSaveable && selected instanceof DraggablePanel panel
                    && !panel.getDragStartLocation().equals(panel.getLocation())) {
                getEditorParent().savePositionToMetaData(selected.getKey(), panel.getX(), panel.getY());
            }
        }
    }

    private void createCommentFromSelection() {
        java.awt.Rectangle bounds = null;
        for (Selectable selected : selectedItems) {
            if (selected instanceof NodePanel || selected instanceof ShaderOutputPanel) {
                java.awt.Rectangle nodeBounds = ((DraggablePanel) selected).getBounds();
                bounds = bounds == null ? new java.awt.Rectangle(nodeBounds) : bounds.union(nodeBounds);
            }
        }
        if (bounds == null) {
            return;
        }
        bounds.grow(22, 32);
        bounds.x = Math.max(0, bounds.x);
        bounds.y = Math.max(0, bounds.y);
        String id = Long.toString(System.currentTimeMillis(), 36) + "-" + commentSequence++;
        String text = ShaderEditorMessages.text("ShaderNodeDiagram.comment.defaultText");
        ShaderCommentPanel comment = new ShaderCommentPanel(id, text, bounds);
        addComment(comment);
        selectComment(comment, false);
        persistComments();
    }

    private void addComment(ShaderCommentPanel comment) {
        comments.add(comment);
        comment.setDiagram(this);
        add(comment);
        setComponentZOrder(comment, getComponentCount() - 1);
        comment.revalidate();
    }

    public void selectComment(ShaderCommentPanel comment, boolean multi) {
        if (!multi) {
            selectedItems.clear();
        }
        if (!selectedItems.contains(comment)) {
            selectedItems.add(comment);
        }
        // Contained nodes move with their comment but must be selected separately for deletion.
        comment.requestFocusInWindow();
        repaint();
    }

    public void loadComments(String encoded) {
        selectedItems.removeAll(comments);
        for (ShaderCommentPanel comment : comments) {
            remove(comment);
        }
        comments.clear();
        for (ShaderCommentPanel comment : ShaderCommentPanel.decodeComments(encoded)) {
            addComment(comment);
        }
        revalidate();
        repaint();
    }

    public void persistComments() {
        persistComments(java.util.Map.of(), java.util.Map.of());
    }

    void persistComments(java.util.Map<String, Point> before, java.util.Map<String, Point> after) {
        if (parent instanceof MatDefEditorlElement editor) {
            editor.saveCommentsToMetaData(ShaderCommentPanel.encodeComments(comments), before, after);
        }
    }

    void restoreLayoutPosition(String key, Point position) {
        Selectable panel = getNodePanel(key);
        if (panel == null) {
            panel = trySelect(key);
        }
        if (panel instanceof DraggablePanel draggable) {
            draggable.setLocation(position);
        }
    }

    /**
     * Deletes the current graph selection after one confirmation. Text fields
     * retain their normal Delete action while editing names or parameter values.
     * <p>第一步：点击节点或框选多个节点。第二步：按 Delete 并确认删除。
     * 插值读取节点的删除只移除该视图和它的连线，保留共享插值声明。</p>
     */
    public void deleteSelectedItems() {
        java.awt.Component focusOwner = java.awt.KeyboardFocusManager
                .getCurrentKeyboardFocusManager().getFocusOwner();
        if (!selectedItems.isEmpty() && !(focusOwner instanceof javax.swing.text.JTextComponent)) {
            super.removeSelected();
            requestFocusInWindow();
            fixSize();
        }
    }

    @Override
    protected void removeCustomSelectable(Selectable selectable) {
        if (selectable instanceof ShaderOutputPanel card) {
            if (card.readerId() != null) {
                removeInterpolatorReader(card);
            } else {
                removeStageCard(card);
            }
        } else if (selectable instanceof ShaderCommentPanel) {
            ShaderCommentPanel comment = (ShaderCommentPanel) selectable;
            comments.remove(comment);
            remove(comment);
            persistComments();
        }
    }

    private String fixNodeName(String name) {
        return fixNodeName(name, 0);
    }

    private String fixNodeName(String name, int count) {
        String candidate = name + (count == 0 ? "" : count);
        for (NodePanel nodePanel : nodes) {
            if (candidate.equals(nodePanel.getName())) {
                return fixNodeName(name, count + 1);
            }
        }
        // Keep names held by deleted constants available to Undo only.
        if (getEditorParent() instanceof MatDefEditorlElement editor
                && !editor.getConstantDisplayName(currentTechniqueName, candidate).isEmpty()) {
            return fixNodeName(name, count + 1);
        }
        return candidate;
    }

    public void addNodesFromDefs(List<ShaderNodeDefinition> defList, String path, Point clickPosition) throws java.io.IOException {
        MatDefEditorlElement editor = (MatDefEditorlElement) getEditorParent();
        int i = 0;
        for (ShaderNodeDefinition def : defList) {
            ShaderNodeBlock sn = new ShaderNodeBlock(def, path);
            sn.setName(fixNodeName(sn.getName()));
            Point position = new Point(clickPosition.x + i * 150, clickPosition.y);
            i++;
            if (com.jme3.gde.materialdefinition.utils.ShaderNodeMathAssets.isStaticSwitchTemplate(def, path)) {
                editor.addStaticSwitch(sn, def, position);
            } else {
                editor.prepareBuiltinInputs(sn, def);
                addPreparedShaderNode(sn, def, position);
            }
        }
        repaint();
    }

    void addPreparedShaderNode(ShaderNodeBlock node, ShaderNodeDefinition definition, Point position) {
        ShaderNodePanel panel = new ShaderNodePanel(node, definition);
        addNode(panel);
        panel.setLocation(position);
        panel.revalidate();
        ((MatDefEditorlElement) getEditorParent()).notifyAddNode(node, definition);
    }

    /**
     * 第一步：右键参数节点，选择 Add Parameter Reference。
     * 第二步：将新引用连到附近的着色器节点。所有引用使用同一个材质参数。
     * 第三步：删除引用只移除该视图和它的连线。
     */
    ShaderNodePanel duplicateParameterView(ShaderNodePanel source, Point point) {
        String name = source.materialParameterName();
        if (name == null) {
            throw new IllegalArgumentException("Only a material parameter can have reference views");
        }
        String id = UUID.randomUUID().toString();
        ShaderNodePanel copy = source.parameterCopy(id);
        editParameterViews(() -> {
            parameterViews.references().put(id, name);
            addParameterPanel(copy, point);
            if (parent != null) {
                parent.savePositionToMetaData(copy.getKey(), copy.getX(), copy.getY());
            }
        });
        return copy;
    }

    void loadParameterLayout(String encoded) {
        parameterViews = ShaderParameterViewState.decode(encoded);
        for (Map.Entry<String, String> reference : parameterViews.references().entrySet()) {
            if (getNodePanel(ShaderNodePanel.materialParameterKey(reference.getValue(), reference.getKey())) != null) {
                continue;
            }
            NodePanel canonical = getNodePanel(ShaderNodePanel.materialParameterKey(reference.getValue(), null));
            if (canonical instanceof ShaderNodePanel panel) {
                ShaderNodePanel copy = panel.parameterCopy(reference.getKey());
                Point offset = new Point(panel.getX() + panel.getWidth() + 35, panel.getY() + 25);
                Point position = parent == null ? offset : parent.getPositionFromMetaData(copy.getKey(), offset.x, offset.y);
                addParameterPanel(copy, position);
            }
        }
        for (String name : parameterViews.hidden()) {
            NodePanel node = getNodePanel(ShaderNodePanel.materialParameterKey(name, null));
            if (node != null) {
                nodes.remove(node);
                selectedItems.remove(node);
                node.cleanup();
                remove(node);
            }
        }
        fixSize();
    }

    String parameterLayout() {
        return parameterViews.encode();
    }

    void synchronizeParameterValue(String name, String value) {
        for (ShaderNodePanel panel : parameterPanels(name)) {
            panel.synchronizeParameterValue(value);
        }
        if (getEditorParent() instanceof MatDefEditorlElement editor) {
            for (NodePanel node : nodes) {
                if (node instanceof ShaderNodePanel panel) {
                    panel.refreshStaticSwitch(editor);
                }
            }
        }
    }

    private List<ShaderNodePanel> parameterPanels(String name) {
        return nodes.stream().filter(ShaderNodePanel.class::isInstance).map(ShaderNodePanel.class::cast)
                .filter(panel -> name.equals(panel.materialParameterName())).toList();
    }

    private void addParameterPanel(ShaderNodePanel panel, Point point) {
        addNode(panel);
        panel.setLocation(Math.max(0, point.x), Math.max(0, point.y));
        panel.revalidate();
        fixSize();
        repaint();
    }

    private void removeParameterView(ShaderNodePanel panel) {
        String reference = panel.parameterReferenceId();
        if (reference == null) {
            parameterViews.hidden().add(panel.materialParameterName());
        } else {
            parameterViews.removeReference(reference);
        }
        super.removeNode(panel);
        selectedItems.remove(panel);
        fixSize();
    }

    void removeMaterialParameter(String name) {
        if (parent instanceof MatDefEditorlElement editor && javax.swing.JOptionPane.showConfirmDialog(dialogAnchor(),
                "Remove " + name + " and all of its shader connections?", "Remove Material Parameter",
                javax.swing.JOptionPane.OK_CANCEL_OPTION) == javax.swing.JOptionPane.OK_OPTION) {
            editParameterViews(() -> {
                for (ShaderNodePanel panel : parameterPanels(name)) {
                    removeParameterView(panel);
                }
                parameterViews.hidden().remove(name);
                editor.removeMaterialParameter(name);
            });
        }
    }

    private void chooseParameterReference() {
        if (!(parent instanceof MatDefEditorlElement editor)) {
            return;
        }
        List<String> parameters = editor.materialParameterNames();
        if (parameters.isEmpty()) {
            javax.swing.JOptionPane.showMessageDialog(this, "Create a material parameter first.");
            return;
        }
        Object selected = javax.swing.JOptionPane.showInputDialog(dialogAnchor(), "Material parameter",
                "Add Parameter Reference", javax.swing.JOptionPane.PLAIN_MESSAGE, null,
                parameters.toArray(String[]::new), parameters.getFirst());
        if (selected instanceof String name) {
            ShaderNodePanel prototype = parameterPanels(name).stream().findFirst().orElse(null);
            if (prototype == null) {
                prototype = editor.createParameterPanel(name, null);
            }
            if (prototype != null) {
                ShaderNodePanel source = prototype;
                duplicateParameterView(source, clickLoc);
                if (source.getParent() == null) {
                    source.cleanup();
                }
            }
        }
    }

    private void editParameterViews(Runnable mutation) {
        if (parent instanceof MatDefEditorlElement editor) {
            editor.runParameterEdit(() -> {
                mutation.run();
                editor.saveParameterLayout(parameterLayout());
            });
        } else {
            mutation.run();
        }
    }

    void updateParameterBindingKey(ShaderGraphConnection connection, String previous) {
        if (!previous.equals(connection.getKey()) && connection.visibleSource().getNode() instanceof ShaderNodePanel panel
                && panel.parameterReferenceId() != null) {
            parameterViews.removeBinding(previous);
            parameterViews.bind(connection.getKey(), panel.parameterReferenceId());
            if (parent instanceof MatDefEditorlElement editor) {
                editor.saveParameterLayout(parameterLayout());
            }
        }
    }

    public void addMatParam(String type, String name, Point point) {
        String fixedType = type;
        if (type.equals("Color")) {
            fixedType = "Vector4";
        }
        MatDefEditorlElement editor = (MatDefEditorlElement) getEditorParent();
        ShaderNodeVariable param = new ShaderNodeVariable(VarType.valueOf(fixedType).getGlslType(), name);
        NodePanel np = new ShaderNodePanel(param, NodeType.MatParam, editor.getAssetManager(), type.equals("Color"));
        addNode(np);
        np.setLocation(point.x, point.y);
        np.revalidate();
        repaint();
        ((MatDefEditorlElement)getEditorParent()).notifyAddMapParam(type, name);
    }

    public void addWorldParam(UniformBinding binding, Point point) {
        ShaderNodeVariable param = new ShaderNodeVariable(binding.getGlslType(), binding.name());
        NodePanel np = new ShaderNodePanel(param, NodeType.WorldParam);
        addNode(np);
        np.setLocation(point.x, point.y);
        np.revalidate();
        repaint();
        ((MatDefEditorlElement)getEditorParent()).notifyAddWorldParam(binding.name());
    }

    public void addAttribute(String name, String type, Point point) {
        ShaderNodeVariable param = new ShaderNodeVariable(MaterialUtils.attributeType(name, type), "Attr", name);
        NodePanel np = new ShaderNodePanel(param, NodeType.Attribute);
        addNode(np);
        np.setLocation(point.x, point.y);
        np.revalidate();
        repaint();
    }

    @Override
    public String makeKeyForConnection(Connection con, Object obj) {
        return MaterialUtils.makeKey((MappingBlock)obj, currentTechniqueName);
    }

    @Override
    protected Selectable trySelect(String key) {
        for (ShaderOutputPanel output : stageCards) {
            if (output.getKey().equals(key)) {
                return output;
            }
        }
        for (ShaderCommentPanel comment : comments) {
            if (comment.getKey().equals(key)) {
                return comment;
            }
        }
        return null;
    }

    @Override
    public void clear() {
        panelDrag.cancel();
        livePreviewTimer.stop();
        previewReady = false;
        if (getViewport() != null) {
            getViewport().removeChangeListener(backDrop);
        }
        for (NodePanel node : nodes) {
            node.cleanup();
        }
        for (ShaderOutputPanel output : stageOutputs()) {
            output.cleanup();
        }
        super.clear();
        vertexOutput = null;
        fragmentOutput = null;
        deferredTechnique = false;
        vertexGlobalReads = null;
        fragmentGlobalReads = null;
        stageCards.clear();
        interpolatorState = new ShaderInterpolatorState();
        parameterViews = new ShaderParameterViewState();
        interpolatorReaders.clear();
        interpolatorProviders.clear();
        connectionPointer = null;
        marqueeOrigin = null;
        marqueeBounds = null;
        comments.clear();
    }

    public void cleanup() {
        previewDisposed = true;
        previewReady = false;
        livePreviewTimer.stop();
        if (getViewport() != null) {
            getViewport().removeChangeListener(backDrop);
        }
        for (NodePanel node : nodes) {
            node.cleanup();
        }
        for (ShaderOutputPanel output : stageOutputs()) {
            output.cleanup();
        }
        backDrop.cleanup();
    }

    boolean reopenPreviews() {
        if (!previewDisposed) {
            return false;
        }
        previewDisposed = false;
        backDrop = new BackdropPanel();
        return true;
    }

    java.awt.Component dialogAnchor() {
        javax.swing.JViewport viewport = getViewport();
        return viewport != null && viewport.isShowing() ? viewport : this;
    }

    /**
     * 第一步：通过画布菜单或搜索添加材质参数。
     * 第二步：在编辑器可见区域中央填写参数。确认后节点仍放在原点击位置。
     */
    void showMaterialParameterDialog(Point position, String selectedType) {
        java.awt.Component anchor = dialogAnchor();
        AddMaterialParameterDialog dialog = new AddMaterialParameterDialog(
                javax.swing.JOptionPane.getFrameForComponent(anchor), true, this, new Point(position), selectedType);
        dialog.setLocationRelativeTo(anchor);
        dialog.setVisible(true);
    }

    @Override
    protected void createPopupMenu() {
        super.createPopupMenu();
        JMenuItem nodeItem = createMenuItem("Node", Icons.node);
        nodeItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                AddNodeDialog d = new AddNodeDialog(null, true,
                        ((MatDefEditorlElement)parent).obj.getLookup()
                            .lookup(ProjectAssetManager.class),
                    ShaderNodeDiagram.this, clickLoc);
                d.setLocationRelativeTo(dialogAnchor());
                d.setVisible(true);
            }
        });

        contextMenu.add(nodeItem);
        ShaderConstantMenu.install(this, contextMenu, () -> new Point(clickLoc));
        contextMenu.add(createSeparator());
        JMenuItem matParamItem = createMenuItem("Material Parameter", Icons.mat);
        matParamItem.addActionListener(event -> showMaterialParameterDialog(clickLoc, null));
        contextMenu.add(matParamItem);
        JMenuItem parameterReference = createMenuItem("Add Parameter Reference", Icons.mat);
        parameterReference.addActionListener(event -> chooseParameterReference());
        contextMenu.add(parameterReference);
        JMenuItem worldParamItem = createMenuItem("World Parameter", Icons.world);
        worldParamItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                AddWorldParameterDialog d = new AddWorldParameterDialog(null, true, ShaderNodeDiagram.this, clickLoc);
                d.setLocationRelativeTo(dialogAnchor());
                d.setVisible(true);
            }
        });
        contextMenu.add(worldParamItem);
        JMenuItem attributeItem = createMenuItem("Attribute", Icons.attrib);
        attributeItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                AddAttributeDialog d = new AddAttributeDialog(null, true, ShaderNodeDiagram.this, clickLoc);
                d.setLocationRelativeTo(dialogAnchor());
                d.setVisible(true);
            }
        });
        contextMenu.add(attributeItem);
        contextMenu.add(createSeparator());
        JMenuItem interpolatorItem = createMenuItem(ShaderOutputPanel.INTERPOLATOR_READER_TITLE, Icons.frag);
        interpolatorItem.putClientProperty("shader.search.aliases", "VsToPsInterpolator PS FS fragment varying");
        interpolatorItem.addActionListener(event -> createInterpolatorReader(clickLoc));
        contextMenu.add(interpolatorItem);
        JMenuItem vertexReads = createMenuItem("VSGlobalReads", Icons.vert);
        vertexReads.putClientProperty("shader.search.aliases",
                "VS vertex global reads stage Global.position clip space position mesh local inPosition difference");
        vertexReads.addActionListener(event -> showGlobalReads(Shader.ShaderType.Vertex, clickLoc));
        contextMenu.add(vertexReads);
        JMenuItem fragmentReads = createMenuItem("FSGlobalReads", Icons.frag);
        fragmentReads.putClientProperty("shader.search.aliases", "FS PS pixel fragment global reads stage");
        fragmentReads.addActionListener(event -> showGlobalReads(Shader.ShaderType.Fragment, clickLoc));
        contextMenu.add(fragmentReads);
        JMenuItem deferredItem = createMenuItem("Create PBR GBuffer", Icons.output);
        deferredItem.addActionListener(event -> {
            if (getEditorParent() instanceof MatDefEditorlElement editor) {
                editor.createPbrGBuffer();
            }
        });
        contextMenu.add(deferredItem);
        contextMenu.add(createSeparator());
        vertexOutputItem = createMenuItem(ShaderOutputPanel.VERTEX_OUTPUT_TITLE, Icons.vert);
        vertexOutputItem.addActionListener(event -> addStageOutput(Shader.ShaderType.Vertex, clickLoc));
        contextMenu.add(vertexOutputItem);
        pixelOutputItem = createMenuItem(ShaderOutputPanel.PIXEL_OUTPUT_TITLE, Icons.frag);
        pixelOutputItem.putClientProperty("shader.search.aliases", "PixelShaderOutput pixel shader PS FS fragment output");
        pixelOutputItem.addActionListener(event -> addStageOutput(Shader.ShaderType.Fragment, clickLoc));
        contextMenu.add(pixelOutputItem);
        gBufferOutputItem = createMenuItem("GBufferOutput", Icons.frag);
        gBufferOutputItem.addActionListener(event -> {
            if (getEditorParent() instanceof MatDefEditorlElement editor) {
                editor.addGBufferOutput(clickLoc, false);
            }
        });
        contextMenu.add(gBufferOutputItem);
        gBufferNormalItem = createMenuItem(GBufferOutputNode.WORLD_NORMAL, Icons.frag);
        gBufferNormalItem.setToolTipText("Write a world normal to gbuffer1.xyz and a separate value to .w. "
                + "Declare GBufferNormal WorldSpace on compatible custom materials for post-processing.");
        gBufferNormalItem.putClientProperty("shader.search.aliases", "world normal FS fragment GBuffer RT1");
        gBufferNormalItem.addActionListener(event -> {
            if (getEditorParent() instanceof MatDefEditorlElement editor) {
                editor.addGBufferOutput(clickLoc, true);
            }
        });
        contextMenu.add(gBufferNormalItem);
        contextMenu.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
                updateOutputMenu();
                vertexReads.setEnabled(getCurrentTechniqueName() != null);
                fragmentReads.setEnabled(getCurrentTechniqueName() != null);
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent event) {
            }
        });
        outputColorItem = createMenuItem("Output color", Icons.output);
        contextMenu.add(outputColorItem);
        outputColorItem.addActionListener(event -> {
            if (fragmentOutput != null) {
                fragmentOutput.addColorOutput();
                fixSize();
            }
        });
        ShaderAddSearch.install(this, contextMenu, () -> new Point(clickLoc));
    }

    @Override
    protected int calcMaxWidth() {
        int maxWidth = 0;
        for (Connection connection : connections) {
            maxWidth = Math.max(maxWidth, connection.getX() + connection.getWidth() + 20);
        }
        for (ShaderOutputPanel output : stageCards) {
            int width = output.getLocation().x + output.getWidth();
            maxWidth = Math.max(maxWidth, width);
        }
        for (ShaderCommentPanel comment : comments) {
            maxWidth = Math.max(maxWidth, comment.getX() + comment.getWidth() + 80);
        }
        return maxWidth;
    }

    @Override
    protected int calcMaxHeight() {
        int maxHeight = 0;
        for (Connection connection : connections) {
            maxHeight = Math.max(maxHeight, connection.getY() + connection.getHeight() + 20);
        }
        for (ShaderOutputPanel output : stageCards) {
            int height = output.getLocation().y + output.getHeight() + 80;
            maxHeight = Math.max(maxHeight, height);
        }
        for (ShaderCommentPanel comment : comments) {
            maxHeight = Math.max(maxHeight, comment.getY() + comment.getHeight() + 80);
        }
        return maxHeight;
    }

    /**
     * Places the loose graph from inputs through vertex and fragment stages.
     * Existing comment groups retain their contents and position.
     *
     * <p>第一步：用 C 将要保留的局部节点布局放进备注框。
     * 第二步：点击 Auto Layout，其余节点会绕开备注框重新排列。</p>
     */
    @Override
    public void autoLayout() {
        List<Rectangle> commentBounds = comments.stream().map(ShaderCommentPanel::getBounds).toList();
        List<Rectangle> occupied = new ArrayList<>(commentBounds);
        List<DraggablePanel> inputs = new ArrayList<>();
        for (NodePanel node : nodes) {
            if (node instanceof ShaderNodePanel shaderNode
                    && shaderNode.getType() != NodeType.Vertex && shaderNode.getType() != NodeType.Fragment) {
                inputs.add(node);
            }
        }
        for (ShaderOutputPanel card : stageCards) {
            if (card != vertexOutput && card != fragmentOutput && card.readerId() == null) {
                inputs.add(card);
            }
        }
        int nextInputY = 90;
        int stageX = 200;
        for (DraggablePanel input : inputs) {
            positionForLayout(input, 25, nextInputY, commentBounds, occupied);
            nextInputY = Math.max(nextInputY, input.getY() + input.getHeight() + 24);
            stageX = Math.max(stageX, input.getX() + input.getWidth() + 70);
        }
        for (NodeType stage : List.of(NodeType.Vertex, NodeType.Fragment)) {
            if (stage == NodeType.Fragment) {
                int readerY = 120;
                int readerX = stageX;
                for (ShaderOutputPanel reader : interpolatorReaders.values()) {
                    positionForLayout(reader, readerX, readerY, commentBounds, occupied);
                    readerY = Math.max(readerY, reader.getY() + reader.getHeight() + 40);
                    stageX = Math.max(stageX, reader.getX() + reader.getWidth() + 70);
                }
            }
            for (NodePanel node : nodes) {
                if (node instanceof ShaderNodePanel shaderNode && shaderNode.getType() == stage) {
                    positionForLayout(node, stageX, 120, commentBounds, occupied);
                    stageX = Math.max(stageX, node.getX() + node.getWidth() + 70);
                }
            }
            ShaderOutputPanel output = stage == NodeType.Vertex ? vertexOutput : fragmentOutput;
            if (output != null) {
                positionForLayout(output, stageX, 120, commentBounds, occupied);
                stageX = Math.max(stageX, output.getX() + output.getWidth() + 70);
            }
        }
        refreshConnectionRoutes();
        fixSize();
        persistInterpolatorLayout(false);
    }

    private void positionForLayout(DraggablePanel panel, int x, int y, List<Rectangle> commentBounds,
            List<Rectangle> occupied) {
        if (commentBounds.stream().anyMatch(comment -> comment.contains(panel.getBounds()))) {
            return;
        }
        Rectangle candidate = new Rectangle(x, y, panel.getWidth(), panel.getHeight());
        boolean moved;
        do {
            moved = false;
            for (Rectangle obstacle : occupied) {
                if (candidate.intersects(obstacle)) {
                    candidate.x = obstacle.x + obstacle.width + 30;
                    moved = true;
                }
            }
        } while (moved);
        panel.setLocation(candidate.x, candidate.y);
        occupied.add(candidate);
        if (panel instanceof Selectable selectable && getEditorParent() != null) {
            getEditorParent().savePositionToMetaData(selectable.getKey(), candidate.x, candidate.y);
        }
    }

    /**
     * Controls cached preview refreshes on the EDT; enabled by default.
     * 第一步：连接 Time 到周期函数（如 Fract 或 Sin）后连接颜色输出。
     * 第二步：使用工具栏的 Live preview 暂停或继续预览；隐藏、清空和关闭编辑器时停止刷新。
     * This only redraws existing materials. It does not change shader source,
     * mark the graph dirty, or change the J3M editor/main scene render loop.
     */
    @Override
    public void toggleUpdateThread(boolean on) {
        liveUpdates = on;
        updateLivePreviewTimer();
    }

    private void updateLivePreviewTimer() {
        if (liveUpdates && previewReady && !previewDisposed && isShowing()) {
            livePreviewTimer.start();
        } else {
            livePreviewTimer.stop();
        }
    }

    private void refreshLivePreviews() {
        if (!liveUpdates || previewDisposed || !isShowing()) {
            updateLivePreviewTimer();
            return;
        }
        for (ShaderOutputPanel output : stageOutputs()) {
            output.refreshOnly();
        }
        if (backDrop.isShowing() && !backDrop.getRenderer().isPreviewRequested()) {
            backDrop.refreshOnly();
        }
    }

}
