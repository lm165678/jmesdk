package com.jme3.gde.materialdefinition;

import com.jme3.asset.MaterialKey;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.materials.MaterialPreviewRenderer;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Quad;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.util.BufferUtils;
import com.jme3.material.plugin.export.material.J3MExporter;
import java.awt.image.BufferedImage;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.ImageIcon;
import javax.swing.SwingUtilities;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;

/**
 * Native saved-J3MD → existing J3M/Geometry regression, using a disposable scene
 * and actual EditorCookie saves. Pass a disposable output directory. Uses the
 * same isolated SceneApplication classpath/Lookup as ShaderGraphLivePreviewSmoke.
 * Does not launch the SDK or edit any project outside the test directory.
 */
public final class MaterialDefinitionReloadSmoke {
    private static final class CustomMaterial extends Material {
        CustomMaterial(com.jme3.material.MaterialDef definition) {
            super(definition);
        }
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        try {
            run(Path.of(args[0]).toAbsolutePath());
            System.out.println("MATERIAL_DEFINITION_RELOAD_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(Path output) throws Exception {
        System.setProperty("org.openide.util.Lookup",
                "com.jme3.gde.materialdefinition.editor.ShaderGraphLivePreviewSmoke$TestLookup");
        Files.createDirectories(output);
        Path root = Files.createTempDirectory(output, "reload-");
        Files.writeString(root.resolve("Hot.j3md"), source("MatParam.Tint", true, "0.1"));
        Files.writeString(root.resolve("Tint.j3sn"), """
                ShaderNodeDefinitions {
                    ShaderNodeDefinition Tint {
                        Type: Fragment
                        Shader GLSL100: Tint.frag
                        Input {
                            vec4 color
                            float gain
                        }
                        Output {
                            vec4 result
                        }
                    }
                }
                """);
        Files.writeString(root.resolve("Tint.frag"), """
                void main() {
                    result = vec4(color.rgb * gain, 1.0);
                }
                """);
        BufferedImage texture = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        texture.setRGB(0, 0, 0xff00ffff);
        ImageIO.write(texture, "png", root.resolve("Marker.png").toFile());
        FileUtil.refreshFor(root.toFile());
        var folder = FileUtil.toFileObject(root.toFile());
        var savedFile = folder.getFileObject("Hot.j3md");
        require(SceneApplication.getExistingApplication() == null, "Cold accessor must not create a renderer");
        MaterialDefinitionReload.saved(savedFile, null);
        Thread.sleep(250);
        require(SceneApplication.getExistingApplication() == null, "Cold text save must not start GL");
        System.out.println("MATERIAL_DEFINITION_COLD_SAVE_NO_RENDERER_PASS");
        ProjectAssetManager assets = new ProjectAssetManager(folder);
        Material authored = new Material(assets, "Hot.j3md");
        MaterialDefinitionReload.saved(savedFile, assets);
        require(SceneApplication.getExistingApplication() == null, "Cold cache invalidation must not start GL");
        require(new Material(assets, "Hot.j3md").getMaterialDef() != authored.getMaterialDef(),
                "Cold save invalidates only the saved definition cache");
        CustomMaterial custom = new CustomMaterial(authored.getMaterialDef());
        custom.setFloat("Gain", .42f);
        boolean rejected = false;
        try {
            MaterialDefinitionReload.rebuildMaterial(custom, authored.getMaterialDef(), null);
        } catch (UnsupportedOperationException expected) {
            rejected = true;
        }
        require(rejected && custom.getParam("Gain").getValue().equals(.42f),
                "Scene hot reload must reject a custom subclass before copying or touching GL");
        SwingUtilities.invokeAndWait(() -> {
            MaterialPreviewRenderer renderer = new MaterialPreviewRenderer(new JLabel());
            require(renderer.reloadMaterial(custom) == null, "Preview must not copy a custom subclass");
            renderer.showMaterial(custom);
            renderer.cleanUp();
        });
        require(SceneApplication.getExistingApplication() == null && custom.getParam("Gain").getValue().equals(.42f),
                "Unsupported custom preview and cleanup must keep the original and avoid renderer startup");
        System.out.println("MATERIAL_DEFINITION_CUSTOM_SUBCLASS_RETAINED_NO_GL_PASS");
        authored.setName("Authored instance");
        authored.setColor("Tint", new ColorRGBA(.9f, .1f, .05f, 1));
        authored.setFloat("Gain", .65f);
        authored.setTexture("Marker", assets.loadTexture("Marker.png"));
        authored.setTransparent(true);
        authored.setReceivesShadows(false);
        authored.getAdditionalRenderState().setFaceCullMode(RenderState.FaceCullMode.Off);
        authored.getAdditionalRenderState().setLineWidth(2);
        try (OutputStream out = Files.newOutputStream(root.resolve("Hot.j3m"))) {
            new J3MExporter().save(authored, out);
        }
        FileUtil.refreshFor(root.toFile());
        byte[] originalJ3m = Files.readAllBytes(root.resolve("Hot.j3m"));
        Material original = assets.loadMaterial("Hot.j3m");
        Geometry first = new Geometry("Main receiver", new Quad(1, 1));
        first.setLocalTranslation(-.5f, -.5f, 0);
        first.setMaterial(original);
        Geometry shared = new Geometry("Shared receiver", new Quad(1, 1));
        shared.setLocalTranslation(1, -.5f, 0);
        shared.setMaterial(original);
        Material independent = new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md");
        independent.setColor("Color", ColorRGBA.Blue);
        Geometry other = new Geometry("Unrelated receiver", new Quad(1, 1));
        other.setLocalTranslation(-2, -.5f, 0);
        other.setMaterial(independent);
        Node scene = new Node("Read-only test scene");
        scene.attachChild(first);
        scene.attachChild(shared);
        scene.attachChild(other);
        MatDefDataObject data = (MatDefDataObject) DataObject.find(savedFile);
        data.getLookupContents().add(assets);
        data.getEditableFile();
        EditorCookie editor = data.getLookup().lookup(EditorCookie.class);
        var document = editor.openDocument();
        SceneApplication app = SceneApplication.getApplication();
        JFrame[] frame = {null};
        SwingUtilities.invokeAndWait(() -> {
            frame[0] = new JFrame("Isolated saved material definition check");
            frame[0].add(app.getMainPanel());
            frame[0].setSize(520, 360);
            frame[0].setLocation(-10000, -10000);
            frame[0].setVisible(true);
        });
        app.enqueue(() -> null).get(40, TimeUnit.SECONDS);
        AtomicInteger failures = new AtomicInteger();
        Handler failureLog = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getThrown() != null) {
                    failures.incrementAndGet();
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger reloadLog = Logger.getLogger(MaterialDefinitionReload.class.getName());
        Logger previewLog = Logger.getLogger(MaterialPreviewRenderer.class.getName());
        reloadLog.addHandler(failureLog);
        previewLog.addHandler(failureLog);
        try {
            if (!Boolean.getBoolean("reload.expectStale")) {
                JLabel previewLabel = new JLabel();
                previewLabel.setPreferredSize(new java.awt.Dimension(128, 128));
                MaterialPreviewRenderer preview = new MaterialPreviewRenderer(previewLabel);
                SwingUtilities.invokeAndWait(() -> {
                    frame[0].add(previewLabel, java.awt.BorderLayout.EAST);
                    frame[0].validate();
                    preview.showMaterial(assets, "Hot.j3m");
                });
                await(() -> previewLabel.getIcon() instanceof ImageIcon, "J3M preview initially rendered");
                Material previewRed = previewMaterial(preview);
                save(editor, document, source("vec4(0.0,1.0,0.0,1.0)", true, "0.9") + "// EOF comment");
                await(() -> previewMaterial(preview) != previewRed, "J3M preview reloads without an active scene");
                Material previewGreen = previewMaterial(preview);
                preserved(previewRed, previewGreen);
                Thread.sleep(650);
                int[] previewPixels = previewPixels(previewLabel);
                int previewWidth = previewLabel.getIcon().getIconWidth();
                int previewHeight = previewLabel.getIcon().getIconHeight();
                int previewCenter = previewPixels[(previewHeight / 2) * previewWidth + previewWidth / 2];
                System.out.println("MATERIAL_DEFINITION_PREVIEW_PIXEL=" + Integer.toHexString(previewCenter)
                        + " pixels=" + previewPixels.length);
                ImageIO.write((BufferedImage) ((ImageIcon) previewLabel.getIcon()).getImage(), "png",
                        output.resolve("j3m-preview-green.png").toFile());
                require((previewCenter >>> 8 & 255) > (previewCenter >>> 16 & 255),
                        "Open J3M preview actually renders the saved green logic");
                int beforePreviewFailure = failures.get();
                save(editor, document, source("vec4(brokenCompileSymbol)", true, "0.9"));
                await(() -> failures.get() > beforePreviewFailure, "J3M preview compile failure reported");
                require(previewMaterial(preview) == previewGreen
                        && Arrays.equals(previewPixels, previewPixels(previewLabel)),
                        "J3M preview compile failure retains its last valid image/material");
                save(editor, document, source("MatParam.Tint", true, "0.1"));
                await(() -> previewMaterial(preview) != previewGreen, "J3M preview recovers after an error");
                SwingUtilities.invokeAndWait(() -> {
                    preview.cleanUp();
                    frame[0].remove(previewLabel);
                    frame[0].validate();
                });
                var watched = MaterialPreviewRenderer.class.getDeclaredField("definitionFile");
                watched.setAccessible(true);
                require(watched.get(preview) == null, "Closed J3M preview releases its file watcher");
                System.out.println("MATERIAL_DEFINITION_J3M_PREVIEW_NO_ACTIVE_SCENE_ERROR_RECOVERY_PASS");
            }
            SceneRequest owner = new SceneRequest(MaterialDefinitionReloadSmoke.class, scene, assets);
            var current = SceneApplication.class.getDeclaredField("currentSceneRequest");
            current.setAccessible(true);
            app.enqueue(() -> {
                current.set(app, owner);
                app.getRootNode().attachChild(scene);
                app.getRootNode().updateGeometricState();
                app.getCamera().setLocation(new Vector3f(0, 0, 5));
                app.getCamera().lookAt(Vector3f.ZERO, Vector3f.UNIT_Y);
                return null;
            }).get(10, TimeUnit.SECONDS);
            byte[] red = capture(app);
            require((red[center()] & 255) > (red[center() + 1] & 255), "Initial instance renders red");
            save(editor, document, source("vec4(0.0,1.0,0.0,1.0)", true, "0.9"));
            if (Boolean.getBoolean("reload.expectStale")) {
                Thread.sleep(1000);
                require(first.getMaterial() == original && Arrays.equals(red, capture(app)),
                        "Old saved definition path must reproduce stale scene logic");
                System.out.println("MATERIAL_DEFINITION_STALE_BASELINE_REPRODUCED");
                return;
            }
            await(() -> first.getMaterial() != original, "Saved green definition applied");
            Material greenMaterial = first.getMaterial();
            byte[] green = capture(app);
            require((green[center() + 1] & 255) > (green[center()] & 255), "Existing Viewer turns green");
            require(shared.getMaterial() == greenMaterial, "Shared material stays shared");
            preserved(original, greenMaterial);
            require(other.getMaterial() == independent, "Unrelated material identity is unchanged");
            Material freshlyLoaded = assets.loadMaterial("Hot.j3m");
            require(freshlyLoaded.getMaterialDef() != original.getMaterialDef(), "Dependent J3M cache invalidated");
            require(freshlyLoaded.getParam("Gain").getValue().equals(.65f), "Saved J3M snapshot is unchanged");
            save(editor, document, source("vec4(0.0,1.0,0.0,1.0)", false, "0.9"));
            await(() -> first.getMaterial() != greenMaterial, "Disconnected output applied");
            Material disconnected = first.getMaterial();
            byte[] blank = capture(app);
            require(!Arrays.equals(blank, green), "Disconnected output updates the open scene");
            Material expected = new Material(assets, "Hot.j3md");
            byte[] expectedBlank = app.enqueue(() -> {
                Material before = first.getMaterial();
                first.setMaterial(expected);
                byte[] pixels = captureOnScene(app);
                first.setMaterial(before);
                return pixels;
            }).get(10, TimeUnit.SECONDS);
            for (int channel = 0; channel < 4; channel++) {
                require(blank[center() + channel] == expectedBlank[center() + channel],
                        "Disconnected output keeps the engine's existing default color");
            }
            System.out.println("MATERIAL_DEFINITION_DISCONNECT_RGBA=" + (blank[center()] & 255) + ","
                    + (blank[center() + 1] & 255) + "," + (blank[center() + 2] & 255));
            save(editor, document, source("MatParam.Tint", true, "0.2"));
            await(() -> first.getMaterial() != disconnected, "Reconnect applied");
            Material restored = first.getMaterial();
            byte[] restoredPixels = capture(app);
            require(Arrays.equals(red, restoredPixels), "Reconnect restores original red image exactly");
            int beforeFailures = failures.get();
            save(editor, document, source("vec4(brokenCompileSymbol)", true, "0.2"));
            await(() -> failures.get() > beforeFailures, "Compile failure reported");
            require(first.getMaterial() == restored && shared.getMaterial() == restored,
                    "Compile failure keeps every last-valid material");
            require(Arrays.equals(restoredPixels, capture(app)), "Compile error does not break scene rendering");
            save(editor, document, source("vec4(0.0,1.0,0.0,1.0)", true, "0.8"));
            await(() -> first.getMaterial() != restored, "Valid save recovers after compile error");
            preserved(original, first.getMaterial());
            require(other.getMaterial() == independent, "Other definitions remain unchanged");
            Material latest = first.getMaterial();
            save(editor, document, source("MatParam.Tint", true, "0.3"));
            save(editor, document, source("vec4(0.0,1.0,0.0,1.0)", true, "0.4"));
            await(() -> first.getMaterial() != latest && reloadIdle(), "Latest rapid save applied");
            require(Arrays.equals(green, capture(app)), "Rapid saves publish the latest saved logic");
            Material beforeSwitch = first.getMaterial();
            var workerField = MaterialDefinitionReload.class.getDeclaredField("WORKER");
            workerField.setAccessible(true);
            var worker = (org.openide.util.RequestProcessor) workerField.get(null);
            var blocked = new java.util.concurrent.CountDownLatch(1);
            var release = new java.util.concurrent.CountDownLatch(1);
            worker.post(() -> {
                blocked.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                }
            });
            require(blocked.await(5, TimeUnit.SECONDS), "Block definition worker for deterministic scene switch");
            save(editor, document, source("MatParam.Tint", true, "0.5"));
            SceneRequest next = new SceneRequest(MaterialDefinitionReloadSmoke.class, new Node("Next scene"), assets);
            app.enqueue(() -> {
                current.set(app, next);
                return null;
            }).get(10, TimeUnit.SECONDS);
            release.countDown();
            await(MaterialDefinitionReloadSmoke::reloadIdle, "Stale scene work discarded");
            require(first.getMaterial() == beforeSwitch, "Queued save must not mutate a scene after switching away");
            app.enqueue(() -> {
                current.set(app, owner);
                return null;
            }).get(10, TimeUnit.SECONDS);
            save(editor, document, source("MatParam.Tint", true, "0.6") + "// EOF comment");
            await(() -> first.getMaterial() != beforeSwitch, "Current scene can refresh again after switch");
            require(Arrays.equals(red, capture(app)), "Restored scene shows its newly saved logic");
            require(Files.readString(root.resolve("Hot.j3md")).endsWith("// EOF comment"),
                    "Parser guard must not rewrite a saved EOF comment");
            require(Arrays.equals(originalJ3m, Files.readAllBytes(root.resolve("Hot.j3m"))),
                    "Definition reload never rewrites the J3M instance");
            System.out.println("MATERIAL_DEFINITION_RAPID_SAVE_SCENE_SWITCH_AND_J3M_BYTES_PASS");
            ImageIO.write(image(red), "png", output.resolve("before-red.png").toFile());
            ImageIO.write(image(green), "png", output.resolve("saved-green.png").toFile());
            ImageIO.write(image(blank), "png", output.resolve("saved-disconnect.png").toFile());
            System.out.println("MATERIAL_DEFINITION_VIEWER_PARAMS_SHARED_CACHE_ERROR_RECOVERY_PASS");
            app.enqueue(() -> {
                current.set(app, null);
                scene.removeFromParent();
                return null;
            }).get(10, TimeUnit.SECONDS);
        } finally {
            reloadLog.removeHandler(failureLog);
            previewLog.removeHandler(failureLog);
            app.stop(true);
            SwingUtilities.invokeAndWait(() -> frame[0].dispose());
        }
    }

