/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.Connection;
import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import com.jme3.gde.core.editor.nodes.DraggablePanel;
import com.jme3.gde.core.editor.nodes.NodeEditor;
import com.jme3.gde.core.editor.nodes.NodePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayer;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Exercises four-edge canvas expansion through real node/card/comment mouse
 * dispatch at 50/100/200 percent. Native mode creates only its isolated AWT
 * window; it sends no global input. The stationary-edge cases allow EDT timers
 * to run and verify that expansion continues until release, then stops.
 *
 * 第一步：以 -ea 运行本类，检查原始画布边界不能限制拖动距离。
 * 第二步：加 -Dshader.canvas.native=true -Djava.awt.headless=false，
 * 检查四边停留自动平移、混合多选及备注内节点的相对位置和保存位置。
 */
public final class ShaderGraphCanvasBoundaryTest {
    private static final boolean NATIVE = Boolean.getBoolean("shader.canvas.native");
    private static final double[] SCALES = {0.5, 1.0, 2.0};

    enum Direction {
        RIGHT(1, 0), DOWN(0, 1), LEFT(-1, 0), UP(0, -1);

        final int dx;
        final int dy;

        Direction(int dx, int dy) {
            this.dx = dx;
            this.dy = dy;
        }

        int project(Point point) {
            return dx * point.x + dy * point.y;
        }
    }

    enum Kind {
        NODE, MIXED, COMMENT;
    }

