package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.materialdefinition.MatDefDataObject;
import com.jme3.gde.materials.MaterialPreviewRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.netbeans.api.project.Project;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.modules.InstalledFileLocator;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Native AWT/OpenGL test of actual ShaderNode output cards, saved graph source
 * and the LIVE toolbar. The only argument is a disposable output directory.
 * Requires the SDK classpath and asset.preview.cluster pointing to its natives.
 * Starts an isolated SceneApplication, never the SDK application.
 */
public final class ShaderGraphLivePreviewSmoke {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(ShaderGraphLivePreviewSmoke.class.getClassLoader(), new InstalledFileLocator() {
                @Override
                public File locate(String path, String module, boolean localized) {
                    File file = new File(System.getProperty("asset.preview.cluster"), path);
                    return file.exists() ? file : null;
                }
            }), Lookups.metaInfServices(ShaderGraphLivePreviewSmoke.class.getClassLoader()));
        }
    }

    private static final class CountingAssets extends ProjectAssetManager {
        volatile int clears;

        CountingAssets(FileObject folder) {
            super(folder);
        }

        @Override
        public void clearCache() {
            clears++;
            super.clearCache();
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        try {
            run(Path.of(args[0]).toAbsolutePath());
            System.out.println("SHADER_GRAPH_LIVE_PREVIEW_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(Path output) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        Files.createDirectories(output);
        Path root = Files.createTempDirectory(output, "graph-");
        Files.createDirectory(root.resolve("nbproject"));
        Files.writeString(root.resolve("Pulse.j3sn"), """
                ShaderNodeDefinitions {
                    ShaderNodeDefinition Pulse {
                        Type: Fragment
                        Shader GLSL100: Pulse.frag
                        Input {
                            float time
                        }
                        Output {
                            vec4 color
                        }
                    }
                }
                """);
        Files.writeString(root.resolve("Pulse.frag"), """
                void main() {
                    color = vec4(fract(time * 0.271), 0.25, 0.5, 1.0);
                }
                """);
        Files.writeString(root.resolve("Live.j3md"), """
                MaterialDef LivePreview {
                    MaterialParameters {
                    }
                    Technique {
                        WorldParameters {
                            WorldViewProjectionMatrix
                            Time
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
                            ShaderNode Pulse {
                                Definition : Pulse : Pulse.j3sn
                                InputMappings {
                                    time = WorldParam.Time
                                }
                                OutputMappings {
                                    Global.color = color
                                }
                            }
                        }
                    }
                }
                """);
        FileUtil.refreshFor(root.toFile());
        FileObject folder = FileUtil.toFileObject(root.toFile());
        CountingAssets assets = new CountingAssets(folder);
        MatDefDataObject data = (MatDefDataObject) DataObject.find(folder.getFileObject("Live.j3md"));
        data.getLookupContents().add(assets);
        for (Project detected : List.copyOf(data.getLookup().lookupAll(Project.class))) {
            data.getLookupContents().remove(detected);
        }
        data.getLookupContents().add(new Project() {
            @Override
            public FileObject getProjectDirectory() {
                return folder;
            }

            @Override
            public Lookup getLookup() {
                return Lookups.fixed(assets);
            }
        });
        var document = data.getLookup().lookup(EditorCookie.class).openDocument();
        SceneApplication app = SceneApplication.getApplication();
        JFrame[] frame = {null};
        MatDefEditorlElement[] editor = {null};
        ShaderNodeDiagram[] diagram = {null};
        JToggleButton[] live = {null};
        AtomicInteger frames = new AtomicInteger();
        SceneListener listener = new SceneListener() {
            @Override
            public void sceneOpened(SceneRequest request) {
            }

            @Override
            public void sceneClosed(SceneRequest request) {
            }

            @Override
            public void previewCreated(PreviewRequest request) {
                if (request.getRequester() instanceof MaterialPreviewRenderer) {
                    frames.incrementAndGet();
                }
            }
        };
        SwingUtilities.invokeAndWait(() -> {
            frame[0] = new JFrame("Isolated ShaderNode LIVE preview check");
            frame[0].add(app.getMainPanel());
            frame[0].setSize(1000, 750);
            frame[0].setLocation(-10000, -10000);
            frame[0].setVisible(true);
        });
        app.enqueue(() -> null).get(40, TimeUnit.SECONDS);
        app.addSceneListener(listener);
        try {
            SwingUtilities.invokeAndWait(() -> {
                MatDefDataObject.createEditor(data.getLookup());
                editor[0] = new MatDefEditorlElement(data.getLookup());
                diagram[0] = (ShaderNodeDiagram) editor[0].getDiagram();
                frame[0].getContentPane().removeAll();
                Component main = app.getMainPanel();
                main.setPreferredSize(new Dimension(32, 32));
                frame[0].add(main, BorderLayout.WEST);
                frame[0].add(editor[0].getToolbarRepresentation(), BorderLayout.NORTH);
                frame[0].add(editor[0].getVisualRepresentation(), BorderLayout.CENTER);
                editor[0].componentOpened();
                editor[0].componentShowing();
                frame[0].validate();
                live[0] = all(editor[0].getToolbarRepresentation()).filter(JToggleButton.class::isInstance)
                        .map(JToggleButton.class::cast).filter(button -> "toggleLiveUpdates".equals(button.getName()))
                        .findFirst().orElseThrow();
                require(live[0].isSelected(), "LIVE must default on");
                require(live[0].getMargin().left + live[0].getMargin().right < live[0].getWidth(),
                        "Live glyph must not be clipped by toolbar margins");
                int x = 20;
                for (Component child : diagram[0].getComponents()) {
                    if (child instanceof ShaderOutputPanel) {
                        child.setLocation(x, 20);
                        x += 210;
                    }
                }
            });
            await(() -> frames.get() >= 8, 30000, "Initial continuous output-card frames");
            JLabel color = all(diagram[0]).filter(ShaderOutputPanel.class::isInstance)
                    .map(ShaderOutputPanel.class::cast).filter(card -> card.getKey().startsWith("FSOutput"))
                    .flatMap(ShaderGraphLivePreviewSmoke::all).filter(JLabel.class::isInstance)
                    .map(JLabel.class::cast).filter(label -> label.getIcon() instanceof ImageIcon)
                    .filter(label -> label.getIcon().getIconWidth() >= 100).findFirst().orElseThrow();
            String source = document.getText(0, document.getLength());
            byte[] disk = Files.readAllBytes(root.resolve("Live.j3md"));
            boolean dirty = data.isModified();
            int clears = assets.clears;
            var camera = app.enqueue(() -> app.getCamera().clone()).get(10, TimeUnit.SECONDS);
            BufferedImage first = image(color);
            Thread.sleep(700);
            BufferedImage second = image(color);
            require(!Arrays.equals(pixels(first), pixels(second)), "Time-driven output card must animate");
            require(assets.clears == clears, "Live refresh must not clear/reload/recompile the material");
            ImageIO.write(first, "png", output.resolve("live-first.png").toFile());
            ImageIO.write(second, "png", output.resolve("live-second.png").toFile());
            SwingUtilities.invokeAndWait(() -> live[0].doClick());
            Thread.sleep(400);
            int paused = frames.get();
            BufferedImage pausedImage = image(color);
            Thread.sleep(450);
            require(frames.get() == paused && Arrays.equals(pixels(pausedImage), pixels(image(color))),
                    "LIVE off must pause output cards");
            require(!timer(diagram[0]).isRunning(), "Paused timer stopped");
            SwingUtilities.invokeAndWait(() -> live[0].doClick());
            await(() -> frames.get() >= paused + 4, 10000, "Resume output-card frames");
            SwingUtilities.invokeAndWait(() -> editor[0].getVisualRepresentation().setVisible(false));
            Thread.sleep(400);
            int hidden = frames.get();
            Thread.sleep(300);
            require(frames.get() == hidden && !timer(diagram[0]).isRunning(), "Hidden graph must stop rendering");
            SwingUtilities.invokeAndWait(() -> editor[0].getVisualRepresentation().setVisible(true));
            await(() -> frames.get() >= hidden + 4, 10000, "Visible graph resumes");
            require(source.equals(document.getText(0, document.getLength())) && dirty == data.isModified(),
                    "Animation and LIVE control must not edit source or dirty the graph");
            require(Arrays.equals(disk, Files.readAllBytes(root.resolve("Live.j3md"))), "No implicit save");
            require(app.enqueue(() -> camera.getLocation().equals(app.getCamera().getLocation())
                    && camera.getRotation().equals(app.getCamera().getRotation())).get(10, TimeUnit.SECONDS),
                    "Main 3DViewer camera must remain unchanged");
            SwingUtilities.invokeAndWait(() -> diagram[0].clear());
            require(!timer(diagram[0]).isRunning(), "Clear stops rendering");
            SwingUtilities.invokeAndWait(() -> editor[0].componentClosed());
            require(!timer(diagram[0]).isRunning(), "Close stops rendering");
            Thread.sleep(250);
            int closed = frames.get();
            SwingUtilities.invokeAndWait(() -> {
                editor[0].componentOpened();
                editor[0].componentShowing();
                frame[0].validate();
            });
            await(() -> frames.get() >= closed + 6, 15000, "Same editor instance animates after reopening");
            require(source.equals(document.getText(0, document.getLength())) && dirty == data.isModified(),
                    "Reopening private previews must preserve graph source/dirty state");
            SwingUtilities.invokeAndWait(() -> editor[0].componentClosed());
            require(!timer(diagram[0]).isRunning(), "Reopened editor closes cleanly");
            System.out.println("LIVE_TIME_ANIMATION_PAUSE_RESUME_HIDE_CLEAR_CLOSE_PASS frames=" + frames.get()
                    + " cacheClears=" + clears + " dirty=" + dirty);
        } finally {
            app.removeSceneListener(listener);
            app.stop(true);
            SwingUtilities.invokeAndWait(() -> frame[0].dispose());
        }
    }

    private static Timer timer(ShaderNodeDiagram diagram) throws Exception {
        var field = ShaderNodeDiagram.class.getDeclaredField("livePreviewTimer");
        field.setAccessible(true);
        return (Timer) field.get(diagram);
    }

    private static void await(java.util.function.BooleanSupplier test, long timeout, String message) throws Exception {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        while (!test.getAsBoolean() && System.nanoTime() < end) {
            Thread.sleep(30);
        }
        require(test.getAsBoolean(), message);
    }

    private static BufferedImage image(JLabel label) throws Exception {
        BufferedImage[] result = {null};
        SwingUtilities.invokeAndWait(() -> {
            ImageIcon icon = (ImageIcon) label.getIcon();
            result[0] = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
            var g = result[0].createGraphics();
            icon.paintIcon(label, g, 0, 0);
            g.dispose();
        });
        return result[0];
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static Stream<Component> all(Component component) {
        Stream<Component> children = component instanceof Container container
                ? Arrays.stream(container.getComponents()).flatMap(ShaderGraphLivePreviewSmoke::all) : Stream.empty();
        return Stream.concat(Stream.of(component), children);
    }
}
