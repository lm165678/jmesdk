package com.jme3.gde.glsl.highlighter.recognizer;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.material.Material;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.VertexBuffer;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.texture.Texture2D;
import com.jme3.util.BufferUtils;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Native default-loader and render check for GLSL wizard templates.
 * 第一步：传入独立可写目录，运行本类（要求 OpenGL4.0，8x8 离屏渲染）。
 * 第二步：检查三组引擎 VS/FS 的编译，以及 .geo 和三角面细分模板的实际像素。
 * Empty stage scaffolds are linked only; they intentionally have no completed shader logic.
 * No SDK build, installation or launch is performed.
 */
public final class ShaderTemplateNativeCheck extends SimpleApplication {
    private final Path root;
    private final CompletableFuture<Void> done = new CompletableFuture<>();

    private ShaderTemplateNativeCheck(Path root) {
        this.root = root;
    }

    public static void main(String[] args) throws Exception {
        ShaderTemplateNativeCheck app = new ShaderTemplateNativeCheck(Path.of(args[0]));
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

    private String resource(String path) throws Exception {
        try (InputStream input = ShaderTemplateNativeCheck.class.getClassLoader().getResourceAsStream(path)) {
            if (input == null) {
                throw new AssertionError("Missing source " + path);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void check() throws Exception {
        assetManager.registerLocator(root.toString(), FileLocator.class);
        Mesh mesh = new Mesh();
        mesh.setBuffer(VertexBuffer.Type.Position, 3, new float[]{-.8f, -.8f, 0, .8f, -.8f, 0, 0, .8f, 0});
        mesh.setBuffer(VertexBuffer.Type.Normal, 3, new float[]{0, 0, 1, 0, 0, 1, 0, 0, 1});
        mesh.setBuffer(VertexBuffer.Type.TexCoord, 2, new float[]{0, 0, 1, 0, .5f, 1});
        mesh.updateBound();
        Geometry geometry = new Geometry("template triangle", mesh);
        geometry.updateGeometricState();
        for (String family : List.of("Lighting", "PBRLighting", "Unshaded")) {
            String base = family.equals("Unshaded") ? "Common/MatDefs/Misc/" : "Common/MatDefs/Light/";
            Files.writeString(root.resolve(family + "VS.vert"), resource(base + family + ".vert"));
            Files.writeString(root.resolve(family + "FS.frag"), resource(base + family + ".frag"));
            String materialSource = resource(base + family + ".j3md")
                    .replace(base + family + ".vert", family + "VS.vert")
                    .replace(base + family + ".frag", family + "FS.frag");
            Files.writeString(root.resolve(family + ".j3md"), materialSource);
            Material material = new Material(assetManager, family + ".j3md");
            material.preload(renderManager, geometry);
            System.out.println("BUILTIN_GLSL_TEMPLATE_LINK_PASS " + family);
        }
        String prefix = "com/jme3/gde/glsl/highlighter/recognizer/";
        for (String file : List.of("PassthroughGeometry.geo", "EmptyGeometry.geo", "TriangleControl.tsctrl",
                "EmptyControl.tsctrl", "TriangleEvaluation.tseval", "EmptyEvaluation.tseval")) {
            Files.writeString(root.resolve(file), resource(prefix + file));
        }
        Files.writeString(root.resolve("Clip.vert"), "in vec3 inPosition;\nvoid main() {\n    gl_Position = vec4(inPosition, 1.0);\n}\n");
        Files.writeString(root.resolve("Color.frag"), "out vec4 color;\nvoid main() {\n    color = vec4(0.2, 0.6, 0.9, 1.0);\n}\n");
        FrameBuffer target = new FrameBuffer(8, 8, 1);
        target.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(new Texture2D(8, 8, Image.Format.RGBA32F)));
        target.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth));
        target.setSrgb(false);
        ByteBuffer pixels = BufferUtils.createByteBuffer(8 * 8 * 16);
        for (String kind : List.of("geometry", "tessellation", "empty-geometry", "empty-control", "empty-evaluation")) {
            boolean geometryStage = kind.endsWith("geometry");
            int language = geometryStage ? 150 : 400;
            String stages = geometryStage ? "GeometryShader GLSL150: "
                    + (kind.startsWith("empty") ? "EmptyGeometry.geo" : "PassthroughGeometry.geo") + "\n"
                    : "TessellationControlShader GLSL400: "
                    + (kind.equals("empty-control") ? "EmptyControl.tsctrl" : "TriangleControl.tsctrl") + "\n"
                    + "TessellationEvaluationShader GLSL400: "
                    + (kind.equals("empty-evaluation") ? "EmptyEvaluation.tseval" : "TriangleEvaluation.tseval") + "\n";
            Files.writeString(root.resolve(kind + ".j3md"), "MaterialDef Stages {\nMaterialParameters {\n}\nTechnique {\n"
                    + "VertexShader GLSL" + language + ": Clip.vert\nFragmentShader GLSL" + language + ": Color.frag\n" + stages + "}\n}\n");
            Material material = new Material(assetManager, kind + ".j3md");
            geometry.setMaterial(material);
            mesh.setMode(geometryStage ? Mesh.Mode.Triangles : Mesh.Mode.Patch);
            if (!geometryStage) {
                mesh.setPatchVertexCount(3);
            }
            material.preload(renderManager, geometry);
            if (!kind.startsWith("empty")) {
                renderer.setFrameBuffer(target);
                renderer.clearBuffers(true, true, true);
                renderManager.setCamera(cam, false);
                renderer.setViewPort(0, 0, 8, 8);
                renderManager.renderGeometry(geometry);
                pixels.clear();
                renderer.readFrameBufferWithFormat(target, pixels, Image.Format.RGBA32F);
                int center = (4 * 8 + 4) * 16;
                float[] expected = {.2f, .6f, .9f, 1};
                for (int channel = 0; channel < 4; channel++) {
                    if (Math.abs(pixels.getFloat(center + channel * 4) - expected[channel]) > .00001f) {
                        throw new AssertionError("Wrong rendered center pixel " + kind);
                    }
                }
            }
            System.out.println("SHADER_STAGE_TEMPLATE_PASS " + kind);
        }
        renderer.setFrameBuffer(null);
        renderer.deleteFrameBuffer(target);
        System.out.println("SHADER_TEMPLATE_NATIVE_PASS");
    }
}
