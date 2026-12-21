package com.jme3.gde.scenecomposer;
import javax.swing.*;
import java.lang.reflect.*;
public final class HistogramFilmPanelSmoke {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                EditorPostProcessingPanel panel = new EditorPostProcessingPanel();
                Field field = panel.getClass().getDeclaredField("inputs");
                field.setAccessible(true);
                java.util.Map<String,JComponent> inputs = (java.util.Map<String,JComponent>) field.get(panel);
                JCheckBox shaderOutput = (JCheckBox) inputs.get("ShaderSrgbOutput");
                if (shaderOutput == null || !shaderOutput.isSelected()
                        || !shaderOutput.getToolTipText().contains("floating-point")) {
                    throw new AssertionError("Shader output toggle/default/tooltip mismatch");
                }
                if (inputs.get("MinBrightness").isEnabled() || inputs.get("FilmSlope").isEnabled()) {
                    throw new AssertionError("Old scenes should keep old modes");
                }
                ((JCheckBox) inputs.get("HistogramExposure")).setSelected(true);
                ((JCheckBox) inputs.get("FilmLutTonemap")).setSelected(true);
                Method update = panel.getClass().getDeclaredMethod("updateModeControls");
                update.setAccessible(true);
                update.invoke(panel);
                if (!inputs.get("MinBrightness").isEnabled() || !inputs.get("FilmSlope").isEnabled()
                        || inputs.get("ExposureMin").isEnabled() || inputs.get("FilmicCurve").isEnabled()) {
                    throw new AssertionError("Mode control enablement mismatch");
                }
                for (String key : new String[]{"HistogramExposure","FilmLutTonemap","FilmSlope","GradingGammaRed"}) {
                    if (inputs.get(key).getToolTipText().contains("Post"+key)) {
                        throw new AssertionError("Missing tooltip: "+key);
                    }
                }
                Field refreshing = panel.getClass().getDeclaredField("refreshing");
                refreshing.setAccessible(true);
                refreshing.setBoolean(panel, true);
                Field cardsField = panel.getClass().getDeclaredField("aaCards");
                cardsField.setAccessible(true);
                JPanel cards = (JPanel) cardsField.get(panel);
                JComboBox<?> mode = (JComboBox<?>) inputs.get("AntiAliasing");
                if (mode.getSelectedIndex() != 1) {
                    throw new AssertionError("Default AA changed");
                }
                for (int selected : new int[]{2, 1, 0, 2}) {
                    mode.setSelectedIndex(selected);
                    update.invoke(panel);
                    for (int index = 0; index < 3; index++) {
                        if (cards.getComponent(index).isVisible() != (index == selected)) {
                            throw new AssertionError("Wrong AA parameter panel");
                        }
                    }
                }
                ((JCheckBox) inputs.get("LegacyPipeline")).setSelected(true);
                update.invoke(panel);
                if (mode.isEnabled() || !cards.getComponent(0).isVisible()) {
                    throw new AssertionError("Legacy mode shows inactive AA controls");
                }
                ((JCheckBox) inputs.get("LegacyPipeline")).setSelected(false);
                update.invoke(panel);
                if (!mode.isEnabled() || mode.getSelectedIndex() != 2 || !cards.getComponent(2).isVisible()) {
                    throw new AssertionError("AA mode was lost after legacy comparison");
                }
                Method apply = panel.getClass().getDeclaredMethod("applySettings", java.util.Map.class);
                apply.setAccessible(true);
                JCheckBox exposure = (JCheckBox) inputs.get("Exposure");
                apply.invoke(panel, java.util.Map.of("Exposure", 0d, "AutomaticExposure", 1d));
                if (exposure.isSelected() || !exposure.isEnabled() || inputs.get("AutomaticExposure").isEnabled()
                        || inputs.get("ExposureCompensation").isEnabled() || inputs.get("ExposureMin").isEnabled()) {
                    throw new AssertionError("A saved exposure bypass must be visible and reversible");
                }
                apply.invoke(panel, java.util.Map.of("Exposure", 1d, "AutomaticExposure", 0d));
                if (!inputs.get("ExposureCompensation").isEnabled() || inputs.get("HistogramExposure").isEnabled()) {
                    throw new AssertionError("Manual exposure must retain EV compensation");
                }
                apply.invoke(panel, java.util.Map.of("FXAA", 1d));
                if (!exposure.isSelected() || !inputs.get("ExposureMin").isEnabled()
                        || exposure.getToolTipText().contains("PostExposure")) {
                    throw new AssertionError("Default exposure must remain enabled for old scenes");
                }
                JComboBox<?> upscaling = (JComboBox<?>) inputs.get("Upscaling");
                if (upscaling.getSelectedIndex() != 0 || !shaderOutput.isSelected()) {
                    throw new AssertionError("Old scenes must default to no upscaling and shader output");
                }
                apply.invoke(panel, java.util.Map.of("Upscaling", 2d, "AntiAliasing", 2d, "UpscalingScale", .5d));
                if (mode.isEnabled() || mode.getSelectedIndex() != 2
                        || ((Number) ((JSpinner) inputs.get("UpscalingScale")).getValue()).doubleValue() != .5d) {
                    throw new AssertionError("FSR2 did not preserve/bypass AA or restore render scale");
                }
                apply.invoke(panel, java.util.Map.of("Upscaling", 0d, "AntiAliasing", 2d));
                if (!mode.isEnabled() || mode.getSelectedIndex() != 2) {
                    throw new AssertionError("AA preference was lost when upscaling was disabled");
                }
                System.out.println("HISTOGRAM_FILM_POST_PANEL_PASS");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        System.exit(0);
    }
}
