/*
 *  Copyright (c) 2009-2026 jMonkeyEngine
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
import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import com.jme3.gde.core.editor.nodes.DraggablePanel;
import com.jme3.gde.core.editor.nodes.NodeEditor;
import com.jme3.gde.core.editor.nodes.NodePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.editor.util.MatDefEditorUtil;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayer;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises marquee and Ctrl selection through the canvas mouse handlers.
 * Run main with -ea and -Djava.awt.headless=true for the EDT regression, or
 * -Djava.awt.headless=false -Dshader.selection.native=true for visible AWT
 * routing. Native mode captures only its own window and sends no global input.
 */
public final class ShaderGraphSelectionTest {
    private static final boolean NATIVE = Boolean.getBoolean("shader.selection.native");
    private static final double[] ZOOM_LEVELS = {0.5, 1.0, 2.0};

    public static void main(String[] args) throws Exception {
        ShaderGraphSelectionTest test = new ShaderGraphSelectionTest();
        if (!Boolean.getBoolean("shader.selection.deleteOnly")) {
            test.marqueeMatchesCtrlSelectionAndMovesTheWholeGroup();
            test.reverseAndPartialMarqueeRespectSelectionModifiers();
        }
        test.deleteReaderAndOutputPreservesOtherViewsAndReloadState();
        System.out.println("SHADER_GRAPH_MARQUEE_GROUP_SELECTION_PASS");
        if (NATIVE) {
            System.exit(0);
        }
    }

    @Test
    public void marqueeMatchesCtrlSelectionAndMovesTheWholeGroup() throws Exception {
        for (double scale : ZOOM_LEVELS) {
            SwingUtilities.invokeAndWait(() -> {
                try (Fixture fixture = new Fixture(scale)) {
                    Rectangle bounds = fixture.groupBounds();
                    fixture.marquee(new Point(bounds.x - 12, bounds.y - 12),
                            new Point(bounds.x + bounds.width + 12, bounds.y + bounds.height + 12), 0);
                    fixture.assertSelected(fixture.group, "marquee at " + scale);
                    fixture.assertGroupMove(fixture.normal, new Point(32, 24));
                    fixture.capture("marquee-normal-drag-" + scale);

                    fixture.click(new Point(20, 20), 0);
                    assertTrue(fixture.diagram.getSelectedItems().isEmpty(), "blank click clears selection");
                    for (DraggablePanel panel : fixture.group) {
                        fixture.click(fixture.header(panel), InputEvent.CTRL_DOWN_MASK);
                    }
                    fixture.assertSelected(fixture.group, "Ctrl at " + scale);
                    fixture.assertGroupMove(fixture.reader, new Point(28, 20));
                    fixture.capture("ctrl-reader-drag-" + scale);
                }
            });
        }
    }

    @Test
    public void reverseAndPartialMarqueeRespectSelectionModifiers() throws Exception {
        for (double scale : ZOOM_LEVELS) {
            SwingUtilities.invokeAndWait(() -> {
                try (Fixture fixture = new Fixture(scale)) {
                    fixture.click(fixture.header(fixture.outside), 0);
                    Rectangle bounds = fixture.groupBounds();
                    Point topLeft = new Point(bounds.x - 12, bounds.y - 12);
                    Point bottomRight = new Point(bounds.x + bounds.width + 12, bounds.y + bounds.height + 12);
                    fixture.marquee(bottomRight, topLeft, InputEvent.CTRL_DOWN_MASK);
                    List<DraggablePanel> all = new ArrayList<>(fixture.group);
                    all.add(fixture.outside);
                    fixture.assertSelected(all, "additive reverse marquee at " + scale);

                    fixture.click(fixture.header(fixture.reader), InputEvent.SHIFT_DOWN_MASK);
                    all.remove(fixture.reader);
                    fixture.assertSelected(all, "Shift subtracts one node at " + scale);
                    fixture.drag(fixture.reader, new Point(24, 16), InputEvent.SHIFT_DOWN_MASK);
                    // Shift on an unselected node adds it; clicking it again removes it.
                    assertTrue(fixture.diagram.getSelectedItems().contains(fixture.reader));
                    fixture.click(fixture.header(fixture.reader), InputEvent.SHIFT_DOWN_MASK);
                    assertFalse(fixture.diagram.getSelectedItems().contains(fixture.reader));

                    fixture.click(new Point(20, 20), 0);
                    Point partialStart = new Point(fixture.normal.getX() - 4, fixture.normal.getY() - 4);
                    Point partialEnd = new Point(fixture.normal.getX() + 18, fixture.normal.getY() + 10);
                    fixture.marquee(partialStart, partialEnd, 0);
                    fixture.assertSelected(List.of(fixture.normal), "partial overlap at " + scale);
                    fixture.capture("partial-selection-" + scale);
                }
            });
        }
    }

