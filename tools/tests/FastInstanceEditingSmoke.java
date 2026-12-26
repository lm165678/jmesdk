package com.jme3.gde.core.scene.instances;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.material.Material;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.instancing.FastInstancedNode;
import com.jme3.scene.shape.Box;
import java.util.concurrent.atomic.AtomicInteger;

/** Isolated render-thread edit check. Does not start NetBeans or a renderer. */
public final class FastInstanceEditingSmoke {
    public static void main(String[] args) {
        var assets = new DesktopAssetManager(true);
        var material = new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md");
        var layer = new FastInstancedNode("Grass", new Box(.2f, .2f, .2f), material);
        AtomicInteger writes = new AtomicInteger();
        Transform first = new Transform(new Vector3f(2, 3, 4));
        Transform other = new Transform(new Vector3f(1, 2, -55));
        var add = new FastInstanceAction.Change(layer, -1, first, writes::incrementAndGet);
        add.sceneRedo();
        int id = add.slot();
        int survivor = layer.addInstance(other);
        var move = new FastInstanceAction.Change(layer, id, other, writes::incrementAndGet);
        move.sceneRedo();
        var remove = new FastInstanceAction.Change(layer, id, null, writes::incrementAndGet);
        remove.sceneRedo();
        if (layer.hasInstance(id) || !layer.getInstanceTransform(survivor, null).equals(other)) {
            throw new AssertionError("Deletion changed a survivor");
        }
        var replace = new FastInstanceAction.Change(layer, -1, first, writes::incrementAndGet);
        replace.sceneRedo();
        if (replace.slot() != id) {
            throw new AssertionError("Missed free slot");
        }
        replace.sceneUndo();
        remove.sceneUndo();
        if (!layer.getInstanceTransform(id, null).equals(other)) {
            throw new AssertionError("Undo did not recover edited transform");
        }
        move.sceneUndo();
        add.sceneUndo();
        add.sceneRedo();
        if (add.slot() != id || !layer.getInstanceTransform(id, null).equals(first)
                || layer.getInstanceCount() != 2 || writes.get() != 9) {
            throw new AssertionError("Redo did not restore original state");
        }
        var resize = new FastInstanceAction.Resize(layer, 8, writes::incrementAndGet);
        resize.sceneRedo();
        if (layer.getCellSize() != 8 || !layer.getInstanceTransform(id, null).equals(first)) {
            throw new AssertionError("Resize moved a live slot");
        }
        resize.sceneUndo();
        if (layer.getCellSize() != 16 || writes.get() != 11) {
            throw new AssertionError("Undo cell size");
        }
        System.out.println("FAST_INSTANCE_EDIT_PASS");
    }
}
