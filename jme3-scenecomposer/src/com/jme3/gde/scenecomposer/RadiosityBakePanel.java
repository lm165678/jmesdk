package com.jme3.gde.scenecomposer;

import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.scene.lightmapper.BakeSettings;
import com.jme3.gde.core.scene.lightmapper.RadiosityBake;
import java.awt.*;
import java.util.function.*;
import javax.swing.*;
import org.openide.awt.StatusDisplayer;

/** Scene-level options. The bake queue and native process outlive selection changes. */
final class RadiosityBakePanel extends JPanel {
    private final JComboBox<String> quality = new JComboBox<>(new String[]{"Preview", "Medium", "High", "Ultra"});
    private static final String HEMICUBE = "OpenGL hemicube";
    private static final String GPU_BVH = "OpenGL BVH";
    private static final String CPU_BVH = "CPU BVH";
    private final JComboBox<String> method = new JComboBox<>(new String[]{HEMICUBE, GPU_BVH, CPU_BVH});
    private final JComboBox<Integer> size = new JComboBox<>(new Integer[]{64, 128, 256, 512, 1024, 2048, 4096});
    private final JComboBox<Integer> hemisphere = new JComboBox<>(new Integer[]{16, 32, 64, 128, 256, 512});
    private final JSpinner bounces = new JSpinner(new SpinnerNumberModel(3, 1, 16, 1));
    private final JSpinner interpolation = new JSpinner(new SpinnerNumberModel(2, 0, 8, 1));
    private final JSpinner rays = new JSpinner(new SpinnerNumberModel(64, 1, 8192, 8));
    private final JSpinner threshold = new JSpinner(new SpinnerNumberModel(.01, 0., 10., .001));
    private final JSpinner near = new JSpinner(new SpinnerNumberModel(.001, .00001, 100., .001));
    private final JSpinner far = new JSpinner(new SpinnerNumberModel(100., .01, 100000., 10.));
    private final JSpinner skyValue = new JSpinner(new SpinnerNumberModel(0., 0., 10000., .05));
    private final JCheckBox regenerate = new JCheckBox("Regenerate UV2", false);
    private final JCheckBox sun = new JCheckBox("Directional lights", true);
    private final JCheckBox point = new JCheckBox("Point lights", true);
    private final JCheckBox spot = new JCheckBox("Spot lights", true);
    private final JCheckBox emission = new JCheckBox("Emissive surfaces", true);
    private final JCheckBox sky = new JCheckBox("Sky lighting", true);
    private final JCheckBox indirect = new JCheckBox("Indirect lighting", true);
    private final JCheckBox direct = new JCheckBox("Bake direct (directional)", false);
    private final JCheckBox direction = new JCheckBox("Generate direction data", true);
    private final JCheckBox soften = new JCheckBox("Soften indirect (OpenGL)", false);
    private final JCheckBox dual = new JCheckBox("Two OpenGL contexts", false);
    private final JCheckBox ao = new JCheckBox("AO only (white sky)", false);
    private final JCheckBox dilation = new JCheckBox("Dilation", true);
    private final JCheckBox seams = new JCheckBox("Smooth Lightmap seams", true);
    private final JCheckBox mip = new JCheckBox("Generate safe mipmaps", true);
    private final JCheckBox incremental = new JCheckBox("Reuse unchanged transport", true);
    private final JButton start = new JButton("Bake Lightmaps");
    private final JButton stop = new JButton("Cancel");
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JTextArea details = new JTextArea(2, 18);
    private final JPanel config = new JPanel();
    private RadiosityBake job;
    private SceneRequest scene;

    interface Start {
        boolean run(SceneRequest request, RadiosityBake job,
                BiConsumer<Integer, String> report, Consumer<String> finished);
    }

