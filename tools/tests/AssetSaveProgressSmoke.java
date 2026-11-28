package com.jme3.gde.core.assets;

import com.jme3.export.JmeExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.scene.Node;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.netbeans.api.progress.ProgressHandle;
import org.netbeans.modules.progress.spi.Controller;
import org.netbeans.modules.progress.spi.InternalHandle;
import org.netbeans.modules.progress.spi.ProgressEnvironment;
import org.netbeans.modules.progress.spi.ProgressEvent;
import org.netbeans.modules.progress.spi.ProgressUIWorker;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import org.openide.loaders.MultiDataObject;
import org.openide.loaders.UniFileLoader;
import org.openide.util.Cancellable;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Isolated native render queue and ordinary SaveCookie progress/lifecycle check.
 * Run with the SDK core/test classpath and a disposable output directory as the
 * sole argument. Requires desktop OpenGL; does not launch the SDK application.
 */
public final class AssetSaveProgressSmoke {
    private static final RecordingEnvironment PROGRESS = new RecordingEnvironment();
    private static RecordingHandle expected;
    private static boolean failSerialization;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(AssetSaveProgressSmoke.class.getClassLoader(), PROGRESS, new Dialogs()),
                    Lookups.metaInfServices(AssetSaveProgressSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            run(Path.of(args[0]).toAbsolutePath());
            System.out.println("ASSET_SAVE_PROGRESS_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(Path scratch) throws Exception {
        Files.createDirectories(scratch);
        LocalFileSystem fs = new LocalFileSystem();
        fs.setRootDirectory(scratch.toFile());
        FileObject file = fs.getRoot().getFileObject("scene.j3o");
        if (file == null) {
            file = fs.getRoot().createData("scene.j3o");
        }
        TestData data = (TestData) new Loader().findDataObject(file, new java.util.HashSet<>());
        data.savable = new CheckingNode();
        SceneApplication app = SceneApplication.getApplication();
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame("Isolated save progress check");
            frame.add(app.getMainPanel(), BorderLayout.CENTER);
            frame.setSize(500, 350);
            frame.setLocation(-10000, -10000);
            frame.setVisible(true);
        });
        app.enqueue(() -> null).get(45, TimeUnit.SECONDS);
        checkQueuedSave(app, data, false);
        require("Queued save fixture".equals(((Node) new BinaryImporter().load(scratch.resolve("scene.j3o").toFile())).getName()),
                "Successful save did not persist the model");
        byte[] saved = Files.readAllBytes(scratch.resolve("scene.j3o"));
        checkQueuedSave(app, data, true);
        require(Arrays.equals(saved, Files.readAllBytes(scratch.resolve("scene.j3o"))),
                "Failed serialization changed the original scene");
        require(data.isModified(), "Failed save lost dirty state");
        int previousCount = PROGRESS.handles.size();
        failSerialization = false;
        app.enqueue(() -> {
            data.saveAsset();
            return null;
        }).get(30, TimeUnit.SECONDS);
        require(PROGRESS.handles.size() == previousCount + 1 && expected.finishes == 1
                && expected.getState() == InternalHandle.STATE_FINISHED && !data.isModified(),
                "Direct save reused the failed queue handle or failed to finish its own handle");
        System.out.println("ASSET_SAVE_PROGRESS_DIRECT_RETRY_PASS");
        app.stop(true);
    }

    private static void checkQueuedSave(SceneApplication app, TestData data, boolean fail) throws Exception {
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var blocker = app.enqueue(() -> {
            blocked.countDown();
            require(release.await(20, TimeUnit.SECONDS), "Render queue release timed out");
            return null;
        });
        require(blocked.await(20, TimeUnit.SECONDS), "Could not block the render queue");
        int previousCount = PROGRESS.handles.size();
        failSerialization = fail;
        data.setModified(true);
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    data.saveCookie.save();
                } catch (IOException failure) {
                    throw new RuntimeException(failure);
                }
            });
            require(PROGRESS.handles.size() == previousCount + 1, "Queued Save created multiple handles");
            expected = PROGRESS.handles.get(previousCount);
            require(expected.getState() == InternalHandle.STATE_RUNNING, "Progress did not start while queued");
            require(expected.messages.contains("Waiting for scene thread"), "Queued waiting stage was not reported");
            require(expected.finishes == 0, "Progress finished before the queued save ran");
        } finally {
            release.countDown();
        }
        blocker.get(20, TimeUnit.SECONDS);
        app.enqueue(() -> null).get(30, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> { });
        require(PROGRESS.handles.size() == previousCount + 1, "Serialization created a second progress handle");
        require(expected.getState() == InternalHandle.STATE_FINISHED && expected.finishes == 1,
                "Queued progress did not finish exactly once");
        require(expected.messages.contains("Writing scene"), "Scene serialization stage was not reported");
        if (!fail) {
            require(expected.messages.contains("Replacing scene file") && !data.isModified(),
                    "Successful save did not finish replacement and clear dirty state");
        }
        System.out.println(fail ? "ASSET_SAVE_PROGRESS_FAILURE_PASS" : "ASSET_SAVE_PROGRESS_QUEUED_SUCCESS_PASS");
    }

    public static final class CheckingNode extends Node {
        public CheckingNode() {
            super("Queued save fixture");
        }
        @Override
        public void write(JmeExporter exporter) throws IOException {
            require(expected != null && expected.getState() == InternalHandle.STATE_RUNNING && expected.finishes == 0,
                    "Progress stopped before serialization completed");
            if (failSerialization) {
                throw new IOException("Injected save serialization failure");
            }
            super.write(exporter);
        }
    }

    private static final class RecordingEnvironment implements ProgressEnvironment {
        final List<RecordingHandle> handles = new ArrayList<>();
        private Controller controller;
        public ProgressHandle createHandle(String name, Cancellable cancel, boolean user) {
            RecordingHandle handle = new RecordingHandle(name, cancel, user, getController());
            if (name.startsWith("Saving ")) {
                handles.add(handle);
                expected = handle;
            }
            return handle.createProgressHandle();
        }
        public synchronized Controller getController() {
            if (controller == null) {
                controller = new Controller(new ProgressUIWorker() {
                    public void processProgressEvent(ProgressEvent event) {
                    }
                    public void processSelectedProgressEvent(ProgressEvent event) {
                    }
                });
            }
            return controller;
        }
    }

    private static final class RecordingHandle extends InternalHandle {
        final List<String> messages = new ArrayList<>();
        int finishes;
        RecordingHandle(String name, Cancellable cancel, boolean user, Controller controller) {
            super(name, cancel, user);
            setController(controller);
        }
        @Override
        public synchronized void progress(String message, int units) {
            messages.add(message);
            super.progress(message, units);
        }
        @Override
        public synchronized void finish() {
            finishes++;
            super.finish();
        }
    }

    private static final class Dialogs extends DialogDisplayer {
        public Object notify(NotifyDescriptor descriptor) {
            return NotifyDescriptor.OK_OPTION;
        }
        public Dialog createDialog(DialogDescriptor descriptor) {
            throw new AssertionError("Unexpected interactive dialog");
        }
    }

    private static final class TestData extends BinaryModelDataObject {
        TestData(FileObject file, UniFileLoader loader) throws IOException {
            super(file, loader);
        }
    }
    private static final class Loader extends UniFileLoader {
        Loader() {
            super(TestData.class.getName());
        }
        protected FileObject findPrimaryFile(FileObject file) {
            return file;
        }
        protected MultiDataObject createMultiObject(FileObject file) throws IOException {
            return new TestData(file, this);
        }
    }
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
