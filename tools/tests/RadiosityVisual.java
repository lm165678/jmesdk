package com.jme3.gde.core.scene.lightmapper;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.environment.gi.*;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.light.DirectionalLight;
import com.jme3.math.*;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.queue.RenderQueue.ShadowMode;
import com.jme3.scene.*;
import com.jme3.system.*;
import com.jme3.texture.Texture2D;
import com.jme3.util.BufferUtils;
import java.awt.image.BufferedImage;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/**
 * Matched standalone GL playback. Arguments: the folder printed by RadiositySmoke,
 * a fresh output folder and true/false to enable saved controls. No SDK bootstrap.
 */
public final class RadiosityVisual extends SimpleApplication {
    private static final int N = 512;
    private static final int WARM = 1000;
    private static final int SAMPLES = 500;
    private static String[] args;
    private Geometry target;
    private ProbeLightmapControl control;
    private Path out;
    private int frames;
    private int wait;
    private int phase;
    private long start;
    private long previous;
    private final long[] times = new long[SAMPLES];
    private final DirectionalLight sun = new DirectionalLight(new Vector3f(.3f,-.4f,-1).normalizeLocal());

    public static void main(String[] arguments) {
        args = arguments;
        var app = new RadiosityVisual();
        var settings = new AppSettings(true);
        settings.setResolution(N, N);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        settings.setVSync(false);
        settings.setFrameRate(-1);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
    }

    @Override
    public void simpleInitApp() {
        try {
            getSceneServices().setEnabled(false);
            setDisplayFps(false);
            setDisplayStatView(false);
            flyCam.setEnabled(false);
            out = Files.createDirectories(Path.of(args[1]));
            assetManager.registerLocator(args[0], FileLocator.class);
            target = (Geometry) assetManager.loadModel("receiver.j3o");
            control = target.getControl(ProbeLightmapControl.class);
            if (!Boolean.parseBoolean(args[2])) {
                target.removeControl(control);
                control = null;
            }
            var m = target.getMaterial();
            m.setColor("BaseColor", new ColorRGBA(.62f,.31f,.09f,1));
            m.setFloat("Roughness", .76f);
            rootNode.attachChild(target);
            rootNode.setMobility(Mobility.Static);
            target.setShadowMode(ShadowMode.CastAndReceive);
            sun.setCastShadow(true);
            sun.setColor(new ColorRGBA(.45f,.45f,.45f,1));
            rootNode.addLight(sun);
            cam.setLocation(new Vector3f(1,1,3));
            cam.lookAt(new Vector3f(1,1,0), Vector3f.UNIT_Y);
            cam.setFrustumPerspective(48, 1, .1f, 50);
            rootNode.updateGeometricState();
            System.out.println("ENGINE " + Mesh.class.getProtectionDomain().getCodeSource().getLocation());
            System.out.println("SHADER " + getClass().getResource("/Common/MatDefs/Light/PBRLighting.frag"));
            System.out.println("BINDING " + (control != null));
            if (control != null) {
                var shadow = BakedDirectionalShadow.capture(renderManager, rootNode, sun, 128);
                Texture2D band = ProbeLightmapBaker.bakeDirect(renderManager, assetManager, target, shadow, 64, 64, 0, 3);
                var lightmap = ProbeLightmapAsset.fromSaved(com.jme3.export.binary.BinaryImporter.getInstance().load(Path.of(args[0], "1.j3o").toFile()));
                var withDirect = ProbeLightmapAsset.withDirect(lightmap.getTexture(), false, List.of(band), List.of(shadow));
                new BinaryExporter().save(withDirect, out.resolve("direct.j3o").toFile());
                if (withDirect.getDirectTexture() == null) {
                    throw new AssertionError("Missing direct data");
                }
                System.out.println("DIRECT_PASS");
            }
            sun.setCastShadow(false);
        } catch (Throwable ex) {
            handleError("initialization", ex);
        }
    }

    @Override
    public void simpleUpdate(float tpf) {
        if (control != null) {
            control.updateResidency(assetManager, cam.getLocation(), true, true);
            control.updateDirectionalResidency(assetManager, true);
            if (target.getResidentDirectionalLightmap() == null) {
                if (++wait > 10000) {
                    throw new AssertionError("Lightmap failed to stream");
                }
                return;
            }
        }
        frames++;
        float theta = (frames - WARM) * .01f;
        cam.setLocation(new Vector3f(phase == 1 ? 1 + .3f * FastMath.sin(theta) : 1, 1, 3));
        cam.lookAt(new Vector3f(1,1,0), Vector3f.UNIT_Y);
        sun.setDirection(new Vector3f(phase == 2 ? .6f * FastMath.sin(theta) : .3f, -.4f, -1).normalizeLocal());
    }

    @Override
    public void simpleRender(RenderManager manager) {
        try {
            if (frames == WARM) {
                start = previous = System.nanoTime();
            }
            if (frames > WARM && frames <= WARM + SAMPLES) {
                long now = System.nanoTime();
                times[frames - WARM - 1] = now - previous;
                previous = now;
            }
            if (frames == WARM + SAMPLES) {
                List<String> ns = new ArrayList<>();
                for (long duration : times) {
                    ns.add(Long.toString(duration));
                }
                Files.write(out.resolve("phase" + phase + ".ns"), ns);
                System.out.println("FPS " + phase + " " + SAMPLES * 1e9 / (previous - start));
            }
            if (frames > WARM + SAMPLES) {
                ByteBuffer buf = BufferUtils.createByteBuffer(N*N*4);
                renderer.readFrameBuffer(null, buf);
                BufferedImage image = new BufferedImage(N,N,BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < N; y++) {
                    for (int x = 0; x < N; x++) {
                        int k = (y*N+x)*4;
                        image.setRGB(x, N-1-y, (buf.get(k)&255)<<16 | (buf.get(k+1)&255)<<8 | (buf.get(k+2)&255));
                    }
                }
                ImageIO.write(image, "png", out.resolve(phase + "-" + frames + ".png").toFile());
                if (frames == WARM + SAMPLES + 3) {
                    frames = 0;
                    if (++phase == 3) {
                        System.out.println("VISUAL_PASS");
                        stop();
                    }
                }
            }
        } catch (Throwable ex) {
            handleError("render", ex);
        }
    }

    @Override
    public void handleError(String message, Throwable error) {
        error.printStackTrace();
        System.exit(1);
    }
}
