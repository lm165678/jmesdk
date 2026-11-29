/*
 *  Copyright (c) 2009-2018 jMonkeyEngine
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
package com.jme3.gde.materialdefinition.editor;

import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.assets.ProjectAssetManager;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.swing.JEditorPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Verifies source ownership and detached built-in viewing with live NetBeans documents.
 * Run with -Djava.awt.headless=false; NetBeans EditorCaret requires a desktop toolkit.
 */
public final class ShaderNodeSourceFilesTest {
    public static void main(String[] args) {
        try {
            new ShaderNodeSourceFilesTest().projectSourcesAndReadOnlySnapshots();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    @Test
    public void projectSourcesAndReadOnlySnapshots() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless(),
                "Live NetBeans editor verification requires a desktop toolkit");
        Path work = Path.of("build/shader-zoom-motion-check/source-fixtures").toAbsolutePath();
        Files.createDirectories(work);
        Path project = Files.createTempDirectory(work, "project");
        Path external = Files.createTempDirectory(work, "dependency");
        write(project, "Custom/MyNode.j3sn", "ShaderNodeDefinitions { }\n");
        write(project, "Custom/MyNode.frag", "void main() { }\n");
        write(project, "Common/MatDefs/ShaderNodes/Test/Test.j3sn", "engine node definition\n");
        write(project, "Common/MatDefs/ShaderNodes/Test/Test.frag", "engine fragment\n");
        write(project, "Shaders/ShaderNodeBuiltins/hash/Generated.j3sn", "generated node\n");
        write(project, "Shaders/ShaderNodeBuiltins/hash/Generated.frag", "generated fragment\n");
        write(external, "Dependency.frag", "external dependency\n");
        FileUtil.refreshFor(project.toFile(), external.toFile());
        FileObject root = FileUtil.toFileObject(FileUtil.normalizeFile(project.toFile()));
        ProjectAssetManager assets = new ProjectAssetManager(root);
        assets.registerLocator(external.toString(), FileLocator.class);
        var custom = ShaderNodeSourceFiles.resolve(assets, List.of("Custom/MyNode.frag", "Custom/MyNode.j3sn"));
        require(custom.editable().size() == 2 && custom.readOnly().isEmpty(), "project custom files editable");
        var builtin = ShaderNodeSourceFiles.resolve(assets, List.of("Common/MatDefs/ShaderNodes/Test/Test.frag",
                "Common/MatDefs/ShaderNodes/Test/Test.j3sn"));
        require(builtin.editable().isEmpty() && builtin.readOnly().size() == 2, "copied builtin remains readonly");
        var generated = ShaderNodeSourceFiles.resolve(assets, List.of("Shaders/ShaderNodeBuiltins/hash/Generated.frag",
                "Shaders/ShaderNodeBuiltins/hash/Generated.j3sn"));
        require(generated.editable().isEmpty() && generated.readOnly().size() == 2, "writable generated builtin readonly");
        var mixed = ShaderNodeSourceFiles.resolve(assets, List.of("Common/MatDefs/ShaderNodes/Test/Test.frag",
                "Dependency.frag", "Custom/MyNode.j3sn"));
        require(mixed.editable().size() == 1 && mixed.readOnly().size() == 2, "custom definition doesn't grant dependency writes");
        var noDefinition = ShaderNodeSourceFiles.resolve(assets, List.of("Custom/MyNode.frag"));
        require(noDefinition.editable().isEmpty(), "editable requires custom project definition");

        SwingUtilities.invokeAndWait(() -> {
            try {
                ShaderEditPanel panel = new ShaderEditPanel();
                panel.setFiles("Custom", ShaderNodePanel.NodeType.Fragment,
                        List.of(root.getFileObject("Custom/MyNode.frag"), root.getFileObject("Custom/MyNode.j3sn")),
                        Map.of("Engine/Builtin.frag", "BUILTIN_SNAPSHOT\n"));
                JEditorPane editor = find(panel, JEditorPane.class);
                require(editor.isEditable(), "custom document editable");
                var customDocument = editor.getDocument();
                customDocument.insertString(customDocument.getLength(), "// authored edit\n", null);
                var sourceUndo = panel.sourceUndoRedo();
                require(sourceUndo.canUndo(), "custom source has its own undo history");
                editor.getActionMap().get("shaderSourceUndo").actionPerformed(null);
                require(!editor.getText().contains("authored edit"), "source Ctrl+Z uses source document");
                editor.getActionMap().get("shaderSourceRedo").actionPerformed(null);
                require(editor.getText().contains("authored edit"), "source redo restores authored edit");
                JToggleButton readOnly = findTab(panel, "Builtin.frag");
                readOnly.doClick();
                require(!editor.isEditable(), "builtin pane cannot edit");
                require(!panel.sourceUndoRedo().canUndo(), "readonly snapshot has no source undo target");
                require(editor.getDocument() != customDocument, "readonly uses detached document");
                require(editor.getText().contains("BUILTIN_SNAPSHOT"), "builtin snapshot visible");
                require(customDocument.getText(0, customDocument.getLength()).contains("authored edit"), "previous live doc preserved");
                require(!customDocument.getText(0, customDocument.getLength()).contains("BUILTIN_SNAPSHOT"), "readonly must not overwrite live doc");
                editor.getDocument().insertString(editor.getDocument().getLength(), "detached-only", null);
                panel.saveCurrent();
                require(Files.readString(project.resolve("Custom/MyNode.frag")).contains("authored edit"), "custom edit saved on tab switch");
                require(!Files.readString(project.resolve("Custom/MyNode.frag")).contains("BUILTIN_SNAPSHOT"), "readonly save no-op");
                findTab(panel, "MyNode.frag").doClick();
                require(editor.isEditable() && editor.getDocument() == customDocument, "return to original project document");
                require(editor.getText().contains("authored edit"), "custom edit survives readonly roundtrip");
                require(panel.sourceUndoRedo() == sourceUndo && sourceUndo.canUndo(),
                        "source history survives readonly tab roundtrip");
                findTab(panel, "MyNode.j3sn").doClick();
                require(editor.isEditable(), "project custom J3SN definition editable");
                editor.getDocument().insertString(editor.getDocument().getLength(), "// authored definition edit\n", null);
                findTab(panel, "Builtin.frag").doClick();
                require(Files.readString(project.resolve("Custom/MyNode.j3sn")).contains("authored definition edit"),
                        "custom J3SN definition saved on readonly tab switch");
                require(!Files.readString(project.resolve("Custom/MyNode.j3sn")).contains("BUILTIN_SNAPSHOT"),
                        "readonly snapshot does not replace custom J3SN definition");
                panel.setFiles("Built-in", ShaderNodePanel.NodeType.Fragment, List.of(), generated.readOnly());
                require(!editor.isEditable(), "switch nodes to generated source readonly");
                panel.saveCurrent();
                require(Files.readString(project.resolve("Shaders/ShaderNodeBuiltins/hash/Generated.frag")).equals("generated fragment\n"), "generated source unchanged");
                editor.setCaretPosition(editor.getDocument().getLength());
                panel.disposeSourceHistory();
                require(editor.getDocument().getLength() == 0 && editor.getCaretPosition() == 0,
                        "source disposal resets caret before switching to empty document");
                require(Files.readString(project.resolve("Custom/MyNode.frag")).contains("authored edit"),
                        "disposal preserves saved source content");
                System.out.println("SHADER_NODE_SOURCE_OWNERSHIP_AND_DOCUMENT_PASS");
            } catch (Exception exception) {
                throw new RuntimeException(exception);
            }
        });
    }

    private static void write(Path root, String relative, String text) throws Exception {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static <T extends Component> T find(Container root, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof Container container) {
                T match = find(container, type);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private static JToggleButton findTab(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JToggleButton button && button.getText().equals(text)) {
                return button;
            }
            if (child instanceof Container container) {
                JToggleButton match = findTab(container, text);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
