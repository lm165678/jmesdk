package com.jme3.gde.materialdefinition.editor;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/** Per-technique declarations and local read locations. Binding names remain standard J3MD. */
final class ShaderInterpolatorState {
    static final String POSITION_ID = "builtin.position";
    static final String DEPTH_ID = "builtin.depth";
    static final List<String> TYPES = List.of("float", "vec2", "vec3", "vec4");

    record Channel(String id, String name, String type, String sourceNode, String sourcePort) {
        Channel {
            if (id == null || id.isBlank() || name == null || !name.matches("[A-Za-z_][A-Za-z0-9_]*")
                    || name.startsWith("gl_") || name.contains("__") || type == null || !TYPES.contains(type)) {
                throw new IllegalArgumentException("An interpolator needs a unique name and a float or vector type");
            }
        }
    }

    record Reader(String id, int x, int y) {
        Reader {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("An interpolator reader needs an ID");
            }
        }
    }

    record Binding(String mappingKey, String channelId, String readerId) {
        Binding {
            if (mappingKey == null || mappingKey.isBlank() || channelId == null || channelId.isBlank()
                    || readerId == null || readerId.isBlank()) {
                throw new IllegalArgumentException("An interpolator binding needs a mapping, channel and reader");
            }
        }
    }

    private final List<Channel> channels = new ArrayList<>();
    private final List<Reader> readers = new ArrayList<>();
    private final List<Binding> bindings = new ArrayList<>();
    private final Set<String> hiddenCards = new HashSet<>();

    List<Channel> channels() {
        return channels;
    }

    List<Reader> readers() {
        return readers;
    }

    List<Binding> bindings() {
        return bindings;
    }

    Set<String> hiddenCards() {
        return hiddenCards;
    }

    String encode() {
        Properties properties = new Properties();
        properties.setProperty("version", "2");
        properties.setProperty("channels", Integer.toString(channels.size()));
        properties.setProperty("readers", Integer.toString(readers.size()));
        properties.setProperty("bindings", Integer.toString(bindings.size()));
        properties.setProperty("hiddenCards", String.join(",", hiddenCards.stream().sorted().toList()));
        for (int i = 0; i < channels.size(); i++) {
            Channel channel = channels.get(i);
            String key = "channel." + i + ".";
            properties.setProperty(key + "id", channel.id());
            properties.setProperty(key + "name", channel.name());
            properties.setProperty(key + "type", channel.type());
            properties.setProperty(key + "sourceNode", orEmpty(channel.sourceNode()));
            properties.setProperty(key + "sourcePort", orEmpty(channel.sourcePort()));
        }
        for (int i = 0; i < readers.size(); i++) {
            Reader reader = readers.get(i);
            String key = "reader." + i + ".";
            properties.setProperty(key + "id", reader.id());
            properties.setProperty(key + "x", Integer.toString(reader.x()));
            properties.setProperty(key + "y", Integer.toString(reader.y()));
        }
        for (int i = 0; i < bindings.size(); i++) {
            Binding binding = bindings.get(i);
            String key = "binding." + i + ".";
            properties.setProperty(key + "mapping", binding.mappingKey());
            properties.setProperty(key + "channel", binding.channelId());
            properties.setProperty(key + "reader", binding.readerId());
        }
        try {
            StringWriter writer = new StringWriter();
            properties.store(writer, null);
            String text = writer.toString();
            return Base64.getEncoder().encodeToString(
                    text.substring(text.indexOf('\n') + 1).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Could not save interpolator layout", ex);
        }
    }

    static ShaderInterpolatorState decode(String encoded) {
        ShaderInterpolatorState state = new ShaderInterpolatorState();
        if (encoded == null || encoded.isBlank()) {
            return state;
        }
        try {
            Properties properties = new Properties();
            properties.load(new StringReader(new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8)));
            if (!"2".equals(properties.getProperty("version"))) {
                return state;
            }
            for (String hidden : properties.getProperty("hiddenCards", "").split(",")) {
                if (Set.of("VSOutput", "FSOutput", "VSGlobals", "FSGlobals").contains(hidden)) {
                    state.hiddenCards.add(hidden);
                }
            }
            Set<String> channelIds = new HashSet<>(List.of(POSITION_ID, DEPTH_ID));
            Set<String> channelNames = new HashSet<>();
            for (int i = 0, size = count(properties, "channels"); i < size; i++) {
                String key = "channel." + i + ".";
                Channel channel = new Channel(properties.getProperty(key + "id"),
                        properties.getProperty(key + "name"), properties.getProperty(key + "type"),
                        optional(properties, key + "sourceNode"), optional(properties, key + "sourcePort"));
                if (!channelIds.add(channel.id()) || !channelNames.add(channel.name())) {
                    throw new IllegalArgumentException("Duplicate or reserved interpolator");
                }
                if ((channel.sourceNode() == null) != (channel.sourcePort() == null)) {
                    throw new IllegalArgumentException("Incomplete interpolator source");
                }
                state.channels.add(channel);
            }
            Set<String> readerIds = new HashSet<>();
            for (int i = 0, size = count(properties, "readers"); i < size; i++) {
                String key = "reader." + i + ".";
                Reader reader = new Reader(properties.getProperty(key + "id"),
                        Math.max(0, Integer.parseInt(properties.getProperty(key + "x"))),
                        Math.max(0, Integer.parseInt(properties.getProperty(key + "y"))));
                if (!readerIds.add(reader.id())) {
                    throw new IllegalArgumentException("Duplicate interpolator reader");
                }
                state.readers.add(reader);
            }
            Set<Binding> seen = new HashSet<>();
            for (int i = 0, size = count(properties, "bindings"); i < size; i++) {
                String key = "binding." + i + ".";
                Binding binding = new Binding(properties.getProperty(key + "mapping"),
                        properties.getProperty(key + "channel"), properties.getProperty(key + "reader"));
                if (channelIds.contains(binding.channelId()) && readerIds.contains(binding.readerId()) && seen.add(binding)) {
                    state.bindings.add(binding);
                }
            }
            return state;
        } catch (IOException | IllegalArgumentException ex) {
            // Stale editor layout must not stop a valid J3MD from loading.
            return new ShaderInterpolatorState();
        }
    }

    private static int count(Properties properties, String key) {
        int value = Integer.parseInt(properties.getProperty(key, "0"));
        if (value < 0 || value > 10000) {
            throw new IllegalArgumentException("Invalid interpolator layout count");
        }
        return value;
    }

    private static String optional(Properties properties, String key) {
        String value = properties.getProperty(key, "");
        return value.isBlank() ? null : value;
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
