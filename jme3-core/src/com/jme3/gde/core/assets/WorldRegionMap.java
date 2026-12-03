package com.jme3.gde.core.assets;

import com.jme3.scene.world.WorldCell;
import com.jme3.scene.world.WorldSpatialIndex;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.Collections;
import java.util.Set;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** EDT-only metadata map. Painting never reads a file or traverses the scene. */
final class WorldRegionMap extends JPanel {
    record Region(long x0, long z0, long x1, long z1) { }
    private WorldSpatialIndex index;
    private Set<WorldCell> requested = Collections.emptySet();
    private double centerX = 1.5;
    private double centerZ = 1.5;
    private double pixels = 48;
    private Region selection = new Region(0, 0, 0, 0);
    private WorldCell anchor;
    private Point pan;

    WorldRegionMap() {
        setOpaque(true);
        setFocusable(true);
        setPreferredSize(new Dimension(600, 300));
        setMinimumSize(new Dimension(0, 100));
        setToolTipText(WorldEditorMessages.text("mapHint"));
        getAccessibleContext().setAccessibleName(WorldEditorMessages.text("regions"));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                if (SwingUtilities.isLeftMouseButton(event)) {
                    anchor = cell(event.getPoint());
                    selection = new Region(anchor.getX(), anchor.getZ(), anchor.getX(), anchor.getZ());
                    repaint();
                } else {
                    pan = event.getPoint();
                }
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (anchor != null) {
                    WorldCell end = cell(event.getPoint());
                    long x = Math.max(anchor.getX() - 63, Math.min(anchor.getX() + 63, end.getX()));
                    long z = Math.max(anchor.getZ() - 63, Math.min(anchor.getZ() + 63, end.getZ()));
                    selection = new Region(Math.min(anchor.getX(), x), Math.min(anchor.getZ(), z),
                            Math.max(anchor.getX(), x), Math.max(anchor.getZ(), z));
                } else if (pan != null) {
                    centerX -= (event.getX() - pan.x) / pixels;
                    centerZ -= (event.getY() - pan.y) / pixels;
                    pan = event.getPoint();
                }
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                anchor = null;
                pan = null;
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent event) {
                zoom(Math.pow(1.15, -event.getPreciseWheelRotation()));
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    Region selection() {
        return selection;
    }

    void snapshot(WorldSpatialIndex index, Set<WorldCell> requested) {
        this.index = index;
        this.requested = Set.copyOf(requested);
        repaint();
    }

    void zoom(double factor) {
        pixels = Math.max(12, Math.min(160, pixels * factor));
        repaint();
    }

    private WorldCell cell(Point point) {
        return new WorldCell((long) Math.floor(centerX + (point.x - getWidth() * .5) / pixels),
                (long) Math.floor(centerZ + (point.y - getHeight() * .5) / pixels));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            Color background = UIManager.getColor("Panel.background");
            Color foreground = UIManager.getColor("Label.foreground");
            g.setColor(background == null ? Color.DARK_GRAY : background.darker());
            g.fillRect(0, 0, getWidth(), getHeight());
            WorldCell first = cell(new Point(0, 0));
            WorldCell last = cell(new Point(getWidth(), getHeight()));
            for (long z = first.getZ(); z <= last.getZ(); z++) {
                for (long x = first.getX(); x <= last.getX(); x++) {
                    int px = (int) Math.round((x - centerX) * pixels + getWidth() * .5);
                    int pz = (int) Math.round((z - centerZ) * pixels + getHeight() * .5);
                    int size = (int) Math.ceil(pixels);
                    int count = index == null ? 0 : index.countCell(x, z);
                    boolean selected = requested.contains(new WorldCell(x, z));
                    if (selected || count > 0) {
                        g.setColor(selected ? new Color(50, 105, 155) : new Color(75, 86, 88));
                        g.fillRect(px + 1, pz + 1, size - 1, size - 1);
                    }
                    g.setColor(new Color(120, 130, 140, 100));
                    g.drawRect(px, pz, size, size);
                    if (pixels >= 44) {
                        g.setColor(foreground == null ? Color.WHITE : foreground);
                        g.drawString(x + "," + z, px + 4, pz + 15);
                        if (count > 0 && pixels >= 60) {
                            g.drawString(Integer.toString(count), px + 4, pz + 31);
                        }
                    }
                }
            }
            int x = (int) Math.round((selection.x0 - centerX) * pixels + getWidth() * .5);
            int z = (int) Math.round((selection.z0 - centerZ) * pixels + getHeight() * .5);
            g.setColor(new Color(235, 190, 80));
            g.setStroke(new BasicStroke(2));
            g.drawRect(x + 1, z + 1, (int) ((selection.x1 - selection.x0 + 1) * pixels) - 2,
                    (int) ((selection.z1 - selection.z0 + 1) * pixels) - 2);
        } finally {
            g.dispose();
        }
    }
}
