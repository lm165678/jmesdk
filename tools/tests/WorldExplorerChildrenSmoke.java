package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.scene.Node;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldNode;
import com.jme3.scene.world.WorldStreamingState;
import java.util.concurrent.ConcurrentLinkedQueue;
import javax.swing.SwingUtilities;

/** Exercises scene-to-EDT membership publication without starting SceneApplication or the SDK. */
public final class WorldExplorerChildrenSmoke {
    public static void main(String[] args) throws Exception {
        WorldNode world = new WorldNode("world", 256);
        Node authored = new Node("persistent");
        world.attachChild(authored);
        WorldStreamingState streaming = new WorldStreamingState(world);
        world.attachChild(streaming.getRuntimeRoot());
        ConcurrentLinkedQueue<Runnable> scene = new ConcurrentLinkedQueue<>();
        WorldExplorerChildren children = new WorldExplorerChildren(world, scene::add);
        SwingUtilities.invokeAndWait(children::addNotify);
        drain(scene);
        SwingUtilities.invokeAndWait(() -> { });
        check(children.createKeys().equals(java.util.List.of(authored)), "Transient runtime container leaked into the tree");
        WorldContent one = new WorldContent(world.getWorldId(), "one");
        WorldContent two = new WorldContent(world.getWorldId(), "two");
        streaming.getRuntimeRoot().attachChild(one);
        streaming.getRuntimeRoot().attachChild(two);
        check(scene.size() == 1, "Membership callbacks did not coalesce");
        drain(scene);
        SwingUtilities.invokeAndWait(() -> { });
        check(children.createKeys().contains(one) && children.createKeys().contains(two), "Active payloads absent from tree");
        one.removeFromParent();
        drain(scene);
        SwingUtilities.invokeAndWait(() -> { });
        check(!children.createKeys().contains(one), "Unloaded payload retained by tree keys");
        check(children.createKeys().contains(two), "Partial unload removed a different payload");
        two.move(1, 0, 0);
        check(scene.isEmpty(), "Transform caused an unnecessary full membership refresh");
        SwingUtilities.invokeAndWait(children::removeNotify);
        drain(scene);
        streaming.getRuntimeRoot().detachAllChildren();
        check(scene.isEmpty() && children.createKeys().isEmpty(), "Closed tree retained membership/listener");
        System.out.println("WORLD_EXPLORER_PASS flattened-runtime active-add partial-unload coalesced-EDT closed-release");
    }

    private static void drain(ConcurrentLinkedQueue<Runnable> scene) {
        Runnable task;
        while ((task = scene.poll()) != null) {
            task.run();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
