package com.jme3.gde.materialdefinition.editor;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.ShaderNodeDefinitionKey;
import com.jme3.gde.core.editor.nodes.Connection;
import com.jme3.gde.core.editor.nodes.Diagram;
import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import com.jme3.gde.core.editor.nodes.NodePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JLayer;
import javax.swing.JLabel;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;

/** Real Swing regression: popup follows the painted node at fractional and enlarged zoom. */
public final class ShaderGraphTooltipsSmoke {
    private static JFrame frame;
    private static DiagramZoomLayer zoom;
    private static ShaderNodePanel node;

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "flat".equals(args[0])) {
            javax.swing.UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf");
        }
        DesktopAssetManager assets = new DesktopAssetManager(true);
        ShaderNodeDefinitionKey key = new ShaderNodeDefinitionKey(
                "Common/MatDefs/ShaderNodes/Basic/ConstructColor.j3sn");
        key.setLoadDocumentation(true);
        List<ShaderNodeDefinition> definitions = assets.loadAsset(key);
        ShaderNodeDefinition definition = definitions.getFirst();
        try {
            SwingUtilities.invokeAndWait(() -> {
                String content = ShaderNodeTooltips.definition(definition);
                require(content.contains("Creates a new color") && content.contains("float red")
                        && content.contains("vec4 outColor"), "Definition purpose and typed ports");
                ShaderNodePanel time = new ShaderNodePanel(new ShaderNodeVariable("float", "Time"),
                        ShaderNodePanel.NodeType.WorldParam);
                require(time.getToolTipText().contains("seconds")
                        && time.getToolTipText().contains("Not normalized to 0..1"), "Time units and range");
                require(ShaderNodeTooltips.port("Output", "float", "Time", null,
                        ShaderNodePanel.NodeType.WorldParam).contains("seconds"), "Time output hint");
                Diagram diagram = new TestDiagram();
                diagram.setLayout(null);
                node = new ShaderNodePanel(new ShaderNodeBlock(definition,
                        "Common/MatDefs/ShaderNodes/Basic/ConstructColor.j3sn"), definition);
                node.setBounds(300, 150, 240, 200);
                node.setDiagram(diagram);
                diagram.add(node);
                zoom = ShaderGraphZoom.create(diagram);
                frame = new JFrame("Shader tooltip diagnostic");
                frame.add(zoom);
                frame.setSize(1250, 800);
                frame.setLocation(30, 30);
                frame.setVisible(true);
                frame.toFront();
                frame.requestFocus();
                javax.swing.UIManager.put("ToolTipManager.enableToolTipMode", "allWindows");
                ToolTipManager.sharedInstance().setInitialDelay(30);
                ToolTipManager.sharedInstance().setReshowDelay(0);
            });
            for (double scale : new double[]{0.5, 1.25, 2.0, 1.0}) {
                AtomicReference<Point> cursor = new AtomicReference<>();
                SwingUtilities.invokeAndWait(() -> {
                    new ShaderGraphTooltips(zoom).clear();
                    zoom.setZoom(scale, new Point());
                    frame.validate();
                    JLayer<?> layer = (JLayer<?>) zoom.getComponent(0);
                    layer.doLayout();
                    node.doLayout();
                    JLabel header = findLabel(node, "ConstructColor");
                    Point model = SwingUtilities.convertPoint(header,
                            new Point(15, Math.max(2, header.getHeight() / 2)), zoom.getView());
                    Point point = zoom.getLocationOnScreen();
                    point.translate((int) Math.round(model.x * scale), (int) Math.round(model.y * scale));
                    cursor.set(point);
                });
                Thread.sleep(70);
                SwingUtilities.invokeAndWait(() -> {
                    JLayer<?> layer = (JLayer<?>) zoom.getComponent(0);
                    Component target = scale == 1.0 ? findLabel(node, "ConstructColor") : layer.getGlassPane();
                    Point local = new Point(cursor.get());
                    SwingUtilities.convertPointFromScreen(local, target);
                    for (int id : new int[]{MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_MOVED}) {
                        target.dispatchEvent(new MouseEvent(target, id, System.currentTimeMillis(), 0,
                                local.x, local.y, cursor.get().x, cursor.get().y, 0, false, MouseEvent.NOBUTTON));
                    }
                });
                Thread.sleep(650);
                SwingUtilities.invokeAndWait(() -> {
                    JToolTip tooltip = findTip();
                    require(tooltip != null, "Visible popup at zoom " + scale + " owner=" + zoom.getToolTipText());
                    require(tooltip.getTipText().contains("Creates a new color"), "Hovered node content at " + scale);
                    Point shown = tooltip.getLocationOnScreen();
                    require(Math.abs(shown.x - cursor.get().x) < 80 && Math.abs(shown.y - cursor.get().y) < 100,
                            "Popup must follow physical cursor: " + scale + " " + shown + " vs " + cursor.get());
                    System.out.println("SHADER_TOOLTIP_ZOOM_PASS " + scale + " " + shown);
                });
            }
            System.out.println("SHADER_GRAPH_TOOLTIPS_PASS");
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frame != null) {
                    frame.dispose();
                }
            });
        }
    }

    private static JToolTip findTip() {
        for (Window window : Window.getWindows()) {
            JToolTip result = findTip(window);
            if (result != null && result.isShowing()) {
                return result;
            }
        }
        return null;
    }

    private static JLabel findLabel(Container container, String text) {
        for (Component child : container.getComponents()) {
            if (child instanceof JLabel label && text.equals(label.getText())) {
                return label;
            }
            if (child instanceof Container nested) {
                JLabel found = findLabel(nested, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JToolTip findTip(Component component) {
        if (component instanceof JToolTip tooltip && tooltip.isShowing()) {
            return tooltip;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                JToolTip found = findTip(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static final class TestDiagram extends Diagram {
        @Override
        protected boolean mouseLMBPrePressedEvent(MouseEvent event) {
            return false;
        }
        @Override
        public String makeKeyForConnection(Connection connection, Object object) {
            return "test";
        }
        @Override
        protected void showEdit(NodePanel panel) {
        }
        @Override
        protected Selectable trySelect(String key) {
            return null;
        }
        @Override
        protected int calcMaxHeight() {
            return 900;
        }
        @Override
        protected int calcMaxWidth() {
            return 1400;
        }
        @Override
        public void autoLayout() {
        }
        @Override
        public void toggleUpdateThread(boolean on) {
        }
    }
}
