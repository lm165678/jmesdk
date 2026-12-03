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
package com.jme3.gde.materialdefinition.utils;

import com.jme3.asset.AssetInfo;
import com.jme3.asset.AssetKey;
import com.jme3.asset.AssetManager;
import com.jme3.asset.ShaderNodeDefinitionKey;
import com.jme3.gde.materialdefinition.fileStructure.DefinesBlock;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.TechniqueBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.DefineBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock;
import com.jme3.material.plugins.ShaderNodeDefinitionLoader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/** Supplies project-local assets for built-ins that the engine cannot load or compile directly. */
public final class BuiltinShaderNodeAssets {

    public static final String PBR_DEFINITION = "Common/MatDefs/ShaderNodes/PBRLighting/PBRLighting.j3sn";
    private static final String BUILTIN_ROOT = "Common/MatDefs/ShaderNodes/";
    private static final String GENERATED_ROOT = "Shaders/ShaderNodeBuiltins/";
    private static final java.util.Map<String, String> FRAGMENT_VARIANTS = java.util.Map.of(
            BUILTIN_ROOT + "Basic/FragmentMat3Vec3Mult.j3sn", BUILTIN_ROOT + "Basic/Mat3Vec3Mult.j3sn",
            BUILTIN_ROOT + "Basic/FragmentTransformPosition.j3sn", BUILTIN_ROOT + "Basic/TransformPosition.j3sn",
            BUILTIN_ROOT + "Misc/FragmentPerspectiveDivide.j3sn", BUILTIN_ROOT + "Misc/PerspectiveDivide.j3sn",
            BUILTIN_ROOT + "Environment/FragmentReflect.j3sn", BUILTIN_ROOT + "Environment/reflect.j3sn");
    private static final String PBR_FRAGMENT = BUILTIN_ROOT + "PBRLighting/pbrLighting.frag";
    private static final String SKINNING = BUILTIN_ROOT + "HardwareSkinning/HardwareSkinning.j3sn";
    private static final String BASIC_SKINNING_VERTEX = BUILTIN_ROOT + "HardwareSkinning/basicGpuSkinning.vert";
    private static final String FULL_SKINNING_VERTEX = BUILTIN_ROOT + "HardwareSkinning/fullGpuSkinning.vert";
    private static final Set<String> SPACED_DEFAULTS = Set.of("Lighting/Lighting.j3sn",
            "Math/CrossVec3.j3sn", "Math/NormalizeVec2.j3sn", "Math/NormalizeVec3.j3sn", "Math/NormalizeVec4.j3sn",
            "Math/VertexCrossVec3.j3sn", "Math/VertexNormalizeVec2.j3sn", "Math/VertexNormalizeVec3.j3sn",
            "Math/VertexNormalizeVec4.j3sn");
    private static final Pattern CONSTRUCTOR_DEFAULT = Pattern.compile(
            "(?m)^(\\h*(?:[biu]?vec[234]|mat[234])\\h+\\w+\\h+)(\\w+\\([^()\\r\\n]*\\))(?=\\h*$)");

    public static final String LEGACY_ALPHA_DISCARD = BUILTIN_ROOT + "Basic/AlphaDiscard.j3sn";

    public static boolean isLegacyAlphaDiscard(ShaderNodeDefinition definition, String path) {
        return "AlphaDiscard".equals(definition.getName()) && definition.isNoOutput()
                && (LEGACY_ALPHA_DISCARD.equals(path) || path.startsWith("Shaders/ShaderNodeBuiltins/"));
    }

    private BuiltinShaderNodeAssets() {
    }

