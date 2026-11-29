package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.editor.nodes.Diagram;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.materialdefinition.MatDefDataObject;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.material.Material;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Quad;
import com.jme3.shader.Shader;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JPopupMenu;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import javax.swing.text.StyledDocument;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/** Isolated SDK document/renderer diagnostic; uses a temporary project, never user assets. */
public final class ShaderWireAddNativeCheck {
    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", ShaderGraphWorkflowCheck.TestLookup.class.getName());
        try {
            run(Path.of(args[0]), Path.of(args[1]));
            System.out.println("SHADER_WIRE_ADD_POPUP_UNDO_REDO_CANCEL_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(Path scratch, Path template) throws Exception {
        Files.createDirectories(scratch);
        Path project = Files.createTempDirectory(scratch, "wire-add-project-");
        Files.createDirectory(project.resolve("nbproject"));
        FileUtil.refreshFor(project.toFile());
        FileObject root = FileUtil.toFileObject(FileUtil.normalizeFile(project.toFile()));
        ProjectAssetManager assets = new ProjectAssetManager(root);
        String alias = BuiltinShaderNodeAssets.prepare(assets, root, BuiltinShaderNodeAssets.PBR_DEFINITION);
        Path file = project.resolve("WireAdd.j3md");
        Files.writeString(file, Files.readString(template).replace(BuiltinShaderNodeAssets.PBR_DEFINITION, alias)
                .replaceFirst("MaterialParameters\\s*\\{", "MaterialParameters {\n        Texture2D OriginalTexture"));
        FileUtil.refreshFor(file.toFile());
        SceneApplication app = SceneApplication.getApplication();
        AtomicReference<JFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JFrame window = new JFrame("Isolated wire-add check");
            window.add(app.getMainPanel(), BorderLayout.WEST);
            window.setSize(1500, 900);
            window.setLocation(-10000, -10000);
            window.setVisible(true);
            frame.set(window);
        });
        app.enqueue(() -> null).get(30, TimeUnit.SECONDS);
        MatDefDataObject data = (MatDefDataObject) workflow("editorData",
                new Class<?>[]{FileObject.class, FileObject.class, ProjectAssetManager.class},
                root, root.getFileObject("WireAdd.j3md"), assets);
        StyledDocument document = data.getLookup().lookup(EditorCookie.class).openDocument();
        AtomicReference<MatDefEditorlElement> graph = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                graph.set((MatDefEditorlElement) workflow("openGraph",
                        new Class<?>[]{MatDefDataObject.class, JFrame.class}, data, frame.get()));
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
        try {
            String before = document.getText(0, document.getLength());
            long filesBefore;
            try (var files = Files.walk(project)) {
                filesBefore = files.filter(Files::isRegularFile).count();
            }
            AtomicReference<ShaderAddSearch> picker = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
                ShaderNodeDot connectedInput = input(canvas, "roughness");
                require(connectedInput.isConnected(), "Original input is connected");
                JPopupMenu popup = releaseOnBlank(canvas, connectedInput);
                require(popup.isVisible(), "Reverse input release opens Add search");
                picker.set((ShaderAddSearch) popup.getClientProperty(ShaderAddSearch.class));
                popup.setVisible(false);
                require(connectedInput.isConnected(), "Cancel keeps original wire");
            });
            drain();
            require(before.equals(document.getText(0, document.getLength())), "Popup cancel leaves J3MD unchanged");
            try (var files = Files.walk(project)) {
                require(files.filter(Files::isRegularFile).count() == filesBefore, "Cancel does not generate assets");
            }
            for (boolean reverse : new boolean[]{false, true}) {
                SwingUtilities.invokeAndWait(() -> {
                    ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
                    ShaderNodeDot origin = reverse ? input(canvas, "roughness") : output(canvas, "Metallic");
                    JPopupMenu popup = releaseOnBlank(canvas, origin);
                    picker.set((ShaderAddSearch) popup.getClientProperty(ShaderAddSearch.class));
                    picker.get().searchField().setText("PS SinFloat");
                });
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                while (true) {
                    AtomicReference<Boolean> ready = new AtomicReference<>(false);
                    SwingUtilities.invokeAndWait(() -> ready.set(picker.get().visibleEntries().stream()
                            .anyMatch(entry -> !entry.isHeader() && entry.canActivate() && entry.label.contains("] FragmentSinFloat "))));
                    if (ready.get()) {
                        break;
                    }
                    require(System.nanoTime() < deadline, "Compatible SinFloat result becomes available");
                    Thread.sleep(20);
                }
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        Field results = ShaderAddSearch.class.getDeclaredField("results");
                        results.setAccessible(true);
                        JList<?> list = (JList<?>) results.get(picker.get());
                        var entries = picker.get().visibleEntries();
                        int selected = entries.indexOf(entries.stream().filter(entry -> entry.label.contains("] FragmentSinFloat "))
                                .findFirst().orElseThrow());
                        list.setSelectedIndex(selected);
                        picker.get().activateSelection();
                    } catch (ReflectiveOperationException failure) {
                        throw new AssertionError(failure);
                    }
                });
                drain();
                String after = document.getText(0, document.getLength());
                require(!before.equals(after) && after.contains("SinFloat"), "Creation and wire are saved in J3MD");
                SwingUtilities.invokeAndWait(() -> {
                    ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
                    ShaderNodePanel sin = Arrays.stream(canvas.getComponents()).filter(ShaderNodePanel.class::isInstance)
                            .map(ShaderNodePanel.class::cast).filter(panel -> panel.getName().startsWith("FragmentSinFloat"))
                            .findFirst().orElseThrow();
                    if (reverse) {
                        require(input(canvas, "roughness").getConnection().getStart().getNode() == sin,
                                "Reverse drag connects new output to old input");
                    } else {
                        require(sin.getInputConnectPoint("value").isConnected(), "Forward drag connects new input");
                    }
                    graph.get().getUndoRedo().undo();
                });
                drain();
                require(before.equals(document.getText(0, document.getLength())), "One Undo restores exact original J3MD");
                SwingUtilities.invokeAndWait(() -> graph.get().getUndoRedo().redo());
                drain();
                require(after.equals(document.getText(0, document.getLength())), "One Redo restores exact added node and wire");
                SwingUtilities.invokeAndWait(() -> graph.get().getUndoRedo().undo());
                drain();
                System.out.println("SHADER_WIRE_ADD_DIRECTION_PASS reverse=" + reverse);
            }
            SwingUtilities.invokeAndWait(() -> {
                ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
                JPopupMenu popup = releaseOnBlank(canvas, output(canvas, "OriginalTexture"));
                picker.set((ShaderAddSearch) popup.getClientProperty(ShaderAddSearch.class));
                picker.get().searchField().setText("PS TextureSize2D");
            });
            String texturePrefix = "] FragmentTextureSize2D ";
            awaitResult(picker.get(), texturePrefix);
            SwingUtilities.invokeAndWait(() -> activate(picker.get(), texturePrefix));
            drain();
            SwingUtilities.invokeAndWait(() -> {
                var node = data.getEditableFile().getCurrentTechnique().getShaderNodes().stream()
                        .filter(value -> value.getName().startsWith("FragmentTextureSize2D")).findFirst().orElseThrow();
                var mapping = node.getInputs().stream().filter(value -> "textureMap".equals(value.getLeftVar())).findFirst().orElseThrow();
                require("MatParam".equals(mapping.getRightNameSpace()) && "OriginalTexture".equals(mapping.getRightVar()),
                        "The first effective sampler mapping uses the dragged texture parameter");
            });
            data.getLookup().lookup(EditorCookie.class).saveDocument();
            DesktopAssetManager runtime = new DesktopAssetManager(true);
            runtime.registerLocator(project.toString(), FileLocator.class);
            new Material(runtime, "WireAdd.j3md");
            SwingUtilities.invokeAndWait(() -> graph.get().getUndoRedo().undo());
            drain();
            require(before.equals(document.getText(0, document.getLength())), "Sampler creation and mapping undo together");
            System.out.println("SHADER_WIRE_ADD_TEXTURE_SIZE_ORIGINAL_SAMPLER_PORTABLE_PASS");
            verifyPositionRepair(project, root, assets, frame.get(), graph, app, before);
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                graph.get().componentClosed();
                frame.get().dispose();
            });
            app.stop();
        }
    }

    private static void verifyPositionRepair(Path project, FileObject root, ProjectAssetManager assets,
            JFrame frame, AtomicReference<MatDefEditorlElement> graph, SceneApplication app, String source) throws Exception {
        var conversion = ShaderNodeNumericConversions.prepare(assets, "vec4", "vec3", Shader.ShaderType.Vertex);
        String node = "\n            ShaderNode ConvertVec4ToVec3 {\n"
                + "                Definition : ConvertVec4ToVec3 : " + conversion.path() + "\n"
                + "                InputMappings {\n                    value = Attr.inPosition\n                }\n            }\n";
        String legacy = source.replaceFirst("VertexShaderNodes\\s*\\{", "VertexShaderNodes {" + node)
                .replaceFirst("modelPosition\\s*=\\s*Attr.inPosition", "modelPosition = ConvertVec4ToVec3.result");
        Path path = project.resolve("LegacyPosition.j3md");
        FileObject legacyFile = FileUtil.createData(root, "LegacyPosition.j3md");
        try (var output = legacyFile.getOutputStream()) {
            output.write(legacy.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        MatDefDataObject data = (MatDefDataObject) workflow("editorData",
                new Class<?>[]{FileObject.class, FileObject.class, ProjectAssetManager.class},
                root, legacyFile, assets);
        StyledDocument document = data.getLookup().lookup(EditorCookie.class).openDocument();
        SwingUtilities.invokeAndWait(() -> {
            graph.get().componentClosed();
            try {
                graph.set((MatDefEditorlElement) workflow("openGraph",
                        new Class<?>[]{MatDefDataObject.class, JFrame.class}, data, frame));
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
        drain();
        String repaired = document.getText(0, document.getLength());
        require(repaired.contains("value = %%vec4(inPosition, 1.0)%%"), "Old vec4 position assignment is repaired in editor");
        require(Files.readString(path).equals(legacy), "Opening graph does not rewrite the source file on disk");
        SwingUtilities.invokeAndWait(() -> {
            try {
                graph.get().getUndoRedo().undo();
                require(legacy.equals(document.getText(0, document.getLength())), "Compatibility repair is one undoable document edit");
                graph.get().getUndoRedo().redo();
            } catch (javax.swing.text.BadLocationException failure) {
                throw new AssertionError(failure);
            }
        });
        drain();
        require(repaired.equals(document.getText(0, document.getLength())), "Redo restores repaired position mapping");
        data.getLookup().lookup(EditorCookie.class).saveDocument();
        app.enqueue(() -> {
            DesktopAssetManager runtime = new DesktopAssetManager(true);
            runtime.registerLocator(project.toString(), FileLocator.class);
            Material material = new Material(runtime, "LegacyPosition.j3md");
            Geometry geometry = new Geometry("Position contract", new Quad(1, 1));
            geometry.setMaterial(material);
            app.getRenderManager().setCamera(app.getCamera(), false);
            app.getRenderManager().renderGeometry(geometry);
            return null;
        }).get(30, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
            canvas.addAttribute("inPosition", "vec4", new Point(40, 80));
            ShaderNodePanel attribute = Arrays.stream(canvas.getComponents()).filter(ShaderNodePanel.class::isInstance)
                    .map(ShaderNodePanel.class::cast).filter(value -> value.getType() == ShaderNodePanel.NodeType.Attribute
                            && value.getOutputConnectPoint("inPosition") != null).findFirst().orElseThrow();
            ShaderNodeDot position = (ShaderNodeDot) attribute.getOutputConnectPoint("inPosition");
            require("vec3".equals(position.getType()), "Programmatic/raw position ports are vec3");
            ShaderNodePanel vertex = Arrays.stream(canvas.getComponents()).filter(ShaderNodePanel.class::isInstance)
                    .map(ShaderNodePanel.class::cast).filter(value -> value.getInputConnectPoint("modelPosition") != null)
                    .findFirst().orElseThrow();
            int before = (int) Arrays.stream(canvas.getComponents()).filter(ShaderNodePanel.class::isInstance).count();
            canvas.connectUserPorts(position, (ShaderNodeDot) vertex.getInputConnectPoint("modelPosition"));
            int after = (int) Arrays.stream(canvas.getComponents()).filter(ShaderNodePanel.class::isInstance).count();
            require(before == after, "Position vec3 to modelPosition vec3 adds no spurious conversion node");
        });
        drain();
        require(document.getText(0, document.getLength()).contains("modelPosition = Attr.inPosition"),
                "New correct raw-position wire is serialized directly");
        System.out.println("SHADER_POSITION_LEGACY_OPEN_UNDO_PORTABLE_LINK_RAW_VEC3_PASS");
    }

    private static JPopupMenu releaseOnBlank(ShaderNodeDiagram canvas, ShaderNodeDot origin) {
        try {
            Point empty = new Point(canvas.getWidth() - 20, canvas.getHeight() - 20);
            require(SwingUtilities.getDeepestComponentAt(canvas, empty.x, empty.y) == canvas, "Drop location is blank canvas");
            origin.mousePressed(new MouseEvent(origin, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0,
                    3, 3, 1, false, MouseEvent.BUTTON1));
            canvas.finishConnection(origin, new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
                    empty.x, empty.y, 1, false, MouseEvent.BUTTON1));
            Field field = Diagram.class.getDeclaredField("contextMenu");
            field.setAccessible(true);
            return (JPopupMenu) field.get(canvas);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static ShaderNodeDot input(ShaderNodeDiagram canvas, String port) {
        return (ShaderNodeDot) Arrays.stream(canvas.getComponents()).filter(ShaderNodePanel.class::isInstance)
                .map(ShaderNodePanel.class::cast).filter(panel -> "PBRLighting".equals(panel.getName()))
                .findFirst().orElseThrow().getInputConnectPoint(port);
    }

    private static ShaderNodeDot output(ShaderNodeDiagram canvas, String name) {
        return (ShaderNodeDot) Arrays.stream(canvas.getComponents()).filter(ShaderNodePanel.class::isInstance)
                .map(ShaderNodePanel.class::cast).filter(panel -> panel.materialParameterName() != null
                        && panel.materialParameterName().equals(name)).findFirst().orElseThrow().getOutputConnectPoint(name);
    }

    private static Object workflow(String method, Class<?>[] types, Object... arguments) throws Exception {
        Method target = ShaderGraphWorkflowCheck.class.getDeclaredMethod(method, types);
        target.setAccessible(true);
        return target.invoke(null, arguments);
    }

    private static void awaitResult(ShaderAddSearch picker, String prefix) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (true) {
            AtomicReference<Boolean> ready = new AtomicReference<>(false);
            SwingUtilities.invokeAndWait(() -> ready.set(picker.visibleEntries().stream()
                    .anyMatch(entry -> !entry.isHeader() && entry.canActivate() && entry.label.contains(prefix))));
            if (ready.get()) {
                return;
            }
            require(System.nanoTime() < deadline, "Compatible result becomes available: " + prefix);
            Thread.sleep(20);
        }
    }

    private static void activate(ShaderAddSearch picker, String prefix) {
        try {
            Field results = ShaderAddSearch.class.getDeclaredField("results");
            results.setAccessible(true);
            JList<?> list = (JList<?>) results.get(picker);
            var entries = picker.visibleEntries();
            list.setSelectedIndex(entries.indexOf(entries.stream().filter(entry -> entry.label.contains(prefix))
                    .findFirst().orElseThrow()));
            picker.activateSelection();
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void drain() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
