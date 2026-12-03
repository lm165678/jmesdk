package com.jme3.gde.terraineditor;

import com.jme3.asset.TextureKey;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.terrain.heightmap.AbstractHeightMap;
import com.jme3.texture.Texture;
import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.UUID;
import javax.imageio.ImageIO;

/**
 * Offline multi-layer PBR terrain presets, bundled with this editor module.
 * 第一步：在 Heightmap 选择 Built-in template，选择地形并预览。
 * 第二步：设置高差倍率；尺寸和顶点间距沿用 Terrain Size。
 * 第三步：创建时把模板 DDS 和权重图复制到工程，随后可在 Surface layers 继续绘制。
 * Height samples and textures are immutable module resources. Creation runs on
 * the scene thread. The project owns copied files and saved J3O references.
 */
final class TerrainTemplate {
    static final String ROOT = "/com/jme3/gde/terraineditor/templates/";
    static final TerrainTemplate[] ALL = availableTemplates();

    private static TerrainTemplate[] availableTemplates() {
        java.util.List<TerrainTemplate> templates = new java.util.ArrayList<>(java.util.Arrays.asList(new TerrainTemplate[]{
            new TerrainTemplate("desert", "Desert dunes", new String[]{
                "aerial_sand", "gravelly_sand", "rock_face", "dark_rock_02"}),
            new TerrainTemplate("grand-canyon", "Grand Canyon", new String[]{
                "red_sand", "gravelly_sand", "rock_face", "dark_rock_02"}),
            new TerrainTemplate("st-helens", "Mount St. Helens", new String[]{
                "gravelly_sand", "forest_ground_04", "dark_rock_02", "rock_face"}),
            new TerrainTemplate("yosemite", "Yosemite Valley", new String[]{
                "forest_ground_04", "gravelly_sand", "rocky_terrain_02", "rock_face"}),
            new TerrainTemplate("grassland", "Grassland basin", new String[]{
                "grass_ground", "aerial_grass_rock", "forest_ground_04", "gravelly_sand"})
        }));
        // Licensed material pixels are machine-local and deliberately absent from the public fork.
        boolean localPack = true;
        for (String material : new String[]{"poliigon_grass_4585", "poliigon_forest003_var1", "poliigon_forest003_var2"}) {
            for (String channel : new String[]{"color", "normal", "surface", "height"}) {
                localPack &= TerrainTemplate.class.getResource(ROOT + "local-materials/" + material + "-" + channel + ".dds") != null;
            }
        }
        if (localPack) {
            templates.add(new TerrainTemplate("forest-meadow", "Forest meadow (Poliigon local)", new String[]{
                "poliigon_grass_4585", "poliigon_forest003_var1", "poliigon_forest003_var2", "poliigon_grass_4585"}));
        }
        boolean marsPack = true;
        for (String file : new String[]{"mars.r16", "mars.properties", "mars-preview.png", "mars-weights.png",
            "mars-color-map.dds", "mars-normal-map.dds", "NOTICE.txt"}) {
            marsPack &= TerrainTemplate.class.getResource(ROOT + "local-mars/" + file) != null;
        }
        for (String layer : new String[]{"mars_sand", "mars_cliff", "mars_stone"}) {
            for (String channel : new String[]{"color", "normal", "surface", "height"}) {
                marsPack &= TerrainTemplate.class.getResource(ROOT + "local-mars/" + layer + "-" + channel + ".dds") != null;
            }
        }
        if (marsPack) {
            templates.add(new TerrainTemplate("mars", "Mars environment (local)", new String[]{
                "mars_sand", "mars_cliff", "mars_stone"}));
        }
        return templates.toArray(new TerrainTemplate[0]);
    }

    private final String id;
    private final String label;
    private final String[] layers;
    private final float[] heights;
    private final float reliefRatio;
    private final String description;
    private final BufferedImage initialWeights;

