package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.post.WorldSettings;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.GridLayout;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JPanel;

/**
 * 第一步：在 SceneComposer 展开 Baked Lightmaps。
 * 第二步：Use Lightmap mipmaps 默认勾选，使用已烘焙的 mip。
 * 第三步：取消勾选恢复原图采样，无需重烘焙。未包含 mip 的旧贴图始终采样原图。
 * 第四步：Directional indirect Lightmaps 默认勾选，使用已烘焙的方向数据。
 * 取消勾选立即恢复原 RGB Lightmap。无方向数据的接收体保持原效果。
 * 第五步：切 Dynamic 调好各 Volume 的 GI intensity，点击 Apply / Regen Lightmaps。
 * 使用已有 Probe 数据重新合成单张图，保留直接光照/阴影，不重烘焙 Probe。
 * 保持原 Mobility，切 Static 查看；Ctrl+Z 撤销，Ctrl+S 保存引用及场景级开关。
 */
final class EditorLightmapPanel extends JPanel implements SceneListener {
    private final JCheckBox useMipmaps = new JCheckBox("Use Lightmap mipmaps", WorldSettings.DEFAULT_LIGHTMAP_MIP_ENABLED);
    private final JCheckBox useDirectional = new JCheckBox("Directional indirect Lightmaps", WorldSettings.DEFAULT_DIRECTIONAL_LIGHTMAP_ENABLED);
    private SceneRequest scene;
    private boolean regenerating;
    private final JButton regenerate = new JButton("Apply / Regen Lightmaps");

    private final RadiosityBakePanel offline;
    private final LightmapAdjustmentPanel adjustment = new LightmapAdjustmentPanel();

    EditorLightmapPanel(Runnable clear, java.util.function.Consumer<Runnable> applyRegeneration,
            RadiosityBakePanel.Start start) {
        super(new BorderLayout(0, 4));
        useMipmaps.setEnabled(false);
        useMipmaps.setToolTipText("Use prebaked mip levels when available. Older maps continue using their original resolution.");
        useMipmaps.addActionListener(event -> apply(useMipmaps.isSelected(),
                WorldSettings::isLightmapMipEnabled, WorldSettings::setLightmapMipEnabled));
        useDirectional.setEnabled(false);
        useDirectional.setToolTipText("Use baked indirect direction data when available. Switch off for the original RGB Lightmap.");
        useDirectional.addActionListener(event -> apply(useDirectional.isSelected(),
                WorldSettings::isDirectionalLightmapEnabled, WorldSettings::setDirectionalLightmapEnabled));
        JPanel options = new JPanel(new GridLayout(0, 1));
        var baker = new javax.swing.JComboBox<>(new String[]{"Probe GI", "Radiosity"});
        var select = new JPanel(new GridLayout(1, 2));
        select.add(new javax.swing.JLabel("Baker"));
        select.add(baker);
        options.add(select);
        options.add(useMipmaps);
        options.add(useDirectional);
        var header = new JPanel(new BorderLayout(0, 4));
        header.add(options, BorderLayout.NORTH);
        header.add(adjustment, BorderLayout.CENTER);
        add(header, BorderLayout.NORTH);
        JButton clearLightmaps = new JButton("Clear Scene Lightmaps...");
        clearLightmaps.setToolTipText("Clear Probe GI and Radiosity Lightmap references. Keep UV2, probes and files. Ctrl+Z restores the bindings.");
        clearLightmaps.addActionListener(event -> clear.run());
        regenerate.setEnabled(false);
        regenerate.setToolTipText("Recompose one Lightmap per receiver using existing Probe data and current Volume intensities. Mobility and Probe data are kept.");
        regenerate.addActionListener(event -> {
            regenerating = true;
            regenerate.setEnabled(false);
            applyRegeneration.accept(() -> {
                regenerating = false;
                regenerate.setEnabled(scene != null && isDisplayable());
            });
        });
        offline = new RadiosityBakePanel(start, busy -> {
            baker.setEnabled(!busy);
            clearLightmaps.setEnabled(!busy);
        });
        // Keep only the selected panel in the layout. A CardLayout reserves
        // the height of the full bake inspector even in the small probe panel.
        add(regenerate, BorderLayout.CENTER);
        add(clearLightmaps, BorderLayout.SOUTH);
        baker.addActionListener(event -> {
            remove(regenerate);
            remove(offline);
            add(baker.getSelectedIndex() == 0 ? regenerate : offline, BorderLayout.CENTER);
            revalidate();
            repaint();
        });
    }

    private void apply(boolean enabled, Predicate<WorldSettings> current, BiConsumer<WorldSettings, Boolean> update) {
        SceneRequest request = scene;
        if (request == null) {
            return;
        }
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            if (app.getCurrentSceneRequest() != request) {
                return null;
            }
            var root = request.getRootNode();
            WorldSettings world = root.getControl(WorldSettings.class);
            if ((world == null || current.test(world)) == enabled) {
                return null;
            }
            if (world == null) {
                world = new WorldSettings();
                world.setDisplayOutput(WorldSettings.DisplayOutput.Application);
                root.addControl(world);
            }
            update.accept(world, enabled);
            EventQueue.invokeLater(() -> request.getDataObject().setModified(true));
            return null;
        });
    }

    private void refresh() {
        SceneApplication app = SceneApplication.getApplication();
        app.enqueue(() -> {
            SceneRequest request = app.getCurrentSceneRequest();
            boolean editable = request != null && request.getRootNode() != null && request.getDataObject() != null
                    && request.getJmeNode() != null && !request.getJmeNode().isReadOnly();
            WorldSettings world = request == null || request.getRootNode() == null
                    ? null : request.getRootNode().getControl(WorldSettings.class);
            var values = LightmapAdjustmentPanel.Values.read(world);
            boolean mipmaps = world == null ? WorldSettings.DEFAULT_LIGHTMAP_MIP_ENABLED : world.isLightmapMipEnabled();
            boolean directional = world == null ? WorldSettings.DEFAULT_DIRECTIONAL_LIGHTMAP_ENABLED : world.isDirectionalLightmapEnabled();
            EventQueue.invokeLater(() -> {
                if (isDisplayable() && app.getCurrentSceneRequest() == request) {
                    scene = editable ? request : null;
                    offline.setScene(scene);
                    adjustment.bind(scene, values);
                    regenerate.setEnabled(editable && !regenerating);
                    useMipmaps.setSelected(mipmaps);
                    useMipmaps.setEnabled(editable);
                    useDirectional.setSelected(directional);
                    useDirectional.setEnabled(editable);
                }
            });
            return null;
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        SceneApplication.getApplication().addSceneListener(this);
        refresh();
    }

    @Override
    public void removeNotify() {
        SceneApplication.getApplication().removeSceneListener(this);
        scene = null;
        adjustment.bind(null, LightmapAdjustmentPanel.Values.read(null));
        useMipmaps.setEnabled(false);
        useDirectional.setEnabled(false);
        regenerate.setEnabled(false);
        super.removeNotify();
    }

    @Override
    public void sceneOpened(SceneRequest request) {
        refresh();
    }

    @Override
    public void sceneClosed(SceneRequest request) {
        refresh();
    }

    @Override
    public void previewCreated(PreviewRequest request) {
    }
}
