package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import java.awt.Component;
import java.awt.Point;
import java.awt.event.MouseEvent;
import javax.swing.JComponent;
import javax.swing.JLayer;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;

/** Keeps Swing popup coordinates in the painted canvas, rather than in the node model. */
final class ShaderGraphTooltips {
    private final DiagramZoomLayer zoom;

    ShaderGraphTooltips(DiagramZoomLayer zoom) {
        this.zoom = zoom;
    }

    void watch(JComponent component) {
        // Redispatched child events carry logical positions. Only the canvas may
        // own a tooltip; otherwise Swing treats those positions as screen pixels.
        ToolTipManager.sharedInstance().unregisterComponent(component);
    }

    void unwatch(JComponent component) {
        if (component.getToolTipText() != null) {
            ToolTipManager.sharedInstance().registerComponent(component);
        }
    }

    void dispatch(MouseEvent event, JLayer<?> layer) {
        Component source = event.getComponent();
        if (source instanceof JComponent component && component != zoom) {
            // setToolTipText may register a previously empty tooltip after its
            // property event; suppress it before dispatching this mouse event.
            watch(component);
        }
        if (zoom.getZoom() != 1.0 && source != layer.getGlassPane()) {
            return;
        }
        MouseEvent canvasEvent = SwingUtilities.convertMouseEvent(source, event, zoom);
        ToolTipManager manager = ToolTipManager.sharedInstance();
        if (event.getID() == MouseEvent.MOUSE_EXITED) {
            manager.mouseExited(canvasEvent);
        } else if (event.getID() == MouseEvent.MOUSE_MOVED
                || event.getID() == MouseEvent.MOUSE_ENTERED) {
            zoom.setToolTipText(textAt(canvasEvent.getPoint()));
            manager.mouseMoved(canvasEvent);
        } else if (event.getID() == MouseEvent.MOUSE_PRESSED) {
            manager.mousePressed(canvasEvent);
        }
    }

    String textAt(Point canvasPoint) {
        Point modelPoint = new Point((int) Math.floor(canvasPoint.x / zoom.getZoom()),
                (int) Math.floor(canvasPoint.y / zoom.getZoom()));
        Component component = SwingUtilities.getDeepestComponentAt(zoom.getView(), modelPoint.x, modelPoint.y);
        while (component != null) {
            if (component instanceof JComponent target) {
                Point local = SwingUtilities.convertPoint(zoom.getView(), modelPoint, target);
                MouseEvent query = new MouseEvent(target, MouseEvent.MOUSE_MOVED,
                        System.currentTimeMillis(), 0, local.x, local.y, 0, false);
                String text = target.getToolTipText(query);
                if (text != null && !text.isBlank()) {
                    return text;
                }
            }
            if (component == zoom.getView()) {
                break;
            }
            component = component.getParent();
        }
        return null;
    }

    void clear() {
        ToolTipManager.sharedInstance().mouseExited(new MouseEvent(zoom, MouseEvent.MOUSE_EXITED,
                System.currentTimeMillis(), 0, -1, -1, 0, false));
        zoom.setToolTipText(null);
    }
}
