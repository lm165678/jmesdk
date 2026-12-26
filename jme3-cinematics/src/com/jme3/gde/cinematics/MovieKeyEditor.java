package com.jme3.gde.cinematics;

import com.jme3.math.FastMath;
import com.jme3.math.Quaternion;
import java.awt.Component;
import java.awt.GridLayout;
import javax.swing.*;

/**
 * Friendly authored units; quaternion storage is an internal document detail.
 */
final class MovieKeyEditor extends JPanel {

    private final MovieSequence.Kind kind;

    private final JSpinner frame;
    private final boolean toggle;

    private final JSpinner[] values;

    private final JCheckBox booleanValue = new JCheckBox("Enabled");

    private final JCheckBox cut = new JCheckBox("Cut to this shot");

    private final JComboBox<String> clip;

    private final JComboBox<MoviePath.Ease> ease = new JComboBox<>(MoviePath.Ease.values());

    MovieKeyEditor(MovieSequence.Kind kind, MovieSequence.Key key, int frames, String[] clips) {
        this(kind, key, frames, clips, null, "");
    }

    MovieKeyEditor(MovieSequence.Kind kind, MovieSequence.Key key, int frames, String[] clips,
            MoviePostProcessing.Value property, String label) {
        super(new GridLayout(0, 2, 8, 7));
        toggle = property != null && property.type().equals("boolean");
        this.kind = kind;
        frame = number(key.frame, 0, frames - 1, 1);
        row("Frame", frame);
        values = new JSpinner[11];
        clip = new JComboBox<>(clips);
        if (kind == MovieSequence.Kind.CAMERA || kind == MovieSequence.Kind.TRANSFORM) {
            for (int i = 0; i < 3; i++) {
                values[i] = number(key.values[i], -10000000, 10000000, .1);
                row("Position " + "XYZ".charAt(i), values[i]);
            }
            float[] angles = new Quaternion(key.values[3], key.values[4], key.values[5], key.values[6]).normalizeLocal().toAngles(null);
            for (int i = 0; i < 3; i++) {
                values[i + 3] = number(angles[i] * FastMath.RAD_TO_DEG, -36000, 36000, 1);
                row("Rotation " + "XYZ".charAt(i) + " (degrees)", values[i + 3]);
            }
            if (kind == MovieSequence.Kind.TRANSFORM) {
                for (int i = 0; i < 3; i++) {
                    values[7 + i] = number(key.values[7 + i], -100000, 100000, .1);
                    row("Scale " + "XYZ".charAt(i), values[7 + i]);
                }
            } else {
                values[7] = number(key.values[7], .00001, 1000000, .01);
                values[8] = number(key.values[8], .00002, 100000000, 10);
                values[10] = number(key.values[10], .1, 178.9, 1);
                row("Near clip", values[7]);
                row("Far clip", values[8]);
                row("Vertical FOV (degrees)", values[10]);
                cut.setSelected("CUT".equals(key.text));
                row("Shot transition", cut);
            }
        } else if (kind == MovieSequence.Kind.FPP) {
            if (toggle) {
                booleanValue.setSelected(key.values[0] >= .5f);
                row(label, booleanValue);
            } else {
                boolean integer = property != null && property.type().equals("int");
                values[0] = number(key.values[0], -Float.MAX_VALUE, Float.MAX_VALUE, integer ? 1 : .01);
                row(label, values[0]);
                cut.setSelected("CUT".equals(key.text));
                cut.setText("Hold previous value until this key");
                row("Transition", cut);
            }
        } else if (kind == MovieSequence.Kind.PATH) {
            values[0] = number(key.values[0] * 100f, 0, 100, 1);
            row("Distance along path (%)", values[0]);
            ease.setSelectedItem(MoviePath.easing(key));
            row("Ease to next key", ease);
        } else if (kind == MovieSequence.Kind.CLIP) {
            clip.setSelectedItem(key.text);
            row("Animation clip", clip);
            values[0] = number(key.values[0], 0, 1000000, .01);
            values[1] = number(key.values[1], 0, 1000, .1);
            row("Clip offset (seconds)", values[0]);
            row("Playback speed", values[1]);
        } else if (kind == MovieSequence.Kind.TRIGGER) {
            row("Trigger event", new JLabel("Fire once at this frame"));
        } else if (kind == MovieSequence.Kind.BOOLEAN) {
            booleanValue.setSelected(key.values[0] != 0);
            row("Parameter value", booleanValue);
        } else {
            values[0] = number(key.values[0], -100000000, 100000000, .1);
            row("Parameter value", values[0]);
        }
    }

    MovieSequence.Key key() {
        if (kind == MovieSequence.Kind.FPP) {
            float result = toggle ? (booleanValue.isSelected() ? 1 : 0) : value(0);
            return new MovieSequence.Key(((Number) frame.getValue()).intValue(),
                    new float[]{result}, cut.isSelected() ? "CUT" : "");
        }
        if (kind == MovieSequence.Kind.PATH) {
            return new MovieSequence.Key(((Number) frame.getValue()).intValue(),
                    new float[]{value(0) / 100f}, ease.getSelectedItem().toString());
        }
        if (kind == MovieSequence.Kind.CAMERA || kind == MovieSequence.Kind.TRANSFORM) {
            float[] data = new float[kind == MovieSequence.Kind.CAMERA ? 11 : 10];
            for (int i = 0; i < 3; i++) {
                data[i] = value(i);
            }
            Quaternion rotation = new Quaternion().fromAngles(value(3) * FastMath.DEG_TO_RAD, value(4) * FastMath.DEG_TO_RAD, value(5) * FastMath.DEG_TO_RAD);
            data[3] = rotation.getX();
            data[4] = rotation.getY();
            data[5] = rotation.getZ();
            data[6] = rotation.getW();
            data[7] = value(7);
            data[8] = value(8);
            if (kind == MovieSequence.Kind.TRANSFORM) {
                data[9] = value(9);
            } else {
                data[10] = value(10);
            }
            return new MovieSequence.Key(((Number) frame.getValue()).intValue(), data, cut.isSelected() ? "CUT" : "");
        }
        float[] data = kind == MovieSequence.Kind.TRIGGER ? new float[] { 1 } : kind == MovieSequence.Kind.BOOLEAN ? new float[] { booleanValue.isSelected() ? 1 : 0 } : kind == MovieSequence.Kind.CLIP ? new float[] { value(0), value(1) } : new float[] { value(0) };
        return new MovieSequence.Key(((Number) frame.getValue()).intValue(), data, kind == MovieSequence.Kind.CLIP ? java.util.Objects.toString(clip.getSelectedItem(), "") : "");
    }

    private float value(int i) {
        return ((Number) values[i].getValue()).floatValue();
    }

    private void row(String label, Component component) {
        add(new JLabel(label));
        add(component);
    }

    private static JSpinner number(double value, double min, double max, double step) {
        return new JSpinner(new SpinnerNumberModel(value, min, max, step));
    }
}
