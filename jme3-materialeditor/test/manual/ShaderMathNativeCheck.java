package com.jme3.gde.materialdefinition.editor;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.gde.materialdefinition.utils.ShaderNodeMathAssets;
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
import com.jme3.texture.image.ColorSpace;
import com.jme3.util.BufferUtils;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.openide.filesystems.LocalFileSystem;

/**
 * Standalone OpenGL check for every SDK math node in both stages, plus numeric
 * Sin/Cos/Clamp and all TextureSize2D outputs with two nonsquare textures.
 * 第一步：传入独立可写目录，用 -ea 运行本类（需要 OpenGL3 和 LWJGL natives）。
 * 第二步：检查 MATH_LIBRARY_NATIVE_PASS，生成资源经全新运行时 AssetManager 加载。
 * This compiles no SDK distribution and does not open the SDK.
 */
public final class ShaderMathNativeCheck extends SimpleApplication {
    private final Path root;
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private LocalFileSystem fs;
    private DesktopAssetManager runtime;
    private Geometry quad;
    private FrameBuffer target;
    private final ByteBuffer pixels = BufferUtils.createByteBuffer(8 * 8 * 16);
    private int sequence;

    private ShaderMathNativeCheck(Path root) {
        this.root = root;
    }

    public static void main(String[] args) throws Exception {
        ShaderMathNativeCheck app = new ShaderMathNativeCheck(Path.of(args[0]));
        Files.createDirectories(app.root);
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        settings.setResolution(8, 8);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
        try {
            app.done.get(90, TimeUnit.SECONDS);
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
        fs = new LocalFileSystem();
        fs.setRootDirectory(root.toFile());
        runtime = new DesktopAssetManager(true);
        runtime.registerLocator(root.toString(), FileLocator.class);
        assetManager.registerLocator(root.toString(), FileLocator.class);
        target = new FrameBuffer(8, 8, 1);
        target.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(new Texture2D(8, 8, Image.Format.RGBA32F)));
        target.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth));
        target.setSrgb(false);
        quad = new Geometry("math", new Quad(1, 1));
        Files.writeString(root.resolve("clip.vert"), "void main() {\n    position = vec4(point.xy * 2.0 - 1.0, 0.0, 1.0);\n}\n");
        int passed = 0;
        for (String path : ShaderNodeMathAssets.definitions()) {
            Material material = material(path, null, Map.of());
            if (path.endsWith("TextureSize2D.j3sn")) {
                material.setTexture("Source", texture(1, 1));
            }
            float[] color = render(material);
            for (float value : color) {
                require(Float.isFinite(value), "Nonfinite default output: " + path);
            }
            passed++;
        }
        System.out.println("MATH_LIBRARY_LINK_PASS cases=" + passed);
        String base = "Common/MatDefs/ShaderNodes/MathLibrary/";
        for (String stage : List.of("Vertex", "Fragment")) {
            checkValue(material(base + stage + "SinFloat.j3sn", null, Map.of("value", "1.57079632679")), 1, 1, 1, 1);
            checkValue(material(base + stage + "CosFloat.j3sn", null, Map.of("value", "3.14159265359")), -1, -1, -1, 1);
            checkValue(material(base + stage + "ClampVec3.j3sn", null,
                    Map.of("value", "vec3(-2.0,0.4,3.0)")), 0, .4f, 1, 1);
            checkValue(material(base + stage + "FracFloat.j3sn", null, Map.of("value", "-1.25")), .75f, .75f, .75f, 1);
            Material round = material(base + stage + "RoundFloat.j3sn", null, Map.of("value", "MatParam.TestValue"));
            for (float value : new float[]{8388609f, -8388609f, .5f, -.5f, 1.5f, -1.5f, 2.3f, -2.3f}) {
                round.setFloat("TestValue", value);
                float expected = (float) Math.floor((double) value + .5);
                checkValue(round, expected, expected, expected, 1);
            }
            Material textureSwap = material(base + stage + "TextureSize2D.j3sn", "size", Map.of());
            textureSwap.setTexture("Source", texture(37, 19));
            checkValue(textureSwap, 37, 19, 0, 1);
            textureSwap.setTexture("Source", texture(9, 13));
            checkValue(textureSwap, 9, 13, 0, 1);
            for (int[] dimensions : List.of(new int[]{37, 19}, new int[]{9, 13})) {
                int width = dimensions[0];
                int height = dimensions[1];
                Texture2D texture = texture(width, height);
                for (String port : List.of("size", "width", "height", "texelSize")) {
                    Material material = material(base + stage + "TextureSize2D.j3sn", port, Map.of());
                    material.setTexture("Source", texture);
                    switch (port) {
                        case "size" -> checkValue(material, width, height, 0, 1);
                        case "width" -> checkValue(material, width, width, width, 1);
                        case "height" -> checkValue(material, height, height, height, 1);
                        default -> checkValue(material, 1f / width, 1f / height, 0, 1);
                    }
                }
                System.out.println("TEXTURE_SIZE_PIXEL_PASS " + stage + " " + width + "x" + height);
            }
        }
        renderer.setFrameBuffer(null);
        renderer.deleteFrameBuffer(target);
        System.out.println("MATH_LIBRARY_NATIVE_PASS");
    }

    private Texture2D texture(int width, int height) {
        return new Texture2D(new Image(Image.Format.RGBA8, width, height,
                BufferUtils.createByteBuffer(width * height * 4), ColorSpace.Linear));
    }

    private Material material(String path, String observed, Map<String, String> values) throws Exception {
        ShaderNodeDefinition definition = BuiltinShaderNodeAssets.loadForSelection(assetManager, path).getFirst();
        String alias = BuiltinShaderNodeAssets.prepare(assetManager, fs.getRoot(), path);
        ShaderNodeBlock candidate = new ShaderNodeBlock(definition, alias);
        candidate.setName("Candidate");
        candidate.addBuiltinInputDefaults(definition);
        for (InputMappingBlock input : candidate.getInputs() == null ? List.<InputMappingBlock>of() : List.copyOf(candidate.getInputs())) {
            if (values.containsKey(input.getLeftVar())) {
                candidate.removeInputMapping(input);
            }
        }
        values.forEach((input, value) -> {
            if (value.startsWith("MatParam.")) {
                candidate.addInputMapping(new InputMappingBlock(input, value.substring("MatParam.".length()),
                        null, null, "Candidate", "MatParam", null));
            } else {
                candidate.addInputMapping(InputMappingBlock.expression("Candidate", input, value));
            }
        });
        if (path.endsWith("TextureSize2D.j3sn")) {
            candidate.addInputMapping(new InputMappingBlock("textureMap", "Source", null, null, "Candidate", "MatParam", null));
        }
        var observedPort = definition.getOutputs().stream().filter(port -> observed == null || observed.equals(port.getName()))
                .findFirst().orElseThrow();
        String type = observedPort.getType();
        String expression = switch (type) {
            case "vec2" -> "vec4(value,0.0,1.0)";
            case "vec3" -> "vec4(value,1.0)";
            case "vec4" -> "value";
            default -> "vec4(vec3(value),1.0)";
        };
        Shader.ShaderType stage = definition.getType();
        String fixture = "Fixture" + sequence++;
        Files.writeString(root.resolve(fixture + "." + stage.getExtension()), "void main() {\n    result = " + expression + ";\n}\n");
        Files.writeString(root.resolve("pass.frag"), "void main() {\n    result = value;\n}\n");
        Files.writeString(root.resolve(fixture + ".j3sn"), "ShaderNodeDefinitions {\n"
                + spec("Clip", Shader.ShaderType.Vertex, "clip.vert", "vec3 point", "vec4 position")
                + spec("Encode", stage, fixture + "." + stage.getExtension(), type + " value", "vec4 result")
                + spec("Pass", Shader.ShaderType.Fragment, "pass.frag", "vec4 value", "vec4 result") + "}\n");
        MatDefBlock material = new MatDefBlock(BlockLanguageParser.parse(new ByteArrayInputStream((
                "MaterialDef Math {\nMaterialParameters {\nTexture2D Source\nFloat TestValue\n}\nTechnique {\n}\n}\n")
                .getBytes(StandardCharsets.UTF_8))).getFirst());
        var technique = material.getTechniques().getFirst();
        ShaderNodeBlock clip = node("Clip", fixture + ".j3sn");
        clip.addInputMapping(new InputMappingBlock("point", "inPosition", null, null, "Clip", "Attr", null));
        clip.addOutputMapping(new OutputMappingBlock("position", "position", null, null, "Global", "Clip", null));
        technique.addVertexShaderNode(clip);
        ShaderNodeBlock encode = node("Encode", fixture + ".j3sn");
        encode.addInputMapping(new InputMappingBlock("value", observedPort.getName(), null, null, "Encode", "Candidate", null));
        if (stage == Shader.ShaderType.Vertex) {
            technique.addVertexShaderNode(candidate);
            technique.addVertexShaderNode(encode);
        } else {
            technique.addFragmentShaderNode(candidate);
            technique.addFragmentShaderNode(encode);
        }
        ShaderNodeBlock pass = node("Pass", fixture + ".j3sn");
        pass.addInputMapping(new InputMappingBlock("value", "result", null, null, "Pass", "Encode", null));
        pass.addOutputMapping(new OutputMappingBlock("color", "result", null, null, "Global", "Pass", null));
        technique.addFragmentShaderNode(pass);
        String filename = fixture + ".j3md";
        Files.writeString(root.resolve(filename), material.toString());
        return new Material(runtime, filename);
    }

    private static ShaderNodeBlock node(String name, String path) {
        ShaderNodeDefinition definition = new ShaderNodeDefinition();
        definition.setName(name);
        return new ShaderNodeBlock(definition, path);
    }

    private static String spec(String name, Shader.ShaderType stage, String path, String input, String output) {
        return "ShaderNodeDefinition " + name + " {\nType: " + stage + "\nShader GLSL150: " + path
                + "\nInput {\n" + input + "\n}\nOutput {\n" + output + "\n}\n}\n";
    }

    private float[] render(Material material) {
        quad.setMaterial(material);
        renderer.setFrameBuffer(target);
        renderer.clearBuffers(true, true, true);
        renderManager.setCamera(cam, false);
        renderer.setViewPort(0, 0, 8, 8);
        renderManager.renderGeometry(quad);
        pixels.clear();
        renderer.readFrameBufferWithFormat(target, pixels, Image.Format.RGBA32F);
        return new float[]{pixels.getFloat(0), pixels.getFloat(4), pixels.getFloat(8), pixels.getFloat(12)};
    }

    private void checkValue(Material material, float... expected) {
        render(material);
        for (int pixel = 0; pixel < 64; pixel++) {
            for (int channel = 0; channel < 4; channel++) {
                float actual = pixels.getFloat((pixel * 4 + channel) * 4);
                require(Float.isFinite(actual) && Math.abs(actual - expected[channel]) < .00002f,
                        "Wrong shader output pixel=" + pixel + " channel=" + channel + " actual=" + actual);
            }
        }
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
