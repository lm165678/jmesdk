package com.jme3.gde.terraineditor;

/** Immutable brush settings published from EDT to the scene thread. */
public record TerrainBrushSettings(float hardness, float falloff, float minimumHeight, float maximumHeight,
        float minimumSlope, float maximumSlope, float targetHeight, float stampAngle, float slopeAngle, float slopeDirection,
        float automaticMix, Mask mask) {
    public TerrainBrushSettings {
        if (!Float.isFinite(hardness) || hardness < 0 || hardness > 1 || !Float.isFinite(falloff)
                || falloff < .1f || falloff > 8 || !Float.isFinite(minimumHeight) || !Float.isFinite(maximumHeight)
                || minimumHeight > maximumHeight || !Float.isFinite(minimumSlope) || !Float.isFinite(maximumSlope)
                || minimumSlope < 0 || maximumSlope > 90 || minimumSlope > maximumSlope
                || !Float.isFinite(targetHeight) || !Float.isFinite(stampAngle) || !Float.isFinite(slopeDirection)
                || !Float.isFinite(slopeAngle) || Math.abs(slopeAngle) > 85
                || !Float.isFinite(automaticMix) || automaticMix < 0 || automaticMix > 1) {
            throw new IllegalArgumentException("Invalid terrain brush settings");
        }
    }

    public TerrainBrushSettings(float hardness, float falloff, float minimumHeight, float maximumHeight,
            float minimumSlope, float maximumSlope, float targetHeight, float stampAngle, float automaticMix, Mask mask) {
        this(hardness, falloff, minimumHeight, maximumHeight, minimumSlope, maximumSlope, targetHeight, stampAngle,
                0, 0, automaticMix, mask);
    }

    public static TerrainBrushSettings defaults() {
        return new TerrainBrushSettings(0, 1, -1_000_000, 1_000_000, 0, 90, 0, 0, .5f, null);
    }

    float coverage(float dx, float dz, float radius, float height, float slope) {
        if (height < minimumHeight || height > maximumHeight || slope < minimumSlope || slope > maximumSlope) {
            return 0;
        }
        float distance = (float) Math.hypot(dx, dz) / radius;
        if (distance > 1) {
            return 0;
        }
        float coverage = distance <= hardness ? 1 : (float) Math.pow(
                Math.max(0, 1 - (distance - hardness) / Math.max(.0001f, 1 - hardness)), falloff);
        if (mask != null) {
            double radians = Math.toRadians(stampAngle);
            float u = (float) ((dx * Math.cos(radians) + dz * Math.sin(radians)) / radius * .5 + .5);
            float v = (float) ((-dx * Math.sin(radians) + dz * Math.cos(radians)) / radius * .5 + .5);
            coverage *= mask.sample(u, v);
        }
        return coverage;
    }

    /** Normalized CPU mask; copied once when a PNG is selected, never decoded per dab. */
    public static final class Mask {
        private final int width;
        private final int height;
        private final float[] values;

        public Mask(int width, int height, float[] values) {
            if (width < 1 || height < 1 || width > 4096 || height > 4096 || (long) width * height != values.length) {
                throw new IllegalArgumentException("Invalid brush mask dimensions");
            }
            this.width = width;
            this.height = height;
            this.values = values.clone();
            for (float value : values) {
                if (!Float.isFinite(value) || value < 0 || value > 1) {
                    throw new IllegalArgumentException("Mask values must be normalized");
                }
            }
        }

        float sample(float u, float v) {
            if (u < 0 || v < 0 || u > 1 || v > 1) {
                return 0;
            }
            float x = u * (width - 1);
            float y = v * (height - 1);
            int x0 = (int) x;
            int y0 = (int) y;
            int x1 = Math.min(width - 1, x0 + 1);
            int y1 = Math.min(height - 1, y0 + 1);
            float a = values[y0 * width + x0] * (1 - x + x0) + values[y0 * width + x1] * (x - x0);
            float b = values[y1 * width + x0] * (1 - x + x0) + values[y1 * width + x1] * (x - x0);
            return a * (1 - y + y0) + b * (y - y0);
        }
    }
}
