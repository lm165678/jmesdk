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
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.light.Light;
import com.jme3.scene.Spatial;
import java.awt.Image;
import java.io.IOException;
import javax.swing.Action;
import org.openide.actions.DeleteAction;
import org.openide.nodes.Children;
import org.openide.nodes.Node;
import org.openide.nodes.Sheet;
import org.openide.util.Exceptions;
import org.openide.util.actions.SystemAction;

/**
 *
 * Managed shadow strength workflow:
 * 第一步：选择方向光、点光或聚光灯，打开 Shadows 属性组。
 * 第二步：Shadow strength (0..1) 默认 1；0.5 减弱遮挡，0 无遮挡。
 * 第三步：恢复 1 回到原有完整阴影；保存场景后偏好随灯光保存。
 * 此参数不改变 GI 数据或其他灯；重新烘焙仍使用完整遮挡。
 * 第四步：在 SceneComposer 开启 Volumetric Fog，按灯调节 Volumetric Scattering Intensity。
 * 默认 1，设为 0 只关闭该灯的雾散射。每盏灯可以独立请求 Cast Volumetric Shadow。
 * Changes use the existing embedded-property render-thread mutation path.
 *
 * @author normenhansen
 */
@org.openide.util.lookup.ServiceProvider(service = SceneExplorerNode.class)
@SuppressWarnings({"unchecked", "rawtypes"})
public class JmeLight extends AbstractSceneExplorerNode {

    private Spatial spatial;
    private Light light;
    private static Image smallImage = IconList.lightYellow.getImage();

    public JmeLight() {
    }

    public JmeLight(Spatial spatial, Light light) {
        super(Children.LEAF);
        this.spatial = spatial;
        this.light = light;
        lookupContents.add(light);
        lookupContents.add(this);
        setName("Light");
    }

