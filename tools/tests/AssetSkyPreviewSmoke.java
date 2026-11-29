package com.jme3.gde.assetbrowser;

import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
import java.awt.BorderLayout;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileUtil;
import org.openide.modules.InstalledFileLocator;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Read-only native Asset Browser sky-scene and ordinary-preview regression.
 * Run with the SDK/engine classpath, assets folder and disposable output folder.
 * This starts an isolated SceneApplication, never the SDK application.
 */
public final class AssetSkyPreviewSmoke {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(AssetSkyPreviewSmoke.class.getClassLoader(), new InstalledFileLocator() {
                public File locate(String path, String module, boolean localized) {
                    File file = new File(System.getProperty("asset.preview.cluster"), path);
                    return file.exists() ? file : null;
                }
            }), Lookups.metaInfServices(AssetSkyPreviewSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        Path assetsPath = Path.of(args[0]);
        Path output = Path.of(args[1]);
        Files.createDirectories(output);
        Path original = assetsPath.resolve("Scenes/TestScene8.j3o");
        byte[] sourceHash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(original));
        System.load(System.getProperty("asset.preview.cluster") + "/native-libs/windows/x86_64/bulletjme-x86_64.dll");
        FileUtil.refreshFor(assetsPath.toFile());
        var manager = new ProjectAssetManager(FileUtil.toFileObject(assetsPath.toFile()));
        SceneApplication app = SceneApplication.getApplication();
        JFrame[] window = {null};
        SwingUtilities.invokeAndWait(() -> {
            window[0] = new JFrame("Isolated Asset Browser preview check");
            window[0].add(app.getMainPanel(), BorderLayout.CENTER);
            window[0].setSize(520, 340);
            window[0].setLocation(-10000, -10000);
            window[0].setVisible(true);
        });
        app.enqueue(() -> null).get(45, TimeUnit.SECONDS);
        try {
            Method generate = AssetThumbnails.class.getDeclaredMethod("generate", ProjectAssetManager.class,
                    org.openide.filesystems.FileObject.class, String.class);
            generate.setAccessible(true);
            try (AssetThumbnails thumbnails = new AssetThumbnails()) {
                for (String asset : new String[]{"Scenes/TestScene8.j3o", "Materials/BaseWhite.j3m", "Textures/Skys/Path.hdr"}) {
                    var file = manager.getAssetFolder().getFileObject(asset);
                    BufferedImage image;
                    if (asset.endsWith("TestScene8.j3o")) {
                        CompletableFuture<AssetThumbnails.Result> result = new CompletableFuture<>();
                        SwingUtilities.invokeAndWait(() -> {
                            var cached = thumbnails.request(manager, file, asset, result::complete);
                            if (cached != null) {
                                result.complete(cached);
                            }
                        });
                        AssetThumbnails.Result ready = result.get(90, TimeUnit.SECONDS);
                        if (!ready.error().isEmpty()) {
                            throw new AssertionError(ready.error());
                        }
                        image = ready.image();
                        if (Boolean.getBoolean("preview.requireFixed") && image.getRGB(128, 128) == 0xff000000) {
                            throw new AssertionError("Scene thumbnail is still black");
                        }
                    } else {
                        image = (BufferedImage) generate.invoke(thumbnails, manager, file, asset);
                    }
                    ImageIO.write(image, "png", output.resolve(file.getName() + "-thumbnail.png").toFile());
                    System.out.println("PREVIEW_THUMB asset=" + asset + " pixels=" + hash(image));
                }
            }
            if (Boolean.getBoolean("preview.requireFixed")) {
                verifyInspectorUi(app, manager, output);
            }
            app.enqueue(() -> {
                try {
                    int beforeViews = app.getRenderManager().getPreViews().size();
                    int beforeSkyViews = skyViews(app);
                    var camera = app.getCamera().clone();
                    var importer = new BinaryImporter();
                    importer.setAssetManager(manager);
                    Spatial model = (Spatial) importer.load(original.toFile());
                    model.updateGeometricState();
                    System.out.println("SCENE8_BOUND=" + model.getWorldBound());
                    BufferedImage sceneImage = capture(app, model);
                    ImageIO.write(sceneImage, "png", output.resolve("scene8-inspector.png").toFile());
                    Node plain = new Node("Ordinary model");
                    Geometry box = new Geometry("Asymmetric marker", new Box(.8f, .35f, .2f));
                    Material material = new Material(manager, "Common/MatDefs/Misc/Unshaded.j3md");
                    material.setColor("Color", ColorRGBA.Orange);
                    box.setMaterial(material);
                    plain.attachChild(box);
                    ImageIO.write(capture(app, plain), "png", output.resolve("plain-inspector.png").toFile());
                    if (app.getRenderManager().getPreViews().size() != beforeViews) {
                        throw new AssertionError("Private preview viewport leaked");
                    }
                    if (skyViews(app) != beforeSkyViews) {
                        throw new AssertionError("Private sky preparation resources leaked");
                    }
                    if (!camera.getLocation().equals(app.getCamera().getLocation())
                            || !camera.getRotation().equals(app.getCamera().getRotation())) {
                        throw new AssertionError("Main camera changed");
                    }
                    System.out.println("PREVIEW_MAIN_CAMERA_AND_VIEW_LIFETIME_PASS");
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
                return null;
            }).get(90, TimeUnit.SECONDS);
            if (!Arrays.equals(sourceHash, MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(original)))) {
                throw new AssertionError("Source scene changed");
            }
            System.out.println("ASSET_SKY_PREVIEW_PASS sourceSha=" + HexFormat.of().formatHex(sourceHash));
        } finally {
            app.stop(true);
            SwingUtilities.invokeAndWait(() -> window[0].dispose());
        }
        System.exit(0);
    }

    private static int skyViews(SceneApplication app) throws Exception {
        int count = 0;
        for (String name : new String[]{"viewportSkies", "environmentWarmups", "skyOutputs"}) {
            var field = app.getRenderManager().getClass().getDeclaredField(name);
            field.setAccessible(true);
            count += ((java.util.Map<?, ?>) field.get(app.getRenderManager())).size();
        }
        return count;
    }

    private static void verifyInspectorUi(SceneApplication app, ProjectAssetManager manager, Path output) throws Exception {
        AtomicReference<AssetInspector> holder = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> holder.set(new AssetInspector(() -> {})));
        Object privateManager = null;
        for (int cycle = 0; cycle < 2; cycle++) {
            int revision = cycle;
            SwingUtilities.invokeAndWait(() -> holder.get().select(manager,
                    manager.getAssetFolder().getFileObject("Scenes/TestScene8.j3o"),
                    "Scenes/TestScene8.j3o", AssetKind.MODEL, revision));
            AtomicReference<BufferedImage> image = new AtomicReference<>();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
            while (image.get() == null && System.nanoTime() < deadline) {
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        var timer = AssetInspector.class.getDeclaredField("animation");
                        var picture = AssetInspector.class.getDeclaredField("picture");
                        var ready = AssetInspector.class.getDeclaredField("modelReady");
                        timer.setAccessible(true);
                        picture.setAccessible(true);
                        ready.setAccessible(true);
                        if (ready.getBoolean(holder.get()) && !((javax.swing.Timer) timer.get(holder.get())).isRunning()) {
                            image.set((BufferedImage) picture.get(holder.get()));
                        }
                    } catch (Exception failure) {
                        throw new RuntimeException(failure);
                    }
                });
                Thread.sleep(25);
            }
            if (image.get() == null) {
                throw new AssertionError("Inspector did not finish sky preparation");
            }
            ImageIO.write(image.get(), "png", output.resolve("inspector-ui-" + cycle + ".png").toFile());
            var managerField = AssetInspector.class.getDeclaredField("modelManager");
            managerField.setAccessible(true);
            Object currentManager = managerField.get(holder.get());
            if (privateManager != null && privateManager != currentManager) {
                throw new AssertionError("A new private sky manager was allocated on reselection");
            }
            privateManager = currentManager;
            SwingUtilities.invokeAndWait(holder.get()::clear);
            app.enqueue(() -> null).get(30, TimeUnit.SECONDS);
        }
        System.out.println("PREVIEW_INSPECTOR_SETTLE_CLEAR_REUSE_PASS cycles=2");
    }

    private static BufferedImage capture(SceneApplication app, Spatial model) throws Exception {
        var preview = new AssetModelPreview(app.getRenderManager(), model);
        try {
            Method warming;
            try {
                warming = AssetModelPreview.class.getDeclaredMethod("isWarmingUp");
            } catch (NoSuchMethodException baseline) {
                warming = null;
            }
            BufferedImage image = null;
            float pitch = .35f;
            try {
                if (Boolean.TRUE.equals(AssetModelPreview.class.getDeclaredMethod("hasSky").invoke(preview))) {
                    pitch = .08f;
                }
            } catch (NoSuchMethodException baseline) {
                // The baseline used the same orbit for scenes and ordinary models.
            }
            for (int frame = 0; frame < 300; frame++) {
                var previousCamera = app.getRenderManager().getCurrentCamera();
                var previousBuffer = app.getRenderer().getCurrentFrameBuffer();
                image = preview.render(.65f, pitch, 4.9f, null, false);
                if (app.getRenderManager().getCurrentCamera() != previousCamera
                        || app.getRenderer().getCurrentFrameBuffer() != previousBuffer) {
                    throw new AssertionError("Preview did not restore the main render target/camera");
                }
                if (warming == null || !Boolean.TRUE.equals(warming.invoke(preview))) {
                    break;
                }
                Thread.sleep(10);
            }
            System.out.println("PREVIEW_INSPECTOR pixels=" + hash(image));
            return image;
        } finally {
            preview.close();
        }
    }

    private static String hash(BufferedImage image) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (int pixel : image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth())) {
            digest.update((byte) (pixel >>> 24));
            digest.update((byte) (pixel >>> 16));
            digest.update((byte) (pixel >>> 8));
            digest.update((byte) pixel);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
