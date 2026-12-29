package com.jme3.gde.scenecomposer;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.SwingUtilities;

/** Check the actual Swing form without launching NetBeans or starting a job. */
public final class RadiosityOptionsSmoke {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var form = new RadiosityBakePanel((scene, job, progress, finish) -> false, busy -> {});
            var controls = new ArrayList<Component>();
            collect(form, controls);
            var method = (JComboBox<?>) controls.stream().filter(c -> c instanceof JComboBox<?> combo
                    && "OpenGL hemicube".equals(combo.getSelectedItem())).findFirst().orElseThrow();
            var soft = find(controls, "Soften indirect (OpenGL)");
            var ao = find(controls, "AO only (white sky)");
            var indirect = find(controls, "Indirect lighting");
            var sky = find(controls, "Sky lighting");
            verify(soft, true, false, form);
            soft.doClick();
            verify(soft, true, true, form);
            var dual = find(controls, "Two OpenGL contexts");
            dual.doClick();
            method.setSelectedItem("OpenGL BVH");
            verify(soft, true, true, form);
            if (!form.settings().gpuBvh() || !form.settings().openGl()
                    || form.settings().dualGl() || dual.isEnabled()) {
                throw new AssertionError("Incorrect GPU BVH settings");
            }
            method.setSelectedItem("CPU BVH");
            if (form.settings().gpuBvh() || form.settings().openGl()) {
                throw new AssertionError("CPU mode leaked GL flags");
            }
            verify(soft, false, false, form);
            method.setSelectedItem("OpenGL hemicube");
            if (form.settings().gpuBvh() || !form.settings().dualGl()) {
                throw new AssertionError("Hemicube settings were lost");
            }
            verify(soft, true, true, form);
            ao.doClick();
            verify(soft, false, false, form);
            ao.doClick();
            indirect.doClick();
            sky.doClick();
            find(controls, "Bake direct (directional)").doClick();
            verify(soft, false, false, form);
            sky.doClick();
            verify(soft, true, true, form);
            soft.doClick();
            verify(soft, true, false, form);
        });
        System.out.println("GL_SOFTEN_OPTIONS_PASS");
    }

    private static void verify(JCheckBox box, boolean enabled, boolean expected, RadiosityBakePanel form) {
        if (box.isEnabled() != enabled || form.settings().softenGl() != expected) {
            throw new AssertionError("Unexpected OpenGL softening state");
        }
    }

    private static JCheckBox find(List<Component> controls, String text) {
        return (JCheckBox) controls.stream().filter(c -> c instanceof JCheckBox box
                && box.getText().equals(text)).findFirst().orElseThrow();
    }

    private static void collect(Container root, List<Component> result) {
        for (Component child : root.getComponents()) {
            result.add(child);
            if (child instanceof Container group) {
                collect(group, result);
            }
        }
    }
}
