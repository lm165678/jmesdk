package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import java.awt.Component;
import java.awt.Point;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import javax.swing.SwingUtilities;

/**
 * Routes native drops through the zoom glass to the existing widget listeners.
 * The original native context owns acceptance, transfer data and completion;
 * only the location is transformed. All callbacks run on the AWT event thread.
 * 第一步：将本监听器绑定到缩放玻璃层；第二步：按当前比例命中原有纹理槽。
 * 参数赋值、项目校验、预览和撤销仍由原有槽位处理。
 */
final class ShaderGraphDropTarget extends DropTargetAdapter {
    private final DiagramZoomLayer zoom;
    private final Component glass;
    private DropTarget hovered;

    ShaderGraphDropTarget(DiagramZoomLayer zoom, Component glass) {
        this.zoom = zoom;
        this.glass = glass;
    }

    private Component findTarget(Point location) {
        Point position = SwingUtilities.convertPoint(glass, location, zoom);
        position.x = (int) Math.floor(position.x / zoom.getZoom());
        position.y = (int) Math.floor(position.y / zoom.getZoom());
        Component target = SwingUtilities.getDeepestComponentAt(zoom.getView(), position.x, position.y);
        while (target != null) {
            DropTarget drop = target.getDropTarget();
            if (drop != null && drop.isActive()) {
                return target;
            }
            if (target == zoom.getView()) {
                break;
            }
            target = target.getParent();
        }
        return null;
    }

    private Point targetLocation(Component target, Point location) {
        Point position = SwingUtilities.convertPoint(glass, location, zoom);
        position.x = (int) Math.floor(position.x / zoom.getZoom());
        position.y = (int) Math.floor(position.y / zoom.getZoom());
        return SwingUtilities.convertPoint(zoom.getView(), position, target);
    }

    private void clearHover(DropTargetEvent event) {
        if (hovered != null) {
            DropTarget previous = hovered;
            hovered = null;
            previous.dragExit(new DropTargetEvent(event.getDropTargetContext()));
        }
    }

    private void forwardDrag(DropTargetDragEvent event, boolean actionChanged) {
        Component component = findTarget(event.getLocation());
        DropTarget next = component == null ? null : component.getDropTarget();
        boolean entering = next != hovered;
        if (entering) {
            clearHover(event);
            hovered = next;
        }
        if (next == null) {
            event.rejectDrag();
            return;
        }
        DropTargetDragEvent translated = new DropTargetDragEvent(event.getDropTargetContext(),
                targetLocation(component, event.getLocation()), event.getDropAction(), event.getSourceActions());
        if (entering) {
            next.dragEnter(translated);
        } else if (actionChanged) {
            next.dropActionChanged(translated);
        } else {
            next.dragOver(translated);
        }
    }

    @Override
    public void dragEnter(DropTargetDragEvent event) {
        forwardDrag(event, false);
    }

    @Override
    public void dragOver(DropTargetDragEvent event) {
        forwardDrag(event, false);
    }

    @Override
    public void dropActionChanged(DropTargetDragEvent event) {
        forwardDrag(event, true);
    }

    @Override
    public void dragExit(DropTargetEvent event) {
        clearHover(event);
    }

    @Override
    public void drop(DropTargetDropEvent event) {
        Component component = findTarget(event.getLocation());
        try {
            if (component == null || component.getDropTarget() != hovered) {
                clearHover(event);
            }
            if (component == null) {
                event.rejectDrop();
                return;
            }
            component.getDropTarget().drop(new DropTargetDropEvent(event.getDropTargetContext(),
                    targetLocation(component, event.getLocation()), event.getDropAction(),
                    event.getSourceActions(), event.isLocalTransfer()));
        } finally {
            // Native DnD ends with drop, not an additional dragExit callback.
            hovered = null;
        }
    }
}
