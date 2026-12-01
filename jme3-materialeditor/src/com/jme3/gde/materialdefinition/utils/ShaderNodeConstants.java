/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition.utils;

import com.jme3.asset.AssetInfo;
import com.jme3.asset.AssetManager;
import com.jme3.asset.ShaderNodeDefinitionKey;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.material.plugins.ShaderNodeDefinitionLoader;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.openide.filesystems.FileObject;

/**
 * Portable typed literal nodes, stored as ordinary expression InputMappings.
 * No material parameters or runtime uniforms are introduced.
 * <p>第一步：在节点图右键 Constant，选择 VS/FS 及所需类型。uint/uvec 需要 GLSL150。
 * 第二步：编辑节点里的数值，按 Enter 或移开焦点提交；向量按分量编辑。
 * 第三步：连接输出并保存 J3MD。Undo/Redo 恢复常量，重新打开仍使用保存的值。
 * 发布项目时保留 Shaders/ShaderNodeBuiltins 中生成的定义和着色器。</p>
 */
public final class ShaderNodeConstants {
    private static final String ROOT = "Common/MatDefs/ShaderNodes/Constant/";
    private static final String GENERATED = "Shaders/ShaderNodeBuiltins/";

    public enum Type {
        Float("float", 1), Int("int", 1), Vec2("vec2", 2), Vec3("vec3", 3), Vec4("vec4", 4),
        IVec2("ivec2", 2), IVec3("ivec3", 3), IVec4("ivec4", 4),
        UInt("uint", 1), UVec2("uvec2", 2), UVec3("uvec3", 3), UVec4("uvec4", 4);

        public final String glsl;
        public final int components;

        Type(String glsl, int components) {
            this.glsl = glsl;
            this.components = components;
        }

        public boolean unsigned() {
            return glsl.startsWith("u");
        }

        public boolean integer() {
            return this == Int || glsl.startsWith("ivec") || unsigned();
        }

        public String expression(String[] values) {
            if (values.length != components) {
                throw new IllegalArgumentException("Expected " + components + " components");
            }
            List<String> normalized = new ArrayList<>();
            for (String value : values) {
                if (unsigned()) {
                    int bits = Integer.parseUnsignedInt(value.strip().replaceFirst("[uU]$", ""));
                    normalized.add(Integer.toUnsignedString(bits) + "u");
                } else if (integer()) {
                    normalized.add(Integer.toString(Integer.parseInt(value.trim())));
                } else {
                    float number = java.lang.Float.parseFloat(value.trim());
                    if (!java.lang.Float.isFinite(number)) {
                        throw new IllegalArgumentException("A constant must be finite");
                    }
                    normalized.add(java.lang.Float.toString(number));
                }
            }
            return components == 1 ? normalized.getFirst() : glsl + "(" + String.join(",", normalized) + ")";
        }

        public String[] values(String expression) {
            String raw = expression.trim();
            if (components > 1) {
                if (!raw.startsWith(glsl + "(") || !raw.endsWith(")")) {
                    throw new IllegalArgumentException("Expected " + glsl + " literal");
                }
                raw = raw.substring(glsl.length() + 1, raw.length() - 1);
            }
            String[] values = raw.split(",", -1);
            if (components > 1 && values.length == 1) {
                String scalar = values[0];
                values = new String[components];
                java.util.Arrays.fill(values, scalar);
            }
            expression(values);
            return values;
        }

        public String initialValue() {
            String[] values = new String[components];
            java.util.Arrays.fill(values, "0");
            return expression(values);
        }
    }

    private ShaderNodeConstants() {
    }

    public static String path(Type type, Shader.ShaderType stage) {
        return ROOT + (stage == Shader.ShaderType.Vertex ? "Vertex" : "Fragment") + "Constant" + type + ".j3sn";
    }

    public static List<String> definitions() {
        List<String> paths = new ArrayList<>();
        for (Shader.ShaderType stage : List.of(Shader.ShaderType.Vertex, Shader.ShaderType.Fragment)) {
            for (Type type : Type.values()) {
                paths.add(path(type, stage));
            }
        }
        return List.copyOf(paths);
    }

