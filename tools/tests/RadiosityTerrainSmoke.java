package com.jme3.gde.core.scene.lightmapper;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.environment.gi.*;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.material.Material;
import com.jme3.math.*;
import com.jme3.renderer.RenderManager;
import com.jme3.scene.*;
import com.jme3.scene.VertexBuffer.Type;
import com.jme3.scene.shape.Quad;
import com.jme3.system.*;
import com.jme3.terrain.geomipmap.LODGeomap;
import com.jme3.terrain.geomipmap.TerrainPatch;
import com.jme3.texture.*;
import com.jme3.texture.image.ColorSpace;
import com.jme3.util.BufferUtils;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Standalone GL fixture. Give the SDK native-bundles/lightmapper directory as the only argument. */
public final class RadiosityTerrainSmoke extends SimpleApplication {
    private static File bundles;
    private Geometry phong;
    private int frame = -1;
    private int dark;
    private final List<Geometry> receivers = new ArrayList<>();

    public static void main(String[] args) {
        bundles = new File(args[0]);
        var app = new RadiosityTerrainSmoke();
        var settings = new AppSettings(true);
        settings.setResolution(128, 128);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        settings.setVSync(false);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
    }

    private static Texture2D solid(int red, int green, int blue) {
        var pixels = BufferUtils.createByteBuffer(4);
        pixels.put((byte) red).put((byte) green).put((byte) blue).put((byte) 255).flip();
        var result = new Texture2D(new Image(Image.Format.RGBA8, 1, 1, pixels, ColorSpace.Linear));
        result.setMinFilter(Texture.MinFilter.BilinearNoMipMaps);
        return result;
    }

    private Material material(String name) {
        var result = new Material(assetManager, "Common/MatDefs/Terrain/" + name + ".j3md");
        var mask = solid(255, 0, 0);
        var color = solid(204, 51, 25);
        var normal = solid(176, 128, 245);
        switch (name) {
            case "Terrain" -> {
                result.setTexture("Alpha", mask);
                for (int i = 1; i <= 3; i++) {
                    result.setTexture("Tex" + i, i == 1 ? color : mask);
                    result.setFloat("Tex" + i + "Scale", 1);
                }
            }
            case "HeightBasedTerrain" -> {
                result.setFloat("terrainSize", 8);
                result.setFloat("slopeTileFactor", 1);
                result.setTexture("slopeColorMap", color);
                for (int i = 1; i <= 4; i++) {
                    result.setVector3("region" + i, new Vector3f(i - 2, i - 1, 1));
                    result.setTexture("region" + i + "ColorMap", color);
                }
            }
            case "TerrainLighting" -> {
                result.setTexture("AlphaMap", mask);
                result.setTexture("DiffuseMap", color);
                result.setFloat("DiffuseMap_0_scale", 1);
                result.setTexture("NormalMap", normal);
            }
            case "PBRTerrain" -> {
                result.setTexture("AlphaMap", mask);
                result.setTexture("AlbedoMap_0", color);
                result.setTexture("NormalMap_0", normal);
                result.setFloat("AlbedoMap_0_scale", 1);
            }
            case "AdvancedPBRTerrain" -> {
                result.setTexture("AlphaMap", mask);
                result.setTexture("AlbedoTextureArray", new TextureArray(List.of(mask.getImage(), color.getImage())));
                result.setInt("AlbedoMap_0", 1);
                result.setTexture("NormalParallaxTextureArray", new TextureArray(List.of(normal.getImage())));
                result.setInt("NormalMap_0", 0);
            }
        }
        return result;
    }

    private static void lod(TerrainPatch patch, int step) {
        var grid = new LODGeomap(patch.getSize(), patch.getHeightMap());
        var indices = grid.writeIndexArrayLodDiff(step, false, false, false, false, patch.getTotalSize());
        patch.getMesh().getBuffer(Type.Index).updateData(indices.getBuffer());
        patch.getMesh().updateCounts();
    }

