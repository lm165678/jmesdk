package com.jme3.gde.materialdefinition.utils;

/** Isolated optional-module catalog check; does not initialize or launch the SDK. */
public final class FoliageNodeCatalogSmoke {
    public static void main(String[] args) {
        long count = BuiltinShaderNodeAssets.additionalDefinitions().stream()
                .filter(path -> path.startsWith("Common/MatDefs/ShaderNodes/Foliage/"))
                .count();
        int expected = Boolean.parseBoolean(args[0]) ? 6 : 0;
        if (count != expected) {
            throw new AssertionError("Expected " + expected + " foliage nodes, got " + count);
        }
        System.out.println("FOLIAGE_NODE_CATALOG_PASS " + count);
    }
}