    RadiosityBakePanel(Start submit, Consumer<Boolean> running) {
        super(new BorderLayout(0, 4));
        quality.setSelectedIndex(2);
        size.setSelectedItem(512);
        hemisphere.setSelectedItem(64);
        config.setLayout(new BoxLayout(config, BoxLayout.Y_AXIS));
        row("Quality", quality);
        method.setToolTipText("OpenGL BVH batches rays on the GPU for large scenes. "
                + "Use CPU BVH if the GPU cannot fit the scene. Hemicube rasterizes five views per sample.");
        row("Integrator", method);
        dual.setToolTipText("Two receivers at once, separate GPU copies. Wait for all meshes before the next bounce. May use more VRAM.");
        dual.setAlignmentX(Component.LEFT_ALIGNMENT);
        config.add(dual);
        soften.setToolTipText("Smooth the final OpenGL indirect Lightmap within similar surfaces. "
                + "Rebake to apply. CPU BVH, AO only and direct shadows are unaffected.");
        soften.setAlignmentX(Component.LEFT_ALIGNMENT);
        config.add(soften);
        row("Resolution", size);
        row("Hemisphere size", hemisphere);
        row("Diffuse bounces", bounces);
        row("Interpolation", interpolation);
        row("Threshold", threshold);
        row("BVH rays / texel", rays);
        row("Near plane", near);
        row("Far plane", far);
        row("Fallback sky", skyValue);
        size.setToolTipText("Minimum per mesh. Reuses larger UV2 layouts. Regenerate UV2 to recompute packing and margins.");
        rays.setToolTipText("Rays per texel for OpenGL BVH and CPU BVH. Hemicube uses these for "
                + "angular gradients and missed samples.");
        skyValue.setToolTipText("Linear grey sky radiance when the scene has no captured environment or ambient light.");
        direct.setToolTipText("Static shadow-casting directional lights only. Local light direct shading stays live.");
        direction.setToolTipText("Store directional response for the runtime Directional indirect Lightmaps switch.");
        incremental.setToolTipText("Reuse the last whole-scene illumination when only post-processing options changed.");
        far.setToolTipText("Range for bounced light, directional shadow rays and AO. "
                + "Distant static surfaces still block the sky.");
        sky.setToolTipText("<html>Only first-bounce rays escaping the scene receive diffuse sky light.<br>"
                + "The bake does not sample the viewport. Re-bake after changing Sky lighting.<br>"
                + "For rough reflections, use GI streaming &gt; GI specular occlusion &gt; Apply.</html>");
        ao.setToolTipText("Replaces indirect light with cosine-weighted white-sky visibility. Ctrl+Z restores the previous bake.");
        for (JCheckBox option : new JCheckBox[]{regenerate, ao, sun, point, spot, emission, sky, indirect,
                direct, direction, dilation, seams, mip, incremental}) {
            option.setAlignmentX(Component.LEFT_ALIGNMENT);
            config.add(option);
        }
        var scroll = new JScrollPane(config, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setPreferredSize(new Dimension(220, 282));
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        add(scroll, BorderLayout.CENTER);
        JPanel actions = new JPanel(new GridLayout(1, 2, 4, 0));
        actions.add(start);
        actions.add(stop);
        JPanel footer = new JPanel(new BorderLayout(0, 3));
        footer.add(actions, BorderLayout.NORTH);
        progress.setStringPainted(true);
        footer.add(progress, BorderLayout.CENTER);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        details.setEditable(false);
        details.setOpaque(false);
        footer.add(details, BorderLayout.SOUTH);
        add(footer, BorderLayout.SOUTH);
        quality.addActionListener(e -> {
            int q = quality.getSelectedIndex();
            size.setSelectedItem(128 << q);
            hemisphere.setSelectedItem(16 << q);
            bounces.setValue(q + 1);
            rays.setValue(16 << q);
            interpolation.setValue(q == 3 ? 1 : 2);
            threshold.setValue(new double[]{.04, .02, .01, .003}[q]);
        });
        method.addActionListener(e -> refresh());
        ao.addActionListener(e -> refresh());
        indirect.addActionListener(e -> refresh());
        sky.addActionListener(e -> refresh());
        sun.addActionListener(e -> refresh());
        start.addActionListener(e -> {
            try {
                var bake = new RadiosityBake(scene, settings());
                if (!submit.run(scene, bake, (percent, text) -> {
                    progress.setValue(percent);
                    details.setText(text);
                    details.setToolTipText(text);
                }, text -> {
                    job = null;
                    running.accept(false);
                    refresh();
                    progress.setValue(text.startsWith("Baked ") ? 100 : 0);
                    details.setText(text);
                    details.setToolTipText(text);
                    StatusDisplayer.getDefault().setStatusText(text);
                })) {
                    details.setText("Finish or cancel the current bake first.");
                    return;
                }
                job = bake;
                progress.setValue(0);
                details.setText("Preparing static receivers...");
                running.accept(true);
                refresh();
            } catch (IllegalArgumentException ex) {
                details.setText(ex.getMessage());
            }
        });
        stop.addActionListener(e -> {
            if (job != null && job.cancel()) {
                details.setText("Cancelling bake...");
                stop.setEnabled(false);
            }
        });
        refresh();
    }

    void setScene(SceneRequest request) {
        if (scene != request && job != null) {
            job.cancel();
        }
        scene = request;
        refresh();
    }

    private void refresh() {
        boolean idle = job == null;
        for (Component child : config.getComponents()) {
            child.setEnabled(idle);
            if (child instanceof JPanel row) {
                for (Component field : row.getComponents()) {
                    field.setEnabled(idle);
                }
            }
        }
        for (var option : new JCheckBox[]{sun, point, spot, emission, sky, indirect}) {
            option.setEnabled(idle && !ao.isSelected());
        }
        direct.setEnabled(idle && !ao.isSelected() && sun.isSelected());
        boolean gl = idle && !CPU_BVH.equals(method.getSelectedItem());
        boolean hemicube = idle && HEMICUBE.equals(method.getSelectedItem());
        dual.setEnabled(hemicube);
        soften.setEnabled(gl && !ao.isSelected() && (indirect.isSelected() || sky.isSelected()));
        interpolation.setEnabled(hemicube);
        threshold.setEnabled(hemicube);
        hemisphere.setEnabled(hemicube);
        start.setEnabled(idle && scene != null);
        stop.setEnabled(!idle);
    }

    private void row(String name, JComponent value) {
        var row = new JPanel(new GridLayout(1, 2, 4, 0));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(new JLabel(name));
        row.add(value);
        config.add(row);
    }

    private static float value(JSpinner spinner) {
        return ((Number) spinner.getValue()).floatValue();
    }

    BakeSettings settings() {
        return new BakeSettings(!CPU_BVH.equals(method.getSelectedItem()), ao.isSelected(),
                (Integer) size.getSelectedItem(), (Integer) hemisphere.getSelectedItem(),
                (int) value(bounces), (int) value(interpolation), (int) value(rays),
                value(threshold), value(near), value(far), sun.isSelected(), point.isSelected(),
                spot.isSelected(), emission.isSelected(), sky.isSelected(), value(skyValue),
                indirect.isSelected(), direct.isEnabled() && direct.isSelected(), direction.isSelected(),
                dilation.isSelected(), seams.isSelected(), mip.isSelected(), incremental.isSelected(),
                regenerate.isSelected(), dual.isEnabled() && dual.isSelected(),
                soften.isEnabled() && soften.isSelected(), GPU_BVH.equals(method.getSelectedItem()));
    }
}
