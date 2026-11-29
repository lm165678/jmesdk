/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.gde.materialdefinition.utils.ShaderNodeConstants;
import com.jme3.shader.Shader;
import java.awt.Point;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;

/** Keeps the literal menu separate from the graph's shared interaction code. */
final class ShaderConstantMenu {
    private ShaderConstantMenu() {
    }

    static void install(ShaderNodeDiagram diagram, JPopupMenu popup, Supplier<Point> point) {
        JMenu constants = new JMenu("Constant");
        for (Shader.ShaderType stage : List.of(Shader.ShaderType.Vertex, Shader.ShaderType.Fragment)) {
            JMenu stageMenu = new JMenu(stage == Shader.ShaderType.Vertex ? "VS" : "FS");
            for (ShaderNodeConstants.Type type : ShaderNodeConstants.Type.values()) {
                JMenuItem item = new JMenuItem(type.glsl);
                item.setToolTipText("Add a " + stageMenu.getText() + " " + type.glsl + " literal constant");
                item.addActionListener(event -> add(diagram, type, stage, point.get()));
                stageMenu.add(item);
            }
            constants.add(stageMenu);
        }
        popup.add(constants);
    }

    private static void add(ShaderNodeDiagram diagram, ShaderNodeConstants.Type type, Shader.ShaderType stage, Point point) {
        if (!(diagram.getEditorParent() instanceof MatDefEditorlElement editor)) {
            return;
        }
        try {
            var manager = editor.getAssetManager();
            String prepared = BuiltinShaderNodeAssets.prepare(manager, manager.getAssetFolder(), ShaderNodeConstants.path(type, stage));
            diagram.addNodesFromDefs(BuiltinShaderNodeAssets.loadForSelection(manager, prepared), prepared, point);
        } catch (Exception failure) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    "Could not add constant: " + failure.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
        }
    }
}
