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

import com.jme3.app.SimpleApplication;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.TechniqueBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.material.Material;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Quad;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.texture.Texture2D;
import com.jme3.util.BufferUtils;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.LocalFileSystem;

/**
 * Links, renders and reads RGBA32F pixels for all float/int/uint and their vector types pairs
 * in vertex and fragment stages. This covers 24 adapters and eight identities.
 * Each J3MD is saved, then loaded with a fresh DesktopAssetManager, so the
 * portable conversion assets must work independently of the SDK manager.
 *
 * <p>Requires OpenGL 4.3, LWJGL natives and the SDK/NetBeans filesystem jars.
 * Run this main class with one empty writable diagnostic-directory argument.
 * 第一步：指定独立诊断目录，不使用原项目资产目录。
 * 第二步：运行本类。全部 288 组的 8×8 像素匹配后输出
 * NUMERIC_CONVERSION_NATIVE_PASS；没有窗口输入或 SDK 构建。</p>
 */
public final class NumericConversionNativeCheck extends SimpleApplication {
    private static final String[] TYPES = {"float", "vec2", "vec3", "vec4", "int", "ivec2", "ivec3", "ivec4", "uint", "uvec2", "uvec3", "uvec4"};
    private final Path root;
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private NumericConversionNativeCheck(Path root) {
        this.root = root;
    }

    public static void main(String[] args) throws Exception {
        NumericConversionNativeCheck app = new NumericConversionNativeCheck(Path.of(args[0]));
        Files.createDirectories(app.root);
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        settings.setResolution(8, 8);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
        try {
            app.done.get(60, TimeUnit.SECONDS);
        } catch (Throwable failure) {
            failure.printStackTrace();
            app.stop();
            System.exit(1);
        } finally {
            app.stop();
        }
        System.exit(0);
    }

    @Override
    public void simpleInitApp() {
        try {
            check();
            done.complete(null);
        } catch (Throwable failure) {
            done.completeExceptionally(failure);
        }
    }

