/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.gde.core.assets.AssetsLookupProvider;
import java.awt.BorderLayout;
import java.io.IOException;
import com.jme3.vt.ProjectPagePacks;
import java.awt.GridLayout;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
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
 * 第二步：打开项目属性 → 构建 → 虚拟纹理，勾选，选择页尺寸和偏移，点击 Apply，等待重建后重启游戏。
 * 第三步：取消勾选即可恢复默认加载。更改页尺寸时重建已有的 DDS 与光照图页包，
 * 保留手工配置的预算，不修改 J3O 和 3DViewer 的临时预览。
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

    private record Settings(Path assets, boolean enabled, int size, float bias) {
        static Settings read(Project project) throws IOException {
            Path root = ProjectAssetProperties.assetRoot(project, DIRECTORY);
            Properties settings = ProjectAssetProperties.properties(root.resolve(MARKER));
            return new Settings(root, Boolean.parseBoolean(settings.getProperty(ProjectPagePacks.ENABLED, "false").strip()),
                    ProjectPagePacks.pageSize(settings), ProjectPagePacks.lodBias(settings));
        }

        int store(Project project) throws IOException {
            if (!assets.equals(ProjectAssetProperties.assetRoot(project, DIRECTORY))) {
                throw new IOException(message("Vt.changed"));
            }
            Path marker = assets.resolve(MARKER);
            int count = ProjectPagePacks.apply(assets, enabled, size, bias);
            FileUtil.refreshFor(assets.toFile(), marker.toFile());
            return count;
        }
    }

    @Override
    public JComponent createComponent(ProjectCustomizer.Category category, Lookup context) {
        Project project = context.lookup(Project.class);
        JPanel panel = new JPanel(new BorderLayout(8, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JCheckBox enable = new JCheckBox(message("Vt.enable"));
        enable.setEnabled(false);
        JTextArea hint = new JTextArea(message("Pso.reading"), 4, 36);
        hint.setEditable(false);
        hint.setOpaque(false);
        hint.setFont(enable.getFont());
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        JPanel fields = new JPanel(new GridLayout(0, 2, 8, 8));
        JComboBox<Integer> sizes = new JComboBox<>(new Integer[]{64, 128, 256});
        JSpinner bias = new JSpinner(new SpinnerNumberModel(0d, -8d, 8d, .25d));
        JButton apply = new JButton(message("Vt.apply"));
        fields.add(enable);
        fields.add(new JLabel());
        fields.add(new JLabel(message("Vt.pageSize")));
        fields.add(sizes);
        fields.add(new JLabel(message("Vt.bias")));
        fields.add(bias);
        fields.add(new JLabel());
        fields.add(apply);
        panel.add(fields, BorderLayout.NORTH);
        sizes.setEnabled(false);
        bias.setEnabled(false);
        apply.setEnabled(false);
        panel.add(hint, BorderLayout.CENTER);
        new SwingWorker<Settings, Void>() {
            private volatile Settings selection;
            private Settings current;

            private Settings selected() {
                return new Settings(current.assets(), enable.isSelected(), (Integer) sizes.getSelectedItem(),
                        ((Number) bias.getValue()).floatValue());
            }

            private void busy(boolean running) {
                enable.setEnabled(!running);
                sizes.setEnabled(!running);
                bias.setEnabled(!running);
                apply.setEnabled(!running);
                category.setValid(!running);
            }

            private void save() {
                Settings next = selected();
                busy(true);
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
                            busy(false);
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
                    enable.setSelected(initial.enabled());
                    current = initial;
                    sizes.setSelectedItem(initial.size());
                    bias.setValue((double) initial.bias());
                    busy(false);
                    apply.addActionListener(event -> save());
                    hint.setText(message("Vt.hint"));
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