    /**
     * Returns SDK-owned fragment counterparts for allowlisted, stage-neutral
     * arithmetic nodes. No engine resource is modified or shadowed.
     * <p>第一步：将这些描述加入节点选择列表。第二步：选中后调用 prepare，
     * 将可移植的片元定义写入项目；VS 专属的蒙皮和顶点输出不会转换。</p>
     * <p>可选植被库：先导出匹配的 jme3-foliage-materials 并构建 SDK，
     * 再从节点列表选择 Foliage 节点；未安装该库时保留原列表。</p>
     */
    public static List<String> additionalDefinitions() {
        return java.util.stream.Stream.of(FRAGMENT_VARIANTS.keySet().stream(),
                ShaderNodeConstants.definitions().stream(), ShaderNodeMathAssets.definitions().stream(),
                foliageDefinitions().stream())
                .flatMap(java.util.function.Function.identity()).sorted().toList();
    }

    /** Optional engine foliage nodes; absent bundles do not create broken picker entries. */
    private static List<String> foliageDefinitions() {
        String root = "Common/MatDefs/ShaderNodes/Foliage/";
        if (BuiltinShaderNodeAssets.class.getResource("/" + root + "Wind.j3sn") == null) {
            return List.of();
        }
        return List.of("Wind", "LeafNormal", "Transmission", "DistanceFade", "Variation", "AlphaClip")
                .stream().map(name -> root + name + ".j3sn").toList();
    }

    private static String definitionSource(AssetManager manager, String path) throws IOException {
        String original = FRAGMENT_VARIANTS.get(path);
        if (original == null) {
            return readAsset(manager, path);
        }
        String source = readAsset(manager, original);
        String name = fileName(path).replace(".j3sn", "");
        source = source.replaceAll("ShaderNodeDefinition\\h+\\w+", "ShaderNodeDefinition " + name)
                .replaceAll("Type\\h*:\\h*Vertex", "Type: Fragment");
        String[][] defaults = switch (name) {
            case "FragmentMat3Vec3Mult" -> new String[][]{{"mat3", "matrix3", "mat3(1.0)"}, {"vec3", "vector3", "vec3(0.0)"}};
            case "FragmentTransformPosition" -> new String[][]{{"vec3", "inputPosition", "vec3(0.0)"}, {"mat4", "transformsMatrix", "mat4(1.0)"}};
            case "FragmentPerspectiveDivide" -> new String[][]{{"vec4", "inVec", "vec4(0.0,0.0,0.0,1.0)"}};
            default -> new String[][]{{"vec3", "position", "vec3(0.0)"}, {"vec3", "normal", "vec3(0.0,0.0,1.0)"},
                    {"vec3", "camPosition", "vec3(0.0,0.0,1.0)"}, {"mat4", "worldMatrix", "mat4(1.0)"}};
        };
        for (String[] item : defaults) {
            source = source.replaceAll("(?m)^(\\h*" + item[0] + "\\h+" + item[1] + ")\\h*$", "$1 " + item[2]);
        }
        return normalizeDefaults(source);
    }

    /** Reads a node description for the picker without creating project assets. */
    public static List<ShaderNodeDefinition> loadForSelection(AssetManager manager, String path) throws IOException {
        if (ShaderNodeConstants.isDefinition(path)) {
            return ShaderNodeConstants.load(manager, path);
        }
        if (ShaderNodeMathAssets.isDefinition(path)) {
            return ShaderNodeMathAssets.load(manager, path);
        }
        ShaderNodeDefinitionKey key = new ShaderNodeDefinitionKey(path);
        key.setLoadDocumentation(true);
        if (!hasSpacedDefaults(path) && !SKINNING.equals(path) && !FRAGMENT_VARIANTS.containsKey(path)) {
            return manager.loadAsset(key);
        }
        String definition = definitionSource(manager, path);
        byte[] normalized = (SKINNING.equals(path) ? skinningDefinition(definition) : normalizeDefaults(definition))
                .getBytes(StandardCharsets.UTF_8);
        AssetInfo source = new AssetInfo(manager, key) {
            @Override
            public InputStream openStream() {
                return new ByteArrayInputStream(normalized);
            }
        };
        @SuppressWarnings("unchecked")
        List<ShaderNodeDefinition> definitions = (List<ShaderNodeDefinition>) new ShaderNodeDefinitionLoader().load(source);
        return definitions;
    }

