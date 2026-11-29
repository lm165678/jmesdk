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
package com.jme3.gde.materialdefinition.tests;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.ShaderNodeDefinitionKey;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.TechniqueBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.gde.materialdefinition.utils.GBufferOutputNode;
import com.jme3.gde.materialdefinition.utils.PbrDeferredTechnique;
import com.jme3.light.DirectionalLight;
import com.jme3.material.Material;
import com.jme3.material.ShadingModel;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.deferred.DeferredPipeline;
import com.jme3.renderer.deferred.LightCullingMode;
import com.jme3.renderer.queue.RenderQueue.Bucket;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Quad;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.texture.Texture2D;
import com.jme3.util.BufferUtils;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;

/**
 * Renders a saved shader-node material through the native deferred pipeline
 * and compares direct lighting to Common/MatDefs/Light/PBRLighting.j3md.
 *
 * <p>Run on a renderer with OpenGL 4.3 and floating-point MRTs. Include the
 * material editor's compiled classes and src resources, engine runtime jars,
 * LWJGL natives and NetBeans filesystem/util jars on the test classpath.</p>
 * <p>第一步：将第一个参数设为可写的诊断目录，第二个参数设为 SDK 模板 MatDef.j3md 的路径。</p>
 * <p>第二步：运行本类。返回码 0 表示光照对比、Forward 回退和片元位置/深度表达式通过。</p>
 */
public final class PbrDeferredNodeSmoke extends SimpleApplication {
    private static final int SIZE = 31;
    private static final ColorRGBA INPUT_COLOR = new ColorRGBA(0.82f, 0.66f, 0.32f, 1f);
    private static final ColorRGBA OUTPUT_COLOR = new ColorRGBA(0.82f * 0.5f, 0.66f * 0.75f, 0.32f, 1f);
    private static final float[] METALLIC = {0.0f, 0.4f, 0.92f};
    private static final float[] ROUGHNESS = {0.01f, 0.5f, 0.9f};
    private final Path directory;
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private final ByteBuffer pixelData = BufferUtils.createByteBuffer(SIZE * SIZE * 16);
    private final float[][] results = new float[METALLIC.length][];
    private FrameBuffer output;
    private Geometry quad;
    private DeferredPipeline pipeline;
    private int frame;

    private PbrDeferredNodeSmoke(Path directory) {
        this.directory = directory;
    }

    public static void main(String[] args) throws Exception {
        Path work = Files.createTempDirectory(Path.of(args[0]), "deferred-");
        buildMaterial(work, Path.of(args[1]));
        PbrDeferredNodeSmoke test = new PbrDeferredNodeSmoke(work);
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setResolution(SIZE, SIZE);
        settings.setAudioRenderer(null);
        settings.setSamples(0);
        test.setSettings(settings);
        test.setShowSettings(false);
        try {
            test.start(JmeContext.Type.OffscreenSurface);
            test.done.get(45, TimeUnit.SECONDS);
        } finally {
            test.stop(true);
        }
        System.out.println("SDK_PBR_DEFERRED_NODE_NATIVE_PASS");
    }

