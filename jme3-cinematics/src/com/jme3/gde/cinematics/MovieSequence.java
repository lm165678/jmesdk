package com.jme3.gde.cinematics;

import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.scene.Node;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Frame-addressed movie document stored as portable String data in an ordinary J3O.
 * No SDK Savable classes are required to inspect the saved document.
 * <pre>
 * 第一步：设置 source 为项目内场景路径，fps 为输出帧率。
 * 第二步：轨道使用稳定节点路径，关键帧以整数帧编号保存。
 * 第三步：save 保存独立序列；load 不会修改引用场景。
 * </pre>
 * A document is edited on EDT or owned by one worker, never concurrently.
 * Render workers receive an encode/decode snapshot. New documents default to
 * 24 FPS / 240 frames; keys outside the new range prevent shrinking the range.
 * An empty track contributes nothing, and a populated track holds its last key.
 * <pre>{@code
 * // 第一步：创建独立电影文档，引用已经保存的场景。
 * MovieSequence movie = new MovieSequence();
 * movie.source = "Scenes/Example.j3o";
 * // 第二步：建立根节点变换轨道，0 帧为原点，24 帧移动两米。
 * Track move = new Track("Move", Kind.TRANSFORM, ".", "");
 * move.put(new Key(0, new float[] {0,0,0, 0,0,0,1, 1,1,1}, ""));
 * move.put(new Key(24, new float[] {2,0,0, 0,0,0,1, 1,1,1}, ""));
 * movie.tracks.add(move);
 * // 第三步：在工作线程保存独立文件；请勿使用源场景的文件名。
 * movie.save(Path.of("MovieSequence.j3o"));
 * MovieSequence restored = MovieSequence.load(Path.of("MovieSequence.j3o"));
 * // 第四步：删除轨道或不播放序列即可恢复源场景；源文件始终不被编辑器修改。
 * }</pre>
 */
public final class MovieSequence {

    public static final String DATA = "jme.movie.sequence.v1";

    public enum Kind {

        CAMERA,
        TRANSFORM,
        FLOAT,
        BOOLEAN,
        TRIGGER,
        CLIP,
        /** World-space waypoints and time keys with normalized distance. See {@link MoviePath}. */
        PATH,
        /** SDK viewport filter property. The core v1 player ignores this extension. */
        FPP
    }

    public enum Interpolation {

        LINEAR, STEP
    }

    public String source = "";

    /** Output aspect and optional project-relative PCM WAV for SDK preview. */
    public int width = 1920;
    public int height = 1080;
    public String soundtrack = "";

    public int fps = 24;

    public int frames = 240;

    public final List<Track> tracks = new ArrayList<>();

    public static final class Key {

        public final int frame;

        public final float[] values;

        public final String text;

        public Key(int frame, float[] values, String text) {
            this.frame = frame;
            this.values = values.clone();
            this.text = Objects.requireNonNull(text);
        }
    }

    public static final class Track {

        public String name;

        public final Kind kind;

        public final String target;

        public final String parameter;

        /** Only present on a PATH track. Geometry is independent of the progress keys. */
        public final MoviePath path;

        public Interpolation interpolation = Interpolation.LINEAR;

        public final NavigableMap<Integer, Key> keys = new TreeMap<>();

        public Track(String name, Kind kind, String target, String parameter) {
            this.name = name;
            this.kind = Objects.requireNonNull(kind);
            this.path = kind == Kind.PATH ? new MoviePath() : null;
            this.target = Objects.requireNonNull(target);
            this.parameter = Objects.requireNonNull(parameter);
        }

        public void put(Key key) {
            keys.put(key.frame, key);
        }
    }

