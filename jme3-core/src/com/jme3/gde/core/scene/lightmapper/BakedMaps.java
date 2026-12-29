package com.jme3.gde.core.scene.lightmapper;

import com.jme3.math.FastMath;
import com.jme3.scene.Mesh;
import com.jme3.texture.*;
import com.jme3.texture.image.ColorSpace;
import com.jme3.util.BufferUtils;
import java.io.*;
import java.nio.*;
import java.util.BitSet;

/** Converts transport fields into linear, ownership-aware JME textures. */
record BakedMaps(Texture2D energy, Texture2D direction) {
    static BakedMaps read(InputStream in, Mesh mesh, int size, BakeSettings settings) throws IOException {
        var charts = ProbeLightmapChartOwnership.charts(mesh);
        int[] owner = ProbeLightmapChartOwnership.rasterize(charts, size, size, 4, null);
        if (owner == null) {
            throw new IOException("Invalid Lightmap charts.");
        }
        int pixels = size * size;
        BitSet filled = new BitSet(pixels);
        ByteBuffer base = half(in, pixels, filled);
        ByteBuffer slope = settings.directional() ? half(in, pixels, null) : null;
        if (settings.dilation()) {
            dilate(base, slope, filled, owner, size);
        }
        if (settings.seams()) {
            ProbeLightmapSeamBlend.blend(mesh, base, size, size, owner);
            if (slope != null) {
                ProbeLightmapSeamBlend.blendDirections(mesh, slope, size, size, owner, filled);
            }
        }
        Image energy = settings.mipmaps()
                ? ProbeLightmapMipChain.build(mesh, charts, base, owner, filled, size, size, false)
                : new Image(Image.Format.RGBA16F, size, size, base, ColorSpace.Linear);
        Image direction = null;
        if (slope != null) {
            direction = settings.mipmaps()
                    ? ProbeLightmapMipChain.buildDirections(mesh, charts, slope, owner, filled, size, size)
                    : new Image(Image.Format.RGBA16F, size, size, slope, ColorSpace.Linear);
        }
        return new BakedMaps(texture(energy), direction == null ? null : texture(direction));
    }

    private static Texture2D texture(Image image) {
        Texture2D texture = new Texture2D(image);
        texture.setMinFilter(Texture.MinFilter.BilinearNoMipMaps);
        texture.setMagFilter(Texture.MagFilter.Bilinear);
        texture.setWrap(Texture.WrapMode.EdgeClamp);
        texture.setAnisotropicFilter(1);
        return texture;
    }

    private static ByteBuffer half(InputStream in, int pixels, BitSet valid) throws IOException {
        ByteBuffer result = BufferUtils.createByteBuffer(pixels * 8);
        byte[] bytes = new byte[65536];
        ByteBuffer block = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < pixels; ) {
            int length = Math.min((pixels - i) * 16, bytes.length);
            if (in.readNBytes(bytes, 0, length) != length) {
                throw new EOFException("Truncated Lightmap");
            }
            for (int offset = 0; offset < length; offset += 16, i++) {
                for (int c = 0; c < 4; c++) {
                    float f = block.getFloat(offset + c * 4);
                    if (!Float.isFinite(f)) {
                        throw new IOException("Non-finite Lightmap sample");
                    }
                    if (valid != null && c == 3 && f > .5f) {
                        valid.set(i);
                    }
                    result.putShort(FastMath.convertFloatToHalf(Math.max(-65504f, Math.min(65504f, f))));
                }
            }
        }
        return result.flip();
    }

    // Copy both fields from the same chart and the same texel. Negative slope
    // alpha is meaningful, so coverage always comes from the energy image.
    private static void dilate(ByteBuffer base, ByteBuffer slope, BitSet filled, int[] owners, int n) {
        for (int pass = 0; pass < 4; pass++) {
            BitSet added = new BitSet();
            for (int i = 0; i < owners.length; i++) {
                if (owners[i] < 0 || filled.get(i)) {
                    continue;
                }
                int x = i % n;
                int y = i / n;
                search:
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int src = i + dy * n + dx;
                        if (x + dx < 0 || x + dx >= n || y + dy < 0 || y + dy >= n
                                || owners[src] != owners[i] || !filled.get(src)) {
                            continue;
                        }
                        base.putLong(i * 8, base.getLong(src * 8));
                        if (slope != null) {
                            slope.putLong(i * 8, slope.getLong(src * 8));
                        }
                        added.set(i);
                        break search;
                    }
                }
            }
            if (added.isEmpty()) {
                break;
            }
            filled.or(added);
        }
    }
}
