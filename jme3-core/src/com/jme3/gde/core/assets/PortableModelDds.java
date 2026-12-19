package com.jme3.gde.core.assets;

import com.jme3.gde.texturetools.TextureToolchain;
import gr.zdimensions.jsquish.Squish;
import java.util.concurrent.ForkJoinPool;
import java.awt.AlphaComposite;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Custom normal mips use the installed BC3 codec with Java Squish fallback.
 * Worker-thread callers receive a status-bar
 * activity indicator with the current mip and dimensions; the encoder has no
 * within-mip progress callback.
 */
public final class PortableModelDds {
    /**
     * Rebuilds SDK DXT5 normal mips on a worker, retaining the original base blocks.
     * The caller owns the separate staging file. Packed alpha is never discarded.
     * <pre>
     * // 第一步：在工作线程创建临时文件，保留原始 DDS。
     * Path staged = Files.createTempFile(folder, ".normal-", ".dds");
     * // 第二步：成功后再同步重建已有 VT 并发布，失败时删除临时文件。
     * boolean changed = PortableModelDds.stageNormal(source, staged);
     * </pre>
     * @return false if the source already carries a JNV1 chain
     */
    public static boolean stageNormal(Path source, Path staged) throws IOException, InterruptedException {
        if (Files.isSameFile(source, staged)) {
            throw new IOException("Use a separate staging file");
        }
        try (var input = Files.newInputStream(source)) {
            byte[] bytes = input.readNBytes(128);
            ByteBuffer header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            if (bytes.length != 128 || header.getInt(0) != 0x20534444 || header.getInt(4) != 124
                    || header.getInt(76) != 32 || header.getInt(84) != 0x35545844
                    || header.getInt(112) != 0 || header.getInt(24) > 1) {
                throw new IOException("Requires a single 2D BC3/DXT5 DDS");
            }
            int w = header.getInt(16);
            int h = header.getInt(12);
            int levels = 32 - Integer.numberOfLeadingZeros(Math.max(w, h));
            int stored = Math.max(1, header.getInt(28));
            if (w < 1 || h < 1 || w > 16384 || h > 16384 || (long) w * h > 67108864L
                    || levels < 2 || stored > levels) {
                throw new IOException("Invalid or unsupported mip dimensions");
            }
            boolean tagged = header.getInt(32) == 0x31564e4a;
            BufferedImage image = null;
            byte[] base = null;
            for (int level = 0; level < stored; level++) {
                int width = Math.max(1, w >> level);
                int height = Math.max(1, h >> level);
                int size = Squish.getStorageRequirements(width, height, Squish.CompressionType.DXT5);
                byte[] blocks = input.readNBytes(size);
                if (blocks.length != size) {
                    throw new IOException("Truncated DDS");
                }
                if (tagged && stored == levels) {
                    continue;
                }
                byte[] pixels;
                synchronized (PortableModelDds.class) {
                    pixels = Squish.decompressImage(null, width, height, blocks, Squish.CompressionType.DXT5);
                }
                for (int i = 3; i < pixels.length; i += 4) {
                    if (pixels[i] != (byte) 255) {
                        throw new IOException("Alpha channel already in use");
                    }
                }
                if (level == 0) {
                    base = blocks;
                    image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                    int[] rgb = ((java.awt.image.DataBufferInt) image.getRaster().getDataBuffer()).getData();
                    for (int i = 0; i < rgb.length; i++) {
                        rgb[i] = (pixels[4 * i] & 255) << 16 | (pixels[4 * i + 1] & 255) << 8
                                | (pixels[4 * i + 2] & 255);
                    }
                }
            }
            if (input.read() != -1) {
                throw new IOException("Unexpected DDS payload");
            }
            if (tagged && stored == levels) {
                return false;
            }
            header.putInt(8, header.getInt(8) | 0x20000);
            header.putInt(28, levels);
            header.putInt(32, 0x31564e4a);
            header.putInt(108, header.getInt(108) | 0x400008);
            TextureToolchain tools = normalTools();
            try (var output = Files.newOutputStream(staged)) {
                output.write(bytes);
                output.write(base);
                for (int level = 1; level < levels; level++) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException("DDS conversion interrupted");
                    }
                    image = normalMip(image);
                    output.write(compressMip(image, tools));
                }
            }
            return true;
        }
    }


    private PortableModelDds() {
    }

    static void write(BufferedImage image, Path path, int levels) throws IOException, InterruptedException {
        write(image, path, levels, false);
    }

    static void writeNormal(BufferedImage image, Path path, int levels) throws IOException, InterruptedException {
        write(image, path, levels, true);
    }

    static void write(BufferedImage image, Path path, int levels, boolean normal)
            throws IOException, InterruptedException {
        int width = image.getWidth();
        int height = image.getHeight();
        long rgbaSize = (long) width * height * 4;
        if (rgbaSize > 512L * 1024 * 1024) {
            throw new IOException("DDS texture exceeds the 512 MiB decoded pixel limit");
        }

        ByteBuffer header = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(0x20534444).putInt(124).putInt(levels > 1 ? 0xa1007 : 0x81007);
        header.putInt(height).putInt(width);
        header.putInt(Squish.getStorageRequirements(width, height, Squish.CompressionType.DXT5));
        header.putInt(0).putInt(levels);
        TextureToolchain tools = normal ? normalTools() : null;
        normal = normal && levels > 1 && opaque(image);
        if (normal) {
            header.putInt(32, 0x31564e4a);
        }
        header.putInt(76, 32).putInt(80, 4).putInt(84, 0x35545844);
        header.putInt(108, levels > 1 ? 0x401008 : 0x1000);

        var progress = org.netbeans.api.progress.ProgressHandle.createHandle("Texture to DDS: " + path.getFileName());
        progress.setInitialDelay(0);
        progress.start();
        try (var output = Files.newOutputStream(path)) {
            output.write(header.array());
            for (int level = 0; level < levels; ++level) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException("DDS conversion interrupted");
                }
                progress.progress("Compressing mip " + (level + 1) + "/" + levels
                        + " (" + image.getWidth() + " x " + image.getHeight() + ")");
                if (normal && level + 1 < levels && (long) image.getWidth() * image.getHeight() >= 262144
                        && ForkJoinPool.getCommonPoolParallelism() > 1) {
                    // Overlap one read-only mip reduction with the serialized native codec.
                    BufferedImage current = image;
                    var next = ForkJoinPool.commonPool().submit(() -> normalMip(current));
                    try {
                        output.write(compressMip(current, tools));
                    } finally {
                        // Do not let a worker retain the caller's pixels after failure or cancellation.
                        next.quietlyJoin();
                    }
                    image = next.join();
                } else {
                    output.write(compressMip(image, tools));
                    if (level + 1 < levels) {
                        image = normal ? normalMip(image) : downsample(image);
                    }
                }
            }
        } finally {
            progress.finish();
        }
    }

    private static TextureToolchain normalTools() throws IOException {
        try {
            return TextureToolchain.installed();
        } catch (IOException missing) {
            if ("jni".equals(System.getProperty("jme.sdk.texture.backend"))) {
                throw missing;
            }
            return null;
        }
    }

    private static byte[] compressMip(BufferedImage image, TextureToolchain tools)
            throws IOException, InterruptedException {
        if (tools != null) {
            byte[] blocks = tools.encodeBc3Mip(image);
            if (blocks != null) {
                return blocks;
            }
        }
        return compress(image);
    }

    // Protect the bundled encoder's shared compression working state.
    private static synchronized byte[] compress(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        byte[] rgba = new byte[width * height * 4];
        int[] row = new int[width];
        int index = 0;
        for (int y = 0; y < height; ++y) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int argb : row) {
                rgba[index++] = (byte) (argb >> 16);
                rgba[index++] = (byte) (argb >> 8);
                rgba[index++] = (byte) argb;
                rgba[index++] = (byte) (argb >>> 24);
            }
        }
        return Squish.compressImage(rgba, width, height, null, Squish.CompressionType.DXT5);
    }

    // Preserve packed height maps and their original mip chain.
    private static boolean opaque(BufferedImage image) {
        if (image.getColorModel().hasAlpha()) {
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    if ((image.getRGB(x, y) >>> 24) != 255) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static BufferedImage normalMip(BufferedImage src) {
        int w = Math.max(1, src.getWidth() / 2);
        int h = Math.max(1, src.getHeight() / 2);
        BufferedImage dst = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double nx = 0;
                double ny = 0;
                double nz = 0;
                int count = 0;
                for (int j = y * src.getHeight() / h; j < (y + 1) * src.getHeight() / h; j++) {
                    for (int i = x * src.getWidth() / w; i < (x + 1) * src.getWidth() / w; i++) {
                        int p = src.getRGB(i, j);
                        int r = 2 * ((p >> 16) & 255) - 255;
                        int g = 2 * ((p >> 8) & 255) - 255;
                        int b = 2 * (p & 255) - 255;
                        double scale = (p >>> 24) / Math.sqrt(r * r + g * g + b * b);
                        nx += r * scale;
                        ny += g * scale;
                        nz += b * scale;
                        count++;
                    }
                }
                double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
                int alpha = Math.min(255, (int) Math.round(length / count));
                int rgb = length < 1e-6 ? 0x8080ff : (int) Math.round(127.5 * (1 + nx / length)) << 16
                        | (int) Math.round(127.5 * (1 + ny / length)) << 8
                        | (int) Math.round(127.5 * (1 + nz / length));
                dst.setRGB(x, y, alpha << 24 | rgb);
            }
        }
        return dst;
    }

    private static BufferedImage downsample(BufferedImage source) {
        int width = Math.max(1, source.getWidth() / 2);
        int height = Math.max(1, source.getHeight() / 2);
        BufferedImage mip = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var graphics = mip.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return mip;
    }
}