    private static String source(String expression, boolean connected, String defaultGain) {
        return """
                MaterialDef ReloadCheck {
                    MaterialParameters {
                        Vector4 Tint : 0.1 0.2 0.3 1.0
                        Float Gain : %s
                        Texture2D Marker
                #for macro=0..1 ($0)
                        Float Macro$macro : 0.7
                #endfor
                    }
                    Technique {
                        WorldParameters {
                            WorldViewProjectionMatrix
                        }
                        VertexShaderNodes {
                            ShaderNode CommonVert {
                                Definition : CommonVert : Common/MatDefs/ShaderNodes/Common/CommonVert.j3sn
                                InputMappings {
                                    modelPosition = Global.position.xyz
                                    worldViewProjectionMatrix = WorldParam.WorldViewProjectionMatrix
                                }
                                OutputMappings {
                                    Global.position = projPosition
                                }
                            }
                        }
                        FragmentShaderNodes {
                            ShaderNode Tint {
                                Definition : Tint : Tint.j3sn
                                InputMappings {
                                    color = %s
                                    gain = MatParam.Gain
                                }
                                OutputMappings {
                                    %s
                                }
                            }
                        }
                    }
                }
                """.formatted(defaultGain, expression.startsWith("MatParam.") ? expression : "%%" + expression + "%%",
                        connected ? "Global.color = result" : "");
    }

