package com.jme3.gde.cinematics;
import com.jme3.anim.*;
import com.jme3.anim.graph.*;
import com.jme3.asset.*;
import com.jme3.export.binary.*;
import com.jme3.material.*;
import com.jme3.math.*;
import com.jme3.renderer.*;
import com.jme3.scene.*;
import com.jme3.scene.shape.Box;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import javax.imageio.ImageIO;
import org.openide.filesystems.*;
/** Isolated document/evaluation/native-output checks; does not build or launch SDK. */
public final class CinematicsSmoke {
    private static void require(boolean value,String message) {
        if(!value) {
            throw new AssertionError(message);
        }
    }

    private static MovieSequence sequence() {
        MovieSequence result=new MovieSequence();
        result.source="scene.j3o";
        result.fps=24;
        result.frames=8;
        return result;
    }

    private static MovieSequence.Track transform(String target) {
        MovieSequence.Track track=new MovieSequence.Track("Move",MovieSequence.Kind.TRANSFORM,target,"");
        track.put(new MovieSequence.Key(0,new float[]{
            0,0,0,0,0,0,1,1,1,1
        },""));
        track.put(new MovieSequence.Key(6,new float[]{
            1,0,0,0,0,0,1,1,1,1
        },""));
        return track;
    }

    public static void main(String[] args) throws Exception {
        Path work=Path.of(args[0]);
        Files.createDirectories(work);
        MovieSequence movie=sequence();
        movie.tracks.add(transform("./0:Box"));
        require(movie.encode().equals(MovieSequence.decode(movie.encode()).encode()),"Stable encoding");
        Path file=work.resolve("sequence.j3o");
        movie.save(file);
        require(MovieSequence.load(file).encode().equals(movie.encode()),"J3O roundtrip");
        byte[] original=Files.readAllBytes(file);
        movie.fps=0;
        try {
            movie.save(file);
            throw new AssertionError("Invalid save accepted");
        } catch(IllegalArgumentException expected) {
        }
        require(Arrays.equals(original,Files.readAllBytes(file)),"Invalid save preserves original");
        movie.fps=24;
        Node root=new Node("Root");
        Node child=new Node("Box");
        root.attachChild(child);
        Camera camera=new Camera(256,144);
        try(MoviePlayback playback=new MoviePlayback(movie,root,camera)) {
            playback.seek(3);
            require(Math.abs(child.getLocalTranslation().x-.5)<.0001,"Linear sample");
            playback.seek(1);
            require(Math.abs(child.getLocalTranslation().x-1f/6)<.0001,"Backward scrub");
            playback.seek(3);
            require(Math.abs(child.getLocalTranslation().x-.5)<.0001,"Repeatable sample");
            playback.seek(7);
            require(child.getLocalTranslation().x==1,"Hold last pose");
        }
        movie.tracks.get(0).interpolation=MovieSequence.Interpolation.STEP;
        try(MoviePlayback playback=new MoviePlayback(movie,root,camera)) {
            playback.seek(3);
            require(child.getLocalTranslation().x==0,"Step sample");
        }
        movie.tracks.get(0).interpolation=MovieSequence.Interpolation.LINEAR;
        MovieSequence.Track cam=new MovieSequence.Track("Camera",MovieSequence.Kind.CAMERA,".","");
        cam.put(new MovieSequence.Key(0,new float[]{
            0,0,-5,0,0,0,1,.1f,100,0,45
        },""));
        cam.put(new MovieSequence.Key(6,new float[]{
            2,0,-5,0,0,0,1,.1f,100,0,60
        },"CUT"));
        movie.tracks.add(cam);
        try(MoviePlayback playback=new MoviePlayback(movie,root,camera)) {
            playback.seek(5);
            require(camera.getLocation().x==0,"Cut holds earlier shot");
            playback.seek(6);
            require(camera.getLocation().x==2,"Camera cut at exact frame");
        }
        System.out.println("MOVIE_DOCUMENT_SEEK_CUT_PASS");
        graphChecks();
        CinematicsPathSmoke.check(work);
        if(args.length>1 && args[1].equals("--native")) {
            DesktopAssetManager assets=new DesktopAssetManager(true);
            Node scene=new Node("Movie fixture");
            Geometry box=new Geometry("Box",new Box(.5f,.5f,.5f));
            Material mat=new Material(assets,"Common/MatDefs/Misc/Unshaded.j3md");
            mat.setColor("Color",ColorRGBA.Red);
            box.setMaterial(mat);
            scene.attachChild(box);
            Path folder=work.resolve("assets");
            Files.createDirectories(folder);
            BinaryExporter.getInstance().save(scene,folder.resolve("scene.j3o").toFile());
            LocalFileSystem fs=new LocalFileSystem();
            fs.setRootDirectory(folder.toFile());
            CinematicsPathSmoke.render(fs.getRoot());
            Path output=work.resolve("frames-"+System.nanoTime());
            MovieExport.run(movie,fs.getRoot(),output,256,144,1,3,2,new AtomicBoolean(),at->{
            });
            int red=0;
            for(int frame=1;frame<=3;frame++) {
                var image=ImageIO.read(output.resolve(String.format(Locale.ROOT,"frame-%06d.png",frame)).toFile());
                require(image.getWidth()==256 && image.getHeight()==144,"Output dimensions");
                for(int y=0;y<144;y++) {
                    for(int x=0;x<256;x++) {
                        int color=image.getRGB(x,y);
                        if(((color>>16)&255)>150 && ((color>>8)&255)<80) {
                            red++;
                        }
                    }
                }
            }
            require(red>100,"Actual red geometry pixels");
            require(Files.readString(output.resolve("movie-settings.txt")).contains("fps=24"),"FPS manifest");
            byte[] first=Files.readAllBytes(output.resolve("frame-000001.png"));
            try {
                MovieExport.run(movie,fs.getRoot(),output,256,144,1,3,0,new AtomicBoolean(),at->{
                });
                throw new AssertionError("Overwrite accepted");
            } catch(IllegalArgumentException expected) {
            }
            require(Arrays.equals(first,Files.readAllBytes(output.resolve("frame-000001.png"))),"Overwrite guard");
            Path subset = work.resolve("subset-" + System.nanoTime());
            MovieExport.run(movie, fs.getRoot(), subset, 256, 144, 2, 2, 2, new AtomicBoolean(), at -> {});
            require(Arrays.equals(Files.readAllBytes(output.resolve("frame-000002.png")),
                    Files.readAllBytes(subset.resolve("frame-000002.png"))), "Subset replay matches full sequence");
            Path cancelled = work.resolve("cancelled-" + System.nanoTime());
            AtomicBoolean cancel = new AtomicBoolean();
            MovieExport.run(movie, fs.getRoot(), cancelled, 256, 144, 0, 5, 0, cancel, at -> cancel.set(true));
            require(Files.exists(cancelled.resolve("frame-000000.png"))
                    && !Files.exists(cancelled.resolve("frame-000001.png"))
                    && Files.readString(cancelled.resolve("movie-settings.txt")).contains("cancelled=true"), "Cancellation retains only completed frames");
            var fade = new MovieSequence.Track("Blackout", MovieSequence.Kind.FPP, "Output", "FadeToBlack");
            fade.put(new MovieSequence.Key(1, new float[]{1}, ""));
            movie.tracks.add(fade);
            var session = new MovieRenderSession(movie, fs.getRoot(), 256, 144);
            try (session) {
                session.open();
                var dark = session.render(1, true).get(60, java.util.concurrent.TimeUnit.SECONDS);
                var clear = session.render(0, false).get(60, java.util.concurrent.TimeUnit.SECONDS);
                boolean visible = false;
                for (int y = 0; y < dark.getHeight(); y++) {
                    for (int x = 0; x < dark.getWidth(); x++) {
                        require((dark.getRGB(x, y) & 0xffffff) == 0, "Output fade did not reach black");
                        visible |= (clear.getRGB(x, y) & 0xff0000) > 0x800000;
                    }
                }
                require(visible, "Rewind before output fade must reveal the scene");
                System.out.println("MOVIE_OUTPUT_FADE_REWIND_PASS");
                var bean = java.lang.management.ManagementFactory.getThreadMXBean();
                Map<Long, Long> before = new HashMap<>();
                for (long id : bean.getAllThreadIds()) {
                    var info = bean.getThreadInfo(id, 32);
                    if (info != null && Arrays.stream(info.getStackTrace()).anyMatch(frame ->
                            frame.getClassName().equals(MovieRenderSession.class.getName()))) {
                        before.put(id, bean.getThreadCpuTime(id));
                    }
                }
                require(!before.isEmpty(), "Locate the private render thread for idle measurement");
                Thread.sleep(500);
                long idleCpu = 0;
                for (var entry : before.entrySet()) {
                    long after = bean.getThreadCpuTime(entry.getKey());
                    if (after >= 0 && entry.getValue() >= 0) {
                        idleCpu += after - entry.getValue();
                    }
                }
                System.out.println("MOVIE_IDLE_500MS_CPU_MS=" + idleCpu / 1000000d);
                require(idleCpu < 150000000, "Idle preview must wait instead of rendering continuously");
            }
            session.awaitClosed();
            require(!session.getContext().isCreated(), "Native context fully released");
            System.out.println("MOVIE_NATIVE_OUTPUT_PASS redPixels="+red+" directory="+output);
        }
        System.exit(0);
    }

