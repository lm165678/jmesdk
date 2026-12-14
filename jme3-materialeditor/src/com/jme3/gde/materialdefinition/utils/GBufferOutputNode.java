package com.jme3.gde.materialdefinition.utils;

import com.jme3.asset.AssetKey;
import com.jme3.asset.AssetManager;
import com.jme3.asset.ShaderNodeDefinitionKey;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.TechniqueBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock;
import com.jme3.material.MaterialDef;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.openide.filesystems.FileObject;

/** A single MRT terminal for a material-owned deferred surface technique. */
public final class GBufferOutputNode {
    private static final String SHADING_PARAMETER = "DeferredShadingId";
    public static final String WORLD_NORMAL = "GBufferWorldNormal";
    private static final String WORLD_NORMAL_PATH =
            "Common/MatDefs/ShaderNodes/Deferred/" + WORLD_NORMAL + ".j3sn";

    private GBufferOutputNode() {
    }

    public static boolean isWriter(ShaderNodeBlock node) {
        if (node.getDefinition() == null) {
            return false;
        }
        String name = node.getDefinition().getName();
        String path = node.getDefinition().getPath();
        return "GBufferOutput".equals(name)
                || WORLD_NORMAL.equals(name) && WORLD_NORMAL_PATH.equals(path)
                || "PbrSurfaceOutput".equals(name) && path != null && path.endsWith("/PbrSurfaceOutput.j3sn");
    }

    /**
     * 第一步：选择已经声明 ShadingId 的 GBuffer Technique。
     * 第二步：右键添加 GBufferOutput，将对应着色模型打包的 gbuffer0..4 接到它的 MRT 输入。
     * 第三步：保存 J3MD，并在延迟管线检查结果。该节点补入模型 ID 和阴影接收标记。
     * Each technique owns one terminal. The record layout must match the selected
     * shading model's decoder. An Int material parameter receives the shading model ID
     * that the renderer resolves for this material. Explicit IDs are also used as the
     * parameter default, while custom auto-assigned IDs exist only at runtime.
     */
    public static ShaderNodeBlock add(AssetManager assets, FileObject folder,
            MatDefBlock material, TechniqueBlock technique) throws IOException {
        return add(assets, folder, material, technique, false);
    }

    /**
     * 第一步：在自定义 GBuffer 图中添加 GBufferWorldNormal 作为唯一输出。
     * 第二步：连接 worldNormal 和可选的 gbuffer1W，其余记录按模型布局连接。
     * 第三步：所有变体均写入世界法线时，在材质顶层声明 GBufferNormal WorldSpace
     * 以允许后处理复用。切回其他布局前移除该声明。
     * The raw terminal remains the default. Neither terminal changes the
     * material-wide layout declaration on behalf of other techniques.
     */
    public static ShaderNodeBlock add(AssetManager assets, FileObject folder,
            MatDefBlock material, TechniqueBlock technique, boolean worldNormal) throws IOException {
        int techniqueIndex = material.getTechniques().indexOf(technique);
        if (!PbrDeferredTechnique.isGBuffer(technique) || techniqueIndex < 0
                || technique.getVertexShader() != null || technique.getFragmentShader() != null) {
            throw new IOException("Select a shader-node GBuffer technique with a deferred shading model first");
        }
        if (technique.getFragmentShaderNodes().stream().anyMatch(GBufferOutputNode::isWriter)) {
            throw new IOException("This technique already has a GBuffer output");
        }
        if (technique.getFragmentShaderNodes().stream()
                .anyMatch(node -> node.getOutputs() != null && !node.getOutputs().isEmpty())) {
            throw new IOException("Disconnect the existing fragment color outputs before adding GBufferOutput");
        }
        MatParamBlock parameter = material.getMatParam(SHADING_PARAMETER);
        if (parameter != null && !"Int".equals(parameter.getType())) {
            throw new IOException("The engine expects DeferredShadingId to be an Int material parameter");
        }

        ShaderNodeBlock terminal = create(assets, folder, technique, worldNormal);
        MatDefBlock candidate = parse(material.toString());
        TechniqueBlock candidateTechnique = candidate.getTechniques().get(techniqueIndex);
        candidateTechnique.addFragmentShaderNode(terminal);
        if (parameter == null) {
            candidate.addMatParam(new MatParamBlock("Int", SHADING_PARAMETER, null, null));
        }
        MaterialDef loaded;
        try {
            loaded = new J3MLoader().loadMaterialDef(BlockLanguageParser.parse(new ByteArrayInputStream(
                    candidate.toString().getBytes(StandardCharsets.UTF_8))), assets,
                    new AssetKey<>("GBufferOutputValidation.j3md"));
        } catch (RuntimeException failure) {
            throw new IOException("Could not load the generated GBuffer output: " + failure.getMessage(), failure);
        }
        int modelId = loaded.getShadingId();
        if (modelId <= 0 && loaded.getDeferredLightingShader() == null) {
            throw new IOException("GBufferOutput needs a ShadingId or a DeferredLightingShader declaration");
        }
        candidateTechnique.removeShaderNode(terminal);
        if (parameter == null) {
            String defaultId = modelId > 0 ? Integer.toString(modelId) : null;
            material.addMatParam(new MatParamBlock("Int", SHADING_PARAMETER, null, defaultId));
        }
        technique.addFragmentShaderNode(terminal);
        return terminal;
    }

    static ShaderNodeBlock create(AssetManager assets, FileObject folder, TechniqueBlock technique) throws IOException {
        return create(assets, folder, technique, false);
    }

    private static ShaderNodeBlock create(AssetManager assets, FileObject folder,
            TechniqueBlock technique, boolean worldNormal) throws IOException {
        String path = worldNormal ? WORLD_NORMAL_PATH : BuiltinShaderNodeAssets.provisionGBufferOutput(folder);
        List<ShaderNodeDefinition> definitions = assets.loadAsset(new ShaderNodeDefinitionKey(path));
        ShaderNodeBlock terminal = new ShaderNodeBlock(definitions.getFirst(), path);
        String base = definitions.getFirst().getName();
        String name = base;
        int index = 2;
        while (technique.getShaderNodes().stream().map(ShaderNodeBlock::getName).toList().contains(name)) {
            name = base + index++;
        }
        terminal.setName(name);
        return terminal;
    }

    private static MatDefBlock parse(String text) throws IOException {
        return new MatDefBlock(BlockLanguageParser.parse(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))).getFirst());
    }
}
