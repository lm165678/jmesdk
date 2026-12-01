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
    private static final List<String> BRANCH_TYPES = List.of("bool", "bvec2", "bvec3", "bvec4",
            "float", "vec2", "vec3", "vec4", "int", "ivec2", "ivec3", "ivec4",
            "uint", "uvec2", "uvec3", "uvec4", "mat2", "mat3", "mat4");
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
        return new Port(type, name, type.equals("bool") || type.equals("float") || type.equals("int") || type.equals("uint") || type.equals("sampler2D")
                ? value : type + "(" + value + ")", "");
    }

    private static Port output(String type, String name, String description) {
        return new Port(type, name, null, description);
    }

    private static void add(Map<String, Node> nodes, String name, List<Port> inputs, String type,
            String expression, String description) {
        int version = isIntegerVectorOrUnsigned(type) || inputs.stream().anyMatch(port -> isIntegerVectorOrUnsigned(port.type())) ? 150 : 100;
        nodes.put(name, new Node(name, inputs, List.of(output(type, "result", description)),
                "result = " + expression + ";", description, version));
    }

    private static boolean isIntegerVectorOrUnsigned(String type) {
        return type.equals("uint") || type.startsWith("uvec") || type.startsWith("ivec");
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
        addUnsignedNodes(nodes);
        addSignedVectorNodes(nodes);
        addBranchNodes(nodes);
        return java.util.Collections.unmodifiableMap(nodes);
    }

    /**
     * 第一步：在节点搜索中选择 VS/FS 的 Vec2ToUVec2，转换非负像素坐标。
     * 第二步：使用 ModuloUVec2、BitAndUVec2 等节点，按分量处理整数。
     * 第三步：需要浮点输出时，用 UVec2ToVec2 转回。无符号节点使用 GLSL150。
     */
    private static void addUnsignedNodes(Map<String, Node> nodes) {
        String[][] operations = {
            {"Add", "a + b", "Unsigned addition. Wraps on overflow.", "0u"},
            {"Subtract", "a - b", "Unsigned subtraction. Wraps on underflow.", "0u"},
            {"Multiply", "a * b", "Unsigned multiplication. Wraps on overflow.", "1u"},
            {"Divide", "a / b", "Unsigned integer division. Divisors must be nonzero.", "1u"},
            {"Modulo", "a % b", "Unsigned remainder. Divisors must be nonzero.", "1u"},
            {"Min", "min(a, b)", "Unsigned minimum.", "1u"},
            {"Max", "max(a, b)", "Unsigned maximum.", "1u"},
            {"BitAnd", "a & b", "Unsigned bitwise AND.", "1u"},
            {"BitOr", "a | b", "Unsigned bitwise OR.", "0u"},
            {"BitXor", "a ^ b", "Unsigned bitwise XOR.", "0u"},
            {"ShiftLeft", "a << b", "Left shift. Counts must be in [0,31].", "1u"},
            {"ShiftRight", "a >> b", "Logical right shift. Counts must be in [0,31].", "1u"}
        };
        for (int components = 1; components <= 4; components++) {
            String type = components == 1 ? "uint" : "uvec" + components;
            String suffix = components == 1 ? "UInt" : "UVec" + components;
            String floatType = components == 1 ? "float" : "vec" + components;
            String floatSuffix = components == 1 ? "Float" : "Vec" + components;
            for (String[] operation : operations) {
                add(nodes, operation[0] + suffix, List.of(input(type, "a", "0u"), input(type, "b", operation[3])),
                        type, operation[1], operation[2] + " Component-wise.");
            }
            add(nodes, "Clamp" + suffix, List.of(input(type, "value", "0u"),
                    input(type, "minimum", "0u"), input(type, "maximum", "1u")),
                    type, "clamp(value, minimum, maximum)", "Unsigned clamp. Minimum must not exceed maximum.");
            add(nodes, "BitNot" + suffix, List.of(input(type, "value", "0u")),
                    type, "~value", "Unsigned bitwise complement.");
            add(nodes, floatSuffix + "To" + suffix, List.of(input(floatType, "value", "0.0")),
                    type, type + "(value)", "Truncates finite nonnegative values in the unsigned 32-bit range.");
            add(nodes, suffix + "To" + floatSuffix, List.of(input(type, "value", "0u")),
                    floatType, floatType + "(value)", "Converts unsigned values to floating point.");
            if (components > 1) {
                addIntegerVectorPorts(nodes, components, type, suffix, "uint", "0u", "Unsigned");
            }
        }
    }

    /**
     * 第一步：选择 VS 或 FS 的 ConstructIVec2/3/4，连接 int 分量或有符号常量。
     * 第二步：按需连接同尺寸的算术、位运算或拆分节点。
     * 第三步：需要浮点结果时，用 IVec2ToVec2 等节点转换。运算节点使用 GLSL150。
     */
    private static void addSignedVectorNodes(Map<String, Node> nodes) {
        String[][] operations = {
            {"Add", "a + b", "Signed addition.", "0"},
            {"Subtract", "a - b", "Signed subtraction.", "0"},
            {"Multiply", "a * b", "Signed multiplication.", "1"},
            {"Divide", "a / b", "Signed division. Divisors must be nonzero and quotients representable.", "1"},
            {"Modulo", "a - (a / b) * b", "Remainder has the dividend's sign. Divisors must be nonzero and quotients representable.", "1"},
            {"Min", "min(a, b)", "Signed minimum.", "1"},
            {"Max", "max(a, b)", "Signed maximum.", "1"},
            {"BitAnd", "a & b", "Signed bitwise AND.", "1"},
            {"BitOr", "a | b", "Signed bitwise OR.", "0"},
            {"BitXor", "a ^ b", "Signed bitwise XOR.", "0"},
            {"ShiftLeft", "a << b", "Left shift. Counts must be in [0,31].", "1"},
            {"ShiftRight", "a >> b", "Arithmetic right shift. Counts must be in [0,31].", "1"}
        };
        for (int components = 2; components <= 4; components++) {
            String type = "ivec" + components;
            String suffix = "IVec" + components;
            String floatType = "vec" + components;
            String floatSuffix = "Vec" + components;
            for (String[] operation : operations) {
                add(nodes, operation[0] + suffix, List.of(input(type, "a", "0"), input(type, "b", operation[3])),
                        type, operation[1], operation[2] + " Component-wise.");
            }
            add(nodes, "Clamp" + suffix, List.of(input(type, "value", "0"),
                    input(type, "minimum", "0"), input(type, "maximum", "1")),
                    type, "clamp(value, minimum, maximum)", "Signed clamp. Minimum must not exceed maximum.");
            add(nodes, "BitNot" + suffix, List.of(input(type, "value", "0")),
                    type, "~value", "Signed bitwise complement.");
            add(nodes, "Negate" + suffix, List.of(input(type, "value", "0")),
                    type, "-value", "Signed negation. The minimum signed value has no representable positive value.");
            add(nodes, "Abs" + suffix, List.of(input(type, "value", "0")),
                    type, "abs(value)", "Signed absolute value. Excludes the minimum signed value.");
            add(nodes, "Sign" + suffix, List.of(input(type, "value", "0")),
                    type, "sign(value)", "Returns -1, 0 or 1 per component.");
            add(nodes, floatSuffix + "To" + suffix, List.of(input(floatType, "value", "0.0")),
                    type, type + "(value)", "Truncates finite values in the signed 32-bit range toward zero.");
            add(nodes, suffix + "To" + floatSuffix, List.of(input(type, "value", "0")),
                    floatType, floatType + "(value)", "Converts signed values to floating point.");
            addIntegerVectorPorts(nodes, components, type, suffix, "int", "0", "Signed");
        }
    }

    private static void addIntegerVectorPorts(Map<String, Node> nodes, int components, String type,
            String suffix, String scalarType, String zero, String kind) {
        List<String> fields = List.of("x", "y", "z", "w").subList(0, components);
        add(nodes, "Construct" + suffix, fields.stream().map(field -> input(scalarType, field, zero)).toList(),
                type, type + "(" + String.join(", ", fields) + ")",
                "Constructs " + (kind.equals("Unsigned") ? "an unsigned" : "a signed") + " vector.");
        // Port names differ from swizzles so the shader generator only renames the port.
        List<Port> outputs = fields.stream()
                .map(field -> output(scalarType, "component" + field.toUpperCase(java.util.Locale.ROOT), kind + " component."))
                .toList();
        String code = fields.stream()
                .map(field -> "component" + field.toUpperCase(java.util.Locale.ROOT) + " = value." + field + ";")
                .collect(java.util.stream.Collectors.joining("\n    "));
        String name = "Split" + suffix;
        nodes.put(name, new Node(name, List.of(input(type, "value", zero)), outputs,
                code, "Extracts the " + kind.toLowerCase(java.util.Locale.ROOT) + " vector components.", 150));
    }

    /**
     * 第一步：搜索 If、IfElse 或 SwitchCase，按阶段和结果类型选择节点。
     * 第二步：连接条件与结果。SwitchCase 使用整数索引 0 到 3，其他值走默认端口。
     * 第三步：StaticSwitch 的 Enable macro 复选框控制材质变体。AlphaDiscard 仅在 FS，
     * 将 result 接到使用它的节点，alpha 小于 cutoff 时丢弃当前片元。
     */
    private static void addBranchNodes(Map<String, Node> nodes) {
        for (String type : BRANCH_TYPES) {
            String suffix = typeSuffix(type);
            String zero = type.startsWith("b") ? "false" : type.startsWith("u") ? "0u"
                    : type.startsWith("i") ? "0" : "0.0";
            int version = isIntegerVectorOrUnsigned(type) ? 150 : 100;
            Port value = input(type, "value", zero);
            Port condition = input("bool", "condition", "false");
            Port on = input(type, "whenTrue", zero);
            Port off = input(type, "whenFalse", zero);
            Port fallback = input(type, "fallback", zero);
            branch(nodes, "If" + suffix, List.of(condition, value, fallback), type, version,
                    "result = fallback;\n    if (condition) {\n        result = value;\n    }",
                    "Uses the value when the condition is true and falls back otherwise.");
            branch(nodes, "IfElse" + suffix, List.of(condition, on, off), type, version,
                    "if (condition) {\n        result = whenTrue;\n    } else {\n        result = whenFalse;\n    }",
                    "Selects one of two values with a runtime boolean.");
            branch(nodes, "SwitchCase" + suffix, List.of(input("int", "index", "0"),
                    input(type, "case0", zero), input(type, "case1", zero), input(type, "case2", zero),
                    input(type, "case3", zero), fallback), type, 150,
                    "switch (index) {\n        case 0: result = case0; break;\n        case 1: result = case1; break;\n"
                    + "        case 2: result = case2; break;\n        case 3: result = case3; break;\n"
                    + "        default: result = fallback; break;\n    }",
                    "Selects cases 0 through 3 using an integer index.");
            branch(nodes, "StaticSwitch" + suffix, List.of(on, off), type, version,
                    "\n#if defined(SDK_STATIC_SWITCH)\n    result = whenTrue;\n#else\n    result = whenFalse;\n#endif",
                    "Selects a value at shader compilation time through a Boolean material define.");
            branch(nodes, "AlphaDiscard" + suffix, List.of(input("float", "alpha", "1.0"),
                    input("float", "cutoff", "0.5"), value), type, version,
                    "if (alpha < cutoff) {\n        discard;\n    }\n    result = value;",
                    "Fragment only. Discards below the cutoff and passes through the value. Use result on the output path.");
        }
    }

    private static void branch(Map<String, Node> nodes, String name, List<Port> inputs,
            String type, int version, String code, String description) {
        nodes.put(name, new Node(name, inputs, List.of(output(type, "result", description)), code, description, version));
    }

    private static List<String> createPaths() {
        List<String> paths = new ArrayList<>();
        for (String stage : List.of("Vertex", "Fragment")) {
            for (String name : NODES.keySet()) {
                if (!stage.equals("Vertex") || !name.startsWith("AlphaDiscard")) {
                    paths.add(ROOT + stage + name + ".j3sn");
                }
            }
        }
        return List.copyOf(paths);
    }

    private static String typeSuffix(String type) {
        return Character.toUpperCase(type.charAt(0)) + type.substring(1);
    }

    public static List<String> alphaDiscardTypes() {
        return BRANCH_TYPES;
    }

    public static String alphaDiscardPath(String type) {
        if (!BRANCH_TYPES.contains(type)) {
            throw new IllegalArgumentException("Unsupported AlphaDiscard value type: " + type);
        }
        return ROOT + "FragmentAlphaDiscard" + typeSuffix(type) + ".j3sn";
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
        return prepare(assets, node, stage, name);
    }

    public static boolean isStaticSwitchTemplate(ShaderNodeDefinition definition, String path) {
        return definition.getName().matches("(Vertex|Fragment)StaticSwitch[A-Za-z0-9]+")
                && (path.startsWith("Shaders/ShaderNodeBuiltins/") || isDefinition(path))
                && NODES.containsKey(definition.getName().replaceFirst("^(Vertex|Fragment)", ""));
    }

    public static String prepareStaticSwitch(FileObject assets, ShaderNodeDefinition definition, String parameter) throws IOException {
        String original = definition.getName();
        Node node = NODES.get(original.replaceFirst("^(Vertex|Fragment)", ""));
        String name = original + "__" + parameter;
        String variant = node.code().replace("SDK_STATIC_SWITCH", parameter);
        return prepare(assets, new Node(name.substring(definition.getType().name().length()), node.inputs(),
                node.outputs(), variant, node.description(), node.version()), definition.getType(), name);
    }

    private static String prepare(FileObject assets, Node node, Shader.ShaderType stage, String name) throws IOException {
        String shader = BuiltinShaderNodeAssets.store(assets, name + "." + stage.getExtension(),
                ("void main() {\n    " + node.code() + "\n}\n").getBytes(StandardCharsets.UTF_8));
        return BuiltinShaderNodeAssets.store(assets, name + ".j3sn",
                source(node, stage, shader).getBytes(StandardCharsets.UTF_8));
    }
}
