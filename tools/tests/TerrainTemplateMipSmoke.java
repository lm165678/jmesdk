package com.jme3.gde.terraineditor;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Checks actual BC color blocks, including every 2x2 texel, without rendering. */
public final class TerrainTemplateMipSmoke {
    public static void main(String[] args) throws Exception {
        for (String name : new String[]{"aerial_sand", "gravelly_sand", "rock_face", "dark_rock_02",
                "red_sand", "rocky_terrain_02", "forest_ground_04", "grass_ground", "aerial_grass_rock"}) {
            for (String channel : new String[]{"color", "normal", "surface", "height"}) {
                String file = name + "-" + channel + ".dds";
                byte[] bytes;
                try (var stream = TerrainTemplate.resource("materials/" + file)) {
                    bytes = stream.readAllBytes();
                }
                ByteBuffer input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
                int blockSize = input.getInt(84) == 0x31545844 ? 8 : 16;
                if (input.getInt(12) != 2048 || input.getInt(16) != 2048 || input.getInt(28) != 12) {
                    throw new AssertionError("Invalid 2K mip chain " + file);
                }
                int offset = 128;
                for (int level = 0; level < 12; level++) {
                    int side = Math.max(1, 2048 >> level);
                    if (side < 4) {
                        int start = offset + (blockSize == 16 ? 8 : 0);
                        int first = Short.toUnsignedInt(input.getShort(start));
                        int second = Short.toUnsignedInt(input.getShort(start + 2));
                        int bits = input.getInt(start + 4);
                        int[][] colors = new int[4][3];
                        colors[0] = rgb(first);
                        colors[1] = rgb(second);
                        for (int c = 0; c < 3; c++) {
                            colors[2][c] = first > second || blockSize == 16
                                    ? (2 * colors[0][c] + colors[1][c]) / 3
                                    : (colors[0][c] + colors[1][c]) / 2;
                            colors[3][c] = first > second || blockSize == 16
                                    ? (colors[0][c] + 2 * colors[1][c]) / 3 : 0;
                        }
                        for (int y = 0; y < side; y++) {
                            for (int x = 0; x < side; x++) {
                                int[] color = colors[bits >>> (2 * (y * 4 + x)) & 3];
                                if (color[0] + color[1] + color[2] == 0) {
                                    throw new AssertionError("Black terminal mip texel " + file
                                            + " mip=" + level + " at " + x + "," + y);
                                }
                            }
                        }
                    }
                    offset += Math.max(1, (side + 3) / 4) * Math.max(1, (side + 3) / 4) * blockSize;
                }
                if (offset != bytes.length) {
                    throw new AssertionError("Truncated or trailing mip payload " + file);
                }
            }
        }
        System.out.println("TERRAIN_TEMPLATE_MIPS_PASS: all 36 DDS terminal mip blocks");
    }

    private static int[] rgb(int packed) {
        return new int[]{((packed >> 11) & 31) * 255 / 31,
            ((packed >> 5) & 63) * 255 / 63, (packed & 31) * 255 / 31};
    }
}
