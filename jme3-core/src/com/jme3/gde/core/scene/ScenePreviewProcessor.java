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
package com.jme3.gde.core.scene;

import com.jme3.gde.core.sceneexplorer.nodes.JmeSpatial;
import com.jme3.light.PointLight;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.post.SceneProcessor;
import com.jme3.profile.AppProfiler;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Node;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image.Format;
import com.jme3.util.BufferUtils;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.nio.ByteBuffer;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 *
 * Read previews on the render thread in the native RGBA8 attachment format.
 * Consumers retain their existing row orientation and receive an independent
 * ABGR image on the EDT.
 * <pre>{@code
 * // 第一步：在场景线程准备预览物体，未指定尺寸时使用 120 × 120。
 * PreviewRequest request = new PreviewRequest(this, geometry);
 * // 第二步：提交预览请求，在已注册的 SceneListener.previewCreated 中读取图像。
 * SceneApplication.getApplication().createPreview(request);
 * }</pre>
 * @author normenhansen
 */
public class ScenePreviewProcessor implements SceneProcessor {

    private int width = 120, height = 120;
    private ByteBuffer cpuBuf = BufferUtils.createByteBuffer(width * height * 4);
    protected Node previewNode = new Node("Preview Node");
    protected JmeSpatial previewSpat = null;
    private FrameBuffer offBuffer;
    private ViewPort offView;
    private Camera offCamera;
    private final ConcurrentLinkedQueue<PreviewRequest> previewQueue = new ConcurrentLinkedQueue<PreviewRequest>();
    private PreviewRequest currentPreviewRequest;    
    private PointLight light;
    private final com.jme3.light.DirectionalLight materialLight = new com.jme3.light.DirectionalLight();
    private com.jme3.light.SkyLight materialEnvironment;
    private final java.util.List<com.jme3.light.Light> savedPreviewLights = new java.util.ArrayList<>();

    private void applyMaterialLighting(PreviewRequest request) {
        if (request.materialLightDirection == null) {
            return;
        }
        for (com.jme3.light.Light existing : previewNode.getLocalLightList()) {
            savedPreviewLights.add(existing);
        }
        previewNode.getLocalLightList().clear();
        materialLight.setDirection(request.materialLightDirection);
        previewNode.addLight(materialLight);
        if (request.materialEnvironment) {
            if (materialEnvironment == null) {
                try {
                    com.jme3.scene.Spatial environment = SceneApplication.getApplication().getAssetManager()
                            .loadModel("com/jme3/gde/core/sceneviewer/pbrenv.j3o");
                    materialEnvironment = com.jme3.light.SkyLight.fromEnvironment((com.jme3.light.LightProbe) environment.getLocalLightList().get(0));
                } catch (RuntimeException error) {
                    java.util.logging.Logger.getLogger(getClass().getName()).log(
                            java.util.logging.Level.WARNING, "Preview environment unavailable; using direct light", error);
                }
            }
            if (materialEnvironment != null) {
                previewNode.addLight(materialEnvironment);
            }
        }
    }

    private void restorePreviewLighting() {
        if (currentPreviewRequest.materialLightDirection != null) {
            previewNode.getLocalLightList().clear();
            for (com.jme3.light.Light saved : savedPreviewLights) {
                previewNode.addLight(saved);
            }
            savedPreviewLights.clear();
        }
    }

    public void addRequest(PreviewRequest request) {
        previewQueue.add(request);
    }

    // Called on the render thread. Requests arriving later run on the next tick.
    void prepareFrame() {
        PreviewRequest next;
        while ((next = previewQueue.peek()) != null && next.isCancelled()) {
            previewQueue.poll();
        }
        offView.setEnabled(next != null);
    }

    private void update(float tpf) {
        previewNode.updateLogicalState(tpf);
        previewNode.updateGeometricState();
    }

