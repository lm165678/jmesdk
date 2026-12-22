/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.scene;

import com.jme3.app.LegacyApplication;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.scene.SdfGiPreview.Mode;
import com.jme3.light.DirectionalLight;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.RenderPath;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.plugins.sdf.SDFGIAppState;
import com.jme3.scene.plugins.sdf.SDFGISettings;
import com.jme3.scene.plugins.sdf.SdfGiWorld;
import com.jme3.scene.plugins.sdf.SdfGenerator;
import com.jme3.scene.plugins.sdf.SdfSettings;
import com.jme3.scene.plugins.sdf.SdfVolume;
import com.jme3.scene.plugins.sdf.SurfaceAttributeBaker;
import com.jme3.scene.plugins.sdf.SurfaceBakeData;
import com.jme3.scene.shape.Box;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.system.JmeSystem;
import com.jme3.system.awt.PaintMode;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.util.BufferUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.JMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingUtilities;

/**
 * Standalone OpenGL 4.3 / AWT diagnostic. Pass --vulkan to use the Vulkan
 * preview context. The native context renders a generated box to a 1600x900
 * target and checks the actual SDFGI shader output.
 * 第一步：单独运行本类，使用与 SDK 匹配的引擎和资源目录。
 * 第二步：自动切换菜单、共享体素化和场景，检查两条路径的探针球与冻结恢复画面。
 */
public final class SdfGiPreviewSmoke extends LegacyApplication {
    private final SdfGiPreview preview = new SdfGiPreview();
    private final Node root = new Node("scene");
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private final SDFGISettings project = new SDFGISettings();
    private final HashSet<Integer> sphereImages = new HashSet<>();
    private final java.nio.ByteBuffer pixels = BufferUtils.createByteBuffer(1600 * 900 * 4);
    private Path assets;
    private FrameBuffer target;
    private int frame;
    private int original;
    private int cascade;
    private int forwardLighting;
    private int streamed;
    private int distanceSample;

