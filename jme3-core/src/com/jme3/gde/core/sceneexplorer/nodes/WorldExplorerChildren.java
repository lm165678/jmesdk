package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.scene.Node;
import com.jme3.scene.SceneChangeListener;
import com.jme3.scene.Spatial;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldNode;
import java.awt.EventQueue;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Publishes world membership snapshots to EDT without exposing the transient service container. */
final class WorldExplorerChildren extends JmeSpatialChildren {
    private final WorldNode world;
    private final Consumer<Runnable> scene;
    private final AtomicBoolean queued = new AtomicBoolean();
    private volatile List<Object> snapshot = Collections.emptyList();
    private volatile boolean active;
    private final SceneChangeListener listener;

    WorldExplorerChildren(WorldNode world, Consumer<Runnable> scene) {
        super(world);
        this.world = world;
        this.scene = scene;
        listener = (spatial, change) -> {
            if ((change == SceneChangeListener.Change.ATTACHED || change == SceneChangeListener.Change.DETACHING)
                    && (spatial instanceof WorldContent || spatial.getParent() == world)) {
                schedule();
            }
        };
    }

    @Override
    protected void addNotify() {
        active = true;
        super.addNotify();
        scene.accept(() -> {
            if (active) {
                world.addSceneChangeListener(listener);
                schedule();
            }
        });
    }

    @Override
    protected void removeNotify() {
        active = false;
        snapshot = Collections.emptyList();
        hasKeys = false;
        setKeys(snapshot);
        scene.accept(() -> world.removeSceneChangeListener(listener));
        super.removeNotify();
    }

    @Override
    protected List<Object> createKeys() {
        return snapshot;
    }

    @Override
    public void refreshChildren(boolean immediate) {
        schedule();
    }

    private void schedule() {
        if (!active || !queued.compareAndSet(false, true)) {
            return;
        }
        scene.accept(() -> {
            try {
                if (!active) {
                    return;
                }
                List<Object> flat = new ArrayList<>();
                for (Object key : super.createKeys()) {
                    if (key instanceof Spatial spatial && world.isRuntimeChild(spatial)) {
                        flat.addAll(((Node) spatial).getChildren());
                    } else {
                        flat.add(key);
                    }
                }
                snapshot = List.copyOf(flat);
                EventQueue.invokeLater(() -> {
                    if (active) {
                        setKeys(snapshot);
                    }
                });
            } finally {
                queued.set(false);
            }
        });
    }
}
