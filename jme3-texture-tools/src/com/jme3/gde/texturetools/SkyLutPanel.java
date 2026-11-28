package com.jme3.gde.texturetools;

import com.jme3.environment.sky.AtmosphereSettings;
import com.jme3.environment.sky.SkyLutAsset;
import com.jme3.environment.sky.SkyLutGenerator;
import com.jme3.math.Vector3f;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;

/** Editable optical inputs; generation and transactional export never run on EDT. */
public final class SkyLutPanel extends JPanel {
    private final AtmosphereSettings defaults = new AtmosphereSettings();
    private final JPanel fields = new JPanel(new GridLayout(0, 2, 8, 5));
    private final List<JComponent> inputs = new ArrayList<>();
    private final JSpinner planet = number(defaults.getPlanetRadius(), .001, 1000000, 1);
    private final JSpinner height = number(defaults.getAtmosphereHeight(), .001, 100000, 1);
    private final JSpinner rayleighHeight = number(defaults.getRayleighScaleHeight(), .001, 100000, .1);
    private final JSpinner mieHeight = number(defaults.getMieScaleHeight(), .001, 100000, .1);
    private final JSpinner mieScattering = number(defaults.getMieScattering(), 0, 1000, .0001);
    private final JSpinner mieAbsorption = number(defaults.getMieAbsorption(), 0, 1000, .0001);
    private final JSpinner ozoneCenter = number(defaults.getOzoneCenterHeight(), 0, 100000, 1);
    private final JSpinner ozoneWidth = number(defaults.getOzoneWidth(), .001, 100000, 1);
    private final JSpinner[] rayleigh = vector(defaults.getRayleighScattering(), 1000, .0001);
    private final JSpinner[] ozone = vector(defaults.getOzoneAbsorption(), 1000, .0001);
    private final JSpinner[] albedo = vector(defaults.getGroundAlbedo(), 1, .01);
    private final JSpinner transWidth = integer(defaults.getTransmittanceWidth(), 2, 2048);
    private final JSpinner transHeight = integer(defaults.getTransmittanceHeight(), 2, 512);
    private final JSpinner multiSize = integer(defaults.getMultiScatteringSize(), 2, 256);
    private final JSpinner transSamples = integer(defaults.getTransmittanceSamples(), 1, 512);
    private final JSpinner scatteringSamples = integer(defaults.getScatteringSamples(), 1, 256);
    private final JSpinner multiSamples = integer(defaults.getMultiScatteringSamples(), 1, 256);
    private final JTextField root = new JTextField();
    private final JTextField key = new JTextField("Textures/Sky/Earth");
    private final JButton generate = new JButton("Generate");
    private final JButton export = new JButton("Export assets...");
    private final JButton browse = new JButton("Browse...");
    private final JLabel status = new JLabel("Optical LUTs are independent of sun and camera position.");
    private final JLabel transmissionPreview = new JLabel("Transmittance");
    private final JLabel multiPreview = new JLabel("Multiple scattering");
    private SkyLutAsset result;
    private AtmosphereSettings generatedSettings;
    private SwingWorker<?, ?> worker;
    private boolean busy;
    private boolean publishing;
    private boolean closed;

