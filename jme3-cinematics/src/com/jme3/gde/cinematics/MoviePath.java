package com.jme3.gde.cinematics;

import com.jme3.math.Vector3f;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

/**
 * Editable world-space route. Edit on the EDT, then pass a document snapshot
 * to the render thread. A progress key is a fraction of the route length,
 * with easing on the segment leaving that key. No keys holds the first point.
 * An empty route has no effect. Removing the track restores ordinary playback.
 * <pre>{@code
 * // 第一步：创建角色路线，目标使用绑定场景中的节点路径。
 * var movie = new MovieSequence();
 * movie.source = "Scenes/Forest.j3o";
 * var walk = new MovieSequence.Track("Walk", MovieSequence.Kind.PATH, "./0:Actor", "");
 * walk.path.points.add(new MoviePath.Point(new Vector3f(1, 0, 1)));
 * walk.path.points.add(new MoviePath.Point(new Vector3f(5, 0, 6)));
 * // 第二步：可选贴地。留空保留世界高度，默认沿切线朝向。
 * walk.path.terrain = "./1:Terrain";
 * walk.put(new MovieSequence.Key(0, new float[]{0}, "SMOOTH"));
 * walk.put(new MovieSequence.Key(72, new float[]{1}, "LINEAR"));
 * // 第三步：相机轨道可以跟踪移动角色，距离关键帧独立设置。
 * var shot = new MovieSequence.Track("Follow", MovieSequence.Kind.PATH, MoviePath.CAMERA, "");
 * shot.path.points.add(new MoviePath.Point(new Vector3f(0, 4, -5)));
 * shot.path.points.add(new MoviePath.Point(new Vector3f(4, 4, 0)));
 * shot.path.facing = MoviePath.Facing.LOOK_AT;
 * shot.path.lookAt = walk.target;
 * shot.path.lookHeight = 1;
 * shot.keys.putAll(walk.keys);
 * movie.tracks.add(walk);
 * movie.tracks.add(shot);
 * // 第四步：在 EDT 生成快照，交给预览线程。源场景及其节点不变。
 * String snapshot = movie.encode();
 * }</pre>
 */
public final class MoviePath {
    public static final String CAMERA = "@camera";
    static final int MAX_POINTS = 4096;

    public enum Curve {
        LINEAR, CATMULL_ROM, BEZIER
    }

    public enum Facing {
        KEEP, TANGENT, LOOK_AT
    }

    public enum Ease {
        LINEAR, EASE_IN, EASE_OUT, SMOOTH
    }

    /** Bézier handles are offsets from the anchor. Null requests an automatic handle. */
    public record Point(Vector3f position, Vector3f incoming, Vector3f outgoing) {
        public Point(Vector3f position) {
            this(position, null, null);
        }

        public Point {
            position = Objects.requireNonNull(position).clone();
            incoming = incoming == null ? null : incoming.clone();
            outgoing = outgoing == null ? null : outgoing.clone();
        }
    }

    public final List<Point> points = new ArrayList<>();
    public Curve curve = Curve.CATMULL_ROM;
    public Facing facing = Facing.TANGENT;
    /** Empty means free 3D movement. With a terrain, Y is replaced by surface height plus clearance. */
    public String terrain = "";
    public float clearance;
    /** Scene target and vertical aim offset for camera LOOK_AT. */
    public String lookAt = "";
    public float lookHeight;
    /** Local heading correction in degrees for models authored facing away from +Z. */
    public float yaw;

    MoviePath copy() {
        MoviePath result = new MoviePath();
        result.curve = curve;
        result.facing = facing;
        result.terrain = terrain;
        result.clearance = clearance;
        result.lookAt = lookAt;
        result.lookHeight = lookHeight;
        result.yaw = yaw;
        for (Point point : points) {
            result.points.add(new Point(point.position, point.incoming, point.outgoing));
        }
        return result;
    }

    void replacePoints(MoviePath snapshot) {
        points.clear();
        points.addAll(snapshot.points);
    }

