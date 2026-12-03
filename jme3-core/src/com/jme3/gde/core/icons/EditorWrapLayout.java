package com.jme3.gde.core.icons;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;

/** Flow toolbar whose preferred height follows its available width. */
public final class EditorWrapLayout extends FlowLayout {
    public EditorWrapLayout() {
        super(FlowLayout.LEADING, 6, 6);
    }

    @Override
    public Dimension preferredLayoutSize(Container target) {
        synchronized (target.getTreeLock()) {
            Insets insets = target.getInsets();
            int width = target.getWidth();
            if (width <= 0 && target.getParent() != null) {
                width = target.getParent().getWidth();
            }
            int available = width <= 0 ? 900 : Math.max(1, width - insets.left - insets.right - 2 * getHgap());
            int rowWidth = 0;
            int rowHeight = 0;
            int height = getVgap();
            int maximum = 0;
            for (Component child : target.getComponents()) {
                if (!child.isVisible()) {
                    continue;
                }
                Dimension size = child.getPreferredSize();
                int next = rowWidth == 0 ? size.width : rowWidth + getHgap() + size.width;
                if (next > available && rowWidth != 0) {
                    maximum = Math.max(maximum, rowWidth);
                    height += rowHeight + getVgap();
                    rowWidth = size.width;
                    rowHeight = size.height;
                } else {
                    rowWidth = next;
                    rowHeight = Math.max(rowHeight, size.height);
                }
            }
            return new Dimension(Math.max(maximum, rowWidth) + insets.left + insets.right + 2 * getHgap(),
                    height + rowHeight + getVgap() + insets.top + insets.bottom);
        }
    }

    @Override
    public Dimension minimumLayoutSize(Container target) {
        return new Dimension(0, preferredLayoutSize(target).height);
    }
}
