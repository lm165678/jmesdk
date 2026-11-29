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

import com.jme3.asset.AssetKey;
import com.jme3.asset.AssetManager;
import com.jme3.gde.materialdefinition.fileStructure.DefinesBlock;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.TechniqueBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.DefineBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.material.MaterialDef;
import com.jme3.material.ShadingModel;
import com.jme3.material.TechniqueDef;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.util.blockparser.BlockLanguageParser;
import com.jme3.util.blockparser.Statement;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.openide.filesystems.FileObject;

/** Builds an editable deferred surface technique for a terminal PBRLighting node. */
public final class PbrDeferredTechnique {

    static final String DEFINITION = "PbrSurfaceOutput";
    private static final String TECHNIQUE = "GBuffer";
    private static final Set<String> SURFACE_INPUTS = Set.of(
            "baseColor", "metallic", "roughness", "ao", "worldNormal", "ambientLightColor");

    private PbrDeferredTechnique() {
    }

    /**
     * Creates the GBuffer technique alongside the original forward graph.
     * Its surface output contributes no final fragment color; the engine's
     * deferred light pass consumes that design's surface output.
     *
     * <p>第一步：打开以 PBRLighting 输出颜色的 Default 技术，创建 PBR GBuffer。</p>
     * <p>第二步：在 GBuffer 技术中连接表面属性并保存 J3MD。</p>
     * <p>第三步：在 SceneComposer 的延迟管线中预览，或在游戏中选择相同的延迟管线。
     * 两个技术是各自可编辑的。切换回 Forward 时使用 Default 技术。</p>
     */
    public static TechniqueBlock create(AssetManager assets, FileObject assetFolder,
            MatDefBlock material, TechniqueBlock forward) throws IOException {
        int shadingId = ShadingModel.PBRLighting.getId();
        material.validateDeferredTechnique(TECHNIQUE, shadingId);
        if (forward == null || !TechniqueDef.DEFAULT_TECHNIQUE_NAME.equals(forward.getName())
                || !material.getTechniques().contains(forward)
                || forward.getVertexShader() != null || forward.getFragmentShader() != null) {
            throw new IOException("Select the Default PBR shader-node technique first");
        }

        TechniqueBlock deferred = new TechniqueBlock(parse(forward.toString()).getFirst());
        ShaderNodeBlock terminal = findTerminal(deferred);
        verifyGraph(deferred, terminal);
        deferred.setName(TECHNIQUE);
        deferred.setLightMode("DeferredSurface");
        addGBufferDefine(deferred);
        String definition = BuiltinShaderNodeAssets.provisionPbrSurfaceOutput(assetFolder);
        terminal.setDefinition(DEFINITION, definition);
        String outputName = DEFINITION;
        Set<String> names = deferred.getShaderNodes().stream().map(ShaderNodeBlock::getName)
                .collect(java.util.stream.Collectors.toSet());
        for (int suffix = 2; names.contains(outputName) && !terminal.getName().equals(outputName); suffix++) {
            outputName = DEFINITION + suffix;
        }
        terminal.setName(outputName);

        List<InputMappingBlock> inputs = terminal.getInputs();
        if (inputs != null) {
            for (InputMappingBlock input : inputs) {
                if (!SURFACE_INPUTS.contains(input.getLeftVar())) {
                    terminal.removeInputMapping(input);
                } else {
                    input.setLeftNameSpace(outputName);
                }
            }
        }
        for (OutputMappingBlock output : terminal.getOutputs()) {
            terminal.removeOutputMapping(output);
        }

        ShaderNodeBlock writer = GBufferOutputNode.create(assets, assetFolder, deferred);
        deferred.addFragmentShaderNode(writer);
        for (int record = 0; record < 5; record++) {
            String port = "gbuffer" + record;
            writer.addInputMapping(new InputMappingBlock(port, port, null, null,
                    writer.getName(), terminal.getName(), null));
        }

        // Validate before touching the live graph / undo document. The companion
        // assets are content-addressed and shared by future material edits.
        MatDefBlock candidate = new MatDefBlock(parse(material.toString()).getFirst());
        candidate.addDeferredTechnique(deferred, shadingId);
        MaterialDef current;
        try {
            current = new J3MLoader().loadMaterialDef(parse(candidate.toString()), assets,
                    new AssetKey<>("SdkPbrDeferredValidation.j3md"));
        } catch (RuntimeException failure) {
            throw new IOException("Could not load the generated deferred graph: " + failure.getMessage(), failure);
        }
        if (current.getShadingId() != shadingId || current.getTechniqueDefs(TECHNIQUE) == null) {
            throw new IOException("The saved material has no valid deferred PBR technique");
        }
        material.addDeferredTechnique(deferred, shadingId);
        return deferred;
    }

