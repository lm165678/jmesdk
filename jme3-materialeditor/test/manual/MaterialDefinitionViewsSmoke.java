package com.jme3.gde.materialdefinition;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.assets.RootLockingFileLocator;
import java.awt.Dialog;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.swing.SwingUtilities;
import org.netbeans.api.project.Project;
import org.netbeans.api.templates.FileBuilder;
import org.netbeans.core.api.multiview.MultiViews;
import org.netbeans.spi.project.FileOwnerQueryImplementation;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.LocalFileSystem;
import org.openide.loaders.DataObject;
import org.openide.text.CloneableEditorSupport;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Actual template creation and native MultiView routing; no SDK main window or GL.
 * Arguments: scratch directory, SDK materialdefinition resource directory.
 * Requires generated multiview registrations and NetBeans platform History jars.
 * 第一步：用目标模块注解处理结果运行本类。第二步：验证代码模板没有节点 Editor，
 * 节点模板和混合 Technique 保留 Editor，两者的 Text/Shader/History 均保留。
 * 第三步：关闭并重开相同文件支持，验证重新分类与标准保存／撤销 cookie 保持有效。
 */
public final class MaterialDefinitionViewsSmoke {
    private static Project project;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(MaterialDefinitionViewsSmoke.class.getClassLoader(),
                    (org.openide.util.ContextGlobalProvider) () -> Lookup.EMPTY,
                    (org.netbeans.modules.progress.spi.RunOffEDTProvider) (task, text, canceled, wait, start, end) -> task.run(),
                    new FileOwnerQueryImplementation() {
                        @Override public Project getOwner(URI uri) { return project; }
                        @Override public Project getOwner(FileObject file) { return project; }
                    }, new DialogDisplayer() {
                        @Override public Object notify(NotifyDescriptor descriptor) {
                            throw new AssertionError("Unexpected dialog: " + descriptor.getMessage());
                        }
                        @Override public Dialog createDialog(DialogDescriptor descriptor) {
                            throw new AssertionError("No SDK windows in view-routing test");
                        }
                    }), Lookups.exclude(Lookups.metaInfServices(MaterialDefinitionViewsSmoke.class.getClassLoader()),
                            org.openide.windows.WindowManager.class, FileOwnerQueryImplementation.class));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            String direct = "MaterialDef Code {\nTechnique {\nVertexShader GLSL100: Code.vert\nFragmentShader GLSL100: Code.frag\n}\n}\n";
            require(MaterialDefinitionViews.codeOnly(direct), "Code classification");
            require(MaterialDefinitionViews.codeOnly("// VertexShaderNodes { fake }\n" + direct), "Comment affects classification");
            require(MaterialDefinitionViews.codeOnly(direct + "// FragmentShaderNodes at EOF"), "Trailing comment affects classification");
            require(!MaterialDefinitionViews.codeOnly(direct.replace("}\n}\n", "}\nTechnique Other {\nFragmentShaderNodes {\n}\n}\n}\n")),
                    "Mixed techniques lost graph view");
            require(!MaterialDefinitionViews.codeOnly("MaterialDef Empty {\n}\n"), "Blank material lost graph authoring");
            require(!MaterialDefinitionViews.codeOnly("broken text {"), "Malformed material lost conservative fallback");
            require(!MaterialDefinitionViews.codeOnly(direct.substring(0, direct.lastIndexOf('}'))),
                    "Incomplete code material lost conservative fallback");

            Path scratch = Files.createTempDirectory(Path.of(args[0]), "views-");
            LocalFileSystem fs = new LocalFileSystem();
            fs.setRootDirectory(scratch.toFile());
            FileObject root = fs.getRoot();
            FileObject materials = root.createFolder("Materials");
            ProjectAssetManager assets = new ProjectAssetManager(root);
            assets.unregisterLocator("", RootLockingFileLocator.class);
            assets.registerLocator(scratch.toString(), RootLockingFileLocator.class);
            project = new Project() {
                @Override public FileObject getProjectDirectory() { return root; }
                @Override public Lookup getLookup() { return Lookups.singleton(assets); }
            };
            FileObject codeTemplate = template(Path.of(args[1]).resolve("CodeBasedMatDef.j3md"));
            codeTemplate.setAttribute("javax.script.ScriptEngine", "freemarker");
            FileObject code = new FileBuilder(codeTemplate, materials).name("CodeTemplate").build().getFirst();
            require(code.asText().contains("MaterialDef CodeTemplate") && !code.asText().contains("${name}"), "Code template was not rendered");
            FileObject graphTemplate = template(Path.of(args[1]).resolve("MatDef.j3md"));
            graphTemplate.setAttribute(FileBuilder.ATTR_TEMPLATE_HANDLER, new PbrShaderNodeTemplateHandler());
            FileObject graph = new FileBuilder(graphTemplate, materials).name("GraphTemplate").build().getFirst();
            MatDefDataObject codeData = data(code, assets);
            MatDefDataObject graphData = data(graph, assets);
            require(code.getMIMEType().equals(MaterialDefinitionViews.MATERIAL_MIME)
                    && graph.getMIMEType().equals(MaterialDefinitionViews.MATERIAL_MIME), "File MIME changed");
            assertViews(codeData, false);
            assertViews(graphData, true);
            assertViews(codeData, false);
            System.out.println("MATERIAL_DEFINITION_TEMPLATE_AND_REOPEN_VIEWS_PASS");

            EditorCookie editor = codeData.getLookup().lookup(EditorCookie.class);
            var document = editor.openDocument();
            String mixed = direct.replace("}\n}\n", "}\nTechnique Other {\nFragmentShaderNodes {\n}\n}\n}\n");
            SwingUtilities.invokeAndWait(() -> {
                try {
                    document.remove(0, document.getLength());
                    document.insertString(0, mixed, null);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
            require(MaterialDefinitionViews.editorMime(codeData).equals(MaterialDefinitionViews.MATERIAL_MIME), "Unsaved node stage not detected");
            assertViews(codeData, true);
            editor.saveDocument();
            editor.close();
            assertViews(codeData, true);
            require(code.getMIMEType().equals(MaterialDefinitionViews.MATERIAL_MIME), "Mixed reopen changed file MIME");
            require(codeData.getLookup().lookup(org.openide.cookies.EditCookie.class) != null
                    && codeData.getLookup().lookup(org.openide.cookies.PrintCookie.class) != null
                    && codeData.getLookup().lookup(org.openide.cookies.LineCookie.class) != null,
                    "Standard editor cookie capabilities changed");
            System.out.println("MATERIAL_DEFINITION_MIXED_TECHNIQUES_CURRENT_DOCUMENT_AND_COOKIE_PASS");
            System.out.println("MATERIAL_DEFINITION_VIEWS_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static FileObject template(Path path) throws Exception {
        FileObject file = FileUtil.createMemoryFileSystem().getRoot().createData(path.getFileName().toString());
        try (var stream = file.getOutputStream()) {
            Files.copy(path, stream);
        }
        file.setAttribute("template", true);
        return file;
    }

    private static MatDefDataObject data(FileObject file, ProjectAssetManager assets) throws Exception {
        MatDefDataObject data = (MatDefDataObject) DataObject.find(file);
        data.getLookupContents().add(assets);
        return data;
    }

    private static void assertViews(MatDefDataObject data, boolean graph) throws Exception {
        AtomicReference<Throwable> error = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                CloneableEditorSupport support = data.getLookup().lookup(CloneableEditorSupport.class);
                require(support != null, "Standard editor support missing");
                var method = CloneableEditorSupport.class.getDeclaredMethod("createPane");
                method.setAccessible(true);
                var pane = (CloneableEditorSupport.Pane) method.invoke(support);
                var top = pane.getComponent();
                var handler = MultiViews.findMultiViewHandler(top);
                Set<String> labels = Arrays.stream(handler.getPerspectives()).map(view -> view.getDisplayName().replace("&", ""))
                        .collect(Collectors.toSet());
                require(labels.containsAll(Set.of("Text", "Shader", "History")), "Text/Shader/History missing: " + labels);
                require(labels.contains("Editor") == graph, "Graph Editor routing differs: " + labels);
                top.close();
                System.out.println("MATERIAL_DEFINITION_ACTUAL_VIEWS " + data.getName() + " " + labels);
            } catch (Throwable failure) {
                error.set(failure);
            }
        });
        if (error.get() != null) {
            throw new AssertionError("Multiview routing failed", error.get());
        }
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
