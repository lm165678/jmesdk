import com.jme3.app.SimpleApplication;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.gde.core.scene.processors.PreviewDebugProcessor;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.system.*;
import java.nio.file.*;
import java.util.concurrent.*;
/**
 * Native offscreen regression for TestScene8 plus a character collision marker.
 * Pass a diagnostic output directory as the first argument. The source scene
 * is read-only. Patched Minie and PreviewDebugProcessor must lead the classpath.
 */
public class CollisionViewSmoke extends SimpleApplication {
    static Path output;
    static final CompletableFuture<Void> finished = new CompletableFuture<>();
    Spatial scene;
    PreviewDebugProcessor preview;
    byte[] reference;
    int frame;
    int cycle;
    public static void main(String[] args) throws Exception {
        output = Path.of(args[0]).toAbsolutePath();
        var app = new CollisionViewSmoke();
        var settings = new AppSettings(true);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setResolution(640, 400);
        settings.setSamples(0);
        settings.setAudioRenderer(null);
        settings.setGammaCorrection(false);
        settings.setShaderSrgbOutput(false);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.setPauseOnLostFocus(false);
        try {
            app.start(JmeContext.Type.OffscreenSurface);
            finished.get(90, TimeUnit.SECONDS);
        } finally {
            app.stop(true);
        }
    }
    @Override public void handleError(String message, Throwable error) {
        finished.completeExceptionally(error);
        stop();
    }
    @Override public void simpleInitApp() {
        com.jme3.system.NativeLibraryLoader.loadNativeLibrary("bulletjme", true);
        getSceneServices().setEnabled(false);
        setDisplayStatView(false);
        setDisplayFps(false);
        flyCam.setEnabled(false);
        assetManager.registerLocator("E:/MyWorks/JmonkeyProjects/TestGame/assets", FileLocator.class);
        assetManager.registerLocator(output.toString(), FileLocator.class);
        scene = assetManager.loadModel("Scenes/TestScene8.j3o");
        if (scene.getControl(com.jme3.bullet.control.CharacterControl.class) == null && cycle == 0) {
            var marker = new Node("Character test");
            var character = new com.jme3.bullet.control.CharacterControl(
                    new com.jme3.bullet.collision.shapes.CapsuleCollisionShape(.25f, .5f), .05f);
            marker.addControl(character);
            marker.setLocalTranslation(2, 1, 0);
            character.setPhysicsLocation(new Vector3f(2, 1, 0));
            ((Node) scene).attachChild(marker);
        }
        rootNode.attachChild(scene);
        rootNode.updateGeometricState();
        cam.setLocation(new Vector3f(7, 6, 9));
        cam.lookAt(new Vector3f(0, 1, 0), Vector3f.UNIT_Y);
        install();
        viewPort.addProcessor(new com.jme3.post.SceneProcessor() {
            public void initialize(com.jme3.renderer.RenderManager manager, com.jme3.renderer.ViewPort view) { }
            public boolean isInitialized() { return true; }
            public void reshape(com.jme3.renderer.ViewPort view, int w, int h) { }
            public void preFrame(float tpf) { }
            public void postQueue(com.jme3.renderer.queue.RenderQueue queue) { }
            public void cleanup() { }
            public void setProfiler(com.jme3.profile.AppProfiler profiler) { }
            @Override public void postFrame(com.jme3.texture.FrameBuffer buffer) {
                capture(buffer);
            }
        });
    }
    void install() {
        scene.depthFirstTraversal(spatial -> {
            if (spatial.getName().equals("Plane")) {
                var body = spatial.getControl(RigidBodyControl.class);
                if (body.boundingBox(null).getCenter().distance(spatial.getWorldBound().getCenter()) > 1e-4f) {
                    throw new AssertionError("Floor collision displaced from mesh");
                }
            }
        });
        preview = new PreviewDebugProcessor(assetManager, (Node) scene, System.out::println);
        preview.setMode(PreviewDebugProcessor.Mode.Collision);
        viewPort.addProcessor(preview);
    }
    void capture(com.jme3.texture.FrameBuffer buffer) {
        if (finished.isDone() || ++frame < 5) {
            return;
        }
        try {
            var bytes = com.jme3.util.BufferUtils.createByteBuffer(640 * 400 * 4);
            renderer.readFrameBuffer(buffer, bytes);
            byte[] pixels = new byte[bytes.capacity()];
            bytes.clear();
            bytes.get(pixels);
            int green = 0;
            for (int i = 0; i < pixels.length; i += 4) {
                if ((pixels[i + 1] & 255) > 100 && (pixels[i] & 255) < 60) {
                    green++;
                }
            }
            if (green < 100) {
                throw new AssertionError("Missing collision lines " + green);
            }
            var image = new java.awt.image.BufferedImage(640, 400,
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 400; y++) {
                for (int x = 0; x < 640; x++) {
                    int index = (y * 640 + x) * 4;
                    int color = ((pixels[index] & 255) << 16)
                            | ((pixels[index + 1] & 255) << 8) | (pixels[index + 2] & 255);
                    image.setRGB(x, 399 - y, color);
                }
            }
            javax.imageio.ImageIO.write(image, "png", output.resolve("collision-" + cycle + ".png").toFile());
            if (reference == null) {
                reference = pixels;
            } else if (!java.util.Arrays.equals(reference, pixels)) {
                throw new AssertionError("Collision pixels changed at cycle " + cycle);
            }
            System.out.println("COLLISION_FRAME cycle=" + cycle + " green=" + green);
            if (cycle++ == 4) {
                System.out.println("SCENE8_COLLISION_GPU_PASS");
                finished.complete(null);
                return;
            }
            enqueue(() -> {
                viewPort.removeProcessor(preview);
                scene.removeFromParent();
                String key = "round-" + cycle + ".j3o";
                new BinaryExporter().save(scene, output.resolve(key).toFile());
                scene = assetManager.loadModel(key);
                rootNode.attachChild(scene);
                rootNode.updateGeometricState();
                install();
                frame = 0;
                return null;
            });
        } catch (Throwable error) {
            finished.completeExceptionally(error);
        }
    }
}
