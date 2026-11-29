package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.dnd.AssetNameHolder;
import com.jme3.gde.core.dnd.AssetTransferable;
import com.jme3.gde.core.dnd.TextureDataFlavor;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import com.jme3.gde.materials.MaterialProperty;
import com.jme3.gde.materials.multiview.widgets.TexturePanelSquare;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.datatransfer.Transferable;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;

/**
 * Native AWT asset-flavor drag into a texture widget through the shader zoom layer.
 * 第一步：使用 SDK/引擎类路径编译本类及 ShaderGraphZoom/ShaderGraphDropTarget。
 * 第二步：在 Windows 桌面以 java.awt.headless=false 运行本类。
 * The test uses temporary PNGs, no SDK window and no GPU/native DLL loading.
 */
public final class ShaderTextureDropSmoke {
    private static JFrame frame;
    private static DiagramZoomLayer zoom;
    private static TexturePanelSquare target;
    private static JList<String> source;
    private static MaterialProperty property;
    private static int changes;
    private static FileObject asset;
    private static FileObject foreignAsset;
    private static boolean foreign;
    private static boolean wrongFlavor;

    public static final class Services extends org.openide.util.lookup.ProxyLookup {
        public Services() {
            super(org.openide.util.lookup.Lookups.singleton(new org.openide.modules.InstalledFileLocator() {
                @Override
                public java.io.File locate(String relative, String module, boolean localized) {
                    java.io.File file = new java.io.File("../jmesdk/build/cluster", relative);
                    return file.exists() ? file : null;
                }
            }));
        }
    }

