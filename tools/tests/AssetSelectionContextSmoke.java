package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import java.awt.datatransfer.Transferable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.openide.explorer.ExplorerManager;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import org.openide.loaders.DataFolder;
import org.openide.loaders.DataObject;
import org.openide.loaders.LoaderTransfer;
import org.openide.nodes.AbstractNode;
import org.openide.nodes.Children;
import org.openide.nodes.Node;
import org.openide.util.RequestProcessor;
import org.openide.util.datatransfer.PasteType;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Delayed native-node resolution, request isolation and real Explorer file actions. */
public final class AssetSelectionContextSmoke {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(AssetSelectionContextSmoke.class.getClassLoader()),
                    Lookups.metaInfServices(AssetSelectionContextSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            Path scratch = Path.of(args[0]).toAbsolutePath();
            Files.createDirectories(scratch);
            LocalFileSystem filesystem = new LocalFileSystem();
            filesystem.setRootDirectory(Files.createTempDirectory(scratch, "context-").toFile());
            verify(filesystem.getRoot());
            System.out.println("ASSET_SELECTION_CONTEXT_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void verify(FileObject root) throws Exception {
        FileObject firstFolder = root.createFolder("first");
        FileObject firstFile = firstFolder.createData("first.txt");
        FileObject secondFolder = root.createFolder("second");
        FileObject secondFile = secondFolder.createData("second.txt");
        ProjectAssetManager firstManager = new ProjectAssetManager(root);
        ProjectAssetManager secondManager = new ProjectAssetManager(root);
        ExplorerManager explorer = new ExplorerManager();
        AtomicReference<Exception> failure = new AtomicReference<>();
        DelayedLookup delayed = new DelayedLookup();
        AssetSelectionContext context = new AssetSelectionContext(explorer, delayed, failure::set);
        edt(() -> {
            for (int request = 0; request < 4; request++) {
                context.update(firstManager, firstFolder, List.of(firstFile), () -> true);
            }
            require(explorer.getRootContext() == Node.EMPTY && explorer.getSelectedNodes().length == 0,
                    "Pending lookup retained the previous clipboard context");
            return null;
        });
        require(delayed.entered.await(5, TimeUnit.SECONDS), "Node lookup did not start");
        require(edt(() -> true), "EDT could not respond while node lookup was blocked");
        require(delayed.calls.get() == 1, "Identical pending selections were not deduplicated");
        delayed.release.countDown();
        settle(context);
        require(edt(() -> explorer.getRootContext().getName().equals("first")
                && explorer.getSelectedNodes().length == 1), "Resolved selection was not published");
        Node installed = edt(explorer::getRootContext);
        edt(() -> {
            context.update(firstManager, firstFolder, List.of(firstFile), () -> true);
            require(explorer.getRootContext() == installed, "Repeated selection cleared the installed context");
            return null;
        });
        settle(context);
        require(delayed.calls.get() == 1, "Installed context was looked up again without changes");
        System.out.println("ASSET_SELECTION_CONTEXT_EDT_DEDUP_PASS");

        DelayedLookup old = new DelayedLookup();
        AssetSelectionContext changing = new AssetSelectionContext(explorer, old, failure::set);
        edt(() -> {
            changing.update(firstManager, firstFolder, List.of(firstFile), () -> true);
            return null;
        });
        require(old.entered.await(5, TimeUnit.SECONDS), "Old selection did not enter its lookup");
        edt(() -> {
            changing.update(secondManager, secondFolder, List.of(secondFile), () -> true);
            require(explorer.getRootContext() == Node.EMPTY && explorer.getSelectedNodes().length == 0,
                    "Project change retained a clipboard target");
            return null;
        });
        old.release.countDown();
        settle(changing);
        require(edt(() -> explorer.getRootContext().getName().equals("second")
                && explorer.getSelectedNodes()[0].getName().equals("second.txt")), "Stale project lookup replaced the current selection");
        System.out.println("ASSET_SELECTION_CONTEXT_PROJECT_SWITCH_PASS");

        DelayedLookup closing = new DelayedLookup();
        AssetSelectionContext stopped = new AssetSelectionContext(explorer, closing, failure::set);
        edt(() -> {
            stopped.update(firstManager, firstFolder, List.of(firstFile), () -> true);
            return null;
        });
        require(closing.entered.await(5, TimeUnit.SECONDS), "Closing lookup did not start");
        edt(() -> {
            stopped.clear();
            return null;
        });
        closing.release.countDown();
        settle(stopped);
        require(edt(() -> explorer.getRootContext() == Node.EMPTY), "Closing allowed a stale callback to restore nodes");

        DelayedLookup deleting = new DelayedLookup();
        AssetSelectionContext invalid = new AssetSelectionContext(explorer, deleting, failure::set);
        FileObject removed = firstFolder.createData("removed.txt");
        edt(() -> {
            invalid.update(firstManager, firstFolder, List.of(removed), () -> true);
            return null;
        });
        require(deleting.entered.await(5, TimeUnit.SECONDS), "Invalidation lookup did not start");
        removed.delete();
        deleting.release.countDown();
        settle(invalid);
        require(edt(() -> explorer.getRootContext() == Node.EMPTY), "Deleted file was published into Explorer context");
        require(failure.get() == null, "A stale lookup reported an error: " + failure.get());
        System.out.println("ASSET_SELECTION_CONTEXT_CLOSE_INVALIDATION_PASS");
        nativeActions(root, firstManager, firstFolder, firstFile, explorer, failure);
    }

    private static void nativeActions(FileObject root, ProjectAssetManager manager, FileObject folder,
            FileObject source, ExplorerManager explorer, AtomicReference<Exception> failure) throws Exception {
        AssetSelectionContext context = new AssetSelectionContext(explorer, failure::set);
        edt(() -> {
            context.update(manager, folder, List.of(source), () -> true);
            return null;
        });
        settle(context);
        require(failure.get() == null, "Native node resolution failed: " + failure.get());
        require(edt(() -> explorer.getSelectedNodes().length) == 1,
                "Native selected node was not retained under the folder root: " + edt(() -> explorer.getRootContext().getName()));
        Node selected = edt(() -> explorer.getSelectedNodes()[0]);
        require(selected.getLookup().lookup(DataObject.class).getPrimaryFile().equals(source),
                "Explorer selection lost its native DataObject");
        Transferable copied = selected.clipboardCopy();
        require(LoaderTransfer.getDataObjects(copied, LoaderTransfer.COPY)[0].getPrimaryFile().equals(source),
                "Native clipboard copy lost the source DataObject");
        FileObject target = root.createFolder("paste-target");
        edt(() -> {
            context.update(manager, target, List.of(), () -> true);
            return null;
        });
        settle(context);
        Node destination = edt(explorer::getRootContext);
        require(destination.getLookup().lookup(DataFolder.class).getPrimaryFile().equals(target),
                "Native paste context targeted the wrong directory");
        PasteType[] choices = destination.getPasteTypes(copied);
        require(choices.length > 0, "Native DataFolder paste types were unavailable");
        choices[0].paste();
        FileObject pasted = target.getFileObject(source.getNameExt());
        require(pasted != null && source.isValid(), "Native paste failed or removed the original source");
        edt(() -> {
            context.update(manager, target, List.of(pasted), () -> true);
            return null;
        });
        settle(context);
        Node pastedNode = edt(() -> explorer.getSelectedNodes()[0]);
        pastedNode.destroy();
        require(!pasted.isValid() && source.isValid(), "Native node delete used the wrong target");
        require(failure.get() == null, "Native selection failed: " + failure.get());
        edt(() -> {
            context.clear();
            return null;
        });
        System.out.println("ASSET_SELECTION_CONTEXT_NATIVE_COPY_PASTE_DELETE_PASS");
    }

    private static final class DelayedLookup implements AssetSelectionContext.NodeLookup {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();
        public AssetSelectionContext.Nodes resolve(FileObject folder, List<FileObject> files) throws Exception {
            require(!SwingUtilities.isEventDispatchThread(), "Native node lookup ran on EDT");
            calls.incrementAndGet();
            entered.countDown();
            require(release.await(10, TimeUnit.SECONDS), "Node lookup release timed out");
            Children.Array children = new Children.Array();
            Node root = new AbstractNode(children);
            root.setName(folder.getNameExt());
            List<Node> selected = files.stream().map(file -> {
                Node node = new AbstractNode(Children.LEAF);
                node.setName(file.getNameExt());
                return node;
            }).toList();
            children.add(selected.toArray(Node[]::new));
            return new AssetSelectionContext.Nodes(root, selected);
        }
    }

    private static void settle(AssetSelectionContext context) throws Exception {
        var field = AssetSelectionContext.class.getDeclaredField("worker");
        field.setAccessible(true);
        RequestProcessor worker = (RequestProcessor) field.get(context);
        require(worker.post(() -> {
        }).waitFinished(10_000), "Node lookup worker did not settle");
        edt(() -> null);
    }
    private static <T> T edt(Callable<T> callable) throws Exception {
        FutureTask<T> task = new FutureTask<>(callable);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
