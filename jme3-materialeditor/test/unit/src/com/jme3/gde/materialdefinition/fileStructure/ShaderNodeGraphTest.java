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
package com.jme3.gde.materialdefinition.fileStructure;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.AssetKey;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.material.Material;
import com.jme3.material.MaterialDef;
import com.jme3.material.Technique;
import com.jme3.material.TechniqueDef;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.light.AmbientLight;
import com.jme3.light.DirectionalLight;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Matrix4f;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Caps;
import com.jme3.renderer.RenderManager;
import com.jme3.scene.Geometry;
import com.jme3.scene.Spatial;
import com.jme3.scene.VertexBuffer;
import com.jme3.scene.shape.Quad;
import com.jme3.shader.Glsl150ShaderGenerator;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.VarType;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.texture.Texture2D;
import com.jme3.texture.image.ColorSpace;
import com.jme3.util.BufferUtils;
import com.jme3.util.blockparser.BlockLanguageParser;
import com.jme3.util.blockparser.Statement;
import java.beans.PropertyVetoException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs the SDK material model through the engine's shader generator and optional offscreen OpenGL. */
public final class ShaderNodeGraphTest {

    private static final List<Long> ORDERS = List.of(0L, 11L, 23L, 37L, 79L, 127L);
    private static final String LEGACY_MATERIAL = "Common/MatDefs/Misc/UnshadedNodes.j3md";
    private static final String DEFAULT_PBR = "DefaultPbr.j3md";
    private static final String SAMPLERS = "DefaultSamplers.j3md";
    private static final String OVERRIDE_SAMPLER = "OverrideSampler.j3md";
    private static final String BASIC_SKINNING = "BasicSkinning.j3md";
    private static final String FULL_SKINNING = "FullSkinning.j3md";
    private static final String BUILTIN_ROOT = "Common/MatDefs/ShaderNodes/";
    private static final String DEFINITIONS = "GraphFixtures.j3sn";
    private static final int CHAIN_LENGTH = 16;
    private static final int SIZE = 16;

    /** Use --opengl followed by a scratch directory to also link and render the saved graph. */
    public static void main(String[] args) throws Exception {
        ShaderNodeGraphTest test = new ShaderNodeGraphTest();
        Path output = args.length == 2 ? Path.of(args[1]) : Files.createTempDirectory("shader-node-graph");
        Files.createDirectories(output);
        test.rejectsInvalidEdgesWithoutMutatingTheGraph();
        test.roundTripsLoadedGlobalChainsAndExpressions();
        test.preservesLegacyMaterialShader();
        test.generatesComplexGraph(output);
        int builtIns = test.defaultPbrTemplateWithDisconnectedNodes(output);
        test.prepareSamplerMaterials(output);
        test.prepareSkinningMaterials(output);
        System.out.println("SHADER_NODE_GRAPH_MODEL_PASS");
        if (args.length == 2 && args[0].equals("--opengl")) {
            OffscreenGraph app = new OffscreenGraph(output);
            AppSettings settings = new AppSettings(true);
            settings.setRenderer(AppSettings.LWJGL_OPENGL43);
            settings.setAudioRenderer(null);
            settings.setGammaCorrection(false);
            settings.setResolution(SIZE, SIZE);
            app.setSettings(settings);
            app.setShowSettings(false);
            app.start(JmeContext.Type.OffscreenSurface);
            try {
                app.completion.get(40, TimeUnit.SECONDS);
            } finally {
                app.stop();
            }
            System.out.println("SHADER_NODE_GRAPH_OPENGL_PASS " + ORDERS.size()
                    + " node/wire orders, three pixel locations, four color channels, "
                    + "PBR with " + builtIns + " disconnected built-ins, 2D/cube DDS fallback and override, "
                    + "basic/full hardware skinning and pass-through");
        }
    }

    @Test
    public void generatesComplexGraph(@TempDir Path output) throws IOException {
        writeAssets(output);
        DesktopAssetManager assets = new DesktopAssetManager(true);
        assets.registerLocator(output.toString(), FileLocator.class);
        assets.setShaderGenerator(new Glsl150ShaderGenerator(assets));
        for (long order : ORDERS) {
            verifyGeneratedGraph(output, assets, order);
        }
    }

