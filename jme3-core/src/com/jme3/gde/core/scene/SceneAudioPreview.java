package com.jme3.gde.core.scene;

import com.jme3.audio.AudioNode;
import com.jme3.audio.AudioSource.Status;
import com.jme3.audio.Listener;
import com.jme3.renderer.Camera;
import com.jme3.scene.Spatial;
import java.util.Objects;

/**
 * Scene-editor audio transport, distinct from AudioNode's renderer-only status setter.
 * Calls belong to the SceneApplication render thread with its AudioContext bound.
 * 第一步：选中 AudioNode；第二步：Status 选择 Playing、Paused 或 Stopped。
 * 播放只是编辑器试听，不写入自动播放配置；听者跟随编辑器相机，关闭场景停止声音。
 */
public final class SceneAudioPreview {
    private SceneAudioPreview() {
    }

    /** Public reflection target used by the regular thread-safe scene property. */
    public static final class StatusControl {
        private final AudioNode source;

        public StatusControl(AudioNode source) {
            this.source = Objects.requireNonNull(source);
        }

        public Status getStatus() {
            return source.getStatus();
        }

        public void setStatus(Status status) {
            Objects.requireNonNull(status);
            // Recover a phantom Playing value authored by the old raw status property.
            if (source.getChannel() < 0 && source.getStatus() != Status.Stopped) {
                source.setStatus(Status.Stopped);
            }
            switch (status) {
                case Playing -> source.play();
                case Paused -> source.pause();
                case Stopped -> source.stop();
            }
        }
    }

    /** Updates positional/directional audition using the current editor camera. */
    static void updateListener(Listener listener, Camera camera) {
        if (listener != null && camera != null) {
            listener.setLocation(camera.getLocation());
            listener.setRotation(camera.getRotation());
        }
    }

    /** Stops managed sources before detaching the outgoing scene. */
    static void stop(Spatial root) {
        if (root != null) {
            root.depthFirstTraversal(spatial -> {
                if (spatial instanceof AudioNode audio && audio.getStatus() != Status.Stopped) {
                    if (audio.getChannel() < 0) {
                        audio.setStatus(Status.Stopped);
                    } else {
                        audio.stop();
                    }
                }
            });
        }
    }
}
