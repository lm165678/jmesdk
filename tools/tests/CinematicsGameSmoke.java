package com.jme3.gde.cinematics;

import com.jme3.anim.AnimClip;
import com.jme3.anim.AnimComposer;
import com.jme3.anim.AnimTrack;
import com.jme3.anim.TransformTrack;
import com.jme3.anim.graph.AnimationGraph;
import com.jme3.anim.graph.AnimationGraphPlayer;
import com.jme3.app.LegacyApplication;
import com.jme3.app.state.AppStateManager;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.cinematic.MovieAppState;
import com.jme3.cinematic.PlayState;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.foliage.FoliageInteractionState;
import com.jme3.foliage.FoliageInteractorControl;
import com.jme3.foliage.FoliageMaterials;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;
import com.jme3.terrain.geomipmap.TerrainQuad;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openide.filesystems.LocalFileSystem;

/** SDK writer to game runtime, without launching the editor. Pass a scratch directory. */
public final class CinematicsGameSmoke {
    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static MovieSequence.Track route(String target) {
        var track = new MovieSequence.Track("Route", MovieSequence.Kind.PATH, target, "");
        track.put(new MovieSequence.Key(0, new float[]{0}, "LINEAR"));
        track.put(new MovieSequence.Key(24, new float[]{1}, "LINEAR"));
        return track;
    }

    private static MovieSequence.Track effect(String filter, String field, float start, float end) {
        var track = new MovieSequence.Track(field, MovieSequence.Kind.FPP, filter, field);
        track.put(new MovieSequence.Key(6, new float[]{start}, ""));
        track.put(new MovieSequence.Key(18, new float[]{end}, ""));
        return track;
    }

    private static void verifyFilters(MovieSequence movie, Camera camera, DesktopAssetManager assets) throws Exception {
        var viewport = new com.jme3.renderer.ViewPort("Shot", camera);
        var processor = new com.jme3.post.FilterPostProcessor(assets);
        var focus = new com.jme3.post.filters.DepthOfFieldFilter();
        focus.setFocusDistance(25f);
        focus.setEnabled(false);
        var fog = new com.jme3.post.filters.FogFilter();
        float previous = fog.getFogColor().r;
        processor.addFilter(focus);
        processor.addFilter(fog);
        processor.addFilter(new com.jme3.post.filters.CinematicBloomFilter());
        viewport.addProcessor(processor);
        movie.tracks.add(1, effect("DepthOfFieldFilter", "FocusDistance", 1, 9));
        movie.tracks.add(effect("DepthOfFieldFilter", "Enabled", 1, 0));
        movie.tracks.add(effect("FogFilter", "FogColor.R", .25f, .75f));
        movie.tracks.add(effect("CinematicBloomFilter", "Intensity", .05f, .15f));
        movie.tracks.add(effect("Unavailable", "Enabled", 0, 1));
        movie.tracks.add(effect("Output", "FadeToBlack", 0, 1));
        movie.width = 1920;
        movie.height = 810;
        movie.soundtrack = "Movies/Test.wav";
        var copy = MovieSequence.decode(movie.encode());
        check(copy.encode().equals(movie.encode()) && copy.height == 810, "movie extension round trip");
        check(copy.tracks.get(1).kind == MovieSequence.Kind.FPP, "track ordering");
        try (var binding = new MoviePostProcessing(copy, viewport)) {
            check(binding.missing().equals(List.of("Unavailable.Enabled")), "unsupported filter");
            binding.apply(12);
            check(binding.outputColor(0x7ffa08f0) == 0x7f7d0478, "mid-fade preserves alpha");
            check(focus.isEnabled() && focus.getFocusDistance() == 5 && fog.getFogColor().r == .5f, "focus, switch, color");
            check(Math.abs(new MoviePostProcessing(copy, viewport).values()
                    .get("CinematicBloomFilter.Intensity").initial() - .1f) < .0001f, "serialized intensity");
            binding.apply(18);
            check(binding.outputColor(0xfffdfefc) == 0xff000000, "black frame");
            check(!focus.isEnabled() && focus.getFocusDistance() == 9, "step key");
            binding.apply(2);
            check(binding.outputColor(0xff123456) == 0xff123456, "rewind fade");
            check(!focus.isEnabled() && focus.getFocusDistance() == 25, "rewind before first key");
            binding.apply(9);
        }
        check(!focus.isEnabled() && focus.getFocusDistance() == 25 && fog.getFogColor().r == previous, "restore");
        System.out.println("MOVIE_FPP_RESTORE_PASS");
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Files.createDirectories(Path.of(args[0])), "handoff-");
        var assets = new DesktopAssetManager(true);
        assets.registerLocator(root.toAbsolutePath().toString(), FileLocator.class);
        var game = new AppStateManager(new LegacyApplication());
        var camera = new Camera(256, 144);
        camera.setLocation(new Vector3f(2, 3, -8));
        Node scene = new Node("Game");
        Node actor = new Node("Actor");
        scene.attachChild(actor);
        actor.setLocalTranslation(5, 0, 0);
        actor.addControl(new FoliageInteractorControl());
        float[] heights = new float[81];
        Arrays.fill(heights, 1);
        TerrainQuad ground = new TerrainQuad("Floor", 5, 9, heights);
        ground.setLocalTranslation(0, 2, 0);
        ground.setLocalScale(1, 2, 1);
        scene.attachChild(ground);

