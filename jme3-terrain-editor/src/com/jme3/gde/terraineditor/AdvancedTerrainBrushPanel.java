package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.icons.EditorToolIcon;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.function.Consumer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import org.openide.util.RequestProcessor;

/** Responsive settings form; image decoding stays off EDT and scene threads. */
final class AdvancedTerrainBrushPanel extends JPanel {
    private TerrainBrushSettings.Mask mask;
    private final JSpinner hardness = spinner(0, 0, 1, .05);
    private final JSpinner falloff = spinner(1, .1, 8, .1);
    private final JSpinner minimumHeight = spinner(-1_000_000, -1_000_000, 1_000_000, 1);
    private final JSpinner maximumHeight = spinner(1_000_000, -1_000_000, 1_000_000, 1);
    private final JSpinner minimumSlope = spinner(0, 0, 90, 1);
    private final JSpinner maximumSlope = spinner(90, 0, 90, 1);
    private final JSpinner target = spinner(0, -1_000_000, 1_000_000, 1);
    private final JSpinner angle = spinner(0, -360, 360, 5);
    private final JSpinner slopeAngle = spinner(0, -85, 85, 1);
    private final JSpinner slopeDirection = spinner(0, -360, 360, 5);
    private final JSpinner mix = spinner(.5, 0, 1, .05);
    private final Consumer<TerrainBrushSettings> changed;
    private final JLabel validation = new JLabel(" ");

    AdvancedTerrainBrushPanel(Consumer<TerrainBrushSettings> changed, Consumer<TerrainBrushStroke.Mode> selectMode) {
        super(new BorderLayout(6, 8));
        this.changed = changed;
        JPanel fields = new JPanel(new GridLayout(0, 2, 10, 8));
        JComboBox<String> modes = new JComboBox<>();
        for (TerrainBrushStroke.Mode mode : TerrainBrushStroke.Mode.values()) {
            modes.addItem(TerrainMessages.text("mode." + mode.name()));
        }
        modes.addActionListener(event -> selectMode.accept(TerrainBrushStroke.Mode.values()[modes.getSelectedIndex()]));
        fields.add(new JLabel(TerrainMessages.text("advancedMode")));
        fields.add(modes);
        String[] labels = {"hardness", "falloff", "minimumHeight", "maximumHeight", "minimumSlope", "maximumSlope", "targetHeight", "stampAngle", "slopeAngle", "slopeDirection", "automaticMix"};
        JSpinner[] controls = {hardness, falloff, minimumHeight, maximumHeight, minimumSlope, maximumSlope, target, angle, slopeAngle, slopeDirection, mix};
        for (int i = 0; i < controls.length; i++) {
            JLabel label = new JLabel(TerrainMessages.text(labels[i]));
            label.setLabelFor(controls[i]);
            fields.add(label);
            fields.add(controls[i]);
            controls[i].addChangeListener(event -> publish());
        }
        add(fields, BorderLayout.NORTH);
        JPanel maskActions = new JPanel(new com.jme3.gde.core.icons.EditorWrapLayout());
        JButton activate = new JButton(TerrainMessages.text("activateBrush"), new EditorToolIcon("paint"));
        activate.addActionListener(event -> selectMode.accept(TerrainBrushStroke.Mode.values()[modes.getSelectedIndex()]));
        JButton load = new JButton(TerrainMessages.text("loadMask"), new EditorToolIcon("mask"));
        JButton clear = new JButton(TerrainMessages.text("clearMask"), new EditorToolIcon("remove"));
        load.addActionListener(event -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PNG", "png"));
            if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
                return;
            }
            java.io.File selected = chooser.getSelectedFile();
            load.setEnabled(false);
            RequestProcessor.getDefault().post(() -> {
                try (var stream = javax.imageio.ImageIO.createImageInputStream(selected)) {
                    var readers = javax.imageio.ImageIO.getImageReaders(stream);
                    if (!readers.hasNext()) {
                        throw new IllegalArgumentException(TerrainMessages.text("invalidMask"));
                    }
                    var reader = readers.next();
                    TerrainBrushSettings.Mask decoded;
                    try {
                        reader.setInput(stream);
                        int width = reader.getWidth(0);
                        int height = reader.getHeight(0);
                        if (width > 4096 || height > 4096) {
                            throw new IllegalArgumentException(TerrainMessages.text("invalidMask"));
                        }
                        var image = reader.read(0);
                        float[] values = new float[width * height];
                        for (int y = 0; y < height; y++) {
                            for (int x = 0; x < width; x++) {
                                int pixel = image.getRGB(x, y);
                                values[y * width + x] = ((pixel >>> 16) & 255) / 255f * ((pixel >>> 24) & 255) / 255f;
                            }
                        }
                        decoded = new TerrainBrushSettings.Mask(width, height, values);
                    } finally {
                        reader.dispose();
                    }
                    java.awt.EventQueue.invokeLater(() -> {
                        mask = decoded;
                        load.setToolTipText(selected.getName());
                        publish();
                    });
                } catch (Exception failure) {
                    WorldEditorSupport.error(failure);
                } finally {
                    java.awt.EventQueue.invokeLater(() -> load.setEnabled(true));
                }
            });
        });
        clear.addActionListener(event -> {
            mask = null;
            load.setToolTipText(null);
            publish();
        });
        maskActions.add(activate);
        maskActions.add(load);
        maskActions.add(clear);
        javax.swing.JTextArea hint = new javax.swing.JTextArea(TerrainMessages.text("advancedHint"));
        hint.setEditable(false);
        hint.setOpaque(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        JPanel body = new JPanel(new BorderLayout(4, 8));
        body.add(maskActions, BorderLayout.NORTH);
        body.add(hint, BorderLayout.CENTER);
        validation.setForeground(javax.swing.UIManager.getColor("nb.errorForeground"));
        validation.setToolTipText(TerrainMessages.text("invalidBrushRange"));
        body.add(validation, BorderLayout.SOUTH);
        add(body, BorderLayout.CENTER);
    }

    private void publish() {
        try {
            changed.accept(new TerrainBrushSettings(value(hardness), value(falloff), value(minimumHeight),
                    value(maximumHeight), value(minimumSlope), value(maximumSlope), value(target), value(angle),
                    value(slopeAngle), value(slopeDirection), value(mix), mask));
            validation.setText(" ");
        } catch (IllegalArgumentException invalidRange) {
            validation.setText(TerrainMessages.text("invalidBrushRange"));
        }
    }

    private static JSpinner spinner(double value, double min, double max, double step) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, min, max, step));
        spinner.setMinimumSize(new java.awt.Dimension(64, 24));
        return spinner;
    }

    private static float value(JSpinner spinner) {
        return ((Number) spinner.getValue()).floatValue();
    }
}