    private static String graphAsset(long order) {
        return "ComplexGraph-" + order + ".j3md";
    }

    private static void verifyGeneratedGraph(Path output, DesktopAssetManager assets, long order) throws IOException {
        MatDefBlock material = createGraph(order);
        String asset = graphAsset(order);
        String saved = material.toString();
        assertEquals(saved, parse(saved).toString());
        assertOrder(saved, "VertexShaderNodes", "FragmentShaderNodes");
        assertOrder(saved, "ShaderNode VAttributes", "ShaderNode VClip");
        assertOrder(saved, "ShaderNode FSeed", "ShaderNode FStep00", "ShaderNode FStep15", "ShaderNode FColor");
        assertOrder(saved, "ShaderNode FBase", "ShaderNode FLeft", "ShaderNode FJoin", "ShaderNode FColor");
        assertOrder(saved, "ShaderNode FBase", "ShaderNode FRight", "ShaderNode FJoin");
        assertTrue(saved.contains("red = FStep15.result"));
        assertTrue(saved.contains("green = VAttributes.uv.y"));

        Files.writeString(output.resolve(asset), saved);
        MaterialDef validated = new J3MLoader().loadMaterialDef(statements(saved), assets, new AssetKey<>(asset));
        Shader generated = generate(assets, validated);
        String vertex = source(generated, Shader.ShaderType.Vertex);
        String fragment = source(generated, Shader.ShaderType.Fragment);
        Shader reloaded = generate(assets, new Material(assets, asset).getMaterialDef());
        assertEquals(vertex, source(reloaded, Shader.ShaderType.Vertex));
        assertEquals(fragment, source(reloaded, Shader.ShaderType.Fragment));
        Files.writeString(output.resolve("generated-" + order + ".vert"), vertex);
        Files.writeString(output.resolve("generated-" + order + ".frag"), fragment);
        assertSingleDeclaration(vertex, "out vec2 VAttributes_uv");
        assertSingleDeclaration(fragment, "in vec2 VAttributes_uv");
        assertSingleDeclaration(vertex, "out float VAttributes_intensity");
        assertSingleDeclaration(fragment, "in float VAttributes_intensity");
        assertSingleDeclaration(fragment, "uniform float m_SharedGain");
        assertOrder(fragment, "FSeed_result =", "FStep00_result =", "FStep15_result =", "FColor_outColor =");
        assertTrue(fragment.contains("VAttributes_uv.x"));
        assertTrue(fragment.contains("VAttributes_uv.y"));
        assertTrue(fragment.contains("FLeft_gain = m_SharedGain;"));
        assertTrue(fragment.contains("FRight_gain = m_SharedGain;"));
        assertTrue(fragment.contains("FBase_value = VAttributes_intensity;"));
        assertTrue(fragment.contains("FRight_reference = VAttributes_intensity;"));
        assertTrue(vertex.contains("gl_Position"));
    }

