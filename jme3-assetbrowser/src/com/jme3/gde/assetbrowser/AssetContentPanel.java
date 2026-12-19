package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.assets.SpatialAssetDataObject;
import com.jme3.gde.core.assets.FilterDataObject;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.texturetools.GeneratedTextures;
import com.jme3.gde.scenecomposer.SceneComposerTopComponent;
import com.jme3.gde.textureeditor.ImageEditorTopComponent;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.tree.*;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.api.project.ui.OpenProjects;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileUtil;
import java.io.IOException;
import org.openide.cookies.EditCookie;
import org.openide.cookies.OpenCookie;
import org.openide.filesystems.*;
import org.openide.loaders.DataObject;
import org.openide.util.NbBundle;
import org.openide.util.RequestProcessor;
import org.openide.windows.TopComponent;

/**
 * Content browser rooted at the project's configured Assets directory. Small
 * resizable controls, virtualized cells, bounded thumbnail work and debounced
 * filesystem refresh keep browsing independent of the active scene editor.
 * Normal browsing lists immediate child folders first, then files; searches
 * include descendants. Double-click/Enter opens folders and synchronizes the tree,
 * or opens a file in its editor. Type filters keep folder navigation available.
 * Immediate folders/files are published before the recursive search index;
 * filesystem watching and node discovery must not delay that first listing.
 * GUI thumbnails render the first Nifty screen without game controllers;
 * standalone shader files show source because they need a material context.
 * File actions use NetBeans Explorer/DataObject operations, including delete
 * confirmation and project template context. Dragging a model/material transfers
 * its source identity so the scene can reject assets from a different project.
 * <pre>
 * 第一步：选择 Assets 子目录，右键 New File 使用项目的 JME3 资产模板。
 * 新建文件夹：右键目录或空白处选择 New Folder；目录树右键复制/删除作用于该目录。
 * 重命名资源：右键文件或目录选择 Rename（保留扩展名）；生成纹理的 dds 目录受登记表保护而禁用，
 * 需重命名源纹理并重新转换，避免 J3O 中的逻辑纹理 key 与物理输出失配。
 * 第二步：选择资产，Ctrl+C / Ctrl+V 复制粘贴，Delete 使用标准删除确认。
 * 第三步：双击资产打开编辑器，拖动模型或材质到当前项目的 3D Viewer。
 * 第四步：源模型右键 Convert to J3O 配置导出，取消不会写入文件。
 * 第五步：右键 Dependencies 查看该资产的实际加载/内嵌引用及间接依赖。
 * 点击路径打开资产；引用资源用右箭头定位，引用当前资源的项目资产用左箭头定位。定位后关闭依赖窗口。
 * 普通保存只更新相关文件和依赖缩略图，目录增删更新目录树；Refresh 可主动全量重建缓存。
 * </pre>
 */
public final class AssetContentPanel extends JPanel implements org.openide.explorer.ExplorerManager.Provider {
    private record ProjectItem(ProjectAssetManager manager, String title) {
        @Override public String toString() { return title; }
    }
    private record Entry(FileObject file, String path, AssetKind kind) {
        @Override public String toString() { return file.getNameExt(); }
    }
    private record Folder(String path) {
        @Override public String toString() {
            int slash = path.lastIndexOf('/');
            return path.isEmpty() ? "Assets" : path.substring(slash + 1);
        }
    }
    private final JComboBox<ProjectItem> projects = new JComboBox<>();
    private final JCheckBox hideOriginals = new JCheckBox(text("HideOriginals"), true);
    private final JTextField search = new JTextField(18);
    private final JComboBox<String> types = new JComboBox<>();
    private final JTree folders = new JTree(new DefaultMutableTreeNode(new Folder("")));
    private final org.openide.explorer.ExplorerManager explorer = new org.openide.explorer.ExplorerManager();
    private final AssetSelectionContext selectionContext = new AssetSelectionContext(explorer, this::report);
    private FileObject folderMenuTarget;
    private Action copyAsset;
    private Action pasteAsset;
    private Action deleteAsset;

    @Override
    public org.openide.explorer.ExplorerManager getExplorerManager() {
        return explorer;
    }

    private final DefaultListModel<Entry> entries = new DefaultListModel<>();
    private final JList<Entry> grid = new JList<>(entries);
    private final JLabel status = new JLabel(" ");
    private final JLabel heap = new JLabel(" ");
    private final AssetInspector inspector = new AssetInspector(this::updateSelectionStatus);
    private final javax.swing.Timer heapTimer = new javax.swing.Timer(1500, event -> updateHeap());
    private String catalogStatus = " ";
    private final RequestProcessor io = new RequestProcessor("Asset catalog", 1, true);
    private final RequestProcessor browsing = new RequestProcessor("Asset folder listing", 2, true);
    private final RequestProcessor indexing = new RequestProcessor("Asset search index", 2, true);
    private final RequestProcessor watching = new RequestProcessor("Asset browser watching", 1, true);
    private RequestProcessor.Task indexTask;
    private final Set<String> requestedDirectories = new HashSet<>();
    private final javax.swing.Timer refreshTimer = new javax.swing.Timer(350, event -> refreshChanged());
    private final javax.swing.Timer searchTimer = new javax.swing.Timer(180, event -> filter());
    private final RequestProcessor referenceWorker = new RequestProcessor("Asset reverse references", 1, true);
    private final AssetReferenceIndex referenceIndex = new AssetReferenceIndex();
    private AssetThumbnails thumbnails;
    private final BufferedImage pendingImage = AssetThumbnails.card("...", "", new Color(89, 133, 180));
    private List<Entry> all = List.of();
    private volatile ProjectAssetManager manager;
    private File watched;
    private File registeredWatch;
    private boolean watchRequested;
    private volatile long watchGeneration;
    private String directory = "";
    private final Map<String, Entry> catalog = new HashMap<>();
    private final Set<String> catalogDirectories = new HashSet<>();
    private final Map<String, Boolean> changedPaths = new LinkedHashMap<>();
    private boolean catalogLoading;
    private final Set<JDialog> dependencyDialogs = new HashSet<>();
    private String revealedPath;
    private volatile long generation;
    private volatile boolean active;
    private boolean rebuildingTree;
    private boolean changingProjects;
    private boolean rebuildingGrid;
    private int tileSize = 96;
    private final PropertyChangeListener projectListener = event -> {
        if (event.getPropertyName() == null
                || OpenProjects.PROPERTY_OPEN_PROJECTS.equals(event.getPropertyName())
                || OpenProjects.PROPERTY_MAIN_PROJECT.equals(event.getPropertyName())) {
            SwingUtilities.invokeLater(this::reloadProjects);
        }
    };
    private final FileChangeListener filesListener = new FileChangeAdapter() {
        private void changed(FileEvent event, String previous) {
            FileObject changedFile = event.getFile();
            String absolute = changedFile.getPath();
            boolean folder = event.getFile().isFolder();
            SwingUtilities.invokeLater(() -> {
                FileObject root = manager == null ? null : manager.getAssetFolder();
                if (!active || root == null) {
                    return;
                }
                String path = FileUtil.getRelativePath(root, changedFile);
                if (path == null && absolute.startsWith(root.getPath() + "/")) {
                    path = absolute.substring(root.getPath().length() + 1);
                }
                if (path == null || path.isEmpty()) {
                    return;
                }
                if (previous != null) {
                    queueChange(path.substring(0, path.lastIndexOf('/') + 1) + previous, folder);
                }
                queueChange(path, folder);
            });
        }
        @Override public void fileChanged(FileEvent event) { changed(event, null); }
        @Override public void fileDataCreated(FileEvent event) { changed(event, null); }
        @Override public void fileFolderCreated(FileEvent event) { changed(event, null); }
        @Override public void fileDeleted(FileEvent event) { changed(event, null); }
        @Override public void fileRenamed(FileRenameEvent event) {
            changed(event, event.getExt().isEmpty() ? event.getName() : event.getName() + "." + event.getExt());
        }
    };

    private void queueChange(String path, boolean folder) {
        if (!GeneratedTextures.MANIFEST.equals(path)
                && Arrays.stream(path.split("/")).anyMatch(part -> part.startsWith("."))) {
            return;
        }
        changedPaths.merge(path, folder || catalogDirectories.contains(path), Boolean::logicalOr);
        refreshTimer.restart();
    }

