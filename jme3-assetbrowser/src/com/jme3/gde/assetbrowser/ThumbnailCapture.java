package com.jme3.gde.assetbrowser;

import com.jme3.renderer.RenderManager;
import com.jme3.renderer.TextureUnitException;
import com.jme3.renderer.rgi.RGIRenderer;
import com.jme3.scene.Mesh;
import com.jme3.scene.VertexBuffer;
import com.jme3.shader.Shader;
import com.jme3.shader.Uniform;
import com.jme3.shader.bufferobject.BufferObject;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.TextureImage;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Consumer;

/**
 * One forward capture on the private thumbnail device. The context outlives
 * the job. Track actual bindings, including generated meshes and overrides,
 * rather than guessing ownership from the source model's material parameters.
 * Never install this facade on the shared viewer or inspector.
 *
 * 第一步：在缩略图渲染线程创建，使用独立资产和本次任务的 manager。
 * 第二步：等待预热及读回完成，在同一线程关闭预览，最后关闭本次捕获。
 */
final class ThumbnailCapture extends RGIRenderer implements AutoCloseable {
    private final Set<FrameBuffer> targets = identities();
    private final Set<Shader> shaders = identities();
    private final Set<VertexBuffer> vertices = identities();
    private final Set<BufferObject> blocks = identities();
    private final Set<Image> images = identities();
    private final FrameBuffer previous;
    private boolean closed;
    final RenderManager manager;

    ThumbnailCapture(ThumbnailRenderer app) {
        super(((RGIRenderer) app.getRenderer()).getRGI());
        previous = getCurrentFrameBuffer();
        manager = new RenderManager(this);
        manager.setTimer(app.getTimer());
        manager.render(0f, false);
    }

    private static <T> Set<T> identities() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    @Override
    public void setFrameBuffer(FrameBuffer target) {
        if (target != null && target != previous) {
            targets.add(target);
            remember(target.getDepthTarget());
            for (int i = 0; i < target.getNumColorTargets(); i++) {
                remember(target.getColorTarget(i));
            }
        }
        super.setFrameBuffer(target);
    }

    private void remember(FrameBuffer.RenderBuffer attachment) {
        if (attachment != null && attachment.getTexture() != null) {
            images.add(attachment.getTexture().getImage());
        }
    }

    @Override
    public void prepareShader(Shader shader) {
        shaders.add(shader);
        super.prepareShader(shader);
    }

    @Override
    public void setTexture(int unit, Texture texture) throws TextureUnitException {
        if (texture != null) {
            images.add(texture.getImage());
        }
        super.setTexture(unit, texture);
    }

    @Override
    public int setTextureParameter(int unit, Texture texture, Uniform uniform, boolean bindless)
            throws TextureUnitException {
        if (texture != null) {
            images.add(texture.getImage());
        }
        return super.setTextureParameter(unit, texture, uniform, bindless);
    }

    @Override
    public void setTextureImage(int unit, TextureImage texture) throws TextureUnitException {
        if (texture != null) {
            images.add(texture.getImage());
        }
        super.setTextureImage(unit, texture);
    }

    @Override
    public void renderMesh(Mesh mesh, int lod, int count, VertexBuffer[] instances) {
        vertices.addAll(mesh.getBufferList());
        if (mesh.getNumLodLevels() > 0) {
            vertices.add(mesh.getLodLevel(lod));
        }
        if (instances != null) {
            Collections.addAll(vertices, instances);
        }
        super.renderMesh(mesh, lod, count, instances);
    }

    @Override
    public void updateBufferData(VertexBuffer buffer) {
        vertices.add(buffer);
        super.updateBufferData(buffer);
    }

    @Override
    public void setUniformBufferObject(int binding, BufferObject buffer) {
        blocks.add(buffer);
        super.setUniformBufferObject(binding, buffer);
    }

    @Override
    public void setShaderStorageBufferObject(int binding, BufferObject buffer) {
        blocks.add(buffer);
        super.setShaderStorageBufferObject(binding, buffer);
    }

    private static <T> void release(Set<T> resources, Consumer<T> delete) {
        resources.remove(null);
        resources.forEach(delete);
        resources.clear();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            manager.cleanupRenderPaths();
        } finally {
            super.setFrameBuffer(previous);
            // Release dependent draw bindings before retiring their storage.
            release(targets, this::deleteFrameBuffer);
            release(shaders, this::deleteShader);
            release(vertices, this::deleteBuffer);
            release(blocks, this::deleteBuffer);
            release(images, this::deleteImage);
        }
    }
}
