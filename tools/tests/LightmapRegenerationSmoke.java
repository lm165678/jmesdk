package com.jme3.gde.scenecomposer;

import com.jme3.app.SimpleApplication;
import com.jme3.environment.gi.*;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.assets.LightmapUvGenerator;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.ProbeLightmapAssets;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.material.Material;
import com.jme3.material.MaterialDef;
import com.jme3.shader.VarType;
import com.jme3.math.*;
import com.jme3.post.WorldSettings;
import com.jme3.scene.*;
import com.jme3.scene.mesh.MorphTarget;
import com.jme3.scene.shape.Quad;
import com.jme3.system.AppSettings;
import com.jme3.terrain.geomipmap.TerrainPatch;
import com.jme3.system.JmeContext;
import com.jme3.texture.*;
import com.jme3.texture.image.ColorSpace;
import com.jme3.util.BufferUtils;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.openide.filesystems.FileUtil;

/**
 * Native OpenGL recomposition, UI action and live-preview regression.
 * Run tools/verify-lightmap-regeneration.ps1 after exporting the matching engine
 * and building the SDK. Requires JDK 25, OpenGL 4.3 and the bundled xatlas library.
 * Uses temporary assets and an isolated context; never launches the SDK product.
 */
public final class LightmapRegenerationSmoke extends SimpleApplication {
    private SceneApplication editor;
    private SceneRequest request;
    private ProjectAssetManager assets;
    private Node fixture;
    private Geometry receiver;
    private Geometry morph;
    private Geometry skin;
    private Geometry missingUv;
    private TerrainPatch terrain;
    private GiProbeVolume first;
    private GiProbeVolume second;
    private GiProbeData firstData;
    private GiProbeData secondData;
    private String firstHash;
    private String secondHash;
    private ProbeLightmapAssets maps;
    private SceneLightmapRegenEdit edit;
    private byte[] expected;
    private byte[] directBytes;
    private ProbeLightmapControl previous;
    private Path folder;
    private int phase;
    private int frames;
    private Object preview;
    private java.lang.reflect.Method previewRender;
    private int previewFrames;

