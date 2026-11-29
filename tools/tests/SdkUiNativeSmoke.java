package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.sceneexplorer.SceneExplorerTopComponent;
import com.jme3.gde.core.sceneexplorer.nodes.JmeNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeSpatialChildren;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import javax.swing.*;
import org.openide.filesystems.LocalFileSystem;

/** Native owned-window, reference arrows, scrolling and collapsed scene-tree selection checks. */
public final class SdkUiNativeSmoke {
    public static final class Services extends org.openide.util.lookup.ProxyLookup {
        public Services() {
            super(org.openide.util.lookup.Lookups.fixed(new org.netbeans.modules.openide.util.NbMutexEventProvider(),
                    SdkUiNativeSmoke.class.getClassLoader()),
                    org.openide.util.lookup.Lookups.metaInfServices(SdkUiNativeSmoke.class.getClassLoader()));
        }
    }

    private static AssetContentPanel browser;
    private static JFrame host;
    private static JFrame rival;
    private static Object entry;
    private static JDialog dialog;

    public static void main(String[] args) {
        try {
            System.setProperty("org.openide.util.Lookup", Services.class.getName());
            dependencies();
            selection();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void dependencies() throws Exception {
        var disk = Files.createTempDirectory("sdk-dependency-native-");
        Files.createDirectories(disk.resolve("Shaders"));
        StringBuilder source = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            String path = String.format("Shaders/helper%02d.glsllib", i);
            source.append("#import \"").append(path).append("\"\n");
            Files.writeString(disk.resolve(path), "// helper");
        }
        Files.writeString(disk.resolve("Shaders/main.frag"), source);
        Files.writeString(disk.resolve("Shaders/outer.frag"), "#import \"Shaders/main.frag\"");
        LocalFileSystem fs = new LocalFileSystem();
        fs.setRootDirectory(disk.toFile());
        ProjectAssetManager manager = new ProjectAssetManager(fs.getRoot());
        SwingUtilities.invokeAndWait(() -> {
            try {
                browser = new AssetContentPanel();
                field(AssetContentPanel.class, "manager").set(browser, manager);
                field(AssetContentPanel.class, "active").set(browser, true);
                field(AssetContentPanel.class, "thumbnails").set(browser, new AssetThumbnails());
                Class<?> type = Class.forName(AssetContentPanel.class.getName() + "$Entry");
                Constructor<?> constructor = type.getDeclaredConstructors()[0];
                constructor.setAccessible(true);
                entry = constructor.newInstance(fs.findResource("Shaders/main.frag"), "Shaders/main.frag", AssetKind.SHADER);
                host = new JFrame("SDK owner fixture");
                host.setContentPane(browser);
                host.setSize(1000, 700);
                host.setLocation(60, 70);
                host.setVisible(true);
                rival = new JFrame("Unrelated application fixture");
                rival.setSize(1100, 800);
                rival.setLocation(30, 30);
                rival.setVisible(true);
                show();
            } catch (Exception error) {
                throw new AssertionError(error);
            }
        });
        awaitRows();
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = find(dialog, JTabbedPane.class);
            JScrollPane scroll = (JScrollPane) tabs.getComponentAt(0);
            require(scroll.getVerticalScrollBar().getUnitIncrement() == 24, "Dependency wheel step");
            scroll.dispatchEvent(new java.awt.event.MouseWheelEvent(scroll,
                    java.awt.event.MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0,
                    150, 100, 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1));
            require(scroll.getViewport().getViewPosition().y >= 60, "Wheel moves about a row per unit");
            JButton upstream = findButton((Container) tabs.getComponentAt(1), "Shaders/outer.frag");
            require(upstream != null, "Referencing asset visible");
            JPanel row = (JPanel) upstream.getParent();
            JButton left = findButton(row, "\u2190");
            require(left != null && java.awt.BorderLayout.WEST.equals(
                    ((java.awt.BorderLayout) row.getLayout()).getConstraints(left)), "Incoming arrow on left");
            left.doClick();
            assertLocated("outer.frag");
        });
        Thread.sleep(400);
        SwingUtilities.invokeAndWait(() -> {
            require(!dialog.isDisplayable(), "Locate disposes dependency dialog");
            require(host.isActive() && !rival.isActive(), "SDK owner regains foreground");
            try {
                show();
            } catch (Exception error) {
                throw new AssertionError(error);
            }
        });
        awaitRows();
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = find(dialog, JTabbedPane.class);
            JButton dependency = findButton((Container) tabs.getComponentAt(0), "Shaders/helper00.glsllib");
            JButton right = findButton((JPanel) dependency.getParent(), "\u2192");
            right.doClick();
            assertLocated("helper00.glsllib");
            browser.stop();
            host.dispose();
            rival.dispose();
        });
        System.out.println("ASSET_DEPENDENCY_NATIVE_WHEEL_BOTH_ARROWS_OWNER_FOCUS_PASS");
    }

    private static void show() throws Exception {
        var show = AssetContentPanel.class.getDeclaredMethod("showDependencies", entry.getClass());
        show.setAccessible(true);
        show.invoke(browser, entry);
        for (Window window : host.getOwnedWindows()) {
            if (window instanceof JDialog candidate && candidate.isShowing()) {
                dialog = candidate;
            }
        }
    }

    private static void awaitRows() throws Exception {
        for (int i = 0; i < 300; i++) {
            boolean[] ready = {false};
            SwingUtilities.invokeAndWait(() -> ready[0] = findButton(dialog, "Shaders/helper00.glsllib") != null
                    && findButton(dialog, "Shaders/outer.frag") != null);
            if (ready[0]) {
                return;
            }
            Thread.sleep(30);
        }
        throw new AssertionError("Dependency scan timed out");
    }

    private static void assertLocated(String filename) {
        try {
            JList<?> grid = (JList<?>) field(AssetContentPanel.class, "grid").get(browser);
            require(grid.getSelectedValue() != null && grid.getSelectedValue().toString().equals(filename), "Located " + filename);
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private static void selection() throws Exception {
        var root = new com.jme3.scene.Node("Scene");
        var child = new com.jme3.scene.Node("Branch");
        var grandchild = new com.jme3.scene.Node("Nested");
        var selected = new com.jme3.scene.Geometry("Picked");
        selected.setMaterial(new com.jme3.material.Material(new com.jme3.asset.DesktopAssetManager(true),
                "Common/MatDefs/Misc/Unshaded.j3md"));
        root.attachChild(child);
        child.attachChild(grandchild);
        grandchild.attachChild(selected);
        var sibling = new com.jme3.scene.Node("Picked");
        child.attachChild(sibling);
        SceneExplorerTopComponent[] explorer = new SceneExplorerTopComponent[1];
        JmeNode canonical = new JmeNode(root, new JmeSpatialChildren(root));
        JmeNode duplicate = new JmeNode(root, new JmeSpatialChildren(root));
        JFrame[] frame = new JFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            explorer[0] = new SceneExplorerTopComponent();
            explorer[0].getExplorerManager().setRootContext(canonical);
            frame[0] = new JFrame("Scene tree selection fixture");
            frame[0].add(explorer[0]);
            frame[0].setSize(500, 500);
            frame[0].setVisible(true);
            explorer[0].setSelectedNode(new com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode[]{duplicate.getChild(selected)});
        });
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> {
            var nodes = explorer[0].getExplorerManager().getSelectedNodes();
            require(nodes.length == 1 && nodes[0] == canonical.getChild(selected), "Canonical selected node");
            JTree tree = find(explorer[0], JTree.class);
            require(tree.getSelectionPath() != null && tree.getRowForPath(tree.getSelectionPath()) >= 0,
                    "Selected descendant expanded and visible");
            explorer[0].setSelectedNode(new com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode[]{
                duplicate.getChild(selected), duplicate.getChild(sibling)});
            nodes = explorer[0].getExplorerManager().getSelectedNodes();
            require(nodes.length == 2 && nodes[0] == canonical.getChild(selected)
                    && nodes[1] == canonical.getChild(sibling), "Identity-based multiselection with duplicate names");
            var stale = new JmeNode(new com.jme3.scene.Node("Old scene"),
                    new JmeSpatialChildren(new com.jme3.scene.Node()));
            explorer[0].setSelectedNode(new com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode[]{stale});
            require(explorer[0].getExplorerManager().getSelectedNodes().length == 2, "Stale scene selection ignored");
            explorer[0].setSelectedNode(new com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode[0]);
            require(explorer[0].getExplorerManager().getSelectedNodes().length == 0, "Clear selection");
            frame[0].dispose();
        });
        System.out.println("SCENE_EXPLORER_CANONICAL_COLLAPSED_SELECTION_PASS");
    }

    private static JButton findButton(Container root, String label) {
        for (Component component : root.getComponents()) {
            if (component instanceof JButton button && label.equals(button.getText())) {
                return button;
            }
            if (component instanceof Container nested) {
                JButton result = findButton(nested, label);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    private static <T> T find(Container root, Class<T> type) {
        for (Component component : root.getComponents()) {
            if (type.isInstance(component)) {
                return type.cast(component);
            }
            if (component instanceof Container nested) {
                T result = find(nested, type);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
