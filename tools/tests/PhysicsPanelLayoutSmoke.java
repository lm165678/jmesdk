package com.jme3.gde.scenecomposer;

import java.awt.Component;
import java.awt.Container;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/** Exercises the actual Physics tab with long values at narrow dock widths. */
public final class PhysicsPanelLayoutSmoke {
    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof Container nested) {
                layout(nested);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.util.prefs.PreferencesFactory", MemoryPreferencesFactory.class.getName());
        SwingUtilities.invokeAndWait(() -> {
            ModelPhysicsPanel panel = new ModelPhysicsPanel();
            try {
                for (String name : new String[]{"ownerLabel", "status"}) {
                    var field = ModelPhysicsPanel.class.getDeclaredField(name);
                    field.setAccessible(true);
                    ((JLabel) field.get(panel)).setText("A very long collision owner or status message ".repeat(8));
                }
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
            JScrollPane scroll = (JScrollPane) panel.getComponent(0);
            javax.swing.JFrame frame = args.length == 0 ? null : new javax.swing.JFrame();
            try {
                if (frame != null) {
                    frame.setContentPane(panel);
                    frame.setLocation(-10000, -10000);
                    frame.setSize(300, 400);
                    frame.setVisible(true);
                }
                for (int width : new int[]{200, 280, 340, 600}) {
                    for (int height : new int[]{140, 400}) {
                        if (frame != null) {
                            var insets = frame.getInsets();
                            frame.setSize(width + insets.left + insets.right,
                                    height + insets.top + insets.bottom);
                            frame.validate();
                        } else {
                            panel.setSize(width, height);
                        }
                        for (int pass = 0; pass < 3; pass++) {
                            layout(panel);
                        }
                        Container content = (Container) scroll.getViewport().getView();
                        int available = scroll.getViewport().getExtentSize().width;
                        if (content.getWidth() != available) {
                            throw new AssertionError("Content exceeds viewport at " + width + "x" + height);
                        }
                        Container rows = (Container) content.getComponent(0);
                        for (Component cell : rows.getComponents()) {
                            if (cell.getX() < 0 || cell.getX() + cell.getWidth() > available) {
                                throw new AssertionError("Clipped field at " + width + "x" + height);
                            }
                        }
                    }
                }
            } finally {
                if (frame != null) {
                    frame.dispose();
                }
            }
        });
        System.out.println("PHYSICS_PANEL_LAYOUT_PASS");
        System.exit(0);
    }
    /** Keeps dialog preferences in memory for this test. */
    public static final class MemoryPreferencesFactory implements java.util.prefs.PreferencesFactory {
        private final java.util.prefs.Preferences root = new MemoryPreferences(null, "");
        public java.util.prefs.Preferences systemRoot() {
            return root;
        }
        public java.util.prefs.Preferences userRoot() {
            return root;
        }
    }

    private static final class MemoryPreferences extends java.util.prefs.AbstractPreferences {
        private final java.util.Map<String, String> values = new java.util.HashMap<>();
        MemoryPreferences(java.util.prefs.AbstractPreferences parent, String name) {
            super(parent, name);
        }
        protected void putSpi(String key, String value) {
            values.put(key, value);
        }
        protected String getSpi(String key) {
            return values.get(key);
        }
        protected void removeSpi(String key) {
            values.remove(key);
        }
        protected void removeNodeSpi() {
            values.clear();
        }
        protected String[] keysSpi() {
            return values.keySet().toArray(new String[0]);
        }
        protected String[] childrenNamesSpi() {
            return new String[0];
        }
        protected java.util.prefs.AbstractPreferences childSpi(String name) {
            return new MemoryPreferences(this, name);
        }
        protected void syncSpi() {
        }
        protected void flushSpi() {
        }
    }
}