    public static boolean isGBuffer(TechniqueBlock technique) {
        return technique != null && TECHNIQUE.equals(technique.getName())
                && "DeferredSurface".equals(technique.getLightMode());
    }

    private static List<Statement> parse(String structure) throws IOException {
        return BlockLanguageParser.parse(new ByteArrayInputStream(structure.getBytes(StandardCharsets.UTF_8)));
    }

    private static ShaderNodeBlock findTerminal(TechniqueBlock technique) throws IOException {
        ShaderNodeBlock terminal = null;
        for (ShaderNodeBlock node : technique.getFragmentShaderNodes()) {
            if (node.getDefinition() != null && "PBRLighting".equals(node.getDefinition().getName())
                    && BuiltinShaderNodeAssets.isBuiltinPbrDefinition(node.getDefinition().getPath())) {
                if (terminal != null) {
                    throw new IOException("Creating a deferred technique requires one terminal PBRLighting node");
                }
                terminal = node;
            }
        }
        if (terminal == null || terminal.getCondition() != null || terminal.getOutputs() == null
                || terminal.getOutputs().size() != 1) {
            throw new IOException("Connect the terminal PBRLighting directly to FSOutput first");
        }
        OutputMappingBlock output = terminal.getOutputs().getFirst();
        if (!"Global".equals(output.getLeftNameSpace()) || !"outColor".equals(output.getRightVar())
                || output.getLeftVarSwizzle() != null || output.getRightVarSwizzle() != null
                || output.getCondition() != null) {
            throw new IOException("Connect PBRLighting outColor directly to FSOutput without conditions or swizzles");
        }
        return terminal;
    }

    private static void verifyGraph(TechniqueBlock technique, ShaderNodeBlock terminal) throws IOException {
        for (ShaderNodeBlock node : technique.getFragmentShaderNodes()) {
            List<OutputMappingBlock> outputs = node.getOutputs();
            if (node != terminal && outputs != null && !outputs.isEmpty()) {
                throw new IOException("The fragment graph writes other outputs besides the terminal PBRLighting");
            }
            if (node.getInputs() != null) {
                for (InputMappingBlock input : node.getInputs()) {
                    if (terminal.getName().equals(input.getRightNameSpace())
                            || "Global".equals(input.getRightNameSpace())) {
                        throw new IOException("Fragment color reuse must be expressed as surface inputs before PBRLighting");
                    }
                }
            }
        }
        for (Statement statement : technique.getContents()) {
            String directive = statement.getLine().trim();
            if ("RenderState".equals(directive) || "ForcedRenderState".equals(directive)) {
                for (Statement renderState : statement.getContents()) {
                    String state = renderState.getLine().trim().replaceAll("\\s+", " ");
                    if (!state.startsWith("FaceCull ") && !Set.of("Blend Off", "DepthTest On", "DepthWrite On",
                            "ColorWrite On", "Wireframe Off", "DepthFunc LessOrEqual").contains(state)) {
                        throw new IOException("Deferred PBR needs an opaque, depth-writing render state: " + state);
                    }
                }
            }
        }
    }

    private static void addGBufferDefine(TechniqueBlock technique) throws IOException {
        DefinesBlock defines = technique.getDefines();
        if (defines != null) {
            for (DefineBlock define : defines.getDefineBlocks()) {
                if ("DEFERRED_GBUFFER".equals(define.getName())) {
                    if (define.getDefine() != null) {
                        throw new IOException("DEFERRED_GBUFFER is reserved by the deferred technique");
                    }
                    return;
                }
            }
        }
        technique.addDefine(new DefineBlock("DEFERRED_GBUFFER", null));
    }
}
