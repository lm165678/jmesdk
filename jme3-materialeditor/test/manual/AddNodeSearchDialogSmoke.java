package com.jme3.gde.materialdefinition.dialog;

import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.materialdefinition.editor.ShaderNodeDiagram;
import com.jme3.shader.ShaderNodeDefinition;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JComponent;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.lookup.ProxyLookup;

/**
 * Exercises the actual Add Node Swing dialog with isolated project assets.
 * Include compiled SDK and NetBeans dependencies, engine jars and module
 * resources on the classpath. The first parameter is a writable scratch folder.
 * <p>第一步：在有 AWT 显示支持的电脑运行本类，窗口会在屏幕外显示。</p>
 * <p>第二步：返回码 0 表示输入、后台索引、上下键、Enter 与 Esc 均通过。</p>
 */
public final class AddNodeSearchDialogSmoke {
    private static final String SURFACE = "Lighting/Surface.j3sn";
    private static final String BLEND = "Math/Blend.j3sn";

    /** Prevent unrelated platform services from starting in this isolated test. */
    public static final class TestLookup extends ProxyLookup {
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        Path work = Files.createTempDirectory(Path.of(args[0]), "shader-node-picker-");
        createAssets(work);
        LocalFileSystem local = new LocalFileSystem();
        local.setRootDirectory(work.toFile());
        ProjectAssetManager manager = new PickerAssets(local.getRoot(), work);
        CountDownLatch indexed = new CountDownLatch(1);
        AtomicReference<AddNodeDialog> active = new AtomicReference<>();
        AtomicReference<RecordingDiagram> recording = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            RecordingDiagram diagram = new RecordingDiagram();
            recording.set(diagram);
            AddNodeDialog dialog = startDialog(manager, diagram);
            active.set(dialog);
            JTree tree = find(dialog, JTree.class);
            tree.addTreeSelectionListener(event -> {
                if (SURFACE.equals(AddNodeDialog.leafPath(tree.getSelectionPath()))) {
                    indexed.countDown();
                }
            });
            find(dialog, JTextField.class).setText("pbr");
        });
        try {
            if (!indexed.await(12, TimeUnit.SECONDS)) {
                throw new AssertionError("PBR search by indexed definition name timed out");
            }
            SwingUtilities.invokeAndWait(() -> {
                RecordingDiagram diagram = recording.get();
                AddNodeDialog dialog = active.get();
                JTextField search = find(dialog, JTextField.class);
                JTree tree = find(dialog, JTree.class);
                key(search, KeyEvent.VK_DOWN, JComponent.WHEN_FOCUSED);
                expect(BLEND, AddNodeDialog.leafPath(tree.getSelectionPath()));
                key(search, KeyEvent.VK_UP, JComponent.WHEN_FOCUSED);
                expect(SURFACE, AddNodeDialog.leafPath(tree.getSelectionPath()));
                search.setText("vertex model");
                JTabbedPane tabs = find(dialog, JTabbedPane.class);
                expect("PBRLightingVert", tabs.getTitleAt(tabs.getSelectedIndex()));
                search.postActionEvent();
                expect(SURFACE, diagram.addedPath);
                expect(List.of("PBRLighting", "PBRLightingVert"), diagram.addedNames.stream().sorted().toList());
                if (dialog.isDisplayable()) {
                    throw new AssertionError("Accept did not close the picker");
                }

                AddNodeDialog canceled = startDialog(manager, diagram);
                active.set(canceled);
                key(canceled.getRootPane(), KeyEvent.VK_ESCAPE, JComponent.WHEN_IN_FOCUSED_WINDOW);
                if (canceled.isDisplayable()) {
                    throw new AssertionError("Escape did not close the picker");
                }
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> active.get().dispose());
        }
        System.out.println("SHADER_NODE_SEARCH_DIALOG_AWT_PASS");
    }

    private static AddNodeDialog startDialog(ProjectAssetManager manager, RecordingDiagram diagram) {
        AddNodeDialog dialog = new AddNodeDialog(null, false, manager, diagram, new Point());
        dialog.setModal(false);
        dialog.setAutoRequestFocus(false);
        var bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        dialog.setLocation(bounds.x + bounds.width + 10000, bounds.y + bounds.height + 10000);
        dialog.setVisible(true);
        return dialog;
    }

    private static void key(JComponent component, int code, int condition) {
        Object action = component.getInputMap(condition).get(KeyStroke.getKeyStroke(code, 0));
        if (action == null || component.getActionMap().get(action) == null) {
            throw new AssertionError("Missing key binding: " + code);
        }
        component.getActionMap().get(action).actionPerformed(new ActionEvent(component, 0, ""));
    }

    private static <T extends Component> T find(Container parent, Class<T> type) {
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof Container container) {
                T nested = find(container, type);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static void expect(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }

    private static void createAssets(Path work) throws Exception {
        Files.createDirectories(work.resolve("Lighting"));
        Files.createDirectories(work.resolve("Math"));
        Files.writeString(work.resolve(SURFACE), """
                ShaderNodeDefinitions {
                    ShaderNodeDefinition PBRLighting {
                        Type: Fragment
                        Shader GLSL150: Lighting/Surface.frag
                        Documentation {
                            Metallic roughness.
                        }
                    }
                    ShaderNodeDefinition PBRLightingVert {
                        Type: Vertex
                        Shader GLSL150: Lighting/Surface.vert
                        Documentation {
                            Projects the model position.
                        }
                    }
                }
                """);
        Files.writeString(work.resolve(BLEND), """
                ShaderNodeDefinitions {
                    ShaderNodeDefinition PbrBlend {
                        Type: Fragment
                        Shader GLSL150: Math/Blend.frag
                    }
                }
                """);
    }

    private static final class PickerAssets extends ProjectAssetManager {
        private PickerAssets(FileObject root, Path quickPath) {
            super(root);
            registerLocator(quickPath.toString(), FileLocator.class);
        }

        @Override
        public Set<String> getProjectShaderNodeDefs() {
            return new TreeSet<>(Set.of(SURFACE, BLEND));
        }

        @Override
        public Set<String> getDependenciesShaderNodeDefs() {
            return Set.of();
        }
    }

    private static final class RecordingDiagram extends ShaderNodeDiagram {
        private String addedPath;
        private List<String> addedNames;

        @Override
        public void addNodesFromDefs(List<ShaderNodeDefinition> nodes, String path, Point position) {
            addedPath = path;
            addedNames = nodes.stream().map(ShaderNodeDefinition::getName).toList();
        }
    }
}
