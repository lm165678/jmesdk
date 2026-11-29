package com.jme3.gde.materialdefinition.editor;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.gde.materialdefinition.utils.ShaderNodeConstants;
import com.jme3.material.Material;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Quad;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.openide.filesystems.LocalFileSystem;

/**
 * Fresh-runtime load, GLSL link and all 8x8 RGBA32F pixel checks for ten constants.
 * Requires OpenGL 4.3, SDK filesystem jars and bundled LWJGL natives.
 * 第一步：指定独立可写诊断目录。第二步：运行本类，检查十个阶段/类型组合全部通过。
 * This isolated program does not launch or build the SDK.
 */
public final class ShaderConstantNativeCheck extends SimpleApplication {
    private final Path root;
    private final CompletableFuture<Void> done = new CompletableFuture<>();

    private ShaderConstantNativeCheck(Path root) {
        this.root = root;
    }

    public static void main(String[] args) throws Exception {
        var app = new ShaderConstantNativeCheck(Path.of(args[0]));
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
            app.stop();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            app.stop();
            System.exit(1);
        }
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
        var fs = new LocalFileSystem();
        fs.setRootDirectory(root.toFile());
        assetManager.registerLocator(root.toString(), FileLocator.class);
        FrameBuffer output = new FrameBuffer(8, 8, 1);
        output.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(new Texture2D(8, 8, Image.Format.RGBA32F)));
        output.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth));
        output.setSrgb(false);
        ByteBuffer pixels = BufferUtils.createByteBuffer(8 * 8 * 16);
        Geometry geometry = new Geometry("literal", new Quad(1, 1));
        for (Shader.ShaderType stage : List.of(Shader.ShaderType.Vertex, Shader.ShaderType.Fragment)) {
            for (ShaderNodeConstants.Type type : ShaderNodeConstants.Type.values()) {
                String name = stage + "-" + type;
                String logical = ShaderNodeConstants.path(type, stage);
                var selected = BuiltinShaderNodeAssets.loadForSelection(assetManager, logical);
                require(selected.size() == 1 && ShaderNodeConstants.type(selected.getFirst(), logical) == type, "Picker definition missing");
                String prepared = BuiltinShaderNodeAssets.prepare(assetManager, fs.getRoot(), logical);
                var definition = BuiltinShaderNodeAssets.loadForSelection(assetManager, prepared).getFirst();
                var literal = new ShaderNodeBlock(definition, prepared);
                literal.setName("Literal");
                String[] values = type == ShaderNodeConstants.Type.Int ? new String[]{"1"}
                        : List.of("0.2", "0.4", "0.6", "0.8").subList(0, type.components).toArray(String[]::new);
                ShaderNodeConstants.setValue(literal, type, type.expression(values));
                String convert = switch (type) {
                    case Float -> "vec4(value,value,value,1.0)";
                    case Int -> "vec4(vec3(float(value)),1.0)";
                    case Vec2 -> "vec4(value,0.0,1.0)";
                    case Vec3 -> "vec4(value,1.0)";
                    case Vec4 -> "value";
                };
                Files.writeString(root.resolve("clip.vert"), "void main() {\n    position = vec4(point.xy * 2.0 - 1.0, 0.0, 1.0);\n}\n");
                Files.writeString(root.resolve(name + "." + stage.getExtension()), "void main() {\n    result = " + convert + ";\n}\n");
                Files.writeString(root.resolve("pass.frag"), "void main() {\n    result = value;\n}\n");
                String fixture = name + ".j3sn";
                Files.writeString(root.resolve(fixture), "ShaderNodeDefinitions {\n"
                        + fixture("Clip", Shader.ShaderType.Vertex, "clip.vert", "vec3 point", "vec4 position")
                        + fixture("Encode", stage, name + "." + stage.getExtension(), type.glsl + " value", "vec4 result")
                        + fixture("Pass", Shader.ShaderType.Fragment, "pass.frag", "vec4 value", "vec4 result") + "}\n");
                var parsed = new MatDefBlock(BlockLanguageParser.parse(new ByteArrayInputStream(
                        "MaterialDef Literals {\nMaterialParameters {\n}\nTechnique {\n}\n}\n".getBytes(StandardCharsets.UTF_8))).getFirst());
                var technique = parsed.getTechniques().getFirst();
                var clip = node("Clip", fixture);
                clip.addInputMapping(new InputMappingBlock("point", "inPosition", null, null, "Clip", "Attr", null));
                clip.addOutputMapping(new OutputMappingBlock("position", "position", null, null, "Global", "Clip", null));
                technique.addVertexShaderNode(clip);
                var encode = node("Encode", fixture);
                encode.addInputMapping(new InputMappingBlock("value", "result", null, null, "Encode", "Literal", null));
                if (stage == Shader.ShaderType.Vertex) {
                    technique.addVertexShaderNode(literal);
                    technique.addVertexShaderNode(encode);
                } else {
                    technique.addFragmentShaderNode(literal);
                    technique.addFragmentShaderNode(encode);
                }
                var pass = node("Pass", fixture);
                pass.addInputMapping(new InputMappingBlock("value", "result", null, null, "Pass", "Encode", null));
                pass.addOutputMapping(new OutputMappingBlock("color", "result", null, null, "Global", "Pass", null));
                technique.addFragmentShaderNode(pass);
                String text = parsed.toString();
                var reparsed = new MatDefBlock(BlockLanguageParser.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))).getFirst());
                require(text.equals(reparsed.toString()), "J3MD structural roundtrip differs");
                require(parsed.getMatParams().isEmpty(), "A literal introduced a material parameter");
                Files.writeString(root.resolve(name + ".j3md"), text);
                DesktopAssetManager runtime = new DesktopAssetManager(true);
                runtime.registerLocator(root.toString(), FileLocator.class);
                geometry.setMaterial(new Material(runtime, name + ".j3md"));
                renderer.setFrameBuffer(output);
                renderer.clearBuffers(true, true, true);
                renderManager.setCamera(cam, false);
                renderer.setViewPort(0, 0, 8, 8);
                renderManager.renderGeometry(geometry);
                pixels.clear();
                renderer.readFrameBufferWithFormat(output, pixels, Image.Format.RGBA32F);
                float[] expected = switch (type) {
                    case Float -> new float[]{.2f, .2f, .2f, 1};
                    case Int -> new float[]{1, 1, 1, 1};
                    case Vec2 -> new float[]{.2f, .4f, 0, 1};
                    case Vec3 -> new float[]{.2f, .4f, .6f, 1};
                    case Vec4 -> new float[]{.2f, .4f, .6f, .8f};
                };
                for (int pixel = 0; pixel < 64; pixel++) {
                    for (int channel = 0; channel < 4; channel++) {
                        float actual = pixels.getFloat((pixel * 4 + channel) * 4);
                        require(Float.isFinite(actual) && Math.abs(actual - expected[channel]) < .00001f,
                                name + " pixel=" + pixel + " channel=" + channel + " actual=" + actual);
                    }
                }
                System.out.println("SHADER_CONSTANT_NATIVE_PIXEL_PASS " + name);
            }
        }
        renderer.setFrameBuffer(null);
        renderer.deleteFrameBuffer(output);
        System.out.println("SHADER_CONSTANT_NATIVE_PASS cases=10");
    }

    private static ShaderNodeBlock node(String name, String path) {
        ShaderNodeDefinition definition = new ShaderNodeDefinition();
        definition.setName(name);
        return new ShaderNodeBlock(definition, path);
    }

    private static String fixture(String name, Shader.ShaderType stage, String path, String input, String output) {
        return "ShaderNodeDefinition " + name + " {\nType: " + stage + "\nShader GLSL150: " + path
                + "\nInput {\n" + input + "\n}\nOutput {\n" + output + "\n}\n}\n";
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
