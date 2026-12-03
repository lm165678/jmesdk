package com.jme3.gde.terraineditor;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;

/**
 * Periodic procedural material detail, generated on a worker, never on EDT.
 * Height is a synthetic authoring approximation, not reconstructed scan geometry.
 * 第一步：选择图层和 Soil/Gravel/Rock/Sand，指定世界尺寸与高度幅度。
 * 第二步：generate 生成同源的法线、粗糙度及 16 位高度，不读取或覆盖原贴图。
 * 第三步：save 发布到独立目录；RGB 法线 + A 粗糙度变化供 DetailMap_N 使用。
 * 第四步：高度图可独立导入 POM；不会自动修改地形网格、碰撞或原高度图。
 */
final class TerrainMicroDetailGenerator {
    enum Profile { SOIL, GRAVEL, ROCK, SAND }

    record Options(Profile profile, int resolution, long seed, float tileMetres,
                   float grainMetres, float amplitudeMetres, float roughness, boolean openGlNormal) {
        Options {
            if (profile == null || resolution < 128 || resolution > 2048 || Integer.bitCount(resolution) != 1
                    || !Float.isFinite(tileMetres) || tileMetres < .01f || tileMetres > 100f
                    || !Float.isFinite(grainMetres) || grainMetres < .0001f || grainMetres > tileMetres
                    || !Float.isFinite(amplitudeMetres) || amplitudeMetres < 0f || amplitudeMetres > .1f
                    || !Float.isFinite(roughness) || roughness < 0f || roughness > 1f) {
                throw new IllegalArgumentException("Invalid material detail dimensions or resolution");
            }
        }
    }

    record Result(Options options, BufferedImage detail, BufferedImage roughness, BufferedImage height) {
        Path save(Path assetRoot) throws IOException {
            Path folder = assetRoot.toAbsolutePath().normalize().resolve("Textures/TerrainDetails");
            Files.createDirectories(folder);
            Path temporary = Files.createTempDirectory(folder, ".generating-");
            Path destination = folder.resolve(options.profile().name().toLowerCase(Locale.ROOT) + "-" + UUID.randomUUID());
            try {
                png(detail, temporary.resolve("detail-normal-roughness.png"));
                png(roughness, temporary.resolve("roughness.png"));
                png(height, temporary.resolve("height-16.png"));
                Files.writeString(temporary.resolve("detail.properties"),
                        "kind=procedural-material-detail\nprofile=" + options.profile() + "\nseed=" + options.seed()
                        + "\nresolution=" + options.resolution() + "\ntileMetres=" + options.tileMetres()
                        + "\npeakToPeakMetres=" + options.amplitudeMetres() + "\nroughness=" + options.roughness()
                        + "\nnormalConvention=" + (options.openGlNormal() ? "+Y" : "-Y")
                        + "\ndetailAlpha=roughness-variation-centered-at-0.5\nheightNeutral=0.5\n");
                try {
                    Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    // A fresh UUID directory cannot replace existing user assets.
                    Files.move(temporary, destination);
                }
                return destination;
            } finally {
                for (String file : new String[]{"detail-normal-roughness.png", "roughness.png", "height-16.png", "detail.properties"}) {
                    Files.deleteIfExists(temporary.resolve(file));
                }
                Files.deleteIfExists(temporary);
            }
        }
        private static void png(BufferedImage image, Path path) throws IOException {
            if (!ImageIO.write(image, "png", path.toFile())) {
                throw new IOException("PNG encoder unavailable");
            }
        }
    }

