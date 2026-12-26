package com.jme3.gde.cinematics;

import com.jme3.math.ColorRGBA;
import com.jme3.post.Filter;
import com.jme3.post.FilterPostProcessor;
import com.jme3.renderer.ViewPort;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * Timeline automation for filters already owned by a viewport. Public scalar and color properties need matching accessors or a
 * supported HDR filter's serialized initial value and a public setter. Asset data cannot specify classes to load or arbitrary methods.
 * Bind after scene services have installed the filters. Rebind on replacement.
 * Output.FadeToBlack is an SDK output channel, independent of viewport filters.
 * It defaults to zero. A value of one hides the frame after tone mapping.
 * All access runs on the render thread, including restoration on close.
 * <pre>{@code
 * // 第一步：在场景后处理初始化后，取得电影和目标视口。
 * MovieSequence sequence = MovieSequence.load(file);
 * MoviePostProcessing post = new MoviePostProcessing(sequence, viewPort);
 * // 第二步：在每帧渲染前按电影时间采样。缺失的滤镜会列在 missing 中。
 * post.apply((int) (shot.getTime() * sequence.fps));
 * // 如需转场，在 FPP 轨道选择 Output.FadeToBlack，设置从 0 到 1 的关键帧。
 * // 预览和导出读取最终颜色时应用黑场，场景的曝光和历史缓冲保持独立。
 * // 第三步：结束、跳过或更换视口时恢复原值。
 * post.close();
 * }</pre>
 */
public final class MoviePostProcessing implements AutoCloseable {
    public record Value(String type, float initial) {
    }

    private record Property(Filter filter, Method get, Method set, int channel, float[] stored) {
        Property(Filter filter, Method get, Method set, int channel) {
            this(filter, get, set, channel, null);
        }

        Object read() {
            if (stored != null) {
                return stored[0];
            }
            try {
                return get.invoke(filter);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(get.getName(), error);
            }
        }

        float scalar(Object value) {
            if (value instanceof Boolean flag) {
                return flag ? 1 : 0;
            }
            if (value instanceof ColorRGBA color) {
                return color.getColorArray(null)[channel];
            }
            return ((Number) value).floatValue();
        }

        void write(float value) {
            Object current = read();
            if (Float.compare(scalar(current), value) == 0) {
                return;
            }
            Object next = value;
            if (current instanceof Boolean) {
                next = value >= .5f;
            } else if (current instanceof Integer) {
                next = Math.round(value);
            } else if (current instanceof ColorRGBA color) {
                float[] rgba = color.getColorArray(null);
                rgba[channel] = value;
                next = new ColorRGBA(rgba[0], rgba[1], rgba[2], rgba[3]);
            }
            try {
                set.invoke(filter, next);
                if (stored != null) {
                    stored[0] = value;
                }
            } catch (ReflectiveOperationException error) {
                throw new IllegalArgumentException(filter.getName() + "." + set.getName() + " = " + value, error);
            }
        }
    }

    private record Binding(MovieSequence.Track track, Property property, float original) {
    }

    private final Map<String, Value> values = new TreeMap<>();
    private final List<Binding> bindings = new ArrayList<>();
    private final List<String> missing = new ArrayList<>();
    private MovieSequence.Track fade;
    private int outputGain = 256;

    public MoviePostProcessing(MovieSequence sequence, ViewPort viewport) {
        Map<String, Property> properties = new HashMap<>();
        Map<String, Integer> occurrences = new HashMap<>();
        for (var processor : viewport.getProcessors()) {
            if (processor instanceof FilterPostProcessor fpp) {
                for (Filter filter : fpp.getFilterList()) {
                    String name = filter.getClass().getSimpleName();
                    int index = occurrences.merge(name, 1, Integer::sum);
                    discover(filter, name + (index == 1 ? "" : "[" + index + "]"), properties);
                }
            }
        }
        values.put("Output.FadeToBlack", new Value("float", 0));
        for (var track : sequence.tracks) {
            if (track.kind != MovieSequence.Kind.FPP || track.keys.isEmpty()) {
                continue;
            }
            String id = track.target + "." + track.parameter;
            if ("Output.FadeToBlack".equals(id)) {
                fade = track;
                continue;
            }
            Property property = properties.get(id);
            if (property == null) {
                missing.add(id);
            } else {
                bindings.add(new Binding(track, property, values.get(id).initial()));
            }
        }
    }

