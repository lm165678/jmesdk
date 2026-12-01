package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.Diagram;
import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeListener;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import javax.swing.JComponent;
import javax.swing.JLayer;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;
import javax.swing.Timer;
import javax.swing.event.CaretListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.LayerUI;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;

/**
 * Keeps graph painting, input and dirty regions in their respective coordinate spaces.
 * All component mutation runs on the EDT.
 *
 * <p>第一步：将 create(diagram) 放入编辑器滚动面板。
 * 第二步：Shift+滚轮以光标位置为中心缩放；普通滚轮按每单位 24 个逻辑像素滚动。
 * 缩放保持节点模型坐标不变，滚轮小数增量会累积保留。</p>
 */
final class ShaderGraphZoom {
    private ShaderGraphZoom() {
    }

    // The viewport clips the scaled canvas while Swing descendant bounds stay in model coordinates.
    static boolean isVisibleInViewport(JComponent component) {
        Diagram diagram = (Diagram) SwingUtilities.getAncestorOfClass(Diagram.class, component);
        JViewport viewport = diagram == null ? null : diagram.getViewport();
        if (viewport == null || diagram.getZoom() == 1.0) {
            return !component.getVisibleRect().isEmpty();
        }
        Rectangle bounds = SwingUtilities.convertRectangle(component,
                new Rectangle(0, 0, component.getWidth(), component.getHeight()), diagram);
        Point origin = SwingUtilities.convertPoint(diagram, 0, 0, viewport);
        double zoom = diagram.getZoom();
        return viewport.getVisibleRect().intersects(origin.x + bounds.x * zoom,
                origin.y + bounds.y * zoom, bounds.width * zoom, bounds.height * zoom);
    }

