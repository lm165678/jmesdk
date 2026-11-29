/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition.utils;

import com.jme3.asset.AssetInfo;
import com.jme3.asset.AssetManager;
import com.jme3.asset.ShaderNodeDefinitionKey;
import com.jme3.material.plugins.ShaderNodeDefinitionLoader;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openide.filesystems.FileObject;

/**
 * Stage-specific common math/UV/texture nodes using standard GLSL operations.
 * Trigonometric inputs use radians, independently of UE's period-based nodes.
 * Texture dimensions query mip zero of the bound texture, not the viewport.
 *
 * <p>第一步：在 Add 搜索 Sin、Clamp、TextureSize2D、UVPanner 等名字。
 * 第二步：选择 Vertex（VS）或 Fragment（FS）以及 float/vec2/vec3/vec4 类型。
 * 第三步：连接输入；未连接的数值端口使用说明中的默认值。
 * TextureSize2D 连接 Texture2D 参数，输出像素宽高和倒数纹素尺寸，要求 GLSL150。
 * 第四步：保存 J3MD，发布时携带 Shaders/ShaderNodeBuiltins 下的生成资源。
 * 不修改引擎内置资源；已有节点的路径和行为保持不变。</p>
 */
public final class ShaderNodeMathAssets {
    private static final String ROOT = "Common/MatDefs/ShaderNodes/MathLibrary/";
    private static final Map<String, Node> NODES = createNodes();
    private static final List<String> PATHS = createPaths();
    private static final java.util.Set<String> PATH_SET = java.util.Set.copyOf(PATHS);

    private record Port(String type, String name, String initial, String description) {
    }

    private record Node(String name, List<Port> inputs, List<Port> outputs,
            String code, String description, int version) {
    }

    private ShaderNodeMathAssets() {
    }

    private static Port input(String type, String name, String value) {
        return new Port(type, name, type.equals("float") || type.equals("sampler2D")
                ? value : type + "(" + value + ")", "");
    }

    private static Port output(String type, String name, String description) {
        return new Port(type, name, null, description);
    }

    private static void add(Map<String, Node> nodes, String name, List<Port> inputs, String type,
            String expression, String description) {
        nodes.put(name, new Node(name, inputs, List.of(output(type, "result", description)),
                "result = " + expression + ";", description, 100));
    }

