package com.jme3.gde.scenecomposer;

import com.jme3.cinematic.events.MotionEvent;
import com.jme3.gde.core.sceneexplorer.nodes.AbstractSceneExplorerNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeMotionEvent;
import com.jme3.gde.core.sceneexplorer.nodes.JmeMotionPathChildren;
import java.util.ArrayList;
import java.util.List;
import org.openide.nodes.AbstractNode;
import org.openide.nodes.Children;

/** Guards marker discovery against forced materialization of collapsed paths. */
public final class MotionMarkerScan {

    public static void checkScan(List<MotionEvent> events) {
        var children = new Children.Array();
        var root = new AbstractNode(children);
        for (MotionEvent event : events) {
            var paths = new JmeMotionPathChildren() {
                @Override
                protected List<Object> createKeys() {
                    throw new AssertionError("Marker scan expanded a motion event");
                }
            };
            children.add(new org.openide.nodes.Node[]{new JmeMotionEvent(event, null, paths)});
        }
        var markers = new ArrayList<AbstractSceneExplorerNode>();
        SceneComposerToolController.collectMarkerNodes(root, markers);
        if (!markers.isEmpty() || children.getNodesCount() != events.size()) {
            throw new AssertionError("Unexpected path marker count");
        }
    }
}
