package com.jme3.gde.core.assets;

import java.awt.Dialog;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileChangeListener;
import org.openide.filesystems.FileEvent;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.RequestProcessor;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Deterministic close/registration races without launching the SDK or scene renderer. */
public final class ExternalAssetWatchLifecycleSmoke {
    private static final AtomicInteger dialogs = new AtomicInteger();
    private static volatile org.netbeans.api.project.Project[] openProjects = new org.netbeans.api.project.Project[0];
    private static volatile java.util.concurrent.Future<org.netbeans.api.project.Project[]> initialOpening =
            java.util.concurrent.CompletableFuture.completedFuture(openProjects);
    private static volatile CountDownLatch openingEntered;
    private static volatile boolean checkProjectThread;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(ExternalAssetWatchLifecycleSmoke.class.getClassLoader(), projects(),
                    (org.openide.util.ContextGlobalProvider) () -> org.openide.util.Lookup.EMPTY,
                    new DialogDisplayer() {
                public Object notify(NotifyDescriptor descriptor) {
                    dialogs.incrementAndGet();
                    return NotifyDescriptor.CANCEL_OPTION;
                }
                public Dialog createDialog(DialogDescriptor descriptor) {
                    throw new AssertionError("Lifecycle test must not create a dialog");
                }
            }), Lookups.exclude(Lookups.metaInfServices(ExternalAssetWatchLifecycleSmoke.class.getClassLoader()),
                    org.openide.windows.WindowManager.class, org.netbeans.spi.project.FileOwnerQueryImplementation.class));
        }

        private static Object projects() {
            Class<?> type = org.netbeans.modules.project.uiapi.OpenProjectsTrampoline.class;
            return java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> {
                        if (method.getName().equals("hashCode")) {
                            return System.identityHashCode(proxy);
                        }
                        if (method.getName().equals("equals")) {
                            return proxy == args[0];
                        }
                        if (method.getName().equals("getOpenProjectsAPI")) {
                            require(!checkProjectThread || !SwingUtilities.isEventDispatchThread(), "OpenProjects lookup on EDT");
                            return openProjects;
                        }
                        if (method.getName().equals("openProjectsAPI")) {
                            require(!checkProjectThread || !SwingUtilities.isEventDispatchThread(), "Project opening wait on EDT");
                            if (openingEntered != null) {
                                openingEntered.countDown();
                            }
                            return initialOpening;
                        }
                        return null;
                    });
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            Path root = Files.createTempDirectory(Path.of(args[0]), "watch-lifecycle-");
            blockedRegistration(root);
            failedRegistration(root);
            closedBeforePublication(root);
            nativeNodeConstruction(root);
            existingFiles(root);
            System.out.println("EXTERNAL_ASSET_WATCH_LIFECYCLE_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void blockedRegistration(Path root) throws Exception {
        ProjectAssetManager first = manager(root.resolve("first"));
        ProjectAssetManager second = manager(root.resolve("second"));
        FileObject pending = FileUtil.createData(first.getAssetFolder(), "pending.png");
        FileObject late = FileUtil.createData(first.getAssetFolder(), "late.png");
        Registration blocked = new Registration(true, false);
        Registration unrelated = new Registration(false, false);
        FutureTask<Void> start = async(() -> ExternalAssetImport.watch(first, blocked));
        if (!blocked.entered.await(5, TimeUnit.SECONDS)) {
            if (start.isDone()) {
                start.get();
            }
            throw new AssertionError("First registration did not enter: " + first.getAssetFolder()
                    + " disk=" + FileUtil.toFile(first.getAssetFolder()));
        }
        try {
            FutureTask<Void> other = async(() -> ExternalAssetImport.watch(second, unrelated));
            other.get(2, TimeUnit.SECONDS);
            require(unrelated.listeners.size() == 1, "Unrelated registration waited for the first tree");
            blocked.listener.fileDataCreated(new FileEvent(pending));
            task(blocked.listener).schedule(30000);
            FutureTask<Void> close = new FutureTask<>(() -> {
                closeProjects();
                return null;
            });
            SwingUtilities.invokeLater(close);
            close.get(2, TimeUnit.SECONDS);
            require(!start.isDone(), "Close race did not overlap blocked registration");
            require(watches().isEmpty(), "Closing projects retained registry references");
            int queued = pending(blocked.listener).size();
            blocked.listener.fileDataCreated(new FileEvent(late));
            require(closed(blocked.listener) && pending(blocked.listener).size() == queued,
                    "Closed watcher accepted a late file event");
        } finally {
            blocked.release.countDown();
        }
        start.get(5, TimeUnit.SECONDS);
        require(blocked.removed.await(5, TimeUnit.SECONDS), "Late registration was not detached");
        require(unrelated.removed.await(5, TimeUnit.SECONDS), "Completed registration was not detached");
        require(blocked.listeners.isEmpty() && unrelated.listeners.isEmpty(), "Orphan recursive listener");
        require(blocked.removals.get() == 1 && unrelated.removals.get() == 1, "Duplicate listener cleanup");
        require(pending(blocked.listener).isEmpty(), "Closed watcher retained pending imports");
        RequestProcessor work = work();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        work.post(() -> {
            entered.countDown();
            await(release);
        });
        require(entered.await(5, TimeUnit.SECONDS), "Import worker did not enter barrier");
        blocked.listener.fileFolderCreated(new FileEvent(first.getAssetFolder()));
        release.countDown();
        work.post(() -> { }).waitFinished();
        require(dialogs.get() == 0, "A closed project started conversion options");
        System.out.println("WATCH_REGISTRATION_CLOSE_AND_UNRELATED_PROJECT_PASS");
    }

    private static void failedRegistration(Path root) throws Exception {
        ProjectAssetManager manager = manager(root.resolve("failed"));
        Registration failed = new Registration(false, true);
        boolean rejected = false;
        try {
            ExternalAssetImport.watch(manager, failed);
        } catch (IllegalStateException expected) {
            rejected = true;
        }
        require(rejected && failed.listeners.isEmpty() && failed.removals.get() == 1,
                "Partial registration was not rolled back");
        require(watches().isEmpty(), "Failed registration prevented retry");
        Registration retry = new Registration(false, false);
        ExternalAssetImport.watch(manager, retry);
        require(retry.listeners.size() == 1, "Registration could not be retried");
        closeProjects();
        require(retry.removed.await(5, TimeUnit.SECONDS), "Retried registration was not detached");
        System.out.println("WATCH_PARTIAL_FAILURE_AND_RETRY_PASS");
    }

    private static void existingFiles(Path root) throws Exception {
        ProjectAssetManager manager = manager(root.resolve("existing"));
        Path source = FileUtil.toFile(manager.getAssetFolder()).toPath().resolve("existing.png");
        byte[] bytes = {1, 2, 3};
        Files.write(source, bytes);
        FileUtil.refreshFor(source.toFile());
        ExternalAssetImport.watch(manager);
        try {
            Thread.sleep(2300);
            work().post(() -> { }).waitFinished();
            SwingUtilities.invokeAndWait(() -> { });
            require(java.util.Arrays.equals(bytes, Files.readAllBytes(source)), "Registration changed an existing file");
            require(!Files.exists(source.resolveSibling("existing.png.dds")) && dialogs.get() == 0,
                    "Existing files were treated as new imports");
        } finally {
            closeProjects();
        }
        System.out.println("WATCH_EXISTING_CONTENT_UNCHANGED_PASS");
    }

    private static void closedBeforePublication(Path root) throws Exception {
        Path path = Files.createDirectories(root.resolve("closed-before-publication"));
        var fs = new org.openide.filesystems.LocalFileSystem();
        fs.setRootDirectory(path.toFile());
        class ClosingManager extends ProjectAssetManager {
            CountDownLatch entered;
            CountDownLatch release;

            ClosingManager() {
                super(fs.getRoot());
            }

            @Override
            public FileObject getAssetFolder() {
                if (entered != null) {
                    entered.countDown();
                    await(release);
                }
                return super.getAssetFolder();
            }
        }
        ClosingManager manager = new ClosingManager();
        manager.entered = new CountDownLatch(1);
        manager.release = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean(true);
        Registration registration = new Registration(false, false);
        FutureTask<Void> late = async(() -> ExternalAssetImport.watch(manager, registration, open::get));
        require(manager.entered.await(5, TimeUnit.SECONDS), "Pre-publication barrier did not enter");
        closeProjects();
        open.set(false);
        manager.release.countDown();
        late.get(5, TimeUnit.SECONDS);
        require(watches().isEmpty() && registration.listeners.isEmpty() && registration.entered.getCount() == 1,
                "A watcher was admitted after its project closed before registry publication");

        ProjectAssetManager unrelated = manager(root.resolve("admission-unrelated"));
        CountDownLatch checking = new CountDownLatch(1);
        CountDownLatch checked = new CountDownLatch(1);
        FutureTask<Void> predicate = async(() -> ExternalAssetImport.watch(manager, registration, () -> {
            require(!Thread.holdsLock(ExternalAssetImport.class), "Admission holds the registry lock");
            checking.countDown();
            await(checked);
            return false;
        }));
        require(checking.await(5, TimeUnit.SECONDS), "Admission barrier did not enter");
        Registration other = new Registration(false, false);
        async(() -> ExternalAssetImport.watch(unrelated, other)).get(2, TimeUnit.SECONDS);
        checked.countDown();
        predicate.get(5, TimeUnit.SECONDS);
        require(other.listeners.size() == 1, "Rejected admission blocked or removed another manager");
        closeProjects();
        require(other.removed.await(5, TimeUnit.SECONDS), "Unrelated admitted watcher did not detach");
        ExternalAssetImport.watchOpenProject(manager);
        require(watches().isEmpty(), "Real-project entry admitted a dummy/closed project");
        System.out.println("WATCH_CLOSE_BEFORE_PUBLICATION_ADMISSION_PASS");
    }

    private static ProjectAssetManager manager(Path path) throws Exception {
        Files.createDirectories(path);
        org.openide.filesystems.LocalFileSystem filesystem = new org.openide.filesystems.LocalFileSystem();
        filesystem.setRootDirectory(path.toFile());
        return new ProjectAssetManager(filesystem.getRoot());
    }

    private static final class ThreadCheckedManager extends ProjectAssetManager {
        final AtomicInteger workerFolders = new AtomicInteger();
        boolean ready;

        ThreadCheckedManager(FileObject root) {
            super(root);
            ready = true;
        }

        @Override
        public FileObject getAssetFolder() {
            if (ready) {
                require(!SwingUtilities.isEventDispatchThread(), "Native node synchronously resolves/import-watches Assets on EDT");
                workerFolders.incrementAndGet();
            }
            return super.getAssetFolder();
        }
    }

    private static ThreadCheckedManager checkedManager(Path root) throws Exception {
        Files.createDirectories(root);
        Files.writeString(root.resolve("native.txt"), "native");
        var fs = new org.openide.filesystems.LocalFileSystem();
        fs.setRootDirectory(root.toFile());
        return new ThreadCheckedManager(fs.getRoot());
    }

    private static void constructNativeNodes(ThreadCheckedManager manager) throws Exception {
        FileObject folder = manager.getAssetFolder();
        var folderNode = org.openide.loaders.DataFolder.findFolder(folder).getNodeDelegate();
        var fileNode = org.openide.loaders.DataObject.find(folder.getFileObject("native.txt")).getNodeDelegate();
        FutureTask<Void> construction = new FutureTask<>(() -> {
            new com.jme3.gde.core.assets.nodes.ProjectAssetsNode(manager, manager.getProject(), folderNode);
            for (int i = 0; i < 12; i++) {
                new com.jme3.gde.core.assets.nodes.AssetNode(manager, fileNode);
            }
            return null;
        });
        SwingUtilities.invokeLater(construction);
        construction.get(2, TimeUnit.SECONDS);
    }

    private static Set<?> pendingWatches() throws Exception {
        return (Set<?>) field(ExternalAssetImport.class, "PENDING_WATCHES").get(null);
    }

    private static void waitPending(ProjectAssetManager manager) throws Exception {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (pendingWatches().contains(manager) && System.nanoTime() < limit) {
            Thread.sleep(10);
        }
        require(!pendingWatches().contains(manager), "Async watcher retained a completed/closed manager");
    }

    private static void nativeNodeConstruction(Path root) throws Exception {
        ThreadCheckedManager manager = checkedManager(root.resolve("native-initial-opening"));
        var opening = new java.util.concurrent.CompletableFuture<org.netbeans.api.project.Project[]>();
        openProjects = new org.netbeans.api.project.Project[]{manager.getProject()};
        initialOpening = opening;
        openingEntered = new CountDownLatch(1);
        checkProjectThread = true;
        constructNativeNodes(manager);
        require(openingEntered.await(5, TimeUnit.SECONDS), "Native nodes did not queue initial project wait");
        require(pendingWatches().size() == 1 && watches().isEmpty(), "Repeated native nodes did not share one initial-opening request");
        FutureTask<Void> heartbeat = new FutureTask<>(() -> null);
        SwingUtilities.invokeLater(heartbeat);
        heartbeat.get(1, TimeUnit.SECONDS);
        opening.complete(openProjects);
        waitPending(manager);
        require(watches().size() == 1 && manager.workerFolders.get() > 0, "Native project was not watched after initial opening");
        closeProjects();

        ThreadCheckedManager closed = checkedManager(root.resolve("native-closed-during-opening"));
        var closedOpening = new java.util.concurrent.CompletableFuture<org.netbeans.api.project.Project[]>();
        initialOpening = closedOpening;
        openingEntered = new CountDownLatch(1);
        openProjects = new org.netbeans.api.project.Project[]{closed.getProject()};
        constructNativeNodes(closed);
        require(openingEntered.await(5, TimeUnit.SECONDS), "Closed-project request did not wait for opening");
        openProjects = new org.netbeans.api.project.Project[0];
        closeProjects();
        closedOpening.complete(openProjects);
        waitPending(closed);
        require(watches().isEmpty(), "Native project closed during opening acquired a watcher");

        ThreadCheckedManager blocked = checkedManager(root.resolve("native-registration-blocked"));
        Registration registration = new Registration(true, false);
        ExternalAssetImport.watchOpenProjectLater(blocked, registration, () -> null, () -> true);
        try {
            require(registration.entered.await(5, TimeUnit.SECONDS), "Async recursive registration did not block");
            constructNativeNodes(blocked);
            require(pendingWatches().size() == 1, "Blocked registration queued duplicate native jobs");
            FutureTask<Void> close = new FutureTask<>(() -> {
                closeProjects();
                return null;
            });
            SwingUtilities.invokeLater(close);
            close.get(2, TimeUnit.SECONDS);
        } finally {
            registration.release.countDown();
        }
        waitPending(blocked);
        require(registration.removed.await(5, TimeUnit.SECONDS) && watches().isEmpty(),
                "Closed async registration retained its listener");
        require(dialogs.get() == 0, "Native node registration prompted conversion");
        checkProjectThread = false;
        openingEntered = null;
        initialOpening = java.util.concurrent.CompletableFuture.completedFuture(openProjects);
        System.out.println("WATCH_NATIVE_NODE_EDT_INITIAL_OPEN_CLOSE_AND_DEDUP_PASS");
    }

    private static FutureTask<Void> async(ThrowingRunnable operation) {
        FutureTask<Void> result = new FutureTask<>(() -> {
            operation.run();
            return null;
        });
        Thread thread = new Thread(result, "External watch lifecycle test");
        thread.setDaemon(true);
        thread.start();
        return result;
    }

    private static void closeProjects() throws Exception {
        Method close = ExternalAssetImport.class.getDeclaredMethod("closeProjectWatches", Set.class);
        close.setAccessible(true);
        close.invoke(null, Set.of());
    }

    private static Map<?, ?> watches() throws Exception {
        return (Map<?, ?>) field(ExternalAssetImport.class, "WATCHES").get(null);
    }

    private static RequestProcessor work() throws Exception {
        return (RequestProcessor) field(ExternalAssetImport.class, "WORK").get(null);
    }

    private static RequestProcessor.Task task(Object watch) throws Exception {
        return (RequestProcessor.Task) field(watch.getClass(), "task").get(watch);
    }

    private static Set<?> pending(Object watch) throws Exception {
        return (Set<?>) field(watch.getClass(), "pending").get(watch);
    }

    private static boolean closed(Object watch) throws Exception {
        return field(watch.getClass(), "closed").getBoolean(watch);
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Registration barrier timed out");
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final class Registration implements ExternalAssetImport.WatchRegistration {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch removed = new CountDownLatch(1);
        final Set<FileChangeListener> listeners = ConcurrentHashMap.newKeySet();
        final AtomicInteger removals = new AtomicInteger();
        final boolean blocked;
        final boolean fail;
        volatile FileChangeListener listener;

        Registration(boolean blocked, boolean fail) {
            this.blocked = blocked;
            this.fail = fail;
        }

        public void add(FileChangeListener listener, java.io.File directory) {
            require(!Thread.holdsLock(ExternalAssetImport.class), "Recursive registration holds the registry lock");
            this.listener = listener;
            entered.countDown();
            if (blocked) {
                await(release);
            }
            listeners.add(listener);
            if (fail) {
                throw new IllegalStateException("Injected partial registration failure");
            }
        }

        public void remove(FileChangeListener listener, java.io.File directory) {
            require(!Thread.holdsLock(ExternalAssetImport.class), "Recursive removal holds the registry lock");
            require(!SwingUtilities.isEventDispatchThread(), "Recursive removal blocks EDT");
            listeners.remove(listener);
            removals.incrementAndGet();
            removed.countDown();
        }
    }
}