    public static void main(String[] args) {
        try {
            run(args.length == 0 ? new double[]{1, 0.5, 1.5, 2, 1} : new double[]{0.5});
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(double[] scales) throws Exception {
        System.setProperty("org.openide.util.Lookup", Services.class.getName());
        java.nio.file.Path scratch = java.nio.file.Files.createTempDirectory("shader-texture-drop-");
        java.nio.file.Files.createDirectories(scratch.resolve("Textures"));
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(8, 8,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                image.setRGB(x, y, 0xffff0000);
            }
        }
        javax.imageio.ImageIO.write(image, "png", scratch.resolve("Textures/drop.png").toFile());
        LocalFileSystem fs = new LocalFileSystem();
        fs.setRootDirectory(scratch.toFile());
        asset = fs.findResource("Textures/drop.png");
        java.nio.file.Path other = java.nio.file.Files.createTempDirectory("shader-other-project-");
        java.nio.file.Files.write(other.resolve("drop.png"), new byte[0]);
        LocalFileSystem foreignFs = new LocalFileSystem();
        foreignFs.setRootDirectory(other.toFile());
        foreignAsset = foreignFs.findResource("drop.png");
        ProjectAssetManager manager = new ProjectAssetManager(fs.getRoot());
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram diagram = new ShaderNodeDiagram();
            diagram.setLayout(null);
            target = new TexturePanelSquare(manager);
            AssetNameHolder check = new AssetNameHolder() {
                public String getAssetName() {
                    return "Textures/drop.png";
                }
                public FileObject getAssetFile() {
                    return asset;
                }
            };
            if (!target.acceptsTexture(check)) {
                throw new AssertionError("Fixture project identity mismatch");
            }
            property = new MaterialProperty("Texture2D", "ColorMap", "");
            target.setProperty(property);
            target.registerChangeListener(value -> changes++);
            target.setBounds(280, 200, 150, 65);
            diagram.add(target);
            zoom = ShaderGraphZoom.create(diagram);
            JScrollPane scroll = new JScrollPane(zoom);
            source = new JList<>(new String[]{"Dropped texture"});
            source.setSelectedIndex(0);
            source.setDragEnabled(true);
            source.setTransferHandler(new TransferHandler() {
                @Override
                public int getSourceActions(JComponent component) {
                    return COPY;
                }

                @Override
                protected Transferable createTransferable(JComponent component) {
                    System.out.println("SOURCE_TRANSFER_CREATED foreign=" + foreign + " wrongFlavor=" + wrongFlavor);
                    if (wrongFlavor) {
                        return new java.awt.datatransfer.StringSelection("Textures/drop.png");
                    }
                    AssetNameHolder holder = new AssetNameHolder() {
                        @Override
                        public String getAssetName() {
                            return "Textures/drop.png";
                        }

                        @Override
                        public FileObject getAssetFile() {
                            return foreign ? foreignAsset : asset;
                        }
                    };
                    return new AssetTransferable<>(holder, TextureDataFlavor.instance);
                }
            });
            frame = new JFrame("Shader texture drop regression");
            frame.add(source, java.awt.BorderLayout.WEST);
            frame.add(scroll);
            frame.setSize(1100, 740);
            frame.setLocation(50, 50);
            frame.setAlwaysOnTop(true);
            frame.setVisible(true);
            frame.toFront();
        });
        Robot robot = new Robot();
        robot.setAutoDelay(20);
        try {
            for (double scale : scales) {
                SwingUtilities.invokeAndWait(() -> {
                    zoom.setZoom(scale, new Point());
                    target.setProperty(new MaterialProperty("Texture2D", "ColorMap", ""));
                    property = target.getProperty();
                    changes = 0;
                });
                robot.waitForIdle();
                Thread.sleep(250);
                Point[] points = new Point[2];
                SwingUtilities.invokeAndWait(() -> {
                    points[0] = source.getLocationOnScreen();
                    points[0].translate(35, 10);
                    points[1] = zoom.getLocationOnScreen();
                    points[1].translate((int) (300 * scale), (int) (225 * scale));
                });
                drag(robot, points);
                SwingUtilities.invokeAndWait(() -> {
                    if (!"\"Textures/drop.png\"".equals(property.getValue()) || changes != 1) {
                        throw new AssertionError("Drop failed at zoom=" + scale
                                + " value=" + property.getValue() + " changes=" + changes);
                    }
                });
                awaitPreview();
                System.out.println("NATIVE_TEXTURE_DROP_PASS zoom=" + scale);
                for (int rejected = 0; rejected < 3; rejected++) {
                    final int mode = rejected;
                    SwingUtilities.invokeAndWait(() -> {
                        foreign = mode == 0;
                        wrongFlavor = mode == 1;
                        changes = 0;
                    });
                    Point original = new Point(points[1]);
                    if (mode == 2) {
                        points[1].translate(0, (int) (120 * scale));
                    }
                    drag(robot, points);
                    points[1] = original;
                    SwingUtilities.invokeAndWait(() -> {
                        if (changes != 0 || !"\"Textures/drop.png\"".equals(property.getValue())) {
                            throw new AssertionError("Rejected drag changed texture: " + mode);
                        }
                        foreign = false;
                        wrongFlavor = false;
                    });
                }
                System.out.println("NATIVE_TEXTURE_DROP_REJECTION_AND_PREVIEW_PASS zoom=" + scale);
            }
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                target.cleanUp();
                frame.dispose();
            });
        }
    }

    private static void drag(Robot robot, Point[] points) throws Exception {
        robot.mouseMove(points[0].x, points[0].y);
        robot.delay(250);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        for (int i = 1; i <= 35; i++) {
            robot.mouseMove(points[0].x + (points[1].x - points[0].x) * i / 35,
                    points[0].y + (points[1].y - points[0].y) * i / 35);
        }
        robot.delay(200);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        robot.waitForIdle();
        Thread.sleep(200);
    }

    private static void awaitPreview() throws Exception {
        java.lang.reflect.Field preview = TexturePanelSquare.class.getDeclaredField("texturePreview");
        preview.setAccessible(true);
        for (int attempt = 0; attempt < 100; attempt++) {
            boolean[] ready = {false};
            SwingUtilities.invokeAndWait(() -> {
                try {
                    var icon = ((javax.swing.JLabel) preview.get(target)).getIcon();
                    if (icon instanceof javax.swing.ImageIcon loaded
                            && loaded.getImage() instanceof java.awt.image.BufferedImage pixels) {
                        ready[0] = (pixels.getRGB(pixels.getWidth() / 2, pixels.getHeight() / 2)
                                & 0xffffff) == 0xff0000;
                    }
                } catch (IllegalAccessException error) {
                    throw new AssertionError(error);
                }
            });
            if (ready[0]) {
                return;
            }
            Thread.sleep(30);
        }
        throw new AssertionError("Dropped texture thumbnail did not show red PNG");
    }
}
