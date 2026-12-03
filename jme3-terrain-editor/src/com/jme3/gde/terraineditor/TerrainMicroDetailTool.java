package com.jme3.gde.terraineditor;

import com.jme3.asset.AssetManager;
import com.jme3.asset.TextureKey;
import com.jme3.material.Material;
import com.jme3.texture.Texture;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import javax.swing.*;

/**
 * Per-layer procedural detail authoring; computation and file IO use SwingWorker.
 * 第一步：在 Surface layers 选中图层，点击 Generate detail maps。
 * 第二步：设置材质类型、尺寸、颗粒与高度，点击 Preview 查看同源三张图。
 * 第三步：Save and apply 输出新资源并提交一次可撤销的材质修改。
 * 第四步：在 World Settings / Terrain surface 启用细节；关闭恢复原着色。
 * Height export does not displace vertices. Optional POM replaces the selected
 * layer's height only after array compatibility validation. Undo retains files
 * for redo. This dialog never enables the global scene switch implicitly.
 */
final class TerrainMicroDetailTool {
    record Saved(Path folder, TerrainMicroDetailGenerator.Options options, boolean applyHeight,
                 Texture detailTexture, Texture heightTexture) { }

    static void show(Material snapshot, int layer, Path assetRoot, AssetManager assets, Consumer<Saved> apply, Runnable remove) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Open detail tool on EDT");
        }
        JDialog dialog = new JDialog((java.awt.Frame) null, "Generate terrain detail — layer " + layer, false);
        JPanel form = new JPanel(new GridLayout(0, 2, 8, 6));
        JComboBox<TerrainMicroDetailGenerator.Profile> profile = new JComboBox<>(TerrainMicroDetailGenerator.Profile.values());
        Texture existing = TerrainMaterialSupport.texture(snapshot, "DetailMap_" + layer);
        if (existing == null && TerrainMaterialSupport.isAdvanced(snapshot)) {
            existing = (Texture) snapshot.getParamValue("DetailTextureArray");
        }
        int resolution = existing == null ? 512 : existing.getImage().getWidth();
        JComboBox<Integer> sizes = new JComboBox<>(new Integer[]{128, 256, 512, 1024, 2048});
        sizes.setSelectedItem(resolution);
        sizes.setEnabled(existing == null);
        JSpinner seed = new JSpinner(new SpinnerNumberModel(1L, Long.MIN_VALUE, Long.MAX_VALUE, 1L));
        JSpinner tile = number(.5, .01, 100, .1);
        JSpinner grain = number(.025, .0001, 100, .005);
        JSpinner height = number(2, 0, 100, .5);
        JSpinner roughness = number(.8, 0, 1, .05);
        add(form, "Material profile", profile);
        add(form, "Resolution (array layers must match)", sizes);
        add(form, "Seed", seed);
        add(form, "Tile width (metres)", tile);
        add(form, "Grain spacing (metres)", grain);
        add(form, "Height amplitude (mm)", height);
        add(form, "Standalone roughness mean", roughness);
        JCheckBox pom = new JCheckBox("Replace layer height and enable POM", false);
        pom.setToolTipText("Optional; changes the base layer height. Existing incompatible compressed arrays are rejected atomically.");
        JPanel previews = new JPanel(new GridLayout(1, 3, 8, 0));
        JLabel[] images = {new JLabel(), new JLabel(), new JLabel()};
        String[] names = {"Normal RGB / Roughness variation A", "Roughness", "Height (16-bit)"};
        for (int i = 0; i < images.length; i++) {
            JLabel image = images[i];
            image.setHorizontalAlignment(SwingConstants.CENTER);
            image.setPreferredSize(new java.awt.Dimension(220, 220));
            JPanel card = new JPanel(new BorderLayout(0, 8));
            card.add(image, BorderLayout.CENTER);
            JLabel caption = new JLabel(names[i], SwingConstants.CENTER);
            caption.setToolTipText(names[i]);
            card.add(caption, BorderLayout.SOUTH);
            previews.add(card);
        }
        JLabel status = new JLabel("Procedural approximation; not scan reconstruction. Enable World Settings / Terrain surface to render detail.");
        status.setToolTipText(status.getText());
        JButton preview = new JButton("Preview");
        JButton save = new JButton("Save and apply");
        JButton close = new JButton("Close");
        JButton clear = new JButton("Remove detail map");
        clear.setEnabled(snapshot.getParam("DetailMap_" + layer) != null);
        clear.addActionListener(event -> {
            remove.run();
            dialog.dispose();
        });
        JPanel actions = new JPanel();
        actions.add(pom);
        actions.add(preview);
        actions.add(save);
        actions.add(clear);
        actions.add(close);
        JPanel south = new JPanel(new BorderLayout(8, 8));
        south.add(status, BorderLayout.NORTH);
        south.add(actions, BorderLayout.SOUTH);
        JPanel content = new JPanel(new BorderLayout(12, 12));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(form, BorderLayout.NORTH);
        content.add(previews, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        SwingWorker<?, ?>[] running = new SwingWorker<?, ?>[1];
        boolean openGl = ((Number) snapshot.getParamValue("NormalType")).floatValue() > 0;
        java.awt.event.ActionListener generate = event -> {
            boolean publish = event.getSource() == save;
            TerrainMicroDetailGenerator.Options options;
            boolean heightSelected = pom.isSelected();
            try {
                for (JSpinner spinner : new JSpinner[]{seed, tile, grain, height, roughness}) {
                    spinner.commitEdit();
                }
                options = new TerrainMicroDetailGenerator.Options(
                        (TerrainMicroDetailGenerator.Profile) profile.getSelectedItem(),
                        (Integer) sizes.getSelectedItem(), ((Number) seed.getValue()).longValue(),
                        value(tile), value(grain), value(height) / 1000f, value(roughness), openGl);
            } catch (Exception failure) {
                status.setText(failure.getMessage());
                return;
            }
            preview.setEnabled(false);
            save.setEnabled(false);
            clear.setEnabled(false);
            status.setText(publish ? "Generating and saving new assets…" : "Generating preview…");
            SwingWorker<TerrainMicroDetailGenerator.Result, Void> worker = new SwingWorker<>() {
                private Path saved;
                private ImageIcon[] icons;
                private Saved prepared;

                @Override
                protected TerrainMicroDetailGenerator.Result doInBackground() throws Exception {
                    var result = TerrainMicroDetailGenerator.generate(options, this::isCancelled);
                    BufferedImage opaque = new BufferedImage(options.resolution(), options.resolution(), BufferedImage.TYPE_INT_RGB);
                    for (int y = 0; y < opaque.getHeight(); y++) {
                        for (int x = 0; x < opaque.getWidth(); x++) {
                            opaque.setRGB(x, y, result.detail().getRGB(x, y) | 0xff000000);
                        }
                    }
                    BufferedImage[] maps = {opaque, result.roughness(), result.height()};
                    icons = new ImageIcon[maps.length];
                    for (int i = 0; i < maps.length; i++) {
                        BufferedImage scaled = new BufferedImage(220, 220, BufferedImage.TYPE_INT_RGB);
                        var graphics = scaled.createGraphics();
                        try {
                            graphics.drawImage(maps[i], 0, 0, 220, 220, null);
                        } finally {
                            graphics.dispose();
                        }
                        icons[i] = new ImageIcon(scaled);
                    }
                    if (publish && !isCancelled()) {
                        saved = result.save(assetRoot);
                        org.openide.filesystems.FileUtil.refreshFor(saved.toFile());
                        prepared = prepare(assets, assetRoot, saved, options, heightSelected);
                    }
                    return result;
                }

                @Override
                protected void done() {
                    if (!dialog.isDisplayable()) {
                        return;
                    }
                    preview.setEnabled(true);
                    save.setEnabled(true);
                    clear.setEnabled(snapshot.getParam("DetailMap_" + layer) != null);
                    try {
                        get();
                        for (int i = 0; i < icons.length; i++) {
                            images[i].setIcon(icons[i]);
                            images[i].setHorizontalTextPosition(SwingConstants.CENTER);
                            images[i].setVerticalTextPosition(SwingConstants.BOTTOM);
                        }
                        status.setText(saved == null ? "Preview ready. Packed alpha adds roughness variation; original base roughness is retained."
                                : "Saved: " + assetRoot.relativize(saved));
                        status.setToolTipText(status.getText());
                        if (saved != null) {
                            apply.accept(prepared);
                        }
                    } catch (CancellationException ignored) {
                        status.setText("Cancelled");
                    } catch (Exception failure) {
                        status.setText("Failed: " + (failure.getCause() == null ? failure.getMessage() : failure.getCause().getMessage()));
                    }
                }
            };
            running[0] = worker;
            worker.execute();
        };
        preview.addActionListener(generate);
        save.addActionListener(generate);
        close.addActionListener(event -> dialog.dispose());
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent event) {
                if (running[0] != null) {
                    running[0].cancel(true);
                }
            }
        });
        dialog.pack();
        dialog.setMinimumSize(dialog.getSize());
        dialog.setLocationRelativeTo(null);
        dialog.setVisible(true);
    }

    /** Called on the scene thread; candidate is a clone owned by the undo edit. */
    static void configure(Material candidate, int layer, AssetManager assets, Path root, Saved saved) {
        if (!Boolean.TRUE.equals(candidate.getParamValue("TerrainSurfaceFeatures"))
                || !Boolean.TRUE.equals(candidate.getParamValue("TerrainWorldMapping"))) {
            throw new IllegalArgumentException("Generated files were saved. Enable Surface features and World mapping in Material settings before applying metre-based detail.");
        }
        TerrainMaterialSupport.setTexture(candidate, "DetailMap_" + layer, saved.detailTexture());
        float baseTile = ((Number) candidate.getParamValue("WorldTileSize_" + layer)).floatValue();
        candidate.setFloat("MicroDetailTiling_" + layer, baseTile / saved.options().tileMetres());
        candidate.setFloat("MicroNormalStrength_" + layer, 1f);
        candidate.setFloat("DetailRoughnessStrength_" + layer, .15f);
        if (saved.applyHeight()) {
            // Height sampling shares the independently authored microdetail frequency.
            TerrainMaterialSupport.setTexture(candidate, "HeightMap_" + layer, saved.heightTexture());
            candidate.setFloat("HeightMapTiling_" + layer, baseTile / saved.options().tileMetres());
            candidate.setBoolean("TerrainParallax", true);
            candidate.setFloat("ParallaxDepth_" + layer, saved.options().amplitudeMetres());
        }
    }

    /** File decoding belongs to the worker before queueing a material edit. */
    static Saved prepare(AssetManager assets, Path root, Path folder,
                         TerrainMicroDetailGenerator.Options options, boolean height) {
        String relative = root.toAbsolutePath().normalize().relativize(folder).toString().replace('\\', '/');
        return new Saved(folder, options, height, load(assets, relative + "/detail-normal-roughness.png"),
                height ? load(assets, relative + "/height-16.png") : null);
    }

    private static Texture load(AssetManager assets, String path) {
        TextureKey key = new TextureKey(path, false);
        key.setGenerateMips(true);
        Texture texture = assets.loadTexture(key);
        texture = texture.clone();
        texture.setImage(texture.getImage().clone());
        texture.getImage().setColorSpace(com.jme3.texture.image.ColorSpace.Linear);
        texture.setWrap(Texture.WrapMode.Repeat);
        texture.setMinFilter(Texture.MinFilter.Trilinear);
        return texture;
    }

    private static JSpinner number(double value, double minimum, double maximum, double step) {
        return new JSpinner(new SpinnerNumberModel(value, minimum, maximum, step));
    }

    private static float value(JSpinner spinner) {
        return ((Number) spinner.getValue()).floatValue();
    }

    private static void add(JPanel panel, String text, JComponent control) {
        panel.add(new JLabel(text));
        panel.add(control);
    }
}
