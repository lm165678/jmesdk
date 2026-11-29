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
import java.awt.Color;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JViewport;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;

/**
 * Native Swing repaint check used by MaterialPreviewLegacySmoke with
 * -Dshader.zoom.live=true. Requires a visible Windows desktop and a frame whose
 * material output thumbnails have completed. Wheel events target this frame's
 * normal zoom handler; Robot only reads pixels and never sends global input.
 *
 * Compare native dirty repaint with a full paint at the same state. Uniform
 * nine-by-nine reference regions detect missing node/control fills without
 * treating subpixel text/stroke edge differences at fractional DPI as damage.
 * Child-only updates must match every pixel, and the external toolbar/sentinel
 * must remain unchanged. No original project assets are modified.
 */
final class ShaderGraphLivePaintCheck {
    private static BufferedImage liveToolbar;
    private static Rectangle liveToolbarBounds;

    private ShaderGraphLivePaintCheck() {
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    static void run(JFrame frame, DiagramZoomLayer zoom, Path scratch) throws Exception {
        ShaderNodeDiagram canvas = (ShaderNodeDiagram) zoom.getView();
        JViewport viewport = canvas.getViewport();
        Robot robot = new Robot();
        robot.setAutoDelay(60);
        SwingUtilities.invokeAndWait(() -> {
            frame.setSize(1250, 780);
            frame.setLocation(80, 80);
            frame.setAlwaysOnTop(true);
            frame.getRootPane().setBorder(javax.swing.BorderFactory.createLineBorder(Color.MAGENTA, 8));
            frame.setVisible(true);
            frame.toFront();
            frame.requestFocus();
            zoom.setZoom(1.0, new Point());
            frame.validate();
            frame.getRootPane().paintImmediately(0, 0, frame.getRootPane().getWidth(), frame.getRootPane().getHeight());
        });
        settle(robot);
        AtomicReference<Point> sentinel = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            Point point = frame.getRootPane().getLocationOnScreen();
            point.translate(frame.getRootPane().getWidth() - 4, frame.getRootPane().getHeight() / 2);
            sentinel.set(point);
        });
        System.out.println("LIVE_FRAME=" + frame.getBounds() + " root=" + sentinel.get()
                + " state=" + frame.getExtendedState() + " showing=" + frame.isShowing()
                + " screen=" + frame.getGraphicsConfiguration().getBounds()
                + " expected=" + Color.MAGENTA + " pixel=" + robot.getPixelColor(sentinel.get().x, sentinel.get().y));
        require(robot.getPixelColor(sentinel.get().x, sentinel.get().y).equals(Color.MAGENTA),
                "The isolated JFrame must be above other applications before screen capture");
        SwingUtilities.invokeAndWait(() -> viewport.setViewPosition(new Point(120, 80)));
        settle(robot);
        System.out.println("LIVE_ZOOM_DPI=" + frame.getGraphicsConfiguration().getDefaultTransform()
                + " viewport=" + viewport.getViewPosition() + " view=" + viewport.getViewSize());
        SwingUtilities.invokeAndWait(() -> {
            Point top = frame.getContentPane().getLocationOnScreen();
            Point graphTop = viewport.getLocationOnScreen();
            liveToolbarBounds = new Rectangle(top.x + 40, top.y, frame.getContentPane().getWidth() - 40,
                    graphTop.y - top.y);
        });
        liveToolbar = robot.createScreenCapture(liveToolbarBounds);
        for (int step = 0; step < 6; step++) {
            wheel(zoom, viewport, 1, true);
            settle(robot);
            verifyNativePaint(frame, viewport, zoom, robot, scratch, "wheel-out-" + step);
        }
        for (int step = 0; step < 4; step++) {
            wheel(zoom, viewport, -1, true);
            settle(robot);
            verifyNativePaint(frame, viewport, zoom, robot, scratch, "wheel-in-" + step);
        }
        SwingUtilities.invokeAndWait(() -> {
            for (Component child : canvas.getComponents()) {
                if (child instanceof JComponent node) {
                    node.repaint(0, 0, node.getWidth(), Math.min(30, node.getHeight()));
                }
            }
        });
        settle(robot);
        verifyNativePaint(frame, viewport, zoom, robot, scratch, "child-dirty");
        wheel(zoom, viewport, 3, false);
        settle(robot);
        verifyNativePaint(frame, viewport, zoom, robot, scratch, "scroll");
        javax.swing.JPanel marker = new javax.swing.JPanel();
        SwingUtilities.invokeAndWait(() -> {
            zoom.setZoom(0.5, new Point());
            frame.validate();
        });
        settle(robot);
        SwingUtilities.invokeAndWait(() -> {
            marker.setBackground(Color.RED);
            marker.setBounds((int) (zoom.getWidth() * 1.4), 120, 120, 80);
            canvas.add(marker);
            canvas.setComponentZOrder(marker, 0);
            zoom.paintImmediately(0, 0, zoom.getWidth(), zoom.getHeight());
        });
        settle(robot);
        SwingUtilities.invokeAndWait(() -> marker.setBackground(Color.ORANGE));
        settle(robot);
        verifyNativePaint(frame, viewport, zoom, robot, scratch, "far-child-update");
        javax.swing.JTextField field = new javax.swing.JTextField("123456789", 8);
        SwingUtilities.invokeAndWait(() -> {
            marker.add(field);
            marker.doLayout();
            field.getCaret().setBlinkRate(0);
            zoom.paintImmediately(0, 0, zoom.getWidth(), zoom.getHeight());
        });
        settle(robot);
        SwingUtilities.invokeAndWait(() -> {
            field.setText("ABC987654");
            field.select(2, 6);
        });
        settle(robot);
        verifyNativePaint(frame, viewport, zoom, robot, scratch, "far-child-text");
        JLabel thumbnail = new JLabel(new ImageIcon(solid(Color.RED)));
        SwingUtilities.invokeAndWait(() -> {
            marker.add(thumbnail);
            marker.doLayout();
            zoom.paintImmediately(0, 0, zoom.getWidth(), zoom.getHeight());
        });
        settle(robot);
        SwingUtilities.invokeAndWait(() -> thumbnail.setIcon(new ImageIcon(solid(Color.BLUE))));
        settle(robot);
        verifyNativePaint(frame, viewport, zoom, robot, scratch, "far-child-thumbnail");
        SwingUtilities.invokeAndWait(() -> {
            zoom.setZoom(1.6, new Point());
            marker.setLocation(1000, 260);
            frame.validate();
        });
        settle(robot);
        SwingUtilities.invokeAndWait(() -> {
            viewport.setViewPosition(new Point(850, 180));
            zoom.paintImmediately(0, 0, zoom.getWidth(), zoom.getHeight());
        });
        settle(robot);
        SwingUtilities.invokeAndWait(() -> {
            marker.setBackground(Color.CYAN);
            field.setText("scrolled");
            field.setCaretPosition(4);
            field.getCaret().setVisible(true);
        });
        settle(robot);
        verifyNativePaint(frame, viewport, zoom, robot, scratch, "enlarged-scrolled-child");
        SwingUtilities.invokeAndWait(() -> {
            field.setCaretPosition(6);
            field.getCaret().setVisible(true);
        });
        settle(robot);
        verifyNativePaint(frame, viewport, zoom, robot, scratch, "enlarged-scrolled-caret");
        SwingUtilities.invokeAndWait(() -> canvas.remove(marker));
        SwingUtilities.invokeAndWait(() -> {
            frame.setAlwaysOnTop(false);
            frame.setLocation(-10000, -10000);
        });
        System.out.println("MATERIAL_GRAPH_NATIVE_WHEEL_PAINT_PASS");
    }

    private static BufferedImage solid(Color color) {
        BufferedImage icon = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D graphics = icon.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, icon.getWidth(), icon.getHeight());
        } finally {
            graphics.dispose();
        }
        return icon;
    }

    private static void wheel(DiagramZoomLayer zoom, JViewport viewport, int rotation, boolean shifted) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Component layer = zoom.getComponent(0);
            Point anchor = new Point(viewport.getViewPosition());
            anchor.translate(viewport.getWidth() / 2, viewport.getHeight() / 2);
            int modifiers = shifted ? InputEvent.SHIFT_DOWN_MASK : 0;
            double previous = zoom.getZoom();
            layer.dispatchEvent(new MouseWheelEvent(layer, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(),
                    modifiers, anchor.x, anchor.y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation));
            if (shifted) {
                require(zoom.getZoom() != previous, "Shift+wheel must reach the actual zoom handler");
            }
        });
    }

    private static void settle(Robot robot) throws Exception {
        robot.waitForIdle();
        SwingUtilities.invokeAndWait(() -> RepaintManager.currentManager((Component) null).paintDirtyRegions());
        Toolkit.getDefaultToolkit().sync();
        robot.delay(180);
    }

    private static void verifyNativePaint(JFrame frame, JViewport viewport, DiagramZoomLayer zoom,
            Robot robot, Path scratch, String phase) throws Exception {
        AtomicReference<Rectangle> area = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            Point point = viewport.getLocationOnScreen();
            area.set(new Rectangle(point.x + 2, point.y + 2, viewport.getWidth() - 4, viewport.getHeight() - 4));
        });
        BufferedImage dirty = robot.createScreenCapture(area.get());
        BufferedImage toolbar = robot.createScreenCapture(liveToolbarBounds);
        SwingUtilities.invokeAndWait(() -> zoom.paintImmediately(0, 0, zoom.getWidth(), zoom.getHeight()));
        settle(robot);
        BufferedImage full = robot.createScreenCapture(area.get());
        int different = 0;
        int flatDifferent = 0;
        for (int y = 0; y < dirty.getHeight(); y++) {
            for (int x = 0; x < dirty.getWidth(); x++) {
                if (dirty.getRGB(x, y) != full.getRGB(x, y)) {
                    different++;
                    if (x >= 4 && y >= 4 && x < dirty.getWidth() - 4 && y < dirty.getHeight() - 4) {
                        int expected = full.getRGB(x, y);
                        boolean flat = true;
                        for (int dy = -4; dy <= 4 && flat; dy++) {
                            for (int dx = -4; dx <= 4; dx++) {
                                if (full.getRGB(x + dx, y + dy) != expected) {
                                    flat = false;
                                    break;
                                }
                            }
                        }
                        if (flat) {
                            flatDifferent++;
                        }
                    }
                }
            }
        }
        System.out.println("LIVE_ZOOM_PAINT phase=" + phase + " zoom=" + zoom.getZoom()
                + " different=" + different + " flatInteriorDifferent=" + flatDifferent
                + " pixels=" + dirty.getWidth() * dirty.getHeight()
                + " scroll=" + viewport.getViewPosition());
        ImageIO.write(dirty, "png", scratch.resolve("live-" + phase + "-dirty.png").toFile());
        ImageIO.write(full, "png", scratch.resolve("live-" + phase + "-full.png").toFile());
        require(flatDifferent == 0, "Native repaint preserves node and control interiors during " + phase);
        if (!phase.startsWith("wheel-")) {
            require(different == 0, "Child repaint matches full repaint during " + phase);
        }
        require(Arrays.equals(liveToolbar.getRGB(0, 0, liveToolbar.getWidth(), liveToolbar.getHeight(), null, 0,
                liveToolbar.getWidth()), toolbar.getRGB(0, 0, toolbar.getWidth(), toolbar.getHeight(), null, 0,
                toolbar.getWidth())), "Graph painting preserves the external toolbar during " + phase);
        Point border = frame.getRootPane().getLocationOnScreen();
        border.translate(frame.getRootPane().getWidth() - 4, frame.getRootPane().getHeight() / 2);
        require(robot.getPixelColor(border.x, border.y).equals(Color.MAGENTA),
                "Graph painting preserves the outside sentinel during " + phase);
        if (phase.equals("wheel-out-5") || phase.equals("enlarged-scrolled-caret")) {
            Point origin = frame.getContentPane().getLocationOnScreen();
            ImageIO.write(robot.createScreenCapture(new Rectangle(origin.x, origin.y,
                    frame.getContentPane().getWidth(), frame.getContentPane().getHeight())), "png",
                    scratch.resolve("live-" + phase + "-frame.png").toFile());
        }
    }

}

