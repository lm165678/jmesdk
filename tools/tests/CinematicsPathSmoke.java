package com.jme3.gde.cinematics;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.math.FastMath;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.scene.Node;
import com.jme3.terrain.geomipmap.TerrainQuad;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.openide.filesystems.FileObject;

/** Movie route data, projection, editor gestures and output via a native rendering context. */
final class CinematicsPathSmoke {
    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void near(Vector3f actual, Vector3f expected) {
        check(actual.distance(expected) < .001f, "Expected " + expected + " but got " + actual);
    }

    static MovieSequence.Track route(String target) {
        var track = new MovieSequence.Track("Route", MovieSequence.Kind.PATH, target, "");
        track.put(new MovieSequence.Key(0, new float[]{0}, "LINEAR"));
        track.put(new MovieSequence.Key(24, new float[]{1}, "LINEAR"));
        return track;
    }

    private static MoviePath.Point at(float x, float y, float z) {
        return new MoviePath.Point(new Vector3f(x, y, z));
    }

    static void check(Path root) throws Exception {
        var movie = new MovieSequence();
        movie.source = "scene.j3o";
        var actor = route("./0:Parent/0:Actor");
        var shot = route(MoviePath.CAMERA);
        movie.tracks.add(shot);
        movie.tracks.add(actor);
        shot.path.points.add(at(0, 8, -8));
        shot.path.points.add(at(2, 8, -8));
        shot.path.facing = MoviePath.Facing.LOOK_AT;
        shot.path.lookAt = actor.target;
        shot.path.lookHeight = 1;
        actor.path.curve = MoviePath.Curve.LINEAR;
        actor.path.points.add(at(-3, 60, 0));
        actor.path.points.add(at(-2, 90, 0));
        actor.path.points.add(at(3, 30, 0));
        actor.path.terrain = "./1:Floor";
        actor.path.clearance = .25f;

        Node scene = new Node("Fixture");
        Node parent = new Node("Parent");
        Node child = new Node("Actor");
        scene.attachChild(parent);
        parent.attachChild(child);
        parent.setLocalTranslation(2, 3, 4);
        parent.rotate(.3f, FastMath.HALF_PI, .1f);
        parent.setLocalScale(2);
        float[] heights = new float[81];
        Arrays.fill(heights, 1);
        TerrainQuad floor = new TerrainQuad("Floor", 5, 9, heights);
        floor.setLocalTranslation(0, 2, 0);
        floor.setLocalScale(1, 2, 1);
        scene.attachChild(floor);
        scene.updateGeometricState();
        Camera cam = new Camera(800, 600);
        Path saved = root.resolve("path.j3o");
        movie.save(saved);
        var loaded = MovieSequence.load(saved);
        check(movie.encode().equals(loaded.encode()), "J3O lost route options");
        try (var player = new MoviePlayback(loaded, scene, cam)) {
            for (int frame : new int[]{0, 12, 24, 45, 12, 3, 0, 24}) {
                player.seek(frame);
                float t = Math.min(1, frame / 24f);
                near(child.getWorldTranslation(), new Vector3f(-3 + 6 * t, 4.25f, 0));
                near(child.getWorldRotation().mult(Vector3f.UNIT_Z), Vector3f.UNIT_X);
                near(cam.getLocation(), new Vector3f(2 * t, 8, -8));
                near(cam.getDirection(), child.getWorldTranslation().add(0, 1, 0)
                        .subtractLocal(cam.getLocation()).normalizeLocal());
            }
        }
        actor.put(new MovieSequence.Key(0, new float[]{0}, "EASE_IN"));
        check(MoviePath.progress(actor, 12) == .25f, "Acceleration");
        actor.put(new MovieSequence.Key(0, new float[]{0}, "EASE_OUT"));
        check(MoviePath.progress(actor, 12) == .75f, "Deceleration");
        actor.put(new MovieSequence.Key(0, new float[]{0}, "SMOOTH"));
        check(MoviePath.progress(actor, 6) == .15625f, "Smooth timing");
        actor.interpolation = MovieSequence.Interpolation.STEP;
        check(MoviePath.progress(actor, 23) == 0 && MoviePath.progress(actor, 24) == 1, "Step");
        actor.path.points.clear();
        actor.path.terrain = "";
        actor.path.curve = MoviePath.Curve.BEZIER;
        actor.path.points.add(new MoviePath.Point(new Vector3f(), null, new Vector3f(0, 4, 0)));
        actor.path.points.add(new MoviePath.Point(new Vector3f(6, 0, 0), new Vector3f(0, 4, 0), null));
        var copy = MovieSequence.decode(movie.encode()).tracks.get(1);
        near(new PathSampler(copy.path, scene).position(.5f), new Vector3f(3, 3, 0));
        actor.path.curve = MoviePath.Curve.CATMULL_ROM;
        actor.path.points.add(at(6, 0, 6));
        var sampler = new PathSampler(actor.path, scene);
        near(sampler.segment(0, .5f), new Vector3f(3, 0, -.375f));
        near(sampler.position(1), new Vector3f(6, 0, 6));
        movie.tracks.add(new MovieSequence.Track("Conflict", MovieSequence.Kind.TRANSFORM, actor.target, ""));
        try {
            movie.validate();
            throw new AssertionError("Conflicting motion accepted");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("Duplicate binding"), "Unexpected validation error");
        }
        gestures(scene, cam);
        System.out.println("MOVIE_PATH_SEEK_GROUND_LOOKAT_GESTURES_PASS");
    }

    private static void gestures(Node scene, Camera cam) {
        cam.setFrustumPerspective(45, 4f / 3, .1f, 100);
        cam.setLocation(new Vector3f(0, 10, 0));
        cam.lookAtDirection(new Vector3f(0, -1, 0), Vector3f.UNIT_Z);
        cam.update();
        var path = new MoviePath();
        path.terrain = "./1:Floor";
        PathGizmo tool = new PathGizmo(new DesktopAssetManager(true), scene);
        tool.set(path, -1, 0, cam);
        tool.press(cam, 400, 300, false, false);
        MoviePath first = tool.release().changedPath();
        near(first.points.get(0).position(), new Vector3f(0, 4, 0));
        tool.press(cam, 500, 300, false, false);
        check(tool.release().changedPath().points.size() == 2, "Append");
        tool.press(cam, 400, 300, false, false);
        tool.drag(cam, 350, 350, false);
        var dragged = tool.release().changedPath();
        check(dragged.points.get(0).position().distance(first.points.get(0).position()) > .3f, "Drag");
        tool.press(cam, 410, 350, false, true);
        check(tool.release().selected() == 1 && path.points.size() == 3, "Insert after selection");
        tool.press(cam, 410, 350, true, false);
        check(tool.release().changedPath().points.size() == 2, "Remove");
        path.curve = MoviePath.Curve.BEZIER;
        tool.set(path, 0, .5f, cam);
        Vector3f grip = path.points.get(0).position().add(PathSampler.handle(path, 0, true));
        Vector3f xy = cam.getScreenCoordinates(grip);
        tool.press(cam, xy.x, xy.y, false, false);
        tool.drag(cam, xy.x, xy.y - 40, false);
        check(tool.release().changedPath().points.get(0).outgoing() != null, "Bézier handle");
        check(scene.getQuantity() == 2 && tool.overlay.getParent() == null, "Overlay isolated");
    }

    static void render(FileObject assets) throws Exception {
        var movie = new MovieSequence();
        movie.source = "scene.j3o";
        var object = route("./0:Box");
        object.path.points.add(at(-1, .6f, 0));
        object.path.points.add(at(1, .6f, 0));
        movie.tracks.add(object);
        var camera = route(MoviePath.CAMERA);
        camera.path.points.add(at(0, 0, -6));
        camera.path.points.add(at(0, 0, -5));
        movie.tracks.add(camera);
        var session = new MovieRenderSession(movie, assets, 256, 144);
        try (session) {
            session.open();
            String renderer = session.getContext().getClass().getName();
            if (session.getRenderer() instanceof com.jme3.renderer.rgi.RGIRenderer facade) {
                renderer += " " + facade.getRGI().getClass().getName();
            }
            String requested = System.getProperty("jme.sdk.previewRGI", "");
            if (!requested.isEmpty()) {
                check(renderer.toLowerCase(java.util.Locale.ROOT).contains("vulkan")
                        == requested.equalsIgnoreCase("Vulkan"), "Unexpected renderer " + renderer);
            }
            double start = center(session.render(0, true).get(60, TimeUnit.SECONDS), false);
            double end = center(session.render(24, false).get(60, TimeUnit.SECONDS), false);
            double back = center(session.render(0, false).get(60, TimeUnit.SECONDS), false);
            check(Math.abs(start - end) > 20 && Math.abs(start - back) < 1, "Visible route motion");
            System.out.println("MOVIE_PATH_NATIVE_PASS " + renderer + " center=" + start + " -> " + end + " -> " + back);
            var overlay = session.enqueue(() -> {
                var gizmo = new PathGizmo(session.getAssetManager(), session.getRootNode());
                var path = new MoviePath();
                path.points.add(at(-2, -1, 0));
                path.points.add(at(2, -1, 0));
                gizmo.set(path, 0, .25f, session.getCamera());
                var view = session.getRenderManager().createMainView("Movie test overlay", session.getCamera());
                view.setOutputFrameBuffer(session.getViewPort().getOutputFrameBuffer());
                view.setClearFlags(false, true, false);
                view.attachScene(gizmo.overlay);
                session.getStateManager().attach(gizmo);
                return gizmo;
            });
            var image = session.render(0, false).get(60, TimeUnit.SECONDS);
            overlay.get(10, TimeUnit.SECONDS);
            checkGuide(image);
            checkGuide(session.render(24, false).get(60, TimeUnit.SECONDS));
            System.out.println("MOVIE_PATH_NATIVE_OVERLAY_PASS");
        }
        session.awaitClosed();
        camera.path.facing = MoviePath.Facing.LOOK_AT;
        camera.path.lookAt = object.target;
        var follow = new MovieRenderSession(movie, assets, 256, 144);
        try (follow) {
            follow.open();
            for (int frame : new int[]{0, 12, 24, 0}) {
                double center = center(follow.render(frame, false).get(60, TimeUnit.SECONDS), true);
                check(Math.abs(center - 127.5) < 3, "Camera did not follow the moving box at " + frame);
            }
            System.out.println("MOVIE_PATH_NATIVE_LOOK_AT_PASS");
        }
        follow.awaitClosed();
    }

    private static void checkGuide(BufferedImage image) {
        int cyan = 0;
        for (int y = image.getHeight() / 2; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                if (((rgb >> 16) & 255) < 130 && ((rgb >> 8) & 255) > 170 && (rgb & 255) > 170) {
                    cyan++;
                }
            }
        }
        check(cyan >= 60, "Missing path overlay, cyan pixels=" + cyan);
    }

    private static double center(BufferedImage image, boolean tracking) {
        long sum = 0;
        long sumY = 0;
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int color = image.getRGB(x, y);
                if (((color >> 16) & 255) > 150 && ((color >> 8) & 255) < 80) {
                    sum += x;
                    sumY += y;
                    count++;
                }
            }
        }
        check(count > 100, "Visible red box");
        double y = (double) sumY / count;
        check(tracking ? Math.abs(y - 71.5) < 3 : y < 67, "Unexpected vertical position " + y);
        return (double) sum / count;
    }
}