    @Override
    public void simpleInitApp() {
        try {
            getSceneServices().setEnabled(false);
            setDisplayFps(false);
            setDisplayStatView(false);
            flyCam.setEnabled(false);
        } catch (Throwable error) {
            handleError("init", error);
        }
    }

    private void bake() {
        try {
            var folder = Files.createTempDirectory("radiosity-terrain-");
            System.out.println("Output " + folder);
            assetManager.registerLocator(folder.toString(), FileLocator.class);
            var root = new Node("Terrain test");
            root.setMobility(Mobility.Static);
            for (String name : List.of("Terrain", "HeightBasedTerrain", "TerrainLighting", "PBRTerrain", "AdvancedPBRTerrain")) {
                var patch = new TerrainPatch(name, 9, new Vector3f(1, 1, 1), new float[81], new Vector3f());
                patch.setMaterial(material(name));
                patch.setLocalTranslation(20 + 12 * root.getQuantity(), 0, 0);
                root.attachChild(patch);
                lod(patch, 2);
            }
            phong = new Geometry("Lighting", new Quad(2, 2));
            var lighting = new Material(assetManager, "Common/MatDefs/Light/Lighting.j3md");
            lighting.setBoolean("UseMaterialColors", true);
            lighting.setColor("Diffuse", new ColorRGBA(.8f, .7f, .6f, 1));
            lighting.setTexture("DiffuseMap", solid(204, 51, 25));
            lighting.setTexture("NormalMap", solid(128, 128, 255));
            phong.setMaterial(lighting);
            root.attachChild(phong);
            var options = new BakeSettings(true, false, 64, 16, 2, 1, 8, .01f, .001f, 100,
                    true, true, true, true, true, 1, true, false, true, true, true, true, true, false, true);
            var scene = new BakeScene(root, options);
            if (scene.receivers.size() != 6) {
                throw new AssertionError("Expected 6 receivers, got " + scene.receivers.size());
            }
            for (var receiver : scene.receivers) {
                if (receiver.stamp.target() instanceof TerrainPatch patch) {
                    System.out.println("Capture " + patch.getName());
                    var surface = TerrainSurface.capture(renderManager, receiver, 64);
                    float red = surface.color().getFloat(2080 * 16);
                    float green = surface.color().getFloat(2080 * 16 + 4);
                    System.out.println("Diffuse " + red + " " + green + " normals " + (surface.normal() != null));
                    if (!(red > .05f && Math.abs(red - 4 * green) < .04f)) {
                        throw new AssertionError("Incorrect terrain layer");
                    }
                    scene.addSurface(receiver, surface);
                    lod(patch, 4);
                    if (receiver.mesh.getTriangleCount() != 128 || patch.getMesh().getBuffer(Type.TexCoord2) != null) {
                        throw new AssertionError("LOD0 export mutated the live mesh");
                    }
                }
            }
            var controls = new ArrayList<ProbeLightmapControl>();
            try (var worker = new LightmapperWorker(bundles)) {
                Path raw = worker.run(scene, folder.resolve("cache"), line -> {});
                scene.validate(root);
                try (var in = new BufferedInputStream(Files.newInputStream(raw))) {
                    for (var receiver : scene.receivers) {
                        var maps = BakedMaps.read(in, receiver.mesh, receiver.size, options);
                        float energy = FastMath.convertHalfToFloat(maps.energy().getImage().getData(0).getShort(2080 * 8));
                        System.out.println("Energy " + receiver.stamp.target().getName() + " " + energy);
                        if (!(energy > 2.8f && energy < 3.6f)) {
                            throw new AssertionError("White-sky irradiance");
                        }
                        String name = controls.size() + ".j3o";
                        new BinaryExporter().save(new ProbeLightmapAsset(maps.energy(), false), folder.resolve(name).toFile());
                        controls.add(new ProbeLightmapControl(name, receiver.stamp.transform(), 100, null));
                    }
                }
            }
            RadiosityBake.install(root, scene, List.of(), controls, () -> {}, list -> {});
            new BinaryExporter().save(root, folder.resolve("scene.j3o").toFile());
            Node copy = (Node) assetManager.loadModel("scene.j3o");
            copy.updateGeometricState();
            for (Spatial child : copy.getChildren()) {
                Geometry g = (Geometry) child;
                receivers.add(g);
                if (g instanceof TerrainPatch patch) {
                    terrain.add(patch);
                    if (patch.getMesh().getMode() != Mesh.Mode.TriangleStrip
                            || patch.getMesh().getBuffer(Type.TexCoord2) == null) {
                        throw new AssertionError("Missing terrain strip or baked UV2");
                    }
                } else {
                    phong = g;
                }
            }
            rootNode.attachChild(copy);
            cam.setLocation(new Vector3f(1, 1, 3));
            cam.lookAt(new Vector3f(1, 1, 0), Vector3f.UNIT_Y);
            cam.setFrustumPerspective(48, 1, .1f, 100);
        } catch (Throwable error) {
            handleError("init", error);
        }
    }

