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
    private java.util.List<WorldMapPreview.Tile> terrain = java.util.List.of();
    private double cameraX = Double.NaN;
    private double cameraZ = Double.NaN;
    private double directionX;
    private double directionZ;
    private java.util.function.Consumer<Region> selectionChanged = region -> { };

    void onSelection(java.util.function.Consumer<Region> listener) {
        selectionChanged = listener;
    }

    void visual(java.util.List<WorldMapPreview.Tile> terrain, double x, double z, double dx, double dz) {
        this.terrain = java.util.List.copyOf(terrain);
        cameraX = x;
        cameraZ = z;
        directionX = dx;
        directionZ = dz;
        repaint();
    }

    void locateCamera() {
        if (Double.isFinite(cameraX) && Double.isFinite(cameraZ)) {
            centerX = cameraX;
            centerZ = cameraZ;
            repaint();
        }
    }
    private Set<WorldCell> requested = Collections.emptySet();
    private double centerX = 1.5;
    private double centerZ = 1.5;
    private double pixels = 48;
    private Region selection = new Region(0, 0, 0, 0);
    private WorldCell anchor;
    private Point pan;
    private Region gestureSelection;
    private boolean panning;
    private javax.swing.JPopupMenu contextMenu;

    void contextMenu(javax.swing.JPopupMenu popup) {
        contextMenu = popup;
    }

    javax.swing.JPopupMenu contextMenu() {
        return contextMenu;
    }
    private java.util.function.Consumer<Region> navigate = region -> { };

    void onNavigate(java.util.function.Consumer<Region> listener) {
        navigate = listener;
    }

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
                if (!isEnabled()) {
                    return;
                }
                requestFocusInWindow();
                boolean both = (event.getModifiersEx() & MouseEvent.BUTTON1_DOWN_MASK) != 0
                        && (event.getModifiersEx() & MouseEvent.BUTTON3_DOWN_MASK) != 0;
                if (SwingUtilities.isMiddleMouseButton(event) || both) {
                    if (anchor != null && gestureSelection != null) {
                        selection = gestureSelection;
                        selectionChanged.accept(selection);
                    }
                    anchor = null;
                    pan = event.getPoint();
                    panning = true;
                    repaint();
                } else if (SwingUtilities.isLeftMouseButton(event)) {
                    gestureSelection = selection;
                    anchor = cell(event.getPoint());
                    selection = new Region(anchor.getX(), anchor.getZ(), anchor.getX(), anchor.getZ());
                    selectionChanged.accept(selection);
                    repaint();
                }
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (!isEnabled()) {
                    return;
                }
                if (pan != null) {
                    centerX -= (event.getX() - pan.x) / pixels;
                    centerZ -= (event.getY() - pan.y) / pixels;
                    pan = event.getPoint();
                } else if (anchor != null) {
                    WorldCell end = cell(event.getPoint());
                    long x = Math.max(anchor.getX() - 63, Math.min(anchor.getX() + 63, end.getX()));
                    long z = Math.max(anchor.getZ() - 63, Math.min(anchor.getZ() + 63, end.getZ()));
                    selection = new Region(Math.min(anchor.getX(), x), Math.min(anchor.getZ(), z),
                            Math.max(anchor.getX(), x), Math.max(anchor.getZ(), z));
                }
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (panning) {
                    int buttons = MouseEvent.BUTTON1_DOWN_MASK | MouseEvent.BUTTON2_DOWN_MASK | MouseEvent.BUTTON3_DOWN_MASK;
                    if ((event.getModifiersEx() & buttons) == 0) {
                        panning = false;
                        pan = null;
                    }
                    return;
                }
                if (anchor != null) {
                    selectionChanged.accept(selection);
                }
                anchor = null;
                if (isEnabled() && SwingUtilities.isRightMouseButton(event)) {
                    WorldCell target = cell(event.getPoint());
                    if (target.getX() < selection.x0 || target.getX() > selection.x1
                            || target.getZ() < selection.z0 || target.getZ() > selection.z1) {
                        selection = new Region(target.getX(), target.getZ(), target.getX(), target.getZ());
                        selectionChanged.accept(selection);
                        repaint();
                    }
                    if (contextMenu != null && isShowing()) {
                        contextMenu.show(WorldRegionMap.this, event.getX(), event.getY());
                    }
                }
            }

            @Override
            public void mouseClicked(MouseEvent event) {
                if (isEnabled() && SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2) {
                    navigate.accept(selection);
                }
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
            for (WorldMapPreview.Tile tile : terrain) {
                int tx = (int) Math.round((tile.x0() - centerX) * pixels + getWidth() * .5);
                int tz = (int) Math.round((tile.z0() - centerZ) * pixels + getHeight() * .5);
                int tw = (int) Math.ceil((tile.x1() - tile.x0()) * pixels);
                int th = (int) Math.ceil((tile.z1() - tile.z0()) * pixels);
                g.drawImage(tile.image(), tx, tz, tw, th, null);
            }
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
                        g.setColor(selected ? new Color(50, 105, 155, 110) : new Color(75, 86, 88, 55));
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
            if (Double.isFinite(cameraX) && Double.isFinite(cameraZ)) {
                int cx = (int) Math.round((cameraX - centerX) * pixels + getWidth() * .5);
                int cz = (int) Math.round((cameraZ - centerZ) * pixels + getHeight() * .5);
                int bx = (int) Math.round((Math.floor(cameraX) - centerX) * pixels + getWidth() * .5);
                int bz = (int) Math.round((Math.floor(cameraZ) - centerZ) * pixels + getHeight() * .5);
                g.setColor(new Color(55, 235, 240));
                g.drawRect(bx + 3, bz + 3, (int) pixels - 6, (int) pixels - 6);
                double length = Math.hypot(directionX, directionZ);
                double dx = length < .00001 ? 0 : directionX / length;
                double dz = length < .00001 ? -1 : directionZ / length;
                g.fillPolygon(new int[]{(int) (cx + dx * 12), (int) (cx - dx * 7 - dz * 6), (int) (cx - dx * 7 + dz * 6)},
                        new int[]{(int) (cz + dz * 12), (int) (cz - dz * 7 + dx * 6), (int) (cz - dz * 7 - dx * 6)}, 3);
                g.setColor(new Color(0, 0, 0, 180));
                g.fillRect(0, getHeight() - 23, getWidth(), 23);
                g.setColor(new Color(55, 235, 240));
                g.drawString(WorldEditorMessages.text("cameraCell") + " " + (long) Math.floor(cameraX) + ","
                        + (long) Math.floor(cameraZ), 6, getHeight() - 7);
            }
        } finally {
            g.dispose();
        }
    }
}
