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

import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.light.LightProbe;
import com.jme3.light.LightProbe.AreaType;
import com.jme3.light.OrientedBoxProbeArea;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.scene.Spatial;
import java.awt.EventQueue;
import java.beans.PropertyEditor;
import java.lang.reflect.InvocationTargetException;
import org.openide.nodes.PropertySupport;
import org.openide.nodes.Sheet;
import org.openide.util.Lookup;

/**
 * 第一步：选择 ReflectionProbe，使用 Position 调整世界空间捕获位置。
 * 第二步：默认球形影响范围使用 Radius；将 Influence shape 改为 OrientedBox
 * 后可分别调整三个半尺寸和旋转。移动捕获点后使用 Refresh maps 更新反射内容。
 * 第三步：撤销形状切换可恢复原来的半尺寸与朝向。保存场景会保留当前影响范围。
 * 第四步：Local specular intensity 在混合前调整本探针的反射强度。设为 1 恢复默认值，
 * 设为 0 仍保留覆盖范围。无需重新捕获，保存 J3O 即可保留设置。
 *
 * @author normenhansen
 */
@org.openide.util.lookup.ServiceProvider(service=SceneExplorerNode.class)
@SuppressWarnings({"unchecked", "rawtypes"})
public class JmeLightProbe extends JmeLight {
    protected LightProbe lightProbe;
    protected boolean HQBake;

    public JmeLightProbe() {
    }

    public JmeLightProbe(Spatial spatial, LightProbe lightProbe) {
        super(spatial, lightProbe);
        this.lightProbe = lightProbe;
        lookupContents.add(lightProbe);
        setName("ReflectionProbe");
    }

    public boolean isHQBake() {
        return HQBake;
    }

    public void setHQBake(boolean HQBake) {
        this.HQBake = HQBake;
    }

    @Override
    protected Sheet createSheet() {
        //TODO: multithreading..
        Sheet sheet = super.createSheet();
        Sheet.Set set = Sheet.createPropertiesSet();
        set.setDisplayName(org.openide.util.NbBundle.getMessage(JmeLightProbe.class,
                "ReflectionProbe.Title"));
        set.setName(LightProbe.class.getName());
        LightProbe obj = lightProbe;
        if (obj == null) {
            return sheet;
        }

        // The editor exposes reflection settings. Old SH data stays in the saved probe.
        set.put(makeProperty(obj, Vector3f.class, "getPosition", "setPosition", "Position"));
        var intensity = makeProperty(obj, float.class, "getIntensity", "setIntensity", "Local specular intensity");
        intensity.setShortDescription("Nonnegative, default 1. Scales this reflection before blending. "
                + "Dynamic GI with EnvironmentLight then scales the combined reflection. "
                + "Zero retains coverage. Disable the probe to remove its influence.");
        set.put(intensity);
        set.put(createAreaTypeProperty());
        if (obj.getAreaType() == AreaType.OrientedBox) {
            set.put(makeEmbedProperty(this, JmeLightProbe.class, Vector3f.class,
                    "getHalfExtents", "setHalfExtents", "Half extents"));
            set.put(makeEmbedProperty(this, JmeLightProbe.class, Quaternion.class,
                    "getAreaRotation", "setAreaRotation", "Rotation"));
        } else {
            set.put(makeEmbedProperty(this, JmeLightProbe.class, float.class,
                    "getSphereRadius", "setSphereRadius", "Radius"));
        }
        set.put(makeEmbedProperty(JmeLightProbe.this, JmeLightProbe.class, boolean.class, "isHQBake","setHQBake", "High Quality Bake?"));
        set.put(createButtonProperty());
        sheet.put(set);
        return sheet;

    }

    public LightProbe getLightProbe() {
        return lightProbe;
    }

    // Resolve the current area on each edit: changing shape recreates the engine area,
    // and older property edits can still be reached through the scene's undo history.
    public float getSphereRadius() {
        return lightProbe.getArea().getRadius();
    }

