package com.jme3.gde.assetbrowser;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Pure source-card check, including aliases and unchanged non-shader previews. */
public final class ShaderStageBadgeSmoke {
    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of(args[0]));
        String[][] cases = {{"vert", "VS"}, {"frag", "FS"}, {"geo", "GS"}, {"geom", "GS"},
            {"tsctrl", "TCS"}, {"tesc", "TCS"}, {"tseval", "TES"}, {"tese", "TES"}, {"comp", "CS"}};
        for (String[] item : cases) {
            if (!ShaderStageBadge.label(item[0]).equals(item[1])
                    || !ShaderStageBadge.label(item[0].toUpperCase(java.util.Locale.ROOT)).equals(item[1])) {
                throw new AssertionError("Stage label " + item[0]);
            }
            var image = AssetThumbnails.card("Custom." + item[0], "void main() {\n}\n", Color.BLUE);
            ShaderStageBadge.apply(image, item[0]);
            ImageIO.write(image, "png", Path.of(args[0], item[0] + ".png").toFile());
        }
        var original = AssetThumbnails.card("Data.txt", "ordinary text", Color.BLUE);
        int[] before = original.getRGB(0, 0, original.getWidth(), original.getHeight(), null, 0, original.getWidth());
        ShaderStageBadge.apply(original, "txt");
        int[] after = original.getRGB(0, 0, original.getWidth(), original.getHeight(), null, 0, original.getWidth());
        if (!java.util.Arrays.equals(before, after)) {
            throw new AssertionError("Unrelated source card changed");
        }
        System.out.println("SHADER_STAGE_BADGE_PASS cases=9");
    }
}
