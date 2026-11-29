/*
 * Copyright (c) 2009-2026 jMonkeyEngine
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

import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Component;
import java.awt.Color;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.MouseWheelEvent;
import javax.swing.JLayer;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Reproduces stale cursor anchors with a burst of wheel events before the EDT
 * queue drains, then checks repeated round trips and precise wheel deltas.
 * Run the main method with assertions enabled for an isolated headless check.
 * Use -Djava.awt.headless=false -Dshader.zoom.native=true for a visible native
 * frame and screenshot. Events target that frame; Robot only captures pixels.
 */
public final class ShaderGraphZoomMotionTest {
    private static ShaderNodeDiagram diagram;
    private static DiagramZoomLayer zoom;
    private static JScrollPane pane;
    private static final Point CURSOR = new Point(325, 215);
    private static double modelX;
    private static double modelY;
    private static double worstAnchorError;
    private static javax.swing.JFrame frame;
    private static Point requestedScroll;

    public static void main(String[] arguments) {
        try {
            new ShaderGraphZoomMotionTest().cursorAnchorAndWheelScrolling();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    @Test
    public void cursorAnchorAndWheelScrolling() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            diagram = new ShaderNodeDiagram();
            diagram.setLayout(null);
            var node = new ShaderNodePanel(new ShaderNodeVariable("vec3", "Attr", "position"),
                    ShaderNodePanel.NodeType.Attribute);
            diagram.addNode(node);
            node.setLocation(2800, 2100);
            var visible = new ShaderNodePanel(new ShaderNodeVariable("vec3", "Attr", "visiblePosition"),
                    ShaderNodePanel.NodeType.Attribute);
            diagram.addNode(visible);
            visible.setLocation(600, 410);
            diagram.fixSize();
            zoom = ShaderGraphZoom.create(diagram);
            pane = new JScrollPane(zoom);
            pane.setSize(900, 620);
            if (Boolean.getBoolean("shader.zoom.native")) {
                frame = new javax.swing.JFrame("ShaderNode zoom and wheel regression");
                frame.setLayout(new java.awt.BorderLayout());
                frame.add(new javax.swing.JLabel("Toolbar must stay intact during zoom"), java.awt.BorderLayout.NORTH);
                frame.add(pane, java.awt.BorderLayout.CENTER);
                frame.getRootPane().setBorder(javax.swing.BorderFactory.createLineBorder(Color.MAGENTA, 6));
                frame.setSize(1100, 780);
                frame.setLocation(80, 80);
                frame.setAlwaysOnTop(true);
                frame.setVisible(true);
            }
            layout();
            zoom.setZoom(1.5, new Point());
        });
        drain();
        SwingUtilities.invokeAndWait(() -> {
            layout();
            pane.getViewport().setViewPosition(new Point(600, 420));
            rememberAnchor();
            for (int i = 0; i < 5; i++) {
                wheel(-1, true);
                checkAnchor("burst-immediate-" + i);
            }
        });
        drain();
        SwingUtilities.invokeAndWait(() -> checkAnchor("burst-settled"));
        for (int i = 0; i < 20; i++) {
            SwingUtilities.invokeAndWait(() -> {
                wheel(1, true);
                checkAnchor("roundtrip-out");
            });
            drain();
            SwingUtilities.invokeAndWait(() -> {
                wheel(-1, true);
                checkAnchor("roundtrip-in");
            });
            drain();
        }
        SwingUtilities.invokeAndWait(() -> {
            wheel(-1, true);
            wheel(1, false);
            requestedScroll = pane.getViewport().getViewPosition();
        });
        drain();
        SwingUtilities.invokeAndWait(() -> require(requestedScroll.equals(pane.getViewport().getViewPosition()),
                "queued zoom callback must not undo a subsequent ordinary wheel scroll"));
        SwingUtilities.invokeAndWait(() -> {
            rememberAnchor();
            wheel(1, true);
            pane.setSize(pane.getWidth() - 80, pane.getHeight() - 60);
            layout();
            checkAnchor("resize-during-zoom");
        });
        drain();
        SwingUtilities.invokeAndWait(() -> {
            checkAnchor("resize-after-zoom");
            pane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
            layout();
            int before = pane.getViewport().getViewPosition().x;
            wheel(1, false);
            require(pane.getViewport().getViewPosition().x - before == 72,
                    "ordinary wheel must scroll horizontally when the vertical scrollbar is hidden");
            pane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
            layout();
        });
        SwingUtilities.invokeAndWait(() -> {
            int before = pane.getViewport().getViewPosition().y;
            wheel(1, false);
            int moved = pane.getViewport().getViewPosition().y - before;
            System.out.println("NORMAL_WHEEL_PIXELS=" + moved);
            require(moved == 72, "one ordinary wheel notch must move 72 logical pixels, got " + moved);
            before = pane.getViewport().getViewPosition().y;
            for (int i = 0; i < 10; i++) {
                wheel(0.1, false);
            }
            moved = pane.getViewport().getViewPosition().y - before;
            require(moved == 72, "precise wheel deltas must retain fractional movement");
            rememberAnchor();
            double priorZoom = zoom.getZoom();
            wheel(-0.25, true);
            require(zoom.getZoom() > priorZoom, "fractional wheel input must zoom");
            checkAnchor("fractional-zoom");
        });
        drain();
        if (frame != null) {
            java.awt.Robot robot = new java.awt.Robot();
            robot.waitForIdle();
            Thread.sleep(400);
            java.nio.file.Path capture = java.nio.file.Path.of(System.getProperty("shader.zoom.image",
                    "build/shader-zoom-motion-check/native-zoom.png"));
            java.nio.file.Files.createDirectories(capture.toAbsolutePath().getParent());
            javax.imageio.ImageIO.write(robot.createScreenCapture(frame.getBounds()), "png", capture.toFile());
            SwingUtilities.invokeAndWait(() -> frame.dispose());
        }
        System.out.println("SHADER_ZOOM_ANCHOR_AND_WHEEL_PASS worstAnchorError=" + worstAnchorError);
    }

    private static void rememberAnchor() {
        Point position = pane.getViewport().getViewPosition();
        modelX = (position.x + CURSOR.x) / zoom.getZoom();
        modelY = (position.y + CURSOR.y) / zoom.getZoom();
    }

    private static void checkAnchor(String phase) {
        Point position = pane.getViewport().getViewPosition();
        double x = modelX * zoom.getZoom() - position.x;
        double y = modelY * zoom.getZoom() - position.y;
        double error = Math.max(Math.abs(x - CURSOR.x), Math.abs(y - CURSOR.y));
        worstAnchorError = Math.max(worstAnchorError, error);
        System.out.println("ANCHOR phase=" + phase + " zoom=" + zoom.getZoom()
                + " position=" + position + " error=" + error);
        require(error <= 0.51, "zoom anchor drift in " + phase + ": " + error);
    }

    private static void wheel(double rotation, boolean shift) {
        JLayer<?> layer = (JLayer<?>) zoom.getComponent(0);
        Component target = zoom.getZoom() == 1.0 ? layer : layer.getGlassPane();
        Point point = SwingUtilities.convertPoint(pane.getViewport(), CURSOR, target);
        target.dispatchEvent(new MouseWheelEvent(target, MouseWheelEvent.MOUSE_WHEEL,
                System.currentTimeMillis(), shift ? InputEvent.SHIFT_DOWN_MASK : 0,
                point.x, point.y, 0, 0, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL,
                3, (int) rotation, rotation));
    }

    private static void layout() {
        pane.doLayout();
        pane.getViewport().doLayout();
        zoom.doLayout();
        zoom.getComponent(0).doLayout();
    }

    private static void drain() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
