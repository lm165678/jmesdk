package com.jme3.gde.core.assets;

import com.jme3.gde.core.icons.EditorToolIcon;
import com.jme3.gde.core.icons.EditorWrapLayout;
import com.jme3.scene.world.WorldCell;
import com.jme3.scene.world.WorldSpatialIndex;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

/** Pure Swing world controls; callbacks marshal all scene access to its owner. */
final class WorldEditorPanel extends JPanel {
    interface Commands {
        default void target(WorldRegionMap.Region region) { }
        default void navigate(WorldRegionMap.Region region) { }
        void region(WorldRegionMap.Region region, boolean load);
        void unloadAll();
        void save();
        void retry();
        default void budget(int mebibytes) { }
        default void terrain(WorldRegionMap.Region region, boolean add) { }
    }

    final WorldRegionMap map = new WorldRegionMap();
    private final JTextArea status = new JTextArea(3, 0);
    private final List<JButton> actions = new ArrayList<>();
    private final List<javax.swing.JMenuItem> regionActions = new ArrayList<>();

    WorldEditorPanel(Commands commands) {
        this(commands, false);
    }

    WorldEditorPanel(Commands commands, boolean terrainAuthoring) {
        super(new BorderLayout(6, 6));
        JPanel toolbar = new JPanel(new EditorWrapLayout());
        button(toolbar, "load", "saveLoad", () -> commands.region(map.selection(), true));
        button(toolbar, "unload", "saveUnload", () -> commands.region(map.selection(), false));
        button(toolbar, "unload", "unloadAll", commands::unloadAll);
        button(toolbar, "save", "save", commands::save);
        if (terrainAuthoring) {
            button(toolbar, "add", "addTerrainRegions", () -> commands.terrain(map.selection(), true));
            button(toolbar, "remove", "removeTerrainRegions", () -> commands.terrain(map.selection(), false));
        }
        button(toolbar, "retry", "retry", commands::retry);
        button(toolbar, "world", "locateCamera", map::locateCamera);
        map.onSelection(commands::target);
        map.onNavigate(commands::navigate);
        javax.swing.JPopupMenu popup = new javax.swing.JPopupMenu();
        for (boolean load : new boolean[]{true, false}) {
            javax.swing.JMenuItem item = new javax.swing.JMenuItem(
                    WorldEditorMessages.text(load ? "saveLoad" : "saveUnload"),
                    new EditorToolIcon(load ? "load" : "unload"));
            item.addActionListener(event -> commands.region(map.selection(), load));
            popup.add(item);
            regionActions.add(item);
        }
        map.contextMenu(popup);
        button(toolbar, "zoom-in", "zoomIn", () -> map.zoom(1.25));
        button(toolbar, "zoom-out", "zoomOut", () -> map.zoom(.8));
        toolbar.add(new JLabel(WorldEditorMessages.text("budgetMiB")));
        javax.swing.JSpinner budget = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(512, 128, 16384, 128));
        budget.setPreferredSize(new Dimension(86, 26));
        toolbar.add(budget);
        button(toolbar, "world", "applyBudget", () -> {
            try {
                budget.commitEdit();
                commands.budget(((Number) budget.getValue()).intValue());
            } catch (java.text.ParseException invalid) {
                budget.requestFocusInWindow();
            }
        });
        add(toolbar, BorderLayout.NORTH);
        JPanel center = new JPanel(new BorderLayout(4, 4));
        center.add(map, BorderLayout.CENTER);
        JTextArea hint = new JTextArea(WorldEditorMessages.text("legend") + "\n"
                + WorldEditorMessages.text("initialExtentHint"));
        hint.setEditable(false);
        hint.setFocusable(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setOpaque(false);
        hint.setFont(status.getFont());
        JScrollPane hints = new JScrollPane(hint);
        hints.setBorder(null);
        hints.setPreferredSize(new Dimension(0, 44));
        center.add(hints, BorderLayout.SOUTH);
        add(center, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        status.setEditable(false);
        status.setOpaque(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setFont(javax.swing.UIManager.getFont("Label.font"));
        setMinimumSize(new Dimension(0, 180));
    }

    private void button(JPanel toolbar, String icon, String label, Runnable command) {
        JButton button = new JButton(WorldEditorMessages.text(label), new EditorToolIcon(icon));
        button.addActionListener(event -> command.run());
        button.setFocusable(false);
        toolbar.add(button);
        actions.add(button);
    }

    void snapshot(WorldSpatialIndex index, Set<WorldCell> selected, int active, int resident, int pending, int failed) {
        snapshot(index, selected, active, resident, pending, failed, 0, 0, 0, 0);
    }

    void snapshot(WorldSpatialIndex index, Set<WorldCell> selected, int active, int resident, int pending, int failed,
            int limited, int queued, long bytes, long budget) {
        map.snapshot(index, selected);
        status.setText(MessageFormat.format(WorldEditorMessages.text("status"), active, resident, pending, failed)
                + "\n" + MessageFormat.format(WorldEditorMessages.text("budgetStatus"), bytes / (1024 * 1024),
                        budget / (1024 * 1024), limited, queued));
    }

    void busy(boolean busy) {
        map.setEnabled(!busy);
        for (var action : regionActions) {
            action.setEnabled(!busy);
        }
        for (JButton action : actions) {
            action.setEnabled(!busy);
        }
    }
}
