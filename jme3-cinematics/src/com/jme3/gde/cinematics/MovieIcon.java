package com.jme3.gde.cinematics;

import java.awt.*;
import javax.swing.Icon;

/**
 * Resolution-independent 16-logical-pixel toolbar glyphs using the SDK palette.
 */
final class MovieIcon implements Icon {

    private final String name;

    MovieIcon(String name) {
        this.name = name;
    }

    @Override
    public int getIconWidth() {
        return 16;
    }

    @Override
    public int getIconHeight() {
        return 16;
    }

    @Override
    public void paintIcon(Component component, Graphics graphics, int x, int y) {
        Graphics2D g = (Graphics2D) graphics.create(x, y, 16, 16);
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(component.isEnabled() ? new Color(102, 157, 190) : Color.GRAY);
            switch(name) {
                case "bind" ->
                    {
                        g.rotate(-Math.PI / 4, 8, 8);
                        g.drawRoundRect(2, 5, 8, 6, 4, 4);
                        g.drawRoundRect(6, 5, 8, 6, 4, 4);
                    }
                case "movie" ->
                    {
                        g.drawRoundRect(1, 2, 14, 12, 2, 2);
                        for (int hole = 3; hole <= 11; hole += 4) {
                            g.fillRect(hole, 3, 2, 2);
                            g.fillRect(hole, 11, 2, 2);
                        }
                        g.drawLine(1, 6, 15, 6);
                        g.drawLine(1, 10, 15, 10);
                    }
                case "play" ->
                    {
                        g.setColor(new Color(97, 176, 104));
                        g.fillPolygon(new int[] { 4, 13, 4 }, new int[] { 2, 8, 14 }, 3);
                    }
                case "stop" ->
                    g.fillRoundRect(3, 3, 10, 10, 2, 2);
                case "open" ->
                    {
                        g.setColor(new Color(212, 175, 82));
                        g.drawPolyline(new int[] { 1, 1, 6, 8, 14, 14 }, new int[] { 12, 3, 3, 5, 5, 12 }, 6);
                        g.drawPolygon(new int[] { 1, 4, 15, 12 }, new int[] { 13, 7, 7, 13 }, 4);
                    }
                case "save" ->
                    {
                        g.drawRect(2, 2, 12, 12);
                        g.drawRect(5, 2, 6, 4);
                        g.drawRect(5, 9, 6, 5);
                    }
                case "undo", "redo" ->
                    {
                        if (name.equals("redo")) {
                            g.translate(16, 0);
                            g.scale(-1, 1);
                        }
                        g.drawArc(3, 4, 10, 9, -50, 235);
                        g.drawPolyline(new int[] { 2, 2, 7 }, new int[] { 3, 8, 8 }, 3);
                    }
                case "export" ->
                    {
                        g.drawRect(2, 2, 12, 11);
                        g.setColor(new Color(97, 176, 104));
                        g.drawLine(8, 5, 8, 15);
                        g.drawPolyline(new int[] { 4, 8, 12 }, new int[] { 11, 15, 11 }, 3);
                    }
                default ->
                    {
                        g.drawRoundRect(1, 4, 14, 10, 2, 2);
                        g.drawOval(5, 6, 6, 6);
                        g.drawLine(4, 4, 6, 2);
                        g.drawLine(6, 2, 10, 2);
                    }
            }
        } finally {
            g.dispose();
        }
    }
}
