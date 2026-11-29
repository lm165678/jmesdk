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
package com.jme3.gde.materialdefinition.fileStructure;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.AssetKey;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.material.MaterialDef;
import com.jme3.material.TechniqueDef;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.openide.filesystems.LocalFileSystem;
import org.openide.filesystems.FileObject;

/**
 * Compiles/links all engine shader-node definitions and SDK fragment additions
 * with typed defaults in a real OpenGL context. Arguments are the engine
 * resources directory and an empty writable diagnostic-assets directory.
 * Requires OpenGL 4.3, LWJGL natives and SDK/NetBeans filesystem jars.
 * 第一步：指定引擎 resources 目录和独立诊断输出目录。
 * 第二步：运行本类，检查 ACTIVE_SUMMARY 的失败数为零。
 * This checks shader generation/linking, not image quality or every input value.
 */
public final class BuiltinShaderNodeSweep extends SimpleApplication {
    private final Path root;
    private final Path assets;
    private final CompletableFuture<Void> completion = new CompletableFuture<>();

    private BuiltinShaderNodeSweep(Path root, Path assets) {
        this.root = root;
        this.assets = assets;
    }

    public static void main(String[] args) throws Exception {
        BuiltinShaderNodeSweep app = new BuiltinShaderNodeSweep(Path.of(args[0]), Path.of(args[1]));
        Files.createDirectories(app.assets);
        writeFixtures(app.assets);
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        settings.setResolution(16, 16);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
        try {
            app.completion.get(30, TimeUnit.SECONDS);
        } finally {
            app.stop();
        }
    }

    private static void writeFixtures(Path folder) throws IOException {
        Files.writeString(folder.resolve("GraphFixtures.j3sn"),
                "ShaderNodeDefinitions {\nShaderNodeDefinition Clip {\nType: Vertex\n"
                + "Shader GLSL150: sweep-clip.vert\nInput {\nvec3 point\n}\nOutput {\nvec4 clip\n}\n}\n}\n");
        Files.writeString(folder.resolve("sweep-clip.vert"), "void main() { clip = vec4(point, 1.0); }\n");
        java.util.Map<String, String> expressions = java.util.Map.of(
                "float", "vec4(vec3(value),1.0)", "vec2", "vec4(value,0.0,1.0)",
                "vec3", "vec4(value,1.0)", "vec4", "value", "int", "vec4(float(value))", "Constant", "vec4(1.0)");
        StringBuilder definitions = new StringBuilder("ShaderNodeDefinitions {\n");
        for (var entry : expressions.entrySet()) {
            String type = entry.getKey();
            definitions.append("ShaderNodeDefinition ").append(type).append(" {\nType: Fragment\nShader GLSL150: observe-")
                    .append(type).append(".frag\nInput {\n");
            if (!"Constant".equals(type)) {
                definitions.append(type).append(" value\n");
            }
            definitions.append("}\nOutput {\nvec4 result\n}\n}\n");
            Files.writeString(folder.resolve("observe-" + type + ".frag"),
                    "void main() { result = " + entry.getValue() + "; }\n");
        }
        Files.writeString(folder.resolve("SweepFixtures.j3sn"), definitions.append("}\n"));
    }

    @Override
    public void simpleInitApp() {
        try {
            runSweep();
            completion.complete(null);
        } catch (Exception ex) {
            completion.completeExceptionally(ex);
        }
    }