    private static void save(EditorCookie editor, javax.swing.text.StyledDocument doc, String text) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                doc.remove(0, doc.getLength());
                doc.insertString(0, text, null);
            } catch (javax.swing.text.BadLocationException failure) {
                throw new RuntimeException(failure);
            }
        });
        editor.saveDocument();
    }

    private static void await(java.util.function.BooleanSupplier condition, String message) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(25);
        }
        require(condition.getAsBoolean(), message);
    }

    private static void preserved(Material original, Material replacement) {
        require(replacement.getParam("Tint").getValue().equals(original.getParam("Tint").getValue()), "Tint preserved");
        require(replacement.getParam("Gain").getValue().equals(.65f), "Gain preserved over new defaults");
        require(replacement.getParam("Macro0").getValue().equals(.7f), "Official J3MD preprocessing retained");
        require(replacement.getTextureParam("Marker").getTextureValue()
                == original.getTextureParam("Marker").getTextureValue(), "Texture object preserved");
        require(replacement.getKey() == original.getKey() && replacement.getName().equals(original.getName()),
                "Asset key and authored name preserved");
        require(replacement.isTransparent() == original.isTransparent()
                && replacement.isReceivesShadows() == original.isReceivesShadows(), "Material flags preserved");
        require(replacement.getAdditionalRenderState().getFaceCullMode() == RenderState.FaceCullMode.Off
                && replacement.getAdditionalRenderState().getLineWidth() == 2, "Render state preserved");
    }

    private static int center() {
        return (64 * 128 + 64) * 4;
    }

    private static boolean reloadIdle() {
        try {
            var field = MaterialDefinitionReload.class.getDeclaredField("REVISIONS");
            field.setAccessible(true);
            return ((java.util.Map<?, ?>) field.get(null)).isEmpty();
        } catch (ReflectiveOperationException failure) {
            throw new RuntimeException(failure);
        }
    }

    private static Material previewMaterial(MaterialPreviewRenderer preview) {
        try {
            var field = MaterialPreviewRenderer.class.getDeclaredField("currentMaterial");
            field.setAccessible(true);
            return (Material) field.get(preview);
        } catch (ReflectiveOperationException failure) {
            throw new RuntimeException(failure);
        }
    }

    private static int[] previewPixels(JLabel label) throws Exception {
        int[][] result = {null};
        SwingUtilities.invokeAndWait(() -> {
            ImageIcon icon = (ImageIcon) label.getIcon();
            BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
            var graphics = image.createGraphics();
            icon.paintIcon(label, graphics, 0, 0);
            graphics.dispose();
            result[0] = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
        });
        return result[0];
    }

    private static byte[] capture(SceneApplication app) throws Exception {
        return app.enqueue(() -> captureOnScene(app)).get(15, TimeUnit.SECONDS);
    }

    private static byte[] captureOnScene(SceneApplication app) {
        FrameBuffer target = new FrameBuffer(128, 128, 1);
        target.setDepthBuffer(Image.Format.Depth);
        target.setColorBuffer(Image.Format.RGBA8);
        target.setSrgb(true);
        var view = app.getViewPort();
        FrameBuffer previous = view.getOutputFrameBuffer();
        var camera = app.getCamera().clone();
        try {
            view.setOutputFrameBuffer(target);
            app.getCamera().resize(128, 128, false);
            app.getCamera().setFrustumPerspective(45, 1, .1f, 100);
            app.getRootNode().updateGeometricState();
            app.getRenderManager().renderViewPort(view, 0);
            var pixels = BufferUtils.createByteBuffer(128 * 128 * 4);
            app.getRenderer().readFrameBufferWithFormat(target, pixels, Image.Format.RGBA8);
            byte[] result = new byte[pixels.capacity()];
            pixels.clear();
            pixels.get(result);
            return result;
        } finally {
            view.setOutputFrameBuffer(previous);
            app.getCamera().copyFrom(camera);
            target.dispose();
        }
    }

    private static BufferedImage image(byte[] pixels) {
        BufferedImage result = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 128; y++) {
            for (int x = 0; x < 128; x++) {
                int at = (y * 128 + x) * 4;
                int rgb = 0xff000000 | (pixels[at] & 255) << 16
                        | (pixels[at + 1] & 255) << 8 | (pixels[at + 2] & 255);
                result.setRGB(x, 127 - y, rgb);
            }
        }
        return result;
    }
}
