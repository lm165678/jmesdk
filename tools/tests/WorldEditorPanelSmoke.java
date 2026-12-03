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
            int[] called = new int[6];
            WorldEditorPanel panel = new WorldEditorPanel(new WorldEditorPanel.Commands() {
                public void region(WorldRegionMap.Region region, boolean load) {
                    called[load ? 0 : 1]++;
                    check(region.x1() >= region.x0() && region.z1() >= region.z0(), "Invalid selection");
                }
                public void unloadAll() { called[2]++; }
                public void save() { called[3]++; }
                public void retry() { called[4]++; }
                public void navigate(WorldRegionMap.Region region) { called[5]++; }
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
            var popup = panel.map.contextMenu();
            check(popup != null && popup.getComponentCount() == 2, "Region context menu missing");
            var retainedSelection = panel.map.selection();
            ((javax.swing.JMenuItem) popup.getComponent(0)).doClick(0);
            ((javax.swing.JMenuItem) popup.getComponent(1)).doClick(0);
            check(panel.map.selection().equals(retainedSelection), "Popup actions lost the rectangle selection");
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_PRESSED, time,
                    MouseEvent.BUTTON2_DOWN_MASK, 80, 80, 1, false, MouseEvent.BUTTON2));
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_DRAGGED, time,
                    MouseEvent.BUTTON2_DOWN_MASK, 128, 80, 0, false, MouseEvent.NOBUTTON));
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_RELEASED, time,
                    0, 128, 80, 1, false, MouseEvent.BUTTON2));
            check(panel.map.selection().equals(retainedSelection), "Middle pan changed the rectangle");
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_PRESSED, time,
                    MouseEvent.BUTTON1_DOWN_MASK, 80, 80, 1, false, MouseEvent.BUTTON1));
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_PRESSED, time,
                    MouseEvent.BUTTON1_DOWN_MASK | MouseEvent.BUTTON3_DOWN_MASK, 80, 80, 1, false, MouseEvent.BUTTON3));
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_DRAGGED, time,
                    MouseEvent.BUTTON1_DOWN_MASK | MouseEvent.BUTTON3_DOWN_MASK, 128, 80, 0, false, MouseEvent.NOBUTTON));
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_RELEASED, time,
                    MouseEvent.BUTTON3_DOWN_MASK, 128, 80, 1, false, MouseEvent.BUTTON1));
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_RELEASED, time,
                    0, 128, 80, 1, false, MouseEvent.BUTTON3));
            check(panel.map.selection().equals(retainedSelection), "Two-button pan left an accidental selection");
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_CLICKED, time,
                    0, 150, 100, 2, false, MouseEvent.BUTTON1));
            for (int i = 0; i < called.length; i++) {
                check(called[i] == (i < 2 ? 2 : 1), "Missing/duplicate action callback " + i);
            }
            panel.busy(true);
            check(!panel.map.isEnabled(), "Double-click remains enabled while saving");
            check(!popup.getComponent(0).isEnabled() && !popup.getComponent(1).isEnabled(),
                    "Context load/unload remain enabled while saving");
            for (Component child : ((Container) panel.getComponent(0)).getComponents()) {
                if (child instanceof JButton) {
                    check(!child.isEnabled(), "Mutation available while save pending");
                }
            }
            verifyTerrainAndCamera(panel, args);
            verifyNativePopup(panel);
            System.out.println("WORLD_EDITOR_PANEL_PASS widths=360/720/1280 drag paint actions busy");
        });
    }

    private static void verifyTerrainAndCamera(WorldEditorPanel panel, String[] args) {
        WorldNode world = new WorldNode("Preview world", 32);
        var navigation = new com.jme3.renderer.Camera(32, 32);
        world.setLocalTranslation(7, 11, 13);
        world.setLocalScale(2);
        world.updateGeometricState();
        navigation.setLocation(world.localToWorld(new com.jme3.math.Vector3f(1, 20, 2), null));
        var rotation = navigation.getRotation().clone();
        WorldEditorSupport.navigate(world, navigation, -2, 3);
        var local = world.worldToLocal(navigation.getLocation(), null);
        check(local.distance(new com.jme3.math.Vector3f(-48, 20, 112)) < .001, "Cell navigation lost local coordinates or altitude");
        check(navigation.getRotation().equals(rotation), "Navigation changed viewing direction");
        world.setLocalTranslation(0, 0, 0);
        world.setLocalScale(1);
        world.updateGeometricState();
        world.addObject(new WorldObject("tile", "tile.j3o", 0, 0, 31.999, 31.999));
        var content = new com.jme3.scene.world.WorldContent(world.getWorldId(), "tile");
        float[] heights = new float[33 * 33];
        for (int z = 0; z < 33; z++) {
            for (int x = 0; x < 33; x++) {
                heights[z * 33 + x] = (float) (Math.sin(x * .13) * Math.cos(z * .11) * 5);
            }
        }
        var terrain = new com.jme3.terrain.geomipmap.TerrainQuad("Preview tile", 17, 33, heights);
        terrain.setLocalTranslation(16, 0, 16);
        content.attachChild(terrain);
        world.attachChild(content);
        world.updateGeometricState();
        WorldMapPreview previews = new WorldMapPreview();
        var tiles = previews.capture(world, 1);
        check(tiles.size() == 1, "Loaded terrain did not produce a map preview");
        check(tiles.get(0).x0() == 0 && tiles.get(0).x1() == 1, "Terrain preview does not fit its cell");
        BufferedImage thumb = tiles.get(0).image();
        check(thumb.getRGB(3, 3) != thumb.getRGB(25, 25), "Preview lost terrain relief");
        content.removeFromParent();
        check(previews.capture(world, 2).size() == 1, "Unload lost the cached map image");
        panel.map.setSize(400, 300);
        panel.map.snapshot(new WorldSpatialIndex(world), Set.of());
        panel.map.visual(tiles, .5, .5, 1, 0);
        panel.map.locateCamera();
        BufferedImage image = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        panel.map.paint(graphics);
        graphics.dispose();
        check((image.getRGB(200, 150) & 0xffffff) == 0x37ebf0, "Camera marker is not at the displayed camera position");
        if (args.length > 0) {
            try {
                javax.imageio.ImageIO.write(image, "png", java.nio.file.Path.of(args[0], "world-region-map.png").toFile());
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
        }
        panel.map.visual(tiles, -.5, -1.5, 0, -1);
        panel.map.locateCamera();
        world.removeObject("tile");
        check(previews.capture(world, 3).isEmpty(), "Deleted terrain remained in the map cache");
        System.out.println("WORLD_MAP_PREVIEW_PASS terrain footprint relief unload-cache delete camera orientation negative-cells");
    }

    private static void verifyNativePopup(WorldEditorPanel panel) {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return;
        }
        var window = new javax.swing.JFrame("World region input diagnostic");
        try {
            panel.busy(false);
            window.setContentPane(panel);
            window.setSize(720, 480);
            window.setVisible(true);
            long time = System.currentTimeMillis();
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_PRESSED,
                    time, MouseEvent.BUTTON3_DOWN_MASK, 60, 60, 1, false, MouseEvent.BUTTON3));
            panel.map.dispatchEvent(new MouseEvent(panel.map, MouseEvent.MOUSE_RELEASED,
                    time, 0, 60, 60, 1, true, MouseEvent.BUTTON3));
            check(panel.map.contextMenu().isVisible(), "Native right-click failed to display the menu");
            System.out.println("WORLD_REGION_NATIVE_POPUP_PASS");
        } finally {
            panel.map.contextMenu().setVisible(false);
            window.dispose();
        }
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
