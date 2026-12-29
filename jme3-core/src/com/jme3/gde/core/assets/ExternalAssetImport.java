package com.jme3.gde.core.assets;

import com.jme3.asset.TextureKey;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.material.MatParamTexture;
import com.jme3.scene.Geometry;
import com.jme3.scene.Spatial;
import java.awt.datatransfer.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.*;
import org.openide.loaders.DataLoaderPool;
import org.openide.loaders.LoaderTransfer;
import org.openide.loaders.OperationAdapter;
import org.openide.loaders.OperationEvent;
import org.openide.util.RequestProcessor;
import org.openide.util.datatransfer.PasteType;

/**
 * Shared external drop/paste importer. A single worker serializes dialogs and I/O.
 * Sources are staged outside Assets; conversion failure/cancel leaves originals intact.
 * Cancel discards the staged batch before any project outputs are published.
 * Completed files move directly from the sibling staging directory into Assets.
 * Windows sharing violations get a short, bounded retry on the import worker.
 * Existing output files are never overwritten. Models precede unrelated images so
 * model dependencies do not also receive standalone texture dialogs.
 * <pre>
 * 第一步：从资源管理器复制或拖入文件/文件夹到 Project Assets 或 Asset Browser。
 * 单独拖入分离式 glTF 时，读取同目录下由 glTF 声明的 BIN 和纹理，保留其相对目录。
 * 单独导入 FBX 时，按加载请求补入源文件目录内的外置纹理，保留纹理子目录。
 * 第二步：OK 只处理当前资产。Apply to Same Type 将选项用于本次剩余同类资源。
 * 模型、独立贴图和音频分别记忆；新的拖放、粘贴或文件监听批次重新确认。
 * 同批贴图复用选中的输出宽高。Copy original resources 默认关闭。
 * 第三步：确认后提交 J3O/DDS；取消丢弃整批临时转换，不改动项目。
 * 第四步：需要源文件时勾选保留；重新导入遇到同名输出会报错，不覆盖已有编辑。
 * </pre>
 */
public final class ExternalAssetImport {
    private static final RequestProcessor WORK = new RequestProcessor("External asset import", 1, true);
    private static final RequestProcessor WATCH_CLEANUP = new RequestProcessor("External asset watch cleanup", 2, true);
    private static final RequestProcessor WATCH_REGISTRATION = new RequestProcessor("External asset watch registration", 2, true);
    private static final Set<ProjectAssetManager> PENDING_WATCHES = java.util.concurrent.ConcurrentHashMap.newKeySet();
    // A delayed refresh from an earlier batch must not release a newer batch's suppression.
    private static final Map<Path, Object> WRITING = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, Watch> WATCHES = new HashMap<>();

    private static boolean trackingProjects;

    interface WatchRegistration {
        void add(FileChangeListener listener, File directory);
        void remove(FileChangeListener listener, File directory);
    }

    private static final WatchRegistration FILE_WATCHES = new WatchRegistration() {
        @Override
        public void add(FileChangeListener listener, File directory) {
            FileUtil.addRecursiveListener(listener, directory);
        }
        @Override
        public void remove(FileChangeListener listener, File directory) {
            FileUtil.removeRecursiveListener(listener, directory);
        }
    };

    private static void trackProjects() {
        if (trackingProjects) {
            return;
        }
        trackingProjects = true;
        org.netbeans.api.project.ui.OpenProjects.getDefault().addPropertyChangeListener(event -> {
            if (org.netbeans.api.project.ui.OpenProjects.PROPERTY_OPEN_PROJECTS.equals(event.getPropertyName())) {
                Set<org.netbeans.api.project.Project> open = new HashSet<>(Arrays.asList(
                        org.netbeans.api.project.ui.OpenProjects.getDefault().getOpenProjects()));
                closeProjectWatches(open);
            }
        });
    }

    private static void closeProjectWatches(Set<org.netbeans.api.project.Project> open) {
        List<Watch> closed = new ArrayList<>();
        synchronized (ExternalAssetImport.class) {
            var watches = WATCHES.values().iterator();
            while (watches.hasNext()) {
                Watch watch = watches.next();
                if (!open.contains(watch.manager.getProject())) {
                    watches.remove();
                    closed.add(watch);
                }
            }
        }
        closed.forEach(Watch::stop);
    }

    private ExternalAssetImport() {
    }

