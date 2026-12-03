package com.jme3.gde.core.assets;

import com.jme3.scene.world.WorldNode;
import com.jme3.scene.world.WorldObject;
import com.jme3.scene.world.WorldSpatialIndex;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.SwingUtilities;

/** Real EDT layout, selection gestures and button callbacks at narrow/wide dock sizes. */
public final class WorldEditorPanelSmoke {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            int[] called = new int[5];
            WorldEditorPanel panel = new WorldEditorPanel(new WorldEditorPanel.Commands() {
                public void region(WorldRegionMap.Region region, boolean load) {
                    called[load ? 0 : 1]++;
                    check(region.x1() >= region.x0() && region.z1() >= region.z0(), "Invalid selection");
                }
                public void unloadAll() { called[2]++; }
                public void save() { called[3]++; }
                public void retry() { called[4]++; }
            });
            WorldNode world = new WorldNode("world", 256);
            world.addObject(new WorldObject("house", "house.j3o", -1, 0, 300, 1));
            panel.snapshot(new WorldSpatialIndex(world), Set.of(new com.jme3.scene.world.WorldCell(0, 0)), 1, 2, 1, 0);
            for (int width : new int[]{360, 720, 1280}) {
                panel.setSize(width, 420);
                layout(panel);
                panel.doLayout();
                layout(panel);
                for (Component child : ((Container) panel.getComponent(0)).getComponents()) {
                    check(child.getY() >= 0 && child.getY() + child.getHeight() <= panel.getComponent(0).getHeight(),
                            "Wrapped toolbar clipped at width " + width);
                    check(child.getX() + child.getWidth() <= width, "Toolbar overflow at width " + width);
                }
                check(panel.map.getWidth() > 0 && panel.map.getHeight() > 100, "Map collapsed");
                BufferedImage image = new BufferedImage(width, 420, BufferedImage.TYPE_INT_ARGB);
                var graphics = image.createGraphics();
                panel.paint(graphics);
                graphics.dispose();
            }
            long time = System.currentTimeMillis();
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_PRESSED, time, 0, 25, 25, 1, false, MouseEvent.BUTTON1));
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_DRAGGED, time, MouseEvent.BUTTON1_DOWN_MASK, 150, 100, 0, false, MouseEvent.NOBUTTON));
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_RELEASED, time, 0, 150, 100, 1, false, MouseEvent.BUTTON1));
            var region = panel.map.selection();
            check(region.x1() > region.x0() && region.z1() > region.z0(), "Drag failed to select multiple regions");
            for (Component child : ((Container) panel.getComponent(0)).getComponents()) {
                if (child instanceof JButton button) {
                    button.doClick(0);
                }
            }
            for (int count : called) {
                check(count == 1, "Missing/duplicate button callback");
            }
            panel.busy(true);
            for (Component child : ((Container) panel.getComponent(0)).getComponents()) {
                if (child instanceof JButton) {
                    check(!child.isEnabled(), "Mutation available while save pending");
                }
            }
            System.out.println("WORLD_EDITOR_PANEL_PASS widths=360/720/1280 drag paint actions busy");
        });
    }

    private static void layout(Container parent) {
        parent.doLayout();
        for (Component child : parent.getComponents()) {
            if (child instanceof Container container) {
                layout(container);
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