    public void validate() {
        if (width < 16 || height < 16 || width > 8192 || height > 8192 || (long) width * height > 33554432) {
            throw new IllegalArgumentException("Invalid movie resolution");
        }
        if (!soundtrack.isEmpty() && (!soundtrack.toLowerCase(Locale.ROOT).endsWith(".wav")
                || soundtrack.contains(":") || soundtrack.startsWith("/") || soundtrack.contains("\\")
                || Arrays.asList(soundtrack.split("/")).contains(".."))) {
            throw new IllegalArgumentException("Use a project-relative WAV asset");
        }
        if (source.isBlank() || fps < 1 || fps > 240 || frames < 1 || frames > 10000000 || tracks.size() > 256) {
            throw new IllegalArgumentException("Choose a source scene, FPS 1..240 and a valid frame count.");
        }
        Set<String> bindings = new HashSet<>();
        for (Track track : tracks) {
            if (track.name == null || track.name.isBlank() || track.keys.size() > 100000) {
                throw new IllegalArgumentException("Invalid track name or too many keys");
            }
            if ((track.kind == Kind.FLOAT || track.kind == Kind.BOOLEAN || track.kind == Kind.TRIGGER)
                    && track.parameter.isBlank()) {
                throw new IllegalArgumentException("Choose an existing animation graph parameter");
            }
            if (track.path != null) {
                track.path.validate(track);
            }
            if (track.kind == Kind.FPP && (track.target.isBlank() || track.parameter.isBlank())) {
                throw new IllegalArgumentException("Choose a filter and property");
            }
            String binding = switch (track.kind) {
                case CAMERA -> "CAMERA";
                case TRANSFORM, PATH -> "POSITION:" + track.target;
                default -> track.kind + ":" + track.target + ":" + track.parameter;
            };
            if (!bindings.add(binding)) {
                throw new IllegalArgumentException("Duplicate binding: " + binding);
            }
            for (Key key : track.keys.values()) {
                int count = track.kind == Kind.CAMERA ? 11 : track.kind == Kind.TRANSFORM ? 10 : track.kind == Kind.CLIP ? 2 : 1;
                if (key.frame < 0 || key.frame >= frames || key.values.length != count) {
                    throw new IllegalArgumentException("Invalid key frame or value count: " + track.name);
                }
                for (float value : key.values) {
                    if (!Float.isFinite(value)) {
                        throw new IllegalArgumentException("Non-finite key: " + track.name);
                    }
                }
                if (track.path != null) {
                    MoviePath.validateKey(key);
                }
                if ((track.kind == Kind.CAMERA || track.kind == Kind.TRANSFORM) && key.values[3] * key.values[3] + key.values[4] * key.values[4] + key.values[5] * key.values[5] + key.values[6] * key.values[6] < 0.000001f) {
                    throw new IllegalArgumentException("Quaternion must be nonzero");
                }
                if (track.kind == Kind.CAMERA && (key.values[10] <= 0 || key.values[10] >= 179)) {
                    throw new IllegalArgumentException("Camera FOV must be between 0 and 179");
                }
                if (track.kind == Kind.CAMERA && (key.values[7] <= 0 || key.values[8] <= key.values[7])) {
                    throw new IllegalArgumentException("Camera clipping requires 0 < near < far");
                }
                if (track.kind == Kind.CLIP && (key.text.isBlank() || key.values[0] < 0 || key.values[1] < 0)) {
                    throw new IllegalArgumentException("Clip requires a name, nonnegative offset and speed");
                }
                if (track.kind == Kind.BOOLEAN && key.values[0] != 0 && key.values[0] != 1) {
                    throw new IllegalArgumentException("Boolean value must be 0 or 1");
                }
            }
        }
        for (Track track : tracks) {
            if (track.kind == Kind.CLIP && tracks.stream().anyMatch(other -> other.target.equals(track.target) && (other.kind == Kind.FLOAT || other.kind == Kind.BOOLEAN || other.kind == Kind.TRIGGER))) {
                throw new IllegalArgumentException("Use either a clip track or graph parameter tracks on the same Composer");
            }
        }
    }

