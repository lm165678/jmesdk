package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.AssetDataObject;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.icons.EditorToolIcon;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.terrain.geomipmap.TerrainQuad;
import java.awt.BorderLayout;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTextArea;

/** Captures selected terrain diagnostics without replacing its material or lighting. */
final class TerrainDiagnosticsPanel extends JPanel {
    private BufferedImage image;
    private long generation;
    private TerrainDiagnosticCapture capture;

    TerrainDiagnosticsPanel(Supplier<TerrainQuad> terrain, Supplier<AssetDataObject> data, IntSupplier layer) {
        super(new BorderLayout(6, 6));
        JPanel toolbar = new JPanel(new com.jme3.gde.core.icons.EditorWrapLayout());
        JComboBox<String> view = new JComboBox<>();
        for (var mode : TerrainDiagnosticCapture.View.values()) {
            view.addItem(TerrainMessages.text("diagnostic." + mode.name()));
        }
        JButton refresh = new JButton(TerrainMessages.text("captureDiagnostics"), new EditorToolIcon("diagnostics"));
        toolbar.add(view);
        toolbar.add(refresh);
        add(toolbar, BorderLayout.NORTH);
        JPanel preview = new JPanel() {
            @Override
            protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                if (image != null) {
                    int size = Math.max(1, Math.min(getWidth(), getHeight()));
                    graphics.drawImage(image, (getWidth() - size) / 2, (getHeight() - size) / 2, size, size, null);
                }
            }
        };
        preview.setMinimumSize(new java.awt.Dimension(0, 100));
        add(preview, BorderLayout.CENTER);
        JTextArea information = new JTextArea(TerrainMessages.text("diagnosticHint"), 3, 0);
        information.setLineWrap(true);
        information.setWrapStyleWord(true);
        information.setEditable(false);
        information.setOpaque(false);
        add(information, BorderLayout.SOUTH);
        refresh.addActionListener(event -> {
            int selectedLayer = layer.getAsInt();
            var selectedView = TerrainDiagnosticCapture.View.values()[view.getSelectedIndex()];
            long request = ++generation;
            refresh.setEnabled(false);
            SceneApplication.getApplication().enqueue(() -> {
                TerrainQuad selected = terrain.get();
                AssetDataObject document = data.get();
                if (selected == null || document == null) {
                    java.awt.EventQueue.invokeLater(() -> {
                        refresh.setEnabled(true);
                        information.setText(TerrainMessages.text("rebuildUnavailable"));
                    });
                    return null;
                }
                if (capture != null) {
                    SceneApplication.getApplication().getStateManager().detach(capture);
                }
                capture = new TerrainDiagnosticCapture(selected, selectedView, selectedLayer, document::getModificationRevision,
                        result -> java.awt.EventQueue.invokeLater(() -> {
                            if (generation == request) {
                                image = result.image();
                                information.setText(result.information());
                                refresh.setEnabled(true);
                                preview.repaint();
                            }
                        }), failure -> java.awt.EventQueue.invokeLater(() -> {
                            if (generation == request) {
                                information.setText(failure.getMessage());
                                refresh.setEnabled(true);
                            }
                        }));
                SceneApplication.getApplication().getStateManager().attach(capture);
                return null;
            });
        });
    }

    @Override
    public void removeNotify() {
        generation++;
        TerrainDiagnosticCapture previous = capture;
        capture = null;
        if (previous != null) {
            SceneApplication.getApplication().enqueue(() -> {
                SceneApplication.getApplication().getStateManager().detach(previous);
                return null;
            });
        }
        super.removeNotify();
    }
}
