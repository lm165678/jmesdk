package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.asset.AssetManager;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.cinematic.events.MotionEvent;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.scenecomposer.MotionMarkerScan;
import com.jme3.renderer.queue.RenderQueue.ShadowMode;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import java.awt.EventQueue;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Standalone test with an existing SDK cluster. Never writes a project asset. */
public final class MotionPathPreviewSmoke {

    public static final class TestLookup extends org.openide.util.lookup.ProxyLookup {
        public TestLookup() {
            super(org.openide.util.lookup.Lookups.fixed(MotionPathPreviewSmoke.class.getClassLoader(),
                    new org.openide.util.svg.SVGLoaderImpl(), new org.netbeans.modules.openide.util.NbMutexEventProvider()));
        }
    }

    private static final AssetManager ASSETS = new DesktopAssetManager(true);
    private static final ArrayDeque<Runnable> RENDER = new ArrayDeque<>();
    private static final Node TOOLS = new Node("Editor tools");

    private static final class EventNode extends JmeMotionEvent {

        private boolean modified;

        EventNode(MotionEvent event) {
            super(event, null, new JmeMotionPathChildren());
        }

        @Override
        public void setModified(boolean value) {
            modified = value;
        }
    }

    private static final class PathNode extends JmeMotionPath {

        PathNode(EventNode event) {
            super(event.getMotionEvent().getPath(), event, new JmeVector3fChildren());
        }

        @Override
        void enqueuePreview(Consumer<AssetManager> action) {
            RENDER.add(() -> action.accept(ASSETS));
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        ASSETS.registerLocator(args[0], FileLocator.class);
        Node scene = (Node) ASSETS.loadModel("Scenes/PointShadow240.j3o");
        var events = events(scene);
        check(events.size() == 240 && meshes(scene) == 669, "unexpected scene");
        EventQueue.invokeAndWait(() -> {
            MotionMarkerScan.checkScan(events);
            var first = new EventNode(events.get(0));
            var expanded = (JmeMotionPath) first.getChildren().getNodes(true)[0];
            check(expanded.getMotionPath() == events.get(0).getPath(), "motion event expansion");
            check(expanded.getChildren().getNodesCount(true) == 17, "lazy tree expansion");
            check(com.jme3.gde.core.scene.SceneApplication.getExistingApplication() == null, "started a renderer");
            var a = new PathNode(first);
            var b = new PathNode(new EventNode(events.get(1)));
            var nodes = a.getChildren().getNodes(true);
            check(nodes.length == 17, "cycle waypoint count");
            var waypoint = (JmeVector3f) nodes[1];
            var handle = waypoint.getLookup().lookup(Spatial.class);
            check(waypoint.getParentNode() == a && handle == waypoint.previewHandle(), "selection target");
            check(handle.getParent() == null && meshes(handle) == 0 && RENDER.isEmpty(), "eager geometry");
            a.setPreviewParent(TOOLS);
            check(RENDER.size() == 1, "selection must take one render task");
            drain(18);
            check(handle.hasAncestor(TOOLS) && !first.modified, "preview changed data");
            a.setDebugBoxExtents(.3f);
            drain(18);
            check(handle == waypoint.previewHandle(), "resize replaced the handle");
            a.disableDebugShapes();
            drain(0);
            check(handle.getParent() == null && meshes(handle) == 0, "leaked marker");
            a.enableDebugShapes();
            drain(18);
            check(!first.modified, "visibility dirtied the scene");
            verifyRoundTrip(scene, events);
            var old = waypoint.getVector3f().clone();
            var moved = old.add(.25f, 0f, 0f);
            handle.setLocalTranslation(moved);
            drain(18);
            check(first.modified && a.getMotionPath().getWayPoint(1).equals(moved), "move");
            verifyRoundTrip(scene, events);
            handle.setLocalTranslation(old);
            a.setPreviewParent(null);
            b.setPreviewParent(TOOLS);
            drain(18);
            check(handle.getParent() == null, "previous selection retained");
            b.setPreviewParent(null);
            a.setPreviewParent(TOOLS);
            a.setPreviewParent(null);
            drain(0);
            check(TOOLS.getQuantity() == 0 && meshes(scene) == 669, "stale selection");
            verifyAddRemove();
        });
        System.out.println("PASS: 240 paths, 4080 points, 669 meshes, preview 0/18/0, edit and J3O round trips");
    }

    private static void verifyAddRemove() {
        var event = new EventNode(new MotionEvent(new Node(), new com.jme3.cinematic.MotionPath()));
        var path = new PathNode(event);
        path.setPreviewParent(TOOLS);
        drain(0);
        var children = (JmeVector3fChildren) path.getChildren();
        for (int i = 0; i < 2; i++) {
            var marker = new JmeVector3f(children, path, new com.jme3.math.Vector3f(i, 1, 0));
            children.add(new org.openide.nodes.Node[]{marker});
            path.refreshChildren();
            drain(i == 0 ? 1 : 3);
        }
        check(event.modified && path.getMotionPath().getNbWayPoints() == 2, "add");
        event.modified = false;
        try {
            children.getNodes()[1].destroy();
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
        drain(1);
        check(event.modified && path.getMotionPath().getNbWayPoints() == 1, "remove");
        path.setPreviewParent(null);
        drain(0);
    }

    private static void verifyRoundTrip(Node root, List<MotionEvent> before) {
        try {
            var bytes = new ByteArrayOutputStream();
            BinaryExporter.getInstance().save(root, bytes);
            var reader = BinaryImporter.getInstance();
            reader.setAssetManager(ASSETS);
            Node copy = (Node) reader.load(new ByteArrayInputStream(bytes.toByteArray()));
            var after = events(copy);
            check(meshes(copy) == 669 && after.size() == before.size(), "serialized preview or lost path");
            int count = 0;
            for (int i = 0; i < before.size(); i++) {
                var p = before.get(i).getPath();
                var q = after.get(i).getPath();
                check(p.getSpline().getControlPoints().equals(q.getSpline().getControlPoints()), "route " + i);
                count += q.getNbWayPoints();
            }
            check(count == 4080 && copy.getChild("MotionPath preview") == null, "saved helper");
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
    }

    private static void drain(int expected) {
        while (!RENDER.isEmpty()) {
            RENDER.remove().run();
        }
        TOOLS.updateGeometricState();
        check(meshes(TOOLS) == expected, "tool count " + meshes(TOOLS));
        TOOLS.depthFirstTraversal(s -> {
            if (s != TOOLS) {
                check(s.getLocalShadowMode() == ShadowMode.Off, "shadow caster " + s);
            }
        });
    }

    private static List<MotionEvent> events(Spatial scene) {
        var result = new ArrayList<MotionEvent>();
        scene.depthFirstTraversal(s -> {
            MotionEvent event = s.getControl(MotionEvent.class);
            if (event != null) {
                result.add(event);
            }
        });
        return result;
    }

    private static int meshes(Spatial scene) {
        int[] count = {0};
        scene.depthFirstTraversal(s -> {
            if (s instanceof Geometry) {
                count[0]++;
            }
        });
        return count[0];
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
