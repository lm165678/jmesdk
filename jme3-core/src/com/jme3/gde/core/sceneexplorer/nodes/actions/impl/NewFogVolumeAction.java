package com.jme3.gde.core.sceneexplorer.nodes.actions.impl;

import com.jme3.gde.core.sceneexplorer.nodes.actions.AbstractNewSpatialAction;
import com.jme3.gde.core.sceneexplorer.nodes.actions.NewSpatialAction;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.control.FogVolume;
import org.openide.util.lookup.ServiceProvider;

/**
 * 第一步：在 SceneComposer 开启 Volumetric Fog，可将全局 Density 设为 0 以只保留局部雾。
 * 第二步：在 Spawn 或 SceneExplorer 的 Add Spatial 中添加 Fog Volume。
 * 第三步：用 W、E、R 放置雾体积，在 Properties 调整形状、密度、散射颜色和边缘淡化。
 * 第四步：保存场景 J3O。场景和体积各自的 Enabled 开关可以随时关闭或恢复效果。
 */
@ServiceProvider(service = NewSpatialAction.class)
public final class NewFogVolumeAction extends AbstractNewSpatialAction {
    public NewFogVolumeAction() {
        name = "Fog Volume";
    }

    @Override
    protected boolean prepareCreateSpatial() {
        return true;
    }

    @Override
    protected Spatial doCreateSpatial(Node parent) {
        Node node = new Node("Fog Volume");
        node.addControl(new FogVolume());
        return node;
    }
}
