package com.jme3.gde.android;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.j2seproject.ProjectExtensionManager;
import com.jme3.gde.core.j2seproject.ProjectExtensionProperties;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.io.IOException;
import java.nio.file.Path;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.ui.support.ProjectCustomizer;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileUtil;

/**
 * 第一步：在 Tools → Options → Mobile 配置 Android SDK 路径，可选指定 Gradle JDK。
 * 第二步：在项目 Properties → Application → Android 勾选 Enable Android Deployment，
 * 选择已安装的 API，填写应用 ID 并保存。
 * 第三步：对项目执行 Build。Gradle 生成调试 APK 并复制到桌面项目 dist。
 * 取消勾选后只构建桌面项目，已生成的 Android Gradle 工程保留。
 */
final class MobileCustomizerPanel extends JPanel {
    private final ProjectCustomizer.Category category;
    private final Project project;
    private final ProjectExtensionProperties properties;
    private final Path root;
    private final String source;
    private final String assets;
    private final JCheckBox enabled = new JCheckBox("Enable Android Deployment");
    private final JComboBox<Integer> target = new JComboBox<>();
    private final JTextField applicationId = new JTextField();
    private Environment environment;
    private String environmentError = "Checking the Android SDK and JDK…";
    private volatile Selection selection;

    MobileCustomizerPanel(ProjectCustomizer.Category category, Project project, ProjectExtensionProperties properties) {
        super(new BorderLayout());
        this.category = category;
        this.project = project;
        this.properties = properties;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        var directory = FileUtil.toFile(project.getProjectDirectory());
        root = directory == null ? null : directory.toPath().toAbsolutePath().normalize();
        String configuredSource = properties.getProperty("src.dir");
        source = configuredSource == null || configuredSource.isBlank() ? "src" : configuredSource;
        var manager = project.getLookup().lookup(ProjectAssetManager.class);
        var assetFolder = manager == null ? null : manager.getAssetFolder();
        var assetDirectory = assetFolder == null ? null : FileUtil.toFile(assetFolder);
        assets = assetDirectory == null ? "assets" : assetDirectory.getAbsolutePath();

        String app = properties.getProperty("mobile.android.package");
        applicationId.setText(app == null || app.isBlank() ? "com.example.mygame" : app);
        enabled.setSelected("true".equals(properties.getProperty("mobile.android.enabled")));
        var fields = new JPanel(new GridLayout(0, 1, 0, 8));
        fields.add(enabled);
        fields.add(row("Android Target (API)", target));
        fields.add(row("Application Package", applicationId));
        fields.add(new JLabel("Build creates a debug APK in dist. The Gradle project is saved in android/."));
        add(fields, BorderLayout.NORTH);

        enabled.addActionListener(event -> validateSelection());
        target.addActionListener(event -> validateSelection());
        applicationId.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent event) {
                validateSelection();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent event) {
                validateSelection();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent event) {
                validateSelection();
            }
        });
        validateSelection();
        loadEnvironment();
    }

    private static JPanel row(String title, JComponent field) {
        var row = new JPanel(new BorderLayout(8, 0));
        var label = new JLabel(title);
        label.setLabelFor(field);
        row.add(label, BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        return row;
    }

    private void loadEnvironment() {
        String sdkPath = AndroidSdk.configuredPath();
        String jdkPath = AndroidGradleJava.configuredPath();
        new SwingWorker<Environment, Void>() {
            @Override
            protected Environment doInBackground() throws IOException {
                AndroidSdk sdk = AndroidSdk.inspect(sdkPath);
                sdk.checkBuildTools();
                sdk.compileSdk();
                Path jdk = AndroidGradleJava.locate(sdk.root(), jdkPath);
                return new Environment(sdk, jdk, AndroidGradleProject.installedLibraryFolder());
            }

            @Override
            protected void done() {
                try {
                    environment = get();
                    String preferred = properties.getProperty("mobile.android.target");
                    for (int api : environment.sdk().platforms()) {
                        if (api >= 35 && api <= 36) {
                            target.addItem(api);
                        }
                    }
                    target.setSelectedItem(environment.sdk().compileSdk());
                    for (int i = 0; i < target.getItemCount(); i++) {
                        if (("android-" + target.getItemAt(i)).equals(preferred)) {
                            target.setSelectedIndex(i);
                        }
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException ex) {
                    environmentError = ex.getCause().getMessage();
                } catch (IOException ex) {
                    environmentError = ex.getMessage();
                }
                validateSelection();
            }
        }.execute();
    }

    private void validateSelection() {
        boolean selected = enabled.isSelected();
        target.setEnabled(selected && environment != null);
        applicationId.setEnabled(selected);
        String error = null;
        if (selected) {
            if (root == null) {
                error = "Android deployment requires a local project folder.";
            } else if (environment == null) {
                error = environmentError;
            } else if (!applicationId.getText().strip().matches("[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+")) {
                error = "Enter an application ID such as com.example.mygame.";
            }
        }
        category.setErrorMessage(error);
        category.setValid(error == null);
    }

    void captureSelection() {
        selection = new Selection(enabled.isSelected(), applicationId.getText().strip(),
                (Integer) target.getSelectedItem(), environment);
    }

    void storeSelection() {
        Selection configuration = selection;
        if (configuration == null) {
            return;
        }
        try {
            if (configuration.enabled()) {
                Environment env = configuration.environment();
                properties.load();
                AndroidGradleProject.configure(root, source, assets, configuration.id(),
                        properties.getProperty("main.class"), env.sdk(), configuration.api(), env.jdk(), env.libraries());
                var extension = new ProjectExtensionManager("mobile", "gradle-1",
                        new String[]{"jar", "-mobile-deployment"});
                extension.loadTargets("nbres:/com/jme3/gde/android/mobile-gradle-targets.xml");
                extension.checkExtension(project);
                properties.setProperty("mobile.android.enabled", "true");
                properties.setProperty("mobile.android.target", "android-" + configuration.api());
                properties.setProperty("mobile.android.package", configuration.id());
                FileUtil.refreshFor(root.toFile());
            } else {
                properties.load();
                properties.setProperty("mobile.android.enabled", null);
            }
            properties.store();
        } catch (IOException | RuntimeException ex) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(ex.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
        }
    }

    private record Environment(AndroidSdk sdk, Path jdk, Path libraries) {
    }

    private record Selection(boolean enabled, String id, Integer api, Environment environment) {
    }
}
