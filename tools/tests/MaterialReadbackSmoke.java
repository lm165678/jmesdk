package com.jme3.gde.materials;

import com.jme3.app.AppTask;
import com.jme3.app.LegacyApplication;
import com.jme3.app.SimpleApplication;
import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.ScenePreviewProcessor;
import com.jme3.gde.materialdefinition.editor.MatPanel;
import com.jme3.gde.materialdefinition.editor.ShaderOutputPanel;
import com.jme3.material.Material;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.texture.Image;
import com.jme3.texture.Texture2D;
import com.jme3.util.BufferUtils;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Box;
import com.jme3.scene.shape.Sphere;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

/**
 * Native framebuffer to Swing icon. Run in a separate JVM per backend with the
 * SDK test classpath and material editor resources. Add -Dviewer.vulkan=true
 * for Vulkan. Optional -Dassets=... -Dpreview.definition=MatDefs/...j3md
 * renders a project graph as well. Set -Dpreview.expected=-1 for a white
 * center pixel or omit it for inspection. Set -Dout=... to save the icons.
 */
public final class MaterialReadbackSmoke extends SimpleApplication {
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private JLabel label;
    private MaterialPreviewRenderer editor;

    private MaterialReadbackSmoke() {
        super(new com.jme3.app.state.AppState[0]);
    }

