package com.jme3.gde.terraineditor;

import com.jme3.material.Material;

/** Parameter naming shared by legacy TerrainLighting and ordinary PBRTerrain. */
final class TerrainMaterialSupport {
    private TerrainMaterialSupport() {
    }

    static boolean isPbr(Material material) {
        return material.getMaterialDef().getMaterialParam("Roughness_0") != null
                && material.getMaterialDef().getMaterialParam("AlbedoMap_0") != null
                && material.getMaterialDef().getMaterialParam("AlbedoMap_0").getVarType()
                        == com.jme3.shader.VarType.Texture2D;
    }

    static String color(Material material, int layer) {
        if (isPbr(material)) {
            return "AlbedoMap_" + layer;
        }
        return layer == 0 ? "DiffuseMap" : "DiffuseMap_" + layer;
    }

    static String normal(Material material, int layer) {
        return layer == 0 && !isPbr(material) ? "NormalMap" : "NormalMap_" + layer;
    }

    static String scale(Material material, int layer) {
        return (isPbr(material) ? "AlbedoMap_" : "DiffuseMap_") + layer + "_scale";
    }
}
