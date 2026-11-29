package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.Diagram;
import com.jme3.shader.Shader;
import java.awt.Component;
import java.awt.Point;
import java.lang.reflect.Field;
import java.util.Locale;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;

/** Locale fallback and explicit stage-global reader additions use the real graph/search classes. */
public final class ShaderEditorMessagesAndGlobalsSmoke {
    public static void main(String[] args) throws Exception {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.SIMPLIFIED_CHINESE);
            require(ShaderEditorMessages.uiLocale(Locale.SIMPLIFIED_CHINESE, "jmonkeyplatform", path -> false)
                    .equals(Locale.ENGLISH), "English SDK must not use OS Chinese");
            require(ShaderEditorMessages.uiLocale(Locale.SIMPLIFIED_CHINESE, null,
                    path -> path.endsWith("Bundle_zh_CN.properties")).equals(Locale.SIMPLIFIED_CHINESE),
                    "Installed Chinese window translations select Chinese");
            require(ShaderEditorMessages.uiLocale(Locale.SIMPLIFIED_CHINESE, "jmonkeyplatform_debug",
                    path -> path.endsWith("Bundle_jmonkeyplatform_zh_CN.properties")).equals(Locale.SIMPLIFIED_CHINESE),
                    "Parent branding locale is supported");
            require(ShaderEditorMessages.messages(Locale.ENGLISH).getString("ShaderNodeDiagram.connectionRejected")
                    .startsWith("Cannot connect"), "Explicit English cannot fall back to default Chinese");
            require(ShaderEditorMessages.messages(Locale.SIMPLIFIED_CHINESE).getString("ShaderNodeDiagram.connectionRejected")
                    .startsWith("无法连接"), "Chinese SDK retains translated warnings");
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ShaderNodeDiagram diagram = new ShaderNodeDiagram();
                    diagram.setCurrentTechniqueName("Default");
                    Field click = Diagram.class.getDeclaredField("clickLoc");
                    click.setAccessible(true);
                    click.set(diagram, new Point(210, 140));
                    Field field = Diagram.class.getDeclaredField("contextMenu");
                    field.setAccessible(true);
                    JPopupMenu originalMenu = (JPopupMenu) field.get(diagram);
                    JPopupMenu popup = new JPopupMenu();
                    for (Component component : originalMenu.getComponents()) {
                        if (component instanceof JMenuItem item) {
                            popup.add(item);
                        }
                    }
                    ShaderAddSearch search = new ShaderAddSearch(diagram, popup, () -> new Point(210, 140), () -> null);
                    for (var listener : popup.getPopupMenuListeners()) {
                        listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popup));
                    }
                    search.searchField().setText("FSGlobalReads");
                    var entries = search.visibleEntries().stream().filter(entry -> !entry.isHeader()).toList();
                    require(entries.size() == 1 && entries.getFirst().label.equals("FSGlobalReads"), "FS reader is searchable");
                    entries.getFirst().action.accept(new Point(210, 140));
                    Field fragment = ShaderNodeDiagram.class.getDeclaredField("fragmentGlobalReads");
                    fragment.setAccessible(true);
                    ShaderOutputPanel reader = (ShaderOutputPanel) fragment.get(diagram);
                    require(reader != null && reader.getLocation().equals(new Point(210, 140)), "Action adds FS reader at cursor");
                    require(reader.globalPort("color", false).stage() == Shader.ShaderType.Fragment,
                            "FS reader provides the fragment global value");
                    search.searchField().setText("PS global reads");
                    require(search.visibleEntries().stream().filter(entry -> !entry.isHeader()).count() == 1,
                            "Pixel-stage aliases find FS reader");
                    search.searchField().setText("VSGlobalReads");
                    click.set(diagram, new Point(25, 40));
                    var vertex = search.visibleEntries().stream().filter(entry -> !entry.isHeader()).findFirst().orElseThrow();
                    vertex.action.accept(new Point(25, 40));
                    Field vertexField = ShaderNodeDiagram.class.getDeclaredField("vertexGlobalReads");
                    vertexField.setAccessible(true);
                    require(((ShaderOutputPanel) vertexField.get(diagram)).globalPort("position", false).stage()
                            == Shader.ShaderType.Vertex, "VS and FS readers remain separate");
                    require(((ShaderOutputPanel) vertexField.get(diagram)).globalPort("position", false).getToolTipText()
                            .contains("clip-space"), "Global.position explains clip space");
                    search.searchField().setText("inPosition clip");
                    require(search.visibleEntries().stream().anyMatch(entry -> entry.label.equals("VSGlobalReads")),
                            "Search distinguishes Global.position from mesh-local inPosition");
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }
            });
            System.out.println("SHADER_EDITOR_UI_LOCALE_AND_GLOBAL_READER_SEARCH_PASS");
        } finally {
            Locale.setDefault(original);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
