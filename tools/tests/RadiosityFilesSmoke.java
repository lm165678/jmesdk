package com.jme3.gde.core.assets;

/** Guards only generated textures. Other J3O and source model files keep their listeners. */
public final class RadiosityFilesSmoke {
    public static void main(String[] args) {
        String key = "GI/Lightmaps/Radiosity/0645cc30-d233-4f2f-806c-6c72ef341c64";
        if (!RadiosityFiles.isGenerated(key)
                || !RadiosityFiles.isGenerated("D:/Project/assets/" + key + "/4-direction.j3o")
                || !RadiosityFiles.isGenerated("GI/Lightmaps/Radiosity/.pending-678/1.j3o")
                || RadiosityFiles.isGenerated("Models/1.j3o")
                || RadiosityFiles.isGenerated(key + "/user.j3o")
                || RadiosityFiles.isGenerated(key + "/2.fbx")
                || RadiosityFiles.isGenerated("custom" + key + "/0.j3o")) {
            throw new AssertionError("Incorrect generated asset scope");
        }
        System.out.println("RADIOSITY_FILES_PASS");
    }
}
