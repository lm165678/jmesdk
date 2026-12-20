package com.jme3.gde.scenecomposer;

import com.formdev.flatlaf.FlatDarkLaf;
import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.netbeans.core.windows.view.ui.NbSheet;
import org.openide.explorer.propertysheet.PropertySheet;
import org.openide.windows.TopComponent;

/** Exercise the actual NetBeans Properties host and mouse hit target without launching the SDK. */
public final class ModelDetailScrollSmoke {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            FlatDarkLaf.setup();
            host = new NbSheet(true);
            sheet = (PropertySheet) host.getComponent(0);
            sheet.setDescriptionAreaVisible(true);
            check(splitCount(sheet) == 1, "Expected NetBeans description divider before embedding");
            try {
                sheet.setNodes(new org.openide.nodes.Node[]{new org.openide.nodes.BeanNode<>(
                        new com.jme3.math.Vector3f(1, 2, 3))});
            } catch (java.beans.IntrospectionException failure) {
                throw new AssertionError(failure);
            }
        });
        // PropertySheet populates its table asynchronously.
        Thread.sleep(500);
        SwingUtilities.invokeAndWait(() -> {
            try {
                verify();
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
        System.out.println("MODEL_DETAIL_SCROLL_PASS");
    }

    private static NbSheet host;
    private static PropertySheet sheet;

    private static void verify() throws Exception {
        var panel = new ModelDetailTopComponent();
        var scroll = (JScrollPane) panel.getComponent(0);
        var view = (JPanel) scroll.getViewport().getView();
        var tabs = (JTabbedPane) field(panel, "tabs");
        var bake = (JButton) field(panel, "bake");
        var cancel = (JButton) field(panel, "cancel");
        var install = ModelDetailTopComponent.class.getDeclaredMethod("installPropertiesSplit", TopComponent.class);
        install.setAccessible(true);
        install.invoke(panel, host);
        var show = ModelDetailTopComponent.class.getDeclaredMethod("showContext", String.class);
        show.setAccessible(true);
        show.invoke(panel, "model");
        var split = (JSplitPane) host.getComponent(0);
        var lower = (JComponent) split.getBottomComponent();
        System.out.println("FlatLaf scale " + com.formdev.flatlaf.util.UIScale.getUserScaleFactor());
        host.setSize(348, 660);
        layout(host);
        layout(host);
        check(splitCount(host) == 1, "Expected one visible divider, found " + splitCount(host));
        check(split.getTopComponent().getHeight() > 200 && lower.getHeight() > 200, "Initial split");
        int start = lower.getY();
        int tableHeight = sheet.getHeight();
        int viewHeight = scroll.getViewport().getHeight();
        drag(host, split, 190);
        check(lower.getY() == start + 190 && sheet.getHeight() == tableHeight + 190
                && scroll.getViewport().getHeight() == viewHeight - 190, "Downward mouse drag");
        if (System.getProperty("out") != null) {
            capture(host, "drag-down");
        }
        show.invoke(panel, "none");
        layout(host);
        show.invoke(panel, "model");
        layout(host);
        check(lower.getY() == start + 190, "Changed split after restoring model actions");
        drag(host, split, -250);
        check(lower.getY() == start - 60 && sheet.getHeight() == tableHeight - 60
                && scroll.getViewport().getHeight() == viewHeight + 60, "Upward mouse drag");
        if (System.getProperty("out") != null) {
            capture(host, "drag-up");
        }
        for (int width : new int[]{220, 280, 380, 640}) {
            host.setSize(width, 960);
            layout(host);
            for (int height : new int[]{96, 120, 250, 460, 800}) {
                // FlatLaf scales the physical divider independently of JSplitPane.getDividerSize().
                split.setDividerLocation(split.getHeight() - split.getInsets().bottom - height - dividerHeight(split));
                for (int page = 0; page < tabs.getTabCount(); page++) {
                    tabs.setSelectedIndex(page);
                    for (int pass = 0; pass < 4; pass++) {
                        layout(host);
                    }
                    var port = scroll.getViewport();
                    Rectangle visible = port.getViewRect();
                    var active = (JComponent) tabs.getSelectedComponent();
                    String context = width + "x" + height + " " + tabs.getTitleAt(page);
                    check(view.getWidth() == visible.width && !scroll.getHorizontalScrollBar().isVisible(),
                            context + " width " + view.getSize() + " " + visible);
                    check(lower.getHeight() == height,
                            context + " split " + lower.getBounds());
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

    private static int splitCount(Container root) {
        int count = root instanceof JSplitPane ? 1 : 0;
        for (Component child : root.getComponents()) {
            if (child instanceof Container nested && nested.isVisible()) {
                count += splitCount(nested);
            }
        }
        return count;
    }

    private static int dividerHeight(JSplitPane split) {
        Component top = split.getTopComponent();
        return split.getBottomComponent().getY() - top.getY() - top.getHeight();
    }

    private static void drag(Container host, JSplitPane split, int delta) {
        int x = host.getWidth() / 2;
        int y = split.getBottomComponent().getY() - dividerHeight(split) / 2;
        Component grip = SwingUtilities.getDeepestComponentAt(host, x, y);
        check(grip != null && grip.getParent() == split, "Hit wrong component " + grip);
        int initial = split.getBottomComponent().getY();
        for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_RELEASED}) {
            int target = id == MouseEvent.MOUSE_PRESSED ? y : y + delta;
            Point p = SwingUtilities.convertPoint(host, x, target, grip);
            int mask = id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK;
            grip.dispatchEvent(new MouseEvent(grip, id, System.currentTimeMillis(), mask, p.x, p.y,
                    x, target, 1, false, id == MouseEvent.MOUSE_DRAGGED ? 0 : 1));
            layout(host);
            layout(host);
            if (id == MouseEvent.MOUSE_DRAGGED) {
                check(split.getBottomComponent().getY() == initial + delta, "No live resize");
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
