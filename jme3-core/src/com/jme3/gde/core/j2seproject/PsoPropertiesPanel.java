/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.ui.support.ProjectCustomizer;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import static com.jme3.gde.core.j2seproject.PsoPropertiesPanelProvider.message;

/**
 * Game launch settings only. Both switches default to off. Development
 * collection overrides startup loading without changing the release settings.
 *
 * 第一步：在项目属性 → 构建 → 管线状态对象 (PSO) 勾选开发采集，填写 Scene6 并确定。
 * 第二步：使用 Vulkan 启动游戏，运行目标场景后正常退出，生成 PSO/Scene6.psolist。
 * 第三步：取消开发采集，勾选运行时加载。启动清单填 Global,Scene6 或留空供代码按需加载。
 * 第四步：重新启动游戏使配置生效。关闭两项并保存可恢复默认行为，已有清单保留。
 * 此页不修改场景或编辑器预览。控件仅由 EDT 访问，保存回调使用确认时的快照。
 */
final class PsoPropertiesPanel extends JPanel {
    private final ProjectCustomizer.Category category;
    private final Project project;
    private final JCheckBox collect = new JCheckBox(message("Pso.collect"));
    private final JTextField list = new JTextField(24);
    private final JCheckBox load = new JCheckBox(message("Pso.load"));
    private final JTextField startup = new JTextField(24);
    private final JTextArea status = note(message("Pso.reading"));
    private PsoProjectSettings initial;
    private volatile PsoProjectSettings selection;

    PsoPropertiesPanel(ProjectCustomizer.Category category, Project project) {
        super(new GridBagLayout());
        this.category = category;
        this.project = project;
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        GridBagConstraints row = new GridBagConstraints();
        row.fill = GridBagConstraints.HORIZONTAL;
        row.anchor = GridBagConstraints.NORTHWEST;
        row.insets = new Insets(4, 4, 4, 4);
        row.gridx = 0;
        row.gridy = 0;
        row.gridwidth = 2;
        add(collect, row);
        addField(row, "Pso.list", list);
        row.gridy++;
        add(note(message("Pso.collectHint")), row);
        row.gridy++;
        row.insets.top = 16;
        add(load, row);
        row.insets.top = 4;
        addField(row, "Pso.startup", startup);
        row.gridy++;
        add(note(message("Pso.loadHint")), row);
        row.gridy++;
        row.insets.top = 16;
        row.weighty = 1;
        add(status, row);

        DocumentListener listener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                validateSelection();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                validateSelection();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                validateSelection();
            }
        };
        list.getDocument().addDocumentListener(listener);
        startup.getDocument().addDocumentListener(listener);
        collect.addActionListener(event -> validateSelection());
        load.addActionListener(event -> validateSelection());
        validateSelection();
        readSettings();
    }

    private void addField(GridBagConstraints row, String key, JTextField field) {
        row.gridy++;
        row.gridwidth = 1;
        JLabel label = new JLabel(message(key));
        label.setLabelFor(field);
        add(label, row);
        row.gridx = 1;
        row.weightx = 1;
        add(field, row);
        row.gridx = 0;
        row.weightx = 0;
        row.gridwidth = 2;
    }

    private static JTextArea note(String text) {
        JTextArea area = new JTextArea(text, 3, 32);
        area.setEditable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(new JLabel().getFont());
        return area;
    }

    private void readSettings() {
        new SwingWorker<PsoProjectSettings, Void>() {
            @Override
            protected PsoProjectSettings doInBackground() throws IOException {
                return PsoProjectSettings.read(project);
            }

            @Override
            protected void done() {
                try {
                    initial = get();
                    collect.setSelected(!initial.collect().isEmpty());
                    list.setText(initial.collect());
                    load.setSelected(initial.load());
                    startup.setText(initial.preload());
                    status.setText(message("Pso.path", initial.assets()));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    status.setText(message("Pso.unavailable", interrupted.getMessage()));
                } catch (ExecutionException failure) {
                    status.setText(message("Pso.unavailable", failure.getCause().getMessage()));
                }
                validateSelection();
            }
        }.execute();
    }

    private static boolean validId(String id) {
        if (id.isBlank() || id.length() > 512 || id.contains(":") || id.contains("\\") || id.contains(",")) {
            return false;
        }
        for (String part : id.split("/", -1)) {
            if (part.isBlank() || part.equals(".") || part.equals("..")) {
                return false;
            }
        }
        try {
            Path.of(id.endsWith(".psolist") ? id : id + ".psolist");
            return true;
        } catch (InvalidPathException invalid) {
            return false;
        }
    }

    private String startupIds() {
        if (!load.isSelected() || startup.getText().isBlank()) {
            return "";
        }
        String[] ids = startup.getText().split(",", -1);
        for (int i = 0; i < ids.length; i++) {
            ids[i] = ids[i].strip();
            if (!validId(ids[i])) {
                return null;
            }
        }
        return String.join(",", ids);
    }

    private void validateSelection() {
        collect.setEnabled(initial != null);
        load.setEnabled(initial != null);
        list.setEnabled(initial != null && collect.isSelected());
        startup.setEnabled(initial != null && load.isSelected());
        String error = null;
        if (list.isEnabled() && !validId(list.getText().strip())) {
            error = message("Pso.invalidList");
        } else if (startup.isEnabled() && startupIds() == null) {
            error = message("Pso.invalidStartup");
        }
        category.setErrorMessage(error);
        category.setValid(error == null);
    }

    void captureSelection() {
        if (initial != null && category.isValid()) {
            String id = collect.isSelected() ? list.getText().strip() : "";
            var settings = new PsoProjectSettings(initial.assets(), id, load.isSelected(), startupIds());
            selection = settings.equals(initial) ? null : settings;
        }
    }

    void storeSelection() {
        var settings = selection;
        if (settings == null) {
            return;
        }
        try {
            settings.store(project);
        } catch (IOException | RuntimeException failure) {
            String error = message("Pso.saveFailed", failure.getMessage());
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(error, NotifyDescriptor.ERROR_MESSAGE));
        }
    }
}
