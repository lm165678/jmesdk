/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.scenecomposer;

import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.j2seproject.SdfGiSceneFields;
import com.jme3.post.WorldSettings;
import com.jme3.scene.Node;
import com.jme3.scene.plugins.sdf.SDFGISettings;
import java.awt.Component;
import java.io.ByteArrayOutputStream;
import java.util.Properties;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Headless inspector, render-thread edit and in-memory J3O round trip without the IDE. */
public final class SdfGiSceneSettingsSmoke {
    public static void main(String[] args) throws Exception {
        Properties overrides = new Properties();
        SwingUtilities.invokeAndWait(() -> edit(overrides));
        Node root = new Node("scene");
        check(EditorSdfGiPanel.applyOverrides(root, new Properties(), p -> {}) == null
                && root.getControl(WorldSettings.class) == null, "Inherited scene was changed");
        var first = EditorSdfGiPanel.applyOverrides(root, overrides, p -> {});
        WorldSettings world = root.getControl(WorldSettings.class);
        check(world.getDisplayOutput() == WorldSettings.DisplayOutput.Application, "Changed output");
        first.sceneUndo();
        check(root.getControl(WorldSettings.class) == null, "Undo left a new world");
        first.sceneRedo();
        world.setGiSpecularOcclusionEnabled(true);
        var clear = EditorSdfGiPanel.applyOverrides(root, new Properties(), p -> {});
        check(world.getSdfGiOverrides().isEmpty(), "Inherit all");
        clear.sceneUndo();
        check(world.getSdfGiOverrides().equals(overrides), "Restore overrides");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        BinaryExporter.getInstance().save(root, output);
        Node loaded = (Node) BinaryImporter.getInstance().load(output.toByteArray());
        WorldSettings saved = loaded.getControl(WorldSettings.class);
        check(saved.isGiSpecularOcclusionEnabled() && saved.getSdfGiOverrides().equals(overrides),
                "J3O lost unrelated or SDFGI settings");
        check(new SDFGISettings().withOverrides(saved.getSdfGiOverrides()).isSmoothDistanceTransition(),
                "J3O distance transition did not reach preview settings");
        System.out.println("SDFGI_SCENE_SETTINGS_PASS");
    }