    private void runSweep() throws Exception {
        Logger.getLogger("com.jme3.renderer.opengl.GLRenderer").setLevel(Level.SEVERE);
        assetManager.registerLocator(assets.toString(), FileLocator.class);
        int successes = 0;
        int failures = 0;
        LocalFileSystem fileSystem = new LocalFileSystem();
        fileSystem.setRootDirectory(assets.toFile());
        try (var paths = Files.walk(root.resolve("Common/MatDefs/ShaderNodes"))) {
            java.util.List<String> definitionsPaths = new java.util.ArrayList<>();
            for (Path file : paths.filter(path -> path.toString().endsWith(".j3sn")).sorted().toList()) {
                definitionsPaths.add(root.relativize(file).toString().replace('\\', '/'));
            }
            definitionsPaths.addAll(BuiltinShaderNodeAssets.additionalDefinitions());
            for (String path : definitionsPaths) {
                try {
                    String alias = BuiltinShaderNodeAssets.prepare(assetManager, fileSystem.getRoot(), path);
                    for (ShaderNodeDefinition definition : BuiltinShaderNodeAssets.loadForSelection(assetManager, path)) {
                        try {
                            Shader shader = shaderFor(path, alias, definition, fileSystem.getRoot(), true);
                            if (path.contains("HardwareSkinning")) {
                                for (Shader.ShaderSource source : shader.getSources()) {
                                    Files.writeString(assets.resolve(definition.getName() + '-' + source.getName()),
                                            source.getDefines() + source.getSource());
                                }
                            }
                            renderer.setShader(shader);
                            if (path.contains("HardwareSkinning")) {
                                renderer.setShader(shaderFor(path, alias, definition, fileSystem.getRoot(), false));
                            }
                            successes++;
                        } catch (Exception failed) {
                            System.out.println("ACTIVE_FAIL " + path + " " + definition.getName() + " "
                                    + failed.getMessage().replace('\n', ' '));
                            failures++;
                        }
                    }
                } catch (Exception failed) {
                    System.out.println("ASSET_FAIL " + path + " " + failed.getCause().getMessage().replace('\n', ' '));
                    failures++;
                }
            }
        }
        System.out.println("ACTIVE_SUMMARY passed=" + successes + " failed=" + failures);
        if (failures != 0) {
            throw new AssertionError("Shader-node library failures: " + failures);
        }
    }

    private Shader shaderFor(String path, String alias, ShaderNodeDefinition definition, FileObject output,
            boolean enableSkinning) throws IOException {
        String header = "MaterialDef Sweep {\nMaterialParameters {\n}\nTechnique {\n}\n}";
        MatDefBlock matDef = new MatDefBlock(BlockLanguageParser.parse(stream(header)).getFirst());
        TechniqueBlock technique = matDef.getTechniques().getFirst();
        ShaderNodeBlock candidate = new ShaderNodeBlock(definition, path);
        candidate.setName("Candidate");
        candidate.setDefinition(definition.getName(), alias);
        BuiltinShaderNodeAssets.addSkinningDefaults(matDef, technique, candidate, definition);
        candidate.addBuiltinInputDefaults(definition);
        BuiltinShaderNodeAssets.addSamplerDefaults(output, matDef, candidate, definition);
        ShaderNodeDefinition clipDef = new ShaderNodeDefinition();
        clipDef.setName("Clip");
        ShaderNodeBlock clip = new ShaderNodeBlock(clipDef, "GraphFixtures.j3sn");
        clip.addInputMapping(InputMappingBlock.expression("Clip", "point", "vec3(0.0)"));
        clip.addOutputMapping(output("Clip", "position", "clip"));
        technique.addVertexShaderNode(clip);
        if (definition.getType() == Shader.ShaderType.Vertex) {
            technique.addVertexShaderNode(candidate);
        } else {
            technique.addFragmentShaderNode(candidate);
        }
        String type = definition.isNoOutput() ? "Constant" : definition.getOutputs().getFirst().getType();
        ShaderNodeDefinition observerDef = new ShaderNodeDefinition();
        observerDef.setName(type);
        ShaderNodeBlock observer = new ShaderNodeBlock(observerDef, "SweepFixtures.j3sn");
        if (!definition.isNoOutput()) {
            observer.addInputMapping(input(type, "value", "Candidate", definition.getOutputs().getFirst().getName()));
        }
        observer.addOutputMapping(output(type, "color", "result"));
        technique.addFragmentShaderNode(observer);
        MaterialDef loaded = new J3MLoader().loadMaterialDef(BlockLanguageParser.parse(stream(matDef.toString())),
                assetManager, new AssetKey<>("Sweep.j3md"));
        TechniqueDef active = loaded.getTechniqueDefs(TechniqueDef.DEFAULT_TECHNIQUE_NAME).getFirst();
        var defines = active.createDefineList();
        Integer bones = active.getShaderParamDefineId("NumberOfBones");
        if (bones != null && enableSkinning) {
            defines.set(bones, 4);
        }
        return active.getShader(assetManager, renderer.getCaps(), defines);
    }

    private static InputMappingBlock input(String to, String name, String from, String value) {
        return new InputMappingBlock(name, value, null, null, to, from, null);
    }

    private static OutputMappingBlock output(String node, String global, String name) {
        return new OutputMappingBlock(global, name, null, null, "Global", node, null);
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
