package com.jme3.gde.core.sceneviewer;

import java.awt.Component;
import java.awt.Container;
import java.awt.GridLayout;
import java.awt.Insets;
import javax.swing.Timer;

/**
 * Keep the last drawable size while dragging a splitter. AWT polls the actual
 * canvas bounds every frame, so delaying only a resize listener is too late.
 * The initial layout is immediate. Both backends get the final size after
 * 120 ms without a size change on the EDT.
 */
final class ViewerResizeLayout extends GridLayout {
    private transient Timer pending;
    private int requestedWidth;
    private int requestedHeight;

    ViewerResizeLayout() {
        super(1, 0);
    }

    @Override
    public void layoutContainer(Container parent) {
        synchronized (parent.getTreeLock()) {
            if (parent.getComponentCount() != 1 || !parent.isShowing()) {
                cancel();
                super.layoutContainer(parent);
                return;
            }
            Component canvas = parent.getComponent(0);
            Insets insets = parent.getInsets();
            int width = parent.getWidth() - insets.left - insets.right;
            int height = parent.getHeight() - insets.top - insets.bottom;
            if (canvas.getWidth() <= 0 || canvas.getHeight() <= 0
                    || (canvas.getWidth() == width && canvas.getHeight() == height)) {
                cancel();
                super.layoutContainer(parent);
                return;
            }
            if (pending != null && requestedWidth == width && requestedHeight == height) {
                return;
            }
            requestedWidth = width;
            requestedHeight = height;
            if (pending == null) {
                pending = new Timer(120, event -> {
                    if (event.getSource() != pending) {
                        return;
                    }
                    pending = null;
                    if (parent.getLayout() == this && parent.isDisplayable()) {
                        super.layoutContainer(parent);
                        parent.validate();
                        parent.repaint();
                    }
                });
                pending.setRepeats(false);
            }
            pending.restart();
        }
    }

    private void cancel() {
        if (pending != null) {
            pending.stop();
            pending = null;
        }
    }
}