    private void refreshChanged() {
        if (!active || catalogLoading || manager == null || changedPaths.isEmpty()) {
            return;
        }
        Map<String, Boolean> changes = new LinkedHashMap<>(changedPaths);
        changedPaths.clear();
        thumbnails.invalidate(changes);
        if (changes.containsValue(true)) {
            scan();
            return;
        }
        FileObject root = manager.getAssetFolder();
        ProjectAssetManager project = manager;
        long ticket = generation;
        io.post(() -> {
            Map<String, Entry> updated = new HashMap<>();
            for (String path : changes.keySet()) {
                FileObject file = root.getFileObject(path);
                if (file != null && file.isData() && !isSidecar(file)) {
                    updated.put(path, new Entry(file, path, AssetKind.of(file)));
                }
            }
            SwingUtilities.invokeLater(() -> {
                if (!active || project != manager || ticket != generation) {
                    return;
                }
                for (String path : changes.keySet()) {
                    catalog.remove(path);
                }
                catalog.putAll(updated);
                all = sorted(catalog.values());
                filter();
                grid.repaint();
                showSelected();
            });
        });
    }

    private static List<Entry> sorted(Collection<Entry> entries) {
        List<Entry> result = new ArrayList<>(entries);
        result.sort(Comparator.comparing((Entry entry) -> !entry.file().isFolder())
                .thenComparing(Entry::path, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::path));
        return List.copyOf(result);
    }

    private static boolean isSidecar(FileObject file) {
        return file.getExt().equalsIgnoreCase("j3odata") || file.getExt().equalsIgnoreCase("bin");
    }