    @Test
    public void deleteReaderAndOutputPreservesOtherViewsAndReloadState() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (Fixture fixture = new Fixture(1.0)) {
                ShaderInterpolatorState.Channel declared = fixture.diagram.configureInterpolator(null, "windPhase", "float");
                ShaderNodeDefinition definition = new ShaderNodeDefinition();
                definition.setName("Consumer");
                definition.setType(Shader.ShaderType.Fragment);
                definition.getInputs().add(new ShaderNodeVariable("vec4", "first"));
                definition.getInputs().add(new ShaderNodeVariable("vec4", "second"));
                definition.getOutputs().add(new ShaderNodeVariable("vec4", "out"));
                ShaderNodePanel consumer = new ShaderNodePanel(new ShaderNodeBlock(definition, "Test.j3sn"), definition);
                fixture.diagram.addNode(consumer);
                consumer.setLocation(740, 200);
                ShaderNodeDot first = (ShaderNodeDot) consumer.getInputConnectPoint("first");
                ShaderNodeDot second = (ShaderNodeDot) consumer.getInputConnectPoint("second");
                Connection firstLink = fixture.diagram.connect(
                        fixture.reader.channelPort(ShaderInterpolatorState.POSITION_ID), first);
                fixture.diagram.notifyMappingCreation(firstLink);
                Connection secondLink = fixture.diagram.connect(
                        fixture.secondReader.channelPort(ShaderInterpolatorState.POSITION_ID), second);
                fixture.diagram.notifyMappingCreation(secondLink);
                ShaderNodeDot output = (ShaderNodeDot) consumer.getOutputConnectPoint("out");
                Connection finalLink = fixture.diagram.connect(output, fixture.pixel.globalPort("color", true));
                fixture.diagram.notifyMappingCreation(finalLink);
                String before = fixture.diagram.interpolatorLayout();
                Object deleteKey = fixture.diagram.getInputMap(JComponent.WHEN_FOCUSED)
                        .get(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
                assertEquals("deleteSelection", deleteKey);
                assertEquals(deleteKey, fixture.diagram.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                        .get(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0)));
                fixture.click(fixture.header(fixture.reader), 0);
                if (NATIVE) {
                    confirmDeletion(() -> pressDelete(fixture.reader), JOptionPane.OK_OPTION);
                } else {
                    fixture.diagram.removeCustomSelectable(fixture.reader);
                }
                assertEquals(null, fixture.reader.getParent(), "reader view removed");
                assertEquals(fixture.diagram, fixture.secondReader.getParent(), "other reader remains");
                assertEquals(null, firstLink.getParent(), "reader incident mapping removed");
                assertEquals(fixture.diagram, secondLink.getParent(), "other reader mapping remains");
                assertEquals(2, ShaderInterpolatorState.decode(before).readers().size());
                String after = fixture.diagram.interpolatorLayout();
                assertEquals(1, ShaderInterpolatorState.decode(after).readers().size());
                assertEquals(List.of(declared), ShaderInterpolatorState.decode(after).channels(),
                        "shared channel declaration survives reader deletion");
                assertTrue(fixture.secondReader.channelPort(declared.id()) != null,
                        "remaining reader still exposes the shared declaration");
                fixture.diagram.getSelectedItems().clear();
                fixture.click(fixture.header(fixture.pixel), 0);
                if (NATIVE) {
                    confirmDeletion(() -> pressDelete(fixture.pixel), JOptionPane.OK_OPTION);
                } else {
                    fixture.diagram.removeCustomSelectable(fixture.pixel);
                }
                assertEquals(null, finalLink.getParent(), "terminal incident mapping removed");
                assertEquals(null, fixture.pixel.getParent(), "pixel output removed");
                ShaderNodeDiagram reloaded = new ShaderNodeDiagram();
                reloaded.setEditorParent(new TestEditor());
                reloaded.setStageOutputs(new ShaderOutputPanel(Shader.ShaderType.Vertex),
                        new ShaderOutputPanel(Shader.ShaderType.Fragment));
                reloaded.loadInterpolatorLayout(fixture.diagram.interpolatorLayout());
                assertTrue(java.util.Arrays.stream(reloaded.getComponents()).noneMatch(component ->
                        component instanceof ShaderOutputPanel card && "FSOutput".equals(card.getKey())),
                        "deleted terminal stays hidden after reload");
                assertEquals(1L, java.util.Arrays.stream(reloaded.getComponents()).filter(component ->
                        component instanceof ShaderOutputPanel card && card.readerId() != null).count());
                reloaded.clear();
                if (NATIVE) {
                    fixture.diagram.getSelectedItems().clear();
                    fixture.click(fixture.header(fixture.normal), 0);
                    confirmDeletion(() -> pressDelete(fixture.normal), JOptionPane.CANCEL_OPTION);
                    assertEquals(fixture.diagram, fixture.normal.getParent(), "cancel preserves ordinary node");
                    assertTrue(fixture.diagram.getSelectedItems().contains(fixture.normal), "cancel preserves selection");
                }
                fixture.diagram.getSelectedItems().clear();
                fixture.click(fixture.header(fixture.normal), 0);
                fixture.click(fixture.header(fixture.secondReader), InputEvent.CTRL_DOWN_MASK);
                fixture.click(fixture.header(fixture.vertex), InputEvent.CTRL_DOWN_MASK);
                fixture.assertSelected(List.of(fixture.normal, fixture.secondReader, fixture.vertex),
                        "mixed ordinary/reader/terminal deletion selection");
                if (NATIVE) {
                    confirmDeletion(() -> pressDelete(fixture.secondReader), JOptionPane.OK_OPTION);
                } else {
                    fixture.diagram.removeNode(fixture.normal);
                    fixture.diagram.removeCustomSelectable(fixture.secondReader);
                    fixture.diagram.removeCustomSelectable(fixture.vertex);
                }
                assertEquals(null, fixture.normal.getParent());
                assertEquals(null, fixture.secondReader.getParent());
                assertEquals(null, fixture.vertex.getParent());
                assertEquals(fixture.diagram, fixture.other.getParent(), "unselected ordinary node remains");
                assertEquals(fixture.diagram, consumer.getParent(), "unselected consumer remains");
                assertEquals(fixture.diagram, fixture.outside.getParent(), "unselected outside node remains");
                fixture.capture("reader-output-delete");
            }
        });
        System.out.println("SHADER_GRAPH_DELETE_VIEWS_PASS");
    }

    private static void pressDelete(Component component) {
        KeyEvent event = new KeyEvent(component, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                0, KeyEvent.VK_DELETE, KeyEvent.CHAR_UNDEFINED);
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(component, event);
        assertTrue(event.isConsumed(), "Delete key was handled by the node/ancestor binding");
    }

    private static void confirmDeletion(Runnable action, int choice) {
        boolean[] confirmed = {false};
        int[] attempts = {0};
        Timer timer = new Timer(100, event -> {
            for (java.awt.Window window : java.awt.Window.getWindows()) {
                if (window instanceof JDialog dialog && dialog.isShowing()
                        && "Delete Selected".equals(dialog.getTitle())) {
                    JOptionPane pane = findOptionPane(dialog);
                    if (pane != null) {
                        confirmed[0] = true;
                        pane.setValue(choice);
                        ((Timer) event.getSource()).stop();
                        return;
                    }
                }
            }
            if (++attempts[0] > 50) {
                for (java.awt.Window window : java.awt.Window.getWindows()) {
                    if (window instanceof JDialog dialog) {
                        dialog.dispose();
                    }
                }
                ((Timer) event.getSource()).stop();
            }
        });
        timer.start();
        try {
            action.run();
        } finally {
            timer.stop();
        }
        assertTrue(confirmed[0], "exactly one targeted confirmation was displayed");
    }

    private static JOptionPane findOptionPane(java.awt.Container container) {
        for (Component child : container.getComponents()) {
            if (child instanceof JOptionPane pane) {
                return pane;
            }
            if (child instanceof java.awt.Container nested) {
                JOptionPane pane = findOptionPane(nested);
                if (pane != null) {
                    return pane;
                }
            }
        }
        return null;
    }

    private static final class Fixture implements AutoCloseable {
        private final ShaderNodeDiagram diagram = new ShaderNodeDiagram();
        private final TestEditor editor = new TestEditor();
        private final DiagramZoomLayer zoom;
        private final JComponent glass;
        private final double scale;
        private final ShaderNodePanel normal;
        private final ShaderNodePanel other;
        private final ShaderNodePanel outside;
        private final ShaderOutputPanel vertex;
        private final ShaderOutputPanel pixel;
        private final ShaderOutputPanel reader;
        private final ShaderOutputPanel secondReader;
        private final List<DraggablePanel> group;
        private final JFrame frame;
        private Component dragTarget;

        Fixture(double scale) {
            this.scale = scale;
            diagram.setLayout(null);
            diagram.setEditorParent(editor);
            normal = attribute("A");
            other = attribute("B");
            outside = attribute("Outside");
            diagram.addNode(normal);
            diagram.addNode(other);
            diagram.addNode(outside);
            vertex = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            vertex.addGlobal(new ShaderNodeVariable("vec4", "position"));
            pixel = new ShaderOutputPanel(Shader.ShaderType.Fragment);
            pixel.addGlobal(new ShaderNodeVariable("vec4", "color"));
            diagram.setStageOutputs(vertex, pixel);
            reader = diagram.createInterpolatorReader(new Point(500, 140));
            secondReader = diagram.createInterpolatorReader(new Point(500, 320));
            normal.setLocation(100, 140);
            other.setLocation(280, 140);
            outside.setLocation(850, 620);
            vertex.setLocation(100, 300);
            pixel.setLocation(280, 300);
            reader.setLocation(500, 140);
            secondReader.setLocation(500, 320);
            group = List.of(normal, other, vertex, pixel, reader, secondReader);
            diagram.setPreferredSize(new Dimension(1200, 1000));
            zoom = ShaderGraphZoom.create(diagram);
            JScrollPane pane = new JScrollPane(zoom);
            pane.getViewport().setScrollMode(javax.swing.JViewport.SIMPLE_SCROLL_MODE);
            pane.setSize(1450, 1000);
            zoom.setZoom(scale, new Point());
            pane.doLayout();
            pane.getViewport().doLayout();
            zoom.doLayout();
            JLayer<?> layer = (JLayer<?>) zoom.getComponent(0);
            layer.doLayout();
            glass = layer.getGlassPane();
            if (NATIVE && !GraphicsEnvironment.isHeadless()) {
                frame = new JFrame("ShaderNode marquee regression " + scale);
                frame.setContentPane(pane);
                frame.setSize(1450, 1000);
                frame.setLocation(40, 30);
                frame.setAlwaysOnTop(true);
                frame.setVisible(true);
                frame.validate();
                layer.doLayout();
            } else {
                frame = null;
            }
            editor.saved.clear();
        }

        Rectangle groupBounds() {
            Rectangle bounds = null;
            for (DraggablePanel panel : group) {
                bounds = bounds == null ? panel.getBounds() : bounds.union(panel.getBounds());
            }
            return bounds;
        }

        Point header(DraggablePanel panel) {
            return new Point(panel.getX() + 30, panel.getY() + 8);
        }

        void marquee(Point start, Point end, int modifiers) {
            dispatch(MouseEvent.MOUSE_PRESSED, start, modifiers);
            dispatch(MouseEvent.MOUSE_DRAGGED, end, modifiers);
            dispatch(MouseEvent.MOUSE_RELEASED, end, modifiers);
        }

        void click(Point point, int modifiers) {
            dispatch(MouseEvent.MOUSE_PRESSED, point, modifiers);
            dispatch(MouseEvent.MOUSE_RELEASED, point, modifiers);
        }

        void drag(DraggablePanel panel, Point offset, int modifiers) {
            Point start = header(panel);
            Point end = new Point(start.x + offset.x, start.y + offset.y);
            dispatch(MouseEvent.MOUSE_PRESSED, start, modifiers);
            dispatch(MouseEvent.MOUSE_DRAGGED, end, modifiers);
            dispatch(MouseEvent.MOUSE_RELEASED, end, modifiers);
        }

        Map<DraggablePanel, Point> positions() {
            Map<DraggablePanel, Point> result = new HashMap<>();
            for (DraggablePanel panel : group) {
                result.put(panel, panel.getLocation());
            }
            result.put(outside, outside.getLocation());
            return result;
        }

        void assertSelected(List<? extends DraggablePanel> expected, String message) {
            assertEquals(new LinkedHashSet<>(expected), new LinkedHashSet<>(diagram.getSelectedItems()), message);
            assertEquals(expected.size(), diagram.getSelectedItems().size(), "selection has no duplicate entries");
        }

        void assertGroupMove(DraggablePanel handle, Point offset) {
            Map<DraggablePanel, Point> before = positions();
            editor.saved.clear();
            drag(handle, offset, 0);
            for (DraggablePanel panel : group) {
                Point expected = new Point(before.get(panel));
                expected.translate(offset.x, offset.y);
                assertEquals(expected, panel.getLocation(), "selected group delta " + ((Selectable) panel).getKey());
                assertEquals(expected, editor.saved.get(((Selectable) panel).getKey()),
                        "moved metadata " + ((Selectable) panel).getKey());
            }
            assertEquals(before.get(outside), outside.getLocation(), "unselected node stays still");
            assertFalse(editor.saved.containsKey(outside.getKey()), "unselected position is not persisted");
        }

        void dispatch(int id, Point modelPoint, int modifiers) {
            Point visual = new Point((int) Math.round(modelPoint.x * scale), (int) Math.round(modelPoint.y * scale));
            Component target;
            Point local;
            if (scale != 1.0) {
                target = glass;
                local = visual;
            } else {
                target = dragTarget;
                if (target == null) {
                    target = SwingUtilities.getDeepestComponentAt(diagram, modelPoint.x, modelPoint.y);
                    while (target != null && target != diagram && target.getMouseListeners().length == 0) {
                        target = target.getParent();
                    }
                    if (target == null) {
                        target = diagram;
                    }
                }
                local = SwingUtilities.convertPoint(diagram, modelPoint, target);
                if (id == MouseEvent.MOUSE_PRESSED) {
                    dragTarget = target;
                }
            }
            Point origin = zoom.isShowing() ? zoom.getLocationOnScreen() : new Point(200, 100);
            int button = id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1;
            int down = id == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK;
            target.dispatchEvent(new MouseEvent(target, id, System.currentTimeMillis(), modifiers | down,
                    local.x, local.y, origin.x + visual.x, origin.y + visual.y, 1, false, button));
            if (id == MouseEvent.MOUSE_RELEASED) {
                dragTarget = null;
            }
        }

        void capture(String name) {
            if (frame != null) {
                try {
                    frame.getRootPane().paintImmediately(frame.getRootPane().getBounds());
                    java.awt.SecondaryLoop settle = java.awt.Toolkit.getDefaultToolkit()
                            .getSystemEventQueue().createSecondaryLoop();
                    Timer timer = new Timer(400, event -> settle.exit());
                    timer.setRepeats(false);
                    timer.start();
                    settle.enter();
                    Path path = Path.of(System.getProperty("shader.selection.output", "build/shader-node-selection-check/assets"));
                    Files.createDirectories(path);
                    Rectangle bounds = new Rectangle(frame.getLocationOnScreen(), frame.getSize());
                    ImageIO.write(new Robot().createScreenCapture(bounds), "png", path.resolve(name + ".png").toFile());
                } catch (Exception exception) {
                    throw new AssertionError(exception);
                }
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

    private static final class TestEditor implements NodeEditor {
        private final Map<String, Point> saved = new HashMap<>();

        @Override
        public Point getPositionFromMetaData(String key, int x, int y) {
            return new Point(saved.getOrDefault(key, new Point(x, y)));
        }

        @Override
        public void savePositionToMetaData(String key, int x, int y) {
            saved.put(key, new Point(x, y));
        }

        @Override
        public void makeMapping(Connection connection) {
            MatDefEditorUtil.makeMapping(connection, "Default");
        }

        @Override
        public void notifyRemoveConnection(Connection connection) {
            if (connection.getMapping() instanceof InputMappingBlock input) {
                ((InOut) connection.getEnd().getNode()).removeInputMapping(input);
            }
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