    /**
     * Resolves a definition before adding the node to a material. Generated
     * copies use content-addressed paths and retain every original user asset.
     *
     * <p>第一步：在添加节点对话框选择一个内置节点。</p>
     * <p>第二步：点击确定后，旧引擎中需要兼容处理的定义会写入项目的
     * Shaders/ShaderNodeBuiltins 目录。保存并发布时将该目录随场景资源携带。</p>
     */
    public static String prepare(AssetManager manager, FileObject assetFolder, String path) throws IOException {
        if (ShaderNodeConstants.isDefinition(path)) {
            return ShaderNodeConstants.prepare(assetFolder, path);
        }
        if (ShaderNodeMathAssets.isDefinition(path)) {
            return ShaderNodeMathAssets.prepare(assetFolder, path);
        }
        if (!path.startsWith(BUILTIN_ROOT)) {
            return path;
        }
        String source = definitionSource(manager, path);
        String definition = hasSpacedDefaults(path) ? normalizeDefaults(source) : source;
        if (PBR_DEFINITION.equals(path)) {
            String fragment = storeResource(assetFolder, "PbrDirectLighting.frag");
            definition = definition.replace(PBR_FRAGMENT, fragment);
        } else if (SKINNING.equals(path)) {
            String basic = storeResource(assetFolder, "BasicGpuSkinning.vert");
            String full = storeResource(assetFolder, "FullGpuSkinning.vert");
            definition = skinningDefinition(definition).replace(BASIC_SKINNING_VERTEX, basic)
                    .replace(FULL_SKINNING_VERTEX, full);
        }
        if (definition.contains(".glsl")) {
            // GLSLLoader exposes .glsl as an import Reader. A node stage
            // requires the real vertex or fragment suffix to resolve imports.
            for (ShaderNodeDefinition node : loadForSelection(manager, path)) {
                for (String shaderPath : node.getShadersPath()) {
                    if (shaderPath.endsWith(".glsl")) {
                        String name = fileName(shaderPath);
                        name = name.substring(0, name.length() - 4) + "." + node.getType().getExtension();
                        String shader = readAsset(manager, shaderPath);
                        if (node.getName().matches("(?:Vertex)?SplitVec[234]")) {
                            // Output variables x/y/z/w also match swizzle tokens in the generator.
                            shader = shader.replace("value.x", "value[0]").replace("value.y", "value[1]")
                                    .replace("value.z", "value[2]").replace("value.w", "value[3]");
                        }
                        String stage = store(assetFolder, name, shader.getBytes(StandardCharsets.UTF_8));
                        definition = definition.replace(shaderPath, stage);
                    }
                }
            }
        }
        return definition.equals(source) && !FRAGMENT_VARIANTS.containsKey(path) ? path
                : store(assetFolder, fileName(path), definition.getBytes(StandardCharsets.UTF_8));
    }

    private static String skinningDefinition(String definition) {
        return definition.replaceAll("(?m)^\\h*mat4\\h+boneMatrices\\[NumberOfBones\\]\\h*\\R", "")
                .replaceAll("(?m)^\\h*@input boneMatrices.*\\R", "");
    }