    static Result generate(Options options, BooleanSupplier cancelled) {
        int size = options.resolution();
        float[] heights = new float[size * size];
        int cells = Math.max(2, Math.min(size / 8, Math.round(options.tileMetres() / options.grainMetres())));
        for (int y = 0; y < size; y++) {
            if (cancelled.getAsBoolean()) {
                throw new CancellationException("Detail generation cancelled");
            }
            for (int x = 0; x < size; x++) {
                float u = (float) x / size;
                float v = (float) y / size;
                float value;
                switch (options.profile()) {
                    case GRAVEL, ROCK -> {
                        float sx = u * cells;
                        float sy = v * cells;
                        int ix = (int) Math.floor(sx);
                        int iy = (int) Math.floor(sy);
                        float first = 100f;
                        float second = 100f;
                        for (int dy = -1; dy <= 1; dy++) {
                            for (int dx = -1; dx <= 1; dx++) {
                                float px = ix + dx + hash(ix + dx, iy + dy, cells, options.seed());
                                float py = iy + dy + hash(ix + dx, iy + dy, cells, options.seed() + 97);
                                float distance = (px - sx) * (px - sx) + (py - sy) * (py - sy);
                                if (distance < first) {
                                    second = first;
                                    first = distance;
                                } else {
                                    second = Math.min(second, distance);
                                }
                            }
                        }
                        value = options.profile() == Profile.GRAVEL
                                ? 1f - clamp((float) Math.sqrt(first))
                                : clamp(((float) Math.sqrt(second) - (float) Math.sqrt(first)) * 2f);
                    }
                    case SAND -> value = (float) (.5 + .35 * Math.sin(v * cells * Math.PI * 2
                            + noise(u, v, 4, options.seed()) * 2));
                    default -> value = noise(u, v, cells, options.seed()) * .65f
                            + noise(u, v, cells * 2, options.seed() + 13) * .35f;
                }
                heights[y * size + x] = clamp(value);
            }
        }
        BufferedImage normal = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        BufferedImage roughness = new BufferedImage(size, size, BufferedImage.TYPE_BYTE_GRAY);
        BufferedImage height = new BufferedImage(size, size, BufferedImage.TYPE_USHORT_GRAY);
        float derivativeScale = options.amplitudeMetres() * size / (2f * options.tileMetres());
        for (int y = 0; y < size; y++) {
            if (cancelled.getAsBoolean()) {
                throw new CancellationException("Detail generation cancelled");
            }
            for (int x = 0; x < size; x++) {
                float h = heights[y * size + x];
                float nx = -(heights[y * size + (x + 1) % size] - heights[y * size + (x + size - 1) % size]) * derivativeScale;
                float ny = -(heights[((y + 1) % size) * size + x] - heights[((y + size - 1) % size) * size + x]) * derivativeScale;
                float inverse = 1f / (float) Math.sqrt(nx * nx + ny * ny + 1);
                int r = byteValue(nx * inverse * .5f + .5f);
                int g = byteValue(ny * inverse * (options.openGlNormal() ? .5f : -.5f) + .5f);
                int b = byteValue(inverse * .5f + .5f);
                int a = byteValue(.5f + (h - .5f) * .6f);
                normal.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
                roughness.getRaster().setSample(x, y, 0, byteValue(options.roughness() + (h - .5f) * .15f));
                height.getRaster().setSample(x, y, 0, Math.round(h * 65535));
            }
        }
        return new Result(options, normal, roughness, height);
    }

    private static int byteValue(float value) {
        return Math.round(clamp(value) * 255);
    }
    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
    private static float noise(float u, float v, int cells, long seed) {
        float x = u * cells;
        float y = v * cells;
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        float a = x - ix;
        float b = y - iy;
        a = a * a * (3 - 2 * a);
        b = b * b * (3 - 2 * b);
        float top = hash(ix, iy, cells, seed) * (1 - a) + hash(ix + 1, iy, cells, seed) * a;
        float bottom = hash(ix, iy + 1, cells, seed) * (1 - a) + hash(ix + 1, iy + 1, cells, seed) * a;
        return top * (1 - b) + bottom * b;
    }
    private static float hash(int x, int y, int cells, long seed) {
        long value = Math.floorMod(x, cells) * 0x9e3779b9L + Math.floorMod(y, cells) * 0x85ebca6bL + seed;
        value = (value ^ (value >>> 16)) * 0x45d9f3bL;
        value ^= value >>> 16;
        return (value & 0xffffffL) / 16777215f;
    }
}
