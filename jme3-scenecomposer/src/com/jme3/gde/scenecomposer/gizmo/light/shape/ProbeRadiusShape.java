 /*
 * Copyright (c) 2009-2015 jMonkeyEngine
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 * * Redistributions of source code must retain the above copyright
 *   notice, this list of conditions and the following disclaimer.
 *
 * * Redistributions in binary form must reproduce the above copyright
 *   notice, this list of conditions and the following disclaimer in the
 *   documentation and/or other materials provided with the distribution.
 *
 * * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *   may be used to endorse or promote products derived from this software
 *   without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 * TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 * PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.scenecomposer.gizmo.light.shape;

import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.math.FastMath;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.VertexBuffer.Type;
import com.jme3.util.BufferUtils;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/**
 * A spherical reflection-probe outline with one horizontal and two perpendicular vertical great circles.
 * 第一步：选中球形反射探针，用一个水平环和两个互相垂直的竖直环观察影响范围。
 * 第二步：转动相机，竖环会随镜头调整水平朝向。第三步：缩放调整实际半径。
 *
 * @author nehon
 */
public class ProbeRadiusShape extends Mesh {

    private static final int RADIAL_SAMPLES = 64;

    public ProbeRadiusShape() {
        FloatBuffer positions = BufferUtils.createVector3Buffer(3 * RADIAL_SAMPLES);
        ShortBuffer indices = BufferUtils.createShortBuffer(3 * RADIAL_SAMPLES * 2);
        for (int circle = 0; circle < 3; circle++) {
            int first = circle * RADIAL_SAMPLES;
            for (int sample = 0; sample < RADIAL_SAMPLES; sample++) {
                float angle = FastMath.TWO_PI * sample / RADIAL_SAMPLES;
                float a = FastMath.cos(angle);
                float b = FastMath.sin(angle);
                if (circle == 0) {
                    positions.put(a).put(b).put(0);
                } else if (circle == 1) {
                    positions.put(0).put(a).put(b);
                } else {
                    positions.put(b).put(0).put(a);
                }
                indices.put((short) (first + sample));
                indices.put((short) (first + (sample + 1) % RADIAL_SAMPLES));
            }
        }
        setMode(Mode.Lines);
        setBuffer(Type.Position, 3, positions);
        setBuffer(Type.Index, 2, indices);
        updateBound();
        setStatic();
    }

    /**
     * Creates the editor outline; local scale supplies the probe's world radius.
     *
     * @param assetManager the asset manager
     * @return the spherical influence outline
     */
    public static Geometry createShape(AssetManager assetManager) {
        Geometry geom = new Geometry("BoundingDebug", new ProbeRadiusShape());

        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.getAdditionalRenderState().setWireframe(true);
        mat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        mat.getAdditionalRenderState().setDepthWrite(false);
        mat.getAdditionalRenderState().setDepthTest(false);
        mat.setColor("Color", ColorRGBA.Orange);
        mat.getAdditionalRenderState().setLineWidth(2f);
        geom.setQueueBucket(RenderQueue.Bucket.Transparent);
        geom.setCullHint(com.jme3.scene.Spatial.CullHint.Never);
        geom.setMaterial(mat);
        return geom;
    }
}
