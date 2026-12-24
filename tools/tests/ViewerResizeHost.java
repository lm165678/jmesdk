package com.jme3.gde.core.sceneviewer;

import java.awt.Component;
import javax.swing.JPanel;

/** Drives the same Swing layout as SceneViewerTopComponent without starting NetBeans. */
public final class ViewerResizeHost extends JPanel {
    public ViewerResizeHost(Component canvas) {
        super(new ViewerResizeLayout());
        add(canvas);
    }

    public void dragTo(int width, int height) {
        int original = getComponent(0).getWidth();
        for (int i = 1; i <= 24; i++) {
            setSize(original + (width - original) * i / 24, height);
            doLayout();
            if (getComponent(0).getWidth() != original) {
                throw new AssertionError("Intermediate drag resized the native canvas");
            }
        }
        // Repeated layout passes at the same size must not postpone the final layout.
        doLayout();
    }
}
