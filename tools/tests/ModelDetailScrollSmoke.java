package com.jme3.gde.scenecomposer;

import com.formdev.flatlaf.FlatDarkLaf;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseWheelEvent;
import org.openide.windows.TopComponent;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Isolated EDT layout check, including the same split orientation as Properties. */
public final class ModelDetailScrollSmoke {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            FlatDarkLaf.setup();
            try {
                verify();
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
        System.out.println("MODEL_DETAIL_SCROLL_PASS");
    }

    private static void verify() throws Exception {
        var panel = new ModelDetailTopComponent();
        var scroll = (JScrollPane) panel.getComponent(0);
        var view = (JPanel) scroll.getViewport().getView();
        var tabs = (JTabbedPane) field(panel, "tabs");
        var bake = (JButton) field(panel, "bake");
        var cancel = (JButton) field(panel, "cancel");
        var host = new TopComponent();
        host.add(new JPanel());
        var install = ModelDetailTopComponent.class.getDeclaredMethod("installPropertiesSplit", TopComponent.class);
        install.setAccessible(true);
        install.invoke(panel, host);
        var show = ModelDetailTopComponent.class.getDeclaredMethod("showContext", String.class);
        show.setAccessible(true);
        show.invoke(panel, "model");
        var split = (JSplitPane) host.getComponent(0);
        var lower = (JComponent) split.getBottomComponent();
        System.out.println("FlatLaf scale " + com.formdev.flatlaf.util.UIScale.getUserScaleFactor());
        for (int width : new int[]{220, 280, 380, 640}) {
            split.setSize(width, 960);
            for (int height : new int[]{96, 120, 250, 460, 800}) {
                split.setDividerLocation(960 - height - split.getDividerSize());
                for (int page = 0; page < tabs.getTabCount(); page++) {
                    tabs.setSelectedIndex(page);
                    for (int pass = 0; pass < 4; pass++) {
                        layout(split);
                    }
                    var port = scroll.getViewport();
                    Rectangle visible = port.getViewRect();
                    var active = (JComponent) tabs.getSelectedComponent();
                    String context = width + "x" + height + " " + tabs.getTitleAt(page);
                    check(view.getWidth() == visible.width && !scroll.getHorizontalScrollBar().isVisible(),
                            context + " width " + view.getSize() + " " + visible);
                    check(lower.getHeight() <= height && lower.getHeight() >= height - 5, context + " split");
                    check(visible.y == 0, context + " scroll position");
                    check(scroll.getVerticalScrollBar().isVisible() == (view.getHeight() > visible.height),
                            context + " scrollbar");
                    check(active.getHeight() >= active.getPreferredSize().height,
                            context + " page clipped " + active.getHeight() + "/" + active.getPreferredSize().height);
                    if (height <= 120) {
                        scroll.dispatchEvent(new MouseWheelEvent(scroll, MouseWheelEvent.MOUSE_WHEEL, 1L, 0,
                                10, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1));
                        check(port.getViewPosition().y > 0, context + " wheel");
                        check(scroll.getVerticalScrollBar().isVisible(), context + " missing scroll");
                    }
                    if (height == 800) {
                        check(!scroll.getVerticalScrollBar().isVisible(), context + " unnecessary scroll");
                    }
                    if (page < 5) {
                        int cell = Math.max(bake.getPreferredSize().width, cancel.getPreferredSize().width);
                        check((bake.getY() != cancel.getY()) == (visible.width < 2 * cell + 6),
                                context + " button arrangement");
                        for (JButton button : new JButton[]{bake, cancel}) {
                            check(button.getWidth() >= button.getPreferredSize().width, context + " text clipped");
                            var bounds = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), view);
                            view.scrollRectToVisible(bounds);
                            check(port.getViewRect().contains(bounds), context + " cannot reach " + bounds);
                        }
                    }
                    scroll.getVerticalScrollBar().setValue(Integer.MAX_VALUE);
                    check(port.getViewRect().getMaxY() >= view.getHeight(), context + " footer clipped");
                    if (System.getProperty("out") != null && page == 4 && height == 250) {
                        capture(lower, width + "-uv");
                    }
                    if (System.getProperty("out") != null && page == 0 && height == 250) {
                        capture(lower, width + "-bottom");
                        scroll.getVerticalScrollBar().setValue(0);
                        capture(lower, width + "-top");
                    }
                }
            }
        }
    }

    private static Object field(Object panel, String name) throws Exception {
        var field = ModelDetailTopComponent.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(panel);
    }

    private static void layout(Container root) {
        root.doLayout();
        for (Component child : root.getComponents()) {
            if (child instanceof Container nested && nested.isVisible()) {
                layout(nested);
            }
        }
    }

    private static void capture(JComponent component, String name) throws Exception {
        var image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        component.printAll(graphics);
        graphics.dispose();
        ImageIO.write(image, "png", new File(System.getProperty("out"), name + ".png"));
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
