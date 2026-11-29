package com.jme3.gde.materialdefinition;

import com.jme3.asset.AssetManager;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Repairs old raw-position assignments without changing node definitions or unrelated source text. */
final class ShaderNodePositionMappings {
    private record Replacement(int start, int end, String expression) {
    }

    private ShaderNodePositionMappings() {
    }

    static String repair(String source, AssetManager assets) throws IOException {
        MatDefBlock graph = new MatDefBlock(BlockLanguageParser.parse(new ByteArrayInputStream(
                source.getBytes(StandardCharsets.UTF_8))).getFirst());
        List<Integer> lines = new ArrayList<>();
        lines.add(0);
        for (int index = 0; index < source.length(); index++) {
            if (source.charAt(index) == '\n') {
                lines.add(index + 1);
            }
        }
        Map<Integer, Integer> cursors = new HashMap<>();
        Map<String, ShaderNodeDefinition> definitions = new HashMap<>();
        List<Replacement> replacements = new ArrayList<>();
        for (var technique : graph.getTechniques()) {
            for (var node : technique.getShaderNodes()) {
                if (node.getInputs() == null) {
                    continue;
                }
                for (InputMappingBlock mapping : node.getInputs()) {
                    if (!"Attr".equals(mapping.getRightNameSpace()) || !"inPosition".equals(mapping.getRightVar())
                            || mapping.getRightVarSwizzle() != null || mapping.getLeftVarSwizzle() != null) {
                        continue;
                    }
                    int line = mapping.getLineNumber() - 1;
                    if (line < 0 || line >= lines.size()) {
                        throw new IOException("Cannot locate legacy inPosition mapping");
                    }
                    int start = cursors.getOrDefault(line, lines.get(line));
                    int end = line + 1 < lines.size() ? lines.get(line + 1) : source.length();
                    var match = Pattern.compile("(?<![\\w.])" + Pattern.quote(mapping.getLeftVar())
                            + "\\s*=\\s*(Attr\\s*\\.\\s*inPosition)(?![\\w.])").matcher(source).region(start, end);
                    if (!match.find()) {
                        throw new IOException("Cannot locate legacy inPosition mapping at line " + (line + 1));
                    }
                    cursors.put(line, match.end());
                    String path = node.getDefinition().getPath();
                    String name = node.getDefinition().getName();
                    String key = path + "#" + name;
                    ShaderNodeDefinition definition = definitions.get(key);
                    if (definition == null) {
                        definition = BuiltinShaderNodeAssets.loadForSelection(assets, path).stream()
                                .filter(value -> value.getName().equals(name)).findFirst()
                                .orElseThrow(() -> new IOException("Missing shader node definition: " + name));
                        definitions.put(key, definition);
                    }
                    if (definition.getType() != Shader.ShaderType.Vertex) {
                        continue;
                    }
                    var input = definition.getInputs().stream().filter(value -> value.getName().equals(mapping.getLeftVar()))
                            .findFirst().orElse(null);
                    if (input == null || input.getMultiplicity() != null) {
                        continue;
                    }
                    // inPosition is forced to vec3 by the engine generator.
                    // Keep explicit swizzles/custom attributes and Global.position alone.
                    String expression = switch (input.getType()) {
                        case "float" -> "inPosition.x";
                        case "vec2" -> "inPosition.xy";
                        case "vec4" -> "vec4(inPosition, 1.0)";
                        default -> null;
                    };
                    if (expression != null) {
                        replacements.add(new Replacement(match.start(1), match.end(1), expression));
                    }
                }
            }
        }
        StringBuilder result = new StringBuilder(source);
        replacements.sort(Comparator.comparingInt(Replacement::start).reversed());
        for (Replacement replacement : replacements) {
            result.replace(replacement.start(), replacement.end(), "%%" + replacement.expression() + "%%");
        }
        return result.toString();
    }
}