    public SkyLutPanel() {
        super(new BorderLayout(8, 8));
        addRow("Planet radius (km)", planet);
        addRow("Atmosphere height (km)", height);
        addRow("Rayleigh scale height (km)", rayleighHeight);
        addRow("Mie scale height (km)", mieHeight);
        addRow("Rayleigh scattering RGB (1/km)", vectorPanel(rayleigh));
        addRow("Mie scattering (1/km)", mieScattering);
        addRow("Mie absorption (1/km)", mieAbsorption);
        addRow("Ozone absorption RGB (1/km)", vectorPanel(ozone));
        addRow("Ozone center height (km)", ozoneCenter);
        addRow("Ozone half width (km)", ozoneWidth);
        addRow("Ground albedo RGB", vectorPanel(albedo));
        addRow("Transmittance width", transWidth);
        addRow("Transmittance height", transHeight);
        addRow("Multiple scattering width / height", multiSize);
        addRow("Transmittance integration samples", transSamples);
        addRow("Scattering integration samples", scatteringSamples);
        addRow("Multiple scattering directions", multiSamples);
        JScrollPane scroll = new JScrollPane(fields);
        scroll.setBorder(null);
        add(scroll, BorderLayout.CENTER);
        JPanel lower = new JPanel();
        lower.setLayout(new javax.swing.BoxLayout(lower, javax.swing.BoxLayout.Y_AXIS));
        JPanel previews = new JPanel(new GridLayout(1, 2, 8, 0));
        transmissionPreview.setHorizontalAlignment(JLabel.CENTER);
        multiPreview.setHorizontalAlignment(JLabel.CENTER);
        transmissionPreview.setVerticalTextPosition(JLabel.BOTTOM);
        multiPreview.setVerticalTextPosition(JLabel.BOTTOM);
        transmissionPreview.setHorizontalTextPosition(JLabel.CENTER);
        multiPreview.setHorizontalTextPosition(JLabel.CENTER);
        previews.add(transmissionPreview);
        previews.add(multiPreview);
        lower.add(previews);
        JPanel paths = new JPanel(new GridLayout(0, 1, 4, 4));
        paths.add(new JLabel("Project assets folder"));
        JPanel rootRow = new JPanel(new BorderLayout(6, 0));
        rootRow.add(root, BorderLayout.CENTER);
        rootRow.add(browse, BorderLayout.EAST);
        paths.add(rootRow);
        paths.add(new JLabel("Asset key without extension"));
        paths.add(key);
        lower.add(paths);
        JPanel actions = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING));
        generate.setName("sky.generate");
        export.setName("sky.export");
        root.setName("sky.root");
        key.setName("sky.key");
        actions.add(generate);
        actions.add(export);
        lower.add(actions);
        lower.add(status);
        add(lower, BorderLayout.SOUTH);
        generate.addActionListener(event -> generate());
        export.addActionListener(event -> export());
        browse.addActionListener(event -> {
            Path selected = SkinTextureInput.chooseProject(this);
            if (selected != null) {
                root.setText(selected.toString());
            }
        });
        javax.swing.event.DocumentListener outputChanged = new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent event) {
                updateActions();
            }
            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent event) {
                updateActions();
            }
            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent event) {
                updateActions();
            }
        };
        root.getDocument().addDocumentListener(outputChanged);
        key.getDocument().addDocumentListener(outputChanged);
        updateActions();
    }

    private JSpinner number(double value, double min, double max, double step) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, min, max, step));
        spinner.setEditor(new JSpinner.NumberEditor(spinner, "0.#########"));
        inputs.add(spinner);
        spinner.addChangeListener(event -> invalidateResult());
        return spinner;
    }

    private JSpinner integer(int value, int min, int max) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, min, max, 1));
        inputs.add(spinner);
        spinner.addChangeListener(event -> invalidateResult());
        return spinner;
    }

    private JSpinner[] vector(Vector3f value, double maximum, double step) {
        return new JSpinner[]{number(value.x, 0, maximum, step), number(value.y, 0, maximum, step),
            number(value.z, 0, maximum, step)};
    }

    private static JPanel vectorPanel(JSpinner[] values) {
        JPanel panel = new JPanel(new GridLayout(1, 3, 4, 0));
        for (JSpinner value : values) {
            panel.add(value);
        }
        return panel;
    }

    private void addRow(String label, JComponent input) {
        JLabel text = new JLabel(label);
        text.setLabelFor(input);
        fields.add(text);
        fields.add(input);
    }

    private void invalidateResult() {
        result = null;
        generatedSettings = null;
        if (status != null) {
            status.setText("Parameters changed; generate to update the optical LUTs.");
            transmissionPreview.setIcon(null);
            multiPreview.setIcon(null);
        }
        updateActions();
    }

    private AtmosphereSettings snapshot() throws java.text.ParseException {
        for (JComponent input : inputs) {
            ((JSpinner) input).commitEdit();
        }
        AtmosphereSettings air = new AtmosphereSettings();
        air.setPlanetRadius(value(planet));
        air.setAtmosphereHeight(value(height));
        air.setRayleighScaleHeight(value(rayleighHeight));
        air.setMieScaleHeight(value(mieHeight));
        air.setRayleighScattering(value(rayleigh));
        air.setMieScattering(value(mieScattering));
        air.setMieAbsorption(value(mieAbsorption));
        air.setOzoneAbsorption(value(ozone));
        air.setOzoneCenterHeight(value(ozoneCenter));
        air.setOzoneWidth(value(ozoneWidth));
        air.setGroundAlbedo(value(albedo));
        air.setTransmittanceWidth(((Number) transWidth.getValue()).intValue());
        air.setTransmittanceHeight(((Number) transHeight.getValue()).intValue());
        air.setMultiScatteringSize(((Number) multiSize.getValue()).intValue());
        air.setTransmittanceSamples(((Number) transSamples.getValue()).intValue());
        air.setScatteringSamples(((Number) scatteringSamples.getValue()).intValue());
        air.setMultiScatteringSamples(((Number) multiSamples.getValue()).intValue());
        return air;
    }

    private static float value(JSpinner field) {
        return ((Number) field.getValue()).floatValue();
    }

    private static Vector3f value(JSpinner[] fields) {
        return new Vector3f(value(fields[0]), value(fields[1]), value(fields[2]));
    }

    private void generate() {
        if (busy || closed) {
            return;
        }
        final AtmosphereSettings settings;
        try {
            settings = snapshot();
        } catch (Exception error) {
            status.setText("Invalid parameters: " + error.getMessage());
            return;
        }
        setBusy(true);
        status.setText("Generating optical LUTs on CPU...");
        worker = new SwingWorker<SkyLutAsset, Void>() {
            @Override
            protected SkyLutAsset doInBackground() {
                return SkyLutGenerator.generate(settings);
            }
            @Override
            protected void done() {
                if (closed) {
                    return;
                }
                try {
                    result = get();
                    generatedSettings = settings;
                    transmissionPreview.setIcon(new ImageIcon(preview(result.getTransmittance(), result.getWidth(), result.getHeight(), false)));
                    multiPreview.setIcon(new ImageIcon(preview(result.getMultiScattering(), result.getMultiScatteringSize(), result.getMultiScatteringSize(), true)));
                    transmissionPreview.setText("Transmittance " + result.getWidth() + " × " + result.getHeight());
                    multiPreview.setText("Multiple scattering " + result.getMultiScatteringSize() + " × " + result.getMultiScatteringSize());
                    status.setText("Linear RGBA32F tables; previews use sRGB (multiple scattering tone mapped).");
                } catch (Exception error) {
                    result = null;
                    status.setText("Generation failed: " + cause(error));
                } finally {
                    setBusy(false);
                }
            }
        };
        worker.execute();
    }

    private static BufferedImage preview(float[] data, int width, int height, boolean toneMap) {
        int displayWidth = width == height ? 96 : Math.min(width, 280);
        int displayHeight = width == height ? 96 : Math.min(height, 96);
        BufferedImage image = new BufferedImage(displayWidth, displayHeight, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < displayHeight; y++) {
            for (int x = 0; x < displayWidth; x++) {
                int sourceX = x * (width - 1) / Math.max(1, displayWidth - 1);
                int sourceY = y * (height - 1) / Math.max(1, displayHeight - 1);
                int rgb = 0;
                for (int channel = 0; channel < 3; channel++) {
                    double linear = Math.max(0, data[(sourceY * width + sourceX) * 4 + channel]);
                    if (toneMap) {
                        linear /= 1 + linear;
                    }
                    double srgb = linear <= .0031308 ? 12.92 * linear : 1.055 * Math.pow(linear, 1 / 2.4) - .055;
                    rgb = (rgb << 8) | (int) Math.round(Math.min(1, srgb) * 255);
                }
                image.setRGB(x, displayHeight - y - 1, rgb);
            }
        }
        return image;
    }

    private void export() {
        if (busy || closed || result == null) {
            return;
        }
        final Path assetRoot;
        final String outputKey = key.getText().trim();
        final List<Path> targets;
        try {
            assetRoot = Path.of(root.getText().trim()).toAbsolutePath().normalize();
            if (!Files.isDirectory(assetRoot)) {
                throw new IllegalArgumentException("Select an existing project assets folder");
            }
            targets = SkyLutExport.targets(assetRoot, outputKey);
        } catch (Exception error) {
            status.setText("Cannot export: " + error.getMessage());
            return;
        }
        boolean replace = targets.stream().anyMatch(Files::exists);
        if (replace && JOptionPane.showConfirmDialog(this, "Replace the existing Sky LUT and settings assets?",
                "Replace Sky assets", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        SkyLutAsset asset = result;
        AtmosphereSettings settings = generatedSettings.clone();
        publishing = true;
        setBusy(true);
        status.setText("Exporting complete LUT and matching settings...");
        worker = new SwingWorker<List<Path>, Void>() {
            @Override
            protected List<Path> doInBackground() throws Exception {
                return SkyLutExport.write(assetRoot, outputKey, asset, settings, replace);
            }
            @Override
            protected void done() {
                publishing = false;
                if (closed) {
                    return;
                }
                try {
                    get();
                    status.setText("Exported " + outputKey + ".sky-lut.j3o and matching .sky-settings.j3o");
                } catch (Exception error) {
                    status.setText("Export failed: " + cause(error));
                } finally {
                    setBusy(false);
                }
            }
        };
        worker.execute();
    }

    private void setBusy(boolean value) {
        busy = value;
        for (JComponent input : inputs) {
            input.setEnabled(!value);
        }
        root.setEnabled(!value);
        key.setEnabled(!value);
        browse.setEnabled(!value);
        updateActions();
    }

    private void updateActions() {
        if (generate == null || export == null) {
            return;
        }
        generate.setEnabled(!closed && !busy);
        export.setEnabled(!closed && !busy && result != null && !root.getText().isBlank() && !key.getText().isBlank());
    }

    private static String cause(Throwable error) {
        while (error.getCause() != null) {
            error = error.getCause();
        }
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    public void close() {
        closed = true;
        if (worker != null && !publishing) {
            worker.cancel(true);
        }
        updateActions();
    }
}
