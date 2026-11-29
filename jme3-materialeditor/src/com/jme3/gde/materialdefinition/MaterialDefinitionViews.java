/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.materialdefinition;

import com.jme3.util.blockparser.BlockLanguageParser;
import com.jme3.util.blockparser.Statement;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.swing.text.StyledDocument;
import org.netbeans.core.api.multiview.MultiViews;
import org.openide.cookies.EditorCookie;
import org.openide.nodes.CookieSet;
import org.openide.text.CloneableEditorSupport;
import org.openide.text.DataEditorSupport;

/**
 * Selects the available editor views without changing the file/document MIME.
 * Code-only definitions retain Text, Shader and platform History; definitions
 * containing any shader-node stage retain the graphical Editor as well.
 * Empty or malformed definitions conservatively retain the graphical Editor.
 * <p>第一步：新建 Code Based 模板，或打开只引用顶点／片元着色器的 J3MD。
 * 编辑窗口只显示 Text、Shader 和平台 History，不显示节点 Editor。
 * 第二步：使用 Shader Nodes 模板时，节点 Editor 保持原来的行为。
 * 第三步：手动改变文件的着色方式后，关闭所有该文件窗口并重开，重新判断视图。
 * 同一文件只要任一 Technique 包含 ShaderNodes（包括空节点块），就保留 Editor。</p>
 * View creation remains on the normal NetBeans editor lifecycle/EDT and uses
 * the standard DataEditorSupport for saving, undo, cloning and document MIME.
 */
public final class MaterialDefinitionViews {
    public static final String MATERIAL_MIME = "text/jme-materialdefinition";
    public static final String CODE_VIEW_MIME = "text/jme-materialdefinition-code-view";

    private MaterialDefinitionViews() {
    }

    static void register(MatDefDataObject data, CookieSet cookies) {
        cookies.add((org.openide.nodes.Node.Cookie) DataEditorSupport.create(data, data.getPrimaryEntry(), cookies, () ->
                (CloneableEditorSupport.Pane) MultiViews.createCloneableMultiView(editorMime(data), data)));
    }

    static String editorMime(MatDefDataObject data) {
        try {
            EditorCookie editor = data.getLookup().lookup(EditorCookie.class);
            StyledDocument document = editor == null ? null : editor.getDocument();
            String text = document == null ? data.getPrimaryFile().asText(StandardCharsets.UTF_8.name())
                    : document.getText(0, document.getLength());
            return codeOnly(text) ? CODE_VIEW_MIME : MATERIAL_MIME;
        } catch (IOException | javax.swing.text.BadLocationException invalid) {
            return MATERIAL_MIME;
        }
    }

    static boolean codeOnly(String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                int newline = text.indexOf('\n', i + 2);
                i = newline < 0 ? text.length() : newline;
            } else if (c == '{') {
                depth++;
            } else if (c == '}' && --depth < 0) {
                return false;
            }
        }
        if (depth != 0) {
            return false;
        }
        try {
            List<Statement> roots = BlockLanguageParser.parse(new ByteArrayInputStream((text + "\n").getBytes(StandardCharsets.UTF_8)));
            if (roots.size() != 1 || !roots.getFirst().getLine().startsWith("MaterialDef ")) {
                return false;
            }
            boolean[] stages = new boolean[2];
            inspect(roots.getFirst().getContents(), stages);
            return stages[0] && !stages[1];
        } catch (IOException | RuntimeException invalid) {
            return false;
        }
    }

    private static void inspect(List<Statement> statements, boolean[] stages) {
        if (statements == null) {
            return;
        }
        for (Statement statement : statements) {
            String line = statement.getLine().trim();
            if (line.equals("VertexShaderNodes") || line.equals("FragmentShaderNodes")) {
                stages[1] = true;
            } else if (line.startsWith("VertexShader ") || line.startsWith("FragmentShader ")) {
                stages[0] = true;
            }
            inspect(statement.getContents(), stages);
        }
    }
}