    public static boolean isDefinition(String path) {
        return definitions().contains(path);
    }

    /** Recognizes only SDK-owned, typed pass-through definitions. */
    public static Type type(ShaderNodeDefinition definition, String path) {
        if (!path.startsWith(ROOT) && !path.startsWith(GENERATED)) {
            return null;
        }
        for (Type type : Type.values()) {
            String name = (definition.getType() == Shader.ShaderType.Vertex ? "Vertex" : "Fragment") + "Constant" + type;
            if (name.equals(definition.getName()) && path.endsWith("/" + name + ".j3sn")
                    && definition.getInputs().size() == 1 && definition.getOutputs().size() == 1
                    && "value".equals(definition.getInputs().getFirst().getName())
                    && "result".equals(definition.getOutputs().getFirst().getName())
                    && type.glsl.equals(definition.getInputs().getFirst().getType())
                    && type.glsl.equals(definition.getOutputs().getFirst().getType())) {
                return type;
            }
        }
        return null;
    }

    public static String value(ShaderNodeBlock node, Type type) {
        if (node.getInputs() != null) {
            for (InputMappingBlock mapping : node.getInputs()) {
                if ("value".equals(mapping.getLeftVar())) {
                    if (mapping.getRightExpression() == null) {
                        throw new IllegalArgumentException("Constant input is connected to a variable");
                    }
                    return type.expression(type.values(mapping.getRightExpression()));
                }
            }
        }
        return type.initialValue();
    }

    /** Call inside the editor's graph transaction when the node already belongs to a technique. */
    public static void setValue(ShaderNodeBlock node, Type type, String expression) {
        String normalized = type.expression(type.values(expression));
        if (node.getInputs() != null) {
            for (InputMappingBlock mapping : List.copyOf(node.getInputs())) {
                if ("value".equals(mapping.getLeftVar())) {
                    node.removeInputMapping(mapping);
                }
            }
        }
        node.addInputMapping(InputMappingBlock.expression(node.getName(), "value", normalized));
    }

    public static List<ShaderNodeDefinition> load(AssetManager manager, String path) throws IOException {
        String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 5);
        Type type = Type.valueOf(name.substring(name.indexOf("Constant") + 8));
        String source = definition(name, type, name.startsWith("Vertex") ? Shader.ShaderType.Vertex : Shader.ShaderType.Fragment,
                "SdkConstantStage");
        byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
        AssetInfo info = new AssetInfo(manager, new ShaderNodeDefinitionKey(path)) {
            @Override
            public InputStream openStream() {
                return new ByteArrayInputStream(bytes);
            }
        };
        @SuppressWarnings("unchecked")
        List<ShaderNodeDefinition> definitions = (List<ShaderNodeDefinition>) new ShaderNodeDefinitionLoader().load(info);
        return definitions;
    }

    public static String prepare(FileObject assets, String path) throws IOException {
        String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 5);
        Type type = Type.valueOf(name.substring(name.indexOf("Constant") + 8));
        Shader.ShaderType stage = name.startsWith("Vertex") ? Shader.ShaderType.Vertex : Shader.ShaderType.Fragment;
        String code = "void main() {\n    result = value;\n}\n";
        String shader = BuiltinShaderNodeAssets.store(assets, name + "." + stage.getExtension(), code.getBytes(StandardCharsets.UTF_8));
        return BuiltinShaderNodeAssets.store(assets, name + ".j3sn",
                definition(name, type, stage, shader).getBytes(StandardCharsets.UTF_8));
    }

    private static String definition(String name, Type type, Shader.ShaderType stage, String shader) {
        return "ShaderNodeDefinitions {\nShaderNodeDefinition " + name + " {\n    Type: " + stage + "\n"
                + "    Documentation {\n        A typed literal constant. Edit the components in the node.\n    }\n"
                + "    Shader GLSL" + (type.unsigned() ? 150 : 100) + ": " + shader + "\n    Input {\n        " + type.glsl + " value " + type.initialValue()
                + "\n    }\n    Output {\n        " + type.glsl + " result\n    }\n}\n}\n";
    }
}