    private TerrainTemplate(String id, String label, String[] layers) {
        this.id = id;
        this.label = label;
        this.layers = layers;
        try {
            Properties metadata = new Properties();
            try (InputStream stream = resource(id + ".properties")) {
                metadata.load(stream);
            }
            reliefRatio = Float.parseFloat(metadata.getProperty("reliefRatio"));
            description = metadata.getProperty("description");
            if (id.equals("mars")) {
                try (InputStream stream = resource("mars-weights.png")) {
                    initialWeights = ImageIO.read(stream);
                    if (initialWeights == null) {
                        throw new IOException("Invalid Mars coverage map");
                    }
                }
            } else {
                initialWeights = null;
            }
            int size = Integer.parseInt(metadata.getProperty("size"));
            heights = new float[Math.multiplyExact(size, size)];
            try (DataInputStream input = new DataInputStream(resource(id + ".r16"))) {
                for (int i = 0; i < heights.length; i++) {
                    heights[i] = input.readUnsignedShort() / 65535f;
                }
                if (input.read() != -1) {
                    throw new IOException("Unexpected height payload " + id);
                }
            }
        } catch (IOException | RuntimeException failure) {
            throw new IllegalStateException("Incomplete terrain template " + id, failure);
        }
    }

    static InputStream resource(String name) throws IOException {
        String resourceName = name.startsWith("materials/poliigon_")
                ? "local-materials/" + name.substring("materials/".length()) : name;
        if (name.startsWith("mars") || name.startsWith("materials/mars_")) {
            resourceName = "local-mars/" + name.substring(name.lastIndexOf('/') + 1);
        }
        InputStream stream = TerrainTemplate.class.getResourceAsStream(ROOT + resourceName);
        if (stream == null) {
            throw new IOException("Missing bundled terrain resource " + name);
        }
        return stream;
    }

    @Override
    public String toString() {
        return label;
    }

    String description() {
        return description + " " + layers.length + " paintable layers; 2K DDS. Size follows Terrain Size; height gain scales relief.";
    }

    int layerCount() {
        return layers.length;
    }

    javax.swing.ImageIcon preview() {
        return new javax.swing.ImageIcon(TerrainTemplate.class.getResource(ROOT
                + (id.equals("mars") ? "local-mars/" : "") + id + "-preview.png"));
    }

    Heightmap heightmap(int size, float spacing, float gain) {
        return new Heightmap(this, size, spacing, gain);
    }

    private float sample(float u, float v) {
        int side = (int) Math.sqrt(heights.length);
        float x = Math.max(0f, Math.min(1f, u)) * (side - 1);
        float y = Math.max(0f, Math.min(1f, v)) * (side - 1);
        int ix = Math.min(side - 2, (int) x);
        int iy = Math.min(side - 2, (int) y);
        float tx = x - ix;
        float ty = y - iy;
        float a = heights[iy * side + ix] * (1f - tx) + heights[iy * side + ix + 1] * tx;
        float b = heights[(iy + 1) * side + ix] * (1f - tx) + heights[(iy + 1) * side + ix + 1] * tx;
        return a * (1f - ty) + b * ty;
    }

    /** Default surfaces are already DDS so the external-image watcher has nothing to convert. */
    static Texture defaultSurface(ProjectAssetManager assets) throws IOException {
        Path root = assetRoot(assets);
        Path target = root.resolve("Textures/TerrainTemplates/v3/gravelly_sand-color.dds");
        Files.createDirectories(target.getParent());
        byte[] bytes;
        try (InputStream stream = resource("materials/gravelly_sand-color.dds")) {
            bytes = stream.readAllBytes();
        }
        if (!Files.exists(target)) {
            Files.write(target, bytes, java.nio.file.StandardOpenOption.CREATE_NEW);
        }
        Texture texture = assets.loadTexture(new TextureKey(root.relativize(target).toString().replace('\\', '/'), false));
        texture.setWrap(Texture.WrapMode.Repeat);
        texture.setMinFilter(Texture.MinFilter.Trilinear);
        return texture;
    }

    private static Path assetRoot(ProjectAssetManager assets) throws IOException {
        // NetBeans FileObject.getPath() can be relative to its filesystem root.
        java.io.File directory = org.openide.filesystems.FileUtil.toFile(assets.getAssetFolder());
        if (directory == null) {
            throw new IOException("Terrain templates require a local project asset folder");
        }
        return directory.toPath().toAbsolutePath().normalize();
    }

