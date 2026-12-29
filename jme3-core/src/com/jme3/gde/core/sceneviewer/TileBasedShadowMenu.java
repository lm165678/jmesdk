/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.sceneviewer;

import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneApplication.ShadowPreviewMode;
import com.jme3.gde.core.util.EditorMessages;
import java.util.EnumMap;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JRadioButtonMenuItem;

/** EDT-owned preview controls. The atlas follows the effective preview request. */
final class TileBasedShadowMenu extends JMenu {
    private final SceneApplication app;
    private final EnumMap<ShadowPreviewMode, JRadioButtonMenuItem> modes = new EnumMap<>(ShadowPreviewMode.class);
    private final JCheckBoxMenuItem atlas = new JCheckBoxMenuItem("TileBasedShadowMap");

    TileBasedShadowMenu(SceneApplication app) {
        super("TileBasedShadows");
        this.app = app;
        setToolTipText(EditorMessages.text("TileShadowsTip"));
        ButtonGroup group = new ButtonGroup();
        for (ShadowPreviewMode mode : ShadowPreviewMode.values()) {
            var item = new JRadioButtonMenuItem(EditorMessages.text("TileShadows" + mode.name()));
            item.addActionListener(event -> {
                app.setTileBasedShadowPreview(mode, app.isTileBasedShadowMapVisible());
                refresh();
            });
            group.add(item);
            modes.put(mode, item);
            add(item);
        }
        addSeparator();
        atlas.setToolTipText(EditorMessages.text("TileShadowsAtlasTip"));
        atlas.addActionListener(event -> app.setTileBasedShadowPreview(app.getShadowPreviewMode(), atlas.isSelected()));
        add(atlas);
        refresh();
    }

    void refresh() {
        modes.get(app.getShadowPreviewMode()).setSelected(true);
        boolean enabled = app.isTileBasedShadowPreview();
        atlas.setEnabled(enabled);
        atlas.setSelected(enabled && app.isTileBasedShadowMapVisible());
    }
}