    private void discover(Filter filter, String name, Map<String, Property> properties) {
        discoverStored(filter, name, properties);
        for (Method get : filter.getClass().getMethods()) {
            Class<?> type = get.getReturnType();
            String prefix = type == boolean.class && get.getName().startsWith("is") ? "is" : "get";
            if (get.getParameterCount() != 0 || Modifier.isStatic(get.getModifiers())
                    || !get.getName().startsWith(prefix) || get.getName().length() == prefix.length()
                    || (type != boolean.class && type != int.class && type != float.class && type != ColorRGBA.class)) {
                continue;
            }
            String key = get.getName().substring(prefix.length());
            try {
                Method set = filter.getClass().getMethod("set" + key, type);
                if (Modifier.isStatic(set.getModifiers()) || !get.canAccess(filter) || !set.canAccess(filter)) {
                    continue;
                }
                Object value = get.invoke(filter);
                if (value == null) {
                    continue;
                }
                for (int i = 0; i < (type == ColorRGBA.class ? 4 : 1); i++) {
                    String id = name + "." + key + (type == ColorRGBA.class ? "." + "RGBA".charAt(i) : "");
                    Property p = new Property(filter, get, set, i);
                    float initial = p.scalar(value);
                    if (Float.isFinite(initial)) {
                        properties.put(id, p);
                        values.put(id, new Value(type == ColorRGBA.class ? "float" : type.getName(), initial));
                    }
                }
            } catch (ReflectiveOperationException ignored) {
                // Read-only and uninitialized properties have no writable channel.
            }
        }
    }

    // Some HDR filters publish setters and Savable properties but no getters.
    // Capture just their serialized scalars once, without accessing private fields.
    private void discoverStored(Filter filter, String name, Map<String, Property> properties) {
        switch (filter.getClass().getName()) {
            case "com.jme3.post.filters.CinematicBloomFilter",
                 "com.jme3.post.filters.ColorGradingFilter",
                 "com.jme3.post.filters.HorizonAOFilter",
                 "com.jme3.post.filters.TemporalAAFilter" -> { }
            default -> {
                return;
            }
        }
        Map<String, Float> original = new HashMap<>();
        var loader = MoviePostProcessing.class.getClassLoader();
        var capsule = (com.jme3.export.OutputCapsule) java.lang.reflect.Proxy.newProxyInstance(loader,
                new Class<?>[]{com.jme3.export.OutputCapsule.class}, (proxy, method, args) -> {
                    if (method.getName().equals("write") && args[0] instanceof Float value && Float.isFinite(value)) {
                        original.put((String) args[1], value);
                    }
                    return null;
                });
        var exporter = (com.jme3.export.JmeExporter) java.lang.reflect.Proxy.newProxyInstance(loader,
                new Class<?>[]{com.jme3.export.JmeExporter.class}, (proxy, method, args) -> capsule);
        try {
            filter.write(exporter);
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Cannot read " + name, error);
        }
        original.forEach((field, value) -> {
            String key = field.equals("knee") ? "SoftKnee" : Character.toUpperCase(field.charAt(0)) + field.substring(1);
            try {
                Method set = filter.getClass().getMethod("set" + key, float.class);
                String id = name + "." + key;
                properties.put(id, new Property(filter, null, set, 0, new float[]{value}));
                values.put(id, new Value("float", value));
            } catch (NoSuchMethodException ignored) {
                // Multi-argument controls need an explicit group binding.
            }
        });
    }

    public Map<String, Value> values() {
        return Collections.unmodifiableMap(values);
    }

    public List<String> missing() {
        return List.copyOf(missing);
    }

    /** No keys before the current frame restores the original value, even on a backward seek. */
    public void apply(int frame) {
        for (Binding b : bindings) {
            boolean step = b.property.set.getParameterTypes()[0] == boolean.class;
            b.property.write(sample(b.track, frame, b.original, step));
        }
        if (fade != null) {
            float opacity = Math.max(0f, Math.min(1f, sample(fade, frame, 0, false)));
            outputGain = Math.round(256 * (1f - opacity));
        }
    }

    private static float sample(MovieSequence.Track track, int frame, float original, boolean step) {
        var key = track.keys.floorEntry(frame);
        if (key == null) {
            return original;
        }
        float value = key.getValue().values[0];
        var next = track.keys.higherEntry(frame);
        if (!step && next != null && track.interpolation == MovieSequence.Interpolation.LINEAR
                && !"CUT".equals(next.getValue().text)) {
            float u = (float) (frame - key.getKey()) / (next.getKey() - key.getKey());
            value += (next.getValue().values[0] - value) * u;
        }
        return value;
    }

    int outputColor(int argb) {
        if (outputGain == 256) {
            return argb;
        }
        // Fixed-point products keep red and blue in separate 16-bit lanes.
        int rb = ((argb & 0xff00ff) * outputGain >>> 8) & 0xff00ff;
        int g = ((argb & 0xff00) * outputGain >>> 8) & 0xff00;
        return (argb & 0xff000000) | rb | g;
    }

    @Override
    public void close() {
        for (int i = bindings.size() - 1; i >= 0; i--) {
            Binding b = bindings.get(i);
            b.property.write(b.original);
        }
        bindings.clear();
        fade = null;
        outputGain = 256;
    }
}