    private static Map<String, Node> createNodes() {
        Map<String, Node> nodes = new LinkedHashMap<>();
        String[][] unary = {
            {"Sin", "sin(value)", "Sine of radians, component-wise. Range [-1,1].", "0.0"},
            {"Cos", "cos(value)", "Cosine of radians, component-wise. Range [-1,1].", "0.0"},
            {"Tan", "tan(value)", "Tangent of radians. Undefined at odd multiples of pi/2.", "0.0"},
            {"ASin", "asin(value)", "Inverse sine in radians. Input must be in [-1,1].", "0.0"},
            {"ACos", "acos(value)", "Inverse cosine in radians. Input must be in [-1,1].", "0.0"},
            {"ATan", "atan(value)", "Inverse tangent in radians, in [-pi/2,pi/2].", "0.0"},
            {"Abs", "abs(value)", "Absolute value, component-wise.", "0.0"},
            {"Sign", "sign(value)", "Returns -1, 0 or 1 for each component.", "0.0"},
            {"Floor", "floor(value)", "Largest integer not greater than each component.", "0.0"},
            {"Ceil", "ceil(value)", "Smallest integer not less than each component.", "0.0"},
            {"Frac", "fract(value)", "Fractional part value-floor(value). Range [0,1), including negative inputs.", "0.0"},
            {"Round", "floor(value) + step(0.5, fract(value))", "Nearest integer; halfway values round toward positive infinity.", "0.0"},
            {"Truncate", "sign(value) * floor(abs(value))", "Drops the fractional part toward zero.", "0.0"},
            {"Sqrt", "sqrt(value)", "Square root. Input must be nonnegative.", "0.0"},
            {"InverseSqrt", "inversesqrt(value)", "Reciprocal square root. Input must be positive.", "1.0"},
            {"Exp", "exp(value)", "Natural exponential e raised to each component.", "0.0"},
            {"Exp2", "exp2(value)", "Two raised to each component.", "0.0"},
            {"Log", "log(value)", "Natural logarithm. Input must be positive.", "1.0"},
            {"Log2", "log2(value)", "Base-two logarithm. Input must be positive.", "1.0"},
            {"Radians", "radians(value)", "Converts degrees to radians.", "0.0"},
            {"Degrees", "degrees(value)", "Converts radians to degrees.", "0.0"},
            {"Saturate", "clamp(value, 0.0, 1.0)", "Clamps every component to [0,1].", "0.0"},
            {"Negate", "-value", "Negates every component.", "0.0"},
            {"Reciprocal", "1.0 / value", "Reciprocal of each component. Input must be nonzero.", "1.0"}
        };
        for (String type : List.of("float", "vec2", "vec3", "vec4")) {
            String suffix = type.equals("float") ? "Float" : "Vec" + type.charAt(3);
            for (String[] operation : unary) {
                add(nodes, operation[0] + suffix, List.of(input(type, "value", operation[3])), type,
                        operation[1], operation[2]);
            }
            add(nodes, "Clamp" + suffix, List.of(input(type, "value", "0.0"),
                    input(type, "minimum", "0.0"), input(type, "maximum", "1.0")), type,
                    "clamp(value, minimum, maximum)", "Clamps per component. Defaults: minimum=0, maximum=1; minimum must not exceed maximum.");
            add(nodes, "Min" + suffix, List.of(input(type, "a", "0.0"), input(type, "b", "1.0")), type,
                    "min(a, b)", "Component-wise minimum of two values.");
            add(nodes, "Max" + suffix, List.of(input(type, "a", "0.0"), input(type, "b", "1.0")), type,
                    "max(a, b)", "Component-wise maximum of two values.");
            add(nodes, "Modulo" + suffix, List.of(input(type, "value", "0.0"), input(type, "divisor", "1.0")), type,
                    "mod(value, divisor)", "GLSL modulo: value-divisor*floor(value/divisor). Divisor must be nonzero; differs from truncation-based remainder.");
            add(nodes, "ATan2" + suffix, List.of(input(type, "y", "0.0"), input(type, "x", "1.0")), type,
                    "atan(y, x)", "Two-argument arctangent in radians, [-pi,pi]. x and y must not both be zero.");
            add(nodes, "Step" + suffix, List.of(input(type, "edge", "0.5"), input(type, "value", "0.0")), type,
                    "step(edge, value)", "Returns 0 below edge and 1 otherwise, per component.");
            add(nodes, "SmoothStep" + suffix, List.of(input(type, "edge0", "0.0"), input(type, "edge1", "1.0"),
                    input(type, "value", "0.0")), type, "smoothstep(edge0, edge1, value)",
                    "Smooth Hermite transition in [0,1]. edge0 must be less than edge1.");
            add(nodes, "Lerp" + suffix, List.of(input(type, "a", "0.0"), input(type, "b", "1.0"),
                    input("float", "alpha", "0.5")), type, "mix(a, b, alpha)",
                    "Linear interpolation a*(1-alpha)+b*alpha. Alpha is not clamped; defaults to 0.5.");
            add(nodes, "Remap" + suffix, List.of(input(type, "value", "0.0"), input(type, "inMin", "0.0"),
                    input(type, "inMax", "1.0"), input(type, "outMin", "0.0"), input(type, "outMax", "1.0")), type,
                    "outMin + (value - inMin) * (outMax - outMin) / (inMax - inMin)",
                    "Linear range remapping without clamping. inMin and inMax must differ.");
            if (!type.equals("float")) {
                add(nodes, "Divide" + suffix, List.of(input(type, "a", "0.0"), input(type, "b", "1.0")), type,
                        "a / b", "Component-wise division; every divisor component must be nonzero.");
                add(nodes, "Length" + suffix, List.of(input(type, "value", "0.0")), "float",
                        "length(value)", "Euclidean length of the vector.");
                add(nodes, "Distance" + suffix, List.of(input(type, "a", "0.0"), input(type, "b", "1.0")), "float",
                        "distance(a, b)", "Euclidean distance between two positions.");
                add(nodes, "Reflect" + suffix, List.of(input(type, "incident", "0.0"), input(type, "normal", "1.0")), type,
                        "reflect(incident, normalize(normal))", "Reflection of an incident direction about a nonzero surface normal.");
            }
            if (type.equals("vec4")) {
                add(nodes, "AddVec4", List.of(input(type, "a", "0.0"), input(type, "b", "0.0")), type,
                        "a + b", "Component-wise addition.");
                add(nodes, "MultiplyVec4", List.of(input(type, "a", "1.0"), input(type, "b", "1.0")), type,
                        "a * b", "Component-wise multiplication.");
            }
        }
        add(nodes, "UVPanner", List.of(input("vec2", "uv", "0.0"), input("vec2", "speed", "1.0"),
                input("float", "time", "0.0")), "vec2", "uv + speed * time",
                "Pans UVs by speed times time. Connect Time in seconds; texture wrapping controls repetition.");
        add(nodes, "UVRotator", List.of(input("vec2", "uv", "0.0"), input("vec2", "center", "0.5"),
                input("float", "angle", "0.0")), "vec2",
                "center + mat2(cos(angle), sin(angle), -sin(angle), cos(angle)) * (uv - center)",
                "Rotates UVs around center, default (0.5,0.5). Angle is in radians.");
        add(nodes, "Fresnel", List.of(input("vec3", "normal", "0.0,0.0,1.0"),
                input("vec3", "viewDirection", "0.0,0.0,1.0"), input("float", "power", "5.0"),
                input("float", "baseReflectance", "0.04")), "float",
                "baseReflectance + (1.0 - baseReflectance) * pow(1.0 - clamp(dot(normalize(normal), normalize(viewDirection)), 0.0, 1.0), power)",
                "Schlick-style Fresnel. Normal and surface-to-camera direction must use the same space and be nonzero. Power defaults to 5; base reflectance to 0.04.");
        nodes.put("TextureSize2D", new Node("TextureSize2D", List.of(input("sampler2D", "textureMap", null)),
                List.of(output("vec2", "size", "Mip-zero dimensions in pixels: x=width, y=height."),
                        output("float", "width", "Mip-zero width in pixels."),
                        output("float", "height", "Mip-zero height in pixels."),
                        output("vec2", "texelSize", "UV size of one texel: 1/size.")),
                "size = vec2(textureSize(textureMap, 0));\n    width = size[0];\n    height = size[1];\n    texelSize = vec2(1.0) / size;",
                "Queries actual dimensions of the bound 2D texture at mip zero. Outputs size, width, height and reciprocal texel size. Requires GLSL150/OpenGL3; does not report viewport dimensions.", 150));
        return java.util.Collections.unmodifiableMap(nodes);
    }