    static DiagramZoomLayer create(Diagram diagram) {
        DiagramZoomLayer zoom = new DiagramZoomLayer(diagram);
        zoom.setBackground(diagram.getBackground());
        @SuppressWarnings("unchecked")
        JLayer<Diagram> layer = (JLayer<Diagram>) zoom.getComponent(0);
        CanvasUI ui = new CanvasUI(zoom);
        layer.setUI(ui);
        zoom.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0) {
                ui.configureScrolling();
            }
        });
        return zoom;
    }

    /** Changes the viewport without letting a queued wheel anchor undo a drag scroll. */
    static void scrollTo(Diagram diagram, Point position) {
        JViewport viewport = diagram.getViewport();
        if (viewport == null) {
            return;
        }
        if (viewport.getView() instanceof DiagramZoomLayer zoom
                && ((JLayer<?>) zoom.getComponent(0)).getUI() instanceof CanvasUI ui) {
            ui.gestureAnchor = null;
            if (ui.pendingAnchor != null) {
                Point cursor = ui.pendingAnchor.cursor;
                ui.pendingAnchor = new CanvasUI.Anchor((position.x + cursor.x) / zoom.getZoom(),
                        (position.y + cursor.y) / zoom.getZoom(), cursor);
                ui.pendingAnchor.applied = new Point(position);
            }
        }
        viewport.setViewPosition(position);
    }

    private static final class CanvasUI extends LayerUI<Diagram> {
        private final DiagramZoomLayer zoom;
        private final ShaderGraphTooltips tooltips;
        private final Map<JComponent, Boolean> buffered = new IdentityHashMap<>();
        private final Set<Container> containers = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Map<JTextComponent, Document> documents = new IdentityHashMap<>();
        private final CaretListener caretChange = event -> invalidateCanvas();
        private final DocumentListener documentChange = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                invalidateCanvas();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                invalidateCanvas();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                invalidateCanvas();
            }
        };
        private final PropertyChangeListener visualChange = event -> {
            if ("ToolTipText".equals(event.getPropertyName())
                    && event.getSource() instanceof JComponent component) {
                suspendTooltip(component);
            }
            if (event.getSource() instanceof JTextComponent text && "document".equals(event.getPropertyName())) {
                watchDocument(text);
            }
            invalidateCanvas();
        };
        private final MouseWheelListener wheel = this::wheelMoved;
        private MouseWheelListener[] layerWheels;
        private MouseWheelListener[] glassWheels;
        private java.awt.dnd.DropTarget previousGlassDrop;
        private java.awt.dnd.DropTarget glassDrop;
        private JViewport viewport;
        private Anchor pendingAnchor;
        private Anchor gestureAnchor;
        private final ChangeListener viewportChange = event -> {
            if (pendingAnchor != null) {
                applyAnchor();
            } else if (gestureAnchor != null
                    && !viewport.getViewPosition().equals(gestureAnchor.applied)) {
                gestureAnchor = null;
            }
        };
        private boolean applyingAnchor;
        private long zoomRevision;
        private double wheelRemainder;
        private final Timer caretBlink = new Timer(500, event -> invalidateCanvas());
        private final ContainerAdapter children = new ContainerAdapter() {
            @Override
            public void componentAdded(ContainerEvent event) {
                watch(event.getChild());
                invalidateCanvas();
            }

            @Override
            public void componentRemoved(ContainerEvent event) {
                unwatch(event.getChild());
                invalidateCanvas();
            }
        };

        CanvasUI(DiagramZoomLayer zoom) {
            this.zoom = zoom;
            tooltips = new ShaderGraphTooltips(zoom);
        }

        private void suspendTooltip(JComponent component) {
            tooltips.watch(component);
        }

        @Override
        public void installUI(JComponent component) {
            super.installUI(component);
            @SuppressWarnings("unchecked")
            JLayer<Diagram> layer = (JLayer<Diagram>) component;
            watch(layer.getView());
            layerWheels = replaceWheels(layer);
            glassWheels = replaceWheels(layer.getGlassPane());
            if (!java.awt.GraphicsEnvironment.isHeadless()) {
                previousGlassDrop = layer.getGlassPane().getDropTarget();
                glassDrop = new java.awt.dnd.DropTarget(layer.getGlassPane(),
                        new ShaderGraphDropTarget(zoom, layer.getGlassPane()));
            }
            layer.setLayerEventMask(AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK
                    | AWTEvent.MOUSE_WHEEL_EVENT_MASK | AWTEvent.KEY_EVENT_MASK
                    | AWTEvent.FOCUS_EVENT_MASK | AWTEvent.INPUT_METHOD_EVENT_MASK);
        }

        @Override
        public void uninstallUI(JComponent component) {
            caretBlink.stop();
            tooltips.clear();
            JLayer<?> layer = (JLayer<?>) component;
            layer.setLayerEventMask(0);
            restoreWheels(layer, layerWheels);
            restoreWheels(layer.getGlassPane(), glassWheels);
            if (glassDrop != null && layer.getGlassPane().getDropTarget() == glassDrop) {
                layer.getGlassPane().setDropTarget(previousGlassDrop);
            }
            glassDrop = null;
            previousGlassDrop = null;
            if (viewport != null) {
                viewport.removeChangeListener(viewportChange);
                viewport = null;
            }
            pendingAnchor = null;
            gestureAnchor = null;
            unwatch(layer.getView());
            super.uninstallUI(component);
        }

        private MouseWheelListener[] replaceWheels(Component component) {
            MouseWheelListener[] previous = component.getMouseWheelListeners();
            for (MouseWheelListener listener : previous) {
                component.removeMouseWheelListener(listener);
            }
            component.addMouseWheelListener(wheel);
            return previous;
        }

        private void restoreWheels(Component component, MouseWheelListener[] previous) {
            component.removeMouseWheelListener(wheel);
            for (MouseWheelListener listener : previous) {
                component.addMouseWheelListener(listener);
            }
        }

        private JScrollPane configureScrolling() {
            JScrollPane pane = zoom.getView().getScrollPane();
            JViewport current = pane == null ? null : pane.getViewport();
            if (viewport != current) {
                if (viewport != null) {
                    viewport.removeChangeListener(viewportChange);
                }
                viewport = current;
                pendingAnchor = null;
                gestureAnchor = null;
                if (viewport != null) {
                    viewport.addChangeListener(viewportChange);
                }
            }
            if (pane != null) {
                pane.getVerticalScrollBar().setUnitIncrement(24);
                pane.getHorizontalScrollBar().setUnitIncrement(24);
                pane.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
            }
            return pane;
        }

        private void wheelMoved(MouseWheelEvent event) {
            tooltips.clear();
            JScrollPane pane = configureScrolling();
            if (event.isShiftDown()) {
                zoomAt(event, pane);
            } else if (pane != null && pane.isWheelScrollingEnabled()) {
                Anchor queuedAnchor = pendingAnchor;
                pendingAnchor = null;
                gestureAnchor = null;
                JScrollBar bar = pane.getVerticalScrollBar();
                if (!bar.isVisible()) {
                    bar = pane.getHorizontalScrollBar();
                }
                int direction = event.getPreciseWheelRotation() < 0 ? -1 : 1;
                double increment = event.getScrollType() == MouseWheelEvent.WHEEL_BLOCK_SCROLL
                        ? bar.getBlockIncrement(direction)
                        : event.getScrollAmount() * bar.getUnitIncrement(direction);
                double movement = event.getPreciseWheelRotation() * increment + wheelRemainder;
                int pixels = (int) Math.round(movement);
                wheelRemainder = movement - pixels;
                bar.setValue(bar.getValue() + pixels);
                if (queuedAnchor != null) {
                    // A normal wheel event can arrive before the shared wrapper's
                    // queued zoom callback. Protect the newer scroll position too.
                    Point position = viewport.getViewPosition();
                    Point cursor = queuedAnchor.cursor;
                    pendingAnchor = new Anchor((position.x + cursor.x) / zoom.getZoom(),
                            (position.y + cursor.y) / zoom.getZoom(), cursor);
                    pendingAnchor.applied = position;
                }
            }
            event.consume();
        }

        private void zoomAt(MouseWheelEvent event, JScrollPane pane) {
            Point canvasPoint = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), zoom);
            double oldZoom = zoom.getZoom();
            double nextZoom = Math.max(0.25, Math.min(3.0,
                    oldZoom * Math.pow(1.1, -event.getPreciseWheelRotation())));
            if (nextZoom == oldZoom) {
                return;
            }
            if (viewport == null) {
                zoom.setZoom(nextZoom, canvasPoint);
                return;
            }
            Point cursor = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), viewport);
            Point position = viewport.getViewPosition();
            if (gestureAnchor == null || !gestureAnchor.cursor.equals(cursor)
                    || !position.equals(gestureAnchor.applied)) {
                gestureAnchor = new Anchor((position.x + cursor.x) / oldZoom,
                        (position.y + cursor.y) / oldZoom, cursor);
            }
            pendingAnchor = gestureAnchor;
            long revision = ++zoomRevision;
            // The shared wrapper queues a rounded anchor update. Keep the exact
            // anchor active until that callback finishes, correcting it before paint.
            zoom.setZoom(nextZoom, canvasPoint);
            pane.doLayout();
            viewport.doLayout();
            zoom.doLayout();
            zoom.getComponent(0).doLayout();
            applyAnchor();
            SwingUtilities.invokeLater(() -> {
                if (revision == zoomRevision && pendingAnchor != null) {
                    applyAnchor();
                    pendingAnchor = null;
                }
            });
        }

        private void applyAnchor() {
            if (applyingAnchor || viewport == null || pendingAnchor == null) {
                return;
            }
            applyingAnchor = true;
            try {
                Dimension extent = viewport.getExtentSize();
                Dimension view = viewport.getViewSize();
                int x = (int) Math.round(pendingAnchor.x * zoom.getZoom()) - pendingAnchor.cursor.x;
                int y = (int) Math.round(pendingAnchor.y * zoom.getZoom()) - pendingAnchor.cursor.y;
                Point position = new Point(Math.max(0, Math.min(x, view.width - extent.width)),
                        Math.max(0, Math.min(y, view.height - extent.height)));
                pendingAnchor.applied = position;
                viewport.setViewPosition(position);
            } finally {
                applyingAnchor = false;
            }
        }

        private static final class Anchor {
            private final double x;
            private final double y;
            private final Point cursor;
            private Point applied;

            Anchor(double x, double y, Point cursor) {
                this.x = x;
                this.y = y;
                this.cursor = new Point(cursor);
            }
        }

        private void watch(Component child) {
            if (child instanceof JComponent component && !buffered.containsKey(component)) {
                buffered.put(component, component.isDoubleBuffered());
                // Direct transformed painting bypasses Swing's ancestor-buffer propagation.
                component.setDoubleBuffered(false);
                tooltips.watch(component);
                component.addPropertyChangeListener(visualChange);
                if (component instanceof JTextComponent text) {
                    watchDocument(text);
                    text.addCaretListener(caretChange);
                }
            }
            if (child instanceof Container container && containers.add(container)) {
                container.addContainerListener(children);
                for (Component nested : container.getComponents()) {
                    watch(nested);
                }
            }
        }

        private void unwatch(Component child) {
            if (child instanceof Container container && containers.remove(container)) {
                container.removeContainerListener(children);
                for (Component nested : container.getComponents()) {
                    unwatch(nested);
                }
            }
            if (child instanceof JComponent component) {
                component.removePropertyChangeListener(visualChange);
                tooltips.unwatch(component);
                if (component instanceof JTextComponent text) {
                    Document previous = documents.remove(text);
                    if (previous != null) {
                        previous.removeDocumentListener(documentChange);
                    }
                    text.removeCaretListener(caretChange);
                }
                Boolean original = buffered.remove(component);
                if (original != null) {
                    component.setDoubleBuffered(original);
                }
            }
        }

        private void watchDocument(JTextComponent text) {
            Document previous = documents.put(text, text.getDocument());
            if (previous != null) {
                previous.removeDocumentListener(documentChange);
            }
            text.getDocument().addDocumentListener(documentChange);
        }

        private void invalidateCanvas() {
            // Thumbnail/icon changes may otherwise be clipped in model coordinates
            // before RepaintManager reaches the scaled layer.
            zoom.repaint();
        }

        @Override
        public void eventDispatched(AWTEvent event, JLayer<? extends Diagram> layer) {
            if (event instanceof MouseEvent mouse) {
                tooltips.dispatch(mouse, layer);
            }
            if (event instanceof FocusEvent focus && focus.getComponent() instanceof JTextComponent text) {
                if (focus.getID() == FocusEvent.FOCUS_GAINED && text.getCaret().getBlinkRate() > 0) {
                    caretBlink.setDelay(text.getCaret().getBlinkRate());
                    caretBlink.start();
                } else {
                    caretBlink.stop();
                }
            }
            if (zoom.getZoom() != 1.0) {
                invalidateCanvas();
            }
        }

        @Override
        public void paintImmediately(int x, int y, int width, int height,
                JLayer<? extends Diagram> layer) {
            // Descendant dirty rectangles describe model coordinates. JLayer's
            // guarded second call reaches JComponent.paintImmediately normally.
            super.paintImmediately(0, 0, layer.getWidth(), layer.getHeight(), layer);
        }

        @Override
        public void paint(Graphics graphics, JComponent component) {
            Graphics2D canvas = (Graphics2D) graphics.create();
            try {
                canvas.clipRect(0, 0, component.getWidth(), component.getHeight());
                canvas.setColor(zoom.getView().getBackground());
                canvas.fillRect(0, 0, component.getWidth(), component.getHeight());
                canvas.scale(zoom.getZoom(), zoom.getZoom());
                zoom.getView().paint(canvas);
            } finally {
                canvas.dispose();
            }
        }

        @Override
        public void doLayout(JLayer<? extends Diagram> component) {
            component.getView().setBounds(0, 0,
                    (int) Math.ceil(component.getWidth() / zoom.getZoom()),
                    (int) Math.ceil(component.getHeight() / zoom.getZoom()));
            component.getGlassPane().setBounds(0, 0, component.getWidth(), component.getHeight());
        }
    }
}
