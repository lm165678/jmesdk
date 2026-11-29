package com.jme3.gde.materialdefinition.editor;

import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import java.util.List;

/** Describes editor nodes without changing their shader inputs or stored names. */
final class ShaderNodeTooltips {
    private ShaderNodeTooltips() {
    }

    static String definition(ShaderNodeDefinition definition) {
        StringBuilder text = new StringBuilder("<html><b>").append(escape(definition.getName()))
                .append("</b> (").append(definition.getType()).append(" shader)<br>");
        String documentation = definition.getDocumentation();
        if (documentation != null && !documentation.isBlank()) {
            for (String line : documentation.split("\\R")) {
                if (!line.strip().startsWith("@")) {
                    text.append(escape(line.strip())).append("<br>");
                }
            }
        }
        variables(text, ShaderEditorMessages.text("ShaderEditor.inputs"), definition.getInputs());
        variables(text, ShaderEditorMessages.text("ShaderEditor.outputs"), definition.getOutputs());
        return text.append("</html>").toString();
    }

    static String variable(ShaderNodeVariable variable, ShaderNodePanel.NodeType kind) {
        String purpose = switch (kind) {
            case MatParam -> ShaderEditorMessages.text("ShaderEditor.materialParameter");
            case Attribute -> ShaderEditorMessages.text("ShaderEditor.attribute");
            case WorldParam -> ShaderEditorMessages.text("ShaderEditor.worldParameter");
            default -> ShaderEditorMessages.text("ShaderEditor.shaderValue");
        };
        return "<html><b>" + escape(variable.getName()) + "</b><br>" + purpose
                + "<br>" + ShaderEditorMessages.text("ShaderEditor.output") + ": "
                + escape(variable.getType()) + " " + escape(variable.getName())
                + time(variable.getName(), kind) + "</html>";
    }

    static String port(String direction, String type, String name, ShaderNodeDefinition definition,
            ShaderNodePanel.NodeType kind) {
        String description = "";
        if (definition != null && definition.getDocumentation() != null) {
            String marker = "@" + direction.toLowerCase(java.util.Locale.ROOT) + " " + name;
            for (String line : definition.getDocumentation().split("\\R")) {
                String value = line.strip();
                if (value.startsWith(marker) && (value.length() == marker.length()
                        || Character.isWhitespace(value.charAt(marker.length())))) {
                    description = "<br>" + escape(value.substring(marker.length()).strip());
                    break;
                }
            }
        }
        return "<html><b>" + ShaderEditorMessages.text("ShaderEditor." + direction.toLowerCase(java.util.Locale.ROOT))
                + ": " + escape(type) + " " + escape(name)
                + "</b>" + description + time(name, kind) + "</html>";
    }

    private static String time(String name, ShaderNodePanel.NodeType kind) {
        if (kind == ShaderNodePanel.NodeType.WorldParam && "Time".equals(name)) {
            return ShaderEditorMessages.text("ShaderEditor.time");
        }
        return "";
    }

    private static void variables(StringBuilder text, String title, List<ShaderNodeVariable> variables) {
        text.append("<b>").append(title).append(":</b> ");
        if (variables.isEmpty()) {
            text.append(ShaderEditorMessages.text("ShaderEditor.none"));
        } else {
            for (int index = 0; index < variables.size(); index++) {
                if (index > 0) {
                    text.append(", ");
                }
                ShaderNodeVariable variable = variables.get(index);
                text.append(escape(variable.getType())).append(' ').append(escape(variable.getName()));
            }
        }
        text.append("<br>");
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