    private void check() throws Exception {
        LocalFileSystem fileSystem = new LocalFileSystem();
        fileSystem.setRootDirectory(root.toFile());
        FileObject folder = fileSystem.getRoot();
        ProjectAssetManager project = new ProjectAssetManager(folder);
        project.registerLocator(root.toString(), FileLocator.class);
        FrameBuffer output = new FrameBuffer(8, 8, 1);
        output.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(new Texture2D(8, 8, Image.Format.RGBA32F)));
        output.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth));
        output.setSrgb(false);
        ByteBuffer pixels = BufferUtils.createByteBuffer(8 * 8 * 16);
        Geometry geometry = new Geometry("numeric conversion", new Quad(1, 1));
        List<String> report = new ArrayList<>();
        int passed = 0;
        for (Shader.ShaderType stage : List.of(Shader.ShaderType.Vertex, Shader.ShaderType.Fragment)) {
            for (int from = 0; from < TYPES.length; from++) {
                for (int to = 0; to < TYPES.length; to++) {
                    String name = stage + "-" + TYPES[from] + "-" + TYPES[to];
                    String path = material(project, folder, name, TYPES[from], TYPES[to], stage);
                    DesktopAssetManager clean = new DesktopAssetManager(true);
                    clean.registerLocator(root.toString(), FileLocator.class);
                    geometry.setMaterial(new Material(clean, path));
                    renderer.setFrameBuffer(output);
                    renderer.clearBuffers(true, true, true);
                    renderManager.setCamera(cam, false);
                    renderer.setViewPort(0, 0, 8, 8);
                    renderManager.renderGeometry(geometry);
                    pixels.clear();
                    renderer.readFrameBufferWithFormat(output, pixels, Image.Format.RGBA32F);
                    float[] expected = expected(TYPES[from], TYPES[to]);
                    float error = 0;
                    for (int pixel = 0; pixel < 64; pixel++) {
                        for (int channel = 0; channel < 4; channel++) {
                            float actual = pixels.getFloat((pixel * 4 + channel) * 4);
                            float difference = Math.abs(actual - expected[channel]);
                            if (!Float.isFinite(actual) || difference > 0.00001f) {
                                throw new AssertionError(name + " pixel=" + pixel + " channel=" + channel
                                        + " expected=" + expected[channel] + " actual=" + actual);
                            }
                            error = Math.max(error, difference);
                        }
                    }
                    passed++;
                    report.add(name + "," + error);
                    System.out.println("NUMERIC_CONVERSION_PIXEL_PASS " + name + " maxError=" + error);
                }
            }
        }
        Files.write(root.resolve("results.csv"), report);
        renderer.setFrameBuffer(null);
        renderer.deleteFrameBuffer(output);
        System.out.println("NUMERIC_CONVERSION_NATIVE_PASS cases=" + passed);
    }

    private String material(ProjectAssetManager project, FileObject folder, String name, String from, String to,
            Shader.ShaderType stage) throws Exception {
        String fixture = name + ".j3sn";
        int fromSize = ShaderNodeNumericConversions.cardinality(from);
        boolean unsigned = from.startsWith("u");
        boolean floating = from.startsWith("f") || from.startsWith("v");
        List<String> components = new ArrayList<>();
        for (int component = 0; component < fromSize; component++) {
            float value = fixtureValue(from, to, component);
            components.add(floating ? Float.toString(value) : Integer.toString((int) value) + (unsigned ? "u" : ""));
        }
        String constant = fromSize == 1 ? components.getFirst() : from + "(" + String.join(",", components) + ")";
        String seedShader = name + "-seed." + stage.getExtension();
        Files.writeString(root.resolve(seedShader), "void main() { value = " + constant + "; }\n");
        Files.writeString(root.resolve(name + "-clip.vert"), "void main() { position = vec4(point.xy * 2.0 - 1.0, 0.0, 1.0); }\n");
        String observed = switch (ShaderNodeNumericConversions.cardinality(to)) {
            case 1 -> "vec4(vec3(float(value)), 1.0)";
            case 2 -> "vec4(vec2(value), 0.0, 1.0)";
            case 3 -> "vec4(vec3(value), 1.0)";
            default -> "vec4(value)";
        };
        String observeShader = name + "-observe." + stage.getExtension();
        String presentShader = name + "-present.frag";
        Files.writeString(root.resolve(observeShader), "void main() { result = " + observed + "; }\n");
        Files.writeString(root.resolve(presentShader), "void main() { color = value; }\n");
        String definitions = "ShaderNodeDefinitions {\n"
                + definition("Seed", stage, seedShader, "", from + " value")
                + definition("Clip", Shader.ShaderType.Vertex, name + "-clip.vert", "vec3 point", "vec4 position")
                + definition("Observe", stage, observeShader, to + " value", "vec4 result")
                + definition("Present", Shader.ShaderType.Fragment, presentShader, "vec4 value", "vec4 color") + "}\n";
        Files.writeString(root.resolve(fixture), definitions);
        var parsed = new MatDefBlock(BlockLanguageParser.parse(new ByteArrayInputStream(
                "MaterialDef Numeric {\nMaterialParameters {\n}\nTechnique {\n}\n}\n".getBytes(StandardCharsets.UTF_8))).getFirst());
        TechniqueBlock technique = parsed.getTechniques().getFirst();
        ShaderNodeBlock seed = node("Seed", stage, fixture);
        ShaderNodeBlock observe = node("Observe", stage, fixture);
        ShaderNodeBlock clip = node("Clip", Shader.ShaderType.Vertex, fixture);
        clip.addInputMapping(new InputMappingBlock("point", "inPosition", null, null, "Clip", "Attr", null));
        clip.addOutputMapping(new OutputMappingBlock("position", "position", null, null, "Global", "Clip", null));
        ShaderNodeBlock present = node("Present", Shader.ShaderType.Fragment, fixture);
        present.addInputMapping(new InputMappingBlock("value", "result", null, null, "Present", "Observe", null));
        present.addOutputMapping(new OutputMappingBlock("color", "color", null, null, "Global", "Present", null));
        technique.addFragmentShaderNode(present);
        if (stage == Shader.ShaderType.Vertex) {
            technique.addVertexShaderNode(observe);
        } else {
            technique.addFragmentShaderNode(observe);
        }
        String observedNode = "Seed";
        String observedPort = "value";
        if (ShaderNodeNumericConversions.required(from, to)) {
            var prepared = ShaderNodeNumericConversions.prepare(project, from, to, stage);
            ShaderNodeBlock conversion = new ShaderNodeBlock(prepared.definition(), prepared.path());
            conversion.setName("Convert");
            conversion.addInputMapping(new InputMappingBlock("value", "value", null, null, "Convert", "Seed", null));
            observedNode = "Convert";
            observedPort = "result";
            if (stage == Shader.ShaderType.Vertex) {
                technique.addVertexShaderNode(conversion);
            } else {
                technique.addFragmentShaderNode(conversion);
            }
        }
        if (stage == Shader.ShaderType.Vertex) {
            technique.addVertexShaderNode(seed);
        } else {
            technique.addFragmentShaderNode(seed);
        }
        technique.addVertexShaderNode(clip);
        observe.addInputMapping(new InputMappingBlock("value", observedPort, null, null, "Observe", observedNode, null));
        String path = name + ".j3md";
        Files.writeString(root.resolve(path), parsed.toString());
        return path;
    }

    private static String definition(String name, Shader.ShaderType stage, String path, String input, String output) {
        return "ShaderNodeDefinition " + name + " {\nType: " + stage + "\nShader GLSL150: " + path
                + "\nInput {\n" + input + "\n}\nOutput {\n" + output + "\n}\n}\n";
    }

    private static ShaderNodeBlock node(String name, Shader.ShaderType stage, String path) {
        ShaderNodeDefinition definition = new ShaderNodeDefinition();
        definition.setName(name);
        definition.setType(stage);
        return new ShaderNodeBlock(definition, path);
    }

    private static float fixtureValue(String from, String to, int component) {
        float value = 2 + component * 2.0f;
        if (from.startsWith("f") || from.startsWith("v")) {
            value += .75f;
        }
        return !from.startsWith("u") && !to.startsWith("u") && component == 0 ? -value : value;
    }

    private static float[] expected(String source, String target) {
        int from = ShaderNodeNumericConversions.cardinality(source);
        int to = ShaderNodeNumericConversions.cardinality(target);
        boolean integerTarget = target.startsWith("i") || target.startsWith("u");
        float[] vector = new float[4];
        for (int component = 0; component < to; component++) {
            float value = from == 1 ? fixtureValue(source, target, 0)
                    : component < from ? fixtureValue(source, target, component) : component == 3 ? 1 : 0;
            vector[component] = integerTarget ? (int) value : value;
        }
        if (to == 1) {
            vector[1] = vector[0];
            vector[2] = vector[0];
        }
        if (to < 4) {
            vector[3] = 1;
        }
        return vector;
    }
}
