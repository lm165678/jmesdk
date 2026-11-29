/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.editor.nodes.DraggablePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.materialdefinition.MatDefDataObject;
import com.jme3.gde.materialdefinition.MatDefMetaData;
import com.jme3.gde.materialdefinition.fileStructure.TechniqueBlock;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.material.Material;
import com.jme3.scene.Geometry;
import com.jme3.scene.shape.Sphere;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.text.StyledDocument;
import org.netbeans.api.project.Project;
import org.openide.awt.UndoRedo;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.text.CloneableEditorSupport;
import org.openide.text.NbDocument;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Actual NetBeans document + AWT + native shader regression for graph workflows.
 * Arguments are a writable diagnostic directory and the SDK PBR J3MD template.
 * Include current materialeditor classes/resources, NetBeans APIs and exported
 * engine/native runtime dependencies. The frame stays outside the visible desktop.
 *
 * <p>第一步：从模板在临时工程创建全新材质，不读取或修改游戏工程资产。
 * 第二步：检查首次打开、手动布局保存重开、创建 GBuffer、文本撤销与重复创建。
 * 第三步：检查重复参数引用、实际连线替换与一次 Undo/Redo，以及只读源码查看。
 * 第四步：检查常量 Define 和数值转换节点，实际 OpenGL 编译通过且退出码为 0。
 * 第五步：向画布四边拖动，逐次撤销／重做，再从磁盘读取元数据并重开验证所有位置。
 * 本类是独立诊断程序，不构建、安装或启动完整 SDK。</p>
 */
