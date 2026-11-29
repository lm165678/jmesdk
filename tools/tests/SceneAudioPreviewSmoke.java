package com.jme3.gde.core.scene;

import com.jme3.audio.AudioBuffer;
import com.jme3.audio.AudioContext;
import com.jme3.audio.AudioNode;
import com.jme3.audio.AudioSource.Status;
import com.jme3.audio.Listener;
import com.jme3.gde.core.properties.SceneExplorerProperty;
import com.jme3.gde.core.sceneexplorer.nodes.JmeAudioNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeSpatialChildren;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeSystem;
import java.nio.ByteOrder;

/** Native OpenAL channel/time validation using the actual inspector property. */
public final class SceneAudioPreviewSmoke {
    public static void main(String[] args) throws Exception {
        AppSettings settings = new AppSettings(true);
        var renderer = JmeSystem.newAudioRenderer(settings);
        renderer.initialize();
        AudioContext.setAudioRenderer(renderer);
        try {
            AudioBuffer data = new AudioBuffer();
            data.setupFormat(1, 16, 44100);
            var bytes = java.nio.ByteBuffer.allocateDirect(44100 * 2).order(ByteOrder.nativeOrder());
            for (int i = 0; i < 44100; i++) {
                bytes.putShort((short) (Math.sin(i * 2 * Math.PI * 440 / 44100) * 2000));
            }
            bytes.flip();
            data.updateData(bytes);
            AudioNode audio = new AudioNode(data, new com.jme3.audio.AudioKey("test.wav", false));
            audio.setPositional(false);
            audio.setLooping(true);
            audio.setVolume(0);
            JmeAudioNode explorer = new JmeAudioNode(audio, new JmeSpatialChildren(audio));
            explorer.setReadOnly(false);
            SceneExplorerProperty<?> property = null;
            for (var set : explorer.getPropertySets()) {
                for (var candidate : set.getProperties()) {
                    if (candidate.getName().equals("Status")) {
                        property = (SceneExplorerProperty<?>) candidate;
                    }
                }
            }
            require(property != null, "Status property");
            var apply = SceneExplorerProperty.class.getDeclaredMethod("setSuperValue", Object.class, boolean.class);
            apply.setAccessible(true);
            apply.invoke(property, Status.Playing, false);
            require(audio.getStatus() == Status.Playing && audio.getChannel() >= 0, "Real audio channel started");
            renderer.update(0.1f);
            Thread.sleep(120);
            require(audio.getPlaybackTime() > 0, "Native source time advances");
            apply.invoke(property, Status.Paused, false);
            require(audio.getStatus() == Status.Paused, "Pause transport");
            apply.invoke(property, Status.Playing, false);
            require(audio.getStatus() == Status.Playing, "Resume transport");
            Camera camera = new Camera(640, 480);
            camera.setLocation(new Vector3f(13, 4, -7));
            Listener listener = new Listener();
            SceneAudioPreview.updateListener(listener, camera);
            require(listener.getLocation().equals(camera.getLocation()), "Listener follows camera");
            var root = new com.jme3.scene.Node();
            root.attachChild(audio);
            SceneAudioPreview.stop(root);
            require(audio.getStatus() == Status.Stopped && audio.getChannel() == -1, "Scene close releases source");
            audio.setStatus(Status.Playing);
            apply.invoke(property, Status.Playing, false);
            require(audio.getChannel() >= 0, "Recover old phantom status");
            apply.invoke(property, Status.Stopped, false);
            require(audio.getChannel() == -1, "Stop transport");
            audio.setStatus(Status.Playing);
            SceneAudioPreview.stop(root);
            require(audio.getStatus() == Status.Stopped, "Close repairs a phantom source without a channel");
            System.out.println("SCENE_AUDIO_PROPERTY_NATIVE_CHANNEL_PAUSE_RESUME_CLOSE_PASS");
        } finally {
            renderer.cleanup();
            AudioContext.setAudioRenderer(null);
        }
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