    public static void main(String[] args) throws Exception {
        boolean vulkan = java.util.Arrays.asList(args).contains("--vulkan");
        System.setProperty("jme.sdk.previewRGI", vulkan ? "Vulkan" : "OpenGL");
        System.setProperty("jme.sdk.previewOpenGL", "4.3");
        SdfGiPreviewSmoke test = new SdfGiPreviewSmoke();
        test.assets = Files.createTempDirectory("sdfgi-preview-");
        SwingUtilities.invokeAndWait(test::menu);
        AppSettings settings = new AppSettings(true);
        settings.setResolution(1600, 900);
        settings.setAudioRenderer(null);
        settings.setUseInput(false);
        settings.setGammaCorrection(false);
        settings.setCustomRenderer(PreviewPanelsContext.class);
        test.setSettings(settings);
        PreviewPanelsContext panels = (PreviewPanelsContext) JmeSystem.newContext(
                settings, JmeContext.Type.OffscreenSurface);
        test.context = panels;
        SwingUtilities.invokeAndWait(() -> {
            var panel = panels.createPanel(PaintMode.OnRequest);
            panel.setSize(1600, 900);
            panels.setInputSource(panel);
        });
        panels.setSystemListener(test);
        panels.create(false);
        try {
            test.done.get(90, TimeUnit.SECONDS);
            System.out.println(vulkan ? "SDFGI_PREVIEW_VULKAN_AWT_PASS" : "SDFGI_PREVIEW_OPENGL_AWT_PASS");
        } finally {
            panels.destroy(true);
            try (var files = Files.walk(test.assets)) {
                for (Path path : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
    }

    private void menu() {
        try {
            var type = Class.forName("com.jme3.gde.core.sceneviewer.SdfGiMenu");
            var constructor = type.getDeclaredConstructor(SdfGiPreview.class, Runnable.class);
            constructor.setAccessible(true);
            var showLit = new java.util.concurrent.atomic.AtomicInteger();
            JMenu menu = (JMenu) constructor.newInstance(preview, (Runnable) showLit::incrementAndGet);
            int index = 0;
            for (var item : menu.getMenuComponents()) {
                if (item instanceof JRadioButtonMenuItem radio) {
                    radio.doClick();
                    check(preview.getMode() == Mode.values()[index++], "Wrong menu mode");
                }
            }
            check(index == Mode.values().length && showLit.get() == index - 2, "Menu entries");
            menu.getItem(0).doClick();
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    @Override
    public void initialize() {
        try {
            prepareScene();
        } catch (Throwable failure) {
            done.completeExceptionally(failure);
        }
    }

    private void prepareScene() {
        super.initialize();
        check(SDFGIAppState.isSupported(renderer), "Requires desktop compute and SDFGI receivers");
        // The single-mesh fixture does not allocate the outer page. Check its binding too.
        Material surface = new Material(assetManager, "com/jme3/gde/core/scene/processors/sdf/NearSurface.j3md");
        surface.setBoolean("PagedSurface", true);
        var definition = surface.getMaterialDef();
        var outer = definition.getMaterialParam("OuterSurfaces");
        check(outer != null && outer.getVarType() == com.jme3.shader.VarType.ShaderStorageBufferObject,
                "Missing outer surface buffer");
        var technique = definition.getTechniqueDefs("Default").get(0);
        check("PAGED_SURFACE".equals(technique.getShaderParamDefine("PagedSurface")),
                "Missing paged surface shader variant");
        viewPort.setRenderPath(RenderPath.Deferred);
        target = new FrameBuffer(1600, 900, 1);
        target.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.RGBA8));
        target.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth));
        viewPort.setOutputFrameBuffer(target);
        viewPort.attachScene(root);
        cam.setLocation(new Vector3f(0, 0, 5));
        Geometry box = new Geometry("Surface", new Box(1f, 1f, 1f));
        Material material = new Material(assetManager, "Common/MatDefs/Light/PBRLighting.j3md");
        material.setColor("BaseColor", new ColorRGBA(.7f, .4f, .2f, 1f));
        box.setMaterial(material);
        box.updateGeometricState();
        SdfGenerator.bake(box, new SdfSettings(24, 24, 24, .1f, SdfSettings.SignMode.UNSIGNED), null)
                .attachTo(box);
        SurfaceAttributeBaker.bake(box, "fixture", renderManager, viewPort, 16, null).attachTo(box);
        try {
            SdfGiWorld world = new SdfGiWorld();
            world.add(box, assets, "GI/Chunks");
            world.save(assets.resolve("GI/Box.j3o"));
        } catch (IOException error) {
            throw new AssertionError(error);
        }
        assetManager.registerLocator(assets.toString(), FileLocator.class);
        root.attachChild(box);
        root.addLight(new DirectionalLight(new Vector3f(.4f, -.3f, -1f).normalizeLocal()));
        // Start on the CPU path so switching to a shared GPU grid is still covered.
        project.setGpuDistanceField(false);
        project.setVoxelOcclusion(false);
        // The reload and source-switch checks need an explicitly card-backed scene.
        project.setSurfaceCards(true);
        project.setVisibilityGridSize(64);
        project.setGpuGridSize(64);
        project.setBaseProbeSpacing(1f);
        project.setMinCellSize(0f);
        project.setHalfJumpFlood(false);
        project.setProbeCascades(1);
        project.setRaysPerProbe(8);
        project.setMaxProbesPerFrame(4096);
        preview.open(root);
        preview.configure(project);
    }

    @Override
    public void update() {
        if (done.isDone()) {
            return;
        }
        try {
            super.update();
            frame++;
            switch (frame) {
                case 3 -> preview.setMode(Mode.CASCADES);
                case 4 -> {
                    preview.setMode(Mode.VOXELS);
                    viewPort.setRenderPath(RenderPath.Forward);
                }
                case 5 -> {
                    preview.setMode(Mode.CASCADES);
                    viewPort.setRenderPath(RenderPath.Deferred);
                }
                case 7 -> {
                    viewPort.setRenderPath(RenderPath.Forward);
                    preview.setFrozen(true);
                    preview.setMode(Mode.COVERAGE);
                }
                case 8 -> {
                    preview.setMode(Mode.VISIBILITY);
                    preview.resetHistory();
                    preview.setFrozen(false);
                }
                case 9 -> preview.setMode(Mode.INDIRECT);
                case 10 -> {
                    viewPort.setRenderPath(RenderPath.TiledDeferredGPU);
                    preview.setFrozen(true);
                    preview.setMode(Mode.POSITIONS);
                }
                case 11 -> preview.setMode(Mode.IRRADIANCE);
                case 12 -> preview.setMode(Mode.MOMENTS);
                case 13 -> preview.setMode(Mode.PROJECT);
                case 14 -> {
                    project.setEnabled(true);
                    project.setHalfResolution(true);
                    project.setGpuDistanceField(true);
                    project.setVoxelOcclusion(true);
                    project.setSharedVoxelization(true);
                    project.setIntensity(2f);
                    preview.configure(project);
                }
                case 17 -> {
                    viewPort.setRenderPath(RenderPath.Forward);
                    preview.setMode(Mode.LIGHTING);
                }
                case 18 -> {
                    preview.setFrozen(true);
                    preview.setMode(Mode.POSITIONS);
                }
                case 19 -> preview.setMode(Mode.IRRADIANCE);
                case 20 -> preview.setMode(Mode.MOMENTS);
                case 23 -> preview.setMode(Mode.LIGHTING);
                case 24 -> {
                    preview.setMode(Mode.PROJECT);
                    viewPort.setRenderPath(RenderPath.TiledDeferredGPU);
                    project.setSharedVoxelization(false);
                    preview.configure(project);
                    preview.setMode(Mode.GPU_DISTANCE);
                }
                case 25 -> {
                    preview.setMode(Mode.GPU_SURFACE);
                    // Sharing keeps the 64-cell layout until the following frame.
                    project.setGpuGridSize(128);
                    project.setMinCellSize(0.125f);
                    project.setSharedVoxelization(true);
                    project.setSurfaceCards(false);
                    preview.configure(project);
                }
                case 26 -> {
                    var material = ((Geometry) root.getChild(0)).getMaterial();
                    material.setColor("Emissive", new ColorRGBA(1f, 0.5f, 0.25f, 1f));
                    material.setFloat("EmissiveIntensity", 2f);
                    // An intermediate metallic factor distinguishes shader diffuse
                    // from both the CPU base color and an empty voxel.
                    material.setFloat("Metallic", 0.5f);
                    project.setShaderVoxelization(true);
                    project.setSharedVoxelization(false);
                    project.setVoxelOcclusion(false);
                    preview.configure(project);
                    viewPort.setRenderPath(RenderPath.Forward);
                    preview.setMode(Mode.MESH_ALBEDO);
                }
                case 27 -> preview.setMode(Mode.MESH_NORMAL);
                case 28 -> {
                    var material = ((Geometry) root.getChild(0)).getMaterial();
                    var pixel = com.jme3.util.BufferUtils.createByteBuffer(
                            new byte[]{(byte) 255, 0, (byte) 255, (byte) 255});
                    var image = new com.jme3.texture.Image(com.jme3.texture.Image.Format.RGBA8, 1, 1, pixel,
                            com.jme3.texture.image.ColorSpace.Linear);
                    material.setTexture("EmissiveMap", new com.jme3.texture.Texture2D(image));
                    preview.setMode(Mode.MESH_EMISSION);
                }
                case 29 -> preview.setMode(Mode.GPU_DISTANCE);
                // Move a quarter cell without changing the box material.
                case 30 -> root.getChild(0).setLocalTranslation(0, 0, 0.03125f);
                case 31 -> {
                    root.getChild(0).setLocalTranslation(0, 0, 0);
                    ((Geometry) root.getChild(0)).getMaterial().clearParam("EmissiveMap");
                    ((Geometry) root.getChild(0)).getMaterial().clearParam("Emissive");
                    ((Geometry) root.getChild(0)).getMaterial().setFloat("Metallic", 1f);
                    project.setShaderVoxelization(false);
                    project.setSurfaceCards(true);
                    preview.configure(project);
                    preview.setMode(Mode.MESH_NORMAL);
                }
                case 32 -> {
                    project.setGpuDistanceField(false);
                    preview.configure(project);
                    preview.setMode(Mode.GPU_DISTANCE);
                }
                case 33 -> {
                    preview.setFrozen(true);
                    preview.setMode(Mode.GPU_SURFACE);
                }
                case 34 -> preview.setMode(Mode.GPU_CARD_SURFACE);
                case 35 -> preview.setMode(Mode.GPU_FIELD_LEVELS);
                case 36 -> preview.setMode(Mode.PROJECT);
                case 37 -> {
                    project.setGpuDistanceField(true);
                    preview.setMode(Mode.PROJECT);
                    viewPort.setRenderPath(RenderPath.TiledDeferredGPU);
                    project.setVoxelOcclusion(true);
                    project.setSharedVoxelization(true);
                    project.setSurfaceCards(true);
                    root.getChild(0).setUserData(SdfVolume.USER_DATA_KEY, null);
                    root.getChild(0).setUserData(SurfaceBakeData.USER_DATA_KEY, null);
                    project.setWorldIndex("GI/Box.j3o");
                    project.setStreamMiB(8);
                    preview.configure(project);
                }
            }
            if (streamed > 0) {
                preview.close();
            }
            preview.sync(stateManager, viewPort, frame != 15, false);
            stateManager.update(.016f);
            root.updateLogicalState(.016f);
            root.updateGeometricState();
            stateManager.render(renderManager);
            renderManager.render(.016f, true);
            stateManager.postRender();
            preview.publishStatus();
            if (frame == 2) {
                original = center();
            } else if (frame == 4) {
                check(stateManager.getState(SDFGIAppState.class).getDebugMode() == 8,
                        "Voxel debug did not reach Forward");
                check(center() != original, "Missing cell visualization");
            } else if (frame == 6) {
                checkDebug(2);
                cascade = center();
                check(cascade != original, "No visible cascade output");
            } else if (frame == 7) {
                checkDebug(4);
                check((center() >>> 8) == 0xffffff, "Forward coverage was not white");
                check(center() != cascade && stateManager.getState(SDFGIAppState.class).isFrozen(),
                        "Frozen coverage output");
            } else if (frame == 8) {
                checkDebug(3);
            } else if (frame == 9) {
                checkDebug(1);
            } else if (frame >= 10 && frame <= 12) {
                checkDebug(frame - 5);
                check(sphereImages.add(readPixels().hashCode()), "Identical sphere overlays");
            } else if (frame == 13 || streamed > 0) {
                check(stateManager.getState(SDFGIAppState.class) == null && viewPort.getSdfGiLighting() == null,
                        "Detached state retained a binding");
                check(center() == original, "Lighting not restored");
                if (streamed > 0) {
                    done.complete(null);
                }
            } else if (frame == 14 || frame == 16) {
                checkDebug(0);
                var active = stateManager.getState(SDFGIAppState.class).getEffectiveSettings();
                check(active.getIntensity() == 2f && active.isHalfResolution() && active.isSharedVoxelization(),
                        "Project reload");
                var binding = viewPort.getSdfGiLighting();
                check((binding.features() & 1) != 0 && preview.getStatus().contains("GPU/cards"),
                        "Project reload did not publish GPU near fields with voxel visibility");
                check(binding.isHalfResolution(), "Half resolution request was not published");
                preview.sync(stateManager, viewPort, true, true);
                check(!preview.isRunning() && viewPort.getSdfGiLighting() == binding, "Hidden tab lost grid");
            } else if (frame == 15) {
                check(viewPort.getSdfGiLighting() == null, "Diagnostic mode retained the binding");
            } else if (frame == 17) {
                checkDebug(0);
                sphereImages.clear();
                forwardLighting = readPixels().hashCode();
                sphereImages.add(forwardLighting);
            } else if (frame == 18 || frame == 19 || frame == 22) {
                int mode = frame == 22 ? 7 : frame - 13;
                checkDebug(mode);
                check(preview.isFrozen(), "Forward overlays changed the freeze flag");
                check(sphereImages.add(readPixels().hashCode()), "Missing or identical Forward overlay " + mode);
            } else if (frame == 23) {
                checkDebug(0);
                check((viewPort.getSdfGiLighting().features() & 1) != 0, "Voxel visibility not restored");
                check(readPixels().hashCode() == forwardLighting, "Forward overlay changed frozen lighting");
            } else if (frame == 24 || frame == 25) {
                checkDebug(0);
                var active = stateManager.getState(SDFGIAppState.class).getEffectiveSettings();
                check(active.isSharedVoxelization() == (frame == 25), "Live sharing switch did not update");
                check(active.isSurfaceCards() == (frame == 24), "Surface source did not switch");
                check((viewPort.getSdfGiLighting().features() & 1) != 0, "Switch lost voxel visibility");
                checkNearField(64, frame == 24 ? 0.25f : 0.5f);
                check(center() != original, "Missing GPU field overlay");
            } else if (frame >= 26 && frame <= 29) {
                checkDebug(0);
                check((viewPort.getSdfGiLighting().features() & 1) == 0, "Inspection enabled voxel visibility");
                checkNearField(128, 0.125f);
                if (frame == 26) {
                    checkCenter(89, 51, 26);
                } else if (frame == 27) {
                    checkCenter(128, 128, 255);
                } else if (frame == 28) {
                    checkCenter(170, 0, 85);
                } else {
                    distanceSample = center();
                    check(distanceSample != original, "Missing GPU field after mesh overlay");
                }
            } else if (frame == 30) {
                check(center() != distanceSample, "GPU distance ignored a subcell move");
            } else if (frame >= 31 && frame <= 34) {
                checkDebug(0);
                checkNearField(128, 0.125f);
                boolean cards = frame == 32 || frame == 34;
                check(preview.getStatus().contains(cards ? "GPU/cards" : "GPU/mesh"), "Wrong debug source");
                check(preview.getProjectDefaults().isSurfaceCards()
                        && preview.getProjectDefaults().isGpuDistanceField() == (frame == 31),
                        "Debugging edited project defaults");
                if (frame == 34) {
                    check(!preview.isFrozen(), "Card streaming stuck on first frame after switching sources");
                }
                if (frame == 31) {
                    checkCenter(128, 128, 255);
                } else {
                    check(center() != original, "Missing temporary GPU view");
                }
            } else if (frame == 35) {
                checkNearField(128, 0.125f);
                check(preview.getStatus().contains("GPU/cards"), "Level view changed surface source");
                var pixels = readPixels();
                int center = (1600 * 450 + 800) * 4;
                int red = Byte.toUnsignedInt(pixels.get(center));
                int green = Byte.toUnsignedInt(pixels.get(center + 1));
                int blue = Byte.toUnsignedInt(pixels.get(center + 2));
                check(blue > green && green > 2 * red && green > 50, "Missing fine GPU distance surface");
            } else if (frame == 36) {
                var restored = stateManager.getState(SDFGIAppState.class).getEffectiveSettings();
                check(!restored.isGpuDistanceField() && restored.isSurfaceCards(), "CPU settings not restored");
            } else if (frame >= 37) {
                check(frame < 100, "GI proxy never loaded. " + preview.getStatus());
                if (preview.getStatus().contains("active=1")) {
                    // Streamed proxies contain baked data but no triangles to voxelize.
                    // Verify the GPU diagnostic, then explicitly select the baked path.
                    if (project.isGpuDistanceField()) {
                        check(viewPort.getSdfGiLighting() == null && preview.getStatus().contains("no resident mesh"),
                                "Unexpected meshless GPU preview: " + preview.getStatus());
                        project.setGpuDistanceField(false);
                        preview.configure(project);
                    } else if (viewPort.getSdfGiLighting() != null) {
                        checkDebug(0);
                        check(preview.getStatus().contains("CPU/cards"), "Expected streamed baked surfaces");
                        streamed = frame;
                    }
                }
            }
        } catch (Throwable error) {
            done.completeExceptionally(error);
        }
    }

    private void checkNearField(int side, float pitch) {
        String expected = "GPU near field " + side + "^3, cells " + pitch + " / " + (2f * pitch);
        check(preview.getStatus().startsWith(expected), "Expected " + expected + ", got " + preview.getStatus());
    }

    private void checkDebug(int mode) {
        System.out.println(frame + " " + preview.getStatus());
        var binding = viewPort.getSdfGiLighting();
        check(binding != null && binding.getDebugMode() == mode, "Debug mode " + mode);
    }

    private java.nio.ByteBuffer readPixels() {
        pixels.clear();
        renderer.readFrameBufferWithFormat(target, pixels, Image.Format.RGBA8);
        return pixels.clear();
    }

    private void checkCenter(int red, int green, int blue) {
        var image = readPixels();
        int address = (1600 * 450 + 800) * 4;
        int[] expected = {red, green, blue};
        for (int i = 0; i < expected.length; i++) {
            int channel = Byte.toUnsignedInt(image.get(address + i));
            check(Math.abs(channel - expected[i]) <= 1, preview.getMode() + " channel " + i + " was " + channel);
        }
    }

    private int center() {
        int rgb = readPixels().getInt((1600 * 450 + 800) * 4);
        System.out.printf("Center %08x%n", rgb);
        return rgb;
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    @Override
    public void handleError(String message, Throwable failure) {
        failure.printStackTrace();
        done.completeExceptionally(new AssertionError(message, failure));
    }
}
