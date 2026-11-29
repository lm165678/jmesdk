/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.materialdefinition.editor.previews.BasePreview;
import com.jme3.gde.materialdefinition.utils.ShaderNodeConstants.Type;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Color;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.Arrays;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JTextField;
import javax.swing.border.Border;

/** Typed literal editing; Enter/focus loss produces a single document edit. */
final class ShaderConstantValue extends BasePreview {
    private final Type type;
    private final JTextField[] fields;
    private final Consumer<String> commit;
    private String accepted;
    private final Border normalBorder;
    private boolean active = true;

    ShaderConstantValue(Type type, String expression, Consumer<String> commit) {
        super(new ShaderNodeVariable(type.glsl, "value"));
        this.type = type;
        this.commit = commit;
        accepted = expression;
        setComponentPopupMenu(null);
        String[] values = type.values(expression);
        fields = new JTextField[values.length];
        for (int i = 0; i < fields.length; i++) {
            JTextField field = new JTextField(values[i].trim(), 5);
            field.setToolTipText(type == Type.Int ? "Integer literal; Enter or focus loss commits"
                    : "Finite " + type.glsl + " literal; Enter or focus loss commits");
            field.getAccessibleContext().setAccessibleName("Constant " + type.glsl + " component " + (i + 1));
            field.addActionListener(event -> commitValue());
            field.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent event) {
                    commitValue();
                }
            });
            fields[i] = field;
            add(field);
        }
        normalBorder = fields[0].getBorder();
        setSize(getPreferredSize());
    }

    private void commitValue() {
        if (!active) {
            return;
        }
        String expression;
        try {
            expression = type.expression(Arrays.stream(fields).map(JTextField::getText).toArray(String[]::new));
        } catch (IllegalArgumentException invalid) {
            for (JTextField field : fields) {
                field.setBorder(BorderFactory.createLineBorder(new Color(190, 60, 60)));
            }
            return;
        }
        for (JTextField field : fields) {
            field.setBorder(normalBorder);
        }
        if (!expression.equals(accepted)) {
            commit.accept(expression);
            accepted = expression;
        }
    }

    @Override
    public void cleanup() {
        active = false;
    }
}
