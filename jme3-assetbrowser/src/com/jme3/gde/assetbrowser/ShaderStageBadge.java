package com.jme3.gde.assetbrowser;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Locale;

/** Stage labels for shader source thumbnails; unrelated source cards stay unchanged. */
final class ShaderStageBadge {
    private ShaderStageBadge() {
    }

    static String label(String extension) {
        return switch (extension.toLowerCase(Locale.ROOT)) {
            case "vert" -> "VS";
            case "frag" -> "FS";
            case "geo", "geom" -> "GS";
            case "tsctrl", "tesc" -> "TCS";
            case "tseval", "tese" -> "TES";
            case "comp" -> "CS";
            default -> "";
        };
    }

    static BufferedImage apply(BufferedImage source, String extension) {
        String label = label(extension);
        if (label.isEmpty()) {
            return source;
        }
        Graphics2D graphics = source.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 54));
            var metrics = graphics.getFontMetrics();
            int width = metrics.stringWidth(label) + 32;
            int height = metrics.getHeight() + 18;
            int x = (source.getWidth() - width) / 2;
            int y = (source.getHeight() - height) / 2;
            graphics.setColor(new Color(25, 35, 48, 240));
            graphics.fillRoundRect(x, y, width, height, 14, 14);
            graphics.setColor(new Color(175, 212, 249));
            graphics.drawString(label, x + 16, y + 9 + metrics.getAscent());
        } finally {
            graphics.dispose();
        }
        return source;
    }
}
