package com.jme3.gde.scenecomposer.tools.shortcuts;

import com.jme3.scene.Node;
import com.jme3.scene.world.WorldNode;
import com.jme3.scene.world.WorldContent;
import com.jme3.gde.core.sceneexplorer.nodes.JmeNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeSpatialChildren;

/** Real Explorer capability checks and legacy viewport shortcut guard. */
public final class WorldRootGuardSmoke {
    public static void main(String[] args) throws Exception {
        Node application = new Node("Application");
        WorldNode world = new WorldNode("World", 256);
        application.attachChild(world);
        check(!DeleteShortcut.canDelete(world, world), "Viewport shortcut can delete its world root");
        check(!DeleteShortcut.canDelete(world, application), "Nested world bypassed managed-root protection");
        check(!DeleteShortcut.canDelete(new WorldContent(world.getWorldId(), "content"), application), "Payload container is deletable");
        Node ordinary = new Node("Ordinary scene");
        Node child = new Node("Normal object");
        application.attachChild(ordinary);
        ordinary.attachChild(child);
        check(!DeleteShortcut.canDelete(ordinary, ordinary), "Ordinary scene root is deletable");
        check(DeleteShortcut.canDelete(child, ordinary), "Ordinary child deletion was disabled");
        JmeNode explorer = new JmeNode(world, new JmeSpatialChildren(world));
        explorer.setReadOnly(false);
        check(!explorer.canDestroy() && !explorer.canCut() && !explorer.canCopy(), "Explorer root capabilities are unsafe");
        try {
            explorer.destroy();
            throw new AssertionError("Direct root destroy was accepted");
        } catch (java.io.IOException expected) {
            check(world.getParent() == application, "Rejected deletion still detached the world");
        }
        System.out.println("WORLD_ROOT_GUARD_PASS explorer delete cut copy direct-destroy legacy-shortcut ordinary-child");
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
