/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.gde.core.assets.AssetsLookupProvider;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.renderer.DepthPrePassMode;
import com.jme3.renderer.ProjectRenderSettings;
import com.jme3.scene.plugins.sdf.SDFGISettings;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Properties;
import java.util.function.BiFunction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.ui.support.ProjectCustomizer;
import org.netbeans.spi.project.ui.support.ProjectCustomizer.Category;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import static com.jme3.gde.core.j2seproject.PsoPropertiesPanelProvider.message;

/**
 * Project rendering pages share one top-level category, only for projects with assets.
 * The customizer creates a page on the EDT when selected. The pages sharing
 * Render/project.properties save their edits in the background.
 *
 * 第一步：打开项目属性 → Render，选择 Async Compute，勾选 Vulkan 异步计算队列。
 * 第二步：点 Apply 只保存当前页，OK 保存各页修改。取消勾选可恢复默认单队列。
 * 第三步：重启游戏以重新创建设备。队列设置不更改正在运行的 3DViewer。
 * DepthPrePass 和 RayFlux 会刷新预览。选 Auto 恢复自动深度预绘制，选 Disabled 强制关闭。
 * 第一步：Render → Shadows 勾选 TileBasedShadows，点光与聚光共用分块图集。
 * 第二步：Apply 后 3DViewer 默认跟随项目，游戏重启时读取。取消勾选恢复普通阴影。
 * 第一步：Render → GPU Scene LOD 勾选倍率，输入 1.25。第二步：应用后重启游戏。
 * 第三步：取消勾选恢复默认 1，场景单独指定的倍率保持生效。
 */
@ProjectCustomizer.CompositeCategoryProvider.Registration(
        projectType = "org-netbeans-modules-java-j2seproject", position = 150)
public final class RenderPropertiesProvider implements ProjectCustomizer.CompositeCategoryProvider {
    // Keep the tree, overview and lazy panel factories in the same display order.
    enum Page {
        PSO("jmePso", "Pso", new PsoPropertiesPanelProvider()::createComponent),
        VT("jmeVT", "Vt", new VirtualTexturePropertiesProvider()::createComponent),
        DEPTH("jmeDepthPrePass", "Render.depth", Panel::new),
        SHADOWS("jmeShadows", "Render.shadows", Panel::new),
        LOD("jmeGpuLod", "Render.lod", Panel::new),
        SDFGI("jmeSdfGi", "Render.sdfgi", Panel::new),
        ASYNC("jmeAsyncCompute", "Render.async", Panel::new);

        private final String id;
        private final String key;
        private final BiFunction<Category, Lookup, JComponent> factory;

        Page(String id, String key, BiFunction<Category, Lookup, JComponent> factory) {
            this.id = id;
            this.key = key;
            this.factory = factory;
        }

        Category category() {
            return Category.create(id, message(key + ".category"), null);
        }
    }

    static boolean supports(Lookup context) {
        Project project = context.lookup(Project.class);
        return project != null && AssetsLookupProvider.getProperties(project).getProperty("assets.folder.name") != null;
    }

    @Override
    public Category createCategory(Lookup context) {
        return supports(context) ? renderCategory() : null;
    }

    static Category renderCategory() {
        Category[] children = Arrays.stream(Page.values()).map(Page::category).toArray(Category[]::new);
        return Category.create("jmeRender", message("Render.category"), null, children);
    }

    @Override
    public JComponent createComponent(Category category, Lookup context) {
        if ("jmeRender".equals(category.getName())) {
            StringBuilder description = new StringBuilder(message("Render.overview"));
            for (Page page : Page.values()) {
                description.append("\n\n").append(message(page.key + ".category"))
                        .append(" — ").append(message(page.key + ".description"));
            }
            JTextArea overview = VtPoolPanel.note(description.toString(), 10);
            overview.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            overview.setCaretPosition(0);
            return new JScrollPane(overview);
        }
        for (Page page : Page.values()) {
            if (page.id.equals(category.getName())) {
                return page.factory.apply(category, context);
            }
        }
        throw new IllegalArgumentException(category.getName());
    }

    record Settings(Path assets, Properties values) {
        static Settings read(Project project) throws IOException {
            Path root = ProjectAssetProperties.assetRoot(project, ProjectRenderSettings.DIRECTORY);
            return new Settings(root, ProjectAssetProperties.properties(root.resolve(ProjectRenderSettings.ASSET)));
        }

        boolean hasRayFluxSettings() {
            return values.stringPropertyNames().stream().anyMatch(key -> key.startsWith("sdfgi."));
        }

        SDFGISettings rayFluxSettings() {
            if (!hasRayFluxSettings()) {
                return SdfGiFields.softwarePreset();
            }
            SDFGISettings settings = SDFGISettings.fromProperties(values);
            if (values.getProperty("sdfgi.shaderVoxelization") == null) {
                settings.setShaderVoxelization(true);
            }
            return settings;
        }