    private int step = -1;
    private int coarse;
    private int full;
    private int unlit;
    private Texture2D current;
    private final List<TerrainPatch> terrain = new ArrayList<>();

    @Override
    public void simpleUpdate(float tpf) {
        if (frame < 0) {
            frame = 0;
            return;
        }
        if (frame == 0) {
            bake();
        }
        if (step >= 0 && step < 3 * terrain.size()) {
            TerrainPatch patch = terrain.get(step / 3);
            Vector3f center = patch.getWorldBound().getCenter();
            cam.setLocation(center.add(0, 7, 0));
            cam.lookAt(center, Vector3f.UNIT_Z.negate());
            if (step % 3 == 0) {
                current = patch.getResidentProbeLightmap();
                patch.setResidentProbeLightmap(null);
            } else if (step % 3 == 1) {
                patch.setResidentProbeLightmap(current);
            }
            lod(patch, step % 3 == 2 ? 4 : 1);
        } else if (frame > 0 && step < 0) {
            for (Geometry g : receivers) {
                var binding = g.getControl(ProbeLightmapControl.class);
                binding.updateResidency(assetManager, cam.getLocation(), true, true);
                if (g instanceof TerrainPatch patch) {
                    lod(patch, (frame & 1) == 0 ? 1 : 4);
                }
            }
        }
        frame++;
    }

    private int sample(int channel) {
        var pixels = BufferUtils.createByteBuffer(128 * 128 * 4);
        renderer.readFrameBuffer(viewPort.getOutputFrameBuffer(), pixels);
        return pixels.get(8256 * 4 + channel) & 255;
    }

    @Override
    public void simpleRender(RenderManager manager) {
        if (frame > 500) {
            throw new AssertionError("Timed out waiting for Lightmaps");
        }
        if (step >= 0 && step < 3 * terrain.size()) {
            var patch = terrain.get(step / 3);
            if (step % 3 == 0) {
                unlit = sample(1);
            } else if (step % 3 == 1) {
                full = sample(1);
            } else {
                coarse = sample(1);
                System.out.println(patch.getName() + " center green off=" + unlit + " LOD0=" + full + " LOD2=" + coarse);
                if (full <= unlit + 5 || Math.abs(full - coarse) > 3) {
                    throw new AssertionError("Unexpected terrain Lightmap response on " + patch.getName());
                }
            }
            if (++step == terrain.size() * 3) {
                System.out.println("TERRAIN_LIGHTING_PASS");
                stop();
            }
        } else if (frame == 1) {
            dark = sample(0);
        } else if (step < 0 && frame > 15 && receivers.stream().allMatch(g -> g.getResidentProbeLightmap() != null)) {
            int value = sample(0);
            System.out.println("Lighting center red before=" + dark + " after=" + value);
            if (value <= dark + 10) {
                throw new AssertionError("Lighting failed to use irradiance");
            }
            step = 0;
        }
    }

    @Override
    public void handleError(String message, Throwable error) {
        error.printStackTrace();
        System.exit(1);
    }
}