    public void setupPreviewView() {
        if (offCamera == null) {
            offCamera = new Camera(width, height);
        } else {
            offCamera.resize(width, height, true);
        }

        // create a pre-view. a view that is rendered before the main view
        if (offView == null) {
            offView = SceneApplication.getApplication().getRenderManager().createPreView("Offscreen View", offCamera);
            ColorRGBA color = new ColorRGBA();
            color.setAsSrgb(0.25f, 0.25f, 0.25f, 1.0f);
            offView.setBackgroundColor(color);
            offView.setClearFlags(true, true, true);
            offView.addProcessor(this);
            // setup framebuffer's scene
            light = new PointLight();
            light.setPosition(offCamera.getLocation());
            light.setColor(ColorRGBA.White);
            previewNode.addLight(light);

            // attach the scene to the viewport to be rendered
            offView.attachScene(previewNode);
        }

        cpuBuf = BufferUtils.createByteBuffer(width * height * 4);

        // create offscreen framebuffer        
        offBuffer = new FrameBuffer(width, height, 0);

        //setup framebuffer's cam
        offCamera.setFrustumPerspective(45f, 1f, 1f, 1000f);
        offCamera.setLocation(new Vector3f(5f, 5f, 5f));
        offCamera.lookAt(new Vector3f(0f, 0f, 0f), Vector3f.UNIT_Y);

        //setup framebuffer to use texture
        offBuffer.setDepthBuffer(Format.Depth);        
        offBuffer.setColorBuffer(Format.RGBA8);
        offBuffer.setSrgb(true);

        //set viewport to render to offscreen framebuffer
        offView.setOutputFrameBuffer(offBuffer);


    }

    @Override
    public void initialize(RenderManager rm, ViewPort vp) {
       
    }

    @Override
    public void reshape(ViewPort vp, int i, int i1) {
    }

    @Override
    public boolean isInitialized() {
        return true;
    }

    @Override
    public void preFrame(float f) {
        do {
            currentPreviewRequest = previewQueue.poll();
        } while (currentPreviewRequest != null && currentPreviewRequest.isCancelled());
        if (currentPreviewRequest != null) {
            boolean reInit = false;
            if (currentPreviewRequest.getCameraRequest().getWidth() != width) {
                reInit = true;
                width = currentPreviewRequest.getCameraRequest().getWidth();
            }
            if (currentPreviewRequest.getCameraRequest().getHeight() != height) {
                reInit = true;
                height = currentPreviewRequest.getCameraRequest().getHeight();
            }
            if (reInit) {
                setupPreviewView();
            }
            applyMaterialLighting(currentPreviewRequest);
            previewNode.attachChild(currentPreviewRequest.getSpatial());
            if (currentPreviewRequest.getCameraRequest().location != null) {
                offCamera.setLocation(currentPreviewRequest.getCameraRequest().location);
                light.setPosition(currentPreviewRequest.getCameraRequest().location);
            }
            if (currentPreviewRequest.getCameraRequest().rotation != null) {
                offCamera.setRotation(currentPreviewRequest.getCameraRequest().rotation);
            }
            if (currentPreviewRequest.getCameraRequest().lookAt != null) {
                offCamera.lookAt(currentPreviewRequest.getCameraRequest().lookAt, currentPreviewRequest.getCameraRequest().up);
            }
        }
        update(f);
    }

    @Override
    public void postQueue(RenderQueue rq) {
    }

    @Override
    public void postFrame(FrameBuffer fb) {
        if (currentPreviewRequest == null) {
            return;
        }
        SceneApplication app = SceneApplication.getApplication();
        PreviewRequest request = currentPreviewRequest;
        try {
            if (request.isCancelled()) {
                return;
            }
            // Vulkan requires a matching attachment format. Keep the existing
            // row order because consumers such as Asset Browser flip it themselves.
            cpuBuf.clear();
            app.getRenderer().readFrameBufferWithFormat(offBuffer, cpuBuf, Format.RGBA8);
            cpuBuf.clear();
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_4BYTE_ABGR);
            byte[] pixels = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
            cpuBuf.get(pixels);
            for (int i = 0; i < pixels.length; i += 4) {
                byte red = pixels[i];
                byte green = pixels[i + 1];
                pixels[i] = pixels[i + 3];
                pixels[i + 1] = pixels[i + 2];
                pixels[i + 2] = green;
                pixels[i + 3] = red;
            }
            request.setImage(image);
        } finally {
            previewNode.detachAllChildren();
            restorePreviewLighting();
            currentPreviewRequest = null;
        }
        app.notifyPreview(request);
    }

    @Override
    public void setProfiler(AppProfiler profiler) {
        /* We don't support profiling yet */
    }

    @Override
    public void cleanup() {
    }
}
