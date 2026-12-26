package com.jme3.gde.core.scene;

import com.jme3.asset.AssetManager;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.scene.Node;
import com.jme3.scene.SceneChangeListener;
import com.jme3.scene.Spatial;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Keeps the asset and its undo targets out of project code. Only the runtime
 * branch receives update/render callbacks. A binary round trip also isolates
 * mutable fields of custom controls that implement only Savable.
 * 第一步：打开 J3O，编辑器保留原节点。第二步：添加项目 Control 或运行 AppState，
 * 运行时副本显示预览。第三步：保存只写编辑节点，预览姿态不会作为初始姿态。
 * All graph operations run on the scene thread, outside project callbacks.
 */
final class JavaScenePreview implements SceneChangeListener {
    private Node sandbox = new Node("Root Node");
    private final Set<Spatial> candidates = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Spatial> scripted = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Spatial> poses = Collections.newSetFromMap(new IdentityHashMap<>());
    private Spatial source;
    private Spatial runtime;
    private Node display;
    private AssetManager assets;
    private boolean edited;
    private boolean running;

    void open(Node scene, Spatial model, AssetManager manager) {
        close();
        if (model == null || model == scene) {
            return;
        }
        source = model;
        display = scene;
        assets = manager;
        source.depthFirstTraversal(this::inspect);
        source.addSceneChangeListener(this);
    }

    private void inspect(Spatial node) {
        scripted.remove(node);
        for (int index = 0; index < node.getNumControls(); index++) {
            Class<?> type = node.getControl(index).getClass();
            if (!type.getName().startsWith("com.jme3.")
                    || (assets != null && assets.getClassLoaders().contains(type.getClassLoader()))
                    || type.getSimpleName().equals("RotationControl")
                    || type.getSimpleName().equals("RotateControl")) {
                scripted.add(node);
                return;
            }
        }
    }

    @Override
    public void sceneChanged(Spatial node, Change change) {
        if (node == source && (change == Change.ATTACHED || change == Change.DETACHING)) {
            return;
        }
        if (change == Change.ATTACHED) {
            node.depthFirstTraversal(candidates::add);
        } else if (change == Change.DETACHING) {
            node.depthFirstTraversal(child -> {
                candidates.remove(child);
                scripted.remove(child);
            });
        } else if (change == Change.RENDERING) {
            // Spatial.addControl sends the notification before inserting the control.
            candidates.add(node);
        }
        if (running && change == Change.TRANSFORM) {
            poses.add(node);
        } else if (running && change != Change.BOUNDS) {
            edited = true;
        }
    }

    // A gizmo drag must not serialize an entire world for each mouse move.
    private boolean copyPose(Spatial node) {
        var indices = new ArrayDeque<Integer>();
        Spatial cursor = node;
        while (cursor != source) {
            Node parent = cursor.getParent();
            if (parent == null) {
                return false;
            }
            indices.push(parent.getChildIndex(cursor));
            cursor = parent;
        }
        cursor = runtime;
        while (!indices.isEmpty()) {
            int index = indices.pop();
            if (!(cursor instanceof Node parent) || index < 0 || index >= parent.getQuantity()) {
                return false;
            }
            cursor = parent.getChild(index);
        }
        if (cursor == null || cursor.getClass() != node.getClass()
                || !java.util.Objects.equals(cursor.getName(), node.getName())) {
            return false;
        }
        cursor.setLocalTransform(node.getLocalTransform());
        return true;
    }

    private static final class Snapshot extends ByteArrayOutputStream {
        ByteArrayInputStream input() {
            return new ByteArrayInputStream(buf, 0, count);
        }
    }

    Node root(Node fallback) {
        return running ? sandbox : fallback;
    }

    boolean sync(boolean hasStates) {
        if (source == null) {
            return false;
        }
        for (Spatial node : candidates) {
            inspect(node);
        }
        candidates.clear();
        boolean needed = hasStates || !scripted.isEmpty();
        if (!needed) {
            if (running) {
                restore();
            }
            return false;
        }
        if (!edited) {
            for (Spatial node : poses) {
                if (!copyPose(node)) {
                    edited = true;
                    break;
                }
            }
        }
        poses.clear();
        if (running && !edited) {
            return false;
        }
        if (!running) {
            // Detach first. Even a failed copy must never execute the authored controls.
            source.removeFromParent();
            display.attachChild(sandbox);
            running = true;
        }
        edited = false;
        try {
            Snapshot bytes = new Snapshot();
            new BinaryExporter().save(source, bytes);
            BinaryImporter importer = new BinaryImporter();
            importer.setAssetManager(assets);
            Spatial copy = (Spatial) importer.load(bytes.input());
            if (copy == null) {
                throw new IOException("Missing preview root");
            }
            if (runtime != null) {
                runtime.removeFromParent();
            }
            runtime = copy;
            sandbox.attachChildAt(runtime, 0);
            sandbox.updateGeometricState();
            return true;
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot create isolated scene preview", failure);
        }
    }

    private void restore() {
        sandbox.removeFromParent();
        sandbox = new Node("Root Node");
        runtime = null;
        poses.clear();
        running = false;
        display.attachChild(source);
    }

    void close() {
        if (source != null) {
            source.removeSceneChangeListener(this);
            if (running) {
                restore();
            }
        }
        source = null;
        display = null;
        assets = null;
        scripted.clear();
        candidates.clear();
        edited = false;
    }
}