    public void setSphereRadius(float radius) {
        if (lightProbe.getAreaType() == AreaType.Spherical && Float.isFinite(radius) && radius > 0f) {
            lightProbe.getArea().setRadius(radius);
        }
    }

    public Vector3f getHalfExtents() {
        if (lightProbe.getArea() instanceof OrientedBoxProbeArea box) {
            return box.getExtent();
        }
        float radius = getSphereRadius();
        return new Vector3f(radius, radius, radius);
    }

    public void setHalfExtents(Vector3f extents) {
        if (lightProbe.getArea() instanceof OrientedBoxProbeArea box && Vector3f.isValidVector(extents)
                && extents.x > 0f && extents.y > 0f && extents.z > 0f) {
            box.setExtent(extents);
        }
    }

    public Quaternion getAreaRotation() {
        if (lightProbe.getArea() instanceof OrientedBoxProbeArea box) {
            return box.getRotation();
        }
        return Quaternion.IDENTITY;
    }

    public void setAreaRotation(Quaternion rotation) {
        if (lightProbe.getArea() instanceof OrientedBoxProbeArea box && rotation != null
                && Float.isFinite(rotation.norm()) && rotation.norm() > 0f) {
            box.setRotation(rotation.clone().normalizeLocal());
        }
    }

    private Property<AreaType> createAreaTypeProperty() {
        return new PropertySupport.ReadWrite<AreaType>("Influence shape", AreaType.class,
                "Influence shape", "Sphere radius or oriented box half extents and rotation.") {
            @Override
            public boolean canWrite() {
                return !isReadOnly();
            }

            @Override
            public AreaType getValue() {
                return lightProbe.getAreaType();
            }

            @Override
            public void setValue(AreaType type) {
                if (canWrite() && type != null) {
                    SceneApplication.getApplication().enqueue(() -> changeAreaType(type));
                }
            }
        };
    }

    private void changeAreaType(AreaType type) {
        AreaType previous = lightProbe.getAreaType();
        if (type == previous) {
            return;
        }
        Vector3f previousSize = getHalfExtents().clone();
        Quaternion previousRotation = getAreaRotation().clone();
        float radius = getSphereRadius();
        Vector3f size = new Vector3f(radius, radius, radius);
        applyAreaType(type, size, Quaternion.IDENTITY);
        SceneUndoRedoManager undo = Lookup.getDefault().lookup(SceneUndoRedoManager.class);
        if (undo != null) {
            undo.addEdit(this, new AbstractUndoableSceneEdit() {
                @Override
                public void sceneUndo() {
                    applyAreaType(previous, previousSize, previousRotation);
                }

                @Override
                public void sceneRedo() {
                    applyAreaType(type, size, Quaternion.IDENTITY);
                }
            });
        }
    }

    private void applyAreaType(AreaType type, Vector3f size, Quaternion rotation) {
        lightProbe.setAreaType(type);
        if (lightProbe.getArea() instanceof OrientedBoxProbeArea box) {
            box.setExtent(size);
            box.setRotation(rotation);
        } else {
            lightProbe.getArea().setRadius(size.x);
        }
        EventQueue.invokeLater(() -> {
            refreshProperties();
            fireSave(true);
        });
    }

    @Override
    public Class getExplorerObjectClass() {
        return LightProbe.class;
    }

    @Override
    public Class getExplorerNodeClass() {
        return JmeLightProbe.class;
    }
    
     private Property createButtonProperty() {
        return new PropertySupport.ReadWrite<Object>("update", Object.class, "Refresh maps", "Click here to refresh environment maps ") {
            JmeLightProbeButtonProperty pe;

            @Override
            public Object getValue() throws IllegalAccessException, InvocationTargetException {
                return "";
            }

            @Override
            public PropertyEditor getPropertyEditor() {
                if (pe == null) {
                    pe = new JmeLightProbeButtonProperty(JmeLightProbe.this, getSpatial());
                    // The property sheet supplies PropertyEnv via attachEnv; it is null here.
                }
                return pe;
            }

            @Override
            public void setValue(Object t) throws IllegalAccessException, IllegalArgumentException, InvocationTargetException {
            }
        };
    }
}