    /** Copies project-local DDS, creates editable weight maps, and installs the PBR material. */
    void apply(TerrainQuad terrain, ProjectAssetManager assets, int weightSize, float gain) throws IOException {
        Path assetsRoot = assetRoot(assets);
        boolean forestMeadow = id.equals("forest-meadow");
        boolean mars = id.equals("mars");
        Path library = assetsRoot.resolve(forestMeadow ? "Textures/TerrainTemplates/local-forest-meadow-v1"
                : mars ? "Textures/TerrainTemplates/local-mars-v1" : "Textures/TerrainTemplates/v3");
        Files.createDirectories(library);
        Material material = new Material(assets, "Common/MatDefs/Terrain/PBRTerrain.j3md");
        if (material.getMaterialDef().getMaterialParam("MetallicRoughnessMap_0") == null) {
            throw new IOException("Terrain templates require the updated engine PBRTerrain material");
        }
        if (mars && material.getMaterialDef().getMaterialParam("TerrainColorMap") == null) {
            throw new IOException("Mars template requires the engine terrain macro-map update; refresh the engine export");
        }
        material.setBoolean("EnvironmentLighting", true);
        material.setFloat("NormalType", 1f);
        material.setBoolean("TerrainSurfaceFeatures", true);
        material.setBoolean("TerrainWorldMapping", true);
        material.setInt("TerrainBlendMode", 2);
        material.setBoolean("TerrainMacroVariation", true);
        material.setBoolean("TerrainDualScale", true);
        material.setBoolean("TerrainDetailNormals", true);
        // POM and stochastic tiling remain opt-in because they increase texture reads.
        material.setBoolean("TerrainParallax", false);
        material.setBoolean("TerrainDetile", false);
        material.setBoolean("UseSpecularAA", true);
        if (mars) {
            // Preserve the source's unique large-scale maps alongside the paintable layers.
            // 第一步：先运行 prepare-mars.py；第二步：选择本地模板并设置世界尺寸。
            // 第三步：创建后可绘制三层；宏观贴图沿整块 UV，重建时随地形缩放。
            // This is a PBR approximation, not a port of the original Blinn-Phong shader.
            material.setBoolean("TerrainMacroVariation", false);
            material.setBoolean("TerrainDualScale", false);
            material.setBoolean("TerrainDetailNormals", false);
            material.setInt("TerrainBlendMode", 1);
            for (String channel : new String[]{"color", "normal"}) {
                String file = "mars-" + channel + "-map.dds";
                Path target = library.resolve(file);
                byte[] bytes;
                try (InputStream source = resource(file)) {
                    bytes = source.readAllBytes();
                }
                if (Files.exists(target)) {
                    if (!java.util.Arrays.equals(bytes, Files.readAllBytes(target))) {
                        throw new IOException("Template texture has been modified: " + target);
                    }
                } else {
                    Files.write(target, bytes, java.nio.file.StandardOpenOption.CREATE_NEW);
                }
                Texture texture = assets.loadTexture(new TextureKey(
                        assetsRoot.relativize(target).toString().replace('\\', '/'), false));
                texture.setWrap(Texture.WrapMode.EdgeClamp);
                texture.setMinFilter(Texture.MinFilter.Trilinear);
                texture.setAnisotropicFilter(8);
                material.setTexture(channel.equals("color") ? "TerrainColorMap" : "TerrainNormalMap", texture);
            }
        }
        if (forestMeadow) {
            material.setBoolean("TerrainDetile", true);
            material.setBoolean("TerrainDetileFar", true);
            material.setFloat("TerrainHeightTransition", 0.32f);
            material.setFloat("TerrainMacroStrength", 0.12f);
            material.setColor("TerrainMacroColorA", new ColorRGBA(0.92f, 1f, 0.88f, 1f));
            material.setColor("TerrainMacroColorB", new ColorRGBA(1f, 1f, 0.96f, 1f));
            material.setFloat("TerrainNearDistance", 90f);
            material.setFloat("TerrainFarDistance", 260f);
            material.setFloat("TerrainFarScale", 0.5f);
            material.setFloat("TerrainFarNormalStrength", 0.9f);
            material.setBoolean("TerrainParallax", true);
            material.setInt("TerrainParallaxSteps", 12);
            material.setFloat("TerrainParallaxDistance", 12f);
        }
        float span = (terrain.getTerrainSize() - 1) * terrain.getLocalScale().x;
        Path notice = library.resolve("NOTICE.txt");
        if (!Files.exists(notice)) {
            try (InputStream source = mars ? TerrainTemplate.class.getResourceAsStream(ROOT + "local-mars/NOTICE.txt")
                    : resource(forestMeadow ? "forest-meadow-NOTICE.txt" : "NOTICE.txt")) {
                Files.copy(source, notice);
            }
        }
        String[] channels = {"color", "normal", "surface", "height"};
        for (int layer = 0; layer < layers.length; layer++) {
            for (int channel = 0; channel < channels.length; channel++) {
                String file = layers[layer] + "-" + channels[channel] + ".dds";
                Path target = library.resolve(file);
                byte[] bytes;
                try (InputStream source = resource("materials/" + file)) {
                    bytes = source.readAllBytes();
                }
                if (Files.exists(target)) {
                    if (!java.util.Arrays.equals(bytes, Files.readAllBytes(target))) {
                        throw new IOException("Template texture has been modified: " + target);
                    }
                } else {
                    Files.write(target, bytes, java.nio.file.StandardOpenOption.CREATE_NEW);
                }
                String key = assetsRoot.relativize(target).toString().replace('\\', '/');
                Texture texture = assets.loadTexture(new TextureKey(key, false));
                texture.setWrap(Texture.WrapMode.Repeat);
                texture.setMinFilter(Texture.MinFilter.Trilinear);
                if (forestMeadow || mars) {
                    texture.setAnisotropicFilter(8);
                }
                String parameter = channel == 0 ? "AlbedoMap_" : channel == 1 ? "NormalMap_" : channel == 2 ? "MetallicRoughnessMap_" : "HeightMap_";
                material.setTexture(parameter + layer, texture);
            }
            // Triplanar coordinates are world-space; keep grain readable at all terrain sizes.
            material.setFloat("AlbedoMap_" + layer + "_scale", (layer >= 2 ? 90f : 160f) / span);
            material.setFloat("WorldTileSize_" + layer, layers[layer].equals("aerial_grass_rock") ? 15f : 4f);
            material.setFloat("DetailNormalStrength_" + layer, 0.12f);
            if (mars) {
                material.setFloat("WorldTileSize_" + layer, layer == 1 ? 10f : 20f);
                material.setFloat("DetailNormalStrength_" + layer, 0f);
            }
            if (forestMeadow) {
                material.setFloat("WorldTileSize_" + layer, layer == 0 ? 3f : layer == 3 ? 1.6f : 3.5f);
                material.setFloat("NormalStrength_" + layer, layer == 0 || layer == 3 ? 1.15f : 1f);
                material.setFloat("DetailNormalStrength_" + layer, 0f);
                material.setFloat("AoStrength_" + layer, 0.7f);
                material.setFloat("ParallaxDepth_" + layer, layer == 0 || layer == 3 ? 0.025f : 0.045f);
            }
            material.setBoolean("UseTriPlanarMapping_" + layer, true);
            material.setFloat("Roughness_" + layer, 1f);
            material.setFloat("Metallic_" + layer, 0f);
            material.setColor("EmissiveColor_" + layer, ColorRGBA.Black);
        }
        Path weights = assetsRoot.resolve("Textures/terrain-alpha");
        Files.createDirectories(weights);
        String stem = "template-" + id + "-" + UUID.randomUUID();
        for (int map = 0; map < 3; map++) {
            BufferedImage pixels = new BufferedImage(weightSize, weightSize, BufferedImage.TYPE_INT_ARGB);
            if (map == 0) {
                for (int y = 0; y < weightSize; y++) {
                    for (int x = 0; x < weightSize; x++) {
                        pixels.setRGB(x, y, weight(x / (float) (weightSize - 1),
                                1f - y / (float) (weightSize - 1), gain));
                    }
                }
            }
            Path target = weights.resolve(stem + "-" + map + ".png");
            if (!ImageIO.write(pixels, "png", target.toFile())) {
                throw new IOException("PNG writer unavailable");
            }
            Texture texture = assets.loadTexture(new TextureKey(
                    assetsRoot.relativize(target).toString().replace('\\', '/'), false));
            material.setTexture(map == 0 ? "AlphaMap" : "AlphaMap_" + map, texture);
        }
        terrain.setUserData("jme.sdk.terrainTemplate", id);
        terrain.setMaterial(material);
    }