        Settings changes(Properties edited) {
            Properties changed = new Properties();
            changed.putAll(edited);
            changed.entrySet().removeAll(values.entrySet());
            return changed.isEmpty() ? null : new Settings(assets, changed);
        }

        // Multiple pages can have an Apply worker in flight. Merge into the latest
        // file under one lock so neither replaces the other page's changes.
        static synchronized void merge(Path file, Properties changed) throws IOException {
            Files.createDirectories(file.getParent());
            ProjectAssetProperties.checkDirectory(file.getParent());
            Properties current = ProjectAssetProperties.properties(file);
            current.putAll(changed);
            ProjectAssetProperties.publish(file, current);
        }

        void store(Project project) throws IOException {
            if (!assets.equals(ProjectAssetProperties.assetRoot(project, ProjectRenderSettings.DIRECTORY))) {
                throw new IOException(message("Vt.changed"));
            }
            Path file = assets.resolve(ProjectRenderSettings.ASSET);
            merge(file, values);
            FileUtil.refreshFor(file.getParent().toFile(), file.toFile());
            if (values.size() == 1 && values.containsKey(ProjectRenderSettings.VULKAN_ASYNC_COMPUTE)) {
                return;
            }
            SceneApplication app = SceneApplication.getExistingApplication();
            if (app != null) {
                app.refreshRenderSettings(project);
            }
        }
    }

    private static final class Panel extends JPanel {
        private final JComboBox<String> modes;
        private final JCheckBox asyncCompute;
        private final JCheckBox tiledShadows;
        private final JCheckBox lodEnabled;
        private final JTextField lodScale = new JTextField("1.0", 7);
        private final JButton apply = new JButton(message("Vt.apply"));
        private final JTextArea hint = new JTextArea(message("Pso.reading"), 5, 35);
        private final SdfGiFields sdfgi;
        private final Project project;
        private final Category category;
        private Settings saved;
        private volatile Settings selection;

