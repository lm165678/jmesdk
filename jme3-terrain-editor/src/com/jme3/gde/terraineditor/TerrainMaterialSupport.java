package com.jme3.gde.terraineditor;

import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.terrain.TerrainTextureArray;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.Texture2D;
import com.jme3.texture.TextureArray;
import java.util.ArrayList;
import java.util.List;

/** Terrain slot access for legacy, ordinary PBR and array PBR materials. */
final class TerrainMaterialSupport {
    private TerrainMaterialSupport() {
    }

    static boolean isPbr(Material material) {
        return material.getMaterialDef().getMaterialParam("Roughness_0") != null
                && material.getMaterialDef().getMaterialParam("AlbedoMap_0") != null;
    }

    static boolean isAdvanced(Material material) {
        return isPbr(material) && material.getMaterialDef().getMaterialParam("AlbedoMap_0").getVarType()
                == com.jme3.shader.VarType.Int;
    }

    static String packedSurface(int layer) {
        return "MetallicRoughnessMap_" + layer;
    }

    static boolean supportsPackedSurface(Material material) {
        return isPbr(material) && material.getMaterialDef().getMaterialParam(packedSurface(0)) != null;
    }

    static String color(Material material, int layer) {
        return isPbr(material) ? "AlbedoMap_" + layer : layer == 0 ? "DiffuseMap" : "DiffuseMap_" + layer;
    }

    static String normal(Material material, int layer) {
        return layer == 0 && !isPbr(material) ? "NormalMap" : "NormalMap_" + layer;
    }

    static String scale(Material material, int layer) {
        if (Boolean.TRUE.equals(material.getParamValue("TerrainSurfaceFeatures"))
                && Boolean.TRUE.equals(material.getParamValue("TerrainWorldMapping"))) {
            return "WorldTileSize_" + layer;
        }
        return (isPbr(material) ? "AlbedoMap_" : "DiffuseMap_") + layer + "_scale";
    }

    private static String array(String parameter) {
        if (parameter.startsWith("DetailMap_")) {
            return "DetailTextureArray";
        }
        if (parameter.startsWith("HeightMap_")) {
            return "HeightTextureArray";
        }
        if (parameter.startsWith("AlbedoMap_")) {
            return "AlbedoTextureArray";
        }
        return parameter.startsWith("NormalMap_") ? "NormalParallaxTextureArray"
                : "MetallicRoughnessAoEiTextureArray";
    }

    static Texture texture(Material material, String parameter) {
        Object value = material.getParamValue(parameter);
        if (value == null) {
            return null;
        }
        if (value instanceof Texture texture) {
            return texture;
        }
        TextureArray textureArray = (TextureArray) material.getParamValue(array(parameter));
        if (textureArray == null) {
            return null;
        }
        int index = ((Number) value).intValue();
        if (textureArray instanceof TerrainTextureArray terrainArray) {
            List<Texture> layers = terrainArray.getLayers();
            return index >= 0 && index < layers.size() ? layers.get(index) : null;
        }
        Image image = textureArray.getImage();
        if (index < 0 || index >= image.getData().size()) {
            return null;
        }
        Image slice = new Image(image.getFormat(), image.getWidth(), image.getHeight(),
                image.getData(index), image.getColorSpace());
        slice.setMipMapSizes(image.getMipMapSizes());
        Texture result = new Texture2D(slice);
        result.setMinFilter(textureArray.getMinFilter());
        result.setWrap(Texture.WrapMode.Repeat);
        return result;
    }

    /** Replace arrays atomically on the scene thread; leave the old material intact on incompatibility. */
    static void setTexture(Material material, String parameter, Texture replacement) {
        if (!isAdvanced(material)) {
            if (replacement == null) {
                material.clearParam(parameter);
            } else {
                material.setTexture(parameter, replacement);
            }
            return;
        }
        if (replacement != null && !parameter.startsWith("AlbedoMap_")
                && replacement.getImage().getColorSpace() != com.jme3.texture.image.ColorSpace.Linear) {
            replacement = replacement.clone();
            replacement.setImage(replacement.getImage().clone());
            replacement.getImage().setColorSpace(com.jme3.texture.image.ColorSpace.Linear);
        }
        String prefix = parameter.substring(0, parameter.lastIndexOf('_') + 1);
        List<Texture> sources = new ArrayList<>();
        List<String> parameters = new ArrayList<>();
        for (int layer = 0; layer < 12; layer++) {
            String slot = prefix + layer;
            Texture source = slot.equals(parameter) ? replacement : texture(material, slot);
            if (source != null) {
                sources.add(source);
                parameters.add(slot);
            }
        }
        TerrainTextureArray rebuilt;
        try {
            rebuilt = sources.isEmpty() ? null : new TerrainTextureArray(sources);
            if (rebuilt != null) {
                int anisotropy = sources.stream().mapToInt(Texture::getAnisotropicFilter).max().orElse(0);
                rebuilt.setAnisotropicFilter(anisotropy);
                if (parameter.startsWith("DetailMap_")) {
                    rebuilt.setMinFilter(Texture.MinFilter.Trilinear);
                }
            }
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Advanced terrain layers in each texture array must share dimensions, "
                    + "format, color space and mip levels. Use matching DDS settings or ordinary PBRTerrain.", failure);
        }
        if (rebuilt == null) {
            material.clearParam(array(parameter));
        } else {
            material.setTexture(array(parameter), rebuilt);
        }
        material.clearParam(parameter);
        for (int index = 0; index < parameters.size(); index++) {
            material.setInt(parameters.get(index), index);
        }
    }

    /** Convert creation data while preserving terrain weights, surface settings and source DDS keys. */
    static Material advanced(Material original, AssetManager assets) {
        Material result = new Material(assets, "Common/MatDefs/Terrain/AdvancedPBRTerrain.j3md");
        for (var parameter : original.getParams()) {
            var definition = result.getMaterialDef().getMaterialParam(parameter.getName());
            if (definition != null && definition.getVarType() == parameter.getVarType()) {
                result.setParam(parameter.getName(), parameter.getVarType(), parameter.getValue());
            }
        }
        for (int layer = 0; layer < 12; layer++) {
            for (String prefix : new String[]{"AlbedoMap_", "NormalMap_", "MetallicRoughnessMap_", "HeightMap_", "DetailMap_"}) {
                Texture source = texture(original, prefix + layer);
                if (source != null) {
                    setTexture(result, prefix + layer, source);
                }
            }
        }
        return result;
    }
}
