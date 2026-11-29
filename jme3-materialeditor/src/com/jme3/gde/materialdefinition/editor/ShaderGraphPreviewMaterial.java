package com.jme3.gde.materialdefinition.editor;

import com.jme3.asset.AssetKey;
import com.jme3.asset.AssetManager;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock;
import com.jme3.material.Material;
import com.jme3.material.MaterialDef;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.util.blockparser.BlockLanguageParser;
import com.jme3.util.blockparser.Statement;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Builds an isolated preview using the same value parser as the game material. */
final class ShaderGraphPreviewMaterial {
    private ShaderGraphPreviewMaterial() {
    }

    static Material create(AssetManager assets, String path, String j3md, Map<String, String> values)
            throws IOException {
        MatDefBlock preview = new MatDefBlock(parse(j3md).get(0));
        for (Map.Entry<String, String> entry : values.entrySet()) {
            // Old graphs may contain repeated declarations of one shared parameter.
            // The runtime keeps the last declaration; apply the preview to all copies.
            for (MatParamBlock parameter : preview.getMatParams()) {
                if (parameter.getName().equals(entry.getKey())) {
                    parameter.setDefaultValue(entry.getValue());
                    if (parameter.getType().startsWith("Texture")) {
                        String name = entry.getValue().trim();
                        if (name.endsWith("\"") || name.endsWith("'")) {
                            int open = name.lastIndexOf(name.charAt(name.length() - 1), name.length() - 2);
                            if (open >= 0) {
                                name = name.substring(open + 1, name.length() - 1);
                            }
                        } else {
                            name = name.replaceFirst("^(?:(?:Flip|Repeat)\\s+)*", "");
                        }
                        try {
                            com.jme3.texture.Texture texture = assets.loadTexture(name);
                            if (texture.getImage().getColorSpace() == com.jme3.texture.image.ColorSpace.Linear) {
                                parameter.setLinear(true);
                            }
                        } catch (RuntimeException ignored) {
                            // The material parser reports invalid authored texture values.
                        }
                    }
                }
            }
        }
        AssetKey<MaterialDef> key = new AssetKey<>(path);
        return new Material(new J3MLoader().loadMaterialDef(parse(preview.toString()), assets, key));
    }

    private static List<Statement> parse(String text) throws IOException {
        return BlockLanguageParser.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }
}