    public AssetContentPanel() {
        super(new BorderLayout(4, 4));
        setMinimumSize(new Dimension(0, 100));
        setPreferredSize(new Dimension(800, 260));
        setBorder(BorderFactory.createEmptyBorder(4, 5, 4, 5));
        refreshTimer.setRepeats(false);
        searchTimer.setRepeats(false);
        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        projects.setPreferredSize(new Dimension(170, 26));
        projects.setMaximumSize(new Dimension(230, 26));
        search.setToolTipText(text("SearchTip"));
        types.addItem(text("AllTypes"));
        for (AssetKind kind : AssetKind.values()) {
            types.addItem(text(kind.name()));
        }
        JButton refresh = new JButton(text("Refresh"));
        refresh.addActionListener(event -> {
            if (thumbnails != null) {
                thumbnails.invalidateAll();
            }
            scan();
        });
        JSlider size = new JSlider(64, 160, tileSize);
        size.setPreferredSize(new Dimension(85, 24));
        size.setToolTipText(text("TileSize"));
        size.addChangeListener(event -> {
            tileSize = size.getValue();
            grid.setFixedCellWidth(tileSize + 18);
            grid.setFixedCellHeight(tileSize + 39);
        });
        JCheckBox showPreview = new JCheckBox(text("Preview"), false);
        showPreview.setToolTipText(text("PreviewTip"));
        com.jme3.gde.core.util.OverflowToolbar.install(bar,
                new Component[]{projects}, new Component[]{new JLabel(text("Search")), search},
                new Component[]{types}, new Component[]{refresh}, new Component[]{size},
                new Component[]{showPreview}, new Component[]{hideOriginals});
        hideOriginals.addActionListener(event -> filter());
        add(bar, BorderLayout.NORTH);
        grid.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        grid.setVisibleRowCount(-1);
        grid.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        grid.setFixedCellWidth(tileSize + 18);
        grid.setFixedCellHeight(tileSize + 39);
        grid.setCellRenderer(new Cell());
        grid.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && !rebuildingGrid) {
                folderMenuTarget = null;
                showSelected();
                syncAssetSelection();
            }
        });
        installAssetActions();
        grid.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent event) { popup(event); }
            @Override public void mouseReleased(MouseEvent event) { popup(event); }
            @Override public void mouseClicked(MouseEvent event) {
                int index = grid.locationToIndex(event.getPoint());
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2 && index >= 0
                        && grid.getCellBounds(index, index).contains(event.getPoint())) {
                    open(entries.get(index));
                }
            }
        });
        grid.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openAsset");
        grid.getActionMap().put("openAsset", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { open(grid.getSelectedValue()); }
        });
        ToolTipManager.sharedInstance().registerComponent(grid);
        JScrollPane gridScroll = new JScrollPane(grid);
        gridScroll.setTransferHandler(grid.getTransferHandler());
        gridScroll.getViewport().setTransferHandler(grid.getTransferHandler());
        gridScroll.getVerticalScrollBar().setUnitIncrement(28);
        folders.setRootVisible(true);
        folders.addTreeSelectionListener(event -> {
            if (rebuildingTree) {
                return;
            }
            Object value = folders.getLastSelectedPathComponent();
            if (value instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof Folder folder) {
                directory = folder.path();
                syncAssetSelection();
                filter();
                if (catalogLoading) {
                    listDirectory(manager, generation, directory, false);
                }
            }
        });
        folders.addMouseListener(new MouseAdapter() {
            private void showFolderMenu(MouseEvent event) {
                if (!event.isPopupTrigger()) {
                    return;
                }
                var path = folders.getPathForLocation(event.getX(), event.getY());
                if (path != null) {
                    folders.setSelectionPath(path);
                    grid.clearSelection();
                    syncAssetSelection();
                    folderMenuTarget = currentFolder();
                    showAssetPopup(folders, event.getX(), event.getY());
                }
            }
            @Override public void mousePressed(MouseEvent event) { showFolderMenu(event); }
            @Override public void mouseReleased(MouseEvent event) { showFolderMenu(event); }
        });
        JScrollPane treeScroll = new JScrollPane(folders);
        treeScroll.setMinimumSize(new Dimension(0, 0));
        treeScroll.setPreferredSize(new Dimension(170, 160));
        JSplitPane content = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, gridScroll, inspector);
        content.setResizeWeight(1);
        // Give the asset grid the full width while the preview is closed.
        // Reserve inspector space only when the user opens the preview.
        inspector.setVisible(false);
        content.setDividerSize(0);
        showPreview.addActionListener(event -> {
            boolean visible = showPreview.isSelected();
            inspector.setVisible(visible);
            content.setDividerSize(visible ? 5 : 0);
            if (visible) {
                content.setDividerLocation(Math.max(0, content.getWidth() - 305));
                showSelected();
            } else {
                inspector.clear();
                updateSelectionStatus();
            }
            content.revalidate();
            content.repaint();
        });
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treeScroll, content);
        split.setResizeWeight(0);
        split.setDividerSize(5);
        split.setDividerLocation(170);
        add(split, BorderLayout.CENTER);
        JPanel footer = new JPanel(new BorderLayout(10, 0));
        footer.add(status, BorderLayout.CENTER);
        footer.add(heap, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
        projects.addActionListener(event -> { if (!changingProjects) { chooseProject(); } });
        types.addActionListener(event -> filter());
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void removeUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void changedUpdate(DocumentEvent event) { searchTimer.restart(); }
        });
    }

    static String text(String key) {
        return NbBundle.getMessage(AssetContentPanel.class, "Content." + key);
    }

    public void start() {
        if (active) { return; }
        active = true;
        thumbnails = new AssetThumbnails();
        updateHeap();
        heapTimer.start();
        OpenProjects.getDefault().addPropertyChangeListener(projectListener);
        reloadProjects();
    }

    private void closeDependencies() {
        for (JDialog dialog : List.copyOf(dependencyDialogs)) {
            dialog.dispose();
        }
        dependencyDialogs.clear();
    }

    public void stop() {
        closeDependencies();
        active = false;
        selectionContext.clear();
        generation++;
        if (indexTask != null) {
            indexTask.cancel();
        }
        refreshTimer.stop();
        searchTimer.stop();
        heapTimer.stop();
        inspector.clear();
        OpenProjects.getDefault().removePropertyChangeListener(projectListener);
        unwatch();
        if (thumbnails != null) { thumbnails.close(); }
    }

    private void reloadProjects() {
        if (!active) { return; }
        ProjectAssetManager previous = manager;
        changingProjects = true;
        projects.removeAllItems();
        int selected = 0;
        for (Project project : OpenProjects.getDefault().getOpenProjects()) {
            ProjectAssetManager assets = project.getLookup().lookup(ProjectAssetManager.class);
            if (assets != null) {
                projects.addItem(new ProjectItem(assets, ProjectUtils.getInformation(project).getDisplayName()));
                if (assets == previous || (previous == null && project == OpenProjects.getDefault().getMainProject())) {
                    selected = projects.getItemCount() - 1;
                }
            }
        }
        if (projects.getItemCount() > 0) { projects.setSelectedIndex(selected); }
        changingProjects = false;
        ProjectItem item = (ProjectItem) projects.getSelectedItem();
        if (item == null || item.manager() != manager) {
            chooseProject();
        }
    }

    private void unwatch() {
        watched = null;
        watchRequested = false;
        watchGeneration++;
        watching.post(() -> {
            if (registeredWatch != null) {
                FileUtil.removeRecursiveListener(filesListener, registeredWatch);
                registeredWatch = null;
            }
        });
    }

    private void watch(ProjectAssetManager assets, FileObject root) {
        if (watchRequested) {
            return;
        }
        watchRequested = true;
        watched = FileUtil.toFile(root);
        File disk = watched;
        long ticket = watchGeneration;
        Project owner = assets.getProject();
        watching.post(() -> {
            if (!active || manager != assets || ticket != watchGeneration
                    || (owner != null && !OpenProjects.getDefault().isProjectOpen(owner))) {
                return;
            }
            // The importer outlives this browser while its project remains open.
            com.jme3.gde.core.assets.ExternalAssetImport.watchOpenProject(assets);
            if (disk == null || !active || manager != assets || ticket != watchGeneration) {
                return;
            }
            try {
                FileUtil.addRecursiveListener(filesListener, disk,
                        () -> !active || manager != assets || ticket != watchGeneration);
                if (!active || manager != assets || ticket != watchGeneration) {
                    FileUtil.removeRecursiveListener(filesListener, disk);
                } else {
                    registeredWatch = disk;
                }
            } catch (RuntimeException failure) {
                java.util.logging.Logger.getLogger(AssetContentPanel.class.getName())
                        .log(java.util.logging.Level.WARNING, "Could not watch asset directory", failure);
            }
        });
    }

    private void chooseProject() {
        closeDependencies();
        unwatch();
        inspector.clear();
        grid.clearSelection();
        ProjectItem item = (ProjectItem) projects.getSelectedItem();
        manager = item == null ? null : item.manager();
        directory = "";
        changedPaths.clear();
        catalog.clear();
        catalogDirectories.clear();
        all = List.of();
        entries.clear();
        folderMenuTarget = null;
        rebuildTree();
        revealedPath = null;
        syncAssetSelection();
        scan();
    }

    private void scan() {
        long ticket = ++generation;
        if (indexTask != null) {
            indexTask.cancel();
        }
        requestedDirectories.clear();
        ProjectAssetManager assets = manager;
        FileObject root = assets == null ? null : assets.getAssetFolder();
        if (root == null) {
            catalogLoading = false;
            catalog.clear();
            catalogDirectories.clear();
            all = List.of();
            entries.clear();
            folders.setModel(new DefaultTreeModel(new DefaultMutableTreeNode(new Folder(""))));
            catalogStatus = text("NoProject");
            updateSelectionStatus();
            return;
        }
        catalogLoading = true;
        catalogStatus = text("Scanning");
        updateSelectionStatus();
        listDirectory(assets, ticket, directory, true);
    }

    private boolean current(ProjectAssetManager assets, long ticket) {
        return active && manager == assets && generation == ticket;
    }

    private void listDirectory(ProjectAssetManager assets, long ticket, String path, boolean startIndex) {
        if (assets == null || !requestedDirectories.add(path)) {
            return;
        }
        browsing.post(() -> {
            if (!current(assets, ticket)) {
                return;
            }
            FileObject root = assets.getAssetFolder();
            FileObject folder = root == null || path.isEmpty() ? root : root.getFileObject(path);
            List<Entry> children = new ArrayList<>();
            List<FileObject> files = new ArrayList<>();
            if (folder != null && inside(root, folder, null)) {
                for (FileObject file : folder.getChildren()) {
                    if (com.jme3.gde.core.assets.WorldAssetGuard.isManagedPath(file)) {
                        continue;
                    }
                    if (!current(assets, ticket)) {
                        return;
                    }
                    if (file.getNameExt().startsWith(".")) {
                        continue;
                    }
                    String relative = FileUtil.getRelativePath(root, file);
                    if (relative == null) {
                        continue;
                    }
                    if (file.isFolder()) {
                        children.add(new Entry(file, relative, AssetKind.OTHER));
                    } else if (!isSidecar(file)) {
                        files.add(file);
                    }
                }
            }
            List<Entry> folderEntries = List.copyOf(children);
            SwingUtilities.invokeLater(() -> publishChildren(assets, ticket, path, folderEntries, false));
            for (FileObject file : files) {
                if (!current(assets, ticket)) {
                    return;
                }
                String relative = FileUtil.getRelativePath(root, file);
                if (relative != null && file.isValid()) {
                    children.add(new Entry(file, relative, AssetKind.of(file)));
                }
            }
            SwingUtilities.invokeLater(() -> publishChildren(assets, ticket, path, children, true));
            if (startIndex) {
                SwingUtilities.invokeLater(() -> {
                    if (current(assets, ticket)) {
                        indexTask = indexing.post(() -> index(assets, root, ticket));
                    }
                });
            }
        });
    }

    private void publishChildren(ProjectAssetManager assets, long ticket, String path,
            List<Entry> children, boolean complete) {
        if (!current(assets, ticket) || !catalogLoading) {
            return;
        }
        if (complete) {
            catalog.entrySet().removeIf(item -> parentPath(item.getKey()).equals(path));
        }
        for (Entry entry : children) {
            catalog.put(entry.path(), entry);
            if (entry.file().isFolder()) {
                catalogDirectories.add(entry.path());
            }
        }
        all = sorted(catalog.values());
        rebuildTree();
        filter();
        if (!complete && !watchRequested && assets.getAssetFolder() != null) {
            watch(assets, assets.getAssetFolder());
        }
    }

    private static String parentPath(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    private void index(ProjectAssetManager assets, FileObject root, long ticket) {
        List<Entry> found = new ArrayList<>();
        SortedSet<String> dirs = new TreeSet<>();
        collect(root, root, found, dirs, new HashSet<>(), assets, ticket);
        found.sort(Comparator.comparing((Entry entry) -> !entry.file().isFolder())
                .thenComparing(Entry::path, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Entry::path));
        found.removeIf(entry -> !entry.file().isFolder() && isSidecar(entry.file()));
        SwingUtilities.invokeLater(() -> {
            if (!current(assets, ticket)) {
                return;
            }
            catalogLoading = false;
            catalog.clear();
            found.forEach(entry -> catalog.put(entry.path(), entry));
            catalogDirectories.clear();
            catalogDirectories.addAll(dirs);
            all = List.copyOf(found);
            rebuildTree();
            if (!changedPaths.isEmpty()) {
                refreshTimer.restart();
            }
            filter();
        });
    }

    private void rebuildTree() {
        rebuildingTree = true;
        try {
            DefaultMutableTreeNode tree = new DefaultMutableTreeNode(new Folder(""));
            Map<String, DefaultMutableTreeNode> nodes = new HashMap<>();
            nodes.put("", tree);
            for (String dir : new TreeSet<>(catalogDirectories)) {
                DefaultMutableTreeNode node = new DefaultMutableTreeNode(new Folder(dir));
                DefaultMutableTreeNode parent = nodes.get(parentPath(dir));
                if (parent != null) {
                    parent.add(node);
                    nodes.put(dir, node);
                }
            }
            Set<String> expanded = new HashSet<>();
            var paths = folders.getExpandedDescendants(new TreePath(folders.getModel().getRoot()));
            while (paths != null && paths.hasMoreElements()) {
                var old = (DefaultMutableTreeNode) paths.nextElement().getLastPathComponent();
                if (old.getUserObject() instanceof Folder folder) {
                    expanded.add(folder.path());
                }
            }
            folders.setModel(new DefaultTreeModel(tree));
            for (String path : expanded) {
                DefaultMutableTreeNode node = nodes.get(path);
                if (node != null) {
                    folders.expandPath(new TreePath(node.getPath()));
                }
            }
            DefaultMutableTreeNode selected = nodes.getOrDefault(directory, tree);
            if (!catalogLoading) {
                directory = ((Folder) selected.getUserObject()).path();
            }
            folders.setSelectionPath(new TreePath(selected.getPath()));
        } finally {
            rebuildingTree = false;
        }
    }

    private void collect(FileObject root, FileObject folder, List<Entry> found, Set<String> dirs, Set<Path> visited,
            ProjectAssetManager assets, long ticket) {
        if (!current(assets, ticket) || !inside(root, folder, visited)) {
            return;
        }
        for (FileObject file : folder.getChildren()) {
            if (com.jme3.gde.core.assets.WorldAssetGuard.isManagedPath(file)) {
                continue;
            }
            if (!current(assets, ticket)) {
                return;
            }
            if (file.getNameExt().startsWith(".")) {
                continue;
            }
            String relative = FileUtil.getRelativePath(root, file);
            if (relative == null) {
                continue;
            }
            if (file.isFolder()) {
                dirs.add(relative);
                found.add(new Entry(file, relative, AssetKind.OTHER));
                collect(root, file, found, dirs, visited, assets, ticket);
            } else {
                found.add(new Entry(file, relative, AssetKind.of(file)));
            }
        }
    }

    private static boolean inside(FileObject root, FileObject folder, Set<Path> visited) {
        if (root == null || folder == null || !root.isValid() || !folder.isValid()) {
            return false;
        }
        try {
            File local = FileUtil.toFile(folder);
            File base = FileUtil.toFile(root);
            if (local == null || base == null) {
                return true;
            }
            Path real = local.toPath().toRealPath();
            return real.startsWith(base.toPath().toRealPath()) && (visited == null || visited.add(real));
        } catch (IOException failure) {
            return false;
        }
    }

    /**
     * 第一步：默认隐藏外部图片和模型源文件，文件夹仍可导航。
     * 第二步：取消 Hide original assets 可查看源文件；此开关不删除文件。
     */
    private static boolean isOriginalAsset(String extension) {
        return switch (extension.toLowerCase(Locale.ROOT)) {
            case "png", "jpg", "jpeg", "bmp", "tga", "gif", "tif", "tiff",
                    "mp3", "mp4", "m4a", "aac", "flac", "hdr", "exr", "fbx", "gltf", "glb", "bin", "obj", "mtl", "dae", "blend", "3ds" -> true;
            default -> false;
        };
    }
    private void filter() {
        Entry selected = grid.getSelectedValue();
        rebuildingGrid = true;
        entries.clear();
        String query = search.getText().trim().toLowerCase(Locale.ROOT);
        int type = types.getSelectedIndex() - 1;
        for (Entry entry : all) {
            int slash = entry.path().lastIndexOf('/');
            String parent = slash < 0 ? "" : entry.path().substring(0, slash);
            boolean location = query.isEmpty() ? parent.equals(directory)
                    : directory.isEmpty() || entry.path().startsWith(directory + "/");
            if (hideOriginals.isSelected() && !entry.file().isFolder()
                    && isOriginalAsset(entry.file().getExt()) && !entry.path().equals(revealedPath)) {
                continue;
            }
            if (location && entry.path().toLowerCase(Locale.ROOT).contains(query)
                    && (entry.file().isFolder() || type < 0 || entry.kind().ordinal() == type)) {
                entries.addElement(entry);
            }
        }
        if (selected != null) { grid.setSelectedValue(selected, false); }
        rebuildingGrid = false;
        catalogStatus = "Assets/" + directory + "  —  " + entries.size() + " " + text("Assets")
                + (catalogLoading ? "  —  " + text("Scanning") : "");
        showSelected();
        syncAssetSelection();
    }

    private AssetThumbnails.Result image(Entry entry) {
        if (entry.file().isFolder() || manager == null || thumbnails == null || !active) { return null; }
        return thumbnails.request(manager, entry.file(), entry.path(), result -> {
            if (active) {
                grid.repaint();
                if (entry.equals(grid.getSelectedValue())) { showSelected(); }
            }
        });
    }

    private void showSelected() {
        Entry entry = grid.getSelectedValue();
        updateSelectionStatus();
        if (!active || !inspector.isVisible()) {
            return;
        }
        if (entry == null) {
            inspector.clear();
            return;
        }
        inspector.select(manager, entry.file(), entry.path(), entry.kind(), thumbnails.version(entry.path()));
        if (!entry.file().isFolder() && entry.kind() != AssetKind.TEXTURE) {
            AssetThumbnails.Result result = image(entry);
            inspector.poster(result == null ? pendingImage : result.image());
        }
    }

    private void updateSelectionStatus() {
        Entry entry = grid.getSelectedValue();
        String message = catalogStatus;
        if (entry != null && !entry.file().isFolder()) {
            message += "  —  " + entry.file().getNameExt() + "  ·  " + text("PreviewFile")
                    + " " + AssetInspector.units(entry.file().getSize());
            long estimate = inspector.memoryBytes();
            message += "  ·  " + text("PreviewMemory") + " " + (estimate < 0 ? "—" : AssetInspector.units(estimate));
        }
        status.setText(message);
    }

    private void updateHeap() {
        Runtime runtime = Runtime.getRuntime();
        heap.setText(text("PreviewHeap") + " " + AssetInspector.units(runtime.totalMemory() - runtime.freeMemory())
                + " / " + AssetInspector.units(runtime.maxMemory()));
    }

    private final class Cell extends JPanel implements ListCellRenderer<Entry> {
        private final JLabel icon = new JLabel("", SwingConstants.CENTER);
        private final JLabel label = new JLabel("", SwingConstants.CENTER);
        Cell() {
            super(new BorderLayout(0, 4));
            add(icon, BorderLayout.CENTER);
            add(label, BorderLayout.SOUTH);
        }
        @Override public Component getListCellRendererComponent(JList<? extends Entry> list, Entry entry,
                int index, boolean selected, boolean focus) {
            AssetThumbnails.Result result = image(entry);
            icon.setIcon(entry.file().isFolder() ? new FolderThumb(tileSize)
                    : new Thumb(result == null ? pendingImage : result.image(), tileSize));
            label.setText(entry.file().getNameExt());
            label.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
            setToolTipText(entry.path() + " — " + text(entry.file().isFolder() ? "Folder" : entry.kind().name()));
            return this;
        }
    }

    /** Uses the IDE's folder icon without submitting a thumbnail job. */
    private record FolderThumb(int size) implements Icon {
        @Override public int getIconWidth() { return size; }
        @Override public int getIconHeight() { return size; }
        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Icon icon = UIManager.getIcon("FileView.directoryIcon");
            if (icon == null) {
                icon = UIManager.getIcon("Tree.closedIcon");
            }
            if (icon == null) {
                return;
            }
            Graphics2D g = (Graphics2D) graphics.create();
            double scale = Math.min(size * .65, 64) / Math.max(icon.getIconWidth(), icon.getIconHeight());
            g.translate(x + (size - icon.getIconWidth() * scale) / 2,
                    y + (size - icon.getIconHeight() * scale) / 2);
            g.scale(scale, scale);
            icon.paintIcon(component, g, 0, 0);
            g.dispose();
        }
    }

    private void openFolder(Entry entry) {
        directory = entry.path();
        search.setText("");
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) folders.getModel().getRoot();
        var descendants = root.depthFirstEnumeration();
        while (descendants.hasMoreElements()) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) descendants.nextElement();
            if (node.getUserObject() instanceof Folder folder && folder.path().equals(directory)) {
                TreePath path = new TreePath(node.getPath());
                folders.setSelectionPath(path);
                folders.scrollPathToVisible(path);
                break;
            }
        }
        filter();
        syncAssetSelection();
        grid.ensureIndexIsVisible(0);
    }

    private record Thumb(BufferedImage image, int size) implements Icon {
        @Override public int getIconWidth() { return size; }
        @Override public int getIconHeight() { return size; }
        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, x, y, size, size, null);
            g.dispose();
        }
    }

    private FileObject currentFolder() {
        return manager == null ? null : directory.isEmpty() ? manager.getAssetFolder()
                : manager.getAssetFolder().getFileObject(directory);
    }

    private void syncAssetSelection() {
        FileObject folder = currentFolder();
        ProjectAssetManager owner = manager;
        List<FileObject> files = grid.getSelectedValuesList().stream().map(Entry::file)
                .filter(file -> file.isValid() && folder != null && FileUtil.isParentOf(folder, file)).toList();
        selectionContext.update(owner, folder, files, () -> active && owner == manager
                && Objects.equals(folder, currentFolder()) && files.equals(grid.getSelectedValuesList().stream()
                        .map(Entry::file).filter(file -> file.isValid() && folder != null
                                && FileUtil.isParentOf(folder, file)).toList()));
    }

    private java.util.List<Entry> selectedFileEntries() {
        FileObject target = folderMenuTarget;
        if (target != null) {
            if (!target.isValid() || target.equals(manager.getAssetFolder())) {
                return java.util.List.of();
            }
            return java.util.List.of(new Entry(target,
                    FileUtil.getRelativePath(manager.getAssetFolder(), target), null));
        }
        return grid.getSelectedValuesList();
    }

    /** Creates a direct child of this folder. The name must be a single path component. */
    private void createFolder(FileObject parent) {
        NotifyDescriptor.InputLine input = new NotifyDescriptor.InputLine(
                "Folder name", "New Folder");
        if (!NotifyDescriptor.OK_OPTION.equals(DialogDisplayer.getDefault().notify(input))) {
            return;
        }
        String name = input.getInputText().trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")
                || name.indexOf('/') >= 0 || name.indexOf((char) 92) >= 0) {
            report(new java.io.IOException("Enter a single asset name."));
            return;
        }
        io.post(() -> {
            try {
                if (parent.getFileObject(name) != null) {
                    throw new java.io.IOException("A file or folder with this name already exists.");
                }
                parent.createFolder(name);
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> report(error));
            } finally {
                SwingUtilities.invokeLater(this::scan);
            }
        });
    }

    /** Keeps generated DDS files and their own folder fixed during rename. */
    private boolean isGeneratedRenameTarget(FileObject folder) {
        File local = FileUtil.toFile(folder);
        if (local == null) {
            return false;
        }
        GeneratedTextures store = GeneratedTextures.containing(local.toPath());
        if (store == null) {
            return false;
        }
        try {
            return folder.isFolder()
                    ? store.isGeneratedOutputDirectory(local.toPath()) : store.containsGenerated(local.toPath());
        } catch (java.io.IOException error) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    text("RenameFailed") + ": " + error.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
            // Refuse the rename when we cannot verify ownership.
            return true;
        }
    }

    /** Finds the asset to rename. The project asset root itself cannot be renamed here. */
    private FileObject renameAssetTarget() {
        FileObject target = folderMenuTarget;
        if (target == null) {
            java.util.List<Entry> selected = grid.getSelectedValuesList();
            if (selected.size() != 1) {
                return null;
            }
            target = selected.get(0).file();
        }
        if (target == null || !target.isValid()
                || manager == null || target.equals(manager.getAssetFolder())) {
            return null;
        }
        return target;
    }

    /** Renames the DataObject and its sidecars without changing the extension. Existing references keep their old paths. */
    private void renameAsset(FileObject folder) {
        if (isGeneratedRenameTarget(folder)) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    text("RenameGenerated"), NotifyDescriptor.INFORMATION_MESSAGE));
            return;
        }
        NotifyDescriptor.InputLine input = new NotifyDescriptor.InputLine(
                "Name (without extension)", text("Rename"));
        input.setInputText(folder.getName());
        if (!NotifyDescriptor.OK_OPTION.equals(DialogDisplayer.getDefault().notify(input))) {
            return;
        }
        String name = input.getInputText().trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")
                || name.indexOf('/') >= 0 || name.indexOf((char) 92) >= 0) {
            report(new java.io.IOException("Enter a single asset name."));
            return;
        }
        if (name.equals(folder.getName())) {
            return;
        }
        String oldRelative = FileUtil.getRelativePath(manager.getAssetFolder(), folder);
        boolean currentIsInside = oldRelative != null
                && (directory.equals(oldRelative) || directory.startsWith(oldRelative + "/"));
        String prefix = oldRelative == null ? "" : oldRelative.substring(0, oldRelative.lastIndexOf('/') + 1);
        io.post(() -> {
            try {
                FileObject parent = folder.getParent();
                if (parent == null || !parent.isValid()) {
                    throw new java.io.IOException("The folder has no writable parent.");
                }
                String extension = folder.isFolder() ? "" : folder.getExt();
                String fullName = extension.isEmpty() ? name : name + "." + extension;
                if (parent.getFileObject(fullName) != null) {
                    throw new java.io.IOException("A file or folder with this name already exists.");
                }
                org.openide.loaders.DataObject.find(folder).rename(name);
                SwingUtilities.invokeLater(() -> {
                    folderMenuTarget = null;
                    if (currentIsInside) {
                        directory = prefix + name + directory.substring(oldRelative.length());
                    }
                    scan();
                });
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> DialogDisplayer.getDefault().notifyLater(
                        new NotifyDescriptor.Message(
                                text("RenameFailed") + ": " + error.getMessage(),
                                NotifyDescriptor.ERROR_MESSAGE)));
            }
        });
    }

    private void installAssetActions() {
        copyAsset = new AbstractAction(text("Copy")) {
            @Override
            public void actionPerformed(ActionEvent event) {
                try {
                    java.util.List<java.awt.datatransfer.Transferable> items = new ArrayList<>();
                    for (Entry entry : selectedFileEntries()) {
                        DataObject object = DataObject.find(entry.file());
                        if (!object.isCopyAllowed()) {
                            throw new java.io.IOException("This generated resource cannot be copied: " + entry.file().getNameExt());
                        }
                        items.add(object.getNodeDelegate().clipboardCopy());
                    }
                    if (!items.isEmpty()) {
                        java.awt.datatransfer.Transferable copied = items.size() == 1 ? items.get(0)
                                : new org.openide.util.datatransfer.ExTransferable.Multi(
                                        items.toArray(java.awt.datatransfer.Transferable[]::new));
                        assetClipboard().setContents(copied, null);
                    }
                } catch (Exception error) {
                    report(error);
                }
            }
        };
        pasteAsset = org.openide.explorer.ExplorerUtils.actionPaste(explorer);
        // Use the thumbnail selection since the Explorer selection can update later.
        deleteAsset = new AbstractAction(text("Delete")) {
            @Override
            public boolean isEnabled() {
                return !selectedFileEntries().isEmpty() && selectedFileEntries().stream()
                        .allMatch(entry -> entry.file().isValid() && entry.file().canWrite());
            }

            @Override
            public void actionPerformed(ActionEvent event) {
                java.util.List<Entry> selected = java.util.List.copyOf(selectedFileEntries());
                if (selected.isEmpty() || !isEnabled()) {
                    return;
                }
                String names = selected.stream().map(Entry::path)
                        .collect(java.util.stream.Collectors.joining("\n"));
                NotifyDescriptor confirmation = new NotifyDescriptor.Confirmation(
                        text("DeleteConfirm") + "\n\n" + names, text("Delete"),
                        NotifyDescriptor.YES_NO_OPTION, NotifyDescriptor.WARNING_MESSAGE);
                if (!NotifyDescriptor.YES_OPTION.equals(DialogDisplayer.getDefault().notify(confirmation))) {
                    return;
                }
                io.post(() -> {
                    try {
                        for (Entry entry : selected) {
                            if (entry.file().isValid()) {
                                var disk = FileUtil.toFile(entry.file());
                                var store = disk == null ? null
                                        : com.jme3.gde.texturetools.GeneratedTextures.containing(disk.toPath());
                                if (entry.file().isFolder() && store != null && store.affects(disk.toPath())) {
                                    // Validate the whole managed tree before DataFolder removes children.
                                    store.delete(disk.toPath());
                                    FileUtil.refreshFor(disk.getParentFile());
                                } else {
                                    DataObject.find(entry.file()).delete();
                                }
                            }
                        }
                    } catch (Exception error) {
                        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                                text("DeleteFailed") + ": " + error.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
                    } finally {
                        SwingUtilities.invokeLater(() -> scan());
                    }
                });
            }
        };
        getActionMap().put("copy-to-clipboard", copyAsset);
        getActionMap().put("paste-from-clipboard", pasteAsset);
        getActionMap().put("delete", deleteAsset);
        bindAsset(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK, "copy", copyAsset);
        bindAsset(KeyEvent.VK_DELETE, 0, "delete", deleteAsset);
        Action paste = new AbstractAction(text("Paste")) {
            @Override public void actionPerformed(ActionEvent event) {
                try {
                    FileObject folder = currentFolder();
                    if (folder == null || !folder.canWrite()) {
                        throw new java.io.IOException(text("PasteNoFolder"));
                    }
                    var clipboard = assetClipboard();
                    var contents = clipboard.getContents(null);
                    if (contents == null) {
                        return;
                    }
                    if (com.jme3.gde.core.assets.ExternalAssetImport.submit(manager, folder, contents)) {
                        return;
                    }
                    // Ask the destination to accept the paste. NetBeans updates the global
                    // action asynchronously and may still have another node selected.
                    var destination = org.openide.loaders.DataFolder.findFolder(folder).getNodeDelegate();
                    var choices = destination.getPasteTypes(contents);
                    if (choices.length == 0) {
                        throw new java.io.IOException(text("PasteUnsupported"));
                    }
                    var operation = choices[0];
                    io.post(() -> {
                        try {
                            var replacement = operation.paste();
                            SwingUtilities.invokeLater(() -> {
                                if (replacement != null) {
                                    clipboard.setContents(replacement, null);
                                }
                                scan();
                            });
                        } catch (Exception error) {
                            SwingUtilities.invokeLater(() -> report(error));
                        }
                    });
                } catch (Exception error) {
                    report(error);
                }
            }
        };
        getActionMap().put("pasteIntoFolder", paste);
        getActionMap().put("paste-from-clipboard", paste);
        bindAsset(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK, "paste", paste);
        grid.setDragEnabled(true);
        TransferHandler imports = new TransferHandler() {
            @Override public boolean canImport(TransferSupport support) {
                return manager != null && support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
            }
            @Override public boolean importData(TransferSupport support) {
                if (!canImport(support)) {
                    return false;
                }
                try {
                    FileObject target = currentFolder();
                    if (support.isDrop() && support.getComponent() == grid) {
                        int index = grid.locationToIndex(support.getDropLocation().getDropPoint());
                        if (index >= 0 && grid.getCellBounds(index, index).contains(support.getDropLocation().getDropPoint())
                                && entries.get(index).file().isFolder()) {
                            target = entries.get(index).file();
                        }
                    } else if (support.isDrop() && support.getComponent() == folders) {
                        var location = (JTree.DropLocation) support.getDropLocation();
                        if (location.getPath() != null) {
                            var node = (DefaultMutableTreeNode) location.getPath().getLastPathComponent();
                            var folder = (Folder) node.getUserObject();
                            target = folder.path().isEmpty() ? manager.getAssetFolder()
                                    : manager.getAssetFolder().getFileObject(folder.path());
                        }
                    }
                    return com.jme3.gde.core.assets.ExternalAssetImport.submit(manager, target, support.getTransferable());
                } catch (Exception error) {
                    report(error);
                    return false;
                }
            }

            @Override public int getSourceActions(JComponent component) { return COPY; }
            @Override protected java.awt.datatransfer.Transferable createTransferable(JComponent component) {
                Entry entry = grid.getSelectedValue();
                if (entry == null || (entry.kind() != AssetKind.MODEL && entry.kind() != AssetKind.MATERIAL && entry.kind() != AssetKind.TEXTURE)) {
                    return null;
                }
                var holder = new com.jme3.gde.core.dnd.AssetNameHolder() {
                    public String getAssetName() { return entry.path(); }
                    public FileObject getAssetFile() { return entry.file(); }
                };
                return new com.jme3.gde.core.dnd.AssetTransferable<>(holder,
                        entry.kind() == AssetKind.MODEL ? com.jme3.gde.core.dnd.SpatialDataFlavor.instance
                                : entry.kind() == AssetKind.TEXTURE ? com.jme3.gde.core.dnd.TextureDataFlavor.instance
                                : com.jme3.gde.core.dnd.MaterialDataFlavor.instance);
            }
        };
        grid.setTransferHandler(imports);
        folders.setTransferHandler(imports);
        folders.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK), "importPaste");
        folders.getActionMap().put("importPaste", paste);
    }

    private java.awt.datatransfer.Clipboard assetClipboard() {
        var clipboard = org.openide.util.Lookup.getDefault().lookup(java.awt.datatransfer.Clipboard.class);
        return clipboard != null ? clipboard : Toolkit.getDefaultToolkit().getSystemClipboard();
    }

    private void bindAsset(int key, int modifiers, String name, Action action) {
        grid.getInputMap().put(KeyStroke.getKeyStroke(key, modifiers), name);
        grid.getActionMap().put(name, action);
    }

    private void popup(MouseEvent event) {
        if (!event.isPopupTrigger() || manager == null) {
            return;
        }
        int index = grid.locationToIndex(event.getPoint());
        if (index < 0 || !grid.getCellBounds(index, index).contains(event.getPoint())) {
            grid.clearSelection();
        } else if (!grid.isSelectedIndex(index)) {
            grid.setSelectedIndex(index);
        }
        folderMenuTarget = null;
        syncAssetSelection();
        showAssetPopup(grid, event.getX(), event.getY());
    }

    private void showAssetPopup(Component invoker, int x, int y) {
        FileObject folder = currentFolder();
        if (folder == null) {
            return;
        }
        var dataFolder = org.openide.loaders.DataFolder.findFolder(folder);
        var project = org.netbeans.api.project.FileOwnerQuery.getOwner(folder);
        java.util.List<Object> context = new ArrayList<>();
        context.add(folder);
        context.add(dataFolder);
        context.add(dataFolder.getNodeDelegate());
        if (project != null) {
            context.add(project);
        }
        Action create = org.netbeans.spi.project.ui.support.CommonProjectActions.newFileAction();
        if (create instanceof org.openide.util.ContextAwareAction aware) {
            create = aware.createContextAwareInstance(org.openide.util.lookup.Lookups.fixed(context.toArray()));
        }
        JPopupMenu menu = new JPopupMenu();
        JMenuItem createItem = menu.add(create);
        org.openide.awt.Mnemonics.setLocalizedText(createItem, createItem.getText());
        JMenuItem newFolder = new JMenuItem("New Folder");
        newFolder.setEnabled(folder.canWrite());
        newFolder.addActionListener(event -> createFolder(folder));
        menu.add(newFolder);
        FileObject renameTarget = renameAssetTarget();
        if (renameTarget != null) {
            boolean generated = isGeneratedRenameTarget(renameTarget);
            JMenuItem rename = new JMenuItem(text("Rename"));
            rename.setEnabled(!generated && renameTarget.canWrite());
            if (generated) {
                rename.setToolTipText(text("RenameGeneratedTip"));
            }
            rename.addActionListener(event -> renameAsset(renameTarget));
            menu.add(rename);
        }
        menu.addSeparator();
        JMenuItem open = new JMenuItem(text("Open"));
        open.setEnabled(grid.getSelectedValue() != null);
        open.addActionListener(e -> open(grid.getSelectedValue()));
        menu.add(open);
        Entry selected = grid.getSelectedValue();
        FileObject inspected = folderMenuTarget != null ? folderMenuTarget
                : selected != null ? selected.file() : folder;
        if (folderMenuTarget == null && selected != null && manager != null) {
            var targets = grid.getSelectedValuesList().stream()
                    .filter(entry -> !entry.file().isFolder())
                    .map(Entry::path).toList();
            if (!targets.isEmpty() && targets.size() == grid.getSelectedValuesList().size()
                    && targets.stream().allMatch(path -> path.toLowerCase(java.util.Locale.ROOT).endsWith(".dds"))) {
                var owner = manager;
                var files = grid.getSelectedValuesList().stream().map(Entry::file).toList();
                menu.add(NormalVarianceAction.LABEL).addActionListener(event ->
                        NormalVarianceAction.request(owner, files));
            }
            if (!targets.isEmpty() && targets.stream().allMatch(VirtualTextureTools::supported)) {
                var owner = manager;
                JMenuItem build = new JMenuItem("Build virtual textures");
                build.setToolTipText("Generate DDS page packs, including textures referenced by selected J3O scenes");
                build.addActionListener(event -> io.post(() -> VirtualTextureTools.build(owner, targets)));
                menu.add(build);
            }
        }
        JMenuItem properties = new JMenuItem(text("Properties"));
        properties.addActionListener(event -> showProperties(inspected));
        menu.add(properties);
        if (selected != null && !selected.file().isFolder()) {
            JMenuItem dependencies = new JMenuItem(text("Dependencies"));
            dependencies.addActionListener(event -> showDependencies(selected));
            menu.add(dependencies);
        }
        if (selected != null && selected.file().getExt().equalsIgnoreCase("j3o")) {
            try {
                if (DataObject.find(selected.file()) instanceof com.jme3.gde.core.assets.BinaryModelDataObject binary) {
                    menu.add(com.jme3.gde.core.assets.AnimationEditorSupport.fileAction(binary, false));
                    JMenuItem scene = new JMenuItem("Open in Scene Editor");
                    scene.addActionListener(new com.jme3.gde.scenecomposer.OpenSceneComposer(binary));
                    menu.add(scene);
                }
            } catch (java.io.IOException exception) {
                report(exception);
            }
        }
        menu.add(new JMenuItem(copyAsset)).setText(text("Copy"));
        if (selected != null) {
            ProjectAssetManager projectAssets = manager;
            Action instance = com.jme3.gde.core.assets.MaterialInstances.action(projectAssets, selected.file(), created -> {
                if (active && manager == projectAssets) {
                    String path = FileUtil.getRelativePath(projectAssets.getAssetFolder(), created);
                    if (path != null) {
                        reveal(created, path);
                    }
                }
            });
            if (instance != null) {
                menu.add(instance);
            }
            var convertTexture = com.jme3.gde.core.assets.ExternalAssetImport.textureAction(manager, selected.file());
            if (convertTexture != null) {
                menu.add(convertTexture);
            }
            var convertAudio = com.jme3.gde.core.assets.ExternalAssetImport.audioAction(manager, selected.file());
            if (convertAudio != null) {
                menu.add(convertAudio);
            }
            var repairAudio = com.jme3.gde.core.assets.ExternalAssetImport.audioRepairAction(manager, selected.file());
            if (repairAudio != null) {
                menu.add(repairAudio);
            }
        }
        menu.add(new JMenuItem(getActionMap().get("pasteIntoFolder")));
        menu.add(new JMenuItem(deleteAsset)).setText(text("Delete"));
        java.util.List<SpatialAssetDataObject> models = new ArrayList<>();
        for (Entry entry : grid.getSelectedValuesList()) {
            try {
                if (DataObject.find(entry.file()) instanceof SpatialAssetDataObject model
                        && !entry.file().getExt().equalsIgnoreCase("j3o")) {
                    models.add(model);
                }
            } catch (java.io.IOException error) {
                report(error);
            }
        }
        if (!models.isEmpty()) {
            menu.addSeparator();
            JMenuItem convert = new JMenuItem(text("Convert"));
            convert.addActionListener(new com.jme3.gde.core.assets.actions.ConvertModel(models));
            menu.add(convert);
        }
        menu.show(invoker, x, y);
    }

    private void showDependencies(Entry entry) {
        if (entry == null || entry.file().isFolder()) {
            return;
        }
        ProjectAssetManager project = manager;
        Set<String> observed = thumbnails.dependencies(entry.path());
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this),
                text("Dependencies") + ": " + entry.path(), Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dependencyDialogs.add(dialog);
        var cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                cancelled.set(true);
                dependencyDialogs.remove(dialog);
            }
        });
        JTabbedPane tabs = new JTabbedPane();
        JPanel outgoing = dependencyRows(text("LoadingDependencies"));
        JPanel incoming = dependencyRows(text("LoadingReferencers"));
        tabs.addTab(text("References"), dependencyScroll(outgoing));
        tabs.addTab(text("ReferencedBy"), dependencyScroll(incoming));
        dialog.add(tabs, BorderLayout.CENTER);
        JButton close = new JButton(text("CloseDependencies"));
        close.addActionListener(event -> dialog.dispose());
        dialog.add(close, BorderLayout.SOUTH);
        dialog.setSize(760, 460);
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
        io.post(() -> {
            if (cancelled.get() || manager != project) {
                return;
            }
            var isolated = AssetDependencies.isolated(project);
            AssetDependencies.Scan scan;
            try {
                scan = AssetDependencies.inspect(isolated, entry.file(), entry.path());
            } finally {
                isolated.clearCache();
            }
            Set<String> complete = new HashSet<>(scan.paths());
            complete.addAll(observed);
            var result = new AssetDependencies.Scan(Set.copyOf(complete), scan.warning());
            SwingUtilities.invokeLater(() -> {
                if (!cancelled.get() && manager == project && dialog.isDisplayable()) {
                    populateDependencies(outgoing, result.paths(), result.warning(), project, dialog, false);
                }
            });
        });
        referenceWorker.post(() -> {
            try {
                var result = referenceIndex.inspect(project, entry.path(),
                        () -> cancelled.get() || manager != project);
                SwingUtilities.invokeLater(() -> {
                    if (!cancelled.get() && manager == project && dialog.isDisplayable()) {
                        String warning = result.failed() == 0 ? ""
                                : text("IncompleteReferences") + " " + result.failed();
                        populateDependencies(incoming, result.paths(), warning, project, dialog, true);
                    }
                });
            } catch (java.util.concurrent.CancellationException ignored) {
                // Closed dialogs and project switches do not publish old results.
            } catch (Exception | LinkageError error) {
                SwingUtilities.invokeLater(() -> {
                    if (!cancelled.get() && manager == project && dialog.isDisplayable()) {
                        populateDependencies(incoming, Set.of(), error.toString(), project, dialog, true);
                    }
                });
            }
        });
    }

    private static JPanel dependencyRows(String message) {
        JPanel rows = new JPanel();
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.add(new JLabel(message));
        return rows;
    }

    private static JScrollPane dependencyScroll(JPanel rows) {
        JScrollPane scroll = new JScrollPane(rows);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        scroll.getHorizontalScrollBar().setUnitIncrement(24);
        return scroll;
    }

    private void populateDependencies(JPanel rows, Set<String> paths, String warning,
            ProjectAssetManager project, JDialog dialog, boolean incoming) {
        rows.removeAll();
        if (!warning.isEmpty()) {
            JLabel label = new JLabel(warning);
            label.setToolTipText(warning);
            rows.add(label);
        }
        if (paths.isEmpty()) {
            rows.add(new JLabel(text(incoming ? "NoReferencers" : "NoDependencies")));
        }
        for (String path : new TreeSet<>(paths)) {
            FileObject file = project.getAssetFolder().getFileObject(path);
            JPanel row = new JPanel(new BorderLayout(6, 2));
            JButton open = new JButton(path);
            open.setHorizontalAlignment(SwingConstants.LEFT);
            open.setToolTipText(text("OpenDependency"));
            open.setEnabled(file != null && file.isData());
            open.addActionListener(event -> {
                if (manager == project) {
                    open(new Entry(file, path, AssetKind.of(file)));
                }
            });
            JButton locate = new JButton(incoming ? "\u2190" : "\u2192");
            locate.setToolTipText(text(incoming ? "RevealReferencer" : "RevealDependency"));
            locate.setEnabled(file != null);
            locate.addActionListener(event -> {
                if (manager == project) {
                    // Dispose the owned dialog before activating its editor window.
                    // toBack() also lowers the application behind unrelated windows.
                    dialog.dispose();
                    reveal(file, path);
                    Window owner = SwingUtilities.getWindowAncestor(this);
                    if (owner != null) {
                        owner.toFront();
                        owner.requestFocus();
                    }
                }
            });
            row.add(open, BorderLayout.CENTER);
            row.add(locate, incoming ? BorderLayout.WEST : BorderLayout.EAST);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
            rows.add(row);
        }
        rows.revalidate();
        rows.repaint();
    }

    private void reveal(FileObject file, String path) {
        revealedPath = path;
        search.setText("");
        types.setSelectedIndex(0);
        int slash = path.lastIndexOf('/');
        directory = slash < 0 ? "" : path.substring(0, slash);
        var nodes = ((DefaultMutableTreeNode) folders.getModel().getRoot()).depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) nodes.nextElement();
            if (node.getUserObject() instanceof Folder folder && folder.path().equals(directory)) {
                TreePath treePath = new TreePath(node.getPath());
                folders.setSelectionPath(treePath);
                folders.scrollPathToVisible(treePath);
                break;
            }
        }
        Entry entry = new Entry(file, path, AssetKind.of(file));
        catalog.put(path, entry);
        all = sorted(catalog.values());
        filter();
        grid.setSelectedValue(entry, true);
        TopComponent component = (TopComponent) SwingUtilities.getAncestorOfClass(TopComponent.class, this);
        if (component != null) {
            component.requestVisible();
            component.requestActive();
        }
    }

    private void open(Entry entry) {
        if (entry == null || manager == null) { return; }
        var convertAudio = com.jme3.gde.core.assets.ExternalAssetImport.audioAction(manager, entry.file());
        if (convertAudio != null) {
            convertAudio.actionPerformed(new ActionEvent(this, 0, "convertAudio"));
            return;
        }
        if (entry.file().isFolder()) {
            openFolder(entry);
            return;
        }
        if (entry.kind() == AssetKind.LIGHTMAP) {
            com.jme3.gde.core.assets.ProbeLightmapTopComponent.openPreview(entry.file());
            return;
        }
        if (entry.kind() == AssetKind.TEXTURE && AssetPreviewTextures.usesImageEditor(entry.file())) {
            openImageEditor(entry.file());
            return;
        }
        ProjectAssetManager assets = manager;
        io.post(() -> {
            try {
                DataObject object = DataObject.find(entry.file());
                if (object instanceof com.jme3.gde.core.assets.BinaryModelDataObject binary) {
                    SwingUtilities.invokeLater(() -> binary.getNodeDelegate().getPreferredAction()
                            .actionPerformed(new ActionEvent(binary, 0, "open")));
                    return;
                }
                if (object instanceof SpatialAssetDataObject model) {
                    var spatial = model.loadAsset();
                    SwingUtilities.invokeLater(() -> {
                        if (spatial != null) {
                            SceneComposerTopComponent.findInstance().openScene(spatial, model, assets);
                        }
                    });
                    return;
                }
                SwingUtilities.invokeLater(() -> {
                    try {
                        if (entry.file().getExt().equalsIgnoreCase("j3m")) {
                            var support = object.getLookup().lookup(com.jme3.gde.materials.multiview.MaterialOpenSupport.class);
                            if (support != null) {
                                support.open();
                            } else {
                                // Use the public window API. The concrete editor implements
                                // internal widget listeners not exported to this module.
                                org.openide.windows.TopComponent editor =
                                        new com.jme3.gde.materials.multiview.MaterialEditorTopComponent(object);
                                editor.open();
                                editor.requestActive();
                            }
                        } else if (entry.kind() == AssetKind.TEXTURE) {
                            // Decode mipmaps on the CPU so preview also works without GPU format support.
                            OpenCookie textureOpen = object.getLookup().lookup(OpenCookie.class);
                            if ("image/x-jme-compressed-texture".equals(entry.file().getMIMEType())
                                    && textureOpen != null) {
                                textureOpen.open();
                            } else {
                                openImageEditor(entry.file());
                            }
                        } else if (object instanceof FilterDataObject filters) {
                            com.jme3.gde.core.filters.FilterExplorerTopComponent.findInstance().loadFile(filters);
                        } else if (entry.kind() == AssetKind.AUDIO) {
                            openSound(assets, entry);
                        } else {
                            OpenCookie open = object.getLookup().lookup(OpenCookie.class);
                            EditCookie edit = object.getLookup().lookup(EditCookie.class);
                            if (open != null) { open.open(); }
                            else if (edit != null) { edit.edit(); }
                            else {
                                Action action = object.getNodeDelegate().getPreferredAction();
                                if (action != null) { action.actionPerformed(new ActionEvent(object, 0, "open")); }
                                else { throw new IllegalStateException(text("NoEditor")); }
                            }
                        }
                    } catch (Exception error) { report(error); }
                });
            } catch (Exception error) { SwingUtilities.invokeLater(() -> report(error)); }
        });
    }

    private void openImageEditor(FileObject file) {
        var editor = new ImageEditorTopComponent(file);
        editor.open();
        editor.requestActive();
    }

    private void showProperties(FileObject file) {
        Entry selected = grid.getSelectedValue();
        long previewMemory = selected != null && selected.file().equals(file) ? inspector.memoryBytes() : -1;
        io.post(() -> {
            try {
                long size = assetSize(file);
                long memory = previewMemory;
                if (memory < 0 && !file.isFolder() && AssetPreviewTextures.usesImageEditor(file)) {
                    try {
                        var image = AssetPreviewTextures.read(null, file, file.getNameExt());
                        memory = (long) image.getWidth() * image.getHeight() * 4;
                    } catch (Exception ignored) {
                        // A damaged image still has a name, path and file size.
                    }
                }
                long estimate = memory;
                SwingUtilities.invokeLater(() -> {
                    var details = new JPanel(new java.awt.GridLayout(0, 2, 8, 5));
                    addProperty(details, text("PropertyName"), file.getNameExt());
                    addProperty(details, text("PropertyPath"), FileUtil.getFileDisplayName(file));
                    addProperty(details, text("PropertySize"), AssetInspector.units(size));
                    if (!file.isFolder()) {
                        addProperty(details, text("PreviewMemory"), estimate < 0 ? "—" : AssetInspector.units(estimate));
                    }
                    DialogDisplayer.getDefault().notify(new NotifyDescriptor(details, text("Properties"),
                            NotifyDescriptor.DEFAULT_OPTION, NotifyDescriptor.PLAIN_MESSAGE,
                            new Object[]{NotifyDescriptor.OK_OPTION}, NotifyDescriptor.OK_OPTION));
                });
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> report(error));
            }
        });
    }

    static long assetSize(FileObject file) throws IOException {
        if (file.isData()) {
            return file.getSize();
        }
        var local = FileUtil.toFile(file);
        if (local != null) {
            long[] size = {0L};
            java.nio.file.Files.walkFileTree(local.toPath(), new java.nio.file.SimpleFileVisitor<>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(java.nio.file.Path path,
                        java.nio.file.attribute.BasicFileAttributes attributes) {
                    if (attributes.isRegularFile()) {
                        size[0] += attributes.size();
                    }
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
            return size[0];
        }
        long total = 0;
        var children = file.getChildren(true);
        while (children.hasMoreElements()) {
            FileObject child = children.nextElement();
            if (child.isData()) {
                total += child.getSize();
            }
        }
        return total;
    }

    private static void addProperty(JPanel details, String name, String value) {
        var field = new JTextField(value, 32);
        field.setEditable(false);
        field.setCaretPosition(0);
        var label = new JLabel(name);
        label.setLabelFor(field);
        details.add(label);
        details.add(field);
    }

    private void openSound(ProjectAssetManager assets, Entry entry) {
        TopComponent inspector = new TopComponent() {
            private final AssetAudioPlayer player = new AssetAudioPlayer();
            private volatile boolean disposed;
            private volatile long audioRequest;
            {
                setName(entry.file().getNameExt());
                setLayout(new BorderLayout());
                AssetThumbnails.Result result = image(entry);
                JLabel image = new JLabel(new Thumb(result == null ? pendingImage : result.image(), 256));
                add(image, BorderLayout.CENTER);
                JPanel controls = new JPanel();
                JButton play = new JButton(text("Play"));
                JButton stop = new JButton(text("Stop"));
                controls.add(play);
                controls.add(stop);
                add(controls, BorderLayout.SOUTH);
                play.addActionListener(event -> {
                    long ticket = ++audioRequest;
                    io.post(() -> {
                    if (!disposed) {
                        try {
                            var audio = AssetThumbnails.loadAudio(assets, entry.file(), entry.path());
                            SwingUtilities.invokeLater(() -> {
                                if (!disposed && ticket == audioRequest) {
                                    player.play(audio, error -> SwingUtilities.invokeLater(() -> report(error)));
                                }
                            });
                        } catch (Exception error) {
                            SwingUtilities.invokeLater(() -> report(error));
                        }
                    }
                    });
                });
                stop.addActionListener(event -> stopSound());
            }
            private void stopSound() {
                audioRequest++;
                player.stop();
            }
            @Override public void componentClosed() { disposed = true; stopSound(); }
            @Override public int getPersistenceType() { return PERSISTENCE_NEVER; }
        };
        var mode = org.openide.windows.WindowManager.getDefault().findMode("editor");
        if (mode != null) { mode.dockInto(inspector); }
        inspector.open();
        inspector.requestActive();
    }

    private void report(Exception error) {
        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                text("OpenFailed") + ": " + error.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
    }
}