    public String encode() {
        validate();
        Properties properties = new Properties();
        properties.setProperty("version", "1");
        properties.setProperty("width", Integer.toString(width));
        properties.setProperty("height", Integer.toString(height));
        properties.setProperty("soundtrack", soundtrack);
        properties.setProperty("source", source);
        properties.setProperty("fps", Integer.toString(fps));
        properties.setProperty("frames", Integer.toString(frames));
        // Keep the core v1 track array contiguous. Preserve editor ordering separately.
        int base = 0;
        int post = 0;
        for (int i = 0; i < tracks.size(); i++) {
            Track track = tracks.get(i);
            String prefix;
            if (track.kind == Kind.FPP) {
                prefix = "post." + post++ + ".";
                properties.setProperty(prefix + "index", Integer.toString(i));
            } else {
                prefix = "track." + base++ + ".";
            }
            properties.setProperty(prefix + "name", track.name);
            properties.setProperty(prefix + "kind", track.kind.name());
            properties.setProperty(prefix + "target", track.target);
            properties.setProperty(prefix + "parameter", track.parameter);
            properties.setProperty(prefix + "interpolation", track.interpolation.name());
            if (track.path != null) {
                track.path.write(properties, prefix + "path.");
            }
            properties.setProperty(prefix + "keys", Integer.toString(track.keys.size()));
            int j = 0;
            for (Key key : track.keys.values()) {
                String field = prefix + "key." + j++ + ".";
                properties.setProperty(field + "frame", Integer.toString(key.frame));
                properties.setProperty(field + "text", key.text);
                StringJoiner values = new StringJoiner(",");
                for (float value : key.values) {
                    values.add(Float.toString(value));
                }
                properties.setProperty(field + "values", values.toString());
            }
        }
        properties.setProperty("tracks", Integer.toString(base));
        if (post > 0) {
            properties.setProperty("postTracks", Integer.toString(post));
        }
        StringWriter writer = new StringWriter();
        try {
            properties.store(writer, null);
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
        return writer.toString().replaceAll("(?m)^#.*\\r?\\n", "");
    }

    public static MovieSequence decode(String text) throws IOException {
        Properties properties = new Properties();
        properties.load(new StringReader(text));
        try {
            if (!"1".equals(properties.getProperty("version"))) {
                throw new IllegalArgumentException("Unsupported movie sequence version");
            }
            MovieSequence result = new MovieSequence();
            result.source = properties.getProperty("source", "");
            result.width = Integer.parseInt(properties.getProperty("width", "1920"));
            result.height = Integer.parseInt(properties.getProperty("height", "1080"));
            result.soundtrack = properties.getProperty("soundtrack", "");
            result.fps = Integer.parseInt(properties.getProperty("fps"));
            result.frames = Integer.parseInt(properties.getProperty("frames"));
            int count = count(properties, "tracks", 256);
            int post = properties.containsKey("postTracks") ? count(properties, "postTracks", 256 - count) : 0;
            for (int i = 0; i < count + post; i++) {
                String prefix = i < count ? "track." + i + "." : "post." + (i - count) + ".";
                Track track = new Track(properties.getProperty(prefix + "name"), Kind.valueOf(properties.getProperty(prefix + "kind")), properties.getProperty(prefix + "target"), properties.getProperty(prefix + "parameter"));
                track.interpolation = Interpolation.valueOf(properties.getProperty(prefix + "interpolation"));
                if (track.path != null) {
                    track.path.read(properties, prefix + "path.");
                }
                int keys = count(properties, prefix + "keys", 100000);
                for (int j = 0; j < keys; j++) {
                    String field = prefix + "key." + j + ".";
                    String[] values = properties.getProperty(field + "values").split(",");
                    float[] parsed = new float[values.length];
                    for (int k = 0; k < values.length; k++) {
                        parsed[k] = Float.parseFloat(values[k]);
                    }
                    Key key = new Key(Integer.parseInt(properties.getProperty(field + "frame")), parsed, properties.getProperty(field + "text"));
                    if (track.keys.put(key.frame, key) != null) {
                        throw new IllegalArgumentException("Duplicate key frame");
                    }
                }
                if ((i >= count) != (track.kind == Kind.FPP)) {
                    throw new IllegalArgumentException("Wrong movie track section");
                }
                int index = i < count ? i : count(properties, prefix + "index", i);
                result.tracks.add(index, track);
            }
            result.validate();
            return result;
        } catch (RuntimeException error) {
            throw new IOException("Invalid movie sequence: " + error.getMessage(), error);
        }
    }

    private static int count(Properties properties, String key, int maximum) {
        int value = Integer.parseInt(properties.getProperty(key));
        if (value < 0 || value > maximum) {
            throw new IllegalArgumentException("Invalid count " + key);
        }
        return value;
    }

    /**
     * Atomic replacement; an unsupported atomic move is reported, preserving the previous file.
     */
    public void save(Path destination) throws IOException {
        Node document = new Node("Movie Sequence");
        document.setUserData(DATA, encode());
        Path path = destination.toAbsolutePath();
        Path temporary = Files.createTempFile(path.getParent(), ".movie-", ".j3o");
        try {
            BinaryExporter.getInstance().save(document, temporary.toFile());
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static MovieSequence load(Path path) throws IOException {
        Object asset = BinaryImporter.getInstance().load(path.toFile());
        if (!(asset instanceof Node)) {
            throw new IOException("Not a movie document");
        }
        String text = ((Node) asset).getUserData(DATA);
        if (text == null) {
            throw new IOException("J3O has no movie sequence");
        }
        return decode(text);
    }
}