    private static void buildMaterial(Path work, Path template) throws Exception {
        LocalFileSystem fileSystem = new LocalFileSystem();
        fileSystem.setRootDirectory(work.toFile());
        FileObject root = fileSystem.getRoot();
        DesktopAssetManager manager = new DesktopAssetManager(true);
        manager.registerLocator(work.toString(), FileLocator.class);
        String definition = BuiltinShaderNodeAssets.prepare(manager, root, BuiltinShaderNodeAssets.PBR_DEFINITION);
        String source = Files.readString(template).replace(BuiltinShaderNodeAssets.PBR_DEFINITION, definition);
        MatDefBlock material = parse(source);
        TechniqueBlock forward = material.getTechniques().getFirst();
        if (!"Attr".equals(forward.getShaderNodes().getFirst().getInputs().getFirst().getRightNameSpace())) {
            throw new AssertionError("Template should bind mesh position directly");
        }
        Files.writeString(work.resolve("Tint.frag"), """
                void main() {
                    float matchesDepth = abs(pixelPosition.z - pixelDepth) < 0.00001 &&
                            pixelPosition.x > 0.0 && pixelDepth > 0.0 && pixelDepth < 1.0 ? 1.0 : 0.0;
                    outColor = color * vec4(0.5,0.75,1.0,1.0) * matchesDepth;
                }
                """);
        Files.writeString(work.resolve("Tint.j3sn"), """
                ShaderNodeDefinitions {
                    ShaderNodeDefinition Tint {
                        Type: Fragment
                        Shader GLSL150: Tint.frag
                        Input {
                            vec4 color
                            vec4 pixelPosition
                            float pixelDepth
                        }
                        Output {
                            vec4 outColor
                        }
                    }
                }
                """);
        ShaderNodeDefinition tintDef = manager.loadAsset(new ShaderNodeDefinitionKey("Tint.j3sn")).getFirst();
        ShaderNodeBlock tint = new ShaderNodeBlock(tintDef, "Tint.j3sn");
        tint.addInputMapping(new InputMappingBlock("color", "BaseColor", null, null, "Tint", "MatParam", null));
        tint.addInputMapping(InputMappingBlock.expression("Tint", "pixelPosition", "gl_FragCoord"));
        tint.addInputMapping(InputMappingBlock.expression("Tint", "pixelDepth", "gl_FragCoord.z"));
        forward.addFragmentShaderNode(tint);
        ShaderNodeBlock terminal = forward.getFragmentShaderNodes().stream()
                .filter(node -> "PBRLighting".equals(node.getName())).findFirst().orElseThrow();
        terminal.removeInputMapping(terminal.getInputs().stream().filter(map -> "baseColor".equals(map.getLeftVar()))
                .findFirst().orElseThrow());
        terminal.addInputMapping(new InputMappingBlock("baseColor", "outColor", null, null, terminal.getName(), "Tint", null));
        String originalForward = forward.toString();
        Files.writeString(work.resolve("ForwardOnly.j3md"), material.toString());

        TechniqueBlock deferred = PbrDeferredTechnique.create(manager, root, material, forward);
        if (!PbrDeferredTechnique.isGBuffer(deferred) || !originalForward.equals(forward.toString())
                || !deferred.toString().contains("baseColor = Tint.outColor")) {
            throw new AssertionError("Deferred graph must retain the linked surface node and preserve Forward");
        }
        ShaderNodeBlock writer = deferred.getFragmentShaderNodes().stream().filter(GBufferOutputNode::isWriter)
                .findFirst().orElseThrow();
        if (!"GBufferOutput".equals(writer.getDefinition().getName()) || writer.getInputs().size() != 5) {
            throw new AssertionError("Expected a single terminal with five explicit GBuffer inputs");
        }
        for (int record = 0; record < 5; record++) {
            String port = "gbuffer" + record;
            InputMappingBlock mapping = writer.getInputs().get(record);
            if (!port.equals(mapping.getLeftVar()) || !port.equals(mapping.getRightVar())
                    || !mapping.getRightNameSpace().equals("PbrSurfaceOutput")) {
                throw new AssertionError("GBuffer writer lost the packer mapping for " + port);
            }
        }
        String created = material.toString();
        Files.writeString(work.resolve("GraphDeferred.j3md"), created);
        try {
            GBufferOutputNode.add(manager, root, material, deferred);
            throw new AssertionError("A second writer was added");
        } catch (IOException expected) {
            if (!created.equals(material.toString())) {
                throw new AssertionError("Duplicate writer operation altered the material");
            }
        }
        try {
            PbrDeferredTechnique.create(manager, root, material, forward);
            throw new AssertionError("New deferred technique replaced existing one");
        } catch (IOException expected) {
            if (!created.equals(material.toString())) {
                throw new AssertionError("Failed duplicate operation altered the material");
            }
        }
        testRawWriter(work, manager, root, created);
        System.out.println("SDK_PBR_DEFERRED_MODEL_ROUNDTRIP_PASS");
    }

