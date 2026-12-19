package com.jme3.gde.core.assets;

import com.jme3.texture.plugins.DDSLoader;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/** Standalone import-worker check using the matching engine DDS reader. */
public final class NormalVarianceSmoke {
    public static void main(String[] args) throws Exception {
        Path file = Files.createTempFile("normal-variance", ".dds");
        try {
            BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
            for (int mode = 0; mode < 4; mode++) {
                for (int y = 0; y < 8; y++) {
                    for (int x = 0; x < 8; x++) {
                        int pixel = mode == 0 ? 0xff8080ff : (x % 2 == 0 ? 0xff1980cc : 0xffe680cc);
                        image.setRGB(x, y, mode == 2 ? pixel & 0x7fffffff : pixel);
                    }
                }
                if (mode == 0 && !ExternalAssetImport.looksNormal(Path.of("texture.png"), image)) {
                    throw new AssertionError("Flat normal detection");
                }
                PortableModelDds.write(image, file, 4, mode != 3);
                try (var stream = Files.newInputStream(file)) {
                    var loaded = new DDSLoader().load(stream);
                    if (loaded.hasNormalVariance() != (mode < 2)) {
                        throw new AssertionError("DDS marker " + mode);
                    }
                    // All texels in the last BC3 block have the same length.
                    int expected = switch (mode) {
                        case 1 -> 153;
                        case 2 -> 127;
                        default -> 255;
                    };
                    int end = loaded.getData(0).limit() - 16;
                    var block = loaded.getData(0);
                    int a = block.get(end) & 255;
                    int b = block.get(end + 1) & 255;
                    int index = block.get(end + 2) & 7;
                    int alpha = switch (index) {
                        case 0 -> a;
                        case 1 -> b;
                        default -> a > b ? ((8 - index) * a + (index - 1) * b) / 7
                                : index >= 6 ? (index - 6) * 255
                                : ((6 - index) * a + (index - 1) * b) / 5;
                    };
                    if (Math.abs(alpha - expected) > 3) {
                        throw new AssertionError("Mean length " + mode + " = " + alpha);
                    }
                }
            }
            // Odd dimensions cross the parallel reduction threshold and include partial BC3 blocks.
            BufferedImage large = new BufferedImage(515, 513, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < large.getHeight(); y++) {
                for (int x = 0; x < large.getWidth(); x++) {
                    large.setRGB(x, y, x % 2 == 0 ? 0xff1980cc : 0xffe680cc);
                }
            }
            PortableModelDds.writeNormal(large, file, 10);
            try (var stream = Files.newInputStream(file)) {
                var loaded = new DDSLoader().load(stream);
                var data = loaded.getData(0);
                if (!loaded.hasNormalVariance() || loaded.getMipMapSizes().length != 10
                        || loaded.getWidth() != 515 || loaded.getHeight() != 513
                        || data.limit() != java.util.Arrays.stream(loaded.getMipMapSizes()).sum()) {
                    throw new AssertionError("Invalid non-power-of-two mip chain");
                }
            }
            System.out.println("NORMAL_VARIANCE_PASS");
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
