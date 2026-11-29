package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.assets.RootLockingFileLocator;
import com.jme3.gde.materialdefinition.MatDefDataObject;
import com.jme3.gde.materialdefinition.utils.ShaderNodeConstants;
import com.jme3.shader.Shader;
import java.awt.Dialog;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.StyledDocument;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.awt.UndoRedo;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import org.openide.loaders.DataObject;
import org.openide.text.CloneableEditorSupport;
import org.openide.text.NbDocument;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Real saved documents, typed widgets, single Undo/Redo and disk reopen without GL.
 * First run ShaderConstantNativeCheck in an isolated directory, then pass the
 * same directory to this class. Requires SDK/NetBeans filesystem/editor jars;
 * omit browser/window startup modules from this standalone test classpath.
 * 第一步：运行原生常量诊断生成十个测试 J3MD。第二步：运行本类验证每种类型
 * 的数值编辑、无效输入拒绝、单次撤销／重做、保存关闭后重开。
 */
public final class ShaderConstantDocumentCheck {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(ShaderConstantDocumentCheck.class.getClassLoader(), projects(),
                    (org.netbeans.modules.progress.spi.RunOffEDTProvider) (task, text, canceled, wait, start, end) -> task.run(),
                    new DialogDisplayer() {
                @Override
                public Object notify(NotifyDescriptor descriptor) {
                    throw new AssertionError("Unexpected dialog: " + descriptor.getMessage());
                }

                @Override
                public Dialog createDialog(DialogDescriptor descriptor) {
                    throw new AssertionError("No UI windows in document regression");
                }
            }), Lookups.exclude(Lookups.metaInfServices(ShaderConstantDocumentCheck.class.getClassLoader()),
                    org.openide.windows.WindowManager.class, org.openide.util.ContextGlobalProvider.class,
                    org.netbeans.spi.project.FileOwnerQueryImplementation.class));
        }

        private static Object projects() {
            Class<?> type = org.netbeans.modules.project.uiapi.OpenProjectsTrampoline.class;
            return java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "getOpenProjectsAPI" -> new org.netbeans.api.project.Project[0];
                        case "openProjectsAPI" -> java.util.concurrent.CompletableFuture.completedFuture(
                                new org.netbeans.api.project.Project[0]);
                        default -> null;
                    });
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            Path root = Path.of(args[0]);
            var fs = new LocalFileSystem();
            fs.setRootDirectory(root.toFile());
            FileObject folder = fs.getRoot();
            ProjectAssetManager manager = new ProjectAssetManager(folder);
            manager.unregisterLocator("", RootLockingFileLocator.class);
            manager.registerLocator(root.toString(), RootLockingFileLocator.class);
            for (Shader.ShaderType stage : List.of(Shader.ShaderType.Vertex, Shader.ShaderType.Fragment)) {
                for (ShaderNodeConstants.Type type : ShaderNodeConstants.Type.values()) {
                    String name = stage + "-" + type;
                    var data = (MatDefDataObject) DataObject.find(folder.getFileObject(name + ".j3md"));
                    data.getLookupContents().add(manager);
                    EditorCookie cookie = data.getLookup().lookup(EditorCookie.class);
                    StyledDocument document = cookie.openDocument();
                    var file = data.getEditableFile();
                    require(file.isLoaded(), "Document failed to load");
                    var literal = file.getCurrentTechnique().getShaderNodes().stream()
                            .filter(node -> node.getName().equals("Literal")).findFirst().orElseThrow();
                    String[] target = type.values(ShaderNodeConstants.value(literal, type));
                    for (int i = 0; i < target.length; i++) {
                        target[i] = type == ShaderNodeConstants.Type.Int ? Integer.toString(Integer.parseInt(target[i].trim()) + 1)
                                : java.lang.Float.toString(java.lang.Float.parseFloat(target[i].trim()) + .1f);
                    }
                    String before = document.getText(0, document.getLength());
                    var method = CloneableEditorSupport.class.getDeclaredMethod("getUndoRedo");
                    method.setAccessible(true);
                    UndoRedo history = (UndoRedo) method.invoke(cookie);
                    SwingUtilities.invokeAndWait(() -> {
                        ShaderNodePanel panel = new ShaderNodePanel(literal,
                                manager.<List<com.jme3.shader.ShaderNodeDefinition>>loadAsset(
                                        new com.jme3.asset.ShaderNodeDefinitionKey(literal.getDefinition().getPath())).getFirst());
                        require(panel.getInputConnectPoint("value") == null && panel.getOutputConnectPoint("result") != null,
                                "Constant must expose only its typed output");
                        panel.cleanup();
                        ShaderConstantValue widget = new ShaderConstantValue(type, ShaderNodeConstants.value(literal, type),
                                value -> atomic(document,
                                        () -> file.runGraphEdit(() -> ShaderNodeConstants.setValue(literal, type, value))));
                        List<JTextField> fields = Arrays.stream(widget.getComponents()).filter(JTextField.class::isInstance)
                                .map(JTextField.class::cast).toList();
                        require(fields.size() == type.components, "Typed component fields missing");
                        fields.getFirst().setText(type == ShaderNodeConstants.Type.Int ? "not an int" : "NaN");
                        fields.getFirst().postActionEvent();
                        require(before.equals(text(document)), "Invalid literal changed the document");
                        for (int i = 0; i < fields.size(); i++) {
                            fields.get(i).setText(target[i]);
                        }
                        fields.getLast().postActionEvent();
                        String committed = text(document);
                        widget.cleanup();
                        fields.getFirst().setText("99");
                        fields.getFirst().postActionEvent();
                        require(committed.equals(text(document)), "Disposed literal widget changed an old document");
                    });
                    String after = document.getText(0, document.getLength());
                    require(!before.equals(after) && after.contains("value = %%"), "Value did not persist in InputMappings");
                    SwingUtilities.invokeAndWait(() -> {
                        require(history.canUndo(), "Graph value has no undo");
                        history.undo();
                        require(before.equals(text(document)), "One undo failed to restore exact document");
                        history.redo();
                        require(after.equals(text(document)), "One redo failed to restore exact document");
                    });
                    cookie.saveDocument();
                    require(Files.readString(root.resolve(name + ".j3md")).equals(after), "Saved value differs");
                    cookie.close();
                    file.cleanup();
                    var reopened = data.getEditableFile();
                    reopened.load(data.getLookup());
                    var saved = reopened.getCurrentTechnique().getShaderNodes().stream()
                            .filter(node -> node.getName().equals("Literal")).findFirst().orElseThrow();
                    String expected = type.expression(target);
                    require(expected.equals(ShaderNodeConstants.value(saved, type)), "Reopen lost typed literal");
                    require(reopened.getMatDefStructure().getMatParams().isEmpty(), "Literal created a material parameter");
                    System.out.println("SHADER_CONSTANT_DOCUMENT_UNDO_REOPEN_PASS " + name);
                }
            }
            System.out.println("SHADER_CONSTANT_DOCUMENT_PASS cases=10");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static String text(StyledDocument document) {
        try {
            return document.getText(0, document.getLength());
        } catch (javax.swing.text.BadLocationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void atomic(StyledDocument document, Runnable change) {
        try {
            NbDocument.runAtomicAsUser(document, change);
        } catch (javax.swing.text.BadLocationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
