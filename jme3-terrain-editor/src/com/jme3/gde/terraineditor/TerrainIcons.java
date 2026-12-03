package com.jme3.gde.terraineditor;

import com.jme3.gde.core.icons.EditorToolIcon;
import java.awt.Component;
import java.awt.Graphics;
import javax.swing.Icon;

/** Uses the SDK editor icon family; see core/icons/LICENSE-Feather.txt. */
final class TerrainIcons implements Icon {
    private final EditorToolIcon delegate;

    TerrainIcons(String shape) {
        delegate = new EditorToolIcon(shape);
    }

    @Override
    public int getIconWidth() {
        return delegate.getIconWidth();
    }

    @Override
    public int getIconHeight() {
        return delegate.getIconHeight();
    }

    @Override
    public void paintIcon(Component component, Graphics graphics, int x, int y) {
        delegate.paintIcon(component, graphics, x, y);
    }
}