    /**
     * Supplies jME's hardware-skinning inputs. The skinning shader reads the
     * engine's bone matrix uniform directly because the node generator copies
     * arrays as if they were single elements. The no-bones variant passes mesh
     * attributes through for static meshes and software skinned meshes.
     *
     * <p>第一步：添加 BasicGPUSkinning 或 FullGPUSkinning。</p>
     * <p>第二步：把节点的输出接到后续顶点处理。SkinningControl 会在运行时填入骨骼矩阵。</p>
     */
    public static void addSkinningDefaults(MatDefBlock material, TechniqueBlock technique, ShaderNodeBlock node,
            ShaderNodeDefinition definition) throws IOException {
        String path = node.getDefinition().getPath();
        if (!path.startsWith(GENERATED_ROOT) || !path.endsWith("/HardwareSkinning.j3sn")) {
            return;
        }
        MatParamBlock count = material.getMatParam("NumberOfBones");
        MatParamBlock matrices = material.getMatParam("BoneMatrices");
        if ((count != null && !"Int".equals(count.getType()))
                || (matrices != null && !"Matrix4Array".equals(matrices.getType()))) {
            throw new IOException("Hardware skinning requires Int NumberOfBones and Matrix4Array BoneMatrices");
        }
        DefinesBlock defines = technique.getDefines();
        boolean hasBoneDefine = false;
        if (defines != null) {
            for (DefineBlock define : defines.getDefineBlocks()) {
                boolean boneMacro = "NUMBEROFBONES".equals(define.getName());
                boolean boneCount = "NumberOfBones".equals(define.getDefine());
                if (boneMacro != boneCount) {
                    throw new IOException("Hardware skinning uses NUMBEROFBONES : NumberOfBones");
                }
                hasBoneDefine |= boneMacro;
            }
        }
        if (count == null) {
            material.addMatParam(new MatParamBlock("Int", "NumberOfBones", null, null));
        }
        if (matrices == null) {
            material.addMatParam(new MatParamBlock("Matrix4Array", "BoneMatrices", null, null));
        }
        if (!hasBoneDefine) {
            technique.addDefine(new DefineBlock("NUMBEROFBONES", "NumberOfBones"));
        }

        // inPosition is always declared by jME for the vertex stage.
        node.addInputMapping(InputMappingBlock.expression(node.getName(), "modelPosition", "vec4(inPosition.xyz,1.0)"));
        addAttribute(node, "boneWeight", "inHWBoneWeight", null);
        addAttribute(node, "boneIndex", "inHWBoneIndex", null);
        if ("FullGPUSkinning".equals(definition.getName())) {
            addAttribute(node, "modelNormal", "inNormal", null);
            addAttribute(node, "modelTangent", "inTangent", "xyz");
        }
    }

    private static void addAttribute(ShaderNodeBlock node, String input, String attribute, String swizzle) {
        node.addInputMapping(new InputMappingBlock(input, attribute, null, swizzle, node.getName(), "Attr", null));
    }

    /** Installs white fallback textures for built-in nodes that sample an unconditional input. */
    public static void addSamplerDefaults(FileObject assetFolder, MatDefBlock material, ShaderNodeBlock node,
            ShaderNodeDefinition definition) throws IOException {
        String path = node.getDefinition().getPath();
        if ((!path.startsWith(BUILTIN_ROOT) && !path.startsWith(GENERATED_ROOT))
                || "Unshaded".equals(definition.getName())) {
            return;
        }
        for (ShaderNodeVariable input : definition.getInputs()) {
            boolean cube = "samplerCube".equals(input.getType());
            if (!cube && !"sampler2D".equals(input.getType())) {
                continue;
            }
            List<InputMappingBlock> inputs = node.getInputs();
            if (inputs != null && inputs.stream().anyMatch(mapping -> input.getName().equals(mapping.getLeftVar()))) {
                continue;
            }
            String kind = cube ? "TextureCubeMap" : "Texture2D";
            String texture = store(assetFolder, cube ? "WhiteCube.dds" : "White2D.dds", whiteTexture(cube));
            String baseName = InputMappingBlock.BUILTIN_SAMPLER_PREFIX + kind;
            String paramName = baseName;
            MatParamBlock parameter = material.getMatParam(paramName);
            for (int suffix = 1; parameter != null && (!kind.equals(parameter.getType())
                    || !texture.equals(parameter.getDefaultValue())); suffix++) {
                paramName = baseName + suffix;
                parameter = material.getMatParam(paramName);
            }
            if (parameter == null) {
                material.addMatParam(new MatParamBlock(kind, paramName, null, texture));
            }
            node.addInputMapping(new InputMappingBlock(input.getName(), paramName, null, null,
                    node.getName(), "MatParam", null));
        }
    }