    @Test
    public void rejectsInvalidEdgesWithoutMutatingTheGraph() throws IOException {
        MatDefBlock material = createGraph(0);
        TechniqueBlock graph = material.getTechniques().get(0);
        assertFalse(graph.canConnectNodes("FStep15", "FSeed"));
        assertFalse(graph.canConnectNodes("FColor", "VClip"));
        assertFalse(graph.canConnectNodes("FBase", "FBase"));
        assertTrue(graph.canConnectNodes("VAttributes", "FSeed"));

        String before = material.toString();
        ShaderNodeBlock seed = graph.getShaderNodes().stream().filter(node -> node.getName().equals("FSeed"))
                .findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> connect(seed, "value", "FStep15", "result", null));
        assertEquals(before, material.toString());
    }

    @Test
    public void roundTripsLoadedGlobalChainsAndExpressions() throws IOException {
        String authored = """
                MaterialDef Authored {
                    MaterialParameters {
                    }
                    Technique {
                        VertexShaderNodes {
                            ShaderNode FirstPass {
                                Definition : Clip : GraphFixtures.j3sn
                                InputMappings {
                                    point = %% vec3(1.0, 1.0, 0.0) %%
                                }
                                OutputMappings {
                                    Global.position = clip
                                }
                            }
                            ShaderNode SecondPass {
                                Definition : Clip : GraphFixtures.j3sn
                                InputMappings {
                                    point = Global.position.xyz
                                }
                                OutputMappings {
                                    Global.position = clip
                                }
                            }
                        }
                    }
                }
                """;
        MatDefBlock graph = parse(authored);
        String saved = graph.toString();
        assertOrder(saved, "ShaderNode FirstPass", "ShaderNode SecondPass");
        assertTrue(saved.contains("point = %% vec3(1.0, 1.0, 0.0) %%"));
        assertEquals(saved, parse(saved).toString());
    }

    @Test
    public void preservesLegacyMaterialShader() throws IOException {
        DesktopAssetManager assets = new DesktopAssetManager(true);
        assets.setShaderGenerator(new Glsl150ShaderGenerator(assets));
        AssetKey<MaterialDef> key = new AssetKey<>(LEGACY_MATERIAL);
        MatDefBlock editorModel;
        try (InputStream stream = assets.locateAsset(key).openStream()) {
            editorModel = new MatDefBlock(BlockLanguageParser.parse(stream).getFirst());
        }
        String saved = editorModel.toString();
        MaterialDef validated = new J3MLoader().loadMaterialDef(statements(saved), assets, key);
        Shader original = generate(assets, new Material(assets, LEGACY_MATERIAL).getMaterialDef());
        Shader reloaded = generate(assets, validated);
        for (Shader.ShaderType stage : List.of(Shader.ShaderType.Vertex, Shader.ShaderType.Fragment)) {
            assertEquals(source(original, stage), source(reloaded, stage));
        }
    }

    @Test
    public void generatesDefaultPbrWithDisconnectedBuiltins(@TempDir Path output) throws Exception {
        defaultPbrTemplateWithDisconnectedNodes(output);
    }

    private int defaultPbrTemplateWithDisconnectedNodes(Path output)
            throws IOException, URISyntaxException, PropertyVetoException {
        DesktopAssetManager assets = new DesktopAssetManager(true);
        assets.setShaderGenerator(new Glsl150ShaderGenerator(assets));
        assets.registerLocator(output.toString(), FileLocator.class);
        LocalFileSystem fileSystem = new LocalFileSystem();
        fileSystem.setRootDirectory(output.toFile());
        FileObject assetRoot = fileSystem.getRoot();
        String preparedPbr = BuiltinShaderNodeAssets.prepare(assets, assetRoot, BuiltinShaderNodeAssets.PBR_DEFINITION);
        MatDefBlock template;
        try (InputStream stream = Objects.requireNonNull(ShaderNodeGraphTest.class.getResourceAsStream(
                "/com/jme3/gde/materialdefinition/MatDef.j3md"))) {
            String templateSource = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            template = parse(templateSource.replace(BuiltinShaderNodeAssets.PBR_DEFINITION, preparedPbr));
        }
        assertEquals("Color", template.getMatParam("BaseColor").getType());
        TechniqueBlock graph = template.getTechniques().getFirst();
        assertEquals("MultiPass", graph.getLightMode());
        assertTrue(graph.getShaderNodes().stream().anyMatch(node -> node.getName().equals("PBRLighting")));
        int count = 0;
        for (String path : builtInDefinitionPaths()) {
            String prepared = BuiltinShaderNodeAssets.prepare(assets, assetRoot, path);
            for (ShaderNodeDefinition definition : BuiltinShaderNodeAssets.loadForSelection(assets, path)) {
                ShaderNodeBlock disconnected = new ShaderNodeBlock(definition, path);
                disconnected.setName("Unconnected_" + count + "_" + definition.getName());
                disconnected.addBuiltinInputDefaults(definition);
                disconnected.setDefinition(definition.getName(), prepared);
                BuiltinShaderNodeAssets.addSamplerDefaults(assetRoot, template, disconnected, definition);
                if (definition.getType() == Shader.ShaderType.Vertex) {
                    graph.addVertexShaderNode(disconnected);
                } else {
                    graph.addFragmentShaderNode(disconnected);
                }
                count++;
            }
        }
        assertTrue(count >= 90, "Built-in definitions read: " + count);

        String serialized = template.toString();
        Files.writeString(output.resolve(DEFAULT_PBR), serialized);
        Shader generated = generate(assets, new Material(assets, DEFAULT_PBR).getMaterialDef());
        String vertex = source(generated, Shader.ShaderType.Vertex);
        String fragment = source(generated, Shader.ShaderType.Fragment);
        Files.writeString(output.resolve("defaultPbr.vert"), vertex);
        Files.writeString(output.resolve("defaultPbr.frag"), fragment);
        assertTrue(vertex.contains("out vec3 PBRLightingVert_worldPosition"));
        assertTrue(fragment.contains("PBRLighting_outColor"));
        assertTrue(fragment.contains("AlphaDiscard_alpha"));
        return count;
    }

    private void prepareSamplerMaterials(Path output) throws IOException, PropertyVetoException {
        LocalFileSystem fileSystem = new LocalFileSystem();
        fileSystem.setRootDirectory(output.toFile());
        DesktopAssetManager assets = new DesktopAssetManager(true);
        assets.registerLocator(output.toString(), FileLocator.class);
        assets.setShaderGenerator(new Glsl150ShaderGenerator(assets));
        MatDefBlock material = parse("MaterialDef Samplers {\nMaterialParameters {\n}\nTechnique {\n}\n}");
        TechniqueBlock technique = material.getTechniques().getFirst();
        ShaderNodeBlock clip = node("VClip", "Clip");
        connect(clip, "point", "Attr", "inPosition", null);
        globalOutput(clip, "position", "clip");
        technique.addVertexShaderNode(clip);
        ShaderNodeBlock texture = addBuiltIn(assets, fileSystem.getRoot(), material, "Basic/TextureFetch.j3sn");
        ShaderNodeBlock environment = addBuiltIn(assets, fileSystem.getRoot(), material, "Environment/envMapping.j3sn");
        ShaderNodeBlock multiply = addBuiltIn(assets, fileSystem.getRoot(), material, "Basic/ColorMult.j3sn");
        connect(multiply, "color1", texture.getName(), "outColor", null);
        connect(multiply, "color2", environment.getName(), "color", null);
        globalOutput(multiply, "color", "outColor");
        material.addMatParam(new MatParamBlock("Texture2D", "UserTexture", null, null));
        String defaultGraph = material.toString();

        InputMappingBlock explicit = new InputMappingBlock("textureMap", "UserTexture", null, null,
                texture.getName(), "MatParam", null);
        texture.addInputMapping(explicit);
        String overrideGraph = material.toString();
        assertOrder(overrideGraph, "textureMap = MatParam.UserTexture",
                "textureMap = MatParam." + InputMappingBlock.BUILTIN_SAMPLER_PREFIX);
        texture.removeInputMapping(explicit);
        assertEquals(defaultGraph, material.toString());
        Files.writeString(output.resolve(SAMPLERS), defaultGraph);
        Files.writeString(output.resolve(OVERRIDE_SAMPLER), overrideGraph);
    }

    private static ShaderNodeBlock addBuiltIn(DesktopAssetManager assets, FileObject assetRoot, MatDefBlock material,
            String relativePath) throws IOException {
        String path = BUILTIN_ROOT + relativePath;
        ShaderNodeDefinition definition = BuiltinShaderNodeAssets.loadForSelection(assets, path).getFirst();
        ShaderNodeBlock node = new ShaderNodeBlock(definition, path);
        node.addBuiltinInputDefaults(definition);
        BuiltinShaderNodeAssets.addSamplerDefaults(assetRoot, material, node, definition);
        material.getTechniques().getFirst().addFragmentShaderNode(node);
        return node;
    }

    private void prepareSkinningMaterials(Path output) throws IOException, PropertyVetoException {
        LocalFileSystem fileSystem = new LocalFileSystem();
        fileSystem.setRootDirectory(output.toFile());
        DesktopAssetManager assets = new DesktopAssetManager(true);
        String path = BUILTIN_ROOT + "HardwareSkinning/HardwareSkinning.j3sn";
        String prepared = BuiltinShaderNodeAssets.prepare(assets, fileSystem.getRoot(), path);
        for (ShaderNodeDefinition definition : BuiltinShaderNodeAssets.loadForSelection(assets, path)) {
            MatDefBlock material = parse("MaterialDef Skinning {\nMaterialParameters {\n}\nTechnique {\n}\n}");
            TechniqueBlock technique = material.getTechniques().getFirst();
            ShaderNodeBlock skin = new ShaderNodeBlock(definition, prepared);
            BuiltinShaderNodeAssets.addSkinningDefaults(material, technique, skin, definition);
            skin.addBuiltinInputDefaults(definition);
            technique.addVertexShaderNode(skin);
            ShaderNodeBlock clip = node("VClip", "Clip");
            connect(clip, "point", skin.getName(), "modModelPosition", "xyz");
            globalOutput(clip, "position", "clip");
            technique.addVertexShaderNode(clip);
            ShaderNodeBlock color = node("Color", "ColorOutput");
            color.addInputMapping(InputMappingBlock.expression("Color", "red", "1.0"));
            color.addInputMapping(InputMappingBlock.expression("Color", "green", "0.0"));
            color.addInputMapping(InputMappingBlock.expression("Color", "blue", "0.0"));
            globalOutput(color, "color", "outColor");
            technique.addFragmentShaderNode(color);
            String asset = skin.getName().equals("BasicGPUSkinning") ? BASIC_SKINNING : FULL_SKINNING;
            Files.writeString(output.resolve(asset), material.toString());
        }
    }

    private static List<String> builtInDefinitionPaths() throws IOException, URISyntaxException {
        URL anchor = Objects.requireNonNull(ShaderNodeDefinition.class.getResource("/" + BUILTIN_ROOT + "Basic/ColorAdd.j3sn"));
        if (anchor.openConnection() instanceof JarURLConnection archive) {
            archive.setUseCaches(false);
            try (var jar = archive.getJarFile()) {
                return jar.stream().map(entry -> entry.getName())
                        .filter(path -> path.startsWith(BUILTIN_ROOT) && path.endsWith(".j3sn"))
                        .sorted().toList();
            }
        }
        Path directory = Path.of(anchor.toURI()).getParent().getParent();
        try (var paths = Files.walk(directory)) {
            return paths.filter(path -> path.toString().endsWith(".j3sn"))
                    .map(path -> BUILTIN_ROOT + directory.relativize(path).toString().replace('\\', '/'))
                    .sorted().toList();
        }
    }

    private static MatDefBlock createGraph(long order) throws IOException {
        MatDefBlock material = parse("MaterialDef Graph {\nMaterialParameters {\n}\nTechnique {\n}\n}");
        material.addMatParam(new MatParamBlock("Float", "SharedGain", null, "0.25"));
        TechniqueBlock graph = material.getTechniques().get(0);
        ShaderNodeBlock clip = node("VClip", "Clip");
        ShaderNodeBlock attributes = node("VAttributes", "Attributes");
        ShaderNodeBlock color = node("FColor", "ColorOutput");
        ShaderNodeBlock join = node("FJoin", "Average");
        ShaderNodeBlock right = node("FRight", "ScaleHalf");
        ShaderNodeBlock left = node("FLeft", "ScaleQuarter");
        ShaderNodeBlock base = node("FBase", "Copy");
        List<ShaderNodeBlock> insertion = new ArrayList<>(List.of(clip, attributes, color, join, right, left, base));
        List<ShaderNodeBlock> chain = new ArrayList<>();
        for (int i = CHAIN_LENGTH - 1; i >= 0; i--) {
            ShaderNodeBlock step = node(String.format(Locale.ROOT, "FStep%02d", i), "Step");
            chain.addFirst(step);
            insertion.add(step);
        }
        ShaderNodeBlock seed = node("FSeed", "Copy");
        insertion.add(seed);
        Random random = new Random(order);
        if (order != 0) {
            Collections.shuffle(insertion, random);
        }
        for (ShaderNodeBlock item : insertion) {
            if (item == clip || item == attributes) {
                graph.addVertexShaderNode(item);
            } else {
                graph.addFragmentShaderNode(item);
            }
        }

        List<Runnable> wires = new ArrayList<>(List.of(
                () -> connect(clip, "point", "VAttributes", "position", null),
                () -> connect(attributes, "inputPosition", "Attr", "inPosition", null),
                () -> connect(attributes, "inputUv", "Attr", "inTexCoord", null),
                () -> globalOutput(clip, "position", "clip"),
                () -> globalOutput(color, "outColor", "outColor"),
                () -> connect(color, "red", chain.getLast().getName(), "result", null),
                () -> connect(color, "green", "VAttributes", "uv", "y"),
                () -> connect(color, "blue", "FJoin", "result", null),
                () -> connect(join, "leftValue", "FLeft", "result", null),
                () -> connect(join, "rightValue", "FRight", "result", null),
                () -> connect(right, "value", "FBase", "result", null),
                () -> connect(left, "value", "FBase", "result", null),
                () -> connect(right, "gain", "MatParam", "SharedGain", null),
                () -> connect(right, "reference", "VAttributes", "intensity", null),
                () -> connect(left, "gain", "MatParam", "SharedGain", null),
                () -> connect(base, "value", "VAttributes", "intensity", null),
                () -> connect(seed, "value", "VAttributes", "uv", "x")));
        for (int i = chain.size() - 1; i >= 0; i--) {
            ShaderNodeBlock step = chain.get(i);
            ShaderNodeBlock prev = i == 0 ? seed : chain.get(i - 1);
            wires.add(() -> connect(step, "value", prev.getName(), "result", null));
        }
        if (order != 0) {
            Collections.shuffle(wires, random);
        }
        wires.forEach(Runnable::run);
        return material;
    }

    private static MatDefBlock parse(String text) throws IOException {
        return new MatDefBlock(statements(text).getFirst());
    }

    private static List<Statement> statements(String text) throws IOException {
        return BlockLanguageParser.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static ShaderNodeBlock node(String name, String definitionName) {
        ShaderNodeDefinition definition = new ShaderNodeDefinition();
        definition.setName(definitionName);
        ShaderNodeBlock block = new ShaderNodeBlock(definition, DEFINITIONS);
        block.setName(name);
        return block;
    }

    private static void connect(ShaderNodeBlock target, String input, String source, String output, String swizzle) {
        target.addInputMapping(new InputMappingBlock(input, output, null, swizzle, target.getName(), source, null));
    }

    private static void globalOutput(ShaderNodeBlock node, String target, String output) {
        node.addOutputMapping(new OutputMappingBlock(target, output, null, null, "Global", node.getName(), null));
    }

    private static void writeAssets(Path output) throws IOException {
        StringBuilder definitions = new StringBuilder("ShaderNodeDefinitions {\n");
        writeDefinition(output, definitions, "Clip", "Vertex", "vec3 point", "vec4 clip",
                "clip = vec4(point.xy * 2.0 - 1.0, 0.0, 1.0);");
        writeDefinition(output, definitions, "Attributes", "Vertex", "vec3 inputPosition\nvec2 inputUv",
                "vec3 position\nvec2 uv\nfloat intensity", "position = inputPosition;\nuv = inputUv;\n"
                        + "intensity = inputUv.x + inputUv.y;");
        writeDefinition(output, definitions, "Copy", "Fragment", "float value", "float result", "result = value;");
        writeDefinition(output, definitions, "Step", "Fragment", "float value", "float result",
                "result = value + 0.015625;");
        writeDefinition(output, definitions, "ScaleQuarter", "Fragment", "float value\nfloat gain", "float result",
                "result = value * gain;");
        writeDefinition(output, definitions, "ScaleHalf", "Fragment", "float value\nfloat gain\nfloat reference",
                "float result", "result = (value + reference) * gain;");
        writeDefinition(output, definitions, "Average", "Fragment", "float leftValue\nfloat rightValue", "float result",
                "result = (leftValue + rightValue) * 0.5;");
        writeDefinition(output, definitions, "ColorOutput", "Fragment", "float red\nfloat green\nfloat blue",
                "vec4 outColor", "outColor = vec4(red, green, blue, 1.0);");
        Files.writeString(output.resolve(DEFINITIONS), definitions.append("}\n").toString());
    }

    private static void writeDefinition(Path output, StringBuilder definitions, String name, String stage,
            String inputs, String outputs, String body) throws IOException {
        String shader = name + (stage.equals("Vertex") ? ".vert" : ".frag");
        definitions.append("ShaderNodeDefinition ").append(name).append(" {\n")
                .append("Type: ").append(stage).append('\n').append("Shader GLSL150: ").append(shader).append('\n')
                .append("Input {\n").append(inputs).append("\n}\nOutput {\n").append(outputs).append("\n}\n}\n");
        Files.writeString(output.resolve(shader), "void main() {\n" + body + "\n}\n");
    }

    private static String source(Shader shader, Shader.ShaderType type) {
        return shader.getSources().stream().filter(source -> source.getType() == type)
                .findFirst().orElseThrow().getSource();
    }

    private static Shader generate(DesktopAssetManager assets, MaterialDef material) {
        TechniqueDef definition = material.getTechniqueDefs(TechniqueDef.DEFAULT_TECHNIQUE_NAME).getFirst();
        return definition.getShader(assets, EnumSet.of(Caps.GLSL150), definition.createDefineList());
    }

    private static void assertOrder(String source, String... tokens) {
        int index = -1;
        for (String token : tokens) {
            index = source.indexOf(token, index + 1);
            assertTrue(index >= 0, "Missing or out of order: " + token + "\n" + source);
        }
    }

    private static void assertSingleDeclaration(String source, String declaration) {
        assertEquals(1L, Pattern.compile(Pattern.quote(declaration) + "\\s*;").matcher(source).results().count(), source);
    }

    private static final class OffscreenGraph extends SimpleApplication {

        private final CompletableFuture<Void> completion = new CompletableFuture<>();
        private final Path assets;
        private FrameBuffer target;
        private Geometry geometry;
        private int frame;
        private int orderIndex;

        private OffscreenGraph(Path assets) {
            this.assets = assets;
        }

        @Override
        public void simpleInitApp() {
            getSceneServices().setEnabled(false);
            setDisplayFps(false);
            setDisplayStatView(false);
            assetManager.registerLocator(assets.toString(), FileLocator.class);
            Material material = new Material(assetManager, graphAsset(ORDERS.getFirst()));
            material.selectTechnique(TechniqueDef.DEFAULT_TECHNIQUE_NAME, renderManager);
            Technique active = material.getActiveTechnique();
            assertEquals(2, active.getDef().getShader(assetManager, renderer.getCaps(), active.getDynamicDefines())
                    .getSources().size());
            target = new FrameBuffer(SIZE, SIZE, 1);
            target.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(new Texture2D(SIZE, SIZE, Image.Format.RGBA32F)));
            target.setSrgb(false);
            viewPort.setOutputFrameBuffer(target);
            geometry = new Geometry("Shader graph regression quad", new Quad(1, 1));
            geometry.setCullHint(Spatial.CullHint.Never);
            geometry.setMaterial(material);
            rootNode.attachChild(geometry);
            cam.setLocation(new Vector3f(0.5f, 0.5f, 2f));
            cam.lookAt(new Vector3f(0.5f, 0.5f, 0f), Vector3f.UNIT_Y);
            rootNode.addLight(new AmbientLight(new ColorRGBA(0.2f, 0.2f, 0.2f, 1f)));
            rootNode.addLight(new DirectionalLight(new Vector3f(0f, 0f, -1f), ColorRGBA.White));
        }

        @Override
        public void simpleRender(RenderManager renderManager) {
            if (completion.isDone()) {
                return;
            }
            var bytes = BufferUtils.createByteBuffer(SIZE * SIZE * 16);
            renderer.readFrameBufferWithFormat(target, bytes, Image.Format.RGBA32F);
            FloatBuffer pixels = bytes.asFloatBuffer();
            if (orderIndex < ORDERS.size()) {
                assertPixel(pixels, 2, 5);
                assertPixel(pixels, 8, 8);
                assertPixel(pixels, 10, 13);
                orderIndex++;
                String next = orderIndex < ORDERS.size() ? graphAsset(ORDERS.get(orderIndex)) : DEFAULT_PBR;
                geometry.setMaterial(new Material(assetManager, next));
                return;
            }
            if (frame == 0) {
                int center = (SIZE / 2 + SIZE / 2 * SIZE) * 4;
                float red = pixels.get(center);
                assertTrue(Float.isFinite(red) && red > 0.2f, "Default PBR plus disconnected nodes: " + red);
                assertEquals(red, pixels.get(center + 1), 0.0001f, "Neutral PBR green channel");
                assertEquals(red, pixels.get(center + 2), 0.0001f, "Neutral PBR blue channel");
                assertEquals(1f, pixels.get(center + 3), 0.0001f, "Neutral PBR alpha channel");
                geometry.setMaterial(new Material(assetManager, SAMPLERS));
            } else if (frame == 1) {
                assertSamplerPixel(pixels, 1f);
                Material override = new Material(assetManager, OVERRIDE_SAMPLER);
                Image red = new Image(Image.Format.RGBA8, 1, 1, BufferUtils.createByteBuffer(
                        new byte[]{(byte) 255, 0, 0, (byte) 255}), ColorSpace.Linear);
                override.setTexture("UserTexture", new Texture2D(red));
                geometry.setMaterial(override);
            } else if (frame == 2) {
                assertSamplerPixel(pixels, 0f);
                float[] weights = new float[geometry.getMesh().getVertexCount() * 4];
                for (int vertex = 0; vertex < weights.length; vertex += 4) {
                    weights[vertex] = 1f;
                }
                geometry.getMesh().setBuffer(VertexBuffer.Type.HWBoneWeight, 4, weights);
                geometry.getMesh().setBuffer(VertexBuffer.Type.HWBoneIndex, 4, new float[weights.length]);
                geometry.setMaterial(new Material(assetManager, BASIC_SKINNING));
            } else if (frame == 3 || frame == 5) {
                assertSkinningPixel(pixels, 1f);
                Matrix4f shift = new Matrix4f();
                shift.setTranslation(0.4f, 0f, 0f);
                geometry.getMaterial().setInt("NumberOfBones", 1);
                geometry.getMaterial().setParam("BoneMatrices", VarType.Matrix4Array, new Matrix4f[]{shift});
            } else {
                assertSkinningPixel(pixels, 0f);
                if (frame == 4) {
                    geometry.setMaterial(new Material(assetManager, FULL_SKINNING));
                } else {
                    completion.complete(null);
                }
            }
            frame++;
        }

        private static void assertSamplerPixel(FloatBuffer pixels, float greenAndBlue) {
            int center = (SIZE / 2 + SIZE / 2 * SIZE) * 4;
            assertEquals(1f, pixels.get(center), 0.0001f, "Texture red channel");
            assertEquals(greenAndBlue, pixels.get(center + 1), 0.0001f, "Texture green channel");
            assertEquals(greenAndBlue, pixels.get(center + 2), 0.0001f, "Texture blue channel");
            assertEquals(1f, pixels.get(center + 3), 0.0001f, "Texture alpha channel");
        }

        private static void assertSkinningPixel(FloatBuffer pixels, float leftRed) {
            int left = (2 + SIZE / 2 * SIZE) * 4;
            int center = (SIZE / 2 + SIZE / 2 * SIZE) * 4;
            assertEquals(leftRed, pixels.get(left), 0.0001f, "Bone transform moves the quad edge");
            assertEquals(1f, pixels.get(center), 0.0001f, "Quad center stays inside");
        }

        private static void assertPixel(FloatBuffer pixels, int x, int y) {
            float u = (x + 0.5f) / SIZE;
            float v = (y + 0.5f) / SIZE;
            int offset = (x + y * SIZE) * 4;
            assertEquals(u + CHAIN_LENGTH / 64f, pixels.get(offset), 0.0001f, "Red: reverse-added chain");
            assertEquals(v, pixels.get(offset + 1), 0.0001f, "Green: UV varying fan-out");
            assertEquals((u + v) * 0.375f, pixels.get(offset + 2), 0.0001f, "Blue: scalar varying and diamond");
            assertEquals(1f, pixels.get(offset + 3), 0.0001f, "Alpha: fragment stage output");
        }

        @Override
        public void handleError(String message, Throwable cause) {
            completion.completeExceptionally(new IllegalStateException(message, cause));
            stop();
        }
    }
}
