package com.jme3.gde.core.scene.vegetation;

import com.jme3.gde.core.dnd.AssetNameHolder;
import com.jme3.gde.core.dnd.AssetTransferable;
import com.jme3.gde.core.dnd.SpatialDataFlavor;
import com.jme3.scene.Node;
import com.jme3.scene.vegetation.VegetationType;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import javax.swing.JButton;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

/** Real EDT multi-selection, project-model transfer flavor and adaptive scroll layout. */
public final class VegetationEditorPanelSmoke {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            int[] calls = new int[5];
            VegetationEditorPanel.Settings[] last = new VegetationEditorPanel.Settings[1];
            VegetationEditorPanel panel = new VegetationEditorPanel(new VegetationEditorPanel.Commands() {
                public void chooseLayer() {
                    calls[3]++;
                }
                public void addModel() { calls[0]++; }
                public void loadType() { calls[1]++; }
                public void editType(VegetationStroke.BrushType type) { calls[2]++; }
                public void dropped(java.awt.datatransfer.Transferable transfer) { calls[3]++; }
                public void changed(VegetationEditorPanel.Settings settings) { last[0] = settings; }
                public void exit() { calls[4]++; }
            });
            panel.install(new VegetationStroke.BrushType(VegetationType.defaults("Tree", "Models/Tree.j3o"), "Vegetation/Tree.j3v", new Node()));
            panel.install(new VegetationStroke.BrushType(VegetationType.defaults("Grass", "Models/Grass.j3o"), "Vegetation/Grass.j3v", new Node()));
            check(last[0].types().size() == 2, "Adding a type cleared the previous checked type");
            check(!panel.cellSize.isEnabled() && last[0].fastCellSize() == 0, "Default brush changed");
            panel.storage.setSelectedIndex(1);
            check(last[0].fastCellSize() == 16 && panel.cellSize.isEnabled(), "Fast brush defaults");
            panel.cellSize.setValue(8.0);
            check(last[0].fastCellSize() == 8 && last[0].collectionSize() == 128, "Cell size mixed with collection span");
            panel.storage.setSelectedIndex(0);
            JScrollPane scroll = new JScrollPane(panel);
            scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            for (int width : new int[]{360, 720, 1280}) {
                for (int height : new int[]{220, 480}) {
                    scroll.setSize(width, height);
                    for (int i = 0; i < 4; i++) {
                        layout(scroll);
                    }
                    Container toolbar = (Container) panel.getComponent(0);
                    check(panel.getWidth() <= scroll.getViewport().getWidth(), "Panel does not follow viewport width");
                    for (Component child : toolbar.getComponents()) {
                        check(child.getX() >= 0 && child.getX() + child.getWidth() <= toolbar.getWidth(), "Toolbar extends outside the dock");
                        check(child.getY() + child.getHeight() <= toolbar.getHeight(), "Wrapped toolbar clips its final row");
                    }
                    if (height == 220) {
                        check(scroll.getVerticalScrollBar().isVisible(), "Short dock has no way to reach the lower settings");
                    }
                    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                    var graphics = image.createGraphics();
                    scroll.paint(graphics);
                    graphics.dispose();
                }
            }
            var cell = panel.types.getCellBounds(0, 0);
            long time = System.currentTimeMillis();
            panel.types.dispatchEvent(new MouseEvent(panel.types, MouseEvent.MOUSE_PRESSED, time, 0,
                    cell.x + 4, cell.y + 4, 1, false, MouseEvent.BUTTON1));
            check(last[0].types().size() == 1 && last[0].types().get(0).type().getName().equals("Grass"), "Type checkbox did not toggle independently");
            panel.types.dispatchEvent(new MouseEvent(panel.types, MouseEvent.MOUSE_PRESSED, time + 10, 0,
                    cell.x + 4, cell.y + 4, 1, false, MouseEvent.BUTTON1));
            check(last[0].types().size() == 2, "Cannot mix multiple brush types without modifier keys");
            AssetNameHolder holder = new AssetNameHolder() {
                public String getAssetName() { return "Models/Tree.j3o"; }
                public org.openide.filesystems.FileObject getAssetFile() { return null; }
            };
            var transfer = new AssetTransferable<>(holder, SpatialDataFlavor.instance);
            check(panel.types.getTransferHandler().importData(new TransferHandler.TransferSupport(panel.types, transfer)), "SDK model drag flavor rejected");
            check(calls[3] == 1, "Model drop callback missing");
            Container toolbar = (Container) panel.getComponent(0);
            // Add, load and edit do not alter the selected types in this isolated view.
            for (int index : new int[]{0, 1, 2, 4}) {
                ((JButton) toolbar.getComponent(index)).doClick(0);
            }
            check(calls[0] == 1 && calls[1] == 1 && calls[2] == 1 && calls[4] == 1, "Toolbar route missing");
            ((JButton) toolbar.getComponent(5)).doClick(0);
            check(calls[3] == 2, "Existing layer action missing");
            try {
                var type = last[0].types().get(0).type();
                var result = new VegetationTypePanel(type).value();
                check(result.getId().equals(type.getId()) && result.getMinimumSpacing() == type.getMinimumSpacing(), "Type form changed identity/defaults");
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
            panel.clear();
            check(panel.types.getModel().getSize() == 0 && last[0].types().isEmpty(), "Closed panel retains brush prototypes");
            System.out.println("VEGETATION_EDITOR_PANEL_PASS widths=360/720/1280 short-dock-scroll multi-check SDK-drop icons callbacks type-form release");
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
