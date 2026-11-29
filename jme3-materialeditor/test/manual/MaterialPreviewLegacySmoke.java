/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 * * Redistributions of source code must retain the above copyright
 *   notice, this list of conditions and the following disclaimer.
 *
 * * Redistributions in binary form must reproduce the above copyright
 *   notice, this list of conditions and the following disclaimer in the
 *   documentation and/or other materials provided with the distribution.
 *
 * * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *   may be used to endorse or promote products derived from this software
 *   without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 * TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 * PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.editor.icons.Icons;
import com.jme3.gde.core.editor.nodes.Connection;
import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.materialdefinition.EditableMatDefFile;
import com.jme3.gde.materialdefinition.MatDefDataObject;
import com.jme3.gde.materialdefinition.MatDefMetaData;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.material.Material;
import com.jme3.material.Technique;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Quad;
import com.jme3.shader.Shader;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.text.StyledDocument;
import org.netbeans.api.project.Project;
import org.openide.awt.UndoRedo;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.text.CloneableEditorSupport;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Native AWT regression. Pass a legacy PBR .j3md, a writable scratch directory and optionally
 * the graph fixtures produced by ShaderNodeGraphTest for the shared-reference check.
 * Compile ShaderGraphLivePaintCheck.java alongside this class and add the JVM
 * option {@code -Dshader.zoom.live=true} to verify native Shift+wheel repaint,
 * scrolled child thumbnails/text/caret and outside-canvas controls. This opt-in
 * check briefly shows an isolated AWT window and requires an unobstructed desktop;
 * wheel events target that window, and Robot only captures pixels. The default
 * remains the offscreen preview/persistence check. */
