/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.renderer.DepthPrePassMode;
import com.jme3.renderer.ProjectRenderSettings;
import com.jme3.scene.plugins.sdf.SDFGISettings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Standalone EDT and project asset round trip with no IDE or device startup. */
public final class SdfGiSettingsSmoke {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("sdfgi-settings-").toRealPath();
        Path file = root.resolve(ProjectRenderSettings.ASSET);
        Files.createDirectories(file.getParent());
        Properties properties = new Properties();
        properties.setProperty(ProjectRenderSettings.DEPTH_PRE_PASS, DepthPrePassMode.MaskedOnly.name());
        properties.setProperty("custom", "unrelated");
        ProjectAssetProperties.publish(file, properties);
        DesktopAssetManager assets = new DesktopAssetManager(false);
        assets.registerLocator(root.toString(), FileLocator.class);
        check(SDFGISettings.load(assets, true).isShaderVoxelization(), "SDK missing-key preference");
        check(!SDFGISettings.load(assets, true).isSmoothDistanceTransition(), "Legacy project must keep distance sampling");
        check(!SDFGISettings.load(assets).isShaderVoxelization(), "Application compatibility default");
        Properties updated = ProjectAssetProperties.properties(file);
        SwingUtilities.invokeAndWait(() -> edit(updated));
        ProjectAssetProperties.publish(file, updated);
        SDFGISettings settings = SDFGISettings.load(assets);
        check(settings.isSmoothDistanceTransition() && SDFGISettings.load(assets, true).isSmoothDistanceTransition(),
                "Game and viewer lost the saved distance transition");
        check(!SDFGISettings.load(assets, true).isShaderVoxelization(), "Saved CPU mode ignored by preview");
        check(settings.isEnabled() && settings.isHalfResolution() && settings.getMaxTraceSteps() == 73
                && settings.isGpuDistanceField() && settings.isSurfaceCards()
                && settings.isVoxelOcclusion() && settings.isSharedVoxelization()
                && settings.getWorldIndex().equals("GI/City,2.j3o") && settings.getStreamMiB() == 192
                && settings.getGpuTargetMs() == 1.25f
                && settings.getMinCellSize() == 0.125f && settings.getGpuGridSize() == 128
                && settings.getMaxProbesPerFrame() == 47 && settings.getProbeCascades() == 2
                && settings.getBaseProbeSpacing() == 1.25f && settings.getIntensity() == 3.5f
                && settings.getNormalBias() == 0.3f && settings.getHysteresis() == 0.6f
                && settings.getRaysPerProbe() == 42, "Unexpected game settings");
        check(ProjectRenderSettings.loadDepthMode(assets) == DepthPrePassMode.MaskedOnly,
                "The depth mode changed");
        check("unrelated".equals(ProjectAssetProperties.properties(file).getProperty("custom")),
                "Unrelated project property lost");
        Files.delete(file);
        Files.delete(file.getParent());
        Files.delete(root);
        System.out.println("SDFGI_SETTINGS_PASS");
    }

    private static void edit(Properties properties) {
        AtomicInteger validations = new AtomicInteger();
        SdfGiFields fields = new SdfGiFields(validations::incrementAndGet);
        Properties legacy = new Properties();
        legacy.setProperty("sdfgi.enabled", "true");
        fields.load(SDFGISettings.fromProperties(legacy));
        check(!fields.snapshot().isUnifiedSkySH(), "Legacy project's separate sky changed");
        fields.load(SDFGISettings.fromProperties(properties));
        check(fields.snapshot().isCachedBounces() && fields.snapshot().getBounceCount() == 1, "Bounce defaults");
        check(!fields.snapshot().isEnabled() && !fields.snapshot().isHalfResolution()
                && !fields.snapshot().isFarField() && !fields.snapshot().isSurfaceCards()
                && fields.snapshot().isGpuDistanceField() && fields.snapshot().isVoxelOcclusion()
                && !fields.snapshot().isSharedVoxelization()
                && fields.snapshot().getMinCellSize() == 0.5f && fields.snapshot().getGpuGridSize() == 128
                && validations.get() == 0, "Invalid project defaults");
        JButton restore = null;
        JTextField pitch = null;
        JComboBox<?> grid = null;
        var options = new HashMap<String, JCheckBox>();
        for (var component : fields.getComponents()) {
            var control = (javax.swing.JComponent) component;
            String tip = control.getToolTipText();
            check(tip != null && !tip.isBlank(), "Missing project help for " + control);
            if (control instanceof javax.swing.JLabel label) {
                check(tip.equals(((javax.swing.JComponent) label.getLabelFor()).getToolTipText()),
                        "Different help on label and input for " + label.getText());
            }
            if (component instanceof JCheckBox enabled) {
                options.put(enabled.getName(), enabled);
                if ("unifiedSkySH".equals(enabled.getName())) {
                    check(enabled.isSelected(), "Unified sky should default on");
                    enabled.doClick();
                }
                if ("farField".equals(enabled.getName()) || "half".equals(enabled.getName())
                        || "sdfShadows".equals(enabled.getName())) {
                    enabled.doClick();
                }
            } else if (component instanceof JButton button && button.getName() == null) {
                restore = button;
            } else if (component instanceof JComboBox<?> choice) {
                if (choice instanceof SdfGiFields.TraceMode mode) {
                    check(!mode.software() && !mode.getItemAt(1).contains("SDF"), "Mode label");
                    mode.setSelectedIndex(1);
                    check(fields.snapshot().isEnabled(), "Software mode");
                    continue;
                }
                if ("nearBudgetPolicy".equals(choice.getName())) {
                    check("Prioritize".equals(choice.getSelectedItem()), "Default budget policy");
                    choice.setSelectedItem("ReduceLod");
                    continue;
                }
                if ("visibilityGridSize".equals(choice.getName())) {
                    choice.setSelectedItem("128");
                    check(fields.snapshot().getVisibilityGridSize() == 128, "Visibility grid");
                    choice.setSelectedItem("64");
                    continue;
                }
                grid = choice;
                check(choice.isEnabled() && choice.getItemCount() == 2, "GPU grid choices");
                choice.setSelectedItem("128");
            } else if (component instanceof JTextField field) {
                if ("minCellSize".equals(field.getName())) {
                    pitch = field;
                }
                field.setText(switch (field.getName()) {
                    case "propagationCells" -> "0";
                    case "bounceCount" -> "2";
                    case "bounceFeedback" -> "0.33";
                    case "probeBias" -> "0.1";
                    case "yScale" -> "1.0";
                    case "updateFrames" -> "16";
                    case "convergenceFrames" -> "30";
                    case "spacing" -> "1.25";
                    case "minCellSize" -> "0,125";
                    case "cascades", "gpuDistanceFieldCascades" -> "2";
                    case "rays" -> "42";
                    case "probes" -> "47";
                    case "steps" -> "73";
                    case "normalBias" -> "0.3";
                    case "intensity" -> "3,5";
                    case "hysteresis" -> "0.6";
                    case "worldIndex" -> "GI/City,2.j3o";
                    case "streamMiB" -> "192";
                    case "voxelLodBias" -> "2";
                    case "gpuTargetMs" -> "1.25";
                    default -> throw new AssertionError(field.getName());
                });
            }
        }
        check(validations.get() >= 11, "Text changes did not trigger validation");
        fields.snapshot().writeTo(properties);
        fields.load(SDFGISettings.fromProperties(properties));
        check(fields.snapshot().isCachedBounces(), "Cached bounces lost on reload");
        check(!fields.snapshot().isUnifiedSkySH(), "Explicit separate sky lost on reload");
        JCheckBox follow = options.get("linkDistanceFieldCascades");
        check(!follow.isSelected() && fields.snapshot().getGpuDistanceFieldCascades() == 2, "Default GPU levels");
        follow.doClick();
        fields.load(fields.snapshot());
        check(follow.isSelected() && fields.snapshot().isLinkDistanceFieldCascades(), "Lost level link");
        follow.doClick();
        JCheckBox match = options.get("matchSkyIntensity");
        JCheckBox autoSteps = options.get("automaticTraceSteps");
        check(!autoSteps.isSelected(), "Default to manual steps");
        autoSteps.doClick();
        fields.load(fields.snapshot());
        check(autoSteps.isSelected() && fields.snapshot().isAutomaticTraceSteps(), "Lost automatic steps");
        autoSteps.doClick();
        check(fields.snapshot().getMaxTraceSteps() == 73, "Lost manual steps");
        JCheckBox boundary = options.get("openBoundary");
        JCheckBox transition = options.get("smoothDistanceTransition");
        check(!transition.isEnabled() && !transition.isSelected(), "Closed boundary permits a transition");
        check(!boundary.isSelected() && boundary.isEnabled(), "Conservative boundary by default");
        boundary.doClick();
        check(transition.isEnabled(), "Independent open field should allow a distance transition");
        transition.doClick(0);
        fields.load(fields.snapshot());
        check(boundary.isSelected() && fields.snapshot().isOpenBoundary(), "Open boundary lost on reload");
        check(transition.isSelected() && fields.snapshot().isSmoothDistanceTransition(), "Lost distance preference");
        options.get("gpuDistanceField").doClick(0);
        check(!transition.isEnabled() && transition.isSelected(), "CPU field lost the distance preference");
        options.get("gpuDistanceField").doClick(0);
        boundary.doClick();
        check(!transition.isEnabled() && transition.isSelected(), "Closed boundary lost the distance preference");
        JCheckBox unified = options.get("unifiedSkySH");
        boolean wasUnified = unified.isSelected();
        check(!match.isSelected() && match.isEnabled() == wasUnified, "Matching requires unified sky");
        if (!wasUnified) {
            unified.doClick();
        }
        check(match.isEnabled(), "Missing sky matching option");
        match.doClick();
        fields.load(fields.snapshot());
        check(match.isSelected() && fields.snapshot().isMatchSkyIntensity(), "Matching lost on reload");
        unified.doClick();
        check(!match.isEnabled() && match.isSelected(), "Keep inactive preference");
        if (wasUnified) {
            unified.doClick();
        }
        check(fields.snapshot().getIntensity() == 3.5f, "Edited value did not reload");
        SDFGISettings active = fields.snapshot();
        check(active.getVoxelLodBias() == 2 && active.getNearBudgetPolicy() == SDFGISettings.NearBudgetPolicy.ReduceLod,
                "Voxel LOD settings");
        check(active.isGpuDistanceField() && !active.isSurfaceCards() && active.isFarField()
                && active.isAsyncFarField() && active.isVoxelOcclusion() && active.isSdfShadows(),
                "Field sources or occlusion did not reload");
        check(active.getPropagationCells() == 0 && active.getUpdateFrames() == 16
                && active.getConvergenceFrames() == 30 && active.getBounceCount() == 2,
                "SDFGI timing, bounce or propagation settings did not reload");
        JCheckBox link = options.get("linkProbeSpacing");
        link.doClick();
        check(fields.snapshot().isLinkProbeSpacing() && fields.snapshot().getBaseProbeSpacing() == 1f,
                "Derived project interval");
        fields.load(fields.snapshot());
        link.doClick();
        check(fields.snapshot().getBaseProbeSpacing() == 1.25f, "Manual project interval lost");
        JCheckBox autoLod = options.get("automaticVoxelLod");
        check(autoLod.isSelected(), "Automatic voxel LOD defaults on");
        autoLod.doClick();
        check(!fields.snapshot().isAutomaticVoxelLod() && fields.snapshot().getVoxelLodBias() == 2,
                "Unlimited mode preserves manual LOD bias");
        autoLod.doClick();
        JCheckBox shared = options.get("sharedVoxelization");
        JCheckBox shader = options.get("shaderVoxelization");
        check(shader.isEnabled(), "Missing material voxelization option");
        if (!shader.isSelected()) {
            shader.doClick();
        }
        check(fields.snapshot().isShaderVoxelization() && !shared.isEnabled(), "Shader sharing conflict");
        fields.load(new SDFGISettings(fields.snapshot()));
        check(shader.isSelected(), "Lost shader preference");
        JCheckBox triangle = options.get("triangleColor");
        check(triangle.isEnabled() && !triangle.isSelected(), "Default should use fragment colors");
        triangle.doClick();
        check(fields.snapshot().isTriangleColor(), "Missing centroid preference");
        JCheckBox incremental = options.get("incrementalTransforms");
        JCheckBox fast = options.get("fastReconstruction");
        boolean halfBefore = fields.snapshot().isHalfResolution();
        check(!fast.isSelected(), "Unexpected fast GI default");
        fast.doClick();
        check(fields.snapshot().isFastReconstruction() && fields.snapshot().isHalfResolution() == halfBefore,
                "Fast GI changed resolution");
        fast.doClick();
        check(!fields.snapshot().isFastReconstruction(), "Cannot restore original reconstruction");
        check(incremental.isEnabled() && incremental.isSelected(), "Incremental default");
        incremental.doClick();
        fields.load(new SDFGISettings(fields.snapshot()));
        check(!fields.snapshot().isIncrementalTransforms(), "Lost incremental preference");
        shader.doClick();
        check(!incremental.isEnabled() && !incremental.isSelected(), "CPU mode lost incremental preference");
        check(!triangle.isEnabled() && triangle.isSelected(), "CPU mode lost centroid preference");
        check(shared.isEnabled(), "Sharing is unavailable for mesh surfaces");
        shared.doClick();
        check(!pitch.isEnabled() && !grid.isEnabled(), "Shared grids must keep their fixed layout");
        boundary.doClick(0);
        check(!transition.isEnabled() && transition.isSelected(), "Shared field should suspend distance blending");
        boundary.doClick(0);
        options.get("surfaceCards").doClick();
        check(shared.isEnabled() && shared.isSelected(), "Card switch affected sharing");
        for (String required : new String[]{"gpuDistanceField", "voxelOcclusion"}) {
            options.get(required).doClick();
            check(!shared.isEnabled() && shared.isSelected(), "Missing prerequisite " + required);
            check(pitch.isEnabled() && grid.isEnabled() == options.get("gpuDistanceField").isSelected(),
                    "Independent layout disabled for " + required);
            options.get(required).doClick();
            check(shared.isEnabled() && shared.isSelected(), "Lost sharing choice after " + required);
        }
        fields.setEditable(false);
        check(!shared.isEnabled(), "Sharing was editable in read-only mode");
        fields.setEditable(true);
        fields.snapshot().writeTo(properties);
        fields.load(SDFGISettings.fromProperties(properties));
        check(fields.snapshot().isCachedBounces(), "Cached bounces lost on reload");
        check(!fields.snapshot().isUnifiedSkySH(), "Explicit separate sky lost on reload");
        check(shared.isEnabled() && shared.isSelected(), "Sharing did not reload");
        for (var component : fields.getComponents()) {
            if (component instanceof JTextField field) {
                String valid = field.getText();
                field.setText("worldIndex".equals(field.getName()) ? "../outside.j3o" : "-1");
                try {
                    fields.snapshot();
                    throw new AssertionError("Invalid input accepted for " + field.getName());
                } catch (IllegalArgumentException expected) {
                    String guidance = PsoPropertiesPanelProvider.message("Render.sdfgi." + field.getName() + ".tip");
                    check(expected.getMessage().contains(guidance) && !expected.getMessage().contains("<html>"),
                            "Missing plain range guidance");
                }
                field.setText(valid);
            }
        }
        restore.doClick();
        Properties defaults = new Properties();
        SDFGISettings preset = new SDFGISettings();
        preset.setEnabled(true);
        preset.setShaderVoxelization(true);
        preset.setBaseProbeSpacing(4f);
        preset.setAsyncFarField(false);
        preset.writeTo(defaults);
        check(fields.snapshot().getMaxDistance() == 256f, "Software preset coverage");
        Properties restored = new Properties();
        fields.snapshot().writeTo(restored);
        check(defaults.equals(restored), "Restore left edited values behind");
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
