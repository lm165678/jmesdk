package com.jme3.gde.terraineditor;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.plugins.ClasspathLocator;
import com.jme3.environment.sky.SkySettings;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.light.DirectionalLight;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.image.ColorSpace;
import com.jme3.texture.plugins.AWTLoader;
import com.jme3.util.BufferUtils;
import com.jme3.util.SkyFactory;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.openide.filesystems.FileUtil;

/**
 * Isolated OpenGL 4.3 template material/persistence check. Never launches the SDK.
 * Run from SDK root: powershell -File tools/verify-terrain-templates.ps1.
 * Requires an updated engine export containing the PBRTerrain packed-map slots.
 */
public final class AdvancedTerrainSmoke extends SimpleApplication {
    private static Path output;
    private int frame;
    private ProjectAssetManager assets;
    private TerrainQuad terrain;
    private Path project;

    public static void main(String[] args) throws Exception {
        output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output);
        AdvancedTerrainSmoke app = new AdvancedTerrainSmoke();
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        settings.setResolution(800, 480);
        settings.setGammaCorrection(true);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
    }

    @Override
    public void simpleInitApp() {
        getSceneServices().setEnabled(false);
        setDisplayFps(false);
        setDisplayStatView(false);
        try {
            project = Files.createTempDirectory(output, "template-project-");
            org.openide.filesystems.LocalFileSystem filesystem = new org.openide.filesystems.LocalFileSystem();
            filesystem.setRootDirectory(project.toFile());
            assets = new ProjectAssetManager(filesystem.getRoot());
            assets.registerLocator(project.toFile().getCanonicalPath(), com.jme3.gde.core.assets.RootLockingFileLocator.class);
            assets.registerLoader(AWTLoader.class, "png", "jpg");
            Texture defaultSurface = TerrainTemplate.defaultSurface(assets);
            Material initial = new Material(assets, "Common/MatDefs/Terrain/PBRTerrain.j3md");
            initial.setTexture("AlbedoMap_0", defaultSurface);
            initial.setFloat("Roughness_0", 0.85f);
            Material advancedDefault = TerrainMaterialSupport.advanced(initial, assets);
            Texture restoredDefault = TerrainMaterialSupport.texture(advancedDefault, "AlbedoMap_0");
            if (!TerrainMaterialSupport.isAdvanced(advancedDefault)
                    || !restoredDefault.getKey().getName().endsWith(".dds")
                    || restoredDefault.getImage().getMipMapSizes().length != 12) {
                throw new AssertionError("Default terrain must retain its DDS source and mip chain");
            }
            System.out.println("ADVANCED_DEFAULT_DDS_PASS");
            DirectionalLight sun = new DirectionalLight(new Vector3f(-0.5f, -0.75f, -0.3f).normalizeLocal(),
                    new ColorRGBA(1f, 0.94f, 0.85f, 1f).mult(1.6f));
            sun.setCastShadow(false);
            rootNode.addLight(sun);
            SkySettings sky = new SkySettings();
            sky.setMode(SkySettings.Mode.Procedural);
            rootNode.attachChild(SkyFactory.createSky(assetManager, sky, true));
            cam.setFrustumFar(10000f);
        } catch (Exception failure) {
            handleError("Template setup", failure);
        }
    }

    @Override
    public void simpleUpdate(float tpf) {
        if (frame % 8 == 0) {
            try {
                int index = frame / 8;
                TerrainTemplate preset = TerrainTemplate.ALL[index];
                boolean mars = preset.toString().startsWith("Mars");
                int samples = mars ? 1025 : 257;
                float spacing = mars ? 1200f / 1024f : 8f;
                TerrainTemplate.Heightmap height = preset.heightmap(samples, spacing, 1f);
                if (!height.load() || height.getHeightMap().length != samples * samples) {
                    throw new AssertionError("Wrong height sample count");
                }
                if (terrain != null) {
                    terrain.removeFromParent();
                }
                terrain = new TerrainQuad(preset.toString(), 65, samples, height.getHeightMap());
                terrain.setLocalScale(spacing, 1, spacing);
                preset.apply(terrain, assets, 256, 1f);
                terrain.setMaterial(TerrainMaterialSupport.advanced(terrain.getMaterial(), assets));
                Material material = terrain.getMaterial();
                if (!material.getMaterialDef().getAssetName().endsWith("/AdvancedPBRTerrain.j3md")) {
                    throw new AssertionError("Expected ordinary PBR terrain");
                }
                for (int layer = 0; layer < preset.layerCount(); layer++) {
                    for (String slot : new String[]{"AlbedoMap_", "NormalMap_", "MetallicRoughnessMap_", "HeightMap_"}) {
                        Texture texture = TerrainMaterialSupport.texture(material, slot + layer);
                        if (texture == null || !texture.getKey().getName().endsWith(".dds")
                                || texture.getImage().getWidth() != 2048
                                || texture.getImage().getMipMapSizes().length != 12) {
                            throw new AssertionError("Missing DDS/mips: " + slot + layer);
                        }
                        if (!slot.equals("AlbedoMap_") && texture.getImage().getColorSpace() != ColorSpace.Linear) {
                            throw new AssertionError("Nonlinear surface data");
                        }
                    }
                }
                if (preset.toString().startsWith("Mars")) {
                    for (String parameter : new String[]{"TerrainColorMap", "TerrainNormalMap"}) {
                        Texture macro = (Texture) material.getParamValue(parameter);
                        if (macro == null || macro.getImage().getWidth() != 4096
                                || macro.getImage().getMipMapSizes().length != 13) {
                            throw new AssertionError("Missing unique 4K macro map " + parameter);
                        }
                        if (parameter.equals("TerrainNormalMap") && macro.getImage().getColorSpace() != ColorSpace.Linear) {
                            throw new AssertionError("Nonlinear macro normal");
                        }
                    }
                }
                Texture mask = (Texture) material.getParamValue("AlphaMap");
                var data = mask.getImage().getData(0);
                if (data == null) {
                    throw new AssertionError("Missing weight map");
                }
                var raster = com.jme3.texture.image.ImageRaster.create(mask.getImage());
                float[] maxima = new float[3];
                for (int y = 0; y < mask.getImage().getHeight(); y++) {
                    for (int x = 0; x < mask.getImage().getWidth(); x++) {
                        ColorRGBA pixel = raster.getPixel(x, y);
                        maxima[0] = Math.max(maxima[0], pixel.g);
                        maxima[1] = Math.max(maxima[1], pixel.b);
                        maxima[2] = Math.max(maxima[2], pixel.a);
                    }
                }
                for (int overlay = 0; overlay < preset.layerCount() - 1; overlay++) {
                    if (maxima[overlay] <= 0f) {
                        throw new AssertionError("A template overlay layer is never used");
                    }
                }
                rootNode.attachChild(terrain);
                rootNode.updateGeometricState();
                cam.setLocation(mars ? new Vector3f(460, 230, 520) : new Vector3f(1450, 1050, 1450));
                cam.lookAt(new Vector3f(0, mars ? 35 : 100, 0), Vector3f.UNIT_Y);
                Path scene = project.resolve("terrain-" + index + ".j3o");
                BinaryExporter.getInstance().save(terrain, scene.toFile());
                FileUtil.refreshFor(project.toFile());
                assets.clearCache();
                Spatial loaded = assets.loadModel("terrain-" + index + ".j3o");
                if (!(loaded instanceof TerrainQuad restored)
                        || restored.getMaterial().getParamValue("MetallicRoughnessMap_" + (preset.layerCount() - 1)) == null) {
                    throw new AssertionError("Portable DDS material reload failed");
                }
                for (int layer = 0; layer < preset.layerCount(); layer++) {
                    if (TerrainMaterialSupport.texture(restored.getMaterial(), "NormalMap_" + layer)
                            .getImage().getColorSpace() != ColorSpace.Linear) {
                        throw new AssertionError("Array source color space lost on reload");
                    }
                }
                if (Files.size(scene) > (mars ? 20_000_000 : 2_000_000)) {
                    throw new AssertionError("Array pixel data embedded in scene instead of DDS keys");
                }
                Texture existing = TerrainMaterialSupport.texture(material, "NormalMap_0");
                TerrainMaterialSupport.setTexture(material, "NormalMap_1", null);
                if (TerrainMaterialSupport.texture(material, "NormalMap_1") != null) {
                    throw new AssertionError("Array layer removal failed");
                }
                TerrainMaterialSupport.setTexture(material, "NormalMap_1", existing);
                System.out.println("ADVANCED_TEMPLATE_PASS " + preset);
            } catch (Throwable failure) {
                handleError("Template validation", failure);
            }
        }
    }

    @Override
    public void simpleRender(com.jme3.renderer.RenderManager manager) {
        if (frame % 8 == 7) {
            try {
                ByteBuffer pixels = BufferUtils.createByteBuffer(800 * 480 * 4);
                renderer.readFrameBufferWithFormat(viewPort.getOutputFrameBuffer(), pixels, Image.Format.RGBA8);
                BufferedImage image = new BufferedImage(800, 480, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < 480; y++) {
                    for (int x = 0; x < 800; x++) {
                        int i = ((479 - y) * 800 + x) * 4;
                        image.setRGB(x, y, (displayByte(pixels.get(i)) << 16)
                                | (displayByte(pixels.get(i + 1)) << 8) | displayByte(pixels.get(i + 2)));
                    }
                }
                ImageIO.write(image, "png", output.resolve("advanced-terrain-template-" + frame / 8 + ".png").toFile());
            } catch (Exception failure) {
                handleError("Template screenshot", failure);
            }
        }
        if (++frame == TerrainTemplate.ALL.length * 8) {
            System.out.println("TERRAIN_TEMPLATES_PASS");
            stop();
        }
    }

    private int displayByte(byte value) {
        int raw = value & 255;
        if (renderer.isMainFrameBufferSrgb()) {
            return raw;
        }
        // PNG viewers expect sRGB. Offscreen main buffers may contain linear bytes.
        float linear = raw / 255f;
        float encoded = linear <= 0.0031308f ? linear * 12.92f
                : 1.055f * (float) Math.pow(linear, 1f / 2.4f) - 0.055f;
        return Math.round(encoded * 255f);
    }

    @Override
    public void handleError(String message, Throwable failure) {
        System.err.println(message);
        failure.printStackTrace();
        System.exit(1);
    }
}


