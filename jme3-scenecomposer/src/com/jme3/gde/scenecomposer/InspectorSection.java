/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.scenecomposer;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

/** A Scene Detail fold. Its frame indents both fields and nested folds by the same amount. */
final class InspectorSection extends JPanel {
    InspectorSection(String title, JComponent contents) {
        this(title, contents, false, title);
    }

    InspectorSection(String title, JComponent contents, boolean expanded) {
        this(title, contents, expanded, title);
    }

    InspectorSection(String title, JComponent contents, boolean expanded, String tooltip) {
        super(new BorderLayout());
        setBorder(BorderFactory.createEmptyBorder(3, 0, 0, 0));
        JToggleButton header = new JToggleButton(title, expanded) {
            @Override
            public void updateUI() {
                super.updateUI();
                setIcon(UIManager.getIcon("Tree.collapsedIcon"));
                setSelectedIcon(UIManager.getIcon("Tree.expandedIcon"));
            }
        };
        header.setHorizontalAlignment(SwingConstants.LEADING);
        header.setMargin(new Insets(3, 7, 3, 7));
        header.setToolTipText(tooltip);
        header.setFocusable(false);
        JPanel body = new Body();
        body.add(contents, BorderLayout.CENTER);
        body.setVisible(expanded);
        header.addActionListener(event -> {
            body.setVisible(header.isSelected());
            revalidate();
            repaint();
        });
        add(header, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);
    }

    // GridBagLayout uses minimum heights in a narrow dock. Recalculate them
    // when nested folds, the spawn palette or the active AA controls change.
    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, getPreferredSize().height);
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    private static final class Body extends JPanel {
        Body() {
            super(new BorderLayout());
        }

        @Override
        public void updateUI() {
            super.updateUI();
            Color line = UIManager.getColor("Component.borderColor");
            if (line == null) {
                line = UIManager.getColor("Separator.foreground");
            }
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(line != null ? line : Color.GRAY),
                    BorderFactory.createEmptyBorder(4, 12, 4, 4)));
        }
    }
}
