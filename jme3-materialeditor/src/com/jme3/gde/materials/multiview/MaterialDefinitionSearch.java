package com.jme3.gde.materials.multiview;

import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.plaf.basic.ComboPopup;

/**
 * Filters material definition paths without applying partial editor text.
 * All calls and callbacks run on the EDT.
 *
 * <p>第一步：输入名称或路径关键词，列表按大小写不敏感方式筛选。
 * 第二步：点击列表项或按 Enter 才切换材质定义；按 Escape 恢复原选择。
 * 仅更新筛选列表不会修改材质、预览或保存状态。</p>
 */
final class MaterialDefinitionSearch {
    private final JComboBox<String> combo;
    private final JTextField editor;
    private final Consumer<String> confirmed;
    private List<String> choices = List.of();
    private List<String> visible = List.of();
    private String committed = "";
    private boolean adjusting;
    private long revision;
    private JList<?> popupList;

    MaterialDefinitionSearch(JComboBox<String> combo, Consumer<String> confirmed) {
        this.combo = combo;
        this.confirmed = confirmed;
        combo.setEditable(true);
        editor = (JTextField) combo.getEditor().getEditorComponent();
        editor.setToolTipText("Search material definition name or path; Enter selects, Escape restores.");
        editor.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                queryChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                queryChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                queryChanged();
            }
        });
        editor.addActionListener(event -> confirm());
        AbstractAction accept = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                confirm();
            }
        };
        AbstractAction cancel = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                restore();
            }
        };
        editor.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "restore-material-definition");
        editor.getActionMap().put("restore-material-definition", cancel);
        combo.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "restore-material-definition");
        combo.getActionMap().put("restore-material-definition", cancel);
        combo.getActionMap().put("enterPressed", accept);
        combo.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
                installPopupListener();
                if (Objects.equals(editor.getText(), committed)) {
                    show(choices, committed);
                }
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent event) {
                restore();
            }
        });
    }

    void setChoices(Collection<String> values, String selected) {
        choices = values.stream().filter(value -> value != null && !value.isBlank()).distinct().toList();
        committed = selected == null ? "" : selected;
        revision++;
        show(choices, committed);
    }

    private void queryChanged() {
        if (adjusting) {
            return;
        }
        long request = ++revision;
        SwingUtilities.invokeLater(() -> {
            if (request != revision) {
                return;
            }
            String text = editor.getText();
            int dot = editor.getCaret().getDot();
            int mark = editor.getCaret().getMark();
            String query = text.strip().toLowerCase(Locale.ROOT);
            List<String> matches = choices.stream()
                    .filter(value -> value.toLowerCase(Locale.ROOT).contains(query)).toList();
            show(matches, text);
            editor.setCaretPosition(Math.min(mark, text.length()));
            editor.moveCaretPosition(Math.min(dot, text.length()));
            if (combo.isShowing() && editor.isFocusOwner() && !matches.isEmpty()) {
                combo.setPopupVisible(true);
            }
        });
    }

    private void show(List<String> values, String text) {
        adjusting = true;
        try {
            visible = List.copyOf(values);
            DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>(values.toArray(String[]::new));
            model.setSelectedItem(null);
            combo.setModel(model);
            editor.setText(text);
            editor.setCaretPosition(text.length());
        } finally {
            adjusting = false;
        }
    }

    private void installPopupListener() {
        Object popup = combo.getUI().getAccessibleChild(combo, 0);
        if (!(popup instanceof ComboPopup comboPopup) || popupList == comboPopup.getList()) {
            return;
        }
        popupList = comboPopup.getList();
        popupList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) {
                    return;
                }
                Point point = event.getPoint();
                int index = popupList.locationToIndex(point);
                if (index >= 0 && popupList.getCellBounds(index, index).contains(point)) {
                    commit(popupList.getModel().getElementAt(index).toString());
                }
            }
        });
    }

    private void confirm() {
        if (adjusting) {
            return;
        }
        String text = editor.getText().strip();
        if (text.isEmpty()) {
            restore();
            return;
        }
        String query = text.toLowerCase(Locale.ROOT);
        String exact = choices.stream().filter(value -> value.equalsIgnoreCase(text)).findFirst().orElse(null);
        if (exact != null) {
            commit(exact);
            return;
        }
        if (combo.isPopupVisible() && popupList != null && popupList.getSelectedValue() instanceof String selected
                && visible.contains(selected) && selected.toLowerCase(Locale.ROOT).contains(query)) {
            commit(selected);
            return;
        }
        choices.stream().filter(value -> value.toLowerCase(Locale.ROOT).contains(query)).findFirst().ifPresent(this::commit);
    }

    private void commit(String selected) {
        if (!choices.contains(selected)) {
            return;
        }
        boolean changed = !Objects.equals(committed, selected);
        committed = selected;
        revision++;
        combo.setPopupVisible(false);
        show(choices, committed);
        if (changed) {
            confirmed.accept(selected);
        }
    }

    private void restore() {
        revision++;
        combo.setPopupVisible(false);
        show(choices, committed);
    }
}