    private static void testRawWriter(Path work, DesktopAssetManager manager, FileObject root, String original)
            throws IOException {
        MatDefBlock raw = parse(original);
        TechniqueBlock deferred = raw.getTechniques().stream().filter(PbrDeferredTechnique::isGBuffer)
                .findFirst().orElseThrow();
        ShaderNodeBlock oldWriter = deferred.getFragmentShaderNodes().stream().filter(GBufferOutputNode::isWriter)
                .findFirst().orElseThrow();
        String packer = oldWriter.getInputs().getFirst().getRightNameSpace();
        deferred.removeShaderNode(oldWriter);
        raw.removeMatParam(raw.getMatParam("DeferredShadingId"));

        MatDefBlock wrongType = parse(raw.toString());
        wrongType.addMatParam(new MatParamBlock("Float", "DeferredShadingId", null, "1.0"));
        checkWriterRejected(manager, root, wrongType, "Int material parameter");
        MatDefBlock missingModel = parse(raw.toString().replace("ShadingId " + ShadingModel.PBRLighting.getId(), ""));
        checkWriterRejected(manager, root, missingModel, "ShadingId or a DeferredLightingShader");

        ShaderNodeBlock writer = GBufferOutputNode.add(manager, root, raw, deferred);
        MatParamBlock shadingId = raw.getMatParam("DeferredShadingId");
        if (!"Int".equals(shadingId.getType())
                || !Integer.toString(ShadingModel.PBRLighting.getId()).equals(shadingId.getDefaultValue())) {
            throw new AssertionError("The raw writer did not declare its required renderer parameter");
        }
        for (int record = 0; record < 5; record++) {
            String name = "gbuffer" + record;
            writer.addInputMapping(new InputMappingBlock(name, name, null, null,
                    writer.getName(), packer, null));
        }
        Files.writeString(work.resolve("RawDeferred.j3md"), raw.toString());
        System.out.println("SDK_GBUFFER_RAW_WRITER_MODEL_PASS");
    }

    private static void checkWriterRejected(DesktopAssetManager manager, FileObject root, MatDefBlock material,
            String expectedMessage) throws IOException {
        TechniqueBlock deferred = material.getTechniques().stream().filter(PbrDeferredTechnique::isGBuffer)
                .findFirst().orElseThrow();
        String before = material.toString();
        try {
            GBufferOutputNode.add(manager, root, material, deferred);
            throw new AssertionError("Raw writer accepted invalid deferred metadata");
        } catch (IOException failure) {
            if (!failure.getMessage().contains(expectedMessage) || !before.equals(material.toString())) {
                throw new AssertionError("Raw writer rejection changed the material or used the wrong error", failure);
            }
        }
    }

