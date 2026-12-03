package com.jme3.gde.core.icons;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import javax.swing.Icon;
import javax.swing.UIManager;

/**
 * Shared theme-aware 20px editor tool icons, adapted from Feather's MIT shapes.
 * Paths are prepared once, not parsed during painting. See LICENSE-Feather.txt.
 * 第一步：为按钮创建 new EditorToolIcon("load")；第二步：沿用 SDK 字体、
 * 前景色及禁用状态，Swing 的 HiDPI 变换自动缩放；无需光栅资源或额外清理。
 */
public final class EditorToolIcon implements Icon {
    private final List<Path2D> paths = new ArrayList<>();

    public EditorToolIcon(String shape) {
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
            case "load" -> "3,8 3,4 9,4 11,6 21,6 21,20 3,20 3,8;12,8 12,17 8,13;12,17 16,13";
            case "unload" -> "3,8 3,4 9,4 11,6 21,6 21,20 3,20 3,8;12,17 12,8 8,12;12,8 16,12";
            case "save" -> "4,3 18,3 21,6 21,21 3,21 3,3 4,3;7,3 7,9 17,9 17,3;7,21 7,14 17,14 17,21";
            case "retry" -> "21,3 21,9 15,9;21,9 18,4 12,2 6,4 3,9;3,21 3,15 9,15;3,15 6,20 12,22 18,20 21,15";
            case "world" -> "3,3 21,3 21,21 3,21 3,3;3,9 21,9;3,15 21,15;9,3 9,21;15,3 15,21";
            case "instance" -> "8,3 21,3 21,16 8,16 8,3;3,8 3,21 16,21 16,16";
            case "cluster" -> "8,3 16,3 16,8 8,8 8,3;12,8 12,12;4,16 4,12 20,12 20,16;2,16 7,16 7,21 2,21 2,16;17,16 22,16 22,21 17,21 17,16";
            case "vegetation" -> "12,2 5,10 8,10 3,17 21,17 16,10 19,10 12,2;12,17 12,22;8,22 16,22";
            case "mask" -> "12,3 18,5 21,12 18,19 12,21 6,19 3,12 6,5 12,3 12,21;12,7 17,7;12,12 19,12;12,17 17,17";
            case "stamp" -> "8,14 8,9 9,3 15,3 16,9 16,14;5,14 19,14 21,20 3,20 5,14;3,23 21,23";
            case "filter" -> "3,4 21,4 14,12 14,20 10,18 10,12 3,4";
            case "diagnostics" -> "3,3 3,21 21,21;7,17 7,12;12,17 12,7;17,17 17,3";
            case "zoom-in" -> "16,16 22,22;7,3 13,3 17,7 17,13 13,17 7,17 3,13 3,7 7,3;6,10 14,10;10,6 10,14";
            case "zoom-out" -> "16,16 22,22;7,3 13,3 17,7 17,13 13,17 7,17 3,13 3,7 7,3;6,10 14,10";
            default -> "12,20 3,20 3,11;16,3 21,8 10,19 5,20 6,15 16,3";
        };
        for (String line : points.split(";")) {
            Path2D path = new Path2D.Float();
            boolean first = true;
            for (String point : line.split(" ")) {
                String[] xy = point.split(",");
                float x = Float.parseFloat(xy[0]);
                float y = Float.parseFloat(xy[1]);
                if (first) {
                    path.moveTo(x, y);
                    first = false;
                } else {
                    path.lineTo(x, y);
                }
            }
            paths.add(path);
        }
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
            Color color = component == null ? UIManager.getColor("Label.foreground") : component.getForeground();
            if (component != null && !component.isEnabled()) {
                color = UIManager.getColor("Label.disabledForeground");
            }
            g.setColor(color == null ? Color.GRAY : color);
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (Path2D path : paths) {
                g.draw(path);
            }
        } finally {
            g.dispose();
        }
    }
}
