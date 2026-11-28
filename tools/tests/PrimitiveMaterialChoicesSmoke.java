package com.jme3.gde.core.sceneexplorer.nodes.actions.impl;

import com.jme3.gde.core.assets.ProjectAssetManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Isolated Swing checks for responsive primitive material discovery and late results. */
public final class PrimitiveMaterialChoicesSmoke {
    private static final String PBR = "Common/MatDefs/Light/PBRLighting.j3md";
    private static final String PHONG = "Common/MatDefs/Light/Lighting.j3md";
    private static final String UNSHADED = "Common/MatDefs/Misc/Unshaded.j3md";

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(PrimitiveMaterialChoicesSmoke.class.getClassLoader()),
                    Lookups.metaInfServices(PrimitiveMaterialChoicesSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            Path scratch = Path.of(args[0]).toAbsolutePath();
            Files.createDirectories(scratch);
            LocalFileSystem filesystem = new LocalFileSystem();
            filesystem.setRootDirectory(scratch.toFile());
            run(filesystem.getRoot());
            System.out.println("PRIMITIVE_MATERIAL_CHOICES_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(FileObject folder) throws Exception {
        AbstractNewGeometryPanel panel = edt(AbstractNewGeometryPanel::new);
        JComboBox<String> combo = combo(panel);
        DelayedAssets delayed = new DelayedAssets(folder, "Materials/Custom.j3md");
        edt(() -> {
            panel.prepareSurfaceMaterials(delayed);
            builtIns(combo);
            return null;
        });
        require(delayed.entered.await(5, TimeUnit.SECONDS), "Discovery did not start");
        edt(() -> {
            require(combo.isEnabled(), "Pending discovery disabled the built-in choices");
            combo.setSelectedItem(PHONG);
            return null;
        });
        delayed.release.countDown();
        waitFor(() -> contains(combo, "Materials/Custom.j3md"), "Custom material was not appended");
        require(edt(() -> PHONG.equals(combo.getSelectedItem())), "Discovery replaced the user's selection");
        System.out.println("PRIMITIVE_MATERIAL_CHOICES_EDT_AND_SELECTION_PASS");

        DelayedAssets oldManager = new DelayedAssets(folder, "Materials/OldProject.j3md");
        DelayedAssets newManager = new DelayedAssets(folder, "Materials/NewProject.j3md");
        edt(() -> {
            panel.prepareSurfaceMaterials(oldManager);
            return null;
        });
        require(oldManager.entered.await(5, TimeUnit.SECONDS), "Old discovery did not start");
        String externalChoice = "Materials/SelectedElsewhere.j3md";
        edt(() -> {
            panel.prepareSurfaceMaterials(newManager);
            ((DefaultComboBoxModel<String>) combo.getModel()).setSelectedItem(externalChoice);
            return null;
        });
        oldManager.release.countDown();
        require(newManager.entered.await(5, TimeUnit.SECONDS), "New discovery did not start");
        edt(() -> {
            require(!contains(combo, "Materials/OldProject.j3md"), "Stale project results were installed");
            require(externalChoice.equals(combo.getSelectedItem()), "Stale results changed an external selection");
            return null;
        });
        newManager.release.countDown();
        waitFor(() -> contains(combo, "Materials/NewProject.j3md"), "Current project results were not installed");
        edt(() -> {
            require(!contains(combo, "Materials/OldProject.j3md"), "Old project definitions leaked into new choices");
            require(externalChoice.equals(combo.getSelectedItem()) && contains(combo, externalChoice),
                    "Current discovery replaced an external selection");
            return null;
        });
        System.out.println("PRIMITIVE_MATERIAL_CHOICES_STALE_PROJECT_PASS");

        FileUtil.createData(folder, "Materials/First.j3md");
        ProjectAssetManager actual = new ProjectAssetManager(folder);
        edt(() -> {
            panel.prepareSurfaceMaterials(actual);
            return null;
        });
        waitFor(() -> contains(combo, "Materials/First.j3md"), "Real project material missing");
        FileUtil.createData(folder, "Materials/AddedLater.j3md");
        edt(() -> {
            panel.prepareSurfaceMaterials(actual);
            return null;
        });
        waitFor(() -> contains(combo, "Materials/AddedLater.j3md"), "A later invocation reused stale discovery");
        require(edt(() -> contains(combo, "Materials/First.j3md") && PBR.equals(combo.getSelectedItem())),
                "Refresh lost an existing definition or the ordinary PBR default");
        System.out.println("PRIMITIVE_MATERIAL_CHOICES_REFRESH_PASS");

        CountDownLatch logged = new CountDownLatch(1);
        RuntimeException failure = new IllegalStateException("Injected material discovery failure");
        Handler handler = new Handler() {
            public void publish(LogRecord record) {
                if (record.getThrown() == failure) {
                    logged.countDown();
                }
            }
            public void flush() {
            }
            public void close() {
            }
        };
        Logger logger = Logger.getLogger(AbstractNewGeometryPanel.class.getName());
        logger.addHandler(handler);
        try {
            ProjectAssetManager failing = new ProjectAssetManager(folder) {
                @Override
                public String[] getMatDefs() {
                    throw failure;
                }
            };
            edt(() -> {
                panel.prepareSurfaceMaterials(failing);
                return null;
            });
            require(logged.await(5, TimeUnit.SECONDS), "Discovery failure was not handled");
            edt(() -> {
                builtIns(combo);
                panel.prepareSurfaceMaterials(null);
                builtIns(combo);
                return null;
            });
        } finally {
            logger.removeHandler(handler);
        }
        System.out.println("PRIMITIVE_MATERIAL_CHOICES_FALLBACK_PASS");
    }

    private static final class DelayedAssets extends ProjectAssetManager {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final String definition;
        DelayedAssets(FileObject folder, String definition) {
            super(folder);
            this.definition = definition;
        }
        @Override
        public String[] getMatDefs() {
            require(!SwingUtilities.isEventDispatchThread(), "Project enumeration ran on the EDT");
            entered.countDown();
            try {
                require(release.await(10, TimeUnit.SECONDS), "Discovery release timed out");
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(failure);
            }
            return new String[]{PBR, definition};
        }
    }

    private static void builtIns(JComboBox<String> combo) {
        require(combo.getItemCount() == 3 && PBR.equals(combo.getItemAt(0))
                && PHONG.equals(combo.getItemAt(1)) && UNSHADED.equals(combo.getItemAt(2))
                && PBR.equals(combo.getSelectedItem()), "Built-in choices/default changed");
    }
    private static boolean contains(JComboBox<String> combo, String definition) {
        for (int i = 0; i < combo.getItemCount(); i++) {
            if (definition.equals(combo.getItemAt(i))) {
                return true;
            }
        }
        return false;
    }
    @SuppressWarnings("unchecked")
    private static JComboBox<String> combo(AbstractNewGeometryPanel panel) throws Exception {
        var field = AbstractNewGeometryPanel.class.getDeclaredField("inMatDef");
        field.setAccessible(true);
        return (JComboBox<String>) field.get(panel);
    }
    private static <T> T edt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }
    private static void waitFor(Callable<Boolean> condition, String message) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            if (edt(condition)) {
                return;
            }
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        throw new AssertionError(message);
    }
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
