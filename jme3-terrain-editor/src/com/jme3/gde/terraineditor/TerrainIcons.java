package com.jme3.gde.terraineditor;

import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import javax.swing.Icon;

/** Theme-aware Java2D adaptations of Feather icons (MIT, LICENSE-Feather.txt). */
final class TerrainIcons implements Icon {
    private final String shape;

    TerrainIcons(String shape) {
        this.shape = shape;
    }

    @Override
    public int getIconWidth() {
        return 20;
    }

    @Override
    public int getIconHeight() {
        return 20;
    }

    @Override
    public void paintIcon(Component component, Graphics graphics, int x, int y) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(x, y);
            g.scale(20.0 / 24, 20.0 / 24);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(component.getForeground());
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            // Feather mountain, arrow-up, wind, activity, minus, trending-up,
            // plus, trash-2, edit-3 and log-out silhouettes on one 24-unit grid.
            String points = switch (shape) {
                case "create" -> "3,20 9,8 14,17 18,10 22,20 3,20";
                case "raise" -> "12,21 12,3 5,10 12,3 19,10";
                case "smooth" -> "3,8 17,8 20,5 17,2;3,13 21,13;3,18 13,18 16,21";
                case "rough" -> "2,12 6,12 9,3 15,21 18,12 22,12";
                case "level" -> "3,12 21,12;3,18 21,18";
                case "slope" -> "3,17 9,11 13,15 21,7;15,7 21,7 21,13";
                case "add" -> "12,5 12,19;5,12 19,12";
                case "remove" -> "3,6 21,6;9,6 9,3 15,3 15,6;5,6 6,21 18,21 19,6;10,10 10,17;14,10 14,17";
                case "exit" -> "9,3 3,3 3,21 9,21;10,12 21,12 16,7;21,12 16,17";
                default -> "12,20 3,20 3,11;16,3 21,8 10,19 5,20 6,15 16,3";
            };
            for (String line : points.split(";")) {
                Path2D path = new Path2D.Float();
                boolean first = true;
                for (String point : line.split(" ")) {
                    String[] xy = point.split(",");
                    float px = Float.parseFloat(xy[0]);
                    float py = Float.parseFloat(xy[1]);
                    if (first) {
                        path.moveTo(px, py);
                        first = false;
                    } else {
                        path.lineTo(px, py);
                    }
                }
                g.draw(path);
            }
        } finally {
            g.dispose();
        }
    }
}
