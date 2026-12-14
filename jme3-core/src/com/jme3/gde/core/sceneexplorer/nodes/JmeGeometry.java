/*
 *  Copyright (c) 2009-2010 jMonkeyEngine
 *  All rights reserved.
 * 
 *  Redistribution and use in source and binary forms, with or without
 *  modification, are permitted provided that the following conditions are
 *  met:
 * 
 *  * Redistributions of source code must retain the above copyright
 *    notice, this list of conditions and the following disclaimer.
 * 
 *  * Redistributions in binary form must reproduce the above copyright
 *    notice, this list of conditions and the following disclaimer in the
 *    documentation and/or other materials provided with the distribution.
 * 
 *  * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *    may be used to endorse or promote products derived from this software
 *    without specific prior written permission.
 * 
 *  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 *  "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 *  TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 *  PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 *  CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 *  EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 *  PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 *  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 *  LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 *  NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 *  SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.gde.core.icons.IconList;
import com.jme3.gde.core.properties.LodLevelProperty;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.sceneexplorer.MaterialChangeListener;
import com.jme3.gde.core.sceneexplorer.SceneExplorerTopComponent;
import com.jme3.material.Material;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import java.awt.Image;
import java.io.IOException;
import java.util.concurrent.Callable;
import org.openide.loaders.DataObject;
import org.openide.nodes.Sheet;
import org.openide.util.Exceptions;

/**
 * Sky lighting workflow (changes use the existing render-thread property path):
 * 第一步：选择 Sky，Sky mode 切换纯色、纹理、Preetham 或物理大气。
 * 第二步：Texture layout 选择 HDRI/Cubemap/SixFaces，六面可以分别编辑并保存。
 * 第三步：EnvironmentLight 的 Off 仅关闭照明；恢复 FollowSky 后跟随可见天空。
 * 第四步：Sun binding 默认 Automatic，跟随场景中的方向光；DirectionalLight 选择具体对象。
 * 第五步：Manual 可直接编辑太阳高度/方位角；Ctrl+S 保存 J3O，旧场景保留原天空与强度。
 * The same lighting value is exposed on the EnvironmentLight node. No capture is needed for
 * intensity edits; local reflection probes retain their own radiance.
 * @author normenhansen
 */
@org.openide.util.lookup.ServiceProvider(service = SceneExplorerNode.class)
@SuppressWarnings({"unchecked", "rawtypes"})
public class JmeGeometry extends JmeSpatial implements MaterialChangeListener {

    private static Image smallImage = IconList.geometry.getImage();
    private Geometry geom;

    public JmeGeometry() {
    }

    public JmeGeometry(Geometry spatial, JmeSpatialChildren children) {
        super(spatial, children);
        getLookupContents().add(spatial);
        this.geom = spatial;
        java.awt.EventQueue.invokeLater(new Runnable() {

            public void run() {
                try {
                    SceneExplorerTopComponent.findInstance().addMaterialChangeListener(JmeGeometry.this);

                } catch (Exception e) {
                    Exceptions.printStackTrace(e);
                }
            }
        });

    }

    @Override
    public Image getIcon(int type) {
        return smallImage;
    }

    @Override
    public Image getOpenedIcon(int type) {
        return smallImage;
    }

    @Override
    public void destroy() throws IOException {
        super.destroy();
        java.awt.EventQueue.invokeLater(new Runnable() {

            public void run() {
                try {
                    SceneExplorerTopComponent.findInstance().removeMaterialChangeListener(JmeGeometry.this);

                } catch (Exception e) {
                    Exceptions.printStackTrace(e);
                }
            }
        });

    }

    @Override
    protected Sheet createSheet() {
        //TODO: multithreading..
        Sheet sheet = super.createSheet();
        Sheet.Set set = Sheet.createPropertiesSet();
        set.setDisplayName("Geometry");
        set.setName(Geometry.class.getName());
        Geometry obj = geom;//getLookup().lookup(Spatial.class);
        if (obj == null) {
            return sheet;
        }

        try {
            set.put(new LodLevelProperty(obj, int.class, "getLodLevel", "setLodLevel", this));
        } catch (NoSuchMethodException ex) {
            Exceptions.printStackTrace(ex);
        }
        set.put(makeProperty(obj, Material.class, "getMaterial", "setMaterial", "Material"));
        set.put(makeProperty(obj, Mesh.class, "getMesh", "Mesh"));

        sheet.put(set);
        com.jme3.environment.sky.SkyControl skySource = obj.getControl(com.jme3.environment.sky.SkyControl.class);
        if (skySource != null) {
            SkyPropertySupport.add(this, sheet, skySource.getSettings(), false);
        }
        com.jme3.environment.EnvironmentLightControl sky = obj.getControl(
                com.jme3.environment.EnvironmentLightControl.class);
        if (sky != null) {
            Sheet.Set lighting = Sheet.createPropertiesSet();
            lighting.setName("SkyLighting");
            lighting.setDisplayName("EnvironmentLight");
            lighting.put(makeEmbedProperty(sky.getLight(), com.jme3.light.EnvironmentLight.class,
                    com.jme3.light.EnvironmentLight.SourceMode.class, "getSourceMode", "setSourceMode", "Source mode"));
            lighting.put(makeEmbedProperty(sky.getLight(), com.jme3.light.EnvironmentLight.class,
                    float.class, "getIntensity", "setIntensity", "Environment intensity (>=0)"));
            sheet.put(lighting);
        }
        return sheet;

    }

    @Override
    public Class getExplorerObjectClass() {
        return Geometry.class;
    }

    @Override
    public Class getExplorerNodeClass() {
        return JmeGeometry.class;
    }

    @Override
    public org.openide.nodes.Node[] createNodes(Object key, DataObject key2, boolean cookie) {
        JmeSpatialChildren children = new JmeSpatialChildren((com.jme3.scene.Spatial) key);
        children.setReadOnly(cookie);
        children.setDataObject(key2);
        return new org.openide.nodes.Node[]{new JmeGeometry((Geometry) key, children).setReadOnly(cookie)};
    }

    @Override
    public void propertyChange(String type, String name, final Object before, final Object after) {
        super.propertyChange(type, name, before, after);        
        if (!com.jme3.gde.core.properties.SceneExplorerProperty.PROP_INIT_CHANGE.equals(type)
                && ("Sky mode".equals(name) || "Texture layout".equals(name) || "Source mode".equals(name)
                    || "Sun binding".equals(name))) {
            SceneApplication.getApplication().enqueue(() -> {
                java.awt.EventQueue.invokeLater(() -> setSheet(createSheet()));
                return null;
            });
        }
        if (name.equals("Material")) {           
            java.awt.EventQueue.invokeLater(new Runnable() {

                public void run() {
                    try {
                        String beforeName = (before == null)? null : ((Material) before).getAssetName();
                        String afterName = (after == null)? null : ((Material) after).getAssetName();
                        SceneExplorerTopComponent.findInstance().swapMaterialChangeListener(JmeGeometry.this, beforeName, afterName);
                    } catch (Exception e) {
                        Exceptions.printStackTrace(e);
                    }
                }
            });


        }
    }

    public void setMaterial(final Material material) {
        if (material.getAssetName().equals(getKey())) {
            SceneApplication.getApplication().enqueue(new Callable<Object>() {

                public Object call() throws Exception {
                    geom.setMaterial(material);
                    return null;
                }
            });
        }
    }

    public Geometry getGeometry() {
        return geom;
    }

    public String getKey() {
        Material material = SceneApplication.getSourceMaterial(geom.getMaterial());
        return material == null ? null : material.getAssetName();
    }
}
