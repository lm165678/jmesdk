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
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.beans.PropertyChangeEvent;

/**
 * Uses logical endpoints for mapping edits and visual endpoints for routing.
 * A vertex-to-fragment mapping can therefore leave the VSOutput card while
 * remaining owned by the original shader nodes for deletion and saving.
 */
final class ShaderGraphConnection extends Connection {
    private static final BasicStroke HIT_STROKE = new BasicStroke(12);
    private static final BasicStroke OUTLINE = new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final BasicStroke LINE = new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final Color OUTLINE_COLOR = new Color(27, 30, 34);
    private static final Color EDGE = new Color(181, 191, 205);
    static final Color INTERPOLATOR_EDGE = new Color(132, 182, 237);
    private final ConnectionEndpoint visualStart;
    private Path2D path;
    private Shape hitArea;

    ShaderGraphConnection(ConnectionEndpoint start, ConnectionEndpoint end, ConnectionEndpoint visualStart) {
        super(start, end);
        this.visualStart = visualStart;
        updateRoute();
    }

    @Override
    public void keyPressed(java.awt.event.KeyEvent event) {
        if (event.getKeyCode() == java.awt.event.KeyEvent.VK_DELETE) {
            event.consume();
            ((ShaderNodeDiagram) getStart().getDiagram()).deleteSelectedItems();
        } else {
            super.keyPressed(event);
        }
    }

    static Path2D route(ConnectionEndpoint source, Point end, Rectangle targetBounds) {
        Point start = source.getStartLocation();
        double gap = end.x - start.x;
        Path2D path = new Path2D.Double();
        path.moveTo(start.x, start.y);
        if (gap >= 0) {
            double handle = Math.max(6, gap * 0.5);
            path.curveTo(start.x + handle, start.y, end.x - handle, end.y, end.x, end.y);
        } else {
            Rectangle sourceBounds = source.getNode().getBounds();
            Rectangle endBounds = targetBounds == null ? new Rectangle(end) : targetBounds;
            double lane = nearestClearLane(start, end, sourceBounds, endBounds, source.getIndex());
            double bend = Math.min(64, Math.max(14, -gap * 0.25));
            double left = Math.max(2, end.x - bend);
            double right = start.x + bend;
            double sourceSide = Math.copySign(1, lane - start.y);
            double targetSide = Math.copySign(1, end.y - lane);
            double startCorner = Math.min(8, Math.min(bend, Math.abs(lane - start.y)) * 0.5);
            double endCorner = Math.min(8, Math.min(end.x - left, Math.abs(end.y - lane)) * 0.5);
            path.lineTo(right - startCorner, start.y);
            path.quadTo(right, start.y, right, start.y + sourceSide * startCorner);
            path.lineTo(right, lane - sourceSide * startCorner);
            path.quadTo(right, lane, right - startCorner, lane);
            path.lineTo(left + endCorner, lane);
            path.quadTo(left, lane, left, lane + targetSide * endCorner);
            path.lineTo(left, end.y - targetSide * endCorner);
            path.quadTo(left, end.y, left + endCorner, end.y);
            path.lineTo(end.x, end.y);
        }
        return path;
    }

    private static double nearestClearLane(Point start, Point end, Rectangle source, Rectangle target, int index) {
        Rectangle upper = source.y <= target.y ? source : target;
        Rectangle lower = upper == source ? target : source;
        int upperBottom = upper.y + upper.height;
        int gap = lower.y - upperBottom;
        int clearance = 14 + Math.min(index, 4) * 3;
        if (gap >= clearance * 2) {
            return upperBottom + gap * 0.5;
        }
        int top = upper.y - clearance;
        int bottom = Math.max(source.y + source.height, target.y + target.height) + clearance;
        return top >= 2 && start.y + end.y - 2 * top <= 2 * bottom - start.y - end.y ? top : bottom;
    }

    void updateRoute() {
        Rectangle old = getBounds();
        ConnectionEndpoint visualEnd = getEnd();
        path = route(visualStart, visualEnd.getEndLocation(),
                visualEnd.getNode().getBounds());
        hitArea = HIT_STROKE.createStrokedShape(path);
        setBounds(hitArea.getBounds());
        if (getParent() != null) {
            getParent().repaint(old.x, old.y, old.width, old.height);
            repaint();
        }
    }

    void retargetLogicalSource(ShaderNodeDot source) {
        if (start != source) {
            start.disconnect(this);
            start = source;
            start.connect(this);
        }
    }

    ShaderNodeDot visibleSource() {
        return (ShaderNodeDot) visualStart;
    }

    @Override
    public void propertyChange(PropertyChangeEvent event) {
        String previous = getKey();
        super.propertyChange(event);
        if (getStart().getDiagram() instanceof ShaderNodeDiagram diagram) {
            diagram.updateInterpolatorBindingKey(this, previous);
            diagram.updateParameterBindingKey(this, previous);
        }
    }

    @Override
    public void componentMoved(ComponentEvent event) {
        updateRoute();
    }

    @Override
    public void componentResized(ComponentEvent event) {
        updateRoute();
    }

    @Override
    public boolean contains(int x, int y) {
        return hitArea != null && hitArea.contains(x + getX(), y + getY());
    }

    @Override
    public void select(MouseEvent event) {
        if (contains(event.getX(), event.getY())) {
            var diagram = getStart().getDiagram();
            if (event.isShiftDown() && diagram.getSelectedItems().remove(this)) {
                diagram.repaint();
            } else {
                diagram.selectAndNotify(this, event.isControlDown() || event.isShiftDown());
            }
            event.consume();
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.translate(-getX(), -getY());
        g.setStroke(OUTLINE);
        g.setColor(OUTLINE_COLOR);
        g.draw(path);
        g.setStroke(LINE);
        boolean selected = getStart().getDiagram().getSelectedItems().contains(this);
        g.setColor(selected ? Color.WHITE : visualStart == getStart() ? EDGE : INTERPOLATOR_EDGE);
        g.draw(path);
        g.dispose();
    }
}