    private static byte[] whiteTexture(boolean cube) {
        int faces = cube ? 6 : 1;
        ByteBuffer dds = ByteBuffer.allocate(128 + faces * 4).order(ByteOrder.LITTLE_ENDIAN);
        dds.putInt(0x20534444); // DDS magic
        dds.putInt(124); // DDS_HEADER size
        dds.putInt(0x100f); // Valid caps, dimensions, pitch and pixel format
        dds.putInt(1); // Height
        dds.putInt(1); // Width
        dds.putInt(4); // Pitch in bytes
        dds.position(76);
        dds.putInt(32); // DDS_PIXELFORMAT size
        dds.putInt(0x41); // RGB with alpha
        dds.putInt(0); // No FourCC
        dds.putInt(32); // Bits per pixel
        dds.putInt(0x00ff0000);
        dds.putInt(0x0000ff00);
        dds.putInt(0x000000ff);
        dds.putInt(0xff000000);
        dds.putInt(cube ? 0x1008 : 0x1000); // Texture and optional complex flag
        dds.putInt(cube ? 0xfe00 : 0); // Cubemap with all six faces
        dds.position(128);
        for (int face = 0; face < faces; face++) {
            dds.putInt(0xffffffff);
        }
        return dds.array();
    }

    static boolean isBuiltinPbrDefinition(String path) {
        return PBR_DEFINITION.equals(path) || path != null
                && path.startsWith(GENERATED_ROOT) && path.endsWith("/PBRLighting.j3sn");
    }

    static String provisionPbrSurfaceOutput(FileObject assetFolder) throws IOException {
        return provisionDefinition(assetFolder, "PbrSurfacePack");
    }

    static String provisionGBufferOutput(FileObject assetFolder) throws IOException {
        return provisionDefinition(assetFolder, "GBufferOutput");
    }

    private static String provisionDefinition(FileObject assetFolder, String resource) throws IOException {
        String fragment = storeResource(assetFolder, resource + ".frag");
        String name = resource + ".j3sn";
        try (InputStream stream = BuiltinShaderNodeAssets.class.getResourceAsStream(name)) {
            if (stream == null) {
                throw new IOException("Missing SDK shader node resource " + name);
            }
            String definition = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("__SHADER_PATH__", fragment);
            return store(assetFolder, name, definition.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static boolean hasSpacedDefaults(String path) {
        return path.startsWith(BUILTIN_ROOT) && SPACED_DEFAULTS.contains(path.substring(BUILTIN_ROOT.length()));
    }

    private static String normalizeDefaults(String source) {
        return CONSTRUCTOR_DEFAULT.matcher(source).replaceAll(match -> match.group(1)
                + match.group(2).replaceAll("\\h", ""));
    }

    private static String readAsset(AssetManager manager, String path) throws IOException {
        AssetInfo info = manager.locateAsset(new AssetKey<>(path));
        if (info == null) {
            throw new IOException("Missing shader node asset " + path);
        }
        try (InputStream stream = info.openStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static String storeResource(FileObject assetFolder, String name) throws IOException {
        try (InputStream stream = BuiltinShaderNodeAssets.class.getResourceAsStream(name)) {
            if (stream == null) {
                throw new IOException("Missing SDK shader node resource " + name);
            }
            return store(assetFolder, name, stream.readAllBytes());
        }
    }

    static synchronized String store(FileObject assetFolder, String name, byte[] contents) throws IOException {
        if (assetFolder == null || !assetFolder.isFolder()) {
            throw new IOException("The shader node needs a writable project asset folder");
        }
        String directory = GENERATED_ROOT + digest(contents);
        FileObject folder = FileUtil.createFolder(assetFolder, directory);
        FileObject existing = folder.getFileObject(name);
        if (existing != null) {
            if (!Arrays.equals(existing.asBytes(), contents)) {
                throw new IOException("Existing generated shader node asset differs: " + existing.getPath());
            }
        } else {
            FileObject file = folder.createData(name);
            try (OutputStream output = file.getOutputStream()) {
                output.write(contents);
            } catch (IOException failure) {
                try {
                    file.delete();
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        }
        return directory + '/' + name;
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException failure) {
            throw new AssertionError(failure);
        }
    }
}
