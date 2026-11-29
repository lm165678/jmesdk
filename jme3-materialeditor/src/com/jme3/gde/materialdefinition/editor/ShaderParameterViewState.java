package com.jme3.gde.materialdefinition.editor;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Per-technique visual references; parameter declarations and wires remain in J3MD. */
final class ShaderParameterViewState {
    private final Map<String, String> references = new LinkedHashMap<>();
    private final Set<String> hidden = new LinkedHashSet<>();
    private final Map<String, String> bindings = new LinkedHashMap<>();

    Map<String, String> references() {
        return references;
    }

    Set<String> hidden() {
        return hidden;
    }

    String source(String key, String name) {
        String id = bindings.get(key);
        return name.equals(references.get(id)) ? id : null;
    }

    boolean bind(String key, String id) {
        if (id == null) {
            return bindings.remove(key) != null;
        }
        return !id.equals(bindings.put(key, id));
    }

    void removeBinding(String key) {
        bindings.remove(key);
    }

    void removeReference(String id) {
        references.remove(id);
        bindings.values().removeIf(id::equals);
    }

    String encode() {
        if (references.isEmpty() && hidden.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder("1\n");
        references.forEach((id, name) -> text.append("r\t").append(id).append('\t').append(pack(name)).append('\n'));
        hidden.forEach(name -> text.append("h\t").append(pack(name)).append('\n'));
        bindings.forEach((key, id) -> text.append("b\t").append(id).append('\t').append(pack(key)).append('\n'));
        return text.toString();
    }

    static ShaderParameterViewState decode(String encoded) {
        ShaderParameterViewState state = new ShaderParameterViewState();
        if (encoded == null || !encoded.startsWith("1\n")) {
            return state;
        }
        for (String line : encoded.substring(2).lines().toList()) {
            try {
                String[] values = line.split("\\t", -1);
                if (values.length == 2 && "h".equals(values[0])) {
                    state.hidden.add(unpack(values[1]));
                } else if (values.length == 3 && values[1].matches("[A-Za-z0-9_-]+")) {
                    if ("r".equals(values[0])) {
                        state.references.putIfAbsent(values[1], unpack(values[2]));
                    } else if ("b".equals(values[0]) && state.references.containsKey(values[1])) {
                        state.bindings.putIfAbsent(unpack(values[2]), values[1]);
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // A stale layout entry cannot prevent opening the shader graph.
            }
        }
        return state;
    }

    private static String pack(String value) {
        return Base64.getUrlEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String unpack(String value) {
        String decoded = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
        if (decoded.isBlank()) {
            throw new IllegalArgumentException("Empty material parameter reference entry");
        }
        return decoded;
    }
}
