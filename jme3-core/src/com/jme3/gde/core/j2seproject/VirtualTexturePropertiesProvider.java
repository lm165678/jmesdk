/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.gde.core.assets.AssetsLookupProvider;
import com.jme3.vt.ProjectPagePacks;
import com.jme3.vt.VtPoolSettings;
import java.awt.BorderLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.ui.support.ProjectCustomizer;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import static com.jme3.gde.core.j2seproject.PsoPropertiesPanelProvider.message;

/**
 * 第一步：在 Asset Browser 对模型或 DDS 选择 Build virtual textures。
 * 第二步：在项目属性 → 构建 → 虚拟纹理设置默认池边长、共享预算和每帧上传量。
 * 第三步：在按格式配置页中设置单独的边长，选择“继承”即可恢复默认。只有修改页尺寸会重建已有页包。
 * 第四步：点击 Apply，完成后重启游戏。在 3DViewer 切回 Lit 并关闭 VT 预览，再开启预览或选择 VT Pages。
 * EDT 上采集配置快照，后台读取或发布。保留未编辑的项目设置。
 */
@ProjectCustomizer.CompositeCategoryProvider.Registration(
        projectType = "org-netbeans-modules-java-j2seproject", category = "BuildCategory", position = 110)
public final class VirtualTexturePropertiesProvider implements ProjectCustomizer.CompositeCategoryProvider {
    private static final String DIRECTORY = "VT";
    private static final String MARKER = ProjectPagePacks.MARKER;

    @Override
    public ProjectCustomizer.Category createCategory(Lookup context) {
        Project project = context.lookup(Project.class);
        if (project == null || AssetsLookupProvider.getProperties(project).getProperty("assets.folder.name") == null) {
            return null;
        }
        return ProjectCustomizer.Category.create("jmeVT", message("Vt.category"), null);
    }

    private record Settings(Path assets, boolean enabled, int size, float bias, VtPoolSettings pools) {
        static Settings read(Project project) throws IOException {
            Path root = ProjectAssetProperties.assetRoot(project, DIRECTORY);
            Properties settings = ProjectAssetProperties.properties(root.resolve(MARKER));
            return new Settings(root, Boolean.parseBoolean(settings.getProperty(ProjectPagePacks.ENABLED, "false").strip()),
                    ProjectPagePacks.pageSize(settings), ProjectPagePacks.lodBias(settings), VtPoolSettings.from(settings));
        }

        int store(Project project) throws IOException {
            if (!assets.equals(ProjectAssetProperties.assetRoot(project, DIRECTORY))) {
                throw new IOException(message("Vt.changed"));
            }
            Path marker = assets.resolve(MARKER);
            int count = ProjectPagePacks.apply(assets, enabled, size, bias, pools);
            FileUtil.refreshFor(assets.toFile(), marker.toFile());
            return count;
        }
    }

    @Override
    public JComponent createComponent(ProjectCustomizer.Category category, Lookup context) {
        Project project = context.lookup(Project.class);
        JPanel panel = new JPanel(new BorderLayout(8, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JButton apply = new JButton(message("Vt.apply"));
        apply.setEnabled(false);
        var fields = new VtPoolPanel(error -> {
            category.setErrorMessage(error);
            category.setValid(error == null);
            apply.setEnabled(error == null);
        });
        panel.add(fields, BorderLayout.CENTER);
        JPanel footer = new JPanel(new BorderLayout(8, 0));
        JTextArea hint = VtPoolPanel.note(message("Pso.reading"), 2);
        JScrollPane status = new JScrollPane(hint);
        status.setBorder(null);
        status.getViewport().setOpaque(false);
        status.setOpaque(false);
        footer.add(status, BorderLayout.CENTER);
        footer.add(apply, BorderLayout.LINE_END);
        panel.add(footer, BorderLayout.SOUTH);
        new SwingWorker<Settings, Void>() {
            private volatile Settings selection;
            private Settings current;

            private Settings selected() {
                return new Settings(current.assets(), fields.enabledAtStartup(), fields.pageSize(),
                        fields.lodBias(), fields.pools());
            }

            private void save() {
                Settings next = selected();
                fields.setBusy(true);
                category.setValid(false);
                apply.setEnabled(false);
                hint.setText(message("Vt.working"));
                new SwingWorker<Integer, Void>() {
                    @Override
                    protected Integer doInBackground() throws IOException {
                        return next.store(project);
                    }

                    @Override
                    protected void done() {
                        try {
                            int count = get();
                            current = next;
                            hint.setText(message("Vt.saved", count));
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        } catch (ExecutionException error) {
                            hint.setText(message("Vt.error", error.getCause().getMessage()));
                        } finally {
                            fields.setBusy(false);
                        }
                    }
                }.execute();
            }

            @Override
            protected Settings doInBackground() throws IOException {
                return Settings.read(project);
            }

            @Override
            protected void done() {
                try {
                    Settings initial = get();
                    current = initial;
                    fields.load(initial.enabled(), initial.size(), initial.bias(), initial.pools());
                    apply.addActionListener(event -> save());
                    hint.setText(message("Vt.ready"));
                    category.setOkButtonListener(event -> {
                        Settings next = selected();
                        selection = current.equals(next) ? null : next;
                    });
                    category.setStoreListener(event -> {
                        Settings saved = selection;
                        if (saved != null) {
                            try {
                                saved.store(project);
                            } catch (IOException | RuntimeException error) {
                                DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                                        message("Vt.error", error.getMessage()), NotifyDescriptor.ERROR_MESSAGE));
                            }
                        }
                    });
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    hint.setText(message("Vt.error", interrupted.getMessage()));
                } catch (ExecutionException error) {
                    hint.setText(message("Vt.error", error.getCause().getMessage()));
                }
            }
        }.execute();
        return panel;
    }
}
