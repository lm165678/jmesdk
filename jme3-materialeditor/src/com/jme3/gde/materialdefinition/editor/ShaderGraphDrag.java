/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.DraggablePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Moves one graph selection without the shared fixed-parent drag clamp.
 * Coordinates remain nonnegative by inserting space before the current origin;
 * the matching viewport shift keeps unrelated nodes stationary on screen.
 *
 * <p>第一步：按住节点或备注标题拖动，多选节点保持相对位置。
 * 第二步：停在视口任意边缘可持续滚动画布；左／上边缘自动补充空间。
 * 第三步：松开鼠标保存布局，可撤销／重做本次移动。
 * 此控制器只在 Swing EDT 工作，不改变 Shader 数据或共享节点编辑器。</p>
 */
final class ShaderGraphDrag {
    private static final int EDGE = 36;
    private static final int STEP = 24;
    private static final int SPACE = 384;
    private final ShaderNodeDiagram diagram;
    private final Timer scrolling = new Timer(30, event -> scrollAtEdge());
    private final Map<DraggablePanel, Point> starts = new LinkedHashMap<>();
    private final Set<DraggablePanel> moving = new LinkedHashSet<>();
    private DraggablePanel source;
    private Point screenStart;
    private Point pointer;
    private Point viewStart;
    private int originX;
    private int originY;
    private double scale;

    ShaderGraphDrag(ShaderNodeDiagram diagram) {
        this.diagram = diagram;
        scrolling.setInitialDelay(100);
    }

    void begin(DraggablePanel panel, MouseEvent event) {
        cancel();
        source = panel;
        screenStart = event.getLocationOnScreen();
        pointer = new Point(screenStart);
        scale = diagram.getZoom();
        JViewport viewport = diagram.getViewport();
        viewStart = viewport == null ? new Point() : viewport.getViewPosition();
        originX = 0;
        originY = 0;
        for (Component component : diagram.getComponents()) {
            if (component instanceof DraggablePanel candidate && component instanceof Selectable) {
                starts.put(candidate, candidate.getLocation());
                if (candidate == panel || diagram.getSelectedItems().contains(candidate)) {
                    moving.add(candidate);
                }
            }
        }
        // Carry nested comments too, so their bounds stay with their contained nodes.
        for (DraggablePanel candidate : Set.copyOf(moving)) {
            if (candidate instanceof ShaderCommentPanel) {
                Rectangle bounds = candidate.getBounds();
                for (DraggablePanel child : starts.keySet()) {
                    if (child != candidate && bounds.contains(child.getBounds())) {
                        moving.add(child);
                    }
                }
            }
        }
    }

    boolean drag(DraggablePanel panel, MouseEvent event) {
        if (source != panel) {
            return false;
        }
        if (diagram.getZoom() != scale) {
            finish(panel);
            event.consume();
            return true;
        }
        pointer = event.getLocationOnScreen();
        move();
        if (diagram.isShowing()) {
            scrolling.start();
        }
        event.consume();
        return true;
    }

    private void move() {
        JViewport viewport = diagram.getViewport();
        Point view = viewport == null ? new Point() : viewport.getViewPosition();
        int dx = (int) Math.round((pointer.x - screenStart.x + view.x - viewStart.x) / scale);
        int dy = (int) Math.round((pointer.y - screenStart.y + view.y - viewStart.y) / scale);
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        for (DraggablePanel panel : moving) {
            Point start = starts.get(panel);
            minX = Math.min(minX, start.x + dx + originX);
            minY = Math.min(minY, start.y + dy + originY);
        }
        int shiftX = minX < 0 ? space(-minX) : 0;
        int shiftY = minY < 0 ? space(-minY) : 0;
        if (shiftX != 0 || shiftY != 0) {
            insertSpace(shiftX, shiftY);
        }
        for (Map.Entry<DraggablePanel, Point> entry : starts.entrySet()) {
            Point start = entry.getValue();
            boolean selected = moving.contains(entry.getKey());
            entry.getKey().setLocation(start.x + originX + (selected ? dx : 0),
                    start.y + originY + (selected ? dy : 0));
        }
        ensureCanvas(0, 0);
        diagram.repaint();
    }

    private int space(int minimum) {
        int chunk = Math.max(1, (int) Math.ceil(SPACE / scale));
        return Math.max(chunk, minimum);
    }