    private static void graphChecks() throws Exception {
        Node actor = new Node("Actor");
        Node bone = new Node("Animated");
        actor.attachChild(bone);
        AnimComposer composer = new AnimComposer();
        actor.addControl(composer);
        for (int index = 0; index < 2; index++) {
            AnimClip clip = new AnimClip("Pose" + index);
            clip.setTracks(new AnimTrack<?>[] {new TransformTrack(bone, new float[] {0, 1},
                new Vector3f[] {new Vector3f(index * 2, 0, 0), new Vector3f(index * 2, 0, 0)}, null, null)});
            composer.addAnimClip(clip);
        }
        AnimationGraph graph = new AnimationGraph("Blend", List.of(
            new AnimationGraph.Parameter("Speed", AnimationGraph.Type.FLOAT, 0),
            new AnimationGraph.Parameter("On", AnimationGraph.Type.BOOLEAN, 0),
            new AnimationGraph.Parameter("Fire", AnimationGraph.Type.TRIGGER, 0)), List.of(
            new AnimationGraph.State("Blend", "Speed", List.of("Pose0", "Pose1"), new float[] {0, 1}, true, 0, 0),
            new AnimationGraph.State("Aim", "", List.of("Pose1"), new float[] {0}, true, 0, 0),
            new AnimationGraph.State("Fire", "", List.of("Pose0"), new float[] {0}, true, 0, 0)), List.of(
            new AnimationGraph.Transition("Blend", "Aim", "On", AnimationGraph.Operator.TRUE, 0, 0, -1),
            new AnimationGraph.Transition("Aim", "Fire", "Fire", AnimationGraph.Operator.TRIGGER, 0, 0, -1)));
        actor.setUserData(AnimationGraph.USER_DATA, graph.encode());
        MovieSequence movie = sequence();
        for (var kind : new MovieSequence.Kind[] {MovieSequence.Kind.FLOAT, MovieSequence.Kind.BOOLEAN, MovieSequence.Kind.TRIGGER}) {
            String name = kind == MovieSequence.Kind.FLOAT ? "Speed" : kind == MovieSequence.Kind.BOOLEAN ? "On" : "Fire";
            var track = new MovieSequence.Track(name, kind, ".", name);
            track.put(new MovieSequence.Key(kind == MovieSequence.Kind.FLOAT ? 0 : kind == MovieSequence.Kind.BOOLEAN ? 2 : 4,
                    new float[] {kind == MovieSequence.Kind.FLOAT ? .5f : 1}, ""));
            movie.tracks.add(track);
        }
        try (var playback = new MoviePlayback(movie, actor, new Camera(256, 144))) {
            playback.seek(1);
            require(Math.abs(bone.getLocalTranslation().x - 1) < .001, "Float graph blend");
            playback.seek(2);
            require(Math.abs(bone.getLocalTranslation().x - 2) < .001, "Boolean graph transition");
            playback.seek(4);
            require(bone.getLocalTranslation().x == 0, "Trigger graph transition");
            playback.seek(1);
            require(Math.abs(bone.getLocalTranslation().x - 1) < .001, "Graph backward scrub restores state");
        }
        MovieSequence clipMovie = sequence();
        var clipTrack = new MovieSequence.Track("Clip", MovieSequence.Kind.CLIP, ".", "");
        clipTrack.put(new MovieSequence.Key(0, new float[] {0, 1}, "Pose1"));
        clipMovie.tracks.add(clipTrack);
        try (var playback = new MoviePlayback(clipMovie, actor, new Camera(256, 144))) {
            playback.seek(7);
            require(bone.getLocalTranslation().x == 2, "Absolute clip evaluation");
        }
        System.out.println("MOVIE_GRAPH_FLOAT_BOOLEAN_TRIGGER_CLIP_PASS");
    }
}
