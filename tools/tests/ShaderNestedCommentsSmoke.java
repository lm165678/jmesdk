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
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JLayer;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/** Nested comment gestures through the real zoom canvas; no SDK or GL startup. */
public final class ShaderNestedCommentsSmoke {
    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private static final class Graph extends ShaderNodeDiagram {
        Map<String, Point> before;
        Map<String, Point> after;

        @Override
        void persistPanelDrag(Map<String, Point> old, Map<String, Point> next) {
            before = new LinkedHashMap<>(old);
            after = new LinkedHashMap<>(next);
            super.persistPanelDrag(old, next);
        }
    }

    private static ShaderNodePanel node(Graph graph, String name, Rectangle bounds) {
        ShaderNodePanel node = new ShaderNodePanel(new ShaderNodeVariable("vec3", "Attr", name),
                ShaderNodePanel.NodeType.Attribute);
        graph.addNode(node);
        node.setBounds(bounds);
        return node;
    }

    private static Map<String, Point> positions(Graph graph) {
        Map<String, Point> result = new LinkedHashMap<>();
        for (Component item : graph.getComponents()) {
            if (item instanceof DraggablePanel panel && item instanceof Selectable selected) {
                result.put(selected.getKey(), panel.getLocation());
            }
        }
        return result;
    }

    private static ShaderCommentPanel comment(Graph graph, String title) {
        return Arrays.stream(graph.getComponents()).filter(ShaderCommentPanel.class::isInstance)
                .map(ShaderCommentPanel.class::cast).filter(item -> item.getText().equals(title))
                .findFirst().orElseThrow();
    }

    private static void move(Graph graph, DiagramZoomLayer zoom, DraggablePanel handle,
            Point delta, List<DraggablePanel> moving) {
        move(graph, zoom, handle, delta, moving, 0);
    }

    private static void move(Graph graph, DiagramZoomLayer zoom, DraggablePanel handle,
            Point delta, List<DraggablePanel> moving, int modifiers) {
        double scale = graph.getZoom();
        Map<String, Point> before = positions(graph);
        Point model = new Point(handle.getX() + 18, handle.getY() + 8);
        Point visual = new Point((int) Math.round(model.x * scale), (int) Math.round(model.y * scale));
        Point screen = new Point(200 + visual.x, 100 + visual.y);
        Component target;
        Point local;
        if (scale == 1.0) {
            target = handle;
            local = new Point(18, 8);
        } else {
            target = ((JLayer<?>) zoom.getComponent(0)).getGlassPane();
            local = SwingUtilities.convertPoint(zoom, visual, target);
        }
        int[] ids = {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_RELEASED};
        for (int id : ids) {
            int dx = id == MouseEvent.MOUSE_PRESSED ? 0 : (int) Math.round(delta.x * scale);
            int dy = id == MouseEvent.MOUSE_PRESSED ? 0 : (int) Math.round(delta.y * scale);
            target.dispatchEvent(new MouseEvent(target, id, System.currentTimeMillis(),
                    modifiers | (id == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK),
                    local.x + dx, local.y + dy, screen.x + dx, screen.y + dy, 1, false,
                    id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1));
        }
        Map<String, Point> after = positions(graph);
        before.forEach((key, start) -> {
            boolean included = moving.stream().anyMatch(panel -> ((Selectable) panel).getKey().equals(key));
            Point expected = new Point(start);
            if (included) {
                expected.translate(delta.x, delta.y);
            }
            require(expected.equals(after.get(key)), key + " delta at " + scale + ": " + after.get(key));
            if (included) {
                require(start.equals(graph.before.get(key)) && expected.equals(graph.after.get(key)),
                        "One gesture persists both undo/redo endpoints for " + key);
            }
        });
        require(graph.after.size() == moving.size(), "Each moved item persisted once");
    }

    private static void run(double scale) {
        Graph graph = new Graph();
        graph.setLayout(null);
        graph.setEditorParent(new NodeEditor() {
            public Point getPositionFromMetaData(String key, int x, int y) { return new Point(x, y); }
            public void savePositionToMetaData(String key, int x, int y) { }
            public void makeMapping(Connection connection) { }
            public void notifyRemoveConnection(Connection connection) { }
            public void notifyRemoveNode(NodePanel node) { }
            public void selectionChanged(Selectable selected) { }
            public void notifyDefaultValueUpdated(String name, String value) { }
        });
        ShaderNodePanel inside = node(graph, "Inside", new Rectangle(150, 220, 100, 70));
        ShaderNodePanel sibling = node(graph, "Sibling", new Rectangle(650, 210, 100, 70));
        node(graph, "Outside", new Rectangle(1200, 850, 100, 70));
        graph.loadComments(ShaderCommentPanel.encodeComments(List.of(
                new ShaderCommentPanel("outer", "Outer", new Rectangle(30, 30, 950, 650)),
                new ShaderCommentPanel("inner", "Inner", new Rectangle(80, 100, 460, 430)),
                new ShaderCommentPanel("deep", "Deep", new Rectangle(110, 150, 350, 300)))));
        ShaderCommentPanel outer = comment(graph, "Outer");
        ShaderCommentPanel inner = comment(graph, "Inner");
        ShaderCommentPanel deep = comment(graph, "Deep");
        graph.setPreferredSize(new Dimension(1800, 1400));
        DiagramZoomLayer zoom = ShaderGraphZoom.create(graph);
        JScrollPane pane = new JScrollPane(zoom);
        pane.setSize(1600, 1000);
        zoom.setZoom(scale, new Point());
        pane.doLayout();
        pane.getViewport().doLayout();
        zoom.doLayout();
        ((JComponent) zoom.getComponent(0)).doLayout();
        move(graph, zoom, outer, new Point(96, 64), List.of(outer, inner, deep, inside, sibling));
        move(graph, zoom, inner, new Point(40, 24), List.of(inner, deep, inside));
        move(graph, zoom, deep, new Point(32, 16), List.of(deep, inside));
        graph.selectComment(outer, false);
        graph.selectComment(inner, true);
        graph.getSelectedItems().add(inside);
        // Ctrl keeps an overlapping selection; the controller must still move each member once.
        move(graph, zoom, outer, new Point(24, 16), List.of(outer, inner, deep, inside, sibling),
                InputEvent.CTRL_DOWN_MASK);
        Map<String, Point> saved = positions(graph);
        List<ShaderCommentPanel> comments = Arrays.stream(graph.getComponents())
                .filter(ShaderCommentPanel.class::isInstance).map(ShaderCommentPanel.class::cast).toList();
        graph.loadComments(ShaderCommentPanel.encodeComments(comments));
        require(saved.equals(positions(graph)), "Nested bounds survive comment metadata roundtrip");
        graph.clear();
        System.out.println("NESTED_COMMENT_DRAG_PASS zoom=" + scale);
    }

    public static void main(String[] args) throws Exception {
        try {
            for (double scale : new double[]{0.5, 1.0, 1.25, 2.0}) {
                SwingUtilities.invokeAndWait(() -> run(scale));
            }
            System.out.println("SHADER_NESTED_COMMENTS_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
