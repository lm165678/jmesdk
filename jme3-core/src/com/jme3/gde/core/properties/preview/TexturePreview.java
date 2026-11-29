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
package com.jme3.gde.core.properties.preview;

import com.jme3.asset.TextureKey;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.material.Material;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Quad;
import com.jme3.texture.Texture;
import com.jme3.util.SkyFactory;
import java.util.concurrent.Callable;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;

/**
 * Asynchronous texture thumbnails. Local 2D images use CPU decoding and a
 * bounded per-preview cache; unsupported cubes/volumes retain renderer previews.
 * Request/cancel/cleanup are called on EDT, decoding runs on a bounded worker pool.
 * <pre>
 * // 第一步：在 EDT 上创建预览并请求图像；不启动场景渲染器处理普通 2D 图。
 * TexturePreview preview = new TexturePreview(assets);
 * preview.requestPreview(path, path, 450, 450, imageLabel, infoLabel);
 * // 第二步：选择文件夹时取消请求；关闭窗口时释放资源。
 * preview.cancelPreview();
 * preview.cleanUp();
 * </pre>
 *
 * @author Nehon
 */
public class TexturePreview implements SceneListener {

    private final ProjectAssetManager assetManager;
    private JComponent picPreview;
    private volatile long revision;
    private volatile PreviewRequest latestRequest;
    private boolean closed;
    private static final org.openide.util.RequestProcessor worker = new org.openide.util.RequestProcessor("Texture CPU preview", 2, true);
    private org.openide.util.RequestProcessor.Task pending;
    private final java.util.Map<String, CpuFrame> cache = new java.util.LinkedHashMap<>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, CpuFrame> entry) {
            return size() > 16;
        }
    };
    private record CpuFrame(java.awt.image.BufferedImage image, int width, int height) {
    }

    /** Invalidates queued work when a selection clears or this preview closes. */
    public void cancelPreview() {
        revision++;
        latestRequest = null;
        if (pending != null) {
            pending.cancel();
        }
    }

    // Decode common local 2D assets without waiting for the scene render queue.
    // 第一步：选择纹理；后台选取合适的 mip 并解码。第二步：仅发布最后一次选择。
    private CpuFrame cpuFrame(String name, int width, int height) throws Exception {
        org.openide.filesystems.FileObject root = assetManager.getAssetFolder();
        org.openide.filesystems.FileObject file = root == null ? null : root.getFileObject(name);
        java.io.File local = file == null ? null : org.openide.filesystems.FileUtil.toFile(file);
        java.io.File directory = root == null ? null : org.openide.filesystems.FileUtil.toFile(root);
        if (directory != null && assetManager.isUseGeneratedTextures()
                && java.nio.file.Files.isRegularFile(directory.toPath().resolve(com.jme3.gde.texturetools.GeneratedTextures.MANIFEST))) {
            java.nio.file.Path generated = new com.jme3.gde.texturetools.GeneratedTextures(directory.toPath()).resolve(name);
            if (generated != null) {
                local = generated.toFile();
            }
        }
        if (local == null) {
            return null;
        }
        String key = local.getCanonicalPath() + ":" + local.lastModified() + ":" + local.length() + ":" + width + ":" + height;
        CpuFrame cached;
        synchronized (cache) {
            cached = cache.get(key);
        }
        if (cached != null) {
            return cached;
        }
        java.awt.image.BufferedImage image;
        int originalWidth;
        int originalHeight;
        String extension = local.getName().toLowerCase(java.util.Locale.ROOT);
        if (extension.endsWith(".dds") || extension.endsWith(".astc")) {
            var data = com.jme3.gde.texturetools.CompressedTexture.read(local.toPath());
            int level = 0;
            while (level + 1 < data.levels() && (data.mipWidth(level) > width * 2
                    || data.mipHeight(level) > height * 2)) {
                level++;
            }
            originalWidth = data.mipWidth(0);
            originalHeight = data.mipHeight(0);
            image = data.preview(level, com.jme3.gde.texturetools.TextureToolchain.installed());
        } else if (extension.matches(".*\\.(png|jpe?g|bmp|gif)$")) {
            image = javax.imageio.ImageIO.read(local);
            if (image == null) {
                return null;
            }
            originalWidth = image.getWidth();
            originalHeight = image.getHeight();
        } else {
            return null;
        }
        double scale = Math.min(1.0, Math.min((double) width / image.getWidth(), (double) height / image.getHeight()));
        if (scale < 1.0) {
            var fitted = new java.awt.image.BufferedImage(Math.max(1, (int) Math.round(image.getWidth() * scale)),
                    Math.max(1, (int) Math.round(image.getHeight() * scale)), java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D graphics = fitted.createGraphics();
            try {
                graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.drawImage(image, 0, 0, fitted.getWidth(), fitted.getHeight(), null);
            } finally {
                graphics.dispose();
            }
            image = fitted;
        }
        CpuFrame result = new CpuFrame(image, originalWidth, originalHeight);
        synchronized (cache) {
            cache.put(key, result);
        }
        return result;
    }
    private Geometry quad;
    private Geometry quad3D;
    private Material material;
    private Material material3D;

    public TexturePreview(ProjectAssetManager assetManager) {
        this.assetManager = assetManager;

    }

    private void initRenderer() {
        if (material != null) {
            return;
        }
        Quad quadMesh = new Quad(4.5f, 4.5f);
        Quad quadMesh3D = new Quad(4.5f, 4.5f);
        quadMesh3D.scaleTextureCoordinates(new Vector2f(4, 4));
        quad = new Geometry("previewQuad", quadMesh);
        quad.setLocalTranslation(new Vector3f(-2.25f, -2.25f, 0));
        quad3D = new Geometry("previewQuad", quadMesh3D);
        quad3D.setLocalTranslation(new Vector3f(-2.25f, -2.25f, 0));
        material3D = new Material(assetManager, "com/jme3/gde/core/properties/preview/tex3DThumb.j3md");
        material3D.setFloat("InvDepth", 1f / 16f);
        material3D.setInt("Rows", 4);
        material = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        SceneApplication.getApplication().addSceneListener(this);
    }

    public void requestPreview(final String textureName, final String displayName, final int width, final int height, final JComponent picLabel, final JLabel infoLabel) {

        cancelPreview();
        if (closed) {
            return;
        }
        long token = revision;
        picPreview = picLabel;
        clearPreview();
        if (infoLabel != null) {
            infoLabel.setText(" Creating preview...");
        }
        pending = worker.post(() -> {
            if (token != revision) {
                return;
            }
            CpuFrame frame = null;
            try {
                frame = cpuFrame(textureName, width, height);
            } catch (Exception failure) {
                // Cubes, volumes and unsupported codecs retain the renderer path.
            }
            CpuFrame ready = frame;
            java.awt.EventQueue.invokeLater(() -> {
                if (closed || token != revision) {
                    return;
                }
                if (ready != null) {
                    ImageIcon icon = new ImageIcon(ready.image());
                    if (picLabel instanceof JLabel label) {
                        label.setIcon(icon);
                    } else if (picLabel instanceof JButton button) {
                        button.setIcon(icon);
                    }
                    if (infoLabel != null) {
                        infoLabel.setText(" " + displayName + "    w : " + ready.width() + "    h : " + ready.height());
                    }
                } else {
                    requestRenderedPreview(textureName, displayName, width, height, picLabel, infoLabel, token);
                }
            });
        }, 0, width >= 400 ? Thread.MAX_PRIORITY : Thread.NORM_PRIORITY);
    }

    private void requestRenderedPreview(String textureName, String displayName, int width, int height,
            JComponent picLabel, JLabel infoLabel, long token) {
        initRenderer();
        picPreview = picLabel;
        clearPreview();
        if (infoLabel != null) {
            infoLabel.setText(" Creating preview...");
        }

        SceneApplication.getApplication().enqueue(new Callable<Void>() {

            @Override
            public Void call() throws Exception {
                try {
                    if (closed || token != revision) {
                        return null;
                    }
                    TextureKey key = new TextureKey(textureName);
                    Texture t = assetManager.loadTexture(key);
                    Spatial geom = quad;
                    if (null != key.getTextureTypeHint()) switch (key.getTextureTypeHint()) {
                        case TwoDimensional -> {
                            material.setTexture("ColorMap", t);
                            geom.setMaterial(material);
                            setLabel(token, infoLabel, displayName, t.getImage().getWidth(),  t.getImage().getHeight(), -1);
                        }
                        case ThreeDimensional -> {
                            geom = quad3D;
                            material3D.setTexture("Texture", t);
                            geom.setMaterial(material3D);
                            setLabel(token, infoLabel, displayName + " (Texture3D)", t.getImage().getWidth(),  t.getImage().getHeight(),  t.getImage().getDepth());
                        }
                        case CubeMap -> {
                            geom = SkyFactory.createSky(assetManager, textureName, SkyFactory.EnvMapType.CubeMap);
                            setLabel(token, infoLabel, displayName + " (CubeMap)", t.getImage().getWidth(),  t.getImage().getHeight(),  -1);
                        }
                        default -> {
                        }
                    }

                    if (closed || token != revision) {
                        return null;
                    }
                    PreviewRequest request = new PreviewRequest(TexturePreview.this, geom, width, height);
                    latestRequest = request;
                    request.getCameraRequest().setLocation(new Vector3f(0, 0, 5.3f));
                    request.getCameraRequest().setLookAt(new Vector3f(0, 0, 0), Vector3f.UNIT_Y.mult(-1));
                    SceneApplication.getApplication().createPreview(request);

                    return null;
                } catch (Exception failure) {
                    java.awt.EventQueue.invokeLater(() -> {
                        if (!closed && token == revision && infoLabel != null) {
                            infoLabel.setText(" Preview unavailable: " + failure.getMessage());
                        }
                    });
                    return null;
                }
            }

        });
    }

    public void cleanUp() {
        closed = true;
        cancelPreview();
        if (material != null) {
            SceneApplication.getApplication().removeSceneListener(this);
        }
        worker.post(() -> {
            synchronized (cache) {
                cache.clear();
            }
        });
    }

    @Override
    public void sceneOpened(SceneRequest request) {
    }

    @Override
    public void sceneClosed(SceneRequest request) {
    }

    private void setLabel(final long token, final JLabel label, final String text, final int width, final int height, final int depth) {

        java.awt.EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (!closed && token == revision && label != null) {
                    String labText = " " + text + "    w : " + width + "    h : " + height;
                    if (depth > 0) {
                        labText += "    d : " + depth;
                    }
                    label.setText(labText);
                }
            }
        });
    }

    private void clearPreview() {
        if (picPreview instanceof JLabel) {
            ((JLabel) picPreview).setIcon(null);
        }
        if (picPreview instanceof JButton) {
            ((JButton) picPreview).setIcon(null);
        }
    }

    @Override
    public void previewCreated(final PreviewRequest request) {
        java.awt.EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (!closed && request == latestRequest && request.getRequester() == TexturePreview.this) {
                    final ImageIcon icon = new ImageIcon(request.getImage());
                    if (picPreview instanceof JLabel) {
                        ((JLabel) picPreview).setIcon(icon);
                    }
                    if (picPreview instanceof JButton) {
                        ((JButton) picPreview).setIcon(icon);
                    }
                }
            }
        });
    }
}
