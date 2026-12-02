package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.properties.preview.TexturePreview;
import java.beans.PropertyChangeListener;
import java.util.IdentityHashMap;
import java.util.Map;
import javax.swing.JButton;

/**
 * One cancellable preview per table button. All methods run on EDT.
 * 第一步：为图层表创建本对象；第二步：每个贴图按钮分别请求缩略图。
 * 第三步：传入 JTable 的 repaint 回调；渲染按钮不是实际子组件，图标变化需要重绘表格。
 * 第四步：重建表格或关闭编辑器时 clear，取消旧请求并释放预览资源。
 */
final class TerrainTexturePreviews {
    private final ProjectAssetManager assets;
    private final Runnable repaintOwner;
    private final Map<JButton, PropertyChangeListener> iconListeners = new IdentityHashMap<>();
    private final Map<JButton, TexturePreview> previews = new IdentityHashMap<>();

    TerrainTexturePreviews(ProjectAssetManager assets) {
        this(assets, () -> { });
    }

    TerrainTexturePreviews(ProjectAssetManager assets, Runnable repaintOwner) {
        this.assets = assets;
        this.repaintOwner = java.util.Objects.requireNonNull(repaintOwner);
    }

    void request(String key, JButton target) {
        TexturePreview preview = previews.get(target);
        if (preview == null) {
            preview = new TexturePreview(assets);
            previews.put(target, preview);
            PropertyChangeListener listener = event -> {
                // JTable renderers are stamps, not live children. setIcon only repaints the stamp.
                repaintOwner.run();
            };
            iconListeners.put(target, listener);
            target.addPropertyChangeListener("icon", listener);
        }
        target.setToolTipText(key);
        preview.requestPreview(key, "", 32, 32, target, null);
    }

    void remove(JButton target) {
        PropertyChangeListener listener = iconListeners.remove(target);
        if (listener != null) {
            target.removePropertyChangeListener("icon", listener);
        }
        TexturePreview preview = previews.remove(target);
        if (preview != null) {
            preview.cleanUp();
        }
    }

    void clear() {
        for (JButton target : new java.util.ArrayList<>(previews.keySet())) {
            remove(target);
        }
    }
}