    public static void main(String[] args) throws Exception {
        try {
            ShaderGraphCanvasBoundaryTest test = new ShaderGraphCanvasBoundaryTest();
            test.dragPastOriginalCanvasEdgesPreservesGroupAndPersistence();
            if (!Boolean.getBoolean("shader.canvas.overshootOnly")) {
                test.repeatedOriginChangesDoNotAccumulateDragError();
                if (NATIVE && !GraphicsEnvironment.isHeadless()) {
                    test.stationaryPointerAtEachEdgeKeepsMovingUntilRelease();
                    test.zoomInterruptsAndPersistsActiveDrag();
                    test.clearingCanvasCancelsHeldEdgeTimer();
                }
            }
            System.out.println("SHADER_CANVAS_FOUR_EDGE_DRAG_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    @Test
    public void dragPastOriginalCanvasEdgesPreservesGroupAndPersistence() throws Exception {
        for (double scale : SCALES) {
            for (Direction direction : Direction.values()) {
                for (Kind kind : Kind.values()) {
                    SwingUtilities.invokeAndWait(() -> {
                        try (Fixture fixture = new Fixture(scale, kind)) {
                            Point initial = fixture.handle.getLocation();
                            Point initialRelative = difference(initial, fixture.decoy.getLocation());
                            int oldExtent = direction.dx != 0 ? fixture.diagram.getWidth() : fixture.diagram.getHeight();
                            int distance = oldExtent + 300;
                            Point press = fixture.screenHeader();
                            Point decoyScreen = fixture.screenPosition(fixture.decoy);
                            Point pointer = new Point(press.x + (int) Math.round(direction.dx * distance * scale),
                                    press.y + (int) Math.round(direction.dy * distance * scale));
                            fixture.dispatch(MouseEvent.MOUSE_PRESSED, press);
                            fixture.dispatch(MouseEvent.MOUSE_DRAGGED, pointer);
                            fixture.dispatch(MouseEvent.MOUSE_RELEASED, pointer);
                            fixture.layout();
                            Point relative = difference(fixture.handle.getLocation(), fixture.decoy.getLocation());
                            Point moved = difference(relative, initialRelative);
                            assertTrue(direction.project(moved) >= distance - 2,
                                    fixture.label(direction) + " full motion beyond old bounds; actual=" + moved + " requested=" + distance);
                            fixture.assertGroupOffsets();
                            fixture.assertCanvasContainsPanels();
                            fixture.assertPersisted();
                            assertTrue(decoyScreen.distance(fixture.screenPosition(fixture.decoy)) <= 2,
                                    fixture.label(direction) + " inserting origin space keeps unselected node stationary on screen");
                            System.out.println("CANVAS_OVERSHOOT_PASS " + fixture.label(direction));
                        }
                    });
                }
            }
        }
    }

    @Test
    public void repeatedOriginChangesDoNotAccumulateDragError() throws Exception {
        for (double scale : SCALES) {
            SwingUtilities.invokeAndWait(() -> {
                try (Fixture fixture = new Fixture(scale, Kind.MIXED)) {
                    Point press = fixture.screenHeader();
                    Point original = difference(fixture.handle.getLocation(), fixture.decoy.getLocation());
                    fixture.dispatch(MouseEvent.MOUSE_PRESSED, press);
                    for (Point delta : List.of(new Point(1700, 0), new Point(-1700, 0), new Point(),
                            new Point(0, 1700), new Point(0, -1700), new Point(),
                            new Point(-1700, -1700), new Point(1700, 1700), new Point())) {
                        Point pointer = new Point(press.x + (int) Math.round(delta.x * scale),
                                press.y + (int) Math.round(delta.y * scale));
                        fixture.dispatch(MouseEvent.MOUSE_DRAGGED, pointer);
                        Point relative = difference(fixture.handle.getLocation(), fixture.decoy.getLocation());
                        assertEquals(delta, difference(relative, original), "repeated origin change delta at " + scale);
                        assertTrue(pointer.distance(fixture.screenHeader()) <= 2, "header follows pointer across origin changes");
                        fixture.assertGroupOffsets();
                    }
                    fixture.dispatch(MouseEvent.MOUSE_RELEASED, press);
                    fixture.assertPersisted();
                    System.out.println("CANVAS_REPEATED_ORIGIN_PASS zoom=" + scale);
                }
            });
        }
    }

    @Test
    public void stationaryPointerAtEachEdgeKeepsMovingUntilRelease() throws Exception {
        assumeTrue(NATIVE && !GraphicsEnvironment.isHeadless(), "edge timers require a showing native canvas");
        for (double scale : SCALES) {
            for (Direction direction : Direction.values()) {
                for (Kind kind : Kind.values()) {
                    SwingUtilities.invokeAndWait(() -> {
                        try (Fixture fixture = new Fixture(scale, kind)) {
                            Point press = fixture.screenHeader();
                            Point edge = fixture.screenEdge(direction);
                            fixture.dispatch(MouseEvent.MOUSE_PRESSED, press);
                            fixture.dispatch(MouseEvent.MOUSE_DRAGGED, edge);
                            fixture.pause(130);
                            Point first = difference(fixture.handle.getLocation(), fixture.decoy.getLocation());
                            Point firstScreen = fixture.screenHeader();
                            fixture.pause(170);
                            Point second = difference(fixture.handle.getLocation(), fixture.decoy.getLocation());
                            Point movement = difference(second, first);
                            assertTrue(direction.project(movement) > 5,
                                    fixture.label(direction) + " stationary held pointer continues drag; actual=" + movement);
                            Point secondScreen = fixture.screenHeader();
                            assertTrue(firstScreen.distance(secondScreen) <= 3,
                                    fixture.label(direction) + " edge pan keeps grabbed header under stationary pointer; "
                                    + firstScreen + " -> " + secondScreen);
                            fixture.assertGroupOffsets();
                            fixture.dispatch(MouseEvent.MOUSE_RELEASED, edge);
                            fixture.layout();
                            Map<DraggablePanel, Point> released = fixture.positions();
                            Point view = fixture.pane.getViewport().getViewPosition();
                            fixture.pause(100);
                            assertEquals(released, fixture.positions(), fixture.label(direction) + " release stops movement");
                            assertEquals(view, fixture.pane.getViewport().getViewPosition(), fixture.label(direction) + " release stops panning");
                            fixture.assertCanvasContainsPanels();
                            fixture.assertPersisted();
                            if (scale == 1.0 && kind == Kind.MIXED && direction == Direction.DOWN) {
                                fixture.capture("held-bottom-mixed");
                                Point expandedView = fixture.pane.getViewport().getViewPosition();
                                expandedView.translate(0, 130);
                                fixture.pane.getViewport().setViewPosition(expandedView);
                                fixture.pause(70);
                                fixture.capture("expanded-bottom-group");
                            }
                            System.out.println("CANVAS_HELD_EDGE_PASS " + fixture.label(direction));
                        }
                    });
                }
            }
        }
    }

    @Test
    public void zoomInterruptsAndPersistsActiveDrag() throws Exception {
        assumeTrue(NATIVE && !GraphicsEnvironment.isHeadless(), "edge timer interruption requires a showing native canvas");
        for (Kind kind : Kind.values()) {
            SwingUtilities.invokeAndWait(() -> {
                try (Fixture fixture = new Fixture(1.0, kind)) {
                    fixture.dispatch(MouseEvent.MOUSE_PRESSED, fixture.screenHeader());
                    Point edge = fixture.screenEdge(Direction.LEFT);
                    fixture.dispatch(MouseEvent.MOUSE_DRAGGED, edge);
                    fixture.pause(150);
                    Point anchor = fixture.pane.getViewport().getViewPosition();
                    Dimension extent = fixture.pane.getViewport().getExtentSize();
                    anchor.translate(extent.width / 2, extent.height / 2);
                    fixture.zoom.setZoom(1.5, anchor);
                    fixture.pause(140);
                    fixture.assertGroupOffsets();
                    fixture.assertPersisted();
                    Map<DraggablePanel, Point> stopped = fixture.positions();
                    int committedWrites = fixture.editor.writes;
                    fixture.dispatch(MouseEvent.MOUSE_RELEASED, edge);
                    fixture.pause(130);
                    assertEquals(stopped, fixture.positions(), kind + " zoom commits layout and stops edge movement");
                    assertEquals(committedWrites, fixture.editor.writes, kind + " release after zoom does not save the same gesture twice");
                    System.out.println("CANVAS_ZOOM_INTERRUPT_PERSIST_PASS " + kind);
                }
            });
        }
    }

    @Test
    public void clearingCanvasCancelsHeldEdgeTimer() throws Exception {
        assumeTrue(NATIVE && !GraphicsEnvironment.isHeadless(), "edge timer cancellation requires a showing native canvas");
        SwingUtilities.invokeAndWait(() -> {
            try (Fixture fixture = new Fixture(1.0, Kind.MIXED)) {
                fixture.dispatch(MouseEvent.MOUSE_PRESSED, fixture.screenHeader());
                fixture.dispatch(MouseEvent.MOUSE_DRAGGED, fixture.screenEdge(Direction.LEFT));
                fixture.pause(150);
                Map<DraggablePanel, Point> before = fixture.positions();
                fixture.diagram.clear();
                Point view = fixture.pane.getViewport().getViewPosition();
                fixture.pause(140);
                before.forEach((panel, point) -> assertEquals(point, panel.getLocation(), "clear stops detached node motion"));
                assertEquals(view, fixture.pane.getViewport().getViewPosition(), "clear stops viewport timer");
                System.out.println("CANVAS_CLEAR_CANCEL_PASS");
            }
        });
    }

    private static Point difference(Point first, Point second) {
        return new Point(first.x - second.x, first.y - second.y);
    }

    private static final class Fixture implements AutoCloseable {
        final ShaderNodeDiagram diagram = new ShaderNodeDiagram();
        final Editor editor = new Editor();
        final ShaderNodePanel node = attribute("A");
        final ShaderNodePanel decoy = attribute("Outside");
        final ShaderOutputPanel reader;
        final DiagramZoomLayer zoom;
        final JScrollPane pane;
        final JLayer<?> layer;
        final JComponent glass;
        final double scale;
        final Kind kind;
        final DraggablePanel handle;
        final List<DraggablePanel> group;
        final Map<DraggablePanel, Point> offsets = new LinkedHashMap<>();
        final Map<DraggablePanel, Point> initialPositions;
        final JFrame frame;
        Component dragTarget;

        Fixture(double scale, Kind kind) {
            this.scale = scale;
            this.kind = kind;
            diagram.setLayout(null);
            diagram.setEditorParent(editor);
            diagram.addNode(node);
            diagram.addNode(decoy);
            node.setLocation(90, 110);
            decoy.setLocation(860, 660);
            reader = diagram.createInterpolatorReader(new Point(290, 120));
            if (kind == Kind.COMMENT) {
                ShaderCommentPanel comment = new ShaderCommentPanel("edge-test", "Group", new Rectangle(55, 55, 600, 360));
                diagram.loadComments(ShaderCommentPanel.encodeComments(List.of(comment)));
                handle = java.util.Arrays.stream(diagram.getComponents())
                        .filter(ShaderCommentPanel.class::isInstance).map(ShaderCommentPanel.class::cast).findFirst().orElseThrow();
                group = List.of(handle, node, reader);
            } else {
                handle = node;
                group = kind == Kind.MIXED ? List.of(node, reader) : List.of(node);
                for (DraggablePanel panel : group) {
                    diagram.select((Selectable) panel, true);
                }
            }
            diagram.setPreferredSize(new Dimension(1100, 900));
            zoom = ShaderGraphZoom.create(diagram);
            pane = new JScrollPane(zoom);
            pane.getViewport().setScrollMode(javax.swing.JViewport.SIMPLE_SCROLL_MODE);
            pane.setSize(760, 580);
            zoom.setZoom(scale, new Point());
            layer = (JLayer<?>) zoom.getComponent(0);
            glass = layer.getGlassPane();
            if (NATIVE && !GraphicsEnvironment.isHeadless()) {
                frame = new JFrame("ShaderNode edge expansion " + scale + " " + kind);
                frame.setContentPane(pane);
                frame.setSize(760, 580);
                frame.setLocation(50, 40);
                frame.setAlwaysOnTop(true);
                frame.setVisible(true);
                frame.validate();
            } else {
                frame = null;
            }
            layout();
            pane.getViewport().setViewPosition(new Point());
            pause(50);
            for (DraggablePanel panel : group) {
                offsets.put(panel, difference(panel.getLocation(), handle.getLocation()));
            }
            initialPositions = positions();
            editor.saved.clear();
        }

        void layout() {
            pane.doLayout();
            pane.getViewport().doLayout();
            zoom.doLayout();
            layer.doLayout();
            diagram.doLayout();
        }

        String label(Direction direction) {
            return kind + " " + direction + " zoom=" + scale;
        }

        Point viewportOrigin() {
            return pane.getViewport().isShowing() ? pane.getViewport().getLocationOnScreen() : new Point(200, 100);
        }

        Point canvasOrigin() {
            Point result = viewportOrigin();
            Point view = pane.getViewport().getViewPosition();
            result.translate(-view.x, -view.y);
            return result;
        }

        Point screenHeader() {
            Point origin = canvasOrigin();
            return new Point(origin.x + (int) Math.round((handle.getX() + 24) * scale),
                    origin.y + (int) Math.round((handle.getY() + 8) * scale));
        }

        Point screenPosition(DraggablePanel panel) {
            Point origin = canvasOrigin();
            return new Point(origin.x + (int) Math.round(panel.getX() * scale),
                    origin.y + (int) Math.round(panel.getY() * scale));
        }

        Point screenEdge(Direction direction) {
            Point origin = viewportOrigin();
            Dimension extent = pane.getViewport().getExtentSize();
            return new Point(origin.x + (direction.dx < 0 ? 7 : direction.dx > 0 ? extent.width - 8 : extent.width / 2),
                    origin.y + (direction.dy < 0 ? 7 : direction.dy > 0 ? extent.height - 8 : extent.height / 2));
        }

        void dispatch(int id, Point screen) {
            Point origin = canvasOrigin();
            Point visual = new Point(screen.x - origin.x, screen.y - origin.y);
            Point model = new Point((int) Math.floor(visual.x / scale), (int) Math.floor(visual.y / scale));
            Component target;
            Point local;
            if (scale != 1.0) {
                target = glass;
                local = SwingUtilities.convertPoint(zoom, visual, glass);
            } else {
                target = dragTarget;
                if (target == null) {
                    target = SwingUtilities.getDeepestComponentAt(diagram, model.x, model.y);
                    while (target != null && target != diagram && target.getMouseListeners().length == 0) {
                        target = target.getParent();
                    }
                    if (target == null) {
                        target = diagram;
                    }
                    if (id == MouseEvent.MOUSE_PRESSED) {
                        dragTarget = target;
                    }
                }
                local = SwingUtilities.convertPoint(diagram, model, target);
            }
            int button = id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1;
            int modifiers = id == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK;
            target.dispatchEvent(new MouseEvent(target, id, System.currentTimeMillis(), modifiers,
                    local.x, local.y, screen.x, screen.y, 1, false, button));
            if (id == MouseEvent.MOUSE_RELEASED) {
                dragTarget = null;
            }
        }

        Map<DraggablePanel, Point> positions() {
            Map<DraggablePanel, Point> result = new LinkedHashMap<>();
            for (Component component : diagram.getComponents()) {
                if (component instanceof DraggablePanel panel) {
                    result.put(panel, panel.getLocation());
                }
            }
            return result;
        }

        void assertGroupOffsets() {
            offsets.forEach((panel, offset) -> assertEquals(offset, difference(panel.getLocation(), handle.getLocation()),
                    "group relative offset " + ((Selectable) panel).getKey()));
        }

        void assertCanvasContainsPanels() {
            Rectangle canvas = new Rectangle(diagram.getPreferredSize());
            positions().forEach((panel, point) -> assertTrue(canvas.contains(panel.getBounds()),
                    "expanded canvas contains " + ((Selectable) panel).getKey() + " " + panel.getBounds() + " vs " + canvas));
        }

        void assertPersisted() {
            for (DraggablePanel panel : group) {
                if (panel instanceof NodePanel || panel instanceof ShaderOutputPanel) {
                    assertEquals(panel.getLocation(), editor.saved.get(((Selectable) panel).getKey()),
                            "saved moved node " + ((Selectable) panel).getKey());
                }
            }
            if (!decoy.getLocation().equals(initialPositions.get(decoy))) {
                assertEquals(decoy.getLocation(), editor.saved.get(decoy.getKey()), "rebased unselected node saved");
            }
        }

        void pause(int milliseconds) {
            SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
            Timer timer = new Timer(milliseconds, event -> loop.exit());
            timer.setRepeats(false);
            timer.start();
            loop.enter();
            layout();
        }

        void capture(String name) {
            if (frame == null) {
                return;
            }
            try {
                frame.getRootPane().paintImmediately(frame.getRootPane().getBounds());
                Path directory = Path.of(System.getProperty("shader.canvas.output", "build/shader-canvas-boundary-check/assets"));
                Files.createDirectories(directory);
                ImageIO.write(new Robot().createScreenCapture(new Rectangle(frame.getLocationOnScreen(), frame.getSize())),
                        "png", directory.resolve(name + ".png").toFile());
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        }

        @Override
        public void close() {
            if (frame != null) {
                frame.dispose();
            }
            diagram.clear();
        }
    }

    private static ShaderNodePanel attribute(String name) {
        return new ShaderNodePanel(new ShaderNodeVariable("vec3", "Attr", name), ShaderNodePanel.NodeType.Attribute);
    }

    private static final class Editor implements NodeEditor {
        final Map<String, Point> saved = new LinkedHashMap<>();
        int writes;

        @Override
        public Point getPositionFromMetaData(String key, int x, int y) {
            return new Point(saved.getOrDefault(key, new Point(x, y)));
        }

        @Override
        public void savePositionToMetaData(String key, int x, int y) {
            saved.put(key, new Point(x, y));
            writes++;
        }

        @Override
        public void makeMapping(Connection connection) {
        }

        @Override
        public void notifyRemoveConnection(Connection connection) {
        }

        @Override
        public void notifyRemoveNode(NodePanel node) {
        }

        @Override
        public void selectionChanged(Selectable selectable) {
        }

        @Override
        public void notifyDefaultValueUpdated(String name, String value) {
        }
    }
}