    void validate(MovieSequence.Track track) {
        if (points.size() > MAX_POINTS || curve == null || facing == null
                || !Float.isFinite(clearance) || !Float.isFinite(lookHeight) || !Float.isFinite(yaw)) {
            throw new IllegalArgumentException("Invalid path options or more than " + MAX_POINTS + " points");
        }
        boolean camera = CAMERA.equals(track.target);
        if ((!camera && !scenePath(track.target)) || !track.parameter.isEmpty()
                || (facing == Facing.LOOK_AT && (!camera || !scenePath(lookAt)))) {
            throw new IllegalArgumentException("Select a path target and a valid camera look-at node");
        }
        if (!terrain.isEmpty() && (!scenePath(terrain) || terrain.equals(track.target)
                || terrain.startsWith(track.target + "/"))) {
            throw new IllegalArgumentException("Choose terrain outside the moving object's hierarchy");
        }
        for (Point p : points) {
            if (!Vector3f.isValidVector(p.position) || (p.incoming != null && !Vector3f.isValidVector(p.incoming))
                    || (p.outgoing != null && !Vector3f.isValidVector(p.outgoing))) {
                throw new IllegalArgumentException("Path coordinates must be finite");
            }
        }
    }

    private static boolean scenePath(String path) {
        return path.equals(".") || path.startsWith("./");
    }

    static void validateKey(MovieSequence.Key key) {
        if (key.values[0] < 0 || key.values[0] > 1) {
            throw new IllegalArgumentException("Path progress must be between 0 and 100%");
        }
        easing(key);
    }

    static Ease easing(MovieSequence.Key key) {
        return key.text.isEmpty() ? Ease.LINEAR : Ease.valueOf(key.text);
    }

    static float progress(MovieSequence.Track track, int frame) {
        var entry = track.keys.floorEntry(frame);
        if (entry == null) {
            return 0;
        }
        var key = entry.getValue();
        var next = track.keys.higherEntry(frame);
        if (next == null || track.interpolation == MovieSequence.Interpolation.STEP) {
            return key.values[0];
        }
        float u = (float) (frame - key.frame) / (next.getKey() - key.frame);
        float weight = switch (easing(key)) {
            case LINEAR -> u;
            case EASE_IN -> u * u;
            case EASE_OUT -> u * (2 - u);
            case SMOOTH -> u * u * (3 - 2 * u);
        };
        return key.values[0] + weight * (next.getValue().values[0] - key.values[0]);
    }

    void write(Properties props, String prefix) {
        props.setProperty(prefix + "curve", curve.name());
        props.setProperty(prefix + "facing", facing.name());
        props.setProperty(prefix + "terrain", terrain);
        props.setProperty(prefix + "clearance", Float.toString(clearance));
        props.setProperty(prefix + "lookAt", lookAt);
        props.setProperty(prefix + "lookHeight", Float.toString(lookHeight));
        props.setProperty(prefix + "yaw", Float.toString(yaw));
        props.setProperty(prefix + "count", Integer.toString(points.size()));
        for (int i = 0; i < points.size(); i++) {
            Point point = points.get(i);
            props.setProperty(prefix + i, vector(point.position) + "|" + vector(point.incoming) + "|" + vector(point.outgoing));
        }
    }

    void read(Properties props, String prefix) {
        curve = Curve.valueOf(props.getProperty(prefix + "curve"));
        facing = Facing.valueOf(props.getProperty(prefix + "facing"));
        terrain = props.getProperty(prefix + "terrain", "");
        clearance = Float.parseFloat(props.getProperty(prefix + "clearance", "0"));
        lookAt = props.getProperty(prefix + "lookAt", "");
        lookHeight = Float.parseFloat(props.getProperty(prefix + "lookHeight", "0"));
        yaw = Float.parseFloat(props.getProperty(prefix + "yaw", "0"));
        int count = Integer.parseInt(props.getProperty(prefix + "count"));
        if (count < 0 || count > MAX_POINTS) {
            throw new IllegalArgumentException("Invalid path point count");
        }
        for (int i = 0; i < count; i++) {
            String[] fields = props.getProperty(prefix + i).split("[|]", -1);
            if (fields.length != 3) {
                throw new IllegalArgumentException("Invalid path anchor");
            }
            points.add(new Point(parse(fields[0]), parse(fields[1]), parse(fields[2])));
        }
    }

    private static String vector(Vector3f value) {
        return value == null ? "" : value.x + "," + value.y + "," + value.z;
    }

    private static Vector3f parse(String text) {
        if (text.isEmpty()) {
            return null;
        }
        String[] xyz = text.split(",", -1);
        if (xyz.length != 3) {
            throw new IllegalArgumentException("Invalid vector");
        }
        return new Vector3f(Float.parseFloat(xyz[0]), Float.parseFloat(xyz[1]), Float.parseFloat(xyz[2]));
    }
}
