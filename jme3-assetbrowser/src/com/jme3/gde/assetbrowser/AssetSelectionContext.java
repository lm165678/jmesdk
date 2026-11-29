package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.openide.explorer.ExplorerManager;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataFolder;
import org.openide.loaders.DataObject;
import org.openide.nodes.Node;
import org.openide.util.RequestProcessor;

/**
 * Resolves native file-action nodes away from Swing. Requests and Explorer
 * publication belong to EDT; a folder/project change immediately clears the
 * old context so clipboard actions cannot target the previous directory.
 */
final class AssetSelectionContext {
    record Nodes(Node root, List<Node> selected) {
    }

    @FunctionalInterface
    interface NodeLookup {
        Nodes resolve(FileObject folder, List<FileObject> selected) throws Exception;
    }

    private record FileState(FileObject file, String path, long modified, long size) {
        FileState(FileObject file) {
            this(file, file.getPath(), file.lastModified().getTime(), file.getSize());
        }

        boolean valid(FileObject folder) {
            return file.isValid() && path.equals(file.getPath()) && FileUtil.isParentOf(folder, file)
                    && modified == file.lastModified().getTime() && size == file.getSize();
        }
    }

    private record Selection(ProjectAssetManager manager, FileObject folder, String path, List<FileState> files) {
        boolean matches(Selection other) {
            return other != null && manager == other.manager && folder.equals(other.folder)
                    && path.equals(other.path) && files.equals(other.files);
        }

        boolean valid() {
            return folder.isValid() && folder.isFolder() && path.equals(folder.getPath())
                    && files.stream().allMatch(file -> file.valid(folder));
        }
    }

    private final ExplorerManager explorer;
    private final NodeLookup lookup;
    private final Consumer<Exception> failure;
    private final RequestProcessor worker = new RequestProcessor("Asset selection context", 1, false);
    private Selection requested;
    private RequestProcessor.Task task;
    private long generation;

    AssetSelectionContext(ExplorerManager explorer, Consumer<Exception> failure) {
        this(explorer, AssetSelectionContext::resolve, failure);
    }

    AssetSelectionContext(ExplorerManager explorer, NodeLookup lookup, Consumer<Exception> failure) {
        this.explorer = explorer;
        this.lookup = lookup;
        this.failure = failure;
    }

    void update(ProjectAssetManager manager, FileObject folder, List<FileObject> files,
            BooleanSupplier stillCurrent) {
        if (manager == null || folder == null || !folder.isValid() || !folder.isFolder()) {
            clear();
            return;
        }
        List<FileObject> selected = List.copyOf(files);
        Selection selection = new Selection(manager, folder, folder.getPath(), selected.stream().map(FileState::new).toList());
        if (selection.matches(requested)) {
            return;
        }
        clear();
        requested = selection;
        long ticket = generation;
        task = worker.post(() -> {
            Nodes nodes;
            try {
                nodes = lookup.resolve(folder, selected);
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> {
                    if (ticket != generation || requested != selection) {
                        return;
                    }
                    requested = null;
                    if (selection.valid() && stillCurrent.getAsBoolean()) {
                        failure.accept(error);
                    }
                });
                return;
            }
            SwingUtilities.invokeLater(() -> {
                if (ticket != generation || requested != selection) {
                    return;
                }
                if (!selection.valid() || !stillCurrent.getAsBoolean()) {
                    requested = null;
                    return;
                }
                try {
                    explorer.setRootContext(nodes.root());
                    explorer.setSelectedNodes(nodes.selected().toArray(Node[]::new));
                } catch (Exception error) {
                    clear();
                    failure.accept(error);
                }
            });
        });
    }

    void clear() {
        generation++;
        requested = null;
        if (task != null) {
            task.cancel();
            task = null;
        }
        explorer.setRootContext(Node.EMPTY);
    }

    private static Nodes resolve(FileObject folder, List<FileObject> files) throws Exception {
        Node root = DataFolder.findFolder(folder).getNodeDelegate();
        List<Node> selected = new ArrayList<>();
        for (FileObject file : files) {
            if (file.isValid() && FileUtil.isParentOf(folder, file)) {
                selected.add(findNode(root, folder, file));
            }
        }
        return new Nodes(root, List.copyOf(selected));
    }

    private static Node findNode(Node root, FileObject folder, FileObject file) throws IOException {
        Node current = root;
        FileObject path = folder;
        String relative = FileUtil.getRelativePath(folder, file);
        for (String segment : relative.split("/")) {
            path = path.getFileObject(segment);
            Node found = null;
            // Explorer requires nodes from this root's children, including their parent chain.
            for (Node child : current.getChildren().getNodes(true)) {
                DataObject data = child.getLookup().lookup(DataObject.class);
                if (data != null && data.getPrimaryFile().equals(path)) {
                    found = child;
                    break;
                }
            }
            if (found == null) {
                throw new IOException("Asset is no longer available in its folder: " + file.getPath());
            }
            current = found;
        }
        return current;
    }
}
