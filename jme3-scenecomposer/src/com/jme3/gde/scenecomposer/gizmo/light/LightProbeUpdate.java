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
import com.jme3.gde.scenecomposer.gizmo.light.shape.ProbeRadiusShape;
import com.jme3.light.LightProbe;
import com.jme3.light.OrientedBoxProbeArea;
import com.jme3.material.Material;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Geometry;
import com.jme3.scene.control.AbstractControl;
import com.jme3.scene.debug.WireBox;

/**
 * Synchronizes the editor outline with the authored area, including edits in Properties.
 * Spherical outlines turn around world Y toward the current viewport's camera.
 * 第一步：选中球形探针并绕它转动相机，一个竖环朝向镜头，另一个与它垂直。
 * 第二步：切换为盒形后，用旋转工具编辑实际影响范围。
 */
public class LightProbeUpdate extends AbstractControl {
    private final LightProbe probe;
    private final Quaternion localRotation = new Quaternion();
    private final Vector3f outlineScale = new Vector3f();
    private final Vector3f facingDirection = new Vector3f();
    private final Quaternion facingRotation = new Quaternion();

    public LightProbeUpdate(JmeLightProbe node) {
        probe = node.getLightProbe();
    }

    @Override
    protected void controlUpdate(float tpf) {
        LightProbeGizmo marker = (LightProbeGizmo) getSpatial();
        Geometry center = marker.getPickGeometry();
        if (probe.isReady()) {
            Material material = center.getMaterial();
            if (material.getMaterialDef().getMaterialParam("CubeMap") == null) {
                material = new Material(material.getMaterialDef().getAssetManager(), "Common/MatDefs/Misc/reflect.j3md");
                center.setMaterial(material);
            }
            material.setTexture("CubeMap", probe.getPrefilteredEnvMap());
        }

        Geometry outline = (Geometry) marker.getChild(1);
        Quaternion worldRotation = Quaternion.IDENTITY;
        if (probe.getArea() instanceof OrientedBoxProbeArea box) {
            if (!(outline.getMesh() instanceof WireBox)) {
                outline.setMesh(new WireBox(1, 1, 1));
            }
            worldRotation = box.getRotation();
            outlineScale.set(box.getExtent());
            if (!outline.getLocalRotation().isIdentity()) {
                outline.setLocalRotation(Quaternion.IDENTITY);
            }
        } else {
            if (!(outline.getMesh() instanceof ProbeRadiusShape)) {
                outline.setMesh(new ProbeRadiusShape());
            }
            float radius = probe.getArea().getRadius();
            outlineScale.set(radius, radius, radius);
        }
        if (marker.getParent() == null) {
            localRotation.set(worldRotation);
        } else {
            localRotation.set(marker.getParent().getWorldRotation()).inverseLocal().multLocal(worldRotation);
        }
        if (!localRotation.equals(marker.getLocalRotation())) {
            marker.silentLocalRotation(localRotation);
        }
        Vector3f scale = marker.getWorldTransform().getScale();
        outlineScale.set(outlineScale.x / Math.max(.000001f, Math.abs(scale.x)),
                outlineScale.y / Math.max(.000001f, Math.abs(scale.y)),
                outlineScale.z / Math.max(.000001f, Math.abs(scale.z)));
        if (!outlineScale.equals(outline.getLocalScale())) {
            outline.setLocalScale(outlineScale);
        }
    }

    @Override
    protected void controlRender(RenderManager rm, ViewPort vp) {
        if (probe.getArea() instanceof OrientedBoxProbeArea) {
            return;
        }
        var camera = vp.getCamera();
        LightProbeGizmo marker = (LightProbeGizmo) getSpatial();
        if (camera.isParallelProjection()) {
            facingDirection.set(camera.getDirection()).negateLocal();
        } else {
            facingDirection.set(camera.getLocation()).subtractLocal(marker.getWorldTranslation());
        }
        facingDirection.y = 0f;
        if (facingDirection.lengthSquared() < .00000001f) {
            // At the vertical axis the camera's horizontal basis supplies a stable yaw.
            facingDirection.set(camera.getLeft().z, 0f, -camera.getLeft().x);
        }
        facingRotation.lookAt(facingDirection.normalizeLocal(), Vector3f.UNIT_Y);
        localRotation.set(marker.getWorldRotation()).inverseLocal().multLocal(facingRotation);
        Geometry outline = (Geometry) marker.getChild(1);
        if (!localRotation.equals(outline.getLocalRotation())) {
            outline.setLocalRotation(localRotation);
            outline.updateGeometricState();
        }
    }
}