        MovieSequence movie = new MovieSequence();
        movie.source = "scene.j3o";
        movie.frames = 48;
        var path = route("./0:Actor");
        path.path.terrain = "./1:Floor";
        path.path.clearance = .25f;
        path.path.points.add(new MoviePath.Point(new Vector3f(-3, 0, 0)));
        path.path.points.add(new MoviePath.Point(new Vector3f(3, 0, 0)));
        var shot = route(MoviePath.CAMERA);
        shot.path.points.add(new MoviePath.Point(new Vector3f(0, 8, -8)));
        shot.path.points.add(new MoviePath.Point(new Vector3f(2, 8, -8)));
        shot.path.facing = MoviePath.Facing.LOOK_AT;
        shot.path.lookAt = path.target;
        movie.tracks.add(shot);
        movie.tracks.add(path);
        verifyFilters(movie, camera, assets);
        movie.save(root.resolve("cut.j3o"));
        MovieAppState cut = MovieAppState.load(assets, "cut.j3o", scene, camera);
        game.attach(cut);
        cut.play();
        game.update(.5f);
        check(actor.getWorldTranslation().distance(new Vector3f(0, 4.25f, 0)) < .001f, "Terrain path");
        check(camera.getLocation().distance(new Vector3f(1, 8, -8)) < .001f, "Follow");
        check(camera.getDirection().dot(actor.getWorldTranslation().subtract(camera.getLocation())
                .normalizeLocal()) > .999f, "Aim");
        game.update(1.5f);
        check(cut.getPlayState() == PlayState.Stopped && actor.getLocalTranslation().x == 5
                && camera.getLocation().z == -8, "Game handoff");
        game.detach(cut);
        System.out.println("MOVIE_GAME_SAVED_PATH_PASS");