    private static List<String> createPaths() {
        List<String> paths = new ArrayList<>();
        for (String stage : List.of("Vertex", "Fragment")) {
            for (String name : NODES.keySet()) {
                paths.add(ROOT + stage + name + ".j3sn");
            }
        }
        return List.copyOf(paths);
    }

    public static List<String> definitions() {
        return PATHS;
    }

    public static boolean isDefinition(String path) {
        return path != null && PATH_SET.contains(path);
    }

    private static Node node(String path) throws IOException {
        String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 5);
        Node node = NODES.get(name.replaceFirst("^(Vertex|Fragment)", ""));
        if (node == null) {
            throw new IOException("Unknown built-in math node: " + path);
        }
        return node;
    }

    private static String source(Node node, Shader.ShaderType stage, String shader) {
        String name = (stage == Shader.ShaderType.Vertex ? "Vertex" : "Fragment") + node.name();
        StringBuilder text = new StringBuilder("ShaderNodeDefinitions {\nShaderNodeDefinition ")
                .append(name).append(" {\n    Type: ").append(stage)
                .append("\n    Documentation {\n        ").append(node.description()).append('\n');
        for (Port port : node.outputs()) {
            text.append("        @output ").append(port.name()).append(' ').append(port.description()).append('\n');
        }
        text.append("    }\n    Shader GLSL").append(node.version()).append(": ").append(shader).append("\n    Input {\n");
        for (Port port : node.inputs()) {
            text.append("        ").append(port.type()).append(' ').append(port.name());
            if (port.initial() != null) {
                text.append(' ').append(port.initial());
            }
            text.append('\n');
        }
        text.append("    }\n    Output {\n");
        for (Port port : node.outputs()) {
            text.append("        ").append(port.type()).append(' ').append(port.name()).append('\n');
        }
        return text.append("    }\n}\n}\n").toString();
    }

    private static Shader.ShaderType stage(String path) {
        return path.substring(path.lastIndexOf('/') + 1).startsWith("Vertex")
                ? Shader.ShaderType.Vertex : Shader.ShaderType.Fragment;
    }

    public static List<ShaderNodeDefinition> load(AssetManager manager, String path) throws IOException {
        Node node = node(path);
        byte[] bytes = source(node, stage(path), "SdkMathStage").getBytes(StandardCharsets.UTF_8);
        ShaderNodeDefinitionKey key = new ShaderNodeDefinitionKey(path);
        key.setLoadDocumentation(true);
        AssetInfo info = new AssetInfo(manager, key) {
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
        Node node = node(path);
        Shader.ShaderType stage = stage(path);
        String name = (stage == Shader.ShaderType.Vertex ? "Vertex" : "Fragment") + node.name();
        String shader = BuiltinShaderNodeAssets.store(assets, name + "." + stage.getExtension(),
                ("void main() {\n    " + node.code() + "\n}\n").getBytes(StandardCharsets.UTF_8));
        return BuiltinShaderNodeAssets.store(assets, name + ".j3sn",
                source(node, stage, shader).getBytes(StandardCharsets.UTF_8));
    }
}