    private static void edit(Properties result) {
        SdfGiSceneFields fields = new SdfGiSceneFields();
        SDFGISettings project = new SDFGISettings();
        project.setEnabled(true);
        project.setCachedBounces(false);
        project.setGpuDistanceField(false);
        project.setGpuGridSize(64);
        project.setVisibilityGridSize(64);
        project.setHalfVisibility(false);
        project.setHalfJumpFlood(false);
        project.setBaseProbeSpacing(3f);
        fields.setProjectDefaults(project);
        fields.load(new Properties(), true);
        check(!((JCheckBox) component(fields, "sdfgi.surfaceCards")).isSelected(), "Near cards should default off");
        JButton preset = (JButton) component(fields, "softwarePreset");
        preset.doClick();
        String countKey = "sdfgi.gpuDistanceFieldCascades";
        String followKey = "sdfgi.linkDistanceFieldCascades";
        JTextField count = (JTextField) component(fields, countKey);
        JCheckBox follow = (JCheckBox) component(fields, followKey);
        check(count.isEnabled() && "2".equals(count.getText()), "Expected manual two-level preset");
        count.setText("5");
        follow.doClick();
        check(!count.isEnabled() && project.withOverrides(fields.snapshot())
                .getEffectiveGpuDistanceFieldCascades() == 3, "Link to probe levels");
        fields.load(fields.snapshot(), true);
        follow.doClick();
        check(count.isEnabled() && "5".equals(count.getText()), "Lost manual count on unlink");
        preset.doClick();
        Properties template = fields.snapshot();
        check("0".equals(template.getProperty("sdfgi.voxelLodBias"))
                && "false".equals(template.getProperty("sdfgi.asyncFarField"))
                && !template.containsKey("sdfgi.worldIndex"), "Wrong template override mask");
        SDFGISettings selected = project.withOverrides(template);
        check(selected.isEnabled() && selected.isGpuDistanceField() && selected.getBaseProbeSpacing() == 4f
                && selected.getMaxDistance() == 256f && selected.getMinCellSize() == .5f
                && selected.getGpuGridSize() == 128 && selected.getVisibilityGridSize() == 128
                && selected.isHalfJumpFlood() && selected.isHalfVisibility() && selected.isCachedBounces()
                && selected.isShaderVoxelization()
                && !selected.isAsyncFarField() && !selected.isSurfaceCards(), "Software preset");
        fields.load(new Properties(), true);
        check(fields.snapshot().isEmpty(), "Preset cannot be cleared");
        Properties projectKeys = new Properties();
        project.writeTo(projectKeys);
        for (String property : projectKeys.stringPropertyNames()) {
            var label = (JCheckBox) component(fields, "override." + property);
            var input = (javax.swing.JComponent) component(fields, property);
            String help = input.getToolTipText();
            check(help != null && help.contains(label.getText()), "Missing value help for " + property);
            String rowHelp = label.getToolTipText();
            check(rowHelp.replaceAll("<[^>]*>", "").contains(help.replaceAll("<[^>]*>", ""))
                    && rowHelp.contains("J3O"),
                    "Missing parameter or inheritance help for " + property);
        }
        String sky = "sdfgi.unifiedSkySH";
        JCheckBox skyValue = (JCheckBox) component(fields, sky);
        check(skyValue.isSelected() && !skyValue.isEnabled(), "Unified sky default");
        JCheckBox skyOverride = (JCheckBox) component(fields, "override." + sky);
        skyOverride.doClick();
        skyValue.doClick();
        check("false".equals(fields.snapshot().getProperty(sky)), "Unified sky override");
        skyOverride.doClick();
        check(!fields.snapshot().containsKey(sky) && skyValue.isSelected(), "Unified sky inheritance");
        String match = "sdfgi.matchSkyIntensity";
        JCheckBox matchValue = (JCheckBox) component(fields, match);
        check(!matchValue.isSelected() && !matchValue.isEnabled(), "Matching default");
        ((JCheckBox) component(fields, "override." + match)).doClick();
        check(matchValue.isEnabled() == skyValue.isSelected(), "Inherited unified sky");
        skyOverride.doClick();
        if (!skyValue.isSelected()) {
            skyValue.doClick();
        }
        matchValue.doClick();
        check("true".equals(fields.snapshot().getProperty(match)), "Missing match override");
        skyValue.doClick();
        check(!matchValue.isEnabled() && matchValue.isSelected(), "Inactive override lost");
        skyOverride.doClick();
        String cache = "sdfgi.cachedBounces";
        JCheckBox cacheOverride = (JCheckBox) component(fields, "override." + cache);
        JCheckBox cacheValue = (JCheckBox) component(fields, cache);
        check(!cacheValue.isEnabled() && !cacheValue.isSelected(), "Wrong cache default");
        cacheOverride.doClick();
        cacheValue.doClick();
        check("true".equals(fields.snapshot().getProperty(cache)), "Cache override missing");
        cacheOverride.doClick();
        check(!fields.snapshot().containsKey(cache) && !cacheValue.isSelected(), "Restore cache inheritance");
        String key = "sdfgi.baseProbeSpacing";
        JTextField spacing = (JTextField) component(fields, key);
        JCheckBox local = (JCheckBox) component(fields, "override." + key);
        check(!spacing.isEnabled() && "3.0".equals(spacing.getText()), "Wrong project spacing");
        local.doClick();
        spacing.setText("0");
        try {
            fields.snapshot();
            throw new AssertionError("Invalid spacing accepted");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("0.125") && !expected.getMessage().contains("<html>"),
                    "Missing plain range guidance");
        }
        spacing.setText("0,5");
        project.setBaseProbeSpacing(8f);
        fields.setProjectDefaults(project);
        check("0,5".equals(spacing.getText()), "Asynchronous defaults replaced local edit");
        ((JCheckBox) component(fields, "override.sdfgi.enabled")).doClick();
        JComboBox<?> mode = (JComboBox<?>) component(fields, "sdfgi.enabled");
        mode.setSelectedIndex(0);
        check(!spacing.isVisible() && "0.5".equals(fields.snapshot().getProperty(key)), "Off lost edits");
        mode.setSelectedIndex(1);
        check(spacing.isVisible(), "Software settings did not expand");
        JTextField pitch = (JTextField) component(fields, "sdfgi.minCellSize");
        JComboBox<?> grid = (JComboBox<?>) component(fields, "sdfgi.gpuGridSize");
        ((JCheckBox) component(fields, "override.sdfgi.minCellSize")).doClick();
        ((JCheckBox) component(fields, "override.sdfgi.gpuGridSize")).doClick();
        check(pitch.isEnabled() && !grid.isEnabled(), "CPU layout");
        pitch.setText("0,0625");
        project.setLinkProbeSpacing(true);
        fields.setProjectDefaults(project);
        check(!spacing.isEnabled() && !local.isEnabled()
                && !component(fields, "cascade0Distance").isEnabled()
                && !component(fields, "maxDistance").isEnabled(), "Linked spacing still editable");
        pitch.setText("0,25");
        check("2.0".equals(spacing.getText()) && "0.5".equals(fields.snapshot().getProperty(key)),
                "Derived spacing overwrote the manual scene value");
        project.setLinkProbeSpacing(false);
        fields.setProjectDefaults(project);
        check(spacing.isEnabled() && "0,5".equals(spacing.getText()), "Restore manual interval");
        pitch.setText("0,0625");
        project.setGpuDistanceField(true);
        project.setShaderVoxelization(true);
        fields.setProjectDefaults(project);
        JCheckBox shader = (JCheckBox) component(fields, "sdfgi.shaderVoxelization");
        JCheckBox overrideShader = (JCheckBox) component(fields, "override.sdfgi.shaderVoxelization");
        check(shader.isSelected() && !shader.isEnabled(), "Inherit project GPU sampling");
        JCheckBox boundary = (JCheckBox) component(fields, "sdfgi.openBoundary");
        JCheckBox fast = (JCheckBox) component(fields, "sdfgi.fastReconstruction");
        JCheckBox overrideFast = (JCheckBox) component(fields, "override.sdfgi.fastReconstruction");
        check(!fast.isSelected() && !fast.isEnabled(), "Default reconstruction should be inherited");
        overrideFast.doClick();
        fast.doClick();
        check("true".equals(fields.snapshot().getProperty("sdfgi.fastReconstruction")), "Fast reconstruction lost");
        fast.doClick();
        check("false".equals(fields.snapshot().getProperty("sdfgi.fastReconstruction")), "Explicit off lost");
        overrideFast.doClick();
        check(!fields.snapshot().containsKey("sdfgi.fastReconstruction"), "Restore project reconstruction");
        JCheckBox overrideBoundary = (JCheckBox) component(fields, "override.sdfgi.openBoundary");
        String stepsKey = "sdfgi.automaticTraceSteps";
        JCheckBox overrideSteps = (JCheckBox) component(fields, "override." + stepsKey);
        JCheckBox autoSteps = (JCheckBox) component(fields, stepsKey);
        JCheckBox manual = (JCheckBox) component(fields, "override.sdfgi.maxTraceSteps");
        manual.doClick();
        overrideSteps.doClick();
        autoSteps.doClick();
        check("true".equals(fields.snapshot().getProperty(stepsKey)), "Missing automatic steps");
        check(!component(fields, "sdfgi.maxTraceSteps").isEnabled(), "Manual budget still enabled");
        overrideSteps.doClick();
        check(!fields.snapshot().containsKey(stepsKey) && component(fields, "sdfgi.maxTraceSteps").isEnabled(),
                "Manual budget not restored");
        manual.doClick();
        check(!boundary.isSelected() && !boundary.isEnabled(), "Inherit conservative boundary");
        String distanceKey = "sdfgi.smoothDistanceTransition";
        JCheckBox transition = (JCheckBox) component(fields, distanceKey);
        JCheckBox overrideTransition = (JCheckBox) component(fields, "override." + distanceKey);
        check(!transition.isSelected() && !overrideTransition.isSelected(), "Default distance transition");
        overrideBoundary.doClick();
        boundary.doClick();
        check("true".equals(fields.snapshot().getProperty("sdfgi.openBoundary")), "Open boundary override lost");
        project.setSmoothDistanceTransition(true);
        fields.setProjectDefaults(project);
        check(transition.isSelected() && !transition.isEnabled(), "Did not inherit distance preference");
        overrideTransition.doClick(0);
        transition.doClick(0);
        check(!project.withOverrides(fields.snapshot()).isSmoothDistanceTransition(), "Explicit scene off lost");
        overrideTransition.doClick(0);
        check(transition.isSelected() && !fields.snapshot().containsKey(distanceKey), "Restore project transition");
        overrideTransition.doClick(0);
        project.setSmoothDistanceTransition(false);
        fields.setProjectDefaults(project);
        check(transition.isEnabled() && transition.isSelected(), "Project refresh erased the local preference");
        overrideBoundary.doClick();
        check(!fields.snapshot().containsKey("sdfgi.openBoundary") && !boundary.isSelected(), "Restore inheritance");
        check(!transition.isEnabled() && transition.isSelected(), "Closed boundary erased scene preference");
        JCheckBox triangle = (JCheckBox) component(fields, "sdfgi.triangleColor");
        JCheckBox overrideTriangle = (JCheckBox) component(fields, "override.sdfgi.triangleColor");
        overrideTriangle.doClick();
        triangle.doClick();
        check("true".equals(fields.snapshot().getProperty("sdfgi.triangleColor")), "Centroid override lost");
        JCheckBox incremental = (JCheckBox) component(fields, "sdfgi.incrementalTransforms");
        JCheckBox overrideIncremental = (JCheckBox) component(fields, "override.sdfgi.incrementalTransforms");
        overrideIncremental.doClick();
        check(incremental.isEnabled() && incremental.isSelected(), "Incremental override default");
        incremental.doClick();
        check("false".equals(fields.snapshot().getProperty("sdfgi.incrementalTransforms")), "Lost incremental edit");
        overrideIncremental.doClick();
        check(!fields.snapshot().containsKey("sdfgi.incrementalTransforms"), "Restore incremental inheritance");
        overrideShader.doClick();
        shader.doClick();
        check("false".equals(fields.snapshot().getProperty("sdfgi.shaderVoxelization")), "CPU override lost");
        check(!triangle.isEnabled() && triangle.isSelected(), "CPU mode lost scene centroid preference");
        overrideTriangle.doClick();
        overrideShader.doClick();
        check(shader.isSelected() && !fields.snapshot().containsKey("sdfgi.shaderVoxelization"), "Restore inheritance");
        project.setShaderVoxelization(false);
        fields.setProjectDefaults(project);
        check(grid.isEnabled() && "64".equals(grid.getSelectedItem()), "Inherited GPU mode");
        grid.setSelectedItem("128");
        project.setVoxelOcclusion(true);
        project.setSharedVoxelization(true);
        project.setOpenBoundary(true);
        fields.setProjectDefaults(project);
        check(!grid.isEnabled() && !pitch.isEnabled() && !transition.isEnabled(), "Shared layout");
        project.setSharedVoxelization(false);
        fields.setProjectDefaults(project);
        check(grid.isEnabled() && pitch.isEnabled() && transition.isEnabled(), "Independent layout");
        ((JCheckBox) component(fields, "override.sdfgi.visibilityGridSize")).doClick();
        ((JComboBox<?>) component(fields, "sdfgi.visibilityGridSize")).setSelectedItem("128");
        ((JCheckBox) component(fields, "override.sdfgi.halfJumpFlood")).doClick();
        ((JCheckBox) component(fields, "sdfgi.halfJumpFlood")).doClick();
        ((JCheckBox) component(fields, "override.sdfgi.halfVisibility")).doClick();
        ((JCheckBox) component(fields, "sdfgi.halfVisibility")).doClick();
        mode.setSelectedIndex(0);
        skyOverride.doClick();
        skyValue.doClick();
        result.putAll(fields.snapshot());
        check(result.size() == 10 && "true".equals(result.getProperty(distanceKey))
                && "false".equals(result.getProperty(sky))
                && "true".equals(result.getProperty(match))
                && "128".equals(result.getProperty("sdfgi.visibilityGridSize"))
                && "true".equals(result.getProperty("sdfgi.halfVisibility"))
                && "true".equals(result.getProperty("sdfgi.halfJumpFlood")) && "0.5".equals(result.getProperty(key))
                && "0.0625".equals(result.getProperty("sdfgi.minCellSize"))
                && "128".equals(result.getProperty("sdfgi.gpuGridSize"))
                && "false".equals(result.getProperty("sdfgi.enabled")), "Overrides were not sparse");
        local.doClick();
        check("8.0".equals(spacing.getText()) && fields.snapshot().size() == 9, "Restore single value");
        Properties all = new Properties();
        project.writeTo(all);
        fields.load(all, false);
        check(!preset.isEnabled() && !local.isEnabled() && !spacing.isEnabled() && all.equals(fields.snapshot()),
                "Read-only or complete field round trip");
    }

    private static Component component(SdfGiSceneFields fields, String name) {
        for (Component component : fields.getComponents()) {
            if (name.equals(component.getName())) {
                return component;
            }
        }
        throw new AssertionError(name);
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
