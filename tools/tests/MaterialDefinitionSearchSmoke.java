package com.jme3.gde.materials.multiview;

import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.ComboPopup;

/** Actual Swing model/editor/popup events must apply a definition only after confirmation. */
public final class MaterialDefinitionSearchSmoke {
    private static JFrame frame;
    private static JComboBox<String> combo;
    private static JTextField editor;
    private static MaterialDefinitionSearch search;
    private static final List<String> applied = new ArrayList<>();
    private static final String PBR = "Common/MatDefs/Light/PBRLighting.j3md";
    private static final String SKIN = "Common/MatDefs/Light/PreintegratedSkin.j3md";
    private static final String CUSTOM = "Materials/Custom/WetStone.j3md";

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "flat".equals(args[0])) {
            javax.swing.UIManager.setLookAndFeel("com.formdev.flatlaf.FlatDarkLaf");
        }
        try {
            SwingUtilities.invokeAndWait(() -> {
                combo = new JComboBox<>();
                search = new MaterialDefinitionSearch(combo, applied::add);
                editor = (JTextField) combo.getEditor().getEditorComponent();
                frame = new JFrame("Material definition search diagnostic");
                frame.add(combo);
                frame.setSize(700, 130);
                frame.setLocation(70, 70);
                frame.setVisible(true);
                search.setChoices(List.of("", PBR, SKIN, CUSTOM), PBR);
                require(applied.isEmpty(), "Initial/model selection must not apply material");
                require(combo.getItemCount() == 3, "Only actual material definitions may be selected");
                editor.setText("");
                editor.postActionEvent();
                require(applied.isEmpty() && editor.getText().equals(PBR), "Empty input restores the definition");
                editor.setText("sKiN");
            });
            drain();
            SwingUtilities.invokeAndWait(() -> {
                require(combo.getItemCount() == 1 && SKIN.equals(combo.getItemAt(0)), "Case-insensitive name search");
                require(applied.isEmpty(), "Typing must not change material/preview/save");
                editor.postActionEvent();
                require(applied.equals(List.of(SKIN)), "Enter must apply matching definition once");
                require(editor.getText().equals(SKIN), "Committed path is displayed");
                editor.setText("custom/wet");
            });
            drain();
            SwingUtilities.invokeAndWait(() -> {
                require(combo.getItemCount() == 1 && CUSTOM.equals(combo.getItemAt(0)), "Path keyword search");
                editor.getActionMap().get("restore-material-definition")
                        .actionPerformed(new ActionEvent(editor, ActionEvent.ACTION_PERFORMED, "escape"));
                require(editor.getText().equals(SKIN) && applied.equals(List.of(SKIN)), "Escape restores without applying");
                editor.setText("Wet");
            });
            drain();
            SwingUtilities.invokeAndWait(() -> {
                combo.setPopupVisible(true);
                JList<?> list = ((ComboPopup) combo.getUI().getAccessibleChild(combo, 0)).getList();
                var cell = list.getCellBounds(0, 0);
                list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
                        cell.x + 5, cell.y + cell.height / 2, 1, false, MouseEvent.BUTTON1));
                require(applied.equals(List.of(SKIN, CUSTOM)), "Popup mouse selection applies once");
                editor.setText("does-not-exist");
                editor.postActionEvent();
                require(applied.equals(List.of(SKIN, CUSTOM)), "Unknown input cannot change definition");
                search.setChoices(List.of(PBR, SKIN, CUSTOM, "Materials/NewAdded.j3md"), PBR);
                require(applied.equals(List.of(SKIN, CUSTOM)), "Refreshed choices cannot apply material");
            });
            drain();
            SwingUtilities.invokeAndWait(() -> {
                require(editor.getText().equals(PBR), "Pending filter cannot overwrite programmatic refresh");
                combo.setPopupVisible(true);
                require(combo.getItemCount() == 4, "Dropdown retains all choices after commit/refresh");
                editor.setText("pbr");
            });
            drain();
            SwingUtilities.invokeAndWait(() -> {
                combo.getActionMap().get("enterPressed").actionPerformed(
                        new ActionEvent(combo, ActionEvent.ACTION_PERFORMED, "enter"));
                require(applied.equals(List.of(SKIN, CUSTOM)), "Reconfirming same definition is a no-op");
            });
            System.out.println("MATERIAL_DEFINITION_SEARCH_TYPE_SELECT_ENTER_ESCAPE_REFRESH_PASS");
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frame != null) {
                    frame.dispose();
                }
            });
        }
    }

    private static void drain() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
