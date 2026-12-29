/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.j2seproject;

import com.jme3.gde.core.j2seproject.RenderPropertiesProvider.Settings;
import com.jme3.renderer.DepthPrePassMode;
import com.jme3.renderer.ProjectRenderSettings;
import com.jme3.scene.plugins.sdf.SDFGISettings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Executors;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import org.netbeans.spi.project.ui.support.ProjectCustomizer.Category;
import org.openide.util.Lookup;

/**
 * Standalone customizer tree and simultaneous page Apply checks. Pass the
 * module's META-INF/generated-layer.xml to check incremental registrations too.
 */
public final class RenderPropertiesSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            verifyLayer(Path.of(args[0]));
        }
        SwingUtilities.invokeAndWait(RenderPropertiesSmoke::categories);
        var root = Files.createTempDirectory("render-pages-").toRealPath();
        var file = root.resolve(ProjectRenderSettings.ASSET);
        try {
            Properties initial = new Properties();
            initial.setProperty("custom", "unrelated");
            initial.setProperty(ProjectRenderSettings.DEPTH_PRE_PASS, ProjectRenderSettings.AUTO);
            Settings fresh = new Settings(root, initial);
            check(fresh.rayFluxSettings().isShaderVoxelization(), "SDK preset must prefer material voxelization");
            Properties legacy = new Properties();
            legacy.setProperty("sdfgi.enabled", "true");
            check(new Settings(root, legacy).rayFluxSettings().isShaderVoxelization(), "Missing SDK default");
            check(!fresh.rayFluxSettings().isSmoothDistanceTransition()
                    && !new Settings(root, legacy).rayFluxSettings().isSmoothDistanceTransition(),
                    "New and existing projects must opt in to distance transitions");
            Properties preset = new Properties();
            fresh.rayFluxSettings().writeTo(preset);
            Settings.merge(file, fresh.changes(preset).values());
            SDFGISettings first = SDFGISettings.fromProperties(ProjectAssetProperties.properties(file));
            check(first.isEnabled() && first.getMaxDistance() == 256f && first.getMinCellSize() == .5f
                    && first.isUnifiedSkySH() && !first.isAsyncFarField(), "First Apply lost preset");
            new SDFGISettings().writeTo(initial);
            Settings.merge(file, initial);
            Settings saved = new Settings(root, initial);
            check(!saved.rayFluxSettings().isShaderVoxelization(), "Explicit CPU preference replaced");
            check(!saved.rayFluxSettings().isEnabled() && saved.rayFluxSettings().getBaseProbeSpacing() == 2f,
                    "Existing project defaults replaced");
            check(saved.changes(initial) == null, "Untouched page would overwrite changes");

            Properties depth = new Properties();
            depth.setProperty(ProjectRenderSettings.DEPTH_PRE_PASS, DepthPrePassMode.MaskedOnly.name());
            Properties gi = new Properties();
            SDFGISettings updated = new SDFGISettings();
            updated.setEnabled(true);
            updated.setSmoothDistanceTransition(true);
            updated.writeTo(gi);
            Properties shadows = new Properties();
            shadows.setProperty(ProjectRenderSettings.TILE_BASED_SHADOWS, "true");
            Settings.merge(file, saved.changes(shadows).values());
            Settings depthChanges = saved.changes(depth);
            Settings giChanges = saved.changes(gi);
            Properties async = new Properties();
            async.setProperty(ProjectRenderSettings.VULKAN_ASYNC_COMPUTE, "true");
            Settings.merge(file, saved.changes(async).values());
            check(giChanges.values().size() == 2, "Unedited SDFGI settings would be replaced");
            try (var pool = Executors.newFixedThreadPool(2)) {
                var depthApply = pool.submit(() -> {
                    Settings.merge(file, depthChanges.values());
                    return null;
                });
                var giApply = pool.submit(() -> {
                    Settings.merge(file, giChanges.values());
                    return null;
                });
                depthApply.get();
                giApply.get();
            }
            Properties result = ProjectAssetProperties.properties(file);
            check(ProjectRenderSettings.depthMode(result) == DepthPrePassMode.MaskedOnly, "Depth edit lost");
            check(SDFGISettings.fromProperties(result).isEnabled(), "SDFGI edit lost");
            check(new Settings(root, result).rayFluxSettings().isSmoothDistanceTransition(),
                    "Render page lost the transition edit");
            check("true".equals(result.getProperty(ProjectRenderSettings.VULKAN_ASYNC_COMPUTE)), "Queue edit lost");
            async.setProperty(ProjectRenderSettings.VULKAN_ASYNC_COMPUTE, "false");
            Settings.merge(file, new Settings(root, result).changes(async).values());
            check("false".equals(ProjectAssetProperties.properties(file)
                    .getProperty(ProjectRenderSettings.VULKAN_ASYNC_COMPUTE)), "Queue override not restored");
            check("unrelated".equals(result.getProperty("custom")), "Unrelated key lost");
            Properties lod = new Properties();
            lod.setProperty(ProjectRenderSettings.GPU_LOD_SCALE_ENABLED, "true");
            lod.setProperty(ProjectRenderSettings.GPU_LOD_SCALE, "1.25");
            Settings.merge(file, new Settings(root, result).changes(lod).values());
            Properties merged = ProjectAssetProperties.properties(file);
            check(ProjectRenderSettings.gpuLodThresholdScale(merged) == 1.25f, "Missing LOD multiplier");
            check("true".equals(merged.getProperty(ProjectRenderSettings.TILE_BASED_SHADOWS)),
                    "Other pages overwrote the local shadow policy");
            shadows.setProperty(ProjectRenderSettings.TILE_BASED_SHADOWS, "false");
            Settings.merge(file, new Settings(root, merged).changes(shadows).values());
            check("false".equals(ProjectAssetProperties.properties(file)
                    .getProperty(ProjectRenderSettings.TILE_BASED_SHADOWS)), "Shadow setting not restored");
            check("false".equals(merged.getProperty(ProjectRenderSettings.VULKAN_ASYNC_COMPUTE)),
                    "LOD edit overwrote the newer queue setting");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.getParent());
            Files.deleteIfExists(root);
        }
        System.out.println("RENDER_PROJECT_PAGES_PASS");
    }

    private static void verifyLayer(Path file) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        var document = factory.newDocumentBuilder().parse(file.toFile());
        var xpath = XPathFactory.newInstance().newXPath();
        var customizer = xpath.evaluateExpression("/filesystem/folder[@name='Projects']"
                + "/folder[@name='org-netbeans-modules-java-j2seproject']/folder[@name='Customizer']",
                document, org.w3c.dom.Node.class);
        check(customizer != null, "Missing J2SE customizer");
        String prefix = "com-jme3-gde-core-j2seproject-";
        String build = "folder[@name='BuildCategory']/";
        check(xpath.evaluateExpression("count(file[@name='" + prefix + "RenderPropertiesProvider.instance'])",
                customizer, Integer.class) == 1, "Expected one top-level Render");
        check(xpath.evaluateExpression(build + "file[@name='" + prefix
                + "AssetsPropertiesPanelProvider-createAssetsPanel.instance']", customizer, Boolean.class),
                "Missing Build > Assets");
        for (String provider : List.of("RenderPropertiesProvider", "PsoPropertiesPanelProvider",
                "VirtualTexturePropertiesProvider")) {
            check(!xpath.evaluateExpression(build + "file[@name='" + prefix + provider + ".instance']",
                    customizer, Boolean.class), "Obsolete Build registration for " + provider);
        }
    }

    private static void categories() {
        var provider = new RenderPropertiesProvider();
        check(provider.createCategory(Lookup.EMPTY) == null, "Render exposed without a game project");
        Category render = RenderPropertiesProvider.renderCategory();
        check(render.getName().equals("jmeRender"), "Root category changed");
        List<String> names = Arrays.stream(render.getSubcategories()).map(Category::getDisplayName).toList();
        check(names.equals(List.of("PSO", "Vt", "DepthPrePass", PsoPropertiesPanelProvider.message("Render.shadows.category"), "GPU Scene LOD", "RayFlux", "Async Compute")),
                "Unexpected pages " + names);
        var overview = (JScrollPane) provider.createComponent(render, Lookup.EMPTY);
        var text = (JTextArea) overview.getViewport().getView();
        check(!text.isEditable() && names.stream().allMatch(text.getText()::contains), "Incorrect overview");
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