    /** Offers in-place repair for names produced by the previous converter. */
    public static javax.swing.Action audioRepairAction(ProjectAssetManager manager, FileObject file) {
        if (file == null || file.isFolder() || !file.canWrite() || FileUtil.toFile(file) == null
                || !file.getExt().equalsIgnoreCase("ogg") || !media(Path.of(file.getName()))) {
            return null;
        }
        return new javax.swing.AbstractAction("Repair converted OGG...") {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                if (DialogDisplayer.getDefault().notify(new NotifyDescriptor.Confirmation(
                        "Repair Ogg FLAC in place as OGG Vorbis? Existing asset references will be preserved.",
                        file.getNameExt(), NotifyDescriptor.OK_CANCEL_OPTION)) != NotifyDescriptor.OK_OPTION) {
                    return;
                }
                WORK.post(() -> {
                    try {
                        var disk = FileUtil.toFile(file);
                        AudioImportConverter.repair(disk.toPath());
                        FileUtil.refreshFor(disk);
                        manager.clearCache();
                    } catch (Exception failure) {
                        error(failure);
                    }
                });
            }
        };
    }

    /** Existing source files use the same dialog/transaction as new imports, on a worker. */
    public static javax.swing.Action audioAction(ProjectAssetManager manager, FileObject file) {
        if (file == null || file.isFolder() || FileUtil.toFile(file) == null || !file.canWrite()
                || !media(Path.of(file.getNameExt()))) {
            return null;
        }
        return new javax.swing.AbstractAction("Convert audio to OGG...") {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                WORK.post(() -> run(manager, manager.getAssetFolder(),
                        List.of(FileUtil.toFile(file).toPath().toAbsolutePath().normalize()), true));
            }
        };
    }

    /**
     * Converts an existing image using the import options and staged publication.
     * 第一步：右键 PNG/JPEG/BMP/GIF，选择 Convert texture to DDS。
     * 第二步：选择尺寸和 mipmap。按文件名和像素预选 Toksvig，可手动取消。批量时逐张识别。
     * 第三步：后台转换显示进度；同名 DDS 已存在时报错，不覆盖。
     */
    public static javax.swing.Action textureAction(ProjectAssetManager manager, FileObject file) {
        if (manager == null || file == null || file.isFolder() || !file.canWrite()
                || FileUtil.toFile(file) == null || !image(Path.of(file.getNameExt()))) {
            return null;
        }
        return new javax.swing.AbstractAction("Convert texture to DDS...") {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                WORK.post(() -> run(manager, manager.getAssetFolder(),
                        List.of(FileUtil.toFile(file).toPath().toAbsolutePath().normalize()), true));
            }
        };
    }

    public static boolean accepts(Transferable transfer) {
        // NetBeans file nodes also publish an OS file list for interop. Let
        // DataFolder handle their native clipboard operations and naming rules.
        return transfer != null && transfer.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                && LoaderTransfer.getDataObjects(transfer, LoaderTransfer.COPY | LoaderTransfer.MOVE) == null;
    }

    /** Snapshot native transfer data before the OS completes the drop. */
    public static boolean submit(ProjectAssetManager manager, FileObject destination, Transferable transfer) throws Exception {
        if (!accepts(transfer) || destination == null || !destination.isFolder() || !destination.canWrite()) {
            return false;
        }
        List<Path> sources = new ArrayList<>();
        for (Object value : (List<?>) transfer.getTransferData(DataFlavor.javaFileListFlavor)) {
            if (value instanceof File file) {
                sources.add(file.toPath().toAbsolutePath().normalize());
            }
        }
        if (sources.isEmpty()) {
            return false;
        }
        WORK.post(() -> run(manager, destination, sources, false));
        return true;
    }

    public static PasteType paste(ProjectAssetManager manager, FileObject destination, Transferable transfer) {
        if (!accepts(transfer) || destination == null || !destination.isFolder()) {
            return null;
        }
        return new PasteType() {
            @Override public String getName() {
                return "Import resources...";
            }
            @Override public Transferable paste() throws IOException {
                try {
                    submit(manager, destination, transfer);
                    return null;
                } catch (Exception error) {
                    throw new IOException(error);
                }
            }
        };
    }

    /**
     * Watches newly created disk files without converting existing contents.
     * Registration is synchronous and may enumerate the directory tree; callers
     * should use a worker. Project closure cancels queued imports immediately;
     * listener cleanup does not block closure, even during registration.
     */
    public static void watch(ProjectAssetManager manager) {
        watch(manager, FILE_WATCHES);
    }

    /**
     * Registers only while the manager's real project is open. Use this for
     * delayed UI work, where the project may close before registration starts.
     * Admission is rechecked after publishing the watcher so a close event can
     * never fall between the check and the registry entry. Like {@link #watch},
     * this method enumerates synchronously and belongs on a worker. Dummy or
     * manually managed asset managers should continue to use {@code watch}.
     * <p>第一步：项目打开且 Assets 首层列表就绪后，在后台调用 watchOpenProject。
     * 第二步：项目关闭会停止监听并取消排队导入；晚到的注册请求自动丢弃。
     * 不对没有真实打开项目的独立 AssetManager 使用此入口。</p>
     */
    public static void watchOpenProject(ProjectAssetManager manager) {
        if (manager == null) {
            return;
        }
        watch(manager, FILE_WATCHES, () -> manager.getProject() != null
                && org.netbeans.api.project.ui.OpenProjects.getDefault().isProjectOpen(manager.getProject()));
    }

    /**
     * Queues project-scoped registration without filesystem or OpenProjects work
     * on the caller/EDT. Repeated native node construction shares one pending
     * request per manager. The worker waits for initial project opening, then
     * checks admission through {@link #watchOpenProject}; a project closed while
     * waiting cannot acquire a listener or start queued imports.
     * <p>第一步：创建 Project Assets 或其资源节点时调用 watchOpenProjectLater。
     * 第二步：节点构造立即返回，目录注册在后台等项目初始打开完成后执行。
     * 第三步：关闭项目由已有生命周期监听自动清理；独立管理器仍使用 watch。
     * 此入口可从 EDT 调用，无需调用者另外创建线程。</p>
     */
    public static void watchOpenProjectLater(ProjectAssetManager manager) {
        watchOpenProjectLater(manager, FILE_WATCHES, () -> {
            org.netbeans.api.project.ui.OpenProjects.getDefault().openProjects().get();
            return null;
        }, () -> manager.getProject() != null
                && org.netbeans.api.project.ui.OpenProjects.getDefault().isProjectOpen(manager.getProject()));
    }

    static void watchOpenProjectLater(ProjectAssetManager manager, WatchRegistration registration,
            Callable<?> opening, BooleanSupplier admission) {
        if (manager == null || !PENDING_WATCHES.add(manager)) {
            return;
        }
        WATCH_REGISTRATION.post(() -> {
            try {
                opening.call();
                watch(manager, registration, admission);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (Exception failure) {
                java.util.logging.Logger.getLogger(ExternalAssetImport.class.getName()).log(
                        java.util.logging.Level.WARNING, "Could not register external asset watch", failure);
            } finally {
                PENDING_WATCHES.remove(manager);
            }
        });
    }

    // Injectable registration keeps lifecycle races testable without OS timing.
    static void watch(ProjectAssetManager manager, WatchRegistration registration) {
        watch(manager, registration, () -> true);
    }

    static void watch(ProjectAssetManager manager, WatchRegistration registration, BooleanSupplier admission) {
        FileObject root = manager.getAssetFolder();
        File directory = root == null ? null : FileUtil.toFile(root);
        if (directory == null) {
            return;
        }
        String path = directory.toPath().toAbsolutePath().normalize().toString();
        Watch watch;
        synchronized (ExternalAssetImport.class) {
            trackProjects();
            if (WATCHES.containsKey(path)) {
                return;
            }
            watch = new Watch(manager, directory, registration);
            WATCHES.put(path, watch);
        }
        boolean admitted = false;
        try {
            admitted = admission.getAsBoolean();
        } finally {
            if (!admitted) {
                synchronized (ExternalAssetImport.class) {
                    WATCHES.remove(path, watch);
                }
                watch.stop();
            }
        }
        if (!admitted) {
            return;
        }
        watch.start();
    }

    private static final class Watch extends FileChangeAdapter {
        private final ProjectAssetManager manager;
        private final File directory;
        private final WatchRegistration registration;
        private volatile boolean closed;
        private boolean starting;
        private boolean registered;
        private boolean fileRegistrationAttempted;
        private boolean operationRegistrationAttempted;
        private final java.util.concurrent.atomic.AtomicBoolean detached = new java.util.concurrent.atomic.AtomicBoolean();
        private final Set<Path> pending = new LinkedHashSet<>();
        private final Set<Path> sdkOutputs = new HashSet<>();
        private final RequestProcessor.Task task;
        private final OperationAdapter assetOperations = new OperationAdapter() {
            @Override
            public void operationCopy(OperationEvent.Copy event) {
                forgetSdkFiles(event);
            }

            @Override
            public void operationMove(OperationEvent.Move event) {
                forgetSdkFiles(event);
            }
        };

        private void forgetSdkFiles(OperationEvent event) {
            if (closed) {
                return;
            }
            // Native DataObject operations publish after the file creation event.
            // Do not convert or remove copies already managed by the SDK.
            synchronized (pending) {
                if (closed) {
                    return;
                }
                for (FileObject output : event.getObject().files()) {
                    if (!FileUtil.isParentOf(manager.getAssetFolder(), output)) {
                        continue;
                    }
                    File disk = FileUtil.toFile(output);
                    if (disk != null) {
                        Path path = disk.toPath().toAbsolutePath().normalize();
                        pending.removeIf(candidate -> candidate.startsWith(path));
                        sdkOutputs.add(path);
                    }
                }
                if (!sdkOutputs.isEmpty()) {
                    task.schedule(2000);
                }
            }
        }

        private void start() {
            synchronized (this) {
                if (closed || starting || registered) {
                    return;
                }
                starting = true;
            }
            boolean complete = false;
            try {
                operationRegistrationAttempted = true;
                DataLoaderPool.getDefault().addOperationListener(assetOperations);
                if (!closed) {
                    fileRegistrationAttempted = true;
                    registration.add(this, directory);
                }
                complete = true;
            } finally {
                boolean cleanup;
                synchronized (this) {
                    starting = false;
                    registered = complete && !closed;
                    if (!complete) {
                        closed = true;
                    }
                    cleanup = !registered;
                }
                if (cleanup) {
                    detach();
                }
                if (!complete) {
                    synchronized (ExternalAssetImport.class) {
                        WATCHES.remove(directory.toPath().toAbsolutePath().normalize().toString(), this);
                    }
                }
            }
        }

        private void stop() {
            boolean cleanup;
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
                cleanup = !starting;
                registered = false;
            }
            task.cancel();
            if (cleanup) {
                WATCH_CLEANUP.post(this::detach);
            }
        }

        private void detach() {
            if (!detached.compareAndSet(false, true)) {
                return;
            }
            synchronized (pending) {
                pending.clear();
                sdkOutputs.clear();
            }
            try {
                if (fileRegistrationAttempted) {
                    registration.remove(this, directory);
                }
            } finally {
                if (operationRegistrationAttempted) {
                    DataLoaderPool.getDefault().removeOperationListener(assetOperations);
                }
            }
        }

        Watch(ProjectAssetManager manager) {
            this(manager, FileUtil.toFile(manager.getAssetFolder()), FILE_WATCHES);
        }

        Watch(ProjectAssetManager manager, File directory, WatchRegistration registration) {
            this.manager = manager;
            this.directory = directory;
            this.registration = registration;
            task = WORK.create(() -> {
                if (closed) {
                    return;
                }
                List<Path> files;
                synchronized (pending) {
                    if (closed) {
                        return;
                    }
                    files = new ArrayList<>(pending);
                    pending.clear();
                    sdkOutputs.clear();
                }
                if (!closed && files.stream().anyMatch(ExternalAssetImport::needsConversion)) {
                    run(manager, manager.getAssetFolder(), files, true);
                }
            });
        }
        @Override public void fileDataCreated(FileEvent event) {
            if (closed) {
                return;
            }
            File file = FileUtil.toFile(event.getFile());
            if (file == null) {
                return;
            }
            Path path = file.toPath().toAbsolutePath().normalize();
            String relative = FileUtil.getRelativePath(manager.getAssetFolder(), event.getFile());
            // Terrain tools own these editable RGBA weights. Compression can remove
            // their PNG keys and destroys the channel data needed for later painting.
            boolean terrainWeights = relative != null
                    && (relative.toLowerCase(Locale.ROOT).startsWith("textures/terrain-alpha/")
                    || WorldAssetGuard.isManagedPath(event.getFile()));
            if (relative == null || terrainWeights || RadiosityFiles.isGenerated(relative)
                    || Arrays.stream(relative.split("/")).anyMatch(part ->
                    part.startsWith(".") || part.equals("dds") || part.endsWith(".textures"))) {
                return;
            }
            if (!WRITING.containsKey(path)) {
                synchronized (pending) {
                    if (closed) {
                        return;
                    }
                    // A queued folder scan can rediscover files after operationCopy.
                    if (sdkOutputs.contains(path)) {
                        return;
                    }
                    pending.add(path);
                    task.schedule(2000);
                }
            }
        }
        @Override public void fileChanged(FileEvent event) {
            if (closed) {
                return;
            }
            File file = FileUtil.toFile(event.getFile());
            synchronized (pending) {
                if (!closed && file != null && pending.contains(file.toPath().toAbsolutePath().normalize())) {
                    task.schedule(2000);
                }
            }
        }
        @Override public void fileFolderCreated(FileEvent event) {
            if (closed || WorldAssetGuard.isManagedPath(event.getFile())
                    || RadiosityFiles.isGenerated(event.getFile().getPath())) {
                return;
            }
            WORK.post(() -> {
                if (closed) {
                    return;
                }
                var children = event.getFile().getChildren(true);
                while (!closed && children.hasMoreElements()) {
                    FileObject child = children.nextElement();
                    if (child.isData()) {
                        fileDataCreated(new FileEvent(child));
                    }
                }
            });
        }
    }

    private static boolean model(Path path) {
        return Set.of("fbx", "gltf", "glb", "obj", "dae", "blend", "3ds").contains(extension(path));
    }

    private static boolean needsConversion(Path path) {
        return model(path) || image(path) || media(path);
    }
    private static boolean media(Path path) {
        return Set.of("mp3", "mp4", "m4a", "aac", "flac").contains(extension(path));
    }
    private static boolean image(Path path) {
        return Set.of("png", "jpg", "jpeg", "bmp", "gif").contains(extension(path));
    }
    private static String extension(Path path) {
        String name = path.getFileName().toString();
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }
    private static String key(Path path) {
        return path.toString().replace('\\', '/');
    }
    private static <T> T ui(AssetOpenProgress progress, Callable<T> action) throws Exception {
        java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(() -> {
            progress.setDialogVisible(false);
            T result = action.call();
            if (result != null) {
                progress.setDialogVisible(true);
            }
            return result;
        });
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }
    private static void error(Exception error) {
        java.util.logging.Logger.getLogger(ExternalAssetImport.class.getName())
                .log(java.util.logging.Level.WARNING, "Import failed", error);
        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                "Import failed: " + importErrorMessage(error), NotifyDescriptor.ERROR_MESSAGE));
    }

    private static String importErrorMessage(Throwable error) {
        StringBuilder message = new StringBuilder();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (error != null && seen.add(error)) {
            String detail = error.getMessage();
            if (detail != null && !detail.isBlank()) {
                if (!message.isEmpty()) {
                    message.append("\n");
                }
                message.append(detail);
            }
            error = error.getCause();
        }
        return message.toString();
    }

    private static void run(ProjectAssetManager manager, FileObject destination, List<Path> sources, boolean onDisk) {
        if (sources.isEmpty()) {
            return;
        }
        String label = sources.size() == 1 ? sources.getFirst().getFileName().toString() : sources.size() + " items";
        try (AssetOpenProgress progress = AssetOpenProgress.beginImport(label)) {
            importFiles(manager, destination, sources, onDisk, progress);
        }
    }

    private static void importFiles(ProjectAssetManager manager, FileObject destination, List<Path> sources, boolean onDisk,
            AssetOpenProgress progress) {
        Path stage = null;
        boolean published = false;
        try {
            Path root = FileUtil.toFile(manager.getAssetFolder()).toPath().toAbsolutePath().normalize();
            Path target = FileUtil.toFile(destination).toPath().toAbsolutePath().normalize();
            if (!target.startsWith(root)) {
                throw new IOException("Destination is outside Assets");
            }
            Map<Path, Path> inputs = new LinkedHashMap<>();
            for (Path source : sources) {
                if (Files.isSymbolicLink(source)) {
                    throw new IOException("Symbolic links cannot be imported: " + source);
                }
                if (Files.isDirectory(source)) {
                    try (var files = Files.walk(source)) {
                        for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                            Path relative = onDisk ? root.relativize(file)
                                    : root.relativize(target).resolve(source.getFileName()).resolve(source.relativize(file));
                            addInput(inputs, relative, file);
                        }
                    }
                } else if (Files.isRegularFile(source)) {
                    addInput(inputs, onDisk ? root.relativize(source)
                            : root.relativize(target).resolve(source.getFileName()), source);
                }
            }
            if (onDisk && inputs.keySet().stream().noneMatch(ExternalAssetImport::needsConversion)) {
                return;
            }
            progress.phase("Finding model dependencies...");
            Set<Path> originalInputs = Set.copyOf(inputs.keySet());
            Map<Path, Set<Path>> gltfDependencies = new HashMap<>();
            for (Path relative : originalInputs) {
                if ("gltf".equals(extension(relative))) {
                    gltfDependencies.put(relative, addGltfDependencies(inputs, relative, root, onDisk));
                }
            }
            progress.phase("Preparing " + inputs.size() + " source files...");
            stage = FileUtil.normalizeFile(Files.createTempDirectory(root.getParent(), ".jme-import-").toFile()).toPath();
            for (var entry : inputs.entrySet()) {
                Path staged = stage.resolve(entry.getKey());
                Files.createDirectories(staged.getParent());
                Files.copy(entry.getValue(), staged);
            }
            FileUtil.refreshFor(stage.toFile());
            ProjectAssetManager staging = new ProjectAssetManager(FileUtil.toFileObject(stage.toFile()));
            staging.registerLocator(stage.toFile().getCanonicalPath(), RootLockingFileLocator.class);
            final Path stagingRoot = stage;
            Set<Path> used = new HashSet<>();
            Set<Path> retain = new HashSet<>();
            Set<Path> consumed = new HashSet<>();
            Set<Path> outputs = new LinkedHashSet<>();
            // Each invocation owns its preferences. Model dependencies are resolved
            // before counting independent textures that will receive their own prompts.
            int remainingModels = (int) inputs.keySet().stream().filter(ExternalAssetImport::model).count();
            ModelConversionOptions.BatchChoice modelDefaults = null;
            for (Path relative : inputs.keySet()) {
                if (!model(relative)) {
                    continue;
                }
                boolean hasMoreModels = --remainingModels > 0;
                progress.phase("Reading model: " + relative.getFileName());
                FileObject source = staging.getAssetFolder().getFileObject(key(relative));
                Set<Path> dependencies = new HashSet<>(gltfDependencies.getOrDefault(relative, Set.of()));
                List<String> missing = new ArrayList<>();
                com.jme3.asset.AssetEventListener listener = new com.jme3.asset.AssetEventListener() {
                    @Override public void assetLoaded(com.jme3.asset.AssetKey asset) {
                        // FBX probes several texture locations. A successful fallback
                        // resolves earlier misses for that same texture filename.
                        if ("fbx".equals(extension(relative))) {
                            Path resolved = Path.of(asset.getName()).getFileName();
                            missing.removeIf(candidate -> Path.of(candidate).getFileName().equals(resolved));
                        }
                    }
                    @Override public void assetRequested(com.jme3.asset.AssetKey asset) {
                        Path path = Path.of(asset.getName());
                        // Load FBX dependencies lazily through normal asset keys,
                        // staging only files actually requested by the loader.
                        if (!onDisk && "fbx".equals(extension(relative))) {
                            stageFbxDependency(inputs.get(relative), relative, path, stagingRoot);
                        }
                        Path existing = root.resolve(path).normalize();
                        if (onDisk && existing.startsWith(root) && Files.isRegularFile(existing)
                                && !Files.exists(stagingRoot.resolve(path))) {
                            try {
                                Files.createDirectories(stagingRoot.resolve(path).getParent());
                                Files.copy(existing, stagingRoot.resolve(path));
                            } catch (IOException failure) {
                                throw new java.io.UncheckedIOException(failure);
                            }
                        }
                        if (Files.isRegularFile(stagingRoot.resolve(path))) {
                            dependencies.add(path);
                        }
                    }
                    @Override public void assetDependencyNotFound(com.jme3.asset.AssetKey parent, com.jme3.asset.AssetKey dependency) {
                        missing.add(dependency.getName());
                    }
                };
                staging.addAssetEventListener(listener);
                Spatial loaded;
                try {
                    if ("fbx".equals(extension(relative))) {
                        FBX_IMPORT.set(new FbxImportContext(staging, stagingRoot));
                    }
                    loaded = staging.loadModel(key(relative));
                } finally {
                    FBX_IMPORT.remove();
                    staging.removeAssetEventListener(listener);
                }
                if (loaded == null || !missing.isEmpty()) {
                    throw new IOException("Missing or unreadable model dependencies: " + relative + " " + missing);
                }
                dependencies.add(relative);
                ModelConversionOptions.BatchChoice choice = modelDefaults;
                if (choice == null) {
                    var analysis = ModelConversionAnalysis.inspect(loaded);
                    choice = ui(progress, () -> ModelConversionOptions.askForBatch(analysis, relative.toString(),
                            new JCheckBox("Copy original resources to Assets", false), manager, hasMoreModels));
                    if (choice == null) {
                        return;
                    }
                    if (choice.applyToBatch()) {
                        modelDefaults = choice;
                    }
                }
                ModelConversionOptions options = choice.options();
                progress.phase("Converting model: " + relative.getFileName());
                Spatial prepared = ModelConversionPreparation.prepareForExport(
                        loaded, options, staging, manager, source, progress::phase);
                if (options.importsSourceMaterials()) {
                    outputs.addAll(directTextureKeys(prepared, staging, stage));
                }
                Path output = relative.resolveSibling(source.getName() + ".j3o");
                if (inputs.containsKey(output)) {
                    throw new IOException("Batch already contains the model output: " + output);
                }
                progress.phase("Writing model: " + output.getFileName());
                BinaryExporter.getInstance().save(prepared, stage.resolve(output).toFile());
                outputs.add(output);
                used.addAll(dependencies);
                consumed.addAll(dependencies);
                if (choice.retainSource()) {
                    retain.addAll(dependencies);
                }
                staging.clearCache();
            }
            int remainingTextures = (int) inputs.keySet().stream()
                    .filter(path -> !used.contains(path) && image(path)).count();
            TextureChoice textureDefaults = null;
            for (Path relative : inputs.keySet()) {
                if (used.contains(relative) || !image(relative)) {
                    continue;
                }
                progress.phase("Reading texture: " + relative.getFileName());
                BufferedImage pixels = ImageIO.read(stage.resolve(relative).toFile());
                if (pixels == null) {
                    throw new IOException("Cannot decode " + relative);
                }
                boolean hasMoreTextures = --remainingTextures > 0;
                TextureChoice choice = textureDefaults;
                boolean detected = looksNormal(relative, pixels);
                boolean batch = choice != null;
                if (choice == null) {
                    choice = ui(progress, () -> textureChoice(relative, pixels, hasMoreTextures, detected));
                    if (choice == null) {
                        return;
                    }
                    if (choice.applyToBatch()) {
                        textureDefaults = choice;
                    }
                }
                progress.phase("Converting texture: " + relative.getFileName());
                BufferedImage resized = new BufferedImage(choice.width(), choice.height(), BufferedImage.TYPE_INT_ARGB);
                var graphics = resized.createGraphics();
                graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                        java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                graphics.drawImage(pixels, 0, 0, choice.width(), choice.height(), null);
                graphics.dispose();
                int levels = choice.mips() ? 32 - Integer.numberOfLeadingZeros(Math.max(choice.width(), choice.height())) : 1;
                Path output = relative.resolveSibling(relative.getFileName() + ".dds");
                if (inputs.containsKey(output)) {
                    throw new IOException("Batch already contains the texture output: " + output);
                }
                PortableModelDds.write(resized, stage.resolve(output), levels,
                        batch ? detected && choice.autoNormals() : choice.normal());
                outputs.add(output);
                consumed.add(relative);
                if (choice.retain()) {
                    retain.add(relative);
                }
            }
            int remainingAudio = (int) inputs.keySet().stream().filter(ExternalAssetImport::media).count();
            AudioChoice audioDefaults = null;
            for (Path relative : inputs.keySet()) {
                if (!media(relative)) {
                    continue;
                }
                boolean hasMoreAudio = --remainingAudio > 0;
                AudioChoice choice = audioDefaults;
                if (choice == null) {
                    choice = ui(progress, () -> audioChoice(relative, hasMoreAudio));
                    if (choice == null) {
                        return;
                    }
                    if (choice.applyToBatch()) {
                        audioDefaults = choice;
                    }
                }
                Path output = relative.resolveSibling(relative.getFileName() + ".ogg");
                if (inputs.containsKey(output)) {
                    throw new IOException("Batch contains audio output: " + output);
                }
                progress.phase("Converting audio: " + relative.getFileName());
                AudioImportConverter.convert(stage.resolve(relative), stage.resolve(output), choice.sampleRate(), choice.bitrate());
                outputs.add(output);
                consumed.add(relative);
                if (choice.retain()) {
                    retain.add(relative);
                }
            }
            progress.phase("Saving imported assets...");
            // Non-convertible files are copied as-is, except consumed model sidecars.
            for (Path relative : inputs.keySet()) {
                if (!consumed.contains(relative)) {
                    outputs.add(relative);
                }
            }
            outputs.addAll(retain);
            for (var input : inputs.entrySet()) {
                if (Files.mismatch(input.getValue(), stage.resolve(input.getKey())) != -1) {
                    throw new IOException("Source changed during import; retry after copying finishes: " + input.getValue());
                }
            }
            publish(stage, root, outputs);
            published = true;
            if (onDisk) {
                for (Path relative : originalInputs) {
                    if (!consumed.contains(relative)) {
                        continue;
                    }
                    Path original = inputs.get(relative);
                    if (original != null && !retain.contains(relative) && !outputs.contains(relative)
                            && Files.mismatch(original, stage.resolve(relative)) == -1) {
                        Files.delete(original);
                    }
                }
            }
            manager.clearCache();
            manager.getAssetFolder().refresh(true);
            if (!outputs.isEmpty()) {
                String output = outputs.stream().filter(path -> "j3o".equals(extension(path))).findFirst()
                        .map(ExternalAssetImport::key).orElse(outputs.size() + " files");
                SwingUtilities.invokeLater(() -> org.openide.awt.StatusDisplayer.getDefault()
                        .setStatusText("Import complete: " + output));
            }
        } catch (Exception failure) {
            progress.close();
            error(failure);
        } finally {
            if (stage != null) {
                // Only the private directory returned by createTempDirectory is removed.
                try {
                    new com.jme3.gde.texturetools.GeneratedTextures(stage).delete(stage);
                } catch (IOException failure) {
                    java.util.logging.Logger.getLogger(ExternalAssetImport.class.getName())
                            .log(java.util.logging.Level.WARNING, "Cannot remove import staging directory: " + stage, failure);
                    DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                            (published ? "Assets were imported successfully. " : "Import staging cleanup was incomplete. ")
                            + "Could not remove temporary directory: " + stage + "\n" + failure.getMessage(),
                            NotifyDescriptor.WARNING_MESSAGE));
                }
            }
        }
    }

    private static Set<Path> addGltfDependencies(Map<Path, Path> inputs, Path model, Path root, boolean onDisk)
            throws IOException {
        Path source = inputs.get(model);
        Path sourceFolder = source.getParent();
        Path allowedFolder = onDisk ? root : sourceFolder;
        Path destinationFolder = model.getParent() == null ? Path.of("") : model.getParent();
        Set<Path> dependencies = new LinkedHashSet<>();
        try (var reader = Files.newBufferedReader(source)) {
            var document = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
            for (String section : List.of("buffers", "images")) {
                var entries = document.getAsJsonArray(section);
                if (entries == null) {
                    continue;
                }
                for (var entry : entries) {
                    var uri = entry.getAsJsonObject().get("uri");
                    if (uri == null || uri.isJsonNull()) {
                        continue;
                    }
                    String reference = uri.getAsString();
                    if (reference.startsWith("data:")) {
                        continue;
                    }
                    // Match GltfLoader, including %2F used by Godot for texture subdirectories.
                    String decoded = java.net.URLDecoder.decode(reference, java.nio.charset.StandardCharsets.UTF_8);
                    if (decoded.isEmpty() || decoded.indexOf(':') >= 0 || decoded.indexOf('\\') >= 0
                            || reference.indexOf('?') >= 0 || reference.indexOf('#') >= 0) {
                        throw new IOException("Expected a local glTF dependency path: " + reference);
                    }
                    Path path = Path.of(decoded);
                    Path dependency = sourceFolder.resolve(path).normalize();
                    Path destination = destinationFolder.resolve(path).normalize();
                    if (path.isAbsolute() || !dependency.startsWith(allowedFolder)
                            || destination.startsWith("..")) {
                        throw new IOException("glTF dependency is outside the import folder: " + reference);
                    }
                    Path existing = inputs.get(destination);
                    if (existing != null && !existing.equals(dependency)) {
                        throw new IOException("Conflicting glTF dependency at " + destination);
                    }
                    if (!Files.isRegularFile(dependency) || !dependency.toRealPath().startsWith(allowedFolder.toRealPath())) {
                        throw new IOException("Missing or inaccessible glTF dependency: " + dependency);
                    }
                    addInput(inputs, destination, dependency);
                    dependencies.add(destination);
                }
            }
        } catch (com.google.gson.JsonParseException | IllegalArgumentException | IllegalStateException failure) {
            throw new IOException("Invalid glTF dependency list: " + source.getFileName(), failure);
        }
        return dependencies;
    }

    private record FbxImportContext(com.jme3.asset.AssetManager manager, Path stage) {
    }

    private static final ThreadLocal<FbxImportContext> FBX_IMPORT = new ThreadLocal<>();

    /**
     * Resolves a declared absolute texture only during this worker's FBX import.
     * Local model-relative assets take precedence in the loader. The result is
     * copied into staging and published through the ordinary dependency list.
     * 绗竴姝ワ細姝ｅ父瀵煎叆 FBX锛涚浜屾锛氭湰鍦扮浉瀵圭汗鐞嗙己澶辨椂灏濊瘯鍘熷鏂囦欢澹版槑鐨勭粷瀵硅矾寰勩€?     * 涓嶆敞鍐屽叏鐩樺畾浣嶅櫒锛屼篃涓嶅湪鏅€氭ā鍨嬮瑙堟椂璁块棶澶栭儴鏂囦欢銆?     */
    public static String stageDeclaredFbxTexture(com.jme3.asset.AssetManager manager,
            String model, String reference) throws IOException {
        FbxImportContext context = FBX_IMPORT.get();
        if (context == null || context.manager() != manager) {
            return null;
        }
        Path source;
        try {
            source = Path.of(reference.replace('\\', '/'));
        } catch (java.nio.file.InvalidPathException invalid) {
            return null;
        }
        if (!source.isAbsolute() || !Files.isRegularFile(source) || Files.isSymbolicLink(source)
                || !Set.of("png", "jpg", "jpeg", "dds", "tga", "bmp", "gif").contains(extension(source))) {
            return null;
        }
        Path parent = Path.of(model).getParent();
        Path key = (parent == null ? Path.of("") : parent).resolve("textures").resolve(source.getFileName()).normalize();
        Path output = context.stage().resolve(key).normalize();
        if (!output.startsWith(context.stage())) {
            return null;
        }
        if (!Files.exists(output)) {
            Files.createDirectories(output.getParent());
            Files.copy(source, output);
        }
        return key(key);
    }

    private static void stageFbxDependency(Path source, Path model, Path requested, Path stage) {
        Path folder = model.getParent() == null ? Path.of("") : model.getParent();
        Path key = requested.normalize();
        if (key.isAbsolute() || key.startsWith("..")
                || (!folder.toString().isEmpty() && !key.startsWith(folder))
                || Files.exists(stage.resolve(key))) {
            return;
        }
        Path sourceFolder = source.getParent();
        Path dependency = sourceFolder.resolve(folder.relativize(key)).normalize();
        try {
            if (!Files.isRegularFile(dependency)
                    || !dependency.toRealPath().startsWith(sourceFolder.toRealPath())) {
                return;
            }
            Path output = stage.resolve(key);
            Files.createDirectories(output.getParent());
            Files.copy(dependency, output);
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot stage FBX dependency " + dependency, failure);
        }
    }

    private static void addInput(Map<Path, Path> inputs, Path relative, Path source) throws IOException {
        if (relative.isAbsolute() || relative.normalize().startsWith("..") || Files.isSymbolicLink(source)) {
            throw new IOException("Invalid import path: " + source);
        }
        Path previous = inputs.putIfAbsent(relative, source);
        if (previous != null && !previous.equals(source)) {
            throw new IOException("Two source files have the same destination: " + relative);
        }
    }

    private record AudioChoice(int sampleRate, int bitrate, boolean retain, boolean applyToBatch) {
    }

    private static AudioChoice audioChoice(Path file, boolean hasMoreAudio) {
        JPanel rows = new JPanel(new java.awt.GridLayout(0, 2, 8, 6));
        JComboBox<Integer> rate = new JComboBox<>(new Integer[]{44100, 48000, 22050});
        JComboBox<Integer> bitrate = new JComboBox<>(new Integer[]{160, 96, 128, 192, 256});
        JCheckBox keep = new JCheckBox("Copy original resources to Assets", false);
        rows.add(new JLabel("Convert first audio track to OGG Vorbis"));
        rows.add(new JLabel(file.toString()));
        rows.add(new JLabel("Sample rate (Hz)"));
        rows.add(rate);
        rows.add(new JLabel("Bitrate (kbps)"));
        rows.add(bitrate);
        rows.add(keep);
        var action = ImportBatchPrompt.ask(new NotifyDescriptor.Confirmation(rows,
                "Import audio", NotifyDescriptor.OK_CANCEL_OPTION), hasMoreAudio);
        if (action == ImportBatchPrompt.Choice.CANCEL) {
            return null;
        }
        return new AudioChoice((Integer) rate.getSelectedItem(), (Integer) bitrate.getSelectedItem() * 1000,
                keep.isSelected(), action == ImportBatchPrompt.Choice.SAME_TYPE);
    }

    private record TextureChoice(int width, int height, boolean mips, boolean retain,
            boolean normal, boolean autoNormals, boolean applyToBatch) {
    }

    static boolean looksNormal(Path file, BufferedImage image) {
        String name = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        if (name.matches(".*(?:normal(?:map)?(?:dx|gl)?|(?:^|[_.-])(?:nrm|nor|n))(?:[_.-].*)")) {
            return true;
        }
        int matches = 0;
        for (int i = 0; i < 64; i++) {
            int pixel = image.getRGB((i % 8 * 2 + 1) * image.getWidth() / 16,
                    (i / 8 * 2 + 1) * image.getHeight() / 16);
            int x = (pixel >> 16 & 255) - 128;
            int y = (pixel >> 8 & 255) - 128;
            int z = (pixel & 255) - 128;
            int lengthSquared = x * x + y * y + z * z;
            if (z > 75 && lengthSquared > 13700 && lengthSquared < 19000) {
                matches++;
            }
        }
        return matches >= 56;
    }

    private static TextureChoice textureChoice(Path file, BufferedImage image, boolean hasMoreTextures, boolean detected) {
        JPanel panel = new JPanel(new java.awt.GridLayout(0, 2, 8, 6));
        JSpinner width = new JSpinner(new SpinnerNumberModel(image.getWidth(), 1, 16384, 1));
        JSpinner height = new JSpinner(new SpinnerNumberModel(image.getHeight(), 1, 16384, 1));
        JCheckBox mip = new JCheckBox("Generate mipmaps", true);
        JCheckBox retain = new JCheckBox("Copy original resources to Assets", false);
        panel.add(new JLabel("Source: " + image.getWidth() + " x " + image.getHeight()));
        panel.add(new JLabel("DDS / BC3 (RGBA)"));
        panel.add(new JLabel("Width"));
        panel.add(width);
        panel.add(new JLabel("Height"));
        panel.add(height);
        JCheckBox normal = new JCheckBox("Normal variance mipmaps (Toksvig)", detected);
        normal.setToolTipText("Opaque normal maps only. Packed alpha is preserved. Batch detection runs per file.");
        mip.addItemListener(event -> normal.setEnabled(mip.isSelected()));
        panel.add(normal);
        panel.add(new JLabel("Requires mipmaps"));
        panel.add(mip);
        panel.add(retain);
        if (hasMoreTextures) {
            panel.add(new JLabel("Batch size"));
            panel.add(new JLabel("Same output width and height"));
        }
        var dialog = new NotifyDescriptor.Confirmation(panel, "Convert texture - " + file,
                NotifyDescriptor.OK_CANCEL_OPTION);
        while (true) {
            var action = ImportBatchPrompt.ask(dialog, hasMoreTextures);
            if (action == ImportBatchPrompt.Choice.CANCEL) {
                return null;
            }
            try {
                width.commitEdit();
                height.commitEdit();
                int w = ((Number) width.getValue()).intValue();
                int h = ((Number) height.getValue()).intValue();
                if ((long) w * h > 64L * 1024 * 1024) {
                    throw new IllegalArgumentException("Texture exceeds 64 million pixels");
                }
                return new TextureChoice(w, h, mip.isSelected(), retain.isSelected(),
                        normal.isSelected(), !detected || normal.isSelected(),
                        action == ImportBatchPrompt.Choice.SAME_TYPE);
            } catch (Exception failure) {
                DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(failure.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
            }
        }
    }

    private static Set<Path> directTextureKeys(Spatial model, ProjectAssetManager assets, Path stage) throws IOException {
        Set<Path> resources = new LinkedHashSet<>();
        var store = new com.jme3.gde.texturetools.GeneratedTextures(stage);
        IOException[] failure = {null};
        model.depthFirstTraversal(spatial -> {
            if (spatial instanceof Geometry geometry && geometry.getMaterial() != null) {
                for (var parameter : geometry.getMaterial().getParams()) {
                    if (parameter instanceof MatParamTexture param && param.getTextureValue().getKey() instanceof TextureKey original) {
                        try {
                            Path resolved = store.resolve(original.getName());
                            Path relative = resolved == null ? Path.of(original.getName()) : stage.relativize(resolved);
                            if (Files.isRegularFile(stage.resolve(relative))) {
                                resources.add(relative);
                                TextureKey replacement = new TextureKey(key(relative), original.isFlipY());
                                replacement.setGenerateMips(original.isGenerateMips());
                                replacement.setAnisotropy(original.getAnisotropy());
                                replacement.setTextureTypeHint(original.getTextureTypeHint());
                                param.getTextureValue().setKey(replacement);
                            }
                        } catch (IOException ex) {
                            failure[0] = ex;
                        }
                    }
                }
            }
        });
        if (failure[0] != null) {
            throw failure[0];
        }
        return resources;
    }

    static void publish(Path stage, Path root, Set<Path> outputs) throws IOException {
        Object batch = new Object();
        Map<Path, Path> pending = new LinkedHashMap<>();
        List<Path> created = new ArrayList<>();
        for (Path relative : outputs) {
            Path destination = root.resolve(relative).normalize();
            Path source = stage.resolve(relative).normalize();
            if (!destination.startsWith(root) || !source.startsWith(stage)
                    || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Invalid output: " + relative);
            }
            if (Files.notExists(destination, LinkOption.NOFOLLOW_LINKS)) {
                pending.put(destination, source);
            } else if (Files.mismatch(source, destination) != -1) {
                throw new IOException("Destination already exists (nothing overwritten): " + destination);
            }
        }
        try {
            for (var entry : pending.entrySet()) {
                Path destination = entry.getKey();
                Files.createDirectories(destination.getParent());
                // NetBeans MIME detection can lock any temporary file created under Assets.
                // Move only finished outputs. Consumed inputs for the later mismatch check stay staged.
                WRITING.put(destination, batch);
                try {
                    withSharingRetry(() -> Files.move(entry.getValue(), destination));
                    created.add(destination);
                } catch (IOException | RuntimeException failure) {
                    WRITING.remove(destination, batch);
                    throw failure;
                }
            }
            FileUtil.refreshFor(root.toFile());
        } catch (IOException | RuntimeException failure) {
            for (Path path : created.reversed()) {
                try {
                    withSharingRetry(() -> Files.deleteIfExists(path));
                } catch (IOException | RuntimeException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                } finally {
                    WRITING.remove(path, batch);
                }
            }
            throw failure;
        }
        // Retain suppression until the filesystem refresh has dispatched its events.
        WORK.post(() -> created.forEach(path -> WRITING.remove(path, batch)), 5000);
    }

    @FunctionalInterface
    private interface FileOperation {
        void run() throws IOException;
    }

    private static void withSharingRetry(FileOperation operation) throws IOException {
        // Windows reports sharing violations as a generic FileSystemException with localized text.
        // Five backoffs total 1550 ms. Never retry a collision or a missing source.
        for (int delay = 50; ; delay *= 2) {
            try {
                operation.run();
                return;
            } catch (FileSystemException failure) {
                if (File.separatorChar != '\\' || delay > 800
                        || (failure.getClass() != FileSystemException.class && !(failure instanceof AccessDeniedException))) {
                    throw failure;
                }
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    InterruptedIOException cancelled = new InterruptedIOException("Import interrupted during file retry");
                    cancelled.initCause(failure);
                    throw cancelled;
                }
            }
        }
    }
}