public final class MaterialPreviewLegacySmoke {

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(MaterialPreviewLegacySmoke.class.getClassLoader()),
                    Lookups.metaInfServices(MaterialPreviewLegacySmoke.class.getClassLoader()));
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            Path graphs = args.length > 2 ? Path.of(args[2]).toAbsolutePath() : null;
            run(Path.of(args[0]).toAbsolutePath(), Path.of(args[1]).toAbsolutePath(), graphs);
            System.out.println("MATERIAL_PREVIEW_LEGACY_MIGRATION_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(Path authored, Path scratch, Path graphs) throws Exception {
        Files.createDirectories(scratch);
        Path project = Files.createTempDirectory(scratch, "material-");
        Path material = project.resolve("MatDefs/TestMatDef2.j3md");
        Files.createDirectories(material.getParent());
        Files.createDirectory(project.resolve("nbproject"));
        String sample = Files.readString(authored);
        String documentaryReference = "// Keep authored comments: Definition : PBRLighting : "
                + BuiltinShaderNodeAssets.PBR_DEFINITION + "\n";
        Files.writeString(material, documentaryReference + sample);
        byte[] originalBytes = Files.readAllBytes(material);
        FileUtil.refreshFor(project.toFile());
        FileObject assetRoot = FileUtil.toFileObject(FileUtil.normalizeFile(project.toFile()));
        require(assetRoot != null && !assetRoot.getPath().isBlank(), "Physical assets root");
        FileObject file = assetRoot.getFileObject("MatDefs/TestMatDef2.j3md");
        ProjectAssetManager assets = new ProjectAssetManager(assetRoot);
        SceneApplication app = SceneApplication.getApplication();

        AtomicReference<MatPanel> panel = new AtomicReference<>();
        AtomicReference<JFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JFrame window = new JFrame("Material graph preview verification");
            window.add(app.getMainPanel(), BorderLayout.CENTER);
            MatPanel graphPreview = new MatPanel();
            window.add(graphPreview, BorderLayout.EAST);
            window.setSize(480, 350);
            if (Boolean.getBoolean("shader.zoom.live")) {
                window.setLocation(80, 80);
                window.setAlwaysOnTop(true);
            } else {
                window.setLocation(-10000, -10000);
            }
            window.setVisible(true);
            panel.set(graphPreview);
            frame.set(window);
        });
        app.enqueue(() -> null).get(30, TimeUnit.SECONDS);

        MatDefDataObject data = editorData(assetRoot, file, assets);
        EditorCookie cookie = data.getLookup().lookup(EditorCookie.class);
        var doc = cookie.openDocument();
        String original = doc.getText(0, doc.getLength());
        EditableMatDefFile editable = data.getEditableFile();
        require(editable.isLoaded(), "Editor must parse the original material before rendering");
        require(!data.isModified(), "The normal text/navigator open must not migrate material source");
        JLabel label = Arrays.stream(panel.get().getComponents()).filter(JLabel.class::isInstance)
                .map(JLabel.class::cast).findFirst().orElseThrow();
        Icon baseline = preview(panel.get(), label, data.getLookup().lookup(Material.class));
        System.out.println("LEGACY_PBR_BASELINE_RED_X=" + (baseline == Icons.error));

        SwingUtilities.invokeAndWait(() -> editable.loadForGraph(data.getLookup()));
        String migrated = doc.getText(0, doc.getLength());
        require(migrated.contains("Shaders/ShaderNodeBuiltins/"), "Portable alias in document");
        require(migrated.startsWith(documentaryReference), "Preserve commented original asset reference");
        String alias = editable.getMatDefStructure().getTechniques().getFirst().getShaderNodes().stream()
                .filter(node -> node.getDefinition().getPath().startsWith("Shaders/ShaderNodeBuiltins/"))
                .findFirst().orElseThrow().getDefinition().getPath();
        require(migrated.replace(alias, BuiltinShaderNodeAssets.PBR_DEFINITION).equals(original),
                "Only the legacy definition path changes");
        require(data.isModified(), "The migration must use normal Save lifecycle");
        require(Arrays.equals(originalBytes, Files.readAllBytes(material)), "The on-disk J3MD has not been written");

        String shader = app.enqueue(() -> editable.getShaderCode("GLSL150", Shader.ShaderType.Fragment))
                .get(30, TimeUnit.SECONDS);
        require(shader.contains("PBRLighting_outColor") && !shader.contains("shNativeIrradiance"), "Portable preview shader");
        Icon repaired = preview(panel.get(), label, data.getLookup().lookup(Material.class));
        require(repaired != Icons.error && repaired.getIconWidth() == 100, "Actual MatPanel rendered a 100px material preview");
        BufferedImage image = new BufferedImage(repaired.getIconWidth(), repaired.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            repaired.paintIcon(label, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        requireLitSphere(image);
        ImageIO.write(image, "png", scratch.resolve("repaired-preview.png").toFile());

        Method history = CloneableEditorSupport.class.getDeclaredMethod("getUndoRedo");
        history.setAccessible(true);
        UndoRedo undoRedo = (UndoRedo) history.invoke(cookie);
        SwingUtilities.invokeAndWait(undoRedo::undo);
        require(original.equals(doc.getText(0, doc.getLength())), "One undo restores complete source");
        SwingUtilities.invokeAndWait(() -> {
            editable.load(data.getLookup());
            editable.loadForGraph(data.getLookup());
        });
        require(original.equals(doc.getText(0, doc.getLength())), "Reload respects undo and does not migrate again");
        SwingUtilities.invokeAndWait(undoRedo::redo);
        require(migrated.equals(doc.getText(0, doc.getLength())), "Redo restores portable reference");
        cookie.saveDocument();
        require(Files.readString(material).contains("Shaders/ShaderNodeBuiltins/"), "Normal save publishes runtime dependency");
        Material persisted = new Material(new ProjectAssetManager(assetRoot), "MatDefs/TestMatDef2.j3md");
        Icon afterSave = preview(panel.get(), label, persisted);
        require(afterSave != Icons.error && afterSave.getIconWidth() == 100, "Fresh asset manager renders saved document");
        captureGraph(data, app, frame.get(), scratch, doc, undoRedo);
        if (graphs != null) {
            verifySharedReferences(app, graphs, scratch);
        }
        SwingUtilities.invokeAndWait(() -> {
            panel.get().cleanup();
            frame.get().dispose();
        });
        app.stop();
    }

    private static MatDefDataObject editorData(FileObject assetRoot, FileObject file,
            ProjectAssetManager assets) throws Exception {
        MatDefDataObject data = (MatDefDataObject) DataObject.find(file);
        data.getLookupContents().add(assets);
        for (Project detected : List.copyOf(data.getLookup().lookupAll(Project.class))) {
            data.getLookupContents().remove(detected);
        }
        data.getLookupContents().add(new Project() {
            @Override
            public FileObject getProjectDirectory() {
                return assetRoot;
            }

            @Override
            public Lookup getLookup() {
                return Lookups.fixed(assets);
            }
        });
        return data;
    }

    private static void verifySharedReferences(SceneApplication app, Path graphs, Path scratch) throws Exception {
        String graphName = "ComplexGraph-11.j3md";
        Path project = Files.createTempDirectory(scratch, "shared-references-");
        Files.createDirectory(project.resolve("nbproject"));
        for (String name : List.of(graphName, "GraphFixtures.j3sn", "Clip.vert", "Attributes.vert", "Copy.frag",
                "Step.frag", "ScaleQuarter.frag", "ScaleHalf.frag", "Average.frag", "ColorOutput.frag")) {
            Files.copy(graphs.resolve(name), project.resolve(name));
        }
        FileUtil.refreshFor(project.toFile());
        FileObject assetRoot = FileUtil.toFileObject(FileUtil.normalizeFile(project.toFile()));
        ProjectAssetManager assets = new ProjectAssetManager(assetRoot);
        BufferedImage baseline = renderGraph(app, new Material(assets, graphName));
        require(baseline.getRGB(5, 7) != baseline.getRGB(17, 22), "Shuffled graph has varying pixel values");

        MatDefDataObject data = editorData(assetRoot, assetRoot.getFileObject(graphName), assets);
        AtomicReference<MatDefEditorlElement> editor = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            MatDefDataObject.createEditor(data.getLookup());
            MatDefEditorlElement visual = new MatDefEditorlElement(data.getLookup());
            visual.componentOpened();
            editor.set(visual);
        });
        ShaderNodeDiagram canvas = all(editor.get()).filter(ShaderNodeDiagram.class::isInstance)
                .map(ShaderNodeDiagram.class::cast).findFirst().orElseThrow();
        MatDefMetaData metadata = data.getLookup().lookup(MatDefMetaData.class);
        AtomicReference<String> gainCopyKey = new AtomicReference<>();
        AtomicReference<List<String>> selectedReaders = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodePanel canonical = findParameterView(canvas, "MatParam.SharedGain");
            canvas.duplicateParameterView(canonical, new Point(480, 520));
            ShaderNodePanel copy = all(canvas).filter(ShaderNodePanel.class::isInstance)
                    .map(ShaderNodePanel.class::cast).filter(node -> node.getKey().startsWith("MatParam.SharedGain/ref/"))
                    .findFirst().orElseThrow();
            gainCopyKey.set(copy.getKey());
            require(copy.getName().equals(canonical.getName()), "Parameter copies share the native namespace");
            rewire(canvas, (ShaderNodeDot) copy.getOutputConnectPoint("SharedGain"), input(canvas, "FRight", "gain"));

            canvas.persistInterpolatorLayout(false);
            var signal = ShaderInterpolatorState.decode(metadata.getProperty("Default/__interpolators", "")).channels()
                    .stream().filter(channel -> "intensity".equals(channel.sourcePort())).findFirst().orElseThrow();
            canvas.configureInterpolator(signal.id(), "Signal", "float");
            ShaderOutputPanel leftReader = canvas.createInterpolatorReader(new Point(460, 280));
            ShaderOutputPanel rightReader = canvas.createInterpolatorReader(new Point(720, 360));
            rewire(canvas, leftReader.channelPort(signal.id()), input(canvas, "FBase", "value"));
            rewire(canvas, rightReader.channelPort(signal.id()), input(canvas, "FRight", "reference"));
            selectedReaders.set(List.of(leftReader.readerId(), rightReader.readerId()));
        });

        EditorCookie cookie = data.getLookup().lookup(EditorCookie.class);
        SwingUtilities.invokeAndWait(editor.get()::reload);
        metadata.save();
        require(!data.isModified(), "The edited graph was saved by the visual editor");
        SwingUtilities.invokeAndWait(() -> {
            require(parameterCard(input(canvas, "FLeft", "gain")).getKey().equals("MatParam.SharedGain"),
                    "Left arm restores canonical parameter card");
            require(parameterCard(input(canvas, "FRight", "gain")).getKey().equals(gainCopyKey.get()),
                    "Right arm restores the copied material parameter card");
            require(route(input(canvas, "FBase", "value")).visibleSource().readerId().equals(selectedReaders.get().getFirst()),
                    "First scalar consumer restores its own reader");
            require(route(input(canvas, "FRight", "reference")).visibleSource().readerId().equals(selectedReaders.get().getLast()),
                    "Second scalar consumer restores its own reader");
        });

        Material reloaded = new Material(new ProjectAssetManager(assetRoot), graphName);
        String serialized = Files.readString(project.resolve(graphName));
        require(occurrences(serialized, "Float SharedGain : 0.25") == 1, "One declared material parameter in saved J3MD");
        require(occurrences(serialized, "gain = MatParam.SharedGain") == 2, "Both consumers use the same runtime parameter");
        require(occurrences(serialized, "VAttributes.intensity") == 2, "Both readers use the same native varying");
        app.enqueue(() -> {
            reloaded.selectTechnique("Default", app.getRenderManager());
            Technique active = reloaded.getActiveTechnique();
            Shader shader = active.getDef().getShader(reloaded.getMaterialDef().getAssetManager(),
                    app.getRenderManager().getRenderer().getCaps(), active.getDynamicDefines());
            for (Shader.ShaderSource source : shader.getSources()) {
                if (source.getType() == Shader.ShaderType.Vertex) {
                    require(occurrences(source.getSource(), "out float VAttributes_intensity;") == 1,
                            "Exactly one native varying output");
                } else {
                    require(occurrences(source.getSource(), "in float VAttributes_intensity;") == 1,
                            "Exactly one native varying input");
                    require(occurrences(source.getSource(), "uniform float m_SharedGain;") == 1,
                            "Exactly one shared material uniform");
                }
            }
            app.getRenderManager().getRenderer().setShader(shader);
            return null;
        }).get(30, TimeUnit.SECONDS);
        BufferedImage changed = renderGraph(app, reloaded);
        int[] expected = baseline.getRGB(0, 0, 32, 32, null, 0, 32);
        require(Arrays.equals(expected, changed.getRGB(0, 0, 32, 32, null, 0, 32)),
                "Duplicated graph references preserve the exact rendered pixels of the original shuffled graph");
        require(cookie.getDocument() != null, "Actual NetBeans document path was exercised");
        SwingUtilities.invokeAndWait(editor.get()::componentClosed);
        ImageIO.write(changed, "png", scratch.resolve("shared-reference-pixels.png").toFile());
        System.out.println("MATERIAL_SHARED_VIEWS_SAVED_OPENGL_PASS");
    }

    private static long occurrences(String text, String literal) {
        return Pattern.compile(Pattern.quote(literal)).matcher(text).results().count();
    }

    private static ShaderNodePanel findParameterView(ShaderNodeDiagram canvas, String key) {
        return all(canvas).filter(ShaderNodePanel.class::isInstance).map(ShaderNodePanel.class::cast)
                .filter(node -> node.getKey().equals(key)).findFirst().orElseThrow();
    }

    private static ShaderNodeDot input(ShaderNodeDiagram canvas, String name, String input) {
        ShaderNodePanel target = all(canvas).filter(ShaderNodePanel.class::isInstance).map(ShaderNodePanel.class::cast)
                .filter(node -> node.getName().equals(name)).findFirst().orElseThrow();
        return (ShaderNodeDot) target.getInputConnectPoint(input);
    }

    private static ShaderGraphConnection route(ShaderNodeDot target) {
        return (ShaderGraphConnection) target.getConnection();
    }

    private static ShaderNodePanel parameterCard(ShaderNodeDot target) {
        return (ShaderNodePanel) route(target).visibleSource().getNode();
    }

    private static void rewire(ShaderNodeDiagram canvas, ShaderNodeDot source, ShaderNodeDot target) {
        canvas.removeSelectedConnection(target.getConnection());
        require(source.canConnect(target), "Source and target pins must accept the graph wire");
        Connection connected = canvas.connect(source, target);
        require(connected != null, "A graph connection was created");
        canvas.notifyMappingCreation(connected);
    }

    private static BufferedImage renderGraph(SceneApplication app, Material material) throws Exception {
        Object token = new Object();
        CompletableFuture<BufferedImage> image = new CompletableFuture<>();
        SceneListener listener = new SceneListener() {
            @Override
            public void sceneOpened(SceneRequest request) {
            }

            @Override
            public void sceneClosed(SceneRequest request) {
            }

            @Override
            public void previewCreated(PreviewRequest request) {
                if (request.getRequester() == token) {
                    image.complete(request.getImage());
                }
            }
        };
        app.addSceneListener(listener);
        try {
            app.enqueue(() -> {
                Geometry quad = new Geometry("shared-reference verification", new Quad(1, 1));
                quad.setCullHint(Spatial.CullHint.Never);
                quad.setMaterial(material);
                PreviewRequest request = new PreviewRequest(token, quad, 32, 32);
                request.getCameraRequest().setLocation(new Vector3f(0.5f, 0.5f, 2.0f));
                request.getCameraRequest().setLookAt(new Vector3f(0.5f, 0.5f, 0f), Vector3f.UNIT_Y);
                app.createPreview(request);
                return null;
            }).get(30, TimeUnit.SECONDS);
            return image.get(30, TimeUnit.SECONDS);
        } finally {
            app.removeSceneListener(listener);
        }
    }

    private static void captureGraph(MatDefDataObject data, SceneApplication app, JFrame frame, Path scratch,
            StyledDocument document, UndoRedo undoRedo) throws Exception {
        AtomicReference<MatDefEditorlElement> graphRef = new AtomicReference<>();
        AtomicReference<DiagramZoomLayer> zoomRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            MatDefDataObject.createEditor(data.getLookup());
            MatDefEditorlElement graph = new MatDefEditorlElement(data.getLookup());
            graphRef.set(graph);
            frame.getContentPane().removeAll();
            Component viewport = app.getMainPanel();
            viewport.setPreferredSize(new Dimension(32, 32));
            frame.add(viewport, BorderLayout.WEST);
            frame.add(graph.getToolbarRepresentation(), BorderLayout.NORTH);
            frame.add(graph.getVisualRepresentation(), BorderLayout.CENTER);
            frame.setSize(1600, 900);
            graph.componentOpened();
            graph.componentShowing();
            frame.validate();
            graph.autoLayout();
            DiagramZoomLayer zoom = all(graph).filter(DiagramZoomLayer.class::isInstance)
                    .map(DiagramZoomLayer.class::cast).findFirst().orElseThrow();
            zoomRef.set(zoom);
            ShaderNodeDiagram canvas = (ShaderNodeDiagram) zoom.getView();
            List<ShaderNodePanel> nodes = all(canvas).filter(ShaderNodePanel.class::isInstance)
                    .map(ShaderNodePanel.class::cast)
                    .filter(node -> node.getName().startsWith("PBRLighting")).toList();
            require(nodes.size() == 2, "Both editable stage nodes are visible");
            canvas.select(nodes.getFirst(), false);
            canvas.select(nodes.getLast(), true);
            KeyboardFocusManager.getCurrentKeyboardFocusManager().clearGlobalFocusOwner();
            canvas.getActionMap().get("createComment")
                    .actionPerformed(new ActionEvent(canvas, ActionEvent.ACTION_PERFORMED, "createComment"));
        });
        MatDefMetaData metadata = data.getLookup().lookup(MatDefMetaData.class);
        require(!metadata.getProperty("Default/__comments", "").isBlank(), "A comment was created in the graph");
        metadata.save();
        String comments = new MatDefMetaData(data).getProperty("Default/__comments", "");
        require(!comments.isBlank(), "The real comment action persisted into shader graph metadata");

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        AtomicReference<Integer> images = new AtomicReference<>(0);
        while (System.nanoTime() < deadline && images.get() < 2) {
            SwingUtilities.invokeAndWait(() -> images.set((int) all(graphRef.get())
                    .filter(ShaderOutputPanel.class::isInstance)
                    .flatMap(component -> all(component).filter(JLabel.class::isInstance))
                    .map(JLabel.class::cast)
                    .filter(label -> label.getIcon() != null && label.getIcon() != Icons.error
                            && label.getIcon().getIconWidth() == 100).count()));
            TimeUnit.MILLISECONDS.sleep(30);
        }
        require(images.get() == 2, "Rendered VS and FS output thumbnails on the full graph");
        for (double scale : new double[]{1, 0.5}) {
            AtomicReference<BufferedImage> image = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                zoomRef.get().setZoom(scale, new Point());
                frame.validate();
            });
            SwingUtilities.invokeAndWait(() -> {
                Container surface = frame.getContentPane();
                BufferedImage rendered = new BufferedImage(surface.getWidth(), surface.getHeight(),
                        BufferedImage.TYPE_INT_RGB);
                Graphics2D painter = rendered.createGraphics();
                try {
                    surface.printAll(painter);
                } finally {
                    painter.dispose();
                }
                image.set(rendered);
            });
            ImageIO.write(image.get(), "png", scratch.resolve("legacy-graph-zoom-" + scale + ".png").toFile());
        }
        if (Boolean.getBoolean("shader.zoom.live")) {
            ShaderGraphLivePaintCheck.run(frame, zoomRef.get(), scratch);
        }
        verifyChannelTransactions((ShaderNodeDiagram) zoomRef.get().getView(), document, metadata, undoRedo);
        SwingUtilities.invokeAndWait(graphRef.get()::componentClosed);
    }

    private static void verifyChannelTransactions(ShaderNodeDiagram canvas, StyledDocument document,
            MatDefMetaData metadata, UndoRedo undoRedo) throws Exception {
        String key = canvas.getCurrentTechniqueName() + "/__interpolators";
        SwingUtilities.invokeAndWait(() -> canvas.persistInterpolatorLayout(false));
        EditSnapshot base = snapshot(document, metadata, key);
        ShaderInterpolatorState.Channel channel = ShaderInterpolatorState.decode(base.layout()).channels().stream()
                .filter(value -> "worldPosition".equals(value.sourcePort())).findFirst().orElseThrow();

        SwingUtilities.invokeAndWait(() -> canvas.configureInterpolator(channel.id(), "SurfacePosition", "vec3"));
        EditSnapshot renamed = snapshot(document, metadata, key);
        require(!base.layout().equals(renamed.layout()) && base.text().equals(renamed.text()),
                "Rename changes layout display without changing the J3MD connection");
        verifyOneUndo(base, renamed, document, metadata, key, undoRedo);

        SwingUtilities.invokeAndWait(() -> canvas.configureInterpolator(channel.id(), "SurfacePosition", "vec2"));
        EditSnapshot retyped = snapshot(document, metadata, key);
        require(!renamed.layout().equals(retyped.layout()) && !renamed.text().equals(retyped.text()),
                "Type change changes declaration and disconnects a native J3MD mapping");
        verifyOneUndo(renamed, retyped, document, metadata, key, undoRedo);
        SwingUtilities.invokeAndWait(undoRedo::undo);
        SwingUtilities.invokeAndWait(() -> { });

        SwingUtilities.invokeAndWait(() -> canvas.removeInterpolator(channel.id()));
        EditSnapshot removed = snapshot(document, metadata, key);
        require(!renamed.layout().equals(removed.layout()) && !renamed.text().equals(removed.text()),
                "Delete removes the channel and its native J3MD mapping");
        verifyOneUndo(renamed, removed, document, metadata, key, undoRedo);
        SwingUtilities.invokeAndWait(undoRedo::undo);
        SwingUtilities.invokeAndWait(() -> { });
        System.out.println("MATERIAL_GRAPH_CHANNEL_ATOMIC_UNDO_PASS");
    }

    private static void verifyOneUndo(EditSnapshot before, EditSnapshot after, StyledDocument document,
            MatDefMetaData metadata, String key, UndoRedo undoRedo) throws Exception {
        SwingUtilities.invokeAndWait(undoRedo::undo);
        SwingUtilities.invokeAndWait(() -> { });
        require(before.equals(snapshot(document, metadata, key)), "One undo restores both document and layout");
        SwingUtilities.invokeAndWait(undoRedo::redo);
        SwingUtilities.invokeAndWait(() -> { });
        require(after.equals(snapshot(document, metadata, key)), "One redo restores both document and layout");
    }

    private static EditSnapshot snapshot(StyledDocument document, MatDefMetaData metadata, String key) throws Exception {
        return new EditSnapshot(document.getText(0, document.getLength()), metadata.getProperty(key, ""));
    }

    private record EditSnapshot(String text, String layout) {
    }

    private static void requireLitSphere(BufferedImage image) {
        HashSet<Integer> litColors = new HashSet<>();
        int lit = 0;
        for (int y = 25; y < 75; y++) {
            for (int x = 25; x < 75; x++) {
                int pixel = image.getRGB(x, y) & 0x00ffffff;
                if (pixel > 0x101010) {
                    litColors.add(pixel);
                    lit++;
                }
            }
        }
        require(lit > 1200 && litColors.size() > 30, "PBR sphere is lit with a visible shading gradient");
    }

    private static Stream<Component> all(Component component) {
        return component instanceof Container container
                ? Stream.concat(Stream.of(component), Arrays.stream(container.getComponents()).flatMap(MaterialPreviewLegacySmoke::all))
                : Stream.of(component);
    }

    private static Icon preview(MatPanel panel, JLabel label, Material material) throws Exception {
        CompletableFuture<Icon> result = new CompletableFuture<>();
        java.beans.PropertyChangeListener changed = event -> result.complete((Icon) event.getNewValue());
        SwingUtilities.invokeAndWait(() -> {
            label.addPropertyChangeListener("icon", changed);
            panel.showMaterial(material, "Default");
        });
        try {
            return result.get(30, TimeUnit.SECONDS);
        } finally {
            SwingUtilities.invokeAndWait(() -> label.removePropertyChangeListener("icon", changed));
        }
    }
}