    private static MatDefBlock parse(String source) throws IOException {
        return new MatDefBlock(BlockLanguageParser.parse(new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8))).getFirst());
    }

    @Override
    public void simpleInitApp() {
        getSceneServices().setEnabled(false);
        setDisplayFps(false);
        setDisplayStatView(false);
        assetManager.registerLocator(directory.toString(), FileLocator.class);
        pipeline = new DeferredPipeline(assetManager, renderManager.getDeferredShadingModels());
        pipeline.setLightCullingMode(LightCullingMode.GPU);
        renderManager.setPipeline(viewPort, pipeline);
        output = new FrameBuffer(SIZE, SIZE, 1);
        output.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(new Texture2D(SIZE, SIZE, Image.Format.RGBA32F)));
        output.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth));
        output.setSrgb(false);
        viewPort.setOutputFrameBuffer(output);
        viewPort.setClearFlags(true, true, true);
        viewPort.setBackgroundColor(ColorRGBA.BlackNoAlpha);
        quad = new Geometry("Deferred PBR node quad", new Quad(1f, 1f));
        quad.setQueueBucket(Bucket.Opaque);
        setMaterial("ForwardOnly.j3md", INPUT_COLOR, 0);
        rootNode.attachChild(quad);
        rootNode.addLight(new DirectionalLight(new Vector3f(-0.25f, 0.15f, -1.0f).normalizeLocal(), ColorRGBA.White));
        cam.setLocation(new Vector3f(0.5f, 0.5f, 2.5f));
        cam.lookAt(new Vector3f(0.5f, 0.5f, 0f), Vector3f.UNIT_Y);
    }

    private void setMaterial(String path, ColorRGBA color, int index) {
        Material material = new Material(assetManager, path);
        material.setColor("BaseColor", color);
        material.setFloat("Metallic", METALLIC[index]);
        material.setFloat("Roughness", ROUGHNESS[index]);
        quad.setMaterial(material);
    }

    @Override
    public void simpleRender(RenderManager manager) {
        if (done.isDone()) {
            return;
        }
        try {
            if (frame == 0) {
                assertCounts(0, 1);
                setMaterial("GraphDeferred.j3md", INPUT_COLOR, 0);
            } else if (frame <= METALLIC.length * 2) {
                int variant = (frame - 1) / 2;
                assertCounts(1, 0);
                float[] pixel = readPixel();
                if ((frame % 2) == 1) {
                    results[variant] = pixel;
                    setMaterial("Common/MatDefs/Light/PBRLighting.j3md", OUTPUT_COLOR, variant);
                } else {
                    assertSameLighting(variant, results[variant], pixel);
                    if (variant + 1 < METALLIC.length) {
                        setMaterial("GraphDeferred.j3md", INPUT_COLOR, variant + 1);
                    } else {
                        System.out.println("SDK_PBR_DEFERRED_FRAGMENT_POSITION_DEPTH_PASS");
                        setMaterial("RawDeferred.j3md", INPUT_COLOR, variant);
                    }
                }
            } else {
                int variant = METALLIC.length - 1;
                assertCounts(1, 0);
                assertSameLighting(variant, results[variant], readPixel());
                System.out.println("SDK_GBUFFER_RAW_WRITER_NATIVE_PASS");
                manager.setPipeline(viewPort, null);
                quad.removeFromParent();
                viewPort.setOutputFrameBuffer(null);
                renderer.deleteFrameBuffer(output);
                done.complete(null);
            }
            frame++;
        } catch (Throwable failure) {
            done.completeExceptionally(failure);
        }
    }

    @Override
    public void handleError(String message, Throwable error) {
        System.err.println(message);
        if (error != null) {
            error.printStackTrace(System.err);
        }
        done.completeExceptionally(new AssertionError(message, error));
    }

    private void assertCounts(int deferred, int forward) {
        if (deferred != pipeline.getDeferredGeometryCount() || forward != pipeline.getForwardGeometryCount()) {
            throw new AssertionError("Frame " + frame + " expected deferred=" + deferred + ", forward=" + forward
                    + " but got deferred=" + pipeline.getDeferredGeometryCount() + ", forward="
                    + pipeline.getForwardGeometryCount() + " due to " + pipeline.getFallbackReason());
        }
    }

    private float[] readPixel() {
        pixelData.clear();
        renderer.readFrameBufferWithFormat(output, pixelData, Image.Format.RGBA32F);
        int index = (SIZE / 2 + SIZE / 2 * SIZE) * 16;
        float[] result = new float[4];
        for (int i = 0; i < result.length; i++) {
            result[i] = pixelData.getFloat(index + i * 4);
            if (!Float.isFinite(result[i])) {
                throw new AssertionError("Non-finite material pixel");
            }
        }
        return result;
    }

    private static void assertSameLighting(int variant, float[] graph, float[] builtin) {
        for (int i = 0; i < graph.length; i++) {
            if (Math.abs(graph[i] - builtin[i]) > 0.001f) {
                throw new AssertionError("PBR lighting mismatch for variant " + variant + " channel " + i
                        + ": graph=" + graph[i] + ", builtin=" + builtin[i]);
            }
        }
        if (graph[0] <= 0.005f || graph[3] <= 0.99f) {
            throw new AssertionError("No lit PBR surface in variant " + variant);
        }
        System.out.println("SDK_PBR_LIGHTING_MATCH metallic=" + METALLIC[variant] + " roughness=" + ROUGHNESS[variant]
                + " pixel=" + java.util.Arrays.toString(graph));
    }
}
