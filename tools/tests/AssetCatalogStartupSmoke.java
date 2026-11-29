package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JCheckBox;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Real Swing first-listing, slow-index and project-switch regression; no SDK launch. */
public final class AssetCatalogStartupSmoke {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(new org.netbeans.modules.openide.util.NbMutexEventProvider(),
                    AssetCatalogStartupSmoke.class.getClassLoader()),
                    Lookups.metaInfServices(AssetCatalogStartupSmoke.class.getClassLoader()));
        }
    }

    private static final class SlowFileSystem extends LocalFileSystem {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);

        SlowFileSystem(Path root) throws Exception {
            setRootDirectory(root.toFile());
            var delegate = list;
            list = path -> {
                if (path.equals("Slow")) {
                    entered.countDown();
                    boolean done = false;
                    while (!done) {
                        try {
                            done = release.await(30, TimeUnit.SECONDS);
                            if (!done) {
                                throw new AssertionError("Slow index gate timed out");
                            }
                        } catch (InterruptedException ignored) {
                            // Simulate filesystem I/O which cannot be interrupted safely.
                        }
                    }
                }
                return delegate.children(path);
            };
        }
    }

    private static Field field(String name) throws Exception {
        Field value = AssetContentPanel.class.getDeclaredField(name);
        value.setAccessible(true);
        return value;
    }

    private static void call(AssetContentPanel panel, String name) throws Exception {
        Method method = AssetContentPanel.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(panel);
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private static boolean contains(AssetContentPanel panel, String label) throws Exception {
        JList<?> grid = (JList<?>) field("grid").get(panel);
        for (int i = 0; i < grid.getModel().getSize(); i++) {
            if (grid.getModel().getElementAt(i).toString().equals(label)) {
                return true;
            }
        }
        return false;
    }

    private interface Check {
        boolean test() throws Exception;
    }

    private static void await(Check check, String failure) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            AtomicReference<Boolean> result = new AtomicReference<>();
            AtomicReference<Throwable> error = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    result.set(check.test());
                } catch (Throwable problem) {
                    error.set(problem);
                }
            });
            if (error.get() != null) {
                throw new AssertionError(failure, error.get());
            }
            if (Boolean.TRUE.equals(result.get())) {
                return;
            }
            Thread.sleep(15);
        }
        throw new AssertionError(failure);
    }

    private static void selectFolder(AssetContentPanel panel, String label) throws Exception {
        JTree tree = (JTree) field("folders").get(panel);
        var root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        var nodes = root.depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            var node = (DefaultMutableTreeNode) nodes.nextElement();
            if (node.toString().equals(label)) {
                tree.setSelectionPath(new TreePath(node.getPath()));
                return;
            }
        }
        throw new AssertionError("Missing folder: " + label);
    }

    private static void run(Path scratch) throws Exception {
        Path a = Files.createDirectories(scratch.resolve("A"));
        Files.createDirectories(a.resolve("Slow/Deep"));
        Files.createDirectories(a.resolve("Fast"));
        Files.writeString(a.resolve("Slow/Deep/deep.txt"), "deep");
        Files.writeString(a.resolve("Fast/visible.txt"), "fast");
        Files.writeString(a.resolve("old.txt"), "old");
        Files.write(a.resolve("source.png"), new byte[]{1});
        Files.write(a.resolve("hidden.bin"), new byte[]{1});
        Files.createDirectories(a.resolve(".hidden"));
        SlowFileSystem fs = new SlowFileSystem(a);
        ProjectAssetManager manager = new ProjectAssetManager(fs.getRoot());
        AtomicReference<AssetContentPanel> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                AssetContentPanel panel = new AssetContentPanel();
                ref.set(panel);
                field("active").set(panel, true);
                field("manager").set(panel, manager);
                field("thumbnails").set(panel, new AssetThumbnails());
                call(panel, "scan");
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        AssetContentPanel panel = ref.get();
        try {
            require(fs.entered.await(8, TimeUnit.SECONDS), "Index did not reach slow folder");
            await(() -> contains(panel, "Fast") && contains(panel, "Slow"),
                    "Root folders waited for recursive indexing");
            await(() -> contains(panel, "old.txt") && !contains(panel, "source.png")
                    && !contains(panel, "hidden.bin") && !contains(panel, ".hidden"), "Initial file filters");
            SwingUtilities.invokeAndWait(() -> {
                try {
                    selectFolder(panel, "Fast");
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
            });
            await(() -> contains(panel, "visible.txt"), "Folder browsing waited for the full index");
            Files.delete(a.resolve("old.txt"));
            Files.writeString(a.resolve("new.txt"), "created during indexing");
            fs.getRoot().refresh();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Method changed = AssetContentPanel.class.getDeclaredMethod("queueChange", String.class, boolean.class);
                    changed.setAccessible(true);
                    changed.invoke(panel, "old.txt", false);
                    changed.invoke(panel, "new.txt", false);
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
            });
            fs.release.countDown();
            await(() -> !field("catalogLoading").getBoolean(panel) && contains(panel, "visible.txt"),
                    "Index completion changed current folder");
            SwingUtilities.invokeAndWait(() -> {
                try {
                    selectFolder(panel, "Assets");
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
            });
            await(() -> contains(panel, "new.txt") && !contains(panel, "old.txt"), "Initial-index changes lost");
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ((JCheckBox) field("hideOriginals").get(panel)).doClick();
                    ((JTextField) field("search").get(panel)).setText("deep.txt");
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
            });
            await(() -> contains(panel, "deep.txt"), "Recursive search incomplete after indexing");
            System.out.println("ASSET_CATALOG_PROGRESSIVE_LISTING_PASS");
        } finally {
            fs.release.countDown();
            SwingUtilities.invokeAndWait(panel::stop);
        }
    }

    private static void switchWhileIndexing(Path scratch, boolean stop) throws Exception {
        Path old = Files.createDirectories(scratch.resolve("old"));
        Files.createDirectories(old.resolve("Slow/Deep"));
        Files.writeString(old.resolve("Slow/Deep/stale.txt"), "old project");
        SlowFileSystem oldFs = new SlowFileSystem(old);
        ProjectAssetManager oldManager = new ProjectAssetManager(oldFs.getRoot());
        Path next = Files.createDirectories(scratch.resolve("next"));
        Files.writeString(next.resolve("current.txt"), "new project");
        LocalFileSystem nextFs = new LocalFileSystem();
        nextFs.setRootDirectory(next.toFile());
        ProjectAssetManager nextManager = new ProjectAssetManager(nextFs.getRoot());
        AtomicReference<AssetContentPanel> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                AssetContentPanel panel = new AssetContentPanel();
                ref.set(panel);
                field("active").set(panel, true);
                field("manager").set(panel, oldManager);
                field("thumbnails").set(panel, new AssetThumbnails());
                call(panel, "scan");
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        AssetContentPanel panel = ref.get();
        try {
            require(oldFs.entered.await(8, TimeUnit.SECONDS), "Old project index did not block");
            if (stop) {
                SwingUtilities.invokeAndWait(panel::stop);
            } else {
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        field("manager").set(panel, nextManager);
                        call(panel, "scan");
                    } catch (Exception failure) {
                        throw new RuntimeException(failure);
                    }
                });
                await(() -> !field("catalogLoading").getBoolean(panel) && contains(panel, "current.txt"),
                        "New project waited for blocked old project");
            }
            oldFs.release.countDown();
            // Drain publication after the old task returns; it must not replace current results.
            Thread.sleep(120);
            await(() -> !contains(panel, "stale.txt") && (stop || contains(panel, "current.txt")),
                    "Stale project index was published");
            System.out.println(stop ? "ASSET_CATALOG_STOP_PASS" : "ASSET_CATALOG_PROJECT_SWITCH_PASS");
        } finally {
            oldFs.release.countDown();
            SwingUtilities.invokeAndWait(panel::stop);
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            run(Files.createTempDirectory(Path.of(args[0]), "catalog-"));
            switchWhileIndexing(Files.createTempDirectory(Path.of(args[0]), "switch-"), false);
            switchWhileIndexing(Files.createTempDirectory(Path.of(args[0]), "stop-"), true);
            System.out.println("ASSET_CATALOG_STARTUP_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