    @Override
    protected void fireSave(boolean modified) {
        Node parent = getParentNode();
        if (parent instanceof AbstractSceneExplorerNode) {
            AbstractSceneExplorerNode par=(AbstractSceneExplorerNode)parent;
            par.fireSave(modified);
        }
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
    protected Sheet createSheet() {
        //TODO: multithreading..
        Sheet sheet = Sheet.createDefault();
        Sheet.Set set = Sheet.createPropertiesSet();
        set.setDisplayName("Light");
        set.setName(Light.class.getName());
        Light obj = light;
        if (obj == null) {
            return sheet;
        }

        createFields(Light.class, set, obj);
        set.remove("Mobility");
        set.put(makeProperty(obj, com.jme3.scene.Mobility.class, "getMobility", "setMobility", "Mobility"));
        // We don't want the user to mess with them
        set.remove("Frustum Check Needed");
        set.remove("Intersects Frustum");
        set.remove("Volumetric Scattering Intensity");
        set.remove("Cast Volumetric Shadow");
        set.remove("Contact Shadows");
        set.remove("Source Angle");
        set.remove("Source Radius");
        set.remove("Packed Source Size");
        if (obj.getType() == Light.Type.Ambient || obj.getType() == Light.Type.Probe) {
            set.remove("Cast Shadow");
        }
        set.remove("Intensity");
        if (obj.getType() != Light.Type.Probe && obj.getType() != Light.Type.Sky) {
            var intensity = makeProperty(obj, float.class, "getIntensity", "setIntensity", "Intensity");
            intensity.setShortDescription("Scale the light without changing its color. 1 is the default. 0 emits no light.");
            set.put(intensity);
        }
        sheet.put(set);
        if (obj instanceof com.jme3.light.DirectionalLight || obj instanceof com.jme3.light.PointLight
                || obj instanceof com.jme3.light.SpotLight) {
            Sheet.Set shadows = Sheet.createPropertiesSet();
            shadows.setName("ManagedShadows");
            shadows.setDisplayName("Shadows");
            // 第一步：打开 FPP 的 Screen Space Shadow。第二步：为指定灯光勾选 Contact Shadows。
            var contact = makeProperty(obj, boolean.class, "isContactShadows", "setContactShadows", "Contact Shadows");
            contact.setShortDescription("Trace short shadows on deferred receivers when Screen Space Shadow is enabled in FPP. Independent of shadow maps.");
            shadows.put(contact);
            var size = obj instanceof com.jme3.light.DirectionalLight
                    ? makeProperty(obj, float.class, "getSourceAngle", "setSourceAngle", "Source Angle")
                    : makeProperty(obj, float.class, "getSourceRadius", "setSourceRadius", "Source Radius");
            size.setShortDescription("PBR highlights only. Full angle in degrees or local radius in world units. Zero disables.");
            set.put(size);
            var settings = obj.getShadowSettings();
            Class<?> type = com.jme3.shadow.LightShadowSettings.class;
            shadows.put(makeEmbedProperty(settings, type, int.class, "getMapSize", "setMapSize", "Resolution (64-4096)"));
            // 阴影强度默认 1；0 无遮挡，调低只影响该灯直射光，不修改 GI 烘焙。
            shadows.put(makeEmbedProperty(settings, type, float.class, "getStrength", "setStrength", "Shadow strength (0..1)"));
            shadows.put(makeEmbedProperty(settings, type, int.class, "getFilterRadius", "setFilterRadius", "PCF radius (0 / 1 / 2)"));
            shadows.put(makeEmbedProperty(settings, type, float.class, "getDepthBias", "setDepthBias", "Depth bias"));
            shadows.put(makeEmbedProperty(settings, type, float.class, "getNormalBias", "setNormalBias", "Normal bias"));
            var meshLod = makeEmbedProperty(settings, type, boolean.class, "isMeshCameraLod", "setMeshCameraLod",
                    "Shadow camera LOD for ordinary meshes");
            meshLod.setShortDescription("At zero bias, opt ordinary meshes into shadow camera LOD. "
                    + "Instances always use shadow camera LOD. Nonzero bias applies to both.");
            shadows.put(meshLod);
            var lodBias = makeEmbedProperty(settings, type, float.class, "getLodBias", "setLodBias", "Shadow LOD bias");
            lodBias.setShortDescription("All cascades and faces of this light, -8 to 8. "
                    + "0 preserves ordinary mesh LOD unless opted in, +1 halves the effective size for coarser LOD, -1 doubles it for finer detail.");
            shadows.put(lodBias);
            if (obj instanceof com.jme3.light.DirectionalLight) {
                shadows.put(makeEmbedProperty(settings, type, int.class, "getCascadeCount", "setCascadeCount", "Cascades (1-4)"));
                shadows.put(makeEmbedProperty(settings, type, float.class, "getSplitLambda", "setSplitLambda", "Split lambda (0-1)"));
                shadows.put(makeEmbedProperty(settings, type, float.class, "getShadowDistance", "setShadowDistance", "Shadow distance"));
            }
            sheet.put(shadows);
            Sheet.Set volumetric = Sheet.createPropertiesSet();
            volumetric.setName("VolumetricFog");
            volumetric.setDisplayName("Volumetric Fog");
            var scattering = FogProperty.create(this, obj, float.class, "getVolumetricScatteringIntensity",
                    "setVolumetricScatteringIntensity", "Volumetric Scattering Intensity", FogProperty::nonnegative);
            scattering.setShortDescription("Scale this light's contribution to fog. 1 is the default. 0 turns off fog lighting for this light.");
            volumetric.put(scattering);
            var cast = makeProperty(obj, boolean.class, "isCastVolumetricShadow",
                    "setCastVolumetricShadow", "Cast Volumetric Shadow");
            cast.setShortDescription("Use this light's managed shadow map in fog. Enable Cast Shadow as well. If no map is available, fog lighting is unshadowed.");
            volumetric.put(cast);
            sheet.put(volumetric);
        }
        return sheet;

    }

    @Override
    public Action[] getActions(boolean context) {
        return new SystemAction[]{
                    //                    SystemAction.get(CopyAction.class),
                    //                    SystemAction.get(CutAction.class),
                    //                    SystemAction.get(PasteAction.class),
                    SystemAction.get(DeleteAction.class)
                };
    }

    @Override
    public boolean canDestroy() {
        return !isReadOnly();
    }

    /**
     * Deletes this light and its owning sky, if present, on the render thread.
     * 第一步：使用 SkyFactory 创建天空，保留 EnvironmentLightControl 的对象绑定。
     * 第二步：删除 Sky 或 EnvironmentLight；一次撤销恢复配对对象与父节点位置。
     * 不按名称匹配。J3O 保存重载保持关联；无关联的独立灯光仅删除自身。
     * Initial deletion is asynchronous; scene undo/redo follows the shared edit contract.
     */
    @Override
    public void destroy() throws IOException {
        if (!canDestroy()) {
            throw new IOException("Read-only lights cannot be deleted.");
        }
        final Node explorerParent = getParentNode();
        final SceneApplication application = SceneApplication.getApplication();
        final com.jme3.gde.core.scene.SceneRequest request = application.getCurrentSceneRequest();
        application.enqueue(() -> {
            if (application.getCurrentSceneRequest() != request) {
                return null;
            }
            boolean attached = false;
            for (Light candidate : spatial.getLocalLightList()) {
                attached |= candidate == light;
            }
            if (!attached) {
                return null;
            }
            record Attachment(Spatial sky, com.jme3.scene.Node parent, int index) {
            }
            java.util.List<Attachment> skies = new java.util.ArrayList<>();
            spatial.depthFirstTraversal(child -> {
                com.jme3.environment.EnvironmentLightControl control = child.getControl(
                        com.jme3.environment.EnvironmentLightControl.class);
                if (control != null && control.getLight() == light && child.getParent() != null) {
                    skies.add(new Attachment(child, child.getParent(), child.getParent().getChildIndex(child)));
                }
            });
            Runnable refresh = () -> {
                if (explorerParent instanceof AbstractSceneExplorerNode owner) {
                    owner.fireSave(true);
                }
                if (explorerParent instanceof JmeNode node) {
                    node.refresh(false);
                }
            };
            for (Attachment attachment : skies) {
                attachment.sky().removeFromParent();
            }
            spatial.removeLight(light);
            org.openide.util.Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class)
                    .addEdit(this, new com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit() {
                @Override
                public void sceneUndo() {
                    for (Attachment attachment : skies) {
                        attachment.parent().attachChildAt(attachment.sky(),
                                Math.min(attachment.index(), attachment.parent().getQuantity()));
                    }
                    boolean present = false;
                    for (Light candidate : spatial.getLocalLightList()) {
                        present |= candidate == light;
                    }
                    if (!present) {
                        spatial.addLight(light);
                    }
                }
                @Override
                public void sceneRedo() {
                    for (Attachment attachment : skies) {
                        attachment.sky().removeFromParent();
                    }
                    spatial.removeLight(light);
                }
                @Override
                public void awtUndo() {
                    refresh.run();
                }
                @Override
                public void awtRedo() {
                    refresh.run();
                }
            });
            java.awt.EventQueue.invokeLater(refresh);
            return null;
        });
    }

    public Spatial getSpatial() {
        return spatial;
    }
    
    @Override
    public Class getExplorerObjectClass() {
        return Light.class;
    }

    @Override
    public Class getExplorerNodeClass() {
        return JmeLight.class;
    }
    
    protected void setModified(){
        java.awt.EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                fireSave(true);
            }
        });
    }
}
