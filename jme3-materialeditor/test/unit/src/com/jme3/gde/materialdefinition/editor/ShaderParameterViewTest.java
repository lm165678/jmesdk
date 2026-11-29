package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.Connection;
import com.jme3.gde.core.editor.nodes.NodeEditor;
import com.jme3.gde.core.editor.nodes.NodePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import com.jme3.gde.materialdefinition.editor.ShaderNodePanel.NodeType;
import com.jme3.gde.materialdefinition.editor.previews.ColorPreview;
import com.jme3.gde.materialdefinition.editor.util.MatDefEditorUtil;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.shader.Shader.ShaderType;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

public final class ShaderParameterViewTest {
    private static final String TECHNIQUE = "Default";
    private static final String TINT = "Tint";
    private static final String SOURCE_TECHNIQUE = """
            MaterialDef Test {
                MaterialParameters {
                    Color Tint : 1.0 0.0 0.0 1.0
                }
                Technique {
                    FragmentShaderNodes {
                        ShaderNode LeftMath {
                            Definition : Math : Math.j3sn
                        }
                        ShaderNode RightMath {
                            Definition : Math : Math.j3sn
                        }
                    }
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        new ShaderParameterViewTest().sameParameterDifferentViewsAndWireLocations();
        System.out.println("SHADER_PARAMETER_REFERENCE_VIEWS_PASS");
    }

    @Test
    public void sameParameterDifferentViewsAndWireLocations() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Editor editor = new Editor();
            Fixture original = new Fixture(editor, parse(SOURCE_TECHNIQUE));
            ShaderNodePanel extra = original.diagram.duplicateParameterView(original.canonical, new Point(560, 150));
            String extraKey = extra.getKey();
            assertEquals("MatParam.Tint", original.canonical.getKey());
            assertEquals("MatParam", extra.getName());
            assertEquals(TINT, extra.getOutputConnectPoint(TINT).getText());

            original.connect(original.canonical, "LeftMath");
            original.connect(extra, "RightMath");
            assertEquals(1, original.material.getMatParams().size());
            assertEquals(2L, original.material.toString().lines().filter(line -> line.contains("= MatParam.Tint")).count());

            original.diagram.synchronizeParameterValue(TINT, "0 0.25 1 1");
            Color expected = new Color(0f, .25f, 1f, 1f);
            assertEquals(expected, color(original.canonical).getBackground());
            assertEquals(expected, color(extra).getBackground());

            String layout = original.diagram.parameterLayout();
            Fixture reopened = new Fixture(editor, parse(original.material.toString()));
            reopened.diagram.loadParameterLayout(layout);
            ShaderNodePanel reopenedCopy = (ShaderNodePanel) reopened.diagram.getNodePanel(extraKey);
            assertNotNull(reopenedCopy);
            assertEquals(new Point(560, 150), reopenedCopy.getLocation());
            reopened.diagram.loadParameterLayout(layout);
            assertSame(reopenedCopy, reopened.diagram.getNodePanel(extraKey));
            assertSame(reopened.canonical, reopened.restore("LeftMath").getStart().getNode());
            assertSame(reopenedCopy, reopened.restore("RightMath").getStart().getNode());

            reopened.diagram.removeNode(reopenedCopy);
            assertNull(reopened.diagram.getNodePanel(extraKey));
            assertEquals(1, reopened.material.getMatParams().size());
            assertEquals(1, reopened.blocks.get("LeftMath").getInputs().size());
            assertEquals(0, reopened.blocks.get("RightMath").getInputs().size());

            reopened.diagram.removeNode(reopened.canonical);
            assertEquals(1, reopened.material.getMatParams().size());
            Fixture finalReload = new Fixture(editor, parse(reopened.material.toString()));
            finalReload.diagram.loadParameterLayout(reopened.diagram.parameterLayout());
            assertNull(finalReload.diagram.getNodePanel("MatParam.Tint"));
            assertNotNull(finalReload.material.getMatParam(TINT));
        });
    }

    private static MatDefBlock parse(String serialized) {
        try {
            return new MatDefBlock(BlockLanguageParser.parse(
                    new ByteArrayInputStream(serialized.getBytes(StandardCharsets.UTF_8))).getFirst());
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
    }

    private static ColorPreview color(Container node) {
        for (Component child : node.getComponents()) {
            if (child instanceof ColorPreview preview) {
                return preview;
            }
            if (child instanceof Container container) {
                ColorPreview result = color(container);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    private static final class Fixture {
        private final MatDefBlock material;
        private final ShaderNodeDiagram diagram = new ShaderNodeDiagram();
        private final Map<String, ShaderNodeBlock> blocks = new HashMap<>();
        private final Map<String, ShaderNodePanel> math = new HashMap<>();
        private final ShaderNodePanel canonical;

        private Fixture(Editor editor, MatDefBlock material) {
            this.material = material;
            diagram.setEditorParent(editor);
            diagram.setCurrentTechniqueName(TECHNIQUE);
            ShaderNodeVariable tint = new ShaderNodeVariable("vec4", "MatParam", TINT);
            tint.setDefaultValue(material.getMatParam(TINT).getDefaultValue());
            canonical = new ShaderNodePanel(tint, NodeType.MatParam, null, true);
            diagram.addNode(canonical);
            for (ShaderNodeBlock block : material.getTechniques().getFirst().getFragmentShaderNodes()) {
                ShaderNodeDefinition definition = new ShaderNodeDefinition();
                definition.setType(ShaderType.Fragment);
                definition.getInputs().add(new ShaderNodeVariable("vec4", "color"));
                definition.getOutputs().add(new ShaderNodeVariable("vec4", "result"));
                ShaderNodePanel mathPanel = new ShaderNodePanel(block, definition);
                blocks.put(block.getName(), block);
                math.put(block.getName(), mathPanel);
                diagram.addNode(mathPanel);
            }
        }

        private void connect(ShaderNodePanel source, String target) {
            Connection connection = diagram.connect(source.getOutputConnectPoint(TINT), math.get(target).getInputConnectPoint("color"));
            diagram.notifyMappingCreation(connection);
        }

        private Connection restore(String target) {
            InputMappingBlock mapping = blocks.get(target).getInputs().getFirst();
            Connection connection = diagram.connectStored((ShaderNodeDot) canonical.getOutputConnectPoint(TINT),
                    (ShaderNodeDot) math.get(target).getInputConnectPoint("color"), mapping);
            connection.makeKey(mapping, TECHNIQUE);
            return connection;
        }
    }

    private static final class Editor implements NodeEditor {
        private final Map<String, Point> positions = new HashMap<>();

        @Override
        public Point getPositionFromMetaData(String key, int x, int y) {
            return positions.getOrDefault(key, new Point(x, y));
        }

        @Override
        public void savePositionToMetaData(String key, int x, int y) {
            positions.put(key, new Point(x, y));
        }

        @Override
        public void makeMapping(Connection connection) {
            MatDefEditorUtil.makeMapping(connection, TECHNIQUE);
        }

        @Override
        public void notifyRemoveConnection(Connection connection) {
            ((InOut) connection.getEnd().getNode()).removeInputMapping((InputMappingBlock) connection.getMapping());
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
