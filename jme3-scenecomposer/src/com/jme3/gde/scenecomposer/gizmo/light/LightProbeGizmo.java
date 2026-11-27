/*
 *  Copyright (c) 2009-2018 jMonkeyEngine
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
package com.jme3.gde.scenecomposer.gizmo.light;

import com.jme3.gde.core.sceneexplorer.nodes.JmeLightProbe;
import com.jme3.gde.scenecomposer.gizmo.NodeCallback;
import com.jme3.light.LightProbe;
import com.jme3.light.OrientedBoxProbeArea;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;

/**
 * Maps the editor handles to a reflection probe's capture position and influence area.
 * The probe stores world coordinates. The marker is attached to an editor-only parent.
 * <p>
 * 第一步：选择反射探针，用移动工具改变捕获点。第二步：球形探针缩放改变半径；
 * 在属性中选择 OrientedBox 后，可以旋转范围或沿单轴改变半尺寸。
 * 第三步：移动后如需更新反射内容，使用 Refresh maps，再保存场景。
 */
public class LightProbeGizmo extends NodeCallback {

    private final LightProbe probe;

    LightProbeGizmo(JmeLightProbe node) {
        super("Reflection Probe", true, false, false);
        probe = node.getLightProbe();
    }

    public boolean supportsRotation() {
        return probe.getArea() instanceof OrientedBoxProbeArea;
    }

    /** Only the center marker should intercept viewport picks. */
    public Geometry getPickGeometry() {
        return (Geometry) getChild(0);
    }

    @Override
    public void onTranslation(Vector3f oldTranslation, Vector3f newTranslation) {
        // NodeCallback delivers the requested local position before applying it.
        var parent = getParent();
        probe.setPosition(parent == null ? newTranslation : parent.localToWorld(newTranslation, null));
    }

    @Override
    public void onRotation(Quaternion oldRotation, Quaternion newRotation) {
        if (probe.getArea() instanceof OrientedBoxProbeArea box) {
            var parent = getParent();
            box.setRotation(parent == null ? newRotation : parent.getWorldRotation().mult(newRotation));
            silentLocalRotation(newRotation);
        }
    }

    @Override
    public void onResize(Vector3f oldScale, Vector3f newScale) {
        // Zero extent makes the shader's inverse-radius calculation singular.
        Vector3f extent = new Vector3f(Math.max(.001f, newScale.x),
                Math.max(.001f, newScale.y), Math.max(.001f, newScale.z));
        if (probe.getArea() instanceof OrientedBoxProbeArea box) {
            box.setExtent(extent);
        } else {
            probe.getArea().setRadius(LightGizmoFactory.scaleToRadius(extent));
        }
    }

    // Handles edit dimensions in world units. The fixed-size center icon does not inherit them.
    @Override
    public Vector3f getLocalScale() {
        if (probe.getArea() instanceof OrientedBoxProbeArea box) {
            return box.getExtent().clone();
        }
        float radius = probe.getArea().getRadius();
        return new Vector3f(radius, radius, radius);
    }

    @Override
    public Vector3f getWorldScale() {
        return getLocalScale();
    }
}
