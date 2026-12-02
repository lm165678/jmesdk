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
 * Isolated local Poliigon meadow validation; never launches SDK.
 * Uses installed licensed DDS only. Captures overview/near/mid/far, normal influence,
 * POM on/off and world-normal views. Checks BC4 height, anisotropy and J3O reload.
 * 第一步：按 docs/TERRAIN_FOREST_MEADOW.md 安装本机素材包。
 * 第二步：单独运行本诊断并传入输出目录；不运行 SDK 构建。
 * Run from SDK root: powershell -File tools/verify-terrain-templates.ps1.
 * Requires an updated engine export containing the PBRTerrain packed-map slots.
 */
public final class ForestMeadowSmoke extends SimpleApplication {
    private static Path output;
    private int frame;
    private ProjectAssetManager assets;
    private TerrainQuad terrain;
    private Path project;

    public static void main(String[] args) throws Exception {
        output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output);
        ForestMeadowSmoke app = new ForestMeadowSmoke();
        AppSettings settings = new AppSettings(true);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setAudioRenderer(null);
        settings.setResolution(1280, 720);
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
            FileUtil.refreshFor(project.toFile());
            assets = new ProjectAssetManager(FileUtil.toFileObject(project.toFile()));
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
            DirectionalLight sun = new DirectionalLight(new Vector3f(-0.6f, -0.65f, -0.4f).normalizeLocal(),
                    new ColorRGBA(1f, 0.94f, 0.85f, 1f).mult(1.6f));
            sun.setCastShadow(false);
            rootNode.addLight(sun);
            SkySettings sky = new SkySettings();
            sky.setMode(SkySettings.Mode.Procedural);
            rootNode.attachChild(SkyFactory.createSky(assetManager, sky, false));
            com.jme3.light.EnvironmentLight environment = new com.jme3.light.EnvironmentLight();
            Vector3f[] coefficients = new Vector3f[9];
            java.util.Arrays.fill(coefficients, Vector3f.ZERO);
            coefficients[0] = new Vector3f(0.9f, 0.95f, 1f);
            environment.setShCoeffs(coefficients);
            java.util.ArrayList<ByteBuffer> faces = new java.util.ArrayList<>();
            for (int face = 0; face < 6; face++) {
                ByteBuffer pixel = BufferUtils.createByteBuffer(16);
                pixel.putFloat(0.15f).putFloat(0.16f).putFloat(0.18f).putFloat(1f).flip();
                faces.add(pixel);
            }
            environment.setPrefilteredMap(new com.jme3.texture.TextureCubeMap(new Image(Image.Format.RGBA32F,
                    1, 1, 0, faces, ColorSpace.Linear)));
            environment.setNbMipMaps(1);
            environment.setReady(true);
            rootNode.addLight(environment);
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
                System.out.println("DISPLAY_STATE index=" + index + " srgb=" + renderer.isMainFrameBufferSrgb()
                        + " linearTextures=" + renderer.isLinearizeSrgbImages());
                TerrainTemplate preset = java.util.Arrays.stream(TerrainTemplate.ALL)
                        .filter(value -> value.toString().equals("Forest meadow (Poliigon local)"))
                        .findFirst().orElseThrow(() -> new AssertionError("Local meadow pack missing"));
                TerrainTemplate.Heightmap height = preset.heightmap(257, 1f, 1f);
                if (!height.load() || height.getHeightMap().length != 257 * 257) {
                    throw new AssertionError("Wrong height sample count");
                }
                if (terrain != null) {
                    terrain.removeFromParent();
                }
                terrain = new TerrainQuad(preset.toString(), 65, 257, height.getHeightMap());
                terrain.setLocalScale(1, 1, 1);
                preset.apply(terrain, assets, 256, 1f);
                terrain.setMaterial(TerrainMaterialSupport.advanced(terrain.getMaterial(), assets));
                Material material = terrain.getMaterial();
                if (!material.getMaterialDef().getAssetName().endsWith("/AdvancedPBRTerrain.j3md")) {
                    throw new AssertionError("Expected ordinary PBR terrain");
                }
                for (int layer = 0; layer < 4; layer++) {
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
                for (float maximum : maxima) {
                    if (maximum <= 0f) {
                        throw new AssertionError("A template overlay layer is never used");
                    }
                }
                rootNode.attachChild(terrain);
                rootNode.updateGeometricState();
                Vector3f camera = index == 0 ? new Vector3f(165, 90, 165)
                        : index == 4 || index == 8 ? new Vector3f(12, 8, 30)
                        : index == 5 || index == 9 ? new Vector3f(0, 16, 110) : new Vector3f(1, 0, 5);
                if (index != 0) {
                    camera.y += terrain.getHeight(new com.jme3.math.Vector2f(camera.x, camera.z));
                    if (index != 4 && index != 5 && index != 8 && index != 9) {
                        camera.y += 1.65f;
                    }
                }
                cam.setLocation(camera);
                float targetHeight = terrain.getHeight(new com.jme3.math.Vector2f(0, -5));
                cam.lookAt(new Vector3f(0, targetHeight, -5), Vector3f.UNIT_Y);
                if (index == 10) {
                    ByteBuffer gray = BufferUtils.createByteBuffer(16);
                    gray.putFloat(0.5f).putFloat(0.5f).putFloat(0.5f).putFloat(1f).flip();
                    Texture grayTexture = new com.jme3.texture.Texture2D(new Image(Image.Format.RGBA32F,
                            1, 1, gray, ColorSpace.Linear));
                    material.setTexture("AlbedoTextureArray", new com.jme3.terrain.TerrainTextureArray(java.util.List.of(grayTexture)));
                    for (int layer = 0; layer < 4; layer++) {
                        material.setInt("AlbedoMap_" + layer, 0);
                    }
                    material.setBoolean("TerrainMacroVariation", false);
                    material.setInt("DebugValuesMode", 0);
                }
                if (index == 8 || index == 9) {
                    material.setBoolean("TerrainDetile", false);
                }
                if (index == 2 || index == 7) {
                    for (int layer = 0; layer < 4; layer++) {
                        material.setFloat("NormalStrength_" + layer, 0f);
                    }
                }
                if (index == 3) {
                    material.setBoolean("TerrainParallax", false);
                }
                if (index == 6 || index == 7) {
                    material.setInt("DebugValuesMode", 1);
                }
                if (material.getTextureParam("HeightTextureArray").getTextureValue().getImage().getFormat() != Image.Format.RGTC1
                        || (index != 10 && material.getTextureParam("AlbedoTextureArray").getTextureValue().getAnisotropicFilter() != 8)) {
                    throw new AssertionError("Height precision / anisotropy lost");
                }
                Path scene = project.resolve("terrain-" + index + ".j3o");
                BinaryExporter.getInstance().save(terrain, scene.toFile());
                FileUtil.refreshFor(project.toFile());
                assets.clearCache();
                Spatial loaded = assets.loadModel("terrain-" + index + ".j3o");
                if (!(loaded instanceof TerrainQuad restored)
                        || restored.getMaterial().getParamValue("MetallicRoughnessMap_3") == null) {
                    throw new AssertionError("Portable DDS material reload failed");
                }
                for (int layer = 0; layer < 4; layer++) {
                    if (TerrainMaterialSupport.texture(restored.getMaterial(), "NormalMap_" + layer)
                            .getImage().getColorSpace() != ColorSpace.Linear) {
                        throw new AssertionError("Array source color space lost on reload");
                    }
                }
                if (Files.size(scene) > 2_000_000) {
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
                ByteBuffer pixels = BufferUtils.createByteBuffer(1280 * 720 * 4);
                renderer.readFrameBufferWithFormat(viewPort.getOutputFrameBuffer(), pixels, Image.Format.RGBA8);
                BufferedImage image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < 720; y++) {
                    for (int x = 0; x < 1280; x++) {
                        int i = ((719 - y) * 1280 + x) * 4;
                        int red = pixels.get(i) & 255;
                        int green = pixels.get(i + 1) & 255;
                        int blue = pixels.get(i + 2) & 255;
                        if (!renderer.isMainFrameBufferSrgb()) {
                            // Offscreen linear readback needs the sRGB transfer for an ordinary PNG viewer.
                            // This is capture encoding only: no scene exposure or lighting is changed.
                            red = displayByte(red);
                            green = displayByte(green);
                            blue = displayByte(blue);
                        }
                        image.setRGB(x, y, (red << 16) | (green << 8) | blue);
                    }
                }
                ImageIO.write(image, "png", output.resolve("terrain-template-" + frame / 8 + ".png").toFile());
            } catch (Exception failure) {
                handleError("Template screenshot", failure);
            }
        }
        if (++frame == 11 * 8) {
            System.out.println("FOREST_MEADOW_GPU_PASS");
            stop();
        }
    }

    private static int displayByte(int value) {
        double linear = value / 255.0;
        double encoded = linear <= 0.0031308 ? linear * 12.92 : 1.055 * Math.pow(linear, 1.0 / 2.4) - 0.055;
        return (int) Math.round(Math.max(0.0, Math.min(1.0, encoded)) * 255.0);
    }

    @Override
    public void handleError(String message, Throwable failure) {
        System.err.println(message);
        failure.printStackTrace();
        System.exit(1);
    }
}


