package com.jme3.gde.android.properties;

import com.jme3.gde.android.AndroidSdk;
import com.jme3.gde.android.AndroidGradleJava;
import com.jme3.gde.android.AndroidGradleDistribution;
import com.jme3.gde.android.AndroidBuildUpgrade;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.io.File;
import java.io.IOException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.openide.filesystems.FileChooserBuilder;

/**
 * 第一步：在 Tools → Options → Mobile 中选择 Android SDK 根目录并点击 Check SDK。
 * 第二步：Apply 保存路径。未设置时读取 ANDROID_HOME 或 ANDROID_SDK_ROOT。
 * 第三步：到游戏项目的 Properties → Application → Android 创建 Gradle 工程。
 * 可选：选择本地 Gradle 8.13 all ZIP 并 Apply，已有项目下次 Build 自动应用。
 * 清空 ZIP 并 Apply 后，下次 Build 恢复原地址；Android 插件与依赖仍可能需要联网。
 */
final class MobilePanel extends JPanel {
    private final JTextField jdkPath = new JTextField();
    private final JTextField sdkPath = new JTextField();
    private final JTextField zipPath = new JTextField();
    private final JLabel status = new JLabel(" ");
    private final JButton check = new JButton("Check SDK");

    MobilePanel(MobileOptionsPanelController controller) {
        super(new BorderLayout());
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel fields = new JPanel(new GridLayout(0, 1, 0, 8));
        JPanel row = new JPanel(new BorderLayout(8, 0));
        JLabel label = new JLabel("Android SDK folder");
        label.setLabelFor(sdkPath);
        row.add(label, BorderLayout.WEST);
        row.add(sdkPath, BorderLayout.CENTER);
        JButton browse = new JButton("Browse…");
        row.add(browse, BorderLayout.EAST);
        fields.add(row);
        JPanel jdkRow = new JPanel(new BorderLayout(8, 0));
        JLabel jdkLabel = new JLabel("Gradle JDK (optional)");
        jdkLabel.setLabelFor(jdkPath);
        jdkRow.add(jdkLabel, BorderLayout.WEST);
        jdkRow.add(jdkPath, BorderLayout.CENTER);
        JButton browseJdk = new JButton("Browse…");
        jdkRow.add(browseJdk, BorderLayout.EAST);
        fields.add(jdkRow);
        JPanel zipRow = new JPanel(new BorderLayout(8, 0));
        JLabel zipLabel = new JLabel("Local Gradle ZIP (optional)");
        zipLabel.setLabelFor(zipPath);
        zipRow.add(zipLabel, BorderLayout.WEST);
        zipRow.add(zipPath, BorderLayout.CENTER);
        JButton browseZip = new JButton("Browse…");
        zipRow.add(browseZip, BorderLayout.EAST);
        fields.add(zipRow);
        zipPath.setToolTipText("Gradle 8.13 all ZIP; Apply, then Build. Leave empty to restore the original URL.");
        browseZip.addActionListener(event -> {
            File selected = new FileChooserBuilder(AndroidGradleDistribution.class).setFilesOnly(true)
                    .setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Gradle ZIP", "zip"))
                    .setTitle("Select Gradle 8.13 all ZIP (do not extract)").showOpenDialog();
            if (selected != null) {
                zipPath.setText(selected.getAbsolutePath());
            }
        });
        browseJdk.addActionListener(event -> {
            File selected = new FileChooserBuilder(AndroidGradleJava.class).setDirectoriesOnly(true)
                    .setTitle("Select JDK 17–23 or Android Studio JDK").showOpenDialog();
            if (selected != null) {
                jdkPath.setText(selected.getAbsolutePath());
            }
        });
        JPanel controls = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING, 0, 0));
        controls.add(check);
        fields.add(controls);
        fields.add(status);
        fields.add(new JLabel("Manage Android packages in Android Studio or with the SDK command-line sdkmanager."));
        add(fields, BorderLayout.NORTH);

        browse.addActionListener(event -> {
            File selected = new FileChooserBuilder(MobilePanel.class).setDirectoriesOnly(true)
                    .setTitle("Select Android SDK folder").showOpenDialog();
            if (selected != null) {
                sdkPath.setText(selected.getAbsolutePath());
                check.doClick();
            }
        });
        check.addActionListener(event -> checkSdk());
        var listener = new DocumentListener() {
            private void changed() {
                status.setText(" ");
                controller.changed();
            }

            @Override
            public void insertUpdate(DocumentEvent event) {
                changed();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                changed();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                changed();
            }
        };
        sdkPath.getDocument().addDocumentListener(listener);
        jdkPath.getDocument().addDocumentListener(listener);
        zipPath.getDocument().addDocumentListener(listener);
    }

    void load() {
        sdkPath.setText(AndroidSdk.configuredPath());
        jdkPath.setText(AndroidGradleJava.configuredPath());
        zipPath.setText(AndroidGradleDistribution.configuredPath());
    }

    void store() {
        AndroidSdk.savePath(sdkPath.getText());
        AndroidGradleJava.savePath(jdkPath.getText());
        AndroidGradleDistribution.savePath(zipPath.getText());
        try {
            AndroidGradleJava.saveBuildEnvironment();
            AndroidBuildUpgrade.refreshOpenProjects();
        } catch (IOException ex) {
            org.openide.DialogDisplayer.getDefault().notifyLater(new org.openide.NotifyDescriptor.Message(
                    ex.getMessage(), org.openide.NotifyDescriptor.WARNING_MESSAGE));
        }
    }

    boolean valid() {
        return true;
    }

    private void checkSdk() {
        String path = sdkPath.getText();
        String java = jdkPath.getText();
        String zip = zipPath.getText();
        check.setEnabled(false);
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                try {
                    AndroidGradleDistribution.validate(zip);
                    AndroidSdk sdk = AndroidSdk.inspect(path);
                    sdk.checkBuildTools();
                    AndroidGradleJava.locate(sdk.root(), java);
                    return "API " + sdk.compileSdk() + " · Build-Tools " + sdk.buildTools()
                            + " · adb " + (sdk.adb() == null ? "missing" : "found")
                            + " · sdkmanager " + (sdk.sdkManager() == null ? "missing" : "found");
                } catch (IOException ex) {
                    return ex.getMessage();
                }
            }

            @Override
            protected void done() {
                check.setEnabled(true);
                if (path.equals(sdkPath.getText()) && java.equals(jdkPath.getText()) && zip.equals(zipPath.getText())) {
                    try {
                        status.setText(get());
                    } catch (Exception ex) {
                        status.setText("Could not check the Android SDK.");
                    }
                }
            }
        }.execute();
    }
}