    private int weight(float u, float v, float gain) {
        if (initialWeights != null) {
            int x = Math.round(u * (initialWeights.getWidth() - 1));
            int y = Math.round((1f - v) * (initialWeights.getHeight() - 1));
            return initialWeights.getRGB(x, y);
        }
        float step = 1f / ((int) Math.sqrt(heights.length) - 1);
        float dx = (sample(u + step, v) - sample(u - step, v)) / (2f * step) * reliefRatio * gain;
        float dz = (sample(u, v + step) - sample(u, v - step)) / (2f * step) * reliefRatio * gain;
        float slope = (float) Math.sqrt(dx * dx + dz * dz);
        float height = sample(u, v);
        float noise = (float) (Math.sin(u * 47f + Math.sin(v * 21f))
                * Math.sin(v * 39f + u * 17f) * 0.5 + 0.5);
        float gravel = smooth(0.03f, 0.23f, slope) * (0.35f + noise * 0.6f);
        float rock = smooth(0.22f, 0.8f, slope);
        float accent = rock * smooth(0.45f, 0.85f, height + (noise - 0.5f) * 0.22f) * 0.65f;
        if (id.equals("desert")) {
            rock *= smooth(0.12f, 0.45f, height) * 0.75f;
            accent *= 0.35f;
        }
        if (id.equals("grassland")) {
            gravel = smooth(0.015f, 0.09f, slope) * 0.65f;
            rock = smooth(0.3f, 0.8f, noise) * (0.15f + 0.35f * height);
            accent = smooth(0.68f, 0.95f, 1f - noise) * 0.25f;
        }
        if (id.equals("forest-meadow")) {
            // Broad continuous patches and shallow drainage, not stripes or a hard circular clearing.
            float broad = (float) (0.5 + 0.5 * Math.sin(u * 11f + Math.sin(v * 7f))
                    * Math.cos(v * 9f - u * 3f));
            gravel = smooth(0.32f, 0.88f, broad) * 0.8f;
            rock = smooth(0.04f, 0.18f, slope) * 0.45f + smooth(0.74f, 0.96f, broad) * 0.18f;
            accent = smooth(0.25f, 0.85f, 1f - broad) * 0.18f;
        }
        // Convert the ordered overlays to normalized coverage before height blending.
        float base = (1f - gravel) * (1f - rock) * (1f - accent);
        float second = gravel * (1f - rock) * (1f - accent);
        float third = rock * (1f - accent);
        return (Math.round(accent * 255f) << 24) | (Math.round(base * 255f) << 16)
                | (Math.round(second * 255f) << 8) | Math.round(third * 255f);
    }

    private static float smooth(float lo, float hi, float value) {
        float t = Math.max(0f, Math.min(1f, (value - lo) / (hi - lo)));
        return t * t * (3f - 2f * t);
    }

    static final class Heightmap extends AbstractHeightMap {
        private final TerrainTemplate template;
        private final int samples;
        private final float spacing;
        private final float gain;

        private Heightmap(TerrainTemplate template, int samples, float spacing, float gain) {
            this.template = template;
            this.samples = samples;
            this.spacing = spacing;
            this.gain = gain;
        }

        TerrainTemplate template() {
            return template;
        }

        float gain() {
            return gain;
        }

        @Override
        public boolean load() {
            size = samples;
            heightData = new float[samples * samples];
            float relief = (samples - 1) * spacing * template.reliefRatio * gain;
            for (int y = 0; y < samples; y++) {
                for (int x = 0; x < samples; x++) {
                    heightData[y * samples + x] = template.sample(
                            x / (float) (samples - 1), y / (float) (samples - 1)) * relief;
                }
            }
            return true;
        }
    }
}

