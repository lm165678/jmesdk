/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.util.EditorMessages;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** Exercises the actual undocked Scene Detail tree on the EDT without opening the SDK. */
public final class SceneDetailLayoutSmoke {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            if (args.length > 0) {
                try {
                    UIManager.setLookAndFeel(args[0]);
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            }
            var detail = new SceneComposerTopComponent();
            var scroll = (JScrollPane) detail.getComponent(0);
            var stack = (JPanel) scroll.getViewport().getView();
            Map<String, JToggleButton> headers = new LinkedHashMap<>();
            collect(stack, headers);
            var world = headers.get("WorldSetting");
            var post = headers.get(EditorMessages.text("PostProcessing"));
            var sdf = headers.get("RayFlux");
            check(world.isSelected() && post.isSelected() && !sdf.isSelected(), "Initial expansion");
            for (String name : new String[]{"GI streaming", "RayFlux", "Terrain surface"}) {
                check(SwingUtilities.isDescendingFrom(headers.get(name), body(world)), name);
            }
            for (String key : new String[]{"Upscaling", "Exposure", "Bloom", "ToneMap", "CombineLUTs",
                    "AntiAliasing", "SSAO", "Fog", "DepthOfField"}) {
                check(SwingUtilities.isDescendingFrom(headers.get(EditorMessages.text("Post" + key)),
                        body(post)), key);
            }
            int initial = layout(scroll, 310);
            for (JToggleButton header : headers.values()) {
                if (!header.isSelected()) {
                    header.doClick(0);
                }
            }
            int full = layout(scroll, 310);
            check(full > initial, "Opening groups did not grow the inspector");
            world.doClick(0);
            check(layout(scroll, 310) < full && !body(world).isVisible(), "WorldSetting did not collapse");
            world.doClick(0);
            check(layout(scroll, 310) == full && sdf.isSelected(), "Lost nested fold state");
            for (int width : new int[]{252, 310, 440}) {
                layout(scroll, width);
                int parentX = left(world, stack);
                int childX = left(sdf, stack);
                check(childX > parentX, "No child indentation");
                for (JToggleButton header : headers.values()) {
                    Container section = header.getParent();
                    check(left(header, stack) == (section.getParent() == stack ? parentX : childX),
                            "Misaligned " + header.getText());
                    check(section.getHeight() >= section.getPreferredSize().height, "Clipped " + header.getText());
                    check(body(header).isVisible() && body(header).getBorder() != null, "Missing frame");
                }
                check(scroll.getVerticalScrollBar().isVisible() && !scroll.getHorizontalScrollBar().isVisible()
                        && stack.getWidth() == scroll.getViewport().getWidth(), "Dock scrolling");
            }
        });
        System.out.println("SCENE_DETAIL_LAYOUT_PASS");
    }

    private static void collect(Container parent, Map<String, JToggleButton> headers) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JToggleButton header && parent instanceof InspectorSection) {
                check(headers.put(header.getText(), header) == null, "Duplicate " + header.getText());
            } else if (child instanceof Container container) {
                collect(container, headers);
            }
        }
    }

    private static JPanel body(JToggleButton header) {
        var layout = (BorderLayout) header.getParent().getLayout();
        return (JPanel) layout.getLayoutComponent(BorderLayout.CENTER);
    }

    private static int left(Component component, Container stack) {
        return SwingUtilities.convertPoint(component, 0, 0, stack).x;
    }

    private static int layout(JScrollPane scroll, int width) {
        scroll.setSize(width, 480);
        // No native peer runs the normal validation pass in an isolated Swing test.
        visit(scroll, true);
        visit(scroll, false);
        return scroll.getViewport().getView().getHeight();
    }

    private static void visit(Container parent, boolean invalidate) {
        if (invalidate) {
            parent.invalidate();
        } else {
            parent.doLayout();
        }
        for (Component child : parent.getComponents()) {
            if (child.isVisible() && child instanceof Container container) {
                if (!invalidate && "sdfgi.baseProbeSpacing".equals(child.getName())) {
                    check(child.getWidth() >= 50, "SDFGI field squeezed out");
                }
                visit(container, invalidate);
            }
        }
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