        Node hand = new Node("Hand");
        actor.attachChild(hand);
        AnimComposer composer = new AnimComposer();
        actor.addControl(composer);
        for (int i = 0; i < 2; i++) {
            AnimClip clip = new AnimClip("Pose" + i);
            clip.setTracks(new AnimTrack<?>[]{new TransformTrack(hand, new float[]{0, 1},
                    new Vector3f[]{new Vector3f(i, 0, 0), new Vector3f(i, 0, 0)}, null, null)});
            composer.addAnimClip(clip);
        }
        AnimationGraph graph = new AnimationGraph("Blend", List.of(
                new AnimationGraph.Parameter("Speed", AnimationGraph.Type.FLOAT, 0),
                new AnimationGraph.Parameter("Aim", AnimationGraph.Type.BOOLEAN, 0),
                new AnimationGraph.Parameter("Fire", AnimationGraph.Type.TRIGGER, 0)), List.of(
                new AnimationGraph.State("Blend", "Speed", List.of("Pose0", "Pose1"), new float[]{0, 1}, true, 0, 0),
                new AnimationGraph.State("Aim", "", List.of("Pose1"), new float[]{0}, true, 0, 0),
                new AnimationGraph.State("Fire", "", List.of("Pose0"), new float[]{0}, true, 0, 0)), List.of(
                new AnimationGraph.Transition("Blend", "Aim", "Aim", AnimationGraph.Operator.TRUE, 0, 0, -1),
                new AnimationGraph.Transition("Aim", "Fire", "Fire", AnimationGraph.Operator.TRIGGER, 0, 0, -1)));
        actor.setUserData(AnimationGraph.USER_DATA, graph.encode());
        movie.tracks.clear();
        var kinds = List.of(MovieSequence.Kind.FLOAT, MovieSequence.Kind.BOOLEAN, MovieSequence.Kind.TRIGGER);
        for (int i = 0; i < kinds.size(); i++) {
            var name = List.of("Speed", "Aim", "Fire").get(i);
            var track = new MovieSequence.Track(name, kinds.get(i), path.target, name);
            track.put(new MovieSequence.Key(2 * i, new float[]{i == 0 ? .5f : 1f}, ""));
            movie.tracks.add(track);
        }
        movie.save(root.resolve("graph.j3o"));
        try (var player = AnimationGraphPlayer.attach(actor)) {
            var graphCut = MovieAppState.load(assets, "graph.j3o", scene, camera);
            for (int frame : new int[]{1, 3, 5, 1}) {
                graphCut.seekFrame(frame, () -> false);
                float x = frame == 1 ? .5f : frame == 3 ? 1 : 0;
                check(Math.abs(hand.getLocalTranslation().x - x) < .001f, "Graph frame " + frame);
            }
            graphCut.stop();
            check(player == composer.getCurrentAction() && composer.isEnabled(), "Resume original graph");
        }
        System.out.println("MOVIE_GAME_LIVE_GRAPH_PASS");
        if (args.length > 1 && args[1].equals("--native")) {
            scene.detachChild(ground);
            actor.removeControl(composer);
            actor.setUserData(AnimationGraph.USER_DATA, null);
            var grass = new Geometry("Grass", new Box(.2f, .4f, .2f));
            var material = FoliageMaterials.create(assets, FoliageMaterials.Kind.GRASS);
            material.setBoolean("FoliageInteraction", true);
            grass.setMaterial(material);
            scene.attachChild(grass);
            BinaryExporter.getInstance().save(scene, root.resolve(movie.source).toFile());
            movie.tracks.clear();
            path.path.terrain = "";
            movie.tracks.add(path);
            movie.tracks.add(shot);
            LocalFileSystem fs = new LocalFileSystem();
            fs.setRootDirectory(root.toFile());
            var session = new MovieRenderSession(movie, fs.getRoot(), 256, 144);
            try (session) {
                session.open();
                for (int frame : new int[]{0, 1, 2, 10, 1, 2}) {
                    session.render(frame, frame == 0).get(60, TimeUnit.SECONDS);
                }
                var ready = session.enqueue(() -> {
                    var field = session.getStateManager().getState(FoliageInteractionState.class);
                    Geometry target = (Geometry) session.getRootNode().getChild("Grass");
                    return field != null && field.isInitialized() && field.isEnabled()
                            && target.getMaterial().getParam("FoliageContactMap") != null;
                });
                session.render(3, false).get(60, TimeUnit.SECONDS);
                check(ready.get(5, TimeUnit.SECONDS), "Missing contact map");
            }
            session.awaitClosed();
            System.out.println("MOVIE_PREVIEW_GRASS_PASS");
        }
    }
}
