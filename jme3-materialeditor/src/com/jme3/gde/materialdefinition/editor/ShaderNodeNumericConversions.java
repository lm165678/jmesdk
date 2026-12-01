/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Emits ordinary, typed J3SN conversion nodes so runtime shader generation keeps
 * dependency ordering, uniform declarations and cross-stage mappings intact.
 *
 * <p>第一步：连接 float、int、uint 或对应向量的不同类型端口。
 * 第二步：编辑器自动添加可见转换节点，保存后普通 Java 加载使用相同的 J3MD/J3SN。
 * 标量广播到所有分量；向量降维取前面的分量，升维补零，新增的 w 为 1。
 * 分量按 GLSL 构造函数转换。浮点转整数时向零截断，输入需在目标范围内。
 * 显式 swizzle 与数组、矩阵、纹理端口不由此转换。</p>
 */
final class ShaderNodeNumericConversions {
    record Prepared(String path, ShaderNodeDefinition definition) {
    }

    private ShaderNodeNumericConversions() {
    }

    static int cardinality(String type) {
        return switch (type == null ? "" : type) {
            case "float", "int", "uint" -> 1;
            case "vec2", "ivec2", "uvec2" -> 2;
            case "vec3", "ivec3", "uvec3" -> 3;
            case "vec4", "ivec4", "uvec4" -> 4;
            default -> 0;
        };
    }

    static boolean required(String source, String target) {
        return cardinality(source) > 0 && cardinality(target) > 0 && !source.equals(target);
    }

    static String expression(String source, String target) {
        int from = cardinality(source);
        int to = cardinality(target);
        if (from == 0 || to == 0) {
            throw new IllegalArgumentException("Only numeric scalars and vectors can be converted");
        }
        if (source.equals(target)) {
            return "value";
        }
        if (from == 1 || from == to) {
            return target + "(value)";
        }
        if (to < from) {
            return target + "(value." + "xyzw".substring(0, to) + ")";
        }
        StringBuilder arguments = new StringBuilder("value");
        for (int component = from; component < to; component++) {
            arguments.append(", ").append(literal(target, component == 3 ? 1 : 0));
        }
        return target + "(" + arguments + ")";
    }

    private static String literal(String type, int value) {
        if (type.startsWith("u")) {
            return value + "u";
        }
        if (type.startsWith("i")) {
            return Integer.toString(value);
        }
        return value + ".0";
    }

    static Prepared prepare(ProjectAssetManager assets, String source, String target,
            Shader.ShaderType stage) throws IOException {
        if (!required(source, target) || stage != Shader.ShaderType.Vertex && stage != Shader.ShaderType.Fragment) {
            throw new IllegalArgumentException("Invalid numeric conversion stage/types");
        }
        FileObject root = assets.getAssetFolder();
        if (root == null || !root.canWrite()) {
            throw new IOException("Numeric conversions need a writable project assets folder");
        }
        String name = "Convert" + Character.toUpperCase(source.charAt(0)) + source.substring(1)
                + "To" + Character.toUpperCase(target.charAt(0)) + target.substring(1);
        String glsl = "void main() {\n    result = " + expression(source, target) + ";\n}\n";
        String identity = "numeric-conversion-v3\n" + stage + "\n" + source + "\n" + target + "\n" + glsl;
        String folder = "Shaders/ShaderNodeBuiltins/Conversions/" + digest(identity) + "/";
        String shader = folder + name + "." + stage.getExtension();
        String path = folder + name + ".j3sn";
        String zero = literal(source, 0);
        String fallback = cardinality(source) == 1 ? zero : source + "(" + zero + ")";
        int version = source.startsWith("u") || target.startsWith("u") ? 150 : 100;
        String definition = "ShaderNodeDefinitions {\n"
                + "    ShaderNodeDefinition " + name + " {\n"
                + "        Type: " + stage + "\n"
                + "        Shader GLSL" + version + ": " + shader + "\n"
                + "        Documentation {\n"
                + "            Automatic numeric conversion from " + source + " to " + target + ".\n"
                + "        }\n"
                + "        Input {\n            " + source + " value " + fallback + "\n        }\n"
                + "        Output {\n            " + target + " result\n        }\n"
                + "    }\n}\n";
        store(root, shader, glsl);
        store(root, path, definition);
        return new Prepared(path, BuiltinShaderNodeAssets.loadForSelection(assets, path).getFirst());
    }

    // Failed publication must not leave a broken immutable asset that prevents retry.
    private static synchronized void store(FileObject root, String path, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        FileObject existing = root.getFileObject(path);
        if (existing != null) {
            if (!Arrays.equals(existing.asBytes(), bytes)) {
                throw new IOException("Existing generated conversion differs: " + path);
            }
            return;
        }
        FileObject file = FileUtil.createData(root, path);
        try (OutputStream output = file.getOutputStream()) {
            output.write(bytes);
        } catch (IOException | RuntimeException failure) {
            try {
                file.delete();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static String digest(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
