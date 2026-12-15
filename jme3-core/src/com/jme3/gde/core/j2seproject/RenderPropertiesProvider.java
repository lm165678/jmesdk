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
import java.util.Properties;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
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
 * 第一步：打开项目属性 → Build → Render，选择 Depth PrePass 模式和 SDFGI 参数。
 * 第二步：Apply 或 OK 后刷新当前项目的 3DViewer，游戏在下次启动时读取。
 * 第三步：选 Auto 恢复自动行为，选 Disabled 可强制关闭 VT 建议的预绘制。
 */
@ProjectCustomizer.CompositeCategoryProvider.Registration(
        projectType = "org-netbeans-modules-java-j2seproject", category = "BuildCategory", position = 105)
public final class RenderPropertiesProvider implements ProjectCustomizer.CompositeCategoryProvider {
    @Override
    public ProjectCustomizer.Category createCategory(Lookup context) {
        Project project = context.lookup(Project.class);
        if (project == null || AssetsLookupProvider.getProperties(project).getProperty("assets.folder.name") == null) {
            return null;
        }
        return ProjectCustomizer.Category.create("jmeRender", message("Render.category"), null);
    }

    record Settings(Path assets, String mode, Properties sdfgi) {
        static Settings snapshot(Path assets, String mode, SDFGISettings settings) {
            Properties values = new Properties();
            settings.writeTo(values);
            return new Settings(assets, mode, values);
        }

        static Settings read(Project project) throws IOException {
            Path root = ProjectAssetProperties.assetRoot(project, ProjectRenderSettings.DIRECTORY);
            Properties values = ProjectAssetProperties.properties(root.resolve(ProjectRenderSettings.ASSET));
            DepthPrePassMode depth = ProjectRenderSettings.depthMode(values);
            return snapshot(root, depth == null ? ProjectRenderSettings.AUTO : depth.name(),
                    SDFGISettings.fromProperties(values));
        }

        void store(Project project) throws IOException {
            if (!assets.equals(ProjectAssetProperties.assetRoot(project, ProjectRenderSettings.DIRECTORY))) {
                throw new IOException(message("Vt.changed"));
            }
            Path file = assets.resolve(ProjectRenderSettings.ASSET);
            Files.createDirectories(file.getParent());
            ProjectAssetProperties.checkDirectory(file.getParent());
            Properties values = ProjectAssetProperties.properties(file);
            values.setProperty(ProjectRenderSettings.DEPTH_PRE_PASS, mode);
            values.putAll(sdfgi);
            ProjectAssetProperties.publish(file, values);
            FileUtil.refreshFor(file.getParent().toFile(), file.toFile());
            SceneApplication app = SceneApplication.getExistingApplication();
            if (app != null) {
                app.refreshRenderSettings(project);
            }
        }
    }

    @Override
    public JComponent createComponent(ProjectCustomizer.Category category, Lookup context) {
        return new Panel(category, context.lookup(Project.class));
    }

    private static final class Panel extends JPanel {
        private final JComboBox<String> modes = new JComboBox<>();
        private final JButton apply = new JButton(message("Vt.apply"));
        private final JTextArea hint = new JTextArea(message("Pso.reading"), 5, 35);
        private final SdfGiFields sdfgi = new SdfGiFields(this::validateFields);
        private final Project project;
        private final ProjectCustomizer.Category category;
        private Settings saved;
        private volatile Settings selection;

        Panel(ProjectCustomizer.Category category, Project project) {
            super(new BorderLayout(8, 12));
            this.project = project;
            this.category = category;
            setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            JPanel fields = new JPanel(new FlowLayout(FlowLayout.LEADING));
            modes.addItem(ProjectRenderSettings.AUTO);
            for (DepthPrePassMode mode : DepthPrePassMode.values()) {
                modes.addItem(mode.name());
            }
            fields.add(new JLabel(message("Render.depth")));
            fields.add(modes);
            fields.add(apply);
            hint.setLineWrap(true);
            hint.setWrapStyleWord(true);
            hint.setOpaque(false);
            hint.setEditable(false);
            hint.setFont(modes.getFont());
            JPanel controls = new JPanel(new BorderLayout(8, 8));
            controls.add(fields, BorderLayout.NORTH);
            controls.add(sdfgi, BorderLayout.CENTER);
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

        private Settings changes() {
            if (saved == null) {
                return null;
            }
            Settings next = Settings.snapshot(saved.assets(), (String) modes.getSelectedItem(), sdfgi.snapshot());
            return saved.equals(next) ? null : next;
        }

        private void validateFields() {
            String error = null;
            try {
                sdfgi.snapshot();
            } catch (IllegalArgumentException invalid) {
                error = invalid.getMessage();
            }
            category.setErrorMessage(error);
            category.setValid(error == null);
            apply.setEnabled(error == null);
        }

        private void loadOrApply(Settings pending) {
            category.setValid(false);
            modes.setEnabled(false);
            sdfgi.setEditable(false);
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
                        saved = get();
                        modes.setSelectedItem(saved.mode());
                        sdfgi.load(SDFGISettings.fromProperties(saved.sdfgi()));
                        hint.setText(message("Render.sdfgi.hint") + "\n" + message("Render.hint"));
                        hint.setCaretPosition(0);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    } catch (java.util.concurrent.ExecutionException error) {
                        hint.setText(message("Render.error", error.getCause().getMessage()));
                    } finally {
                        modes.setEnabled(saved != null);
                        sdfgi.setEditable(saved != null);
                        apply.setEnabled(true);
                        category.setValid(true);
                    }
                }
            }.execute();
        }
    }
}
