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

import com.jme3.asset.AssetKey;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.ShaderNodeDefinitionKey;
import com.jme3.asset.plugins.ClasspathLocator;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.editor.nodes.Connection;
import com.jme3.gde.core.editor.nodes.NodeEditor;
import com.jme3.gde.core.editor.nodes.NodePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import com.jme3.gde.materialdefinition.editor.util.MatDefEditorUtil;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.TechniqueBlock;
import com.jme3.gde.materialdefinition.utils.GBufferOutputNode;
import com.jme3.material.MaterialDef;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.material.plugins.ShaderNodeDefinitionLoader;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ShaderGraphDiagramTest {
    @Test
    void routesAndEditsNativeMappingsThroughStageCards() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TestDiagram graph = new TestDiagram();
            graph.setLayout(null);
            graph.setEditorParent(new TestEditor());
            graph.setCurrentTechniqueName("Default");
            graph.setSize(1000, 700);
            ShaderOutputPanel vertex = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            vertex.addGlobal(new ShaderNodeVariable("vec4", "position"));
            vertex.setLocation(390, 30);
            ShaderOutputPanel fragment = new ShaderOutputPanel(Shader.ShaderType.Fragment);
            fragment.addGlobal(new ShaderNodeVariable("vec4", "color"));
            fragment.setLocation(735, 370);
            graph.setStageOutputs(vertex, fragment);
            NodePanel v = addNode(graph, Shader.ShaderType.Vertex, "V", 20, 24,
                    List.of(new ShaderNodeVariable("vec3", "in")),
                    List.of(new ShaderNodeVariable("vec4", "position"), new ShaderNodeVariable("vec2", "uv"),
                            new ShaderNodeVariable("int", "index")));
            NodePanel f1 = addNode(graph, Shader.ShaderType.Fragment, "One", 650, 33,
                    List.of(new ShaderNodeVariable("vec2", "in")),
                    List.of(new ShaderNodeVariable("vec4", "out")));
            NodePanel f2 = addNode(graph, Shader.ShaderType.Fragment, "Two", 215, 350,
                    List.of(new ShaderNodeVariable("vec2", "in"), new ShaderNodeVariable("int", "mode")),
                    List.of(new ShaderNodeVariable("vec4", "out")));
            NodePanel alternate = addNode(graph, Shader.ShaderType.Vertex, "Alternate", 20, 470,
                    List.of(), List.of(new ShaderNodeVariable("vec2", "altUv")));
            layout(graph);
            ShaderNodeDot uv = output(v, "uv");
            ShaderNodeDot position = output(v, "position");
            ShaderNodeDot clip = graph.findGlobalPort(Shader.ShaderType.Vertex, "position", true);
            ShaderNodeDot color = graph.findGlobalPort(Shader.ShaderType.Fragment, "color", true);

            assertFalse(output(f1, "out").canConnect(input(v, "in")));
            assertFalse(output(v, "index").canConnect(input(f2, "mode")));
            assertFalse(position.canConnect(color));
            assertTrue(position.canConnect(clip));
            assertTrue(uv.canConnect(input(f1, "in")));
            drag(position, clip);
            assertInstanceOf(OutputMappingBlock.class, graph.connections().getFirst().getMapping());

            ShaderInterpolatorState.Channel channel = graph.configureInterpolator(null, "uvBridge", "vec2");
            ShaderOutputPanel firstReader = graph.createInterpolatorReader(new Point(420, 310));
            ShaderOutputPanel secondReader = graph.createInterpolatorReader(new Point(20, 150));
            ShaderNodeDot provider = vertex.channelPort(channel.id());
            ShaderNodeDot firstRead = firstReader.channelPort(channel.id());
            ShaderNodeDot secondRead = secondReader.channelPort(channel.id());
            assertFalse(firstRead.canConnect(input(f1, "in")));
            assertFalse(output(v, "index").canConnect(provider));
            assertTrue(uv.canConnect(provider));
            drag(uv, provider);
            assertTrue(provider.isConnected());
            assertTrue(uv.isConnected());
            assertTrue(firstRead.canConnect(input(f1, "in")));
            assertFalse(secondRead.canConnect(input(v, "in")));
            drag(firstRead, input(f1, "in"));
            drag(secondRead, input(f2, "in"));
            assertEquals(3, graph.connections().size());

            ShaderGraphConnection first = (ShaderGraphConnection) graph.connections().get(1);
            ShaderGraphConnection second = (ShaderGraphConnection) graph.connections().get(2);
            assertSame(uv, first.getStart());
            assertSame(uv, second.getStart());
            assertSame(firstRead, first.visibleSource());
            assertSame(secondRead, second.visibleSource());
            assertSame(input(f1, "in"), first.getEnd());
            assertSame(input(f2, "in"), second.getEnd());
            assertTrue(firstRead.isConnected());
            assertTrue(secondRead.isConnected());
            InputMappingBlock mapping = assertInstanceOf(InputMappingBlock.class, second.getMapping());
            assertEquals("V", mapping.getRightNameSpace());
            assertEquals("uv", mapping.getRightVar());
            assertEquals("Two", mapping.getLeftNameSpace());
            mapping.setCondition("UseSecond");
            assertEquals("Default/Two.in=V.uv:UseSecond", second.getKey());

            graph.configureInterpolator(channel.id(), "sharedUV", "vec2");
            assertEquals("sharedUV", provider.getText());
            assertEquals("sharedUV", firstRead.getText());
            assertEquals("sharedUV", secondRead.getText());
            assertEquals(3, graph.connections().size());
            ShaderInterpolatorState saved = ShaderInterpolatorState.decode(graph.interpolatorLayout());
            assertTrue(saved.bindings().stream().anyMatch(binding -> second.getKey().equals(binding.mappingKey())
                    && secondReader.readerId().equals(binding.readerId())));

            mapping.setLeftVarSwizzle("xy");
            ShaderNodeDot replacement = output(alternate, "altUv");
            drag(replacement, provider);
            assertSame(replacement, first.getStart());
            assertSame(replacement, second.getStart());
            assertSame(firstRead, first.visibleSource());
            assertSame(secondRead, second.visibleSource());
            assertEquals("UseSecond", mapping.getCondition());
            assertEquals("xy", mapping.getLeftVarSwizzle());
            assertEquals("Default/Two.in.xy=Alternate.altUv:UseSecond", second.getKey());

            Rectangle before = second.getBounds();
            secondReader.setLocation(70, 185);
            graph.refreshConnectionRoutes();
            assertNotEquals(before, second.getBounds());
            graph.removeLink(first);
            assertFalse(firstRead.isConnected());
            assertTrue(secondRead.isConnected());
            graph.configureInterpolator(channel.id(), "sharedUV", "vec3");
            assertEquals("vec3", firstRead.getType());
            assertEquals("vec3", secondRead.getType());
            assertFalse(provider.isConnected());
            assertFalse(secondRead.isConnected());
            assertEquals(1, graph.connections().size());
            graph.removeInterpolator(channel.id());
            assertNull(vertex.channelPort(channel.id()));
            assertNull(firstReader.channelPort(channel.id()));
            assertNull(secondReader.channelPort(channel.id()));
            assertEquals("Screen Position", firstReader.channelPort(ShaderInterpolatorState.POSITION_ID).getText());
            assertTrue(secondReader.channelPort(ShaderInterpolatorState.DEPTH_ID) != null);
            drag(output(f2, "out"), color);
            OutputMappingBlock colorMapping = assertInstanceOf(OutputMappingBlock.class,
                    graph.connections().getLast().getMapping());
            assertEquals("Global", colorMapping.getLeftNameSpace());
            assertEquals("color", colorMapping.getLeftVar());

            var graphics = new BufferedImage(1000, 700, BufferedImage.TYPE_INT_ARGB).createGraphics();
            graph.paint(graphics);
            graphics.dispose();
            graph.clear();
        });
    }

    @Test
    void closeEdgesAndReverseEdgesReachTheInputPort() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TestDiagram graph = new TestDiagram();
            graph.setLayout(null);
            ShaderOutputPanel vertex = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            vertex.addGlobal(new ShaderNodeVariable("vec4", "position"));
            vertex.setLocation(140, 11);
            graph.setStageOutputs(vertex, new ShaderOutputPanel(Shader.ShaderType.Fragment));
            NodePanel v = addNode(graph, Shader.ShaderType.Vertex, "V", 20, 20, List.of(),
                    List.of(new ShaderNodeVariable("vec4", "out")));
            layout(graph);
            ShaderNodeDot output = output(v, "out");
            ShaderNodeDot input = graph.findGlobalPort(Shader.ShaderType.Vertex, "position", true);
            assertRouteEndpoints(output, input);
            vertex.setLocation(90, 31);
            assertRouteEndpoints(output, input);
            Rectangle reverse = ShaderGraphConnection.route(output, input.getEndLocation(), vertex.getBounds()).getBounds();
            assertTrue(reverse.y < v.getY());
            assertTrue(reverse.getMaxY() <= Math.max(output.getStartLocation().y, input.getEndLocation().y));
            graph.clear();
        });
    }

    @Test
    void keepsLegacyGlobalReadsSeparateAndPreservesGroupedLayout() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TestDiagram graph = new TestDiagram();
            graph.setLayout(null);
            graph.setEditorParent(new TestEditor());
            graph.setCurrentTechniqueName("Default");
            graph.setSize(1400, 1000);
            ShaderOutputPanel vertex = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            vertex.addGlobal(new ShaderNodeVariable("vec4", "position"));
            vertex.setLocation(580, 65);
            ShaderOutputPanel fragment = new ShaderOutputPanel(Shader.ShaderType.Fragment);
            fragment.addGlobal(new ShaderNodeVariable("vec4", "color"));
            fragment.setLocation(900, 120);
            graph.setStageOutputs(vertex, fragment);
            NodePanel node = addNode(graph, Shader.ShaderType.Vertex, "Projector", 310, 120,
                    List.of(new ShaderNodeVariable("vec3", "position")),
                    List.of(new ShaderNodeVariable("vec4", "clip")));
            NodePanel loose = addNode(graph, Shader.ShaderType.Fragment, "Colorize", 730, 700, List.of(),
                    List.of(new ShaderNodeVariable("vec4", "color")));
            layout(graph);

            assertNull(vertex.globalPort("position", false));
            ShaderNodeDot legacy = graph.findGlobalPort(Shader.ShaderType.Vertex, "position", false);
            assertEquals("VSGlobals", ((ShaderOutputPanel) legacy.getNode()).getKey());
            drag(legacy, input(node, "position"));
            InputMappingBlock mapping = assertInstanceOf(InputMappingBlock.class, graph.connections().getFirst().getMapping());
            assertEquals("Global", mapping.getRightNameSpace());
            assertEquals("position", mapping.getRightVar());
            assertEquals("xyz", mapping.getRightVarSwizzle());

            Rectangle group = new Rectangle(290, 45, 560, 460);
            ShaderCommentPanel comment = new ShaderCommentPanel("group", "Projection", group);
            graph.loadComments(ShaderCommentPanel.encodeComments(List.of(comment)));
            ShaderCommentPanel loaded = assertInstanceOf(ShaderCommentPanel.class, graph.comment("Comment.group"));
            Point start = node.getLocation();
            Point cardStart = vertex.getLocation();
            Point looseStart = loose.getLocation();
            graph.autoLayout();
            assertEquals(group, loaded.getBounds());
            assertEquals(start, node.getLocation());
            assertEquals(cardStart, vertex.getLocation());
            assertNotEquals(looseStart, loose.getLocation());
            assertFalse(group.intersects(loose.getBounds()));

            loaded.dispatchEvent(new MouseEvent(loaded, MouseEvent.MOUSE_PRESSED, 0,
                    InputEvent.BUTTON1_DOWN_MASK, 15, 10, 305, 55, 1, false, MouseEvent.BUTTON1));
            loaded.dispatchEvent(new MouseEvent(loaded, MouseEvent.MOUSE_DRAGGED, 0,
                    InputEvent.BUTTON1_DOWN_MASK, 45, 25, 335, 70, 0, false, MouseEvent.NOBUTTON));
            loaded.dispatchEvent(new MouseEvent(loaded, MouseEvent.MOUSE_RELEASED, 0,
                    0, 15, 10, 335, 70, 1, false, MouseEvent.BUTTON1));
            assertEquals(new Point(cardStart.x + 30, cardStart.y + 15), vertex.getLocation());
            assertEquals(new Point(start.x + 30, start.y + 15), node.getLocation());
            graph.clear();
        });
    }

    @Test
    void restoresNamedUnconnectedInterpolatorsFromEditorMetadata() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TestDiagram graph = new TestDiagram();
            graph.setLayout(null);
            graph.setCurrentTechniqueName("Custom");
            ShaderOutputPanel vertex = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            graph.setStageOutputs(vertex, new ShaderOutputPanel(Shader.ShaderType.Fragment));
            addNode(graph, Shader.ShaderType.Vertex, "UserShader", 30, 90, List.of(),
                    List.of(new ShaderNodeVariable("vec3", "projected")));
            ShaderInterpolatorState.Channel channel = graph.configureInterpolator(null, "ProjectCoordinates", "vec3");
            ShaderOutputPanel reader = graph.createInterpolatorReader(new Point(470, 250));
            String readerId = reader.readerId();
            String serialized = graph.interpolatorLayout();
            graph.clear();

            ShaderOutputPanel restored = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            graph.setStageOutputs(restored, new ShaderOutputPanel(Shader.ShaderType.Fragment));
            addNode(graph, Shader.ShaderType.Vertex, "UserShader", 30, 90, List.of(),
                    List.of(new ShaderNodeVariable("vec3", "projected")));
            graph.loadInterpolatorLayout(serialized);
            ShaderOutputPanel restoredReader = assertInstanceOf(ShaderOutputPanel.class,
                    graph.comment("InterpolatorReader." + readerId));
            assertEquals(new Point(470, 250), restoredReader.getLocation());
            assertEquals("ProjectCoordinates", restored.channelPort(channel.id()).getText());
            assertEquals("ProjectCoordinates", restoredReader.channelPort(channel.id()).getText());
            assertFalse(restoredReader.channelPort(channel.id()).isConnected());
            assertEquals(serialized, graph.interpolatorLayout());
            graph.clear();
        });
    }

    @Test
    void customDefinitionPortsRemainNativeAndRefreshAfterFileChanges(@TempDir Path assets) throws Exception {
        Path definition = assets.resolve("UserNodes.j3sn");
        String template = """
                ShaderNodeDefinitions {
                    ShaderNodeDefinition WindOffsetVert {
                        Type: Vertex
                        Shader GLSL150: User.vert
                        Output {
                            vec4 clip
                            vec2 outPhase
                %s
                        }
                    }
                    ShaderNodeDefinition CustomFrag {
                        Type: Fragment
                        Shader GLSL150: User.frag
                        Input {
                            vec2 windPhase
                            vec4 pixelPosition
                            float pixelDepth
                %s
                        }
                        Output {
                            vec4 rgba
                        }
                    }
                }
                """;
        Files.writeString(definition, template.formatted("", ""));
        DesktopAssetManager manager = new DesktopAssetManager(false);
        manager.registerLocator(assets.toString(), FileLocator.class);
        manager.registerLoader(ShaderNodeDefinitionLoader.class, "j3sn");
        List<ShaderNodeDefinition> definitions = manager.loadAsset(new ShaderNodeDefinitionKey("UserNodes.j3sn"));
        ShaderNodeDefinition vertexDefinition = definitions.get(0);
        ShaderNodeDefinition fragmentDefinition = definitions.get(1);
        TechniqueBlock model = new TechniqueBlock("Default");
        ShaderNodeBlock vertexModel = new ShaderNodeBlock(vertexDefinition, "UserNodes.j3sn");
        ShaderNodeBlock fragmentModel = new ShaderNodeBlock(fragmentDefinition, "UserNodes.j3sn");
        model.addVertexShaderNode(vertexModel);
        model.addFragmentShaderNode(fragmentModel);
        vertexModel.addOutputMapping(new OutputMappingBlock("position", "clip", null, null, "Global", "WindOffsetVert", null));
        fragmentModel.addOutputMapping(new OutputMappingBlock("color", "rgba", null, null, "Global", "CustomFrag", null));
        AtomicReference<String> layout = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            TestDiagram graph = new TestDiagram();
            graph.setLayout(null);
            graph.setEditorParent(new TestEditor());
            graph.setCurrentTechniqueName("Default");
            ShaderOutputPanel vertex = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            graph.setStageOutputs(vertex, new ShaderOutputPanel(Shader.ShaderType.Fragment));
            ShaderNodePanel source = new ShaderNodePanel(vertexModel, vertexDefinition);
            ShaderNodePanel target = new ShaderNodePanel(fragmentModel, fragmentDefinition);
            graph.addNode(source);
            graph.addNode(target);
            layout(graph);
            ShaderInterpolatorState.Channel phase = graph.configureInterpolator(null, "WindPhase", "vec2");
            graph.bindInterpolator(phase.id(), output(source, "outPhase"));
            ShaderOutputPanel reader = graph.createInterpolatorReader(new Point(420, 275));
            Connection connection = graph.connect(reader.channelPort(phase.id()), input(target, "windPhase"));
            graph.notifyMappingCreation(connection);
            assertEquals("windPhase = WindOffsetVert.outPhase", connection.getMapping().toString().strip());
            graph.notifyMappingCreation(graph.connect(reader.channelPort(ShaderInterpolatorState.POSITION_ID),
                    input(target, "pixelPosition")));
            graph.notifyMappingCreation(graph.connect(reader.channelPort(ShaderInterpolatorState.DEPTH_ID),
                    input(target, "pixelDepth")));
            layout.set(graph.interpolatorLayout());
            graph.clear();
        });
        String nativeGraph = "MaterialDef UserSurface {\n" + model + "}\n";
        assertTrue(nativeGraph.contains("windPhase = WindOffsetVert.outPhase"));
        assertFalse(nativeGraph.contains("WindPhase"));
        assertTrue(nativeGraph.contains("pixelPosition = %%gl_FragCoord%%"));
        assertTrue(nativeGraph.contains("pixelDepth = %%gl_FragCoord.z%%"));
        MaterialDef nativeMaterial = new J3MLoader().loadMaterialDef(BlockLanguageParser.parse(
                new ByteArrayInputStream(nativeGraph.getBytes(StandardCharsets.UTF_8))), manager, new AssetKey<>("UserSurface.j3md"));
        var nativeNodes = nativeMaterial.getTechniqueDefs("Default").getFirst().getShaderNodes();
        var mapping = nativeNodes.getLast().getInputMapping().getFirst();
        assertEquals("WindOffsetVert", mapping.getRightVariable().getNameSpace());
        assertEquals("outPhase", mapping.getRightVariable().getName());
        assertEquals("vec2", mapping.getRightVariable().getType());
        assertEquals("windPhase", mapping.getLeftVariable().getName());

        Files.writeString(definition, template.formatted("vec3 outGust", "vec3 windGust"));
        List<ShaderNodeDefinition> reloaded = manager.loadAsset(new ShaderNodeDefinitionKey("UserNodes.j3sn"));
        ShaderNodeDefinition newVertex = reloaded.get(0);
        ShaderNodeDefinition newFragment = reloaded.get(1);
        var material = new MatDefBlock(BlockLanguageParser.parse(
                new ByteArrayInputStream(nativeGraph.getBytes(StandardCharsets.UTF_8))).getFirst());
        List<ShaderNodeBlock> reloadedNodes = material.getTechniques().getFirst().getShaderNodes();
        SwingUtilities.invokeAndWait(() -> {
            TestDiagram graph = new TestDiagram();
            graph.setLayout(null);
            graph.setCurrentTechniqueName("Default");
            ShaderOutputPanel vertex = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            graph.setStageOutputs(vertex, new ShaderOutputPanel(Shader.ShaderType.Fragment));
            ShaderNodePanel source = new ShaderNodePanel(reloadedNodes.getFirst(), newVertex);
            ShaderNodePanel target = new ShaderNodePanel(reloadedNodes.getLast(), newFragment);
            graph.addNode(source);
            graph.addNode(target);
            layout(graph);
            graph.loadInterpolatorLayout(layout.get());
            ShaderInterpolatorState state = ShaderInterpolatorState.decode(layout.get());
            ShaderInterpolatorState.Channel phase = state.channels().getFirst();
            ShaderOutputPanel reader = assertInstanceOf(ShaderOutputPanel.class,
                    graph.comment("InterpolatorReader." + state.readers().getFirst().id()));
            var inputs = reloadedNodes.getLast().getInputs();
            ShaderGraphConnection varying = (ShaderGraphConnection) graph.connectStored(
                    output(source, "outPhase"), input(target, "windPhase"), inputs.getFirst());
            assertEquals("WindPhase", varying.visibleSource().getText());
            assertSame(reader.channelPort(phase.id()), varying.visibleSource());
            ShaderGraphConnection position = (ShaderGraphConnection) graph.connectStored(
                    null, input(target, "pixelPosition"), inputs.get(1));
            assertSame(reader.channelPort(ShaderInterpolatorState.POSITION_ID), position.visibleSource());
            ShaderGraphConnection depth = (ShaderGraphConnection) graph.connectStored(
                    null, input(target, "pixelDepth"), inputs.get(2));
            assertSame(reader.channelPort(ShaderInterpolatorState.DEPTH_ID), depth.visibleSource());
            assertEquals("vec3", source.getOutputConnectPoint("outGust").getType());
            assertEquals("vec3", target.getInputConnectPoint("windGust").getType());
            graph.clear();
        });
    }

    @Test
    void usesShortAutomaticNamesAndReadOnlyCopies() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TestDiagram graph = new TestDiagram();
            graph.setLayout(null);
            graph.setEditorParent(new TestEditor());
            graph.setCurrentTechniqueName("Default");
            ShaderOutputPanel vertex = new ShaderOutputPanel(Shader.ShaderType.Vertex);
            graph.setStageOutputs(vertex, new ShaderOutputPanel(Shader.ShaderType.Fragment));
            NodePanel one = addNode(graph, Shader.ShaderType.Vertex, "FirstVertex", 20, 40,
                    List.of(), List.of(new ShaderNodeVariable("vec3", "worldPosition"),
                            new ShaderNodeVariable("vec3", "viewDir")));
            NodePanel two = addNode(graph, Shader.ShaderType.Vertex, "SecondVertex", 20, 220,
                    List.of(), List.of(new ShaderNodeVariable("vec3", "worldPosition")));
            NodePanel fragment = addNode(graph, Shader.ShaderType.Fragment, "FragmentConsumer", 630, 100,
                    List.of(new ShaderNodeVariable("vec3", "positionA"),
                            new ShaderNodeVariable("vec3", "positionB"),
                            new ShaderNodeVariable("vec3", "direction")),
                    List.of());
            layout(graph);
            ShaderInterpolatorState.Channel custom = graph.configureInterpolator(null, "ChosenViewDirection", "vec3");
            graph.bindInterpolator(custom.id(), output(one, "viewDir"));
            graph.notifyMappingCreation(graph.connect(output(one, "worldPosition"), input(fragment, "positionA")));
            graph.notifyMappingCreation(graph.connect(output(two, "worldPosition"), input(fragment, "positionB")));
            graph.notifyMappingCreation(graph.connect(output(one, "viewDir"), input(fragment, "direction")));
            ShaderInterpolatorState state = ShaderInterpolatorState.decode(graph.interpolatorLayout());
            assertEquals(List.of("ChosenViewDirection", "worldPosition", "worldPosition2"),
                    state.channels().stream().map(ShaderInterpolatorState.Channel::name).toList());
            ShaderOutputPanel reader = assertInstanceOf(ShaderOutputPanel.class,
                    graph.comment("InterpolatorReader." + state.readers().getFirst().id()));
            assertEquals("ChosenViewDirection", reader.channelPort(custom.id()).getText());
            boolean hasReaderTitle = false;
            for (Component child : reader.getComponents()) {
                if (child instanceof JComponent component) {
                    assertNull(component.getComponentPopupMenu());
                }
                if (child instanceof JLabel label && "VsToFsInterpolator".equals(label.getText())) {
                    hasReaderTitle = true;
                }
            }
            assertTrue(hasReaderTitle);
            boolean hasChannelActions = false;
            for (Component child : vertex.getComponents()) {
                if (child instanceof JLabel label && label.getText().startsWith("ChosenViewDirection")) {
                    hasChannelActions = label.getComponentPopupMenu() != null;
                }
            }
            assertTrue(hasChannelActions);
            graph.clear();
        });
    }

    @Test
    void worldNormalWriterSurvivesReopeningAndRejectsASecondTerminal() throws Exception {
        String source = """
                MaterialDef Test {
                    GBufferNormal WorldSpace
                    ShadingId 7
                    MaterialParameters {
                        Vector3 Normal
                        Float Weight
                    }
                    Technique GBuffer {
                        LightModel DeferredSurface
                        WorldParameters {
                            WorldViewProjectionMatrix
                        }
                        VertexShaderNodes {
                            ShaderNode Transform {
                                Definition: TransformPosition: Common/MatDefs/ShaderNodes/Basic/TransformPosition.j3sn
                                InputMappings {
                                    inputPosition = Attr.inPosition
                                    transformsMatrix = WorldParam.WorldViewProjectionMatrix
                                }
                                OutputMappings {
                                    Global.position = outPosition
                                }
                            }
                        }
                        FragmentShaderNodes {
                        }
                    }
                }
                """;
        DesktopAssetManager manager = new DesktopAssetManager(false);
        manager.registerLocator("/", ClasspathLocator.class);
        manager.registerLoader(ShaderNodeDefinitionLoader.class, "j3sn");
        MatDefBlock material = new MatDefBlock(BlockLanguageParser.parse(
                new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8))).getFirst());
        TechniqueBlock technique = material.getTechniques().getFirst();
        ShaderNodeBlock node = GBufferOutputNode.add(manager, null, material, technique, true);
        node.addInputMapping(new InputMappingBlock("worldNormal", "Normal", null, null,
                node.getName(), "MatParam", null));
        node.addInputMapping(new InputMappingBlock("gbuffer1W", "Weight", null, null,
                node.getName(), "MatParam", null));
        byte[] text = material.toString().getBytes(StandardCharsets.UTF_8);
        MatDefBlock reopened = new MatDefBlock(BlockLanguageParser.parse(new ByteArrayInputStream(text)).getFirst());
        TechniqueBlock saved = reopened.getTechniques().getFirst();
        ShaderNodeBlock output = saved.getFragmentShaderNodes().getFirst();
        assertTrue(GBufferOutputNode.isWriter(output));
        assertEquals(2, output.getInputs().size());
        assertThrows(java.io.IOException.class, () -> GBufferOutputNode.add(manager, null, reopened, saved));
        MaterialDef loaded = new J3MLoader().loadMaterialDef(BlockLanguageParser.parse(
                new ByteArrayInputStream(text)), manager, new AssetKey<>("NormalTest.j3md"));
        assertTrue(loaded.hasGBufferWorldNormal());
    }

    @Test
    void keepsOneStageOutputPerTypeAndRetainsLegacyLayoutKeys() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TestDiagram graph = new TestDiagram();
            graph.setLayout(null);
            graph.setEditorParent(new TestEditor());
            graph.setCurrentTechniqueName("Default");
            graph.setStageOutputs(null, null, false);
            JMenuItem vertexItem = graph.outputMenu("VertexShaderOutput");
            JMenuItem pixelItem = graph.outputMenu("FragmentShaderOutput");
            assertTrue(pixelItem.getClientProperty("shader.search.aliases").toString().contains("PixelShaderOutput"));
            assertTrue(pixelItem.getClientProperty("shader.search.aliases").toString().contains("PixelShaderOutput"));
            JMenuItem gBufferItem = graph.outputMenu("GBufferOutput");
            JMenuItem normalItem = graph.outputMenu("GBufferWorldNormal");
            assertTrue(vertexItem.isEnabled());
            assertTrue(pixelItem.isEnabled());
            assertFalse(gBufferItem.isEnabled());
            assertFalse(normalItem.isEnabled());
            vertexItem.doClick(0);
            assertFalse(vertexItem.isEnabled());
            assertTrue(pixelItem.isEnabled());
            pixelItem.doClick(0);
            assertFalse(pixelItem.isEnabled());
            ShaderOutputPanel vertex = assertInstanceOf(ShaderOutputPanel.class, graph.comment("VSOutput"));
            ShaderOutputPanel pixel = assertInstanceOf(ShaderOutputPanel.class, graph.comment("FSOutput"));
            assertTrue(java.util.Arrays.stream(vertex.getComponents())
                    .anyMatch(child -> child instanceof JLabel label && "VertexShaderOutput".equals(label.getText())));
            assertTrue(java.util.Arrays.stream(pixel.getComponents())
                    .anyMatch(child -> child instanceof JLabel label && "FragmentShaderOutput".equals(label.getText())));

            graph.clear();
            graph.setCurrentTechniqueName("GBuffer");
            graph.setStageOutputs(new ShaderOutputPanel(Shader.ShaderType.Vertex), null, true);
            assertEquals(gBufferItem.isEnabled(), normalItem.isEnabled());
            assertFalse(vertexItem.isEnabled());
            assertFalse(pixelItem.isEnabled());
            assertNull(graph.comment("FSOutput"));
            graph.clear();
        });
    }

    private static void assertRouteEndpoints(ShaderNodeDot output, ShaderNodeDot input) {
        Point from = output.getStartLocation();
        Point to = input.getEndLocation();
        PathIterator iterator = ShaderGraphConnection.route(output, to, input.getNode().getBounds()).getPathIterator(null);
        double[] points = new double[6];
        assertEquals(PathIterator.SEG_MOVETO, iterator.currentSegment(points));
        assertEquals(from.x, points[0]);
        assertEquals(from.y, points[1]);
        int coordinate = 0;
        while (!iterator.isDone()) {
            coordinate = switch (iterator.currentSegment(points)) {
                case PathIterator.SEG_CUBICTO -> 4;
                case PathIterator.SEG_QUADTO -> 2;
                default -> 0;
            };
            iterator.next();
        }
        assertEquals(to.x, points[coordinate]);
        assertEquals(to.y, points[coordinate + 1]);
    }

    private static NodePanel addNode(ShaderNodeDiagram graph, Shader.ShaderType stage, String name,
            int x, int y, List<ShaderNodeVariable> inputs, List<ShaderNodeVariable> outputs) {
        ShaderNodeDefinition definition = new ShaderNodeDefinition();
        definition.setName(name);
        definition.setType(stage);
        definition.getInputs().addAll(inputs);
        definition.getOutputs().addAll(outputs);
        ShaderNodeBlock model = new ShaderNodeBlock(definition, "Definition.j3sn");
        ShaderNodePanel node = new ShaderNodePanel(model, definition);
        graph.addNode(node);
        node.setLocation(x, y);
        return node;
    }

    private static void layout(java.awt.Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof java.awt.Container subtree) {
                layout(subtree);
            }
        }
    }

    private static ShaderNodeDot input(NodePanel node, String name) {
        return (ShaderNodeDot) node.getInputConnectPoint(name);
    }

    private static ShaderNodeDot output(NodePanel node, String name) {
        return (ShaderNodeDot) node.getOutputConnectPoint(name);
    }

    private static void drag(ShaderNodeDot source, ShaderNodeDot target) {
        Point destination = SwingUtilities.convertPoint(target, 5, 5, source);
        source.dispatchEvent(event(source, MouseEvent.MOUSE_PRESSED, 5, 5, MouseEvent.BUTTON1));
        source.dispatchEvent(event(source, MouseEvent.MOUSE_DRAGGED, destination.x, destination.y, MouseEvent.NOBUTTON));
        source.dispatchEvent(event(source, MouseEvent.MOUSE_RELEASED, destination.x, destination.y, MouseEvent.BUTTON1));
    }

    private static MouseEvent event(Component source, int id, int x, int y, int button) {
        int modifiers = id == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK;
        return new MouseEvent(source, id, 0, modifiers, x, y, 1, false, button);
    }

    private static final class TestDiagram extends ShaderNodeDiagram {
        Selectable comment(String key) {
            return trySelect(key);
        }

        JMenuItem outputMenu(String title) {
            for (Component component : contextMenu.getComponents()) {
                if (component instanceof JMenuItem item && title.equals(item.getText())) {
                    return item;
                }
            }
            throw new AssertionError(title);
        }

        List<Connection> connections() {
            return connections;
        }

        void removeLink(Connection connection) {
            removeSelectedConnection(connection);
        }
    }

    private static final class TestEditor implements NodeEditor {
        @Override
        public Point getPositionFromMetaData(String key, int x, int y) {
            return new Point(x, y);
        }

        @Override
        public void savePositionToMetaData(String key, int x, int y) {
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
