/*
 *  Copyright (c) 2009-2022 jMonkeyEngine
 *  All rights reserved.
 * 
 *  Redistribution and use in source and binary forms, with or without
 *  modification, are permitted provided that the following conditions are
 *  met:
 * 
 *  * Redistributions of source code must retain the above copyright
 *    notice, this list of conditions and the following disclaimer.
 * 
 *  * Redistributions in binary form must reproduce the above copyright
 *    notice, this list of conditions and the following disclaimer in the
 *    documentation and/or other materials provided with the distribution.
 * 
 *  * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *    may be used to endorse or promote products derived from this software
 *    without specific prior written permission.
 * 
 *  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 *  "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 *  TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 *  PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 *  CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 *  EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 *  PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 *  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 *  LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 *  NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 *  SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.materialdefinition.editor.previews;

import com.jme3.gde.materials.MaterialProperty;
import com.jme3.gde.materials.multiview.widgets.MaterialWidgetListener;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.logging.Logger;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.border.EmptyBorder;

/**
 * Parameter previews use the current editor session. Promoting a value adds a
 * normal MaterialParameters default to the document, which becomes effective in
 * a newly constructed Material after saving. A material instance can override it.
 *
 * @author rickard
 */
public abstract class BasePreview extends JPanel implements MaterialWidgetListener {

    public static final String PREVIEW_VALUE = "graphPreviewValue";
    public static final String MATERIAL_DEFAULT = "graphMaterialDefault";
    private final ShaderNodeVariable output;
    protected static final Logger logger = Logger.getLogger(BasePreview.class.getName());

    public BasePreview(ShaderNodeVariable output) {
        this.output = output;
        setBorder(new EmptyBorder(0, 0, 0, 0));
        setBackground(new Color(170, 170, 170));
        ((FlowLayout) getLayout()).setVgap(0);
        JPopupMenu menu = new JPopupMenu();
        JMenuItem useDefault = new JMenuItem("Use Preview as Material Default");
        useDefault.addActionListener(e -> firePropertyChange(MATERIAL_DEFAULT, null, currentValue()));
        menu.add(useDefault);
        setComponentPopupMenu(menu);
    }

    protected void onDefaultValueChanged(String value) {
        String previous = output.getDefaultValue();
        output.setDefaultValue(value);
        firePropertyChange(PREVIEW_VALUE, previous, value);
    }

    public String parameterName() {
        return output.getName();
    }

    public String currentValue() {
        String value = output.getDefaultValue();
        return value == null ? "" : value;
    }

    /**
     * 第一步：点击参数的预览组件并调整值。
     * 第二步：在预览组件上右键选择 Use Preview as Material Default，将值写入 J3MD。
     */
    public void enablePreviewMenu() {
        inheritMenu(this);
    }

    private static void inheritMenu(JComponent parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JComponent component) {
                component.setInheritsPopupMenu(true);
                inheritMenu(component);
            }
        }
    }

    public void cleanup() {
    }

    @Override
    public void propertyChanged(MaterialProperty property) {
        onDefaultValueChanged(property.getValue());
    }

}