    private void insertSpace(int x, int y) {
        originX += x;
        originY += y;
        for (DraggablePanel panel : starts.keySet()) {
            panel.setLocation(panel.getX() + x, panel.getY() + y);
        }
        JViewport viewport = diagram.getViewport();
        if (viewport != null) {
            int pixelsX = (int) Math.round(x * scale);
            int pixelsY = (int) Math.round(y * scale);
            Point view = viewport.getViewPosition();
            viewStart.translate(pixelsX, pixelsY);
            ensureCanvas(view.x + pixelsX, view.y + pixelsY);
            ShaderGraphZoom.scrollTo(diagram, new Point(view.x + pixelsX, view.y + pixelsY));
        }
    }

    private void ensureCanvas(int viewX, int viewY) {
        int width = Math.max(diagram.getWidth(), diagram.getPreferredSize().width);
        int height = Math.max(diagram.getHeight(), diagram.getPreferredSize().height);
        int padding = space(0);
        for (Component component : diagram.getComponents()) {
            if (component instanceof DraggablePanel && component instanceof Selectable) {
                width = Math.max(width, component.getX() + component.getWidth() + padding);
                height = Math.max(height, component.getY() + component.getHeight() + padding);
            }
        }
        JViewport viewport = diagram.getViewport();
        if (viewport != null) {
            Dimension extent = viewport.getExtentSize();
            width = Math.max(width, (int) Math.ceil((viewX + extent.width) / scale) + padding);
            height = Math.max(height, (int) Math.ceil((viewY + extent.height) / scale) + padding);
        }
        Dimension size = new Dimension(width, height);
        if (!size.equals(diagram.getPreferredSize())) {
            diagram.setPreferredSize(size);
            diagram.revalidate();
        }
        if (viewport != null) {
            Container view = (Container) viewport.getView();
            Dimension preferred = view.getPreferredSize();
            Dimension extent = viewport.getExtentSize();
            viewport.setViewSize(new Dimension(Math.max(preferred.width, extent.width),
                    Math.max(preferred.height, extent.height)));
            view.doLayout();
            for (Component child : view.getComponents()) {
                if (child instanceof Container container) {
                    container.doLayout();
                }
            }
        } else {
            diagram.setSize(size);
        }
    }

    private void scrollAtEdge() {
        JViewport viewport = diagram.getViewport();
        if (source != null && diagram.getZoom() != scale) {
            // A wheel zoom ends the current gesture without losing its layout.
            finish(source);
            return;
        }
        if (source == null || viewport == null || !diagram.isShowing()) {
            cancel();
            return;
        }
        Point cursor = new Point(pointer);
        SwingUtilities.convertPointFromScreen(cursor, viewport);
        Dimension extent = viewport.getExtentSize();
        int dx = edgeStep(cursor.x, extent.width);
        int dy = edgeStep(cursor.y, extent.height);
        if (dx == 0 && dy == 0) {
            scrolling.stop();
            return;
        }
        Point view = viewport.getViewPosition();
        if (view.x + dx < 0 || view.y + dy < 0) {
            insertSpace(view.x + dx < 0 ? space(0) : 0, view.y + dy < 0 ? space(0) : 0);
            view = viewport.getViewPosition();
        }
        Point target = new Point(view.x + dx, view.y + dy);
        ensureCanvas(target.x, target.y);
        ShaderGraphZoom.scrollTo(diagram, target);
        move();
    }

    private static int edgeStep(int value, int extent) {
        if (value < EDGE) {
            return -Math.min(STEP, Math.max(1, (EDGE - value) * STEP / EDGE));
        }
        if (value > extent - EDGE) {
            return Math.min(STEP, Math.max(1, (value - extent + EDGE) * STEP / EDGE));
        }
        return 0;
    }

    boolean finish(DraggablePanel panel) {
        if (source != panel) {
            return false;
        }
        scrolling.stop();
        Map<String, Point> before = new LinkedHashMap<>();
        Map<String, Point> after = new LinkedHashMap<>();
        for (Map.Entry<DraggablePanel, Point> entry : starts.entrySet()) {
            DraggablePanel candidate = entry.getKey();
            if (!entry.getValue().equals(candidate.getLocation()) && candidate instanceof Selectable selectable) {
                before.put(selectable.getKey(), entry.getValue());
                after.put(selectable.getKey(), candidate.getLocation());
            }
        }
        if (!after.isEmpty()) {
            diagram.persistPanelDrag(before, after);
        }
        cancel();
        return true;
    }

    void cancel() {
        scrolling.stop();
        source = null;
        starts.clear();
        moving.clear();
    }
}