    public static final class TestLookup extends org.openide.util.lookup.ProxyLookup {
        public TestLookup() {
            super(org.openide.util.lookup.Lookups.fixed(LightmapRegenerationSmoke.class.getClassLoader()),
                    org.openide.util.lookup.Lookups.metaInfServices(LightmapRegenerationSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        var app = new LightmapRegenerationSmoke();
        var settings = new AppSettings(true);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);
        settings.setResolution(64, 64);
        settings.setAudioRenderer(null);
        settings.setFrameRate(120);
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start(JmeContext.Type.OffscreenSurface);
    }

    @Override
    public void simpleInitApp() {
        try {
            getSceneServices().setEnabled(false);
            folder = Files.createTempDirectory("regen-native");
            FileUtil.refreshFor(folder.toFile());
            assets = new ProjectAssetManager(FileUtil.toFileObject(FileUtil.normalizeFile(folder.toFile())));
            fixture = new Node("fixture");
            fixture.setMobility(Mobility.Dynamic);
            WorldSettings world = new WorldSettings();
            world.setSingleProbeVisibility(true);
            world.setOctahedralProbeIrradiance(true);
            world.setDirectionalLightmapEnabled(false);
            fixture.addControl(world);
            first = volume("red", -2);
            second = volume("blue", -1);
            fixture.updateGeometricState();
            var settings = new GiSceneBaker.Settings();
            settings.captureSize = 8;
            settings.radianceSamples = 32;
            settings.visibilityResolution = 4;
            settings.visibilitySamples = 16;
            settings.classifyProbes = false;
            settings.captureShadows = false;
            settings.background = new ColorRGBA(1, .2f, .1f, 1);
            firstData = GiSceneBaker.bake(renderManager, fixture, first, settings, view -> { }, () -> false, count -> { });
            settings.background = new ColorRGBA(.1f, .2f, 1, 1);
            secondData = GiSceneBaker.bake(renderManager, fixture, second, settings, view -> { }, () -> false, count -> { });
            firstHash = hash(firstData);
            secondHash = hash(secondData);
            checkReceiverCapabilities();
            receiver = geometry("rigid", new Quad(1, 1));
            receiver.setLocalTranslation(-.5f, -.5f, 0);
            receiver.getMesh().setBuffer(VertexBuffer.Type.TexCoord2, 2, new float[]{0, 0, 1, 0, 1, 1, 0, 1});
            receiver.setUserData(LightmapUvGenerator.RESOLUTION_KEY, 64);
            morph = geometry("morph", receiver.getMesh().deepClone());
            morph.getMesh().addMorphTarget(new MorphTarget("excluded"));
            skin = geometry("skin", receiver.getMesh().deepClone());
            skin.getMesh().setBuffer(VertexBuffer.Type.BoneIndex, 4, BufferUtils.createByteBuffer(16));
            missingUv = geometry("missingUV", new Quad(1, 1));
            missingUv.setUserData(LightmapUvGenerator.RESOLUTION_KEY, 64);
            terrain = new TerrainPatch("terrain", 9, new Vector3f(.125f, 1f, .125f), new float[81], Vector3f.ZERO);
            terrain.setMaterial(new Material(assets, "Common/MatDefs/Terrain/PBRTerrain.j3md"));
            terrain.setUserData(LightmapUvGenerator.RESOLUTION_KEY, 64);
            fixture.attachChild(terrain);
            Geometry unsupported = geometry("no atlas", receiver.getMesh());
            unsupported.setMaterial(new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md"));
            fixture.updateGeometricState();
            request = new SceneRequest(this, assets);
            field(SceneRequest.class, "rootNode").set(request, fixture);
            var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            var unsafe = (sun.misc.Unsafe) unsafeField.get(null);
            editor = (SceneApplication) unsafe.allocateInstance(SceneApplication.class);
            field(com.jme3.app.LegacyApplication.class, "renderManager").set(editor, renderManager);
            field(com.jme3.app.LegacyApplication.class, "renderer").set(editor, renderer);
            field(SceneApplication.class, "currentSceneRequest").set(editor, request);
            field(com.jme3.app.LegacyApplication.class, "viewPort").set(editor, viewPort);
            field(com.jme3.app.LegacyApplication.class, "cam").set(editor, cam);
            field(SceneApplication.class, "giPreviewEnabled").set(editor, true);
            expected = reference();
            edit = new SceneLightmapRegenEdit(fixture, () -> { });
            verifyButton();
            maps = ProbeLightmapAssets.regenerateScene(editor, request);
            System.out.println("REGEN_DIAGNOSTIC folder=" + assets.getAssetFolder() + " local=" + FileUtil.toFile(assets.getAssetFolder())
                    + " receiver=" + receiver.getWorldBound() + " material=" + receiver.getMaterial().getMaterialDef().getAssetName()
                    + " remaining=" + field(ProbeLightmapAssets.class, "remaining").get(maps)
                    + " sources=" + field(ProbeLightmapAssets.class, "sources").get(maps));
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private void verifyButton() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                int[] calls = {0};
                Runnable[] completion = {null};
                EditorLightmapPanel panel = new EditorLightmapPanel(() -> { }, callback -> {
                    calls[0]++;
                    completion[0] = callback;
                }, (request, bake, report, finished) -> false);
                var button = (javax.swing.JButton) field(EditorLightmapPanel.class, "regenerate").get(panel);
                require(!button.isEnabled(), "No-scene button disabled");
                field(EditorLightmapPanel.class, "scene").set(panel, request);
                button.setEnabled(true);
                button.doClick();
                require(calls[0] == 1 && !button.isEnabled(), "Regen action invoked and duplicate click disabled");
                button.doClick();
                require(calls[0] == 1, "No duplicate task");
                completion[0].run();
                require(!button.isEnabled(), "Detached panel not reenabled");
                panel.setSize(420, 220);
                layout(panel);
                var image = new java.awt.image.BufferedImage(420, 220, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                var graphics = image.createGraphics();
                panel.printAll(graphics);
                graphics.dispose();
                require(button.getWidth() > 200 && button.getHeight() > 20, "Button has visible layout space");
                javax.imageio.ImageIO.write(image, "png", Path.of("build/lightmap-regen/panel.png").toFile());
                System.out.println("REGEN_BUTTON_LAYOUT_ACTION_DUPLICATE_GUARD_PASS");
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
    }

    private static void layout(java.awt.Container parent) {
        parent.doLayout();
        for (java.awt.Component child : parent.getComponents()) {
            if (child instanceof java.awt.Container nested) {
                layout(nested);
            }
        }
    }

    private GiProbeVolume volume(String name, float x) {
        GiProbeVolume result = new GiProbeVolume();
        result.setName(name);
        result.configure(new Vector3f(4, 4, 4), 2, 2, 2);
        result.setLocalTranslation(x, -2, -2);
        fixture.attachChild(result);
        return result;
    }

    private void checkReceiverCapabilities() throws Exception {
        var supported = ProbeLightmapAssets.class.getDeclaredMethod("supported", Geometry.class);
        supported.setAccessible(true);
        Geometry surface = new Geometry("receiver", new Quad(1, 1));
        surface.setMobility(Mobility.Static);
        for (String path : List.of("Light/Lighting", "Light/PBRLighting", "Terrain/TerrainLighting",
                "Terrain/PBRTerrain", "Terrain/AdvancedPBRTerrain", "Terrain/HeightBasedTerrain", "Terrain/Terrain")) {
            surface.setMaterial(new Material(assets, "Common/MatDefs/" + path + ".j3md"));
            require(Boolean.TRUE.equals(supported.invoke(null, surface)), "Skipped " + path);
        }

        // No asset path or optional library. Check the declared types, including unset values.
        MaterialDef custom = new MaterialDef(assets, "Third-party surface");
        custom.addMaterialParamTexture(VarType.Texture2D, "GiStaticLightmap", ColorSpace.Linear, null);
        surface.setMaterial(new Material(custom));
        require(Boolean.FALSE.equals(supported.invoke(null, surface)), "Missing inset accepted");
        custom.addMaterialParam(VarType.Int, "GiLightmapAtlasInset", null);
        require(Boolean.FALSE.equals(supported.invoke(null, surface)), "Wrong inset type accepted");
        custom.addMaterialParam(VarType.Float, "GiLightmapAtlasInset", null);
        require(Boolean.TRUE.equals(supported.invoke(null, surface)), "Custom atlas receiver skipped");
        custom.addMaterialParamTexture(VarType.TextureCubeMap, "GiStaticLightmap", ColorSpace.Linear, null);
        require(Boolean.FALSE.equals(supported.invoke(null, surface)), "Wrong texture type accepted");
        System.out.println("LIGHTMAP_RECEIVER_CAPABILITIES_PASS");
    }

    private Geometry geometry(String name, Mesh mesh) {
        Geometry geometry = new Geometry(name, mesh);
        geometry.setMaterial(new Material(assets, "Common/MatDefs/Light/PBRLighting.j3md"));
        fixture.attachChild(geometry);
        return geometry;
    }

    private byte[] reference() throws Exception {
        var region = ProbeLightmapRegion.load(assets, List.of(ProbeLightmapRegion.Source.capture(first),
                ProbeLightmapRegion.Source.capture(second)), receiver.getWorldBound(), 128L << 20, true);
        try (var field = region.open(renderManager, 64L << 20, true, true)) {
            Geometry proxy = new Geometry(receiver.getName(), receiver.getMesh());
            proxy.setLocalTransform(receiver.getWorldTransform());
            proxy.setMaterial(receiver.getMaterial());
            proxy.updateGeometricState();
            Texture2D image = ProbeLightmapBaker.bakeField(renderManager, assets, proxy, field, 64, 64, true);
            try {
                return bytes(image);
            } finally {
                image.getImage().dispose();
            }
        }
    }

    @Override
    public void simpleUpdate(float tpf) {
        try {
            require(++frames < 3000, "Timed out");
            if (phase >= 4) {
                verifyPreview();
                return;
            }
            if (!maps.step()) {
                return;
            }
            require(maps.getCompletedCount() == (phase == 2 ? 0 : 3), maps.summary());
            require(morph.getControl(ProbeLightmapControl.class) == null, "Morph untouched");
            require(skin.getControl(ProbeLightmapControl.class) == null, "Skin untouched");
            require(receiver.getMobility() == Mobility.Dynamic, "Mobility unchanged");
            if (phase == 2) {
                require(receiver.getControl(ProbeLightmapControl.class) == previous, "Changed Volume keeps old binding");
                maps.close();
                first.setIntensity(3);
                var directory = GiProbeStreamingData.build(firstData, "fine", key -> Files.newOutputStream(folder.resolve(key)));
                require(first.useStreamingData(directory, firstData), "Streamed source installed");
                expected = reference();
                maps = ProbeLightmapAssets.regenerateScene(editor, request);
                phase = 3;
                return;
            }
            ProbeLightmapControl binding = receiver.getControl(ProbeLightmapControl.class);
            require(binding != null, "One binding published");
            ProbeLightmapAsset result = load(binding.getAssetPath());
            require(Arrays.equals(expected, bytes(result.getTexture())), "Matches original composited bake exactly");
            if (phase == 0) {
                edit.captureResult(maps.getCompletedReceivers());
                require(edit.size() == 3, "Only compatible rigid receivers");
                require(terrain.getControl(ProbeLightmapControl.class) != null, "Terrain receiver was skipped");
                edit.sceneUndo();
                require(receiver.getControl(ProbeLightmapControl.class) == null, "Undo restores original");
                require(missingUv.getMesh().getBuffer(VertexBuffer.Type.TexCoord2) == null,
                        "Undo restores missing UV2");
                require(terrain.getMesh().getBuffer(VertexBuffer.Type.TexCoord2) == null, "Undo terrain UV2");
                edit.sceneRedo();
                require(terrain.getMesh().getMode() == Mesh.Mode.TriangleStrip
                        && terrain.getMesh().getVertexCount() == 81
                        && terrain.getMesh().getBuffer(VertexBuffer.Type.TexCoord2).getNumElements() == 81,
                        "Preserve terrain grid and restore UV2");
                require(missingUv.getMesh().getBuffer(VertexBuffer.Type.TexCoord2) != null,
                        "Regen creates missing UV2 and redo restores it");
                require(receiver.getControl(ProbeLightmapControl.class) == binding, "Redo restores new binding");
                ByteBuffer pixel = BufferUtils.createByteBuffer(64 * 64 * 8);
                while (pixel.hasRemaining()) {
                    pixel.putShort(FastMath.convertFloatToHalf(.5f));
                }
                pixel.flip();
                Texture2D direct = new Texture2D(new Image(Image.Format.RGBA16F, 64, 64, pixel, ColorSpace.Linear));
                directBytes = bytes(direct);
                BakedDirectionalShadow shadow = new BakedDirectionalShadow();
                field(BakedDirectionalShadow.class, "id").set(shadow, "keep-shadow");
                ProbeLightmapAsset withDirect = ProbeLightmapAsset.withDirect(result.getTexture(), true,
                        List.of(direct), List.of(shadow));
                Path directFile = folder.resolve("direct.j3o");
                BinaryExporter.getInstance().save(withDirect, directFile.toFile());
                FileUtil.refreshFor(directFile.toFile());
                receiver.removeControl(ProbeLightmapControl.class);
                receiver.addControl(new ProbeLightmapControl("direct.j3o", receiver.getWorldTransform(), 100));
                first.setIntensity(3);
                second.setIntensity(.25f);
                expected = reference();
                maps.close();
                maps = ProbeLightmapAssets.regenerateScene(editor, request);
                phase = 1;
                System.out.println("REGEN_ORIGINAL_SINGLE_MAP_OVERLAP_AND_UNDO_PASS");
            } else if (phase == 1) {
                require(Arrays.equals(directBytes, bytes(result.getDirectTexture())), "Direct bands unchanged");
                require("keep-shadow".equals(result.getDirectShadowIds()[0]), "Shadow ID unchanged");
                require(first.getData() == firstData && second.getData() == secondData, "Probe identities unchanged");
                require(firstHash.equals(hash(firstData)) && secondHash.equals(hash(secondData)), "Probe bytes unchanged");
                maps.close();
                previous = binding;
                var cancelled = ProbeLightmapAssets.regenerateScene(editor, request);
                cancelled.step();
                cancelled.close();
                require(receiver.getControl(ProbeLightmapControl.class) == previous, "Cancellation keeps old binding");
                maps = ProbeLightmapAssets.regenerateScene(editor, request);
                first.setIntensity(9);
                phase = 2;
                System.out.println("REGEN_GAIN_DIRECT_PROBE_PRESERVATION_CANCEL_PASS");
            } else {
                require(first.getData() == null, "Reopened streamed source used without rebake");
                require(Arrays.equals(directBytes, bytes(result.getDirectTexture())), "Streamed regeneration keeps direct bands");
                maps.close();
                System.out.println("REGEN_CHANGED_INPUT_GUARD_AND_STREAMED_SOURCE_PASS");
                System.out.println("LIGHTMAP_REGEN_NATIVE_PASS");
                Class<?> type = Class.forName("com.jme3.gde.core.scene.GiPreview");
                var constructor = type.getDeclaredConstructor();
                constructor.setAccessible(true);
                preview = constructor.newInstance();
                previewRender = type.getDeclaredMethod("render", SceneApplication.class, SceneRequest.class,
                        Spatial.class, WorldSettings.class, Runnable.class);
                previewRender.setAccessible(true);
                first.setEnvironmentSpecularIntensity(.05f);
                second.setEnvironmentSpecularIntensity(.05f);
                phase = 4;
            }
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private void verifyPreview() throws Exception {
        previewRender.invoke(preview, editor, request, fixture, fixture.getControl(WorldSettings.class), (Runnable) () -> { });
        Object stream = field(preview.getClass(), "stream").get(preview);
        if (stream == null || ((GiProbeStreamer) stream).getPublishedCount() < 2 || ++previewFrames < 10) {
            return;
        }
        float expectedGain = phase == 4 ? .05f : phase == 5 ? 1f : 0f;
        var states = (Map<?, ?>) field(GiEnvironmentSpecular.class, "STATES").get(null);
        int checked = 0;
        for (Object state : new HashSet<>(states.values())) {
            boolean active = false;
            for (boolean value : (boolean[]) field(state.getClass(), "active").get(state)) {
                active |= value;
            }
            if (active) {
                float common = field(state.getClass(), "common").getFloat(state);
                require(common == expectedGain, "SDK preview gain stale: " + common + " != " + expectedGain);
                checked++;
            }
        }
        require(checked > 0, "Actual GPU atlas state present");
        System.out.println("SDK_PREVIEW_LIVE_GAIN_PASS value=" + expectedGain);
        if (phase == 6) {
            ((AutoCloseable) preview).close();
            System.out.println("SDK_PREVIEW_INTENSITY_PROPAGATION_PASS");
            stop();
            System.exit(0);
        }
        phase++;
        previewFrames = 0;
        first.setEnvironmentSpecularIntensity(phase == 5 ? 1f : 0f);
        second.setEnvironmentSpecularIntensity(phase == 5 ? 1f : 0f);
    }

    private ProbeLightmapAsset load(String key) throws Exception {
        return ProbeLightmapAsset.fromSaved(new BinaryImporter().load(folder.resolve(key).toFile()));
    }

    private static java.lang.reflect.Field field(Class<?> owner, String name) throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static byte[] bytes(Texture2D texture) {
        ByteBuffer buffer = texture.getImage().getData(0).duplicate();
        buffer.clear();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return bytes;
    }

    private static String hash(GiProbeData data) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        BinaryExporter.getInstance().save(data, output);
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(output.toByteArray()));
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    @Override
    public void handleError(String message, Throwable failure) {
        failure.printStackTrace();
        System.exit(1);
    }
}
