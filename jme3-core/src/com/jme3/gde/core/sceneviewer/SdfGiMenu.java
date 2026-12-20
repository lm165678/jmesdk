/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.sceneviewer;

import com.jme3.gde.core.scene.SdfGiPreview;
import com.jme3.gde.core.scene.SdfGiPreview.Mode;
import java.util.EnumMap;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;
import static com.jme3.gde.core.util.EditorMessages.text;

/** Uses the live GI state, independent of the Forward-only SDF model preview. */
final class SdfGiMenu extends JMenu {
    private final SdfGiPreview preview;
    private final EnumMap<Mode, JRadioButtonMenuItem> modes = new EnumMap<>(Mode.class);
    private final JCheckBoxMenuItem freeze = new JCheckBoxMenuItem(text("SdfGiFreeze"));
    private final JMenuItem reset = new JMenuItem(text("SdfGiReset"));
    private final JMenuItem status = new JMenuItem();

    SdfGiMenu(SdfGiPreview preview, Runnable showLit) {
        super(text("SdfGiWorldSettings"));
        this.preview = preview;
        ButtonGroup group = new ButtonGroup();
        for (Mode mode : Mode.values()) {
            if (mode == Mode.INDIRECT || mode == Mode.POSITIONS || mode == Mode.VOXELS) {
                addSeparator();
            }
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(text("SdfGi" + mode.name()));
            item.setToolTipText(text(switch (mode) {
                case VOXELS -> "SdfGiVoxelTip";
                case GPU_DISTANCE -> "SdfGiDistanceTip";
                case GPU_FIELD_LEVELS -> "SdfGiFieldLevelsTip";
                case GPU_SURFACE -> "SdfGiSurfaceTip";
                case GPU_CARD_SURFACE -> "SdfGiCardTip";
                case MESH_ALBEDO, MESH_NORMAL, MESH_EMISSION -> "SdfGiMeshTip";
                default -> "SdfGiTip";
            }));
            item.addActionListener(event -> {
                if (mode != Mode.OFF && mode != Mode.PROJECT) {
                    showLit.run();
                }
                preview.setMode(mode);
            });
            group.add(item);
            modes.put(mode, item);
            add(item);
        }
        addSeparator();
        freeze.addActionListener(event -> preview.setFrozen(freeze.isSelected()));
        add(freeze);
        reset.addActionListener(event -> preview.resetHistory());
        add(reset);
        addSeparator();
        status.setEnabled(false);
        add(status);
        refresh();
    }

    void refresh() {
        modes.get(preview.getMode()).setSelected(true);
        freeze.setSelected(preview.isFrozen());
        freeze.setEnabled(preview.isRunning());
        reset.setEnabled(preview.isRunning());
        String report = preview.getStatus();
        status.setText(report.length() > 70 ? report.substring(0, 67) + "…" : report);
        setToolTipText(report);
    }
}