public final class ShaderGraphWorkflowCheck {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(ShaderGraphWorkflowCheck.class.getClassLoader(), new RecordingDialogs()),
                    Lookups.metaInfServices(ShaderGraphWorkflowCheck.class.getClassLoader()));
        }
    }

    public static final class RecordingDialogs extends org.openide.DialogDisplayer {
        static final List<org.openide.NotifyDescriptor> notices = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public Object notify(org.openide.NotifyDescriptor descriptor) {
            notices.add(descriptor);
            return org.openide.NotifyDescriptor.OK_OPTION;
        }

        @Override
        public java.awt.Dialog createDialog(org.openide.DialogDescriptor descriptor) {
            throw new AssertionError("Unexpected blocking workflow dialog: " + descriptor.getMessage());
        }
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] arguments) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            run(Path.of(arguments[0]).toAbsolutePath(), Path.of(arguments[1]).toAbsolutePath());
            System.out.println("SHADER_GRAPH_WORKFLOW_NATIVE_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(Path scratch, Path template) throws Exception {
        Files.createDirectories(scratch);
        Path project = Files.createTempDirectory(scratch, "workflow-project-");
        Files.createDirectory(project.resolve("nbproject"));
        FileUtil.refreshFor(project.toFile());
        FileObject root = FileUtil.toFileObject(FileUtil.normalizeFile(project.toFile()));
        ProjectAssetManager assets = new ProjectAssetManager(root);
        String alias = BuiltinShaderNodeAssets.prepare(assets, root, BuiltinShaderNodeAssets.PBR_DEFINITION);
        String source = Files.readString(template).replace(BuiltinShaderNodeAssets.PBR_DEFINITION, alias);
        Path materialPath = project.resolve("Workflow.j3md");
        Files.writeString(materialPath, source);
        FileUtil.refreshFor(materialPath.toFile());

        SceneApplication app = SceneApplication.getApplication();
        AtomicReference<JFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JFrame window = new JFrame("Isolated shader graph workflow check");
            window.add(app.getMainPanel(), BorderLayout.WEST);
            window.setSize(1400, 850);
            window.setLocation(-10000, -10000);
            window.setVisible(true);
            frame.set(window);
        });
        app.enqueue(() -> null).get(30, TimeUnit.SECONDS);

        MatDefDataObject data = editorData(root, root.getFileObject("Workflow.j3md"), assets);
        EditorCookie cookie = data.getLookup().lookup(EditorCookie.class);
        StyledDocument document = cookie.openDocument();
        MatDefMetaData metadata = data.getLookup().lookup(MatDefMetaData.class);
        require(!metadata.hasStoredProperty("Default/__layoutInitialized"), "Fresh material has no layout marker");
        require(!metadata.hasStoredProperty("Default/WorldParam.WorldViewProjectionMatrix"),
                "Historical template defaults are not authored positions");
        AtomicReference<MatDefEditorlElement> graph = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> graph.set(openGraph(data, frame.get())));
        assertNoOverlaps((ShaderNodeDiagram) graph.get().getDiagram(), "first-open");
        require(metadata.hasStoredProperty("Default/__layoutInitialized"), "First open records initialized layout");
        System.out.println("WORKFLOW_FIRST_OPEN_AUTOLAYOUT_PASS");

        AtomicReference<Map<String, Point>> authored = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
            List<DraggablePanel> panels = panels(canvas);
            DraggablePanel first = panels.getFirst();
            first.setLocation(73, 91);
            graph.get().savePositionToMetaData(((Selectable) first).getKey(), 73, 91);
            DraggablePanel last = panels.getLast();
            last.setLocation(1773, 491);
            graph.get().savePositionToMetaData(((Selectable) last).getKey(), 1773, 491);
            authored.set(positions(canvas));
        });
        metadata.save();
        closeGraphAndFlush(graph.get());
        assertFreshMetadata(data, authored.get());
        SwingUtilities.invokeAndWait(() -> graph.set(openGraph(data, frame.get())));
        AtomicReference<Map<String, Point>> reopened = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> reopened.set(positions((ShaderNodeDiagram) graph.get().getDiagram())));
        require(authored.get().equals(reopened.get()), "Stored authored positions survive reopening exactly");
        System.out.println("WORKFLOW_AUTHORED_LAYOUT_REOPEN_PASS");

        Method history = CloneableEditorSupport.class.getDeclaredMethod("getUndoRedo");
        history.setAccessible(true);
        UndoRedo undo = (UndoRedo) history.invoke(cookie);
        List<String> defineWarnings = new ArrayList<>();
        Handler warnings = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()
                        && record.getMessage() != null
                        && (record.getMessage().contains("Define") || record.getMessage().contains("DEFERRED_GBUFFER"))) {
                    defineWarnings.add(record.getMessage());
                }
            }

            @Override public void flush() {
            }
            @Override public void close() {
            }
        };
        List<String> caretFailures = new java.util.concurrent.CopyOnWriteArrayList<>();
        Handler caretErrors = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getThrown() instanceof javax.swing.text.BadLocationException) {
                    caretFailures.add(record.getThrown().toString());
                }
            }

            @Override public void flush() {
            }
            @Override public void close() {
            }
        };
        Logger caretLogger = Logger.getLogger("org.netbeans.modules.editor.lib2.highlighting.CaretBasedBlockHighlighting");
        caretLogger.addHandler(caretErrors);
        Logger logger = Logger.getLogger("com.jme3.gde.materialdefinition");
        logger.addHandler(warnings);
        try {
            SwingUtilities.invokeAndWait(graph.get()::createPbrGBuffer);
            drainEdt();
            assertGBuffer(data, graph.get(), document);
            assertNoOverlaps((ShaderNodeDiagram) graph.get().getDiagram(), "new-gbuffer");
            String gbufferSource = text(document);
            require(gbufferSource.matches("(?s).*\\n\\s*DEFERRED_GBUFFER\\s*\\n.*"),
                    "Constant define is serialized without an empty mapping");
            require(!gbufferSource.matches("(?s).*DEFERRED_GBUFFER\\s*:.*"), "No empty-colon constant define");
            cookie.saveDocument();
            Files.writeString(scratch.resolve("workflow-document-before-save.txt"), gbufferSource);
            Files.writeString(scratch.resolve("workflow-file-after-save.txt"), Files.readString(materialPath));
            System.out.println("WORKFLOW_SAVED_TEXT expected=" + gbufferSource.length()
                    + " actual=" + Files.readString(materialPath).length()
                    + " normalizedEqual=" + Files.readString(materialPath).replace("\r\n", "\n")
                            .equals(gbufferSource.replace("\r\n", "\n")));
            require(Files.readString(materialPath).replace("\r\n", "\n").equals(gbufferSource.replace("\r\n", "\n")),
                    "Saved J3MD matches the active document apart from NetBeans platform line endings");
            compileGBuffer(app, project);
            System.out.println("WORKFLOW_CREATE_GBUFFER_LAYOUT_DEFINE_GL_PASS");

            int location = text(document).indexOf("DEFERRED_GBUFFER");
            replace(document, location, "DEFERRED_GBUFFER".length(), "DEFERRED_GBUFFER :");
            drainEdt();
            require(data.getEditableFile().isLoaded(), "Legacy empty-colon define loads without parse failure");
            require(!data.getEditableFile().getMatDefStructure().toString()
                    .matches("(?s).*DEFERRED_GBUFFER\\s*:.*"), "Legacy empty-colon define normalizes structurally");
            SwingUtilities.invokeAndWait(undo::undo);
            drainEdt();
            require(text(document).equals(gbufferSource), "Text-edit Undo restores the generated GBuffer document");

            SwingUtilities.invokeAndWait(undo::undo);
            drainEdt();
            require(data.getEditableFile().getMatDefStructure().getTechniques().stream()
                    .noneMatch(technique -> technique.getName().equals("GBuffer")),
                    "One more Undo removes the generated GBuffer technique");
            require(((ShaderNodeDiagram) graph.get().getDiagram()).getCurrentTechniqueName().equals("Default"),
                    "Removing active GBuffer returns the visible graph to Default");
            SwingUtilities.invokeAndWait(graph.get()::createPbrGBuffer);
            drainEdt();
            assertGBuffer(data, graph.get(), document);
            assertNoOverlaps((ShaderNodeDiagram) graph.get().getDiagram(), "readded-gbuffer");
            cookie.saveDocument();
            compileGBuffer(app, project);
            require(defineWarnings.isEmpty(), "No Define warnings through edit/Undo/re-add: " + defineWarnings);
            System.out.println("WORKFLOW_TEXT_UNDO_GBUFFER_READD_PASS");
            verifySharedParameterSearch(data, cookie, document, graph, frame.get(), app, project);
            verifyConnectionUndo(data, document, graph.get(), app);
            verifyPanelBoundaryDrag(data, cookie, document, graph, frame.get());
        } finally {
            logger.removeHandler(warnings);
            SwingUtilities.invokeAndWait(() -> {
                graph.get().componentClosed();
                frame.get().dispose();
            });
            app.stop();
            caretLogger.removeHandler(caretErrors);
        }
        require(caretFailures.isEmpty(), "Viewing and closing shader code emits no invalid caret offsets: " + caretFailures);
        System.out.println("WORKFLOW_SOURCE_CLOSE_CARET_PASS");
    }

    private static void verifySharedParameterSearch(MatDefDataObject data, EditorCookie cookie,
            StyledDocument document, AtomicReference<MatDefEditorlElement> graph, JFrame frame,
            SceneApplication app, Path project) throws Exception {
        AtomicReference<ShaderAddSearch> picker = new AtomicReference<>();
        AtomicReference<Point> insertion = new AtomicReference<>(new Point(1180, 920));
        SwingUtilities.invokeAndWait(() -> {
            TechniqueBlock forward = data.getEditableFile().getMatDefStructure().getTechniques().stream()
                    .filter(technique -> technique.getName().equals("Default")).findFirst().orElseThrow();
            graph.get().switchTechnique(forward);
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
            require(parameterViews(canvas).size() == 1, "Initial BaseColor has one view");
            javax.swing.JPopupMenu popup = new javax.swing.JPopupMenu();
            picker.set(new ShaderAddSearch(canvas, popup, insertion::get, () -> null));
            for (var listener : popup.getPopupMenuListeners()) {
                listener.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(popup));
            }
            picker.get().searchField().setText("BaseColor");
            List<ShaderAddSearch.Entry> entries = picker.get().visibleEntries().stream()
                    .filter(entry -> !entry.isHeader()).toList();
            require(entries.size() == 1 && entries.getFirst().label.contains("reference"),
                    "Existing BaseColor is an explicit repeatable MaterialParam reference result");
            picker.get().activateSelection();
        });
        drainEdt();
        SwingUtilities.invokeAndWait(() -> {
            insertion.set(new Point(1660, 1120));
            picker.get().activateSelection();
        });
        drainEdt();
        AtomicReference<String> removed = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
            List<ShaderNodePanel> views = parameterViews(canvas);
            require(views.size() == 3 && views.stream().map(ShaderNodePanel::getKey).distinct().count() == 3,
                    "Repeated search adds distinct BaseColor visual references");
            require(data.getEditableFile().getMatDefStructure().getMatParams().stream()
                    .filter(parameter -> parameter.getName().equals("BaseColor")).count() == 1,
                    "Search never duplicates the underlying BaseColor definition");
            graph.get().notifyDefaultValueUpdated("BaseColor", "0.25 0.5 0.75 1.0");
            java.awt.Color expected = new java.awt.Color(.25f, .5f, .75f, 1f);
            for (ShaderNodePanel view : parameterViews(canvas)) {
                require(expected.equals(findColor(view).getBackground()), "Shared parameter update reaches every view");
            }
            ShaderNodePanel victim = views.stream().filter(view -> view.parameterReferenceId() != null)
                    .findFirst().orElseThrow();
            removed.set(victim.getKey());
            canvas.removeNode(victim);
            require(parameterViews(canvas).size() == 2, "Deleting one reference preserves the remaining views");
            require(data.getEditableFile().getMatDefStructure().getMatParam("BaseColor") != null,
                    "Deleting a reference preserves the shared parameter");
            ShaderNodePanel canonical = parameterViews(canvas).stream()
                    .filter(view -> view.parameterReferenceId() == null).findFirst().orElseThrow();
            ((javax.swing.JMenuItem) canonical.getComponentPopupMenu().getComponent(0)).doClick(0);
            require(parameterViews(canvas).size() == 3, "Node context Add Parameter Reference remains available");
        });
        drainEdt();
        String shader = app.enqueue(() -> data.getEditableFile().getShaderCode("GLSL150",
                com.jme3.shader.Shader.ShaderType.Fragment)).get(30, TimeUnit.SECONDS);
        long uniforms = java.util.regex.Pattern.compile("(?m)^\\s*uniform\\s+vec4\\s+m_BaseColor\\s*;")
                .matcher(shader).results().count();
        require(uniforms == 1, "Generated native GLSL has one shared BaseColor uniform, got " + uniforms);
        AtomicReference<Map<String, Point>> saved = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> saved.set(positions((ShaderNodeDiagram) graph.get().getDiagram())));
        MatDefMetaData metadata = data.getLookup().lookup(MatDefMetaData.class);
        metadata.save();
        cookie.saveDocument();
        closeGraphAndFlush(graph.get());
        assertFreshMetadata(data, saved.get());
        SwingUtilities.invokeAndWait(() -> {
            graph.set(openGraph(data, frame));
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
            require(parameterViews(canvas).size() == 3, "Shared reference views survive metadata save/reopen");
            require(saved.get().equals(positions(canvas)), "Reference positions survive save/reopen exactly");
            require(parameterViews(canvas).stream().noneMatch(view -> view.getKey().equals(removed.get())),
                    "Deleted visual reference does not return after reopen");
            java.awt.Color expected = new java.awt.Color(.25f, .5f, .75f, 1f);
            for (ShaderNodePanel view : parameterViews(canvas)) {
                require(expected.equals(findColor(view).getBackground()), "Saved shared default reaches all reopened views");
            }
            require(data.getEditableFile().getMatDefStructure().getMatParams().stream()
                    .filter(parameter -> parameter.getName().equals("BaseColor")).count() == 1,
                    "Reopening retains one BaseColor material parameter");
        });
        compileGBuffer(app, project);
        System.out.println("WORKFLOW_SEARCH_SHARED_BASECOLOR_REFERENCES_PASS");
    }

    private static List<ShaderNodePanel> parameterViews(ShaderNodeDiagram canvas) {
        return panels(canvas).stream().filter(ShaderNodePanel.class::isInstance).map(ShaderNodePanel.class::cast)
                .filter(panel -> "BaseColor".equals(panel.materialParameterName())).toList();
    }

    private static void verifyPanelBoundaryDrag(MatDefDataObject data, EditorCookie cookie,
            StyledDocument document, AtomicReference<MatDefEditorlElement> graph, JFrame frame) throws Exception {
        String shaderSource = text(document);
        for (String edge : List.of("left", "top", "right", "bottom")) {
            AtomicReference<Map<String, Point>> before = new AtomicReference<>();
            AtomicReference<Map<String, Point>> after = new AtomicReference<>();
            AtomicReference<String> beforeReaders = new AtomicReference<>();
            AtomicReference<String> afterReaders = new AtomicReference<>();
            AtomicReference<String> parameters = new AtomicReference<>();
            AtomicReference<String> movedKey = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
                ShaderGraphZoom.scrollTo(canvas, new Point());
                canvas.getSelectedItems().clear();
                DraggablePanel panel;
                int dx = 0;
                int dy = 0;
                if (edge.equals("left")) {
                    panel = parameterViews(canvas).stream().filter(view -> view.parameterReferenceId() != null)
                            .findFirst().orElseThrow();
                    dx = -panel.getX() - 240;
                } else if (edge.equals("top")) {
                    panel = panels(canvas).stream()
                            .filter(item -> ((Selectable) item).getKey().startsWith("InterpolatorReader."))
                            .findFirst().orElseThrow();
                    dy = -panel.getY() - 240;
                } else if (edge.equals("right")) {
                    panel = node(canvas, "PBRLighting", null);
                    dx = canvas.getPreferredSize().width + 240 - panel.getX();
                } else {
                    panel = panels(canvas).stream().filter(item -> ((Selectable) item).getKey().equals("FSOutput"))
                            .findFirst().orElseThrow();
                    dy = canvas.getPreferredSize().height + 240 - panel.getY();
                }
                movedKey.set(((Selectable) panel).getKey());
                before.set(positions(canvas));
                beforeReaders.set(canvas.interpolatorLayout());
                parameters.set(canvas.parameterLayout());
                require(parameters.get().equals(data.getLookup().lookup(MatDefMetaData.class).getProperty(
                        canvas.getCurrentTechniqueName() + "/__parameterReferences", "")),
                        edge + " metadata already contains all current parameter references");
                int oldWidth = canvas.getPreferredSize().width;
                int oldHeight = canvas.getPreferredSize().height;
                dragPanel(panel, dx, dy);
                after.set(positions(canvas));
                afterReaders.set(canvas.interpolatorLayout());
                require(!before.get().equals(after.get()), edge + " boundary drag moves the graph");
                require(after.get().values().stream().allMatch(point -> point.x >= 0 && point.y >= 0),
                        edge + " origin insertion keeps every stored coordinate valid");
                Point old = before.get().get(movedKey.get());
                Point now = after.get().get(movedKey.get());
                if (edge.equals("right")) {
                    require(now.x > oldWidth && canvas.getPreferredSize().width > now.x,
                            "Right drag expands canvas beyond its previous extent");
                } else if (edge.equals("bottom")) {
                    require(now.y > oldHeight && canvas.getPreferredSize().height > now.y,
                            "Bottom drag expands canvas beyond its previous extent");
                } else {
                    String other = before.get().keySet().stream().filter(key -> !key.equals(movedKey.get()))
                            .findFirst().orElseThrow();
                    Point otherBefore = before.get().get(other);
                    Point otherAfter = after.get().get(other);
                    int rebase = edge.equals("left") ? otherAfter.x - otherBefore.x : otherAfter.y - otherBefore.y;
                    require(rebase > 0, edge + " drag inserts space before the origin");
                    require(edge.equals("left") ? now.x - old.x == dx + rebase : now.y - old.y == dy + rebase,
                            edge + " selected panel moves through the original origin without clamping");
                }
                assertStoredPositions(data, canvas, after.get(), edge + " after drag");
                require(parameters.get().equals(canvas.parameterLayout()), "Dragging preserves reference identities/bindings");
                graph.get().getUndoRedo().undo();
            });
            drainEdt();
            SwingUtilities.invokeAndWait(() -> {
                ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
                require(before.get().equals(positions(canvas)), edge + " one Undo restores every node position");
                require(beforeReaders.get().equals(canvas.interpolatorLayout()),
                        edge + " one Undo restores interpolator-reader position metadata");
                require(parameters.get().equals(canvas.parameterLayout()), edge + " Undo preserves parameter references");
                assertStoredPositions(data, canvas, before.get(), edge + " after Undo");
                graph.get().getUndoRedo().redo();
            });
            drainEdt();
            SwingUtilities.invokeAndWait(() -> {
                ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
                require(after.get().equals(positions(canvas)), edge + " one Redo restores every node position");
                require(afterReaders.get().equals(canvas.interpolatorLayout()),
                        edge + " one Redo restores interpolator-reader metadata");
                assertStoredPositions(data, canvas, after.get(), edge + " after Redo");
            });
            require(shaderSource.equals(text(document)), edge + " layout-only drag leaves J3MD source unchanged");
            MatDefMetaData metadata = data.getLookup().lookup(MatDefMetaData.class);
            metadata.save();
            cookie.saveDocument();
            closeGraphAndFlush(graph.get());
            assertFreshMetadata(data, after.get());
            SwingUtilities.invokeAndWait(() -> {
                graph.set(openGraph(data, frame));
                ShaderNodeDiagram canvas = (ShaderNodeDiagram) graph.get().getDiagram();
                Map<String, Point> actual = positions(canvas);
                require(after.get().equals(actual), edge + " save/reopen preserves every position exactly; differences="
                        + after.get().entrySet().stream().filter(entry -> !entry.getValue().equals(actual.get(entry.getKey())))
                                .map(entry -> entry.getKey() + " expected=" + entry.getValue() + " actual=" + actual.get(entry.getKey()))
                                .toList() + "; extraKeys=" + actual.keySet().stream().filter(key -> !after.get().containsKey(key)).toList());
                require(afterReaders.get().equals(canvas.interpolatorLayout()),
                        edge + " save/reopen preserves reader identities, channels and positions");
                require(parameters.get().equals(canvas.parameterLayout()),
                        edge + " save/reopen preserves all shared parameter references");
            });
            require(shaderSource.equals(text(document)), edge + " reopening does not modify shader source");
            System.out.println("WORKFLOW_BOUNDARY_DRAG_UNDO_REOPEN_PASS edge=" + edge + " nodes=" + after.get().size());
        }
    }

    private static void assertStoredPositions(MatDefDataObject data, ShaderNodeDiagram canvas,
            Map<String, Point> expected, String phase) {
        MatDefMetaData metadata = data.getLookup().lookup(MatDefMetaData.class);
        expected.forEach((key, point) -> {
            String stored = metadata.getProperty(canvas.getCurrentTechniqueName() + "/" + key, null);
            require((point.x + "," + point.y).equals(stored), phase + " stored position differs for " + key + ": " + stored);
        });
    }

    private static void assertFreshMetadata(MatDefDataObject data, Map<String, Point> expected) {
        MatDefMetaData active = data.getLookup().lookup(MatDefMetaData.class);
        MatDefMetaData disk = new MatDefMetaData(data);
        expected.forEach((key, point) -> {
            String metadataKey = "Default/" + key;
            if (active.hasStoredProperty(metadataKey)) {
                String stored = disk.getProperty(metadataKey, null);
                require((point.x + "," + point.y).equals(stored),
                        "Fresh disk reader preserves " + key + " at " + point + ", got " + stored);
            } else {
                require(!disk.hasStoredProperty(metadataKey),
                        "Fresh disk reader preserves the lack of an authored position for " + key);
            }
        });
        for (String key : List.of("Default/__interpolators", "Default/__parameterReferences")) {
            require(active.getProperty(key, "").equals(disk.getProperty(key, "")),
                    "Fresh disk reader preserves layout encoding " + key);
        }
        // DataObject's file-change listener owns its original metadata instance.
        // Inspect a fresh reader without replacing that lifecycle-owned lookup item.
    }

    private static void dragPanel(DraggablePanel panel, int dx, int dy) {
        long now = System.currentTimeMillis();
        Point screen = panel.getLocationOnScreen();
        screen.translate(35, 8);
        panel.dispatchEvent(new java.awt.event.MouseEvent(panel, java.awt.event.MouseEvent.MOUSE_PRESSED,
                now, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 35, 8, screen.x, screen.y,
                1, false, java.awt.event.MouseEvent.BUTTON1));
        panel.dispatchEvent(new java.awt.event.MouseEvent(panel, java.awt.event.MouseEvent.MOUSE_DRAGGED,
                now + 1, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 35 + dx, 8 + dy,
                screen.x + dx, screen.y + dy, 0, false, java.awt.event.MouseEvent.BUTTON1));
        panel.dispatchEvent(new java.awt.event.MouseEvent(panel, java.awt.event.MouseEvent.MOUSE_RELEASED,
                now + 2, 0, 35 + dx, 8 + dy, screen.x + dx, screen.y + dy,
                1, false, java.awt.event.MouseEvent.BUTTON1));
    }

    private static void verifyConnectionUndo(MatDefDataObject data, StyledDocument document,
            MatDefEditorlElement editor, SceneApplication app) throws Exception {
        String before = text(document);
        String beforeParameters = ((ShaderNodeDiagram) editor.getDiagram()).parameterLayout();
        String beforeInterpolators = ((ShaderNodeDiagram) editor.getDiagram()).interpolatorLayout();
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) editor.getDiagram();
            ShaderNodePanel source = node(canvas, "MatParam", "Metallic");
            ShaderNodeDot output = (ShaderNodeDot) source.getOutputConnectPoint("Metallic");
            ShaderNodeDot target = input(canvas, "roughness");
            require(output.canConnect(target), "Same-type replacement wire is supported");
            drag(output, target);
        });
        drainEdt();
        String after = text(document);
        require(!before.equals(after) && after.contains("roughness = MatParam.Metallic"),
                "Valid replacement appears in the live J3MD");
        assertWire((ShaderNodeDiagram) editor.getDiagram(), "roughness", "Metallic");
        SwingUtilities.invokeAndWait(() -> {
            require(editor.getUndoRedo().canUndo(), "Main editor exposes connection Undo");
            editor.getUndoRedo().undo();
        });
        drainEdt();
        require(before.equals(text(document)), "One Undo restores the exact pre-connection J3MD");
        require(beforeParameters.equals(((ShaderNodeDiagram) editor.getDiagram()).parameterLayout()),
                "One Undo restores parameter-view bindings");
        require(beforeInterpolators.equals(((ShaderNodeDiagram) editor.getDiagram()).interpolatorLayout()),
                "One Undo restores interpolation metadata");
        assertWire((ShaderNodeDiagram) editor.getDiagram(), "roughness", "Roughness");
        SwingUtilities.invokeAndWait(() -> editor.getUndoRedo().redo());
        drainEdt();
        require(after.equals(text(document)), "One Redo restores the exact replacement J3MD");
        assertWire((ShaderNodeDiagram) editor.getDiagram(), "roughness", "Metallic");

        SwingUtilities.invokeAndWait(() -> {
            ShaderNodePanel pbr = node((ShaderNodeDiagram) editor.getDiagram(), "PBRLighting", null);
            editor.showShaderEditor(pbr.getName(), pbr.getType(), pbr.filePaths);
            List<javax.swing.JEditorPane> panes = descendants(editor.getShaderEditor()).stream()
                    .filter(javax.swing.JEditorPane.class::isInstance).map(javax.swing.JEditorPane.class::cast).toList();
            require(!panes.isEmpty() && panes.stream().noneMatch(javax.swing.JEditorPane::isEditable),
                    "Viewing builtin node code remains readonly");
            require(editor.getUndoRedo().canUndo(), "Viewing builtin code preserves main graph Undo history");
            editor.getUndoRedo().undo();
        });
        drainEdt();
        require(before.equals(text(document)), "Main Undo still works after viewing builtin code");
        assertWire((ShaderNodeDiagram) editor.getDiagram(), "roughness", "Roughness");
        SwingUtilities.invokeAndWait(() -> editor.getUndoRedo().redo());
        drainEdt();
        require(after.equals(text(document)), "Main Redo still works after viewing builtin code");
        assertWire((ShaderNodeDiagram) editor.getDiagram(), "roughness", "Metallic");

        SwingUtilities.invokeAndWait(() -> editor.getUndoRedo().undo());
        drainEdt();
        int notices = RecordingDialogs.notices.size();
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) editor.getDiagram();
            ShaderNodePanel matrix = node(canvas, "WorldParam", "WorldMatrix");
            ShaderNodeDot output = (ShaderNodeDot) matrix.getOutputConnectPoint("WorldMatrix");
            ShaderNodeDot target = input(canvas, "roughness");
            require(!output.canConnect(target), "Matrix-to-float connection remains incompatible");
            drag(output, target);
        });
        drainEdt();
        require(before.equals(text(document)), "Rejected connection leaves the document unchanged");
        require(RecordingDialogs.notices.size() == notices + 1, "Rejected connection reports one diagnostic");
        SwingUtilities.invokeAndWait(() -> {
            require(editor.getUndoRedo().canRedo(), "Rejected connection preserves pending Redo");
            editor.getUndoRedo().redo();
        });
        drainEdt();
        require(after.equals(text(document)), "Redo remains valid after a rejected connection");
        assertWire((ShaderNodeDiagram) editor.getDiagram(), "roughness", "Metallic");
        app.enqueue(() -> {
            data.getEditableFile().getShaderCode("GLSL150", com.jme3.shader.Shader.ShaderType.Fragment);
            return null;
        }).get(30, TimeUnit.SECONDS);
        System.out.println("WORKFLOW_CONNECTION_MAIN_UNDO_READONLY_REJECT_PASS");
        verifyNumericConnectionUndo(data, document, editor, app);
    }

    private static void verifyNumericConnectionUndo(MatDefDataObject data, StyledDocument document,
            MatDefEditorlElement editor, SceneApplication app) throws Exception {
        String before = text(document);
        int panelCount = panels((ShaderNodeDiagram) editor.getDiagram()).size();
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) editor.getDiagram();
            ShaderNodeDot source = (ShaderNodeDot) node(canvas, "MatParam", "Metallic").getOutputConnectPoint("Metallic");
            ShaderNodeDot target = input(canvas, "baseColor");
            require(source.canConnect(target), "Float-to-vec4 user connection is supported by explicit conversion");
            drag(source, target);
        });
        drainEdt();
        String after = text(document);
        require(after.contains("ConvertFloatToVec4"), "Numeric conversion is a visible saved shader node");
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) editor.getDiagram();
            require(panels(canvas).size() == panelCount + 1, "One conversion node is added");
            ShaderNodeDot target = input(canvas, "baseColor");
            require(target.getConnection() != null && target.getConnection().getStart().getType().equals("vec4"),
                    "PBR baseColor receives the converted vec4 output");
            ShaderNodePanel conversion = (ShaderNodePanel) target.getConnection().getStart().getNode();
            ShaderNodeDot value = (ShaderNodeDot) conversion.getInputConnectPoint("value");
            require(value.getConnection() != null && value.getConnection().getStart().getText().equals("Metallic"),
                    "The conversion consumes the selected material scalar");
        });
        SwingUtilities.invokeAndWait(() -> editor.getUndoRedo().undo());
        drainEdt();
        require(before.equals(text(document)), "One Undo removes the conversion and restores the previous mapping");
        require(panels((ShaderNodeDiagram) editor.getDiagram()).size() == panelCount,
                "Undo removes the conversion view");
        assertWire((ShaderNodeDiagram) editor.getDiagram(), "baseColor", "BaseColor");
        SwingUtilities.invokeAndWait(() -> editor.getUndoRedo().redo());
        drainEdt();
        require(after.equals(text(document)), "One Redo restores the conversion document");
        data.getLookup().lookup(EditorCookie.class).saveDocument();
        Path project = FileUtil.toFile(editor.getAssetManager().getAssetFolder()).toPath();
        app.enqueue(() -> {
            DesktopAssetManager runtime = new DesktopAssetManager(true);
            runtime.registerLocator(project.toString(), FileLocator.class);
            Material material = new Material(runtime, "Workflow.j3md");
            Geometry mesh = new Geometry("workflow-conversion-compile", new Sphere(12, 12, 1));
            mesh.setMaterial(material);
            material.selectTechnique("Default", app.getRenderManager());
            material.preload(app.getRenderManager(), mesh);
            return null;
        }).get(30, TimeUnit.SECONDS);
        System.out.println("WORKFLOW_NUMERIC_ADAPTER_UNDO_NATIVE_GLSL_PASS");
    }

    private static List<Component> descendants(java.awt.Container parent) {
        List<Component> result = new ArrayList<>();
        for (Component child : parent.getComponents()) {
            result.add(child);
            if (child instanceof java.awt.Container nested) {
                result.addAll(descendants(nested));
            }
        }
        return result;
    }

    private static ShaderNodePanel node(ShaderNodeDiagram canvas, String nodeName, String parameter) {
        return panels(canvas).stream().filter(ShaderNodePanel.class::isInstance).map(ShaderNodePanel.class::cast)
                .filter(panel -> parameter == null ? panel.getName().equals(nodeName)
                        : panel.getName().equals(nodeName) && panel.getOutputConnectPoint(parameter) != null)
                .findFirst().orElseThrow();
    }

    private static ShaderNodeDot input(ShaderNodeDiagram canvas, String port) {
        return (ShaderNodeDot) node(canvas, "PBRLighting", null).getInputConnectPoint(port);
    }

    private static void assertWire(ShaderNodeDiagram canvas, String port, String parameter) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDot target = input(canvas, port);
            require(target.getConnection() != null && target.getConnection().getStart().getText().equals(parameter),
                    "Visible wire uses " + parameter + " for " + port);
            long wires = Arrays.stream(canvas.getComponents()).filter(com.jme3.gde.core.editor.nodes.Connection.class::isInstance)
                    .map(com.jme3.gde.core.editor.nodes.Connection.class::cast)
                    .filter(connection -> connection.getEnd() == target).count();
            require(wires == 1, "An input has exactly one visible wire, got " + wires);
        });
    }

    private static void drag(ShaderNodeDot source, ShaderNodeDot target) {
        Point drop = SwingUtilities.convertPoint(target, new Point(target.getWidth() / 2, target.getHeight() / 2), source);
        source.dispatchEvent(new java.awt.event.MouseEvent(source, java.awt.event.MouseEvent.MOUSE_PRESSED,
                1, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 2, 2, 100, 100, 1, false, java.awt.event.MouseEvent.BUTTON1));
        source.dispatchEvent(new java.awt.event.MouseEvent(source, java.awt.event.MouseEvent.MOUSE_RELEASED,
                2, 0, drop.x, drop.y, 100, 100, 1, false, java.awt.event.MouseEvent.BUTTON1));
    }

    private static com.jme3.gde.materialdefinition.editor.previews.ColorPreview findColor(java.awt.Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof com.jme3.gde.materialdefinition.editor.previews.ColorPreview preview) {
                return preview;
            }
            if (child instanceof java.awt.Container nested) {
                var match = findColor(nested);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private static void replace(StyledDocument document, int offset, int count, String value) throws Exception {
        require(offset >= 0, "Text edit location exists");
        SwingUtilities.invokeAndWait(() -> {
            try {
                NbDocument.runAtomicAsUser(document, () -> {
                    try {
                        document.remove(offset, count);
                        document.insertString(offset, value, null);
                    } catch (javax.swing.text.BadLocationException failure) {
                        throw new IllegalStateException(failure);
                    }
                });
            } catch (javax.swing.text.BadLocationException failure) {
                throw new IllegalStateException(failure);
            }
        });
    }

    private static void drainEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static void closeGraphAndFlush(MatDefEditorlElement graph) throws Exception {
        SwingUtilities.invokeAndWait(graph::componentClosed);
        // Finish the editor's asynchronous close-save before checking a fresh
        // disk reader and reopening the graph with its lifecycle-owned metadata.
        java.lang.reflect.Field field = MatDefEditorlElement.class.getDeclaredField("metadataSave");
        field.setAccessible(true);
        require(((org.openide.util.RequestProcessor.Task) field.get(graph)).waitFinished(10000),
                "Previous editor metadata close-save finishes before constructing a fresh metadata reader");
    }

    private static String text(StyledDocument document) throws Exception {
        return document.getText(0, document.getLength());
    }

    private static MatDefEditorlElement openGraph(MatDefDataObject data, JFrame frame) {
        MatDefDataObject.createEditor(data.getLookup());
        MatDefEditorlElement graph = new MatDefEditorlElement(data.getLookup());
        for (Component child : frame.getContentPane().getComponents()) {
            if (child instanceof MatDefEditorlElement) {
                frame.remove(child);
            }
        }
        frame.add(graph, BorderLayout.CENTER);
        graph.componentOpened();
        graph.componentShowing();
        frame.validate();
        return graph;
    }

    private static List<DraggablePanel> panels(ShaderNodeDiagram canvas) {
        return Arrays.stream(canvas.getComponents())
                .filter(component -> component instanceof ShaderNodePanel || component instanceof ShaderOutputPanel)
                .map(DraggablePanel.class::cast).toList();
    }

    private static Map<String, Point> positions(ShaderNodeDiagram canvas) {
        Map<String, Point> positions = new LinkedHashMap<>();
        for (DraggablePanel panel : panels(canvas)) {
            positions.put(((Selectable) panel).getKey(), panel.getLocation());
        }
        return positions;
    }

    private static void assertNoOverlaps(ShaderNodeDiagram canvas, String phase) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<DraggablePanel> panels = panels(canvas);
            require(panels.size() >= 8, "Actual material graph has its source and stage nodes");
            for (int first = 0; first < panels.size(); first++) {
                Rectangle a = panels.get(first).getBounds();
                for (int second = first + 1; second < panels.size(); second++) {
                    require(!a.intersects(panels.get(second).getBounds()),
                            phase + " overlapping " + ((Selectable) panels.get(first)).getKey() + " and "
                                    + ((Selectable) panels.get(second)).getKey());
                }
            }
            System.out.println("WORKFLOW_LAYOUT " + phase + " panels=" + panels.size());
        });
    }

    private static void assertGBuffer(MatDefDataObject data, MatDefEditorlElement editor,
            StyledDocument document) throws Exception {
        require(data.getEditableFile().isLoaded(), "The current document is parsed");
        List<TechniqueBlock> techniques = data.getEditableFile().getMatDefStructure().getTechniques();
        require(techniques.stream().filter(technique -> technique.getName().equals("GBuffer")).count() == 1,
                "Exactly one GBuffer technique exists");
        require(((ShaderNodeDiagram) editor.getDiagram()).getCurrentTechniqueName().equals("GBuffer"),
                "Created GBuffer is selected");
        require(text(document).contains("Technique GBuffer"), "Generated technique is in the live NetBeans document");
    }

    private static void compileGBuffer(SceneApplication app, Path project) throws Exception {
        app.enqueue(() -> {
            DesktopAssetManager runtime = new DesktopAssetManager(true);
            runtime.registerLocator(project.toString(), FileLocator.class);
            Material material = new Material(runtime, "Workflow.j3md");
            Geometry mesh = new Geometry("workflow-gbuffer-compile", new Sphere(12, 12, 1));
            mesh.setMaterial(material);
            material.selectTechnique("GBuffer", app.getRenderManager());
            material.preload(app.getRenderManager(), mesh);
            return null;
        }).get(30, TimeUnit.SECONDS);
    }

    private static MatDefDataObject editorData(FileObject root, FileObject file,
            ProjectAssetManager assets) throws Exception {
        MatDefDataObject data = (MatDefDataObject) DataObject.find(file);
        data.getLookupContents().add(assets);
        for (Project detected : List.copyOf(data.getLookup().lookupAll(Project.class))) {
            data.getLookupContents().remove(detected);
        }
        data.getLookupContents().add(new Project() {
            @Override public FileObject getProjectDirectory() {
                return root;
            }
            @Override public Lookup getLookup() {
                return Lookups.fixed(assets);
            }
        });
        return data;
    }
}