        Panel(Category category, Lookup context) {
            super(new BorderLayout(8, 12));
            this.project = context.lookup(Project.class);
            this.category = category;
            setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            JPanel controls = new JPanel(new BorderLayout(8, 8));
            JPanel fields = new JPanel(new FlowLayout(FlowLayout.LEADING));
            asyncCompute = Page.ASYNC.id.equals(category.getName()) ? new JCheckBox(message("Render.async")) : null;
            tiledShadows = Page.SHADOWS.id.equals(category.getName()) ? new JCheckBox(message("Render.shadows")) : null;
            lodEnabled = Page.LOD.id.equals(category.getName()) ? new JCheckBox(message("Render.lod")) : null;
            if (lodEnabled != null) {
                modes = null;
                sdfgi = null;
                fields.add(lodEnabled);
                fields.add(lodScale);
                lodEnabled.addActionListener(event -> {
                    lodScale.setEnabled(lodEnabled.isSelected());
                    validateFields();
                });
                lodScale.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                    @Override
                    public void insertUpdate(javax.swing.event.DocumentEvent event) {
                        validateFields();
                    }

                    @Override
                    public void removeUpdate(javax.swing.event.DocumentEvent event) {
                        validateFields();
                    }

                    @Override
                    public void changedUpdate(javax.swing.event.DocumentEvent event) {
                        validateFields();
                    }
                });
            } else if (asyncCompute != null || tiledShadows != null) {
                modes = null;
                sdfgi = null;
                fields.add(tiledShadows != null ? tiledShadows : asyncCompute);
            } else if (Page.DEPTH.id.equals(category.getName())) {
                sdfgi = null;
                modes = new JComboBox<>();
                modes.addItem(ProjectRenderSettings.AUTO);
                for (DepthPrePassMode mode : DepthPrePassMode.values()) {
                    modes.addItem(mode.name());
                }
                fields.add(new JLabel(message("Render.depth")));
                fields.add(modes);
            } else {
                modes = null;
                sdfgi = new SdfGiFields(this::validateFields);
                controls.add(sdfgi, BorderLayout.NORTH);
            }
            fields.add(apply);
            hint.setLineWrap(true);
            hint.setWrapStyleWord(true);
            hint.setOpaque(false);
            hint.setEditable(false);
            hint.setFont(apply.getFont());
            controls.add(fields, BorderLayout.CENTER);
            controls.add(hint, BorderLayout.SOUTH);
            JPanel body = new JPanel(new BorderLayout());
            body.add(controls, BorderLayout.NORTH);
            JScrollPane scroll = new JScrollPane(body);
            scroll.setBorder(null);
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            add(scroll, BorderLayout.CENTER);
            apply.addActionListener(event -> loadOrApply(changes()));
            category.setOkButtonListener(event -> selection = changes());
            category.setStoreListener(event -> {
                Settings pending = selection;
                if (pending != null) {
                    try {
                        pending.store(project);
                    } catch (IOException | RuntimeException error) {
                        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                                message("Render.error", error.getMessage()), NotifyDescriptor.ERROR_MESSAGE));
                    }
                }
            });
            loadOrApply(null);
        }

        private Properties snapshot() {
            Properties values = new Properties();
            if (lodEnabled != null) {
                values.setProperty(ProjectRenderSettings.GPU_LOD_SCALE_ENABLED, Boolean.toString(lodEnabled.isSelected()));
                if (lodEnabled.isSelected()) {
                    float scale;
                    try {
                        scale = Float.parseFloat(lodScale.getText().trim());
                    } catch (NumberFormatException invalid) {
                        throw new IllegalArgumentException(message("Render.lod.invalid"));
                    }
                    if (!Float.isFinite(scale) || scale <= 0f) {
                        throw new IllegalArgumentException(message("Render.lod.invalid"));
                    }
                    values.setProperty(ProjectRenderSettings.GPU_LOD_SCALE, Float.toString(scale));
                }
            } else if (tiledShadows != null) {
                values.setProperty(ProjectRenderSettings.TILE_BASED_SHADOWS,
                        Boolean.toString(tiledShadows.isSelected()));
            } else if (asyncCompute != null) {
                values.setProperty(ProjectRenderSettings.VULKAN_ASYNC_COMPUTE,
                        Boolean.toString(asyncCompute.isSelected()));
            } else if (sdfgi == null) {
                values.setProperty(ProjectRenderSettings.DEPTH_PRE_PASS, (String) modes.getSelectedItem());
            } else {
                sdfgi.snapshot().writeTo(values);
            }
            return values;
        }

        private Settings changes() {
            return saved == null ? null : saved.changes(snapshot());
        }

        private void setEditable(boolean editable) {
            if (lodEnabled != null) {
                lodEnabled.setEnabled(editable);
                lodScale.setEnabled(editable && lodEnabled.isSelected());
            } else if (tiledShadows != null) {
                tiledShadows.setEnabled(editable);
            } else if (asyncCompute != null) {
                asyncCompute.setEnabled(editable);
            } else if (sdfgi == null) {
                modes.setEnabled(editable);
            } else {
                sdfgi.setEditable(editable);
            }
        }

        private void validateFields() {
            String error = null;
            try {
                snapshot();
            } catch (IllegalArgumentException invalid) {
                error = invalid.getMessage();
            }
            category.setErrorMessage(error);
            category.setValid(error == null);
            apply.setEnabled(error == null);
        }

        private void loadOrApply(Settings pending) {
            category.setValid(false);
            setEditable(false);
            apply.setEnabled(false);
            new SwingWorker<Settings, Void>() {
                @Override
                protected Settings doInBackground() throws IOException {
                    if (pending != null) {
                        pending.store(project);
                    }
                    return Settings.read(project);
                }

                @Override
                protected void done() {
                    try {
                        Settings loaded = get();
                        if (lodEnabled != null) {
                            String value = loaded.values().getProperty(ProjectRenderSettings.GPU_LOD_SCALE_ENABLED, "");
                            lodEnabled.setSelected(Boolean.parseBoolean(value.trim()));
                            lodScale.setText(Float.toString(ProjectRenderSettings.gpuLodThresholdScale(loaded.values())));
                            hint.setText(message("Render.lod.hint"));
                        } else if (tiledShadows != null) {
                            String value = loaded.values().getProperty(ProjectRenderSettings.TILE_BASED_SHADOWS, "");
                            tiledShadows.setSelected(Boolean.parseBoolean(value.trim()));
                            hint.setText(message("Render.shadows.hint"));
                        } else if (asyncCompute != null) {
                            String value = loaded.values().getProperty(ProjectRenderSettings.VULKAN_ASYNC_COMPUTE, "");
                            asyncCompute.setSelected(Boolean.parseBoolean(value.trim()));
                            hint.setText(message("Render.async.hint"));
                        } else if (sdfgi == null) {
                            DepthPrePassMode depth = ProjectRenderSettings.depthMode(loaded.values());
                            modes.setSelectedItem(depth == null ? ProjectRenderSettings.AUTO : depth.name());
                            hint.setText(message("Render.hint"));
                        } else {
                            sdfgi.load(loaded.rayFluxSettings());
                            hint.setText(message("Render.sdfgi.hint"));
                        }
                        // The first Apply must write the preset, including the sky flag.
                        // A sparse file with only sdfgi.enabled uses legacy sky integration.
                        saved = sdfgi != null && !loaded.hasRayFluxSettings()
                                ? loaded : new Settings(loaded.assets(), snapshot());
                        hint.setCaretPosition(0);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    } catch (java.util.concurrent.ExecutionException error) {
                        hint.setText(message("Render.error", error.getCause().getMessage()));
                    } catch (IllegalArgumentException invalid) {
                        hint.setText(message("Render.error", invalid.getMessage()));
                    } finally {
                        setEditable(saved != null);
                        apply.setEnabled(true);
                        category.setValid(true);
                    }
                }
            }.execute();
        }
    }
}