    public static void main(String[] args) throws Exception {
        try {
            runCheck();
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
        // NetBeans project and Swing services may retain non-daemon threads.
        System.exit(0);
    }

    private static void runCheck() throws Exception {
        com.jme3.system.JmeSystem.setLowPermissions(true);
        var app = new MaterialReadbackSmoke();
        var settings = new AppSettings(true);
        settings.setRenderer(Boolean.getBoolean("viewer.vulkan") ? AppSettings.VULKAN_13 : AppSettings.LWJGL_OPENGL43);
        settings.setResolution(320, 320);
        settings.setAudioRenderer(null);
        settings.setUseInput(false);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
        try {
            app.done.get(45, TimeUnit.SECONDS);
        } finally {
            app.stop(true);
        }
        System.out.println("MATERIAL_READBACK_PASS");
    }

    @Override
    public void simpleInitApp() {
    }

    @Override
    public void simpleRender(com.jme3.renderer.RenderManager manager) {
        if (done.isDone()) {
            return;
        }
        try {
            verify();
            done.complete(null);
        } catch (Throwable error) {
            done.completeExceptionally(error);
        }
    }

    private void verify() throws Exception {
        // Supply the preview services only. SceneApplication's constructor launches the SDK renderer.
        var unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        var app = (SceneApplication) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(SceneApplication.class);
        var processor = new ScenePreviewProcessor();
        var tasks = new ConcurrentLinkedQueue<AppTask<?>>();
        set(app, LegacyApplication.class, "taskQueue", tasks);
        var vt = SceneApplication.class.getDeclaredField("vtPreview").getType().getDeclaredConstructor();
        vt.setAccessible(true);
        set(app, SceneApplication.class, "vtPreview", vt.newInstance());
        set(app, LegacyApplication.class, "renderManager", renderManager);
        set(app, LegacyApplication.class, "renderer", renderer);
        set(app, LegacyApplication.class, "assetManager", assetManager);
        set(app, SceneApplication.class, "previewProcessor", processor);
        set(app, SceneApplication.class, "listeners", new ConcurrentLinkedQueue<>());
        if (SceneApplication.getExistingApplication() != null) {
            throw new AssertionError("Expected isolated JVM");
        }
        set(null, SceneApplication.class, "application", app);
        try {
            SwingUtilities.invokeAndWait(() -> {
                label = new JLabel();
                editor = new MaterialPreviewRenderer(label, true);
                app.addSceneListener(editor);
            });
            processor.setupPreviewView();
            ViewPort view = renderManager.getPreView("Offscreen View");
            var sphere = new Geometry("Sphere", new Sphere(32, 32, 2.5f));
            var box = new Geometry("Box", new Box(1.5f, 1.5f, 1.5f));
            render(app, view, sphere, ColorRGBA.Red, 200, false);
            render(app, view, box, ColorRGBA.Blue, 120, false);
            render(app, view, sphere, ColorRGBA.Red, 200, true);
            verifyClose(app, view, tasks, box);
            verifyNode(view, tasks);
        } finally {
            if (editor != null) {
                SwingUtilities.invokeAndWait(editor::cleanUp);
            }
            set(null, SceneApplication.class, "application", null);
        }
    }

    private void verifyNode(ViewPort view, ConcurrentLinkedQueue<AppTask<?>> tasks) throws Exception {
        String graph = """
                MaterialDef SamplerTest {
                    MaterialParameters {
                        Texture2D InputMap
                        Texture2D ShaderNodeFallbackTexture2D
                    }
                    Technique {
                        WorldParameters {
                            WorldViewProjectionMatrix
                        }
                        VertexShaderNodes {
                            ShaderNode CommonVert {
                                Definition : CommonVert : Common/MatDefs/ShaderNodes/Common/CommonVert.j3sn
                                InputMappings {
                                    worldViewProjectionMatrix = WorldParam.WorldViewProjectionMatrix
                                    texCoord1 = Attr.inTexCoord
                                    modelPosition = Attr.inPosition
                                }
                                OutputMappings {
                                    Global.position = projPosition
                                }
                            }
                        }
                        FragmentShaderNodes {
                            ShaderNode TextureFetch {
                                Definition : TextureFetch : Common/MatDefs/ShaderNodes/Basic/TextureFetch.j3sn
                                InputMappings {
                                    textureMap = MatParam.InputMap
                                    textureMap = MatParam.ShaderNodeFallbackTexture2D
                                    texCoord = CommonVert.texCoord1
                                }
                                OutputMappings {
                                    Global.color = outColor
                                }
                            }
                        }
                    }
                }
                """;
        var input = new ByteArrayInputStream(graph.getBytes(StandardCharsets.UTF_8));
        Material material = new Material(new J3MLoader().loadMaterialDef(BlockLanguageParser.parse(input),
                assetManager, new com.jme3.asset.AssetKey<>("SamplerTest.j3md")));
        material.setTexture("ShaderNodeFallbackTexture2D", solid(0, 255));
        renderNode(view, tasks, material, 0xff00ff00);
        if (material.getParam("InputMap") != null) {
            throw new AssertionError("Preview changed the authored material");
        }
        material.setTexture("InputMap", solid(255, 0));
        renderNode(view, tasks, material, 0xffff0000);
        String definition = System.getProperty("preview.definition");
        if (definition != null) {
            var root = org.openide.filesystems.FileUtil.toFileObject(new File(System.getProperty("assets")));
            var project = new com.jme3.gde.core.assets.ProjectAssetManager(root);
            renderNode(view, tasks, new Material(project, definition), Integer.getInteger("preview.expected"));
        }
        System.out.println("MATERIAL_NODE_PASS");
    }

    private static Texture2D solid(int red, int green) {
        var bytes = BufferUtils.createByteBuffer(4);
        bytes.put((byte) red).put((byte) green).put((byte) 0).put((byte) 255).flip();
        return new Texture2D(new Image(Image.Format.RGBA8, 1, 1, bytes, com.jme3.texture.image.ColorSpace.Linear));
    }

    private void renderNode(ViewPort view, ConcurrentLinkedQueue<AppTask<?>> tasks, Material material,
            Integer expected) throws Exception {
        var output = new java.util.concurrent.atomic.AtomicReference<ShaderOutputPanel>();
        SwingUtilities.invokeAndWait(() -> {
            output.set(new ShaderOutputPanel(com.jme3.shader.Shader.ShaderType.Fragment));
            output.get().updatePreview(material, "Default");
        });
        try {
            drain(tasks);
            renderManager.renderViewPort(view, .016f);
            drain(tasks);
            SwingUtilities.invokeAndWait(() -> {
                var panel = (MatPanel) java.util.Arrays.stream(output.get().getComponents())
                        .filter(MatPanel.class::isInstance).findFirst().orElseThrow();
                var preview = (JLabel) java.util.Arrays.stream(panel.getComponents())
                        .filter(JLabel.class::isInstance).findFirst().orElseThrow();
                if (!(preview.getIcon() instanceof ImageIcon icon)) {
                    throw new AssertionError("Missing fragment output thumbnail");
                }
                int w = icon.getIconWidth();
                int h = icon.getIconHeight();
                var image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                var graphics = image.createGraphics();
                icon.paintIcon(preview, graphics, 0, 0);
                graphics.dispose();
                int center = image.getRGB(w / 2, h / 2);
                System.out.printf("Fragment output %dx%d ARGB=%08x%n", w, h, center);
                if (expected != null && center != expected) {
                    throw new AssertionError("Incorrect fragment preview");
                }
                if (System.getProperty("out") != null) {
                    try {
                        ImageIO.write(image, "png", new File(System.getProperty("out"), "FragmentOutput.png"));
                    } catch (java.io.IOException failure) {
                        throw new AssertionError(failure);
                    }
                }
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> output.get().cleanup());
        }
    }

    private void verifyClose(SceneApplication app, ViewPort view, ConcurrentLinkedQueue<AppTask<?>> tasks,
            Geometry box) throws Exception {
        var marker = new Material(assetManager, "Common/MatDefs/Light/PBRLighting.j3md").getMaterialDef();
        Material material = box.getMaterial();
        SwingUtilities.invokeAndWait(() -> {
            editor.cleanUp();
            label = new JLabel();
            label.setSize(160, 160);
            editor = new MaterialPreviewRenderer(label, true);
            editor.showMaterial(material);
            editor.showMaterial(material);
        });
        drain(tasks);
        if (marker != new Material(assetManager, "Common/MatDefs/Light/PBRLighting.j3md").getMaterialDef()) {
            throw new AssertionError("Preview cleared unrelated asset cache");
        }
        renderManager.renderViewPort(view, .016f);
        SwingUtilities.invokeAndWait(() -> {});
        SwingUtilities.invokeAndWait(() -> {
            if (label.getIcon() == null || label.getIcon().getIconWidth() != 160) {
                throw new AssertionError("Missing editor-generated icon");
            }
            editor.refreshOnly();
            editor.showMaterial(material);
            editor.cleanUp();
            label.setIcon(null);
        });
        drain(tasks);
        PreviewRequest next = new PreviewRequest(this, box, 96, 96);
        next.getCameraRequest().setLocation(new Vector3f(0, 0, 7));
        next.getCameraRequest().setLookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        app.createPreview(next);
        renderManager.renderViewPort(view, .016f);
        drain(tasks);
        if (next.getImage() == null || editor.isPreviewRequested()) {
            throw new AssertionError("Closed preview blocked the next viewport");
        }
        SwingUtilities.invokeAndWait(() -> {
            if (label.getIcon() != null) {
                throw new AssertionError("Disposed editor received a late image");
            }
        });
        System.out.println("MATERIAL_CLOSE_AND_CACHE_PASS");
    }

    private static void drain(ConcurrentLinkedQueue<AppTask<?>> tasks) throws Exception {
        while (!tasks.isEmpty()) {
            var task = tasks.remove();
            task.invoke();
            task.get();
        }
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static void set(Object object, Class<?> type, String name, Object value) throws Exception {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private void render(SceneApplication app, ViewPort view, Geometry geometry, ColorRGBA color,
            int size, boolean lit) throws Exception {
        Material material = new Material(assetManager, lit
                ? "Common/MatDefs/Light/PBRLighting.j3md" : "Common/MatDefs/Misc/Unshaded.j3md");
        material.setColor(lit ? "BaseColor" : "Color", color);
        geometry.setMaterial(material);
        PreviewRequest request = new MaterialPreviewRenderer.MaterialImageRequest(editor, geometry, size, size, 1, 1);
        request.getCameraRequest().setLocation(new Vector3f(0, 0, 7));
        request.getCameraRequest().setLookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
        request.setMaterialLighting(new Vector3f(-.5f, -.5f, -1), lit);
        SwingUtilities.invokeAndWait(() -> label.setIcon(null));
        app.createPreview(request);
        renderManager.renderViewPort(view, .016f);
        // notifyPreview and previewCreated each post to the EDT.
        SwingUtilities.invokeAndWait(() -> {});
        SwingUtilities.invokeAndWait(() -> {
            if (!(label.getIcon() instanceof ImageIcon icon) || icon.getIconWidth() != size
                    || icon.getIconHeight() != size) {
                throw new AssertionError("Missing or mis-sized Swing thumbnail");
            }
            var image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            var graphics = image.createGraphics();
            icon.paintIcon(label, graphics, 0, 0);
            graphics.dispose();
            int center = image.getRGB(size / 2, size / 2);
            int red = (center >> 16) & 255;
            int blue = center & 255;
            System.out.printf("%s %d lit=%b ARGB=%08x%n", geometry.getName(), size, lit, center);
            if ((center >>> 24) != 255 || (color == ColorRGBA.Red ? red - blue : blue - red) < 40) {
                throw new AssertionError("Wrong preview color " + Integer.toHexString(center));
            }
            if (System.getProperty("out") != null) {
                try {
                    ImageIO.write(image, "png", new File(System.getProperty("out"), geometry.getName() + lit + ".png"));
                } catch (java.io.IOException failure) {
                    throw new AssertionError(failure);
                }
            }
        });
        if (geometry.getParent() != null) {
            throw new AssertionError("Preview geometry still attached");
        }
    }
}
