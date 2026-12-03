package com.jme3.gde.terraineditor;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.Image;
import com.jme3.texture.Texture2D;
import com.jme3.texture.image.ColorSpace;
import com.jme3.texture.image.ImageRaster;
import com.jme3.util.BufferUtils;
import java.util.Arrays;

/** Independent numeric checks for translated/scaled tile boundaries, filters and exact undo. */
public final class TerrainBrushStrokeSmoke {
    public static void main(String[] args) throws Exception {
        DesktopAssetManager assets = new DesktopAssetManager(true);
        Node root = new Node("scene");
        TerrainQuad left = tile("left", 16, assets);
        TerrainQuad right = tile("right", 48, assets);
        right.getMaterial().setTexture("AlbedoMap_0", (Texture2D) left.getMaterial().getParamValue("AlbedoMap_0"));
        right.getMaterial().setTexture("AlbedoMap_1", (Texture2D) left.getMaterial().getParamValue("AlbedoMap_1"));
        root.attachChild(left);
        root.attachChild(right);
        root.updateGeometricState();
        Vector3f center = new Vector3f(32, 8, 16);
        var defaults = TerrainBrushSettings.defaults();
        TerrainBrushStroke stroke = new TerrainBrushStroke();
        stroke.dab(root, center, 4, 2, TerrainBrushStroke.Mode.RAISE, 0, defaults);
        equal(1, sample(left, 16, 0), "Left shared edge used incorrect translation/scale");
        equal(1, sample(right, -16, 0), "Right shared edge diverged");
        stroke.dab(root, center, 4, 2, TerrainBrushStroke.Mode.RAISE, 0, defaults);
        equal(2, sample(left, 16, 0), "Second dab");
        stroke.undo();
        equal(0, sample(left, 16, 0), "Undo left edge");
        equal(0, sample(right, -16, 0), "Undo right edge");
        stroke.redo();
        equal(2, sample(right, -16, 0), "Redo shared edge");
        stroke.undo();

        var excluded = new TerrainBrushSettings(0, 1, 100, 200, 0, 90, 0, 0, .5f, null);
        TerrainBrushStroke filtered = new TerrainBrushStroke();
        filtered.dab(root, center, 4, 1, TerrainBrushStroke.Mode.RAISE, 0, excluded);
        check(filtered.isEmpty(), "Height filter failed");
        var black = new TerrainBrushSettings(0, 1, -100, 100, 0, 90, 0, 90, .5f,
                new TerrainBrushSettings.Mask(2, 2, new float[4]));
        filtered.dab(root, center, 4, 1, TerrainBrushStroke.Mode.RAISE, 0, black);
        check(filtered.isEmpty(), "Black/rotated mask painted");
        equal(1, defaults.coverage(0, 0, 4, 8, 0), "Center coverage");
        equal(.5f, defaults.coverage(2, 0, 4, 8, 0), "Linear falloff");
        equal(0, defaults.coverage(4, 0, 4, 8, 0), "Outer edge coverage");
        TerrainBrushStroke stamp = new TerrainBrushStroke();
        var stampSettings = new TerrainBrushSettings(.2f, 2, -100, 100, 0, 90, 12, 45, .5f, null);
        stamp.dab(root, center, 4, 2, TerrainBrushStroke.Mode.STAMP, 0, stampSettings);
        equal(3, sample(left, 16, 0), "Stamp target must be in world height units");
        stamp.dab(root, center, 4, 2, TerrainBrushStroke.Mode.STAMP, 0, stampSettings);
        equal(3, sample(right, -16, 0), "Stationary stamp accumulated");
        stamp.undo();
        equal(0, sample(left, 16, 0), "Stamp undo");

        TerrainBrushStroke paint = new TerrainBrushStroke();
        paint.dab(root, center, 4, .5f, TerrainBrushStroke.Mode.PAINT, 1, defaults);
        ColorRGBA leftWeight = raster(left, 0).getPixel(32, 16);
        ColorRGBA rightWeight = raster(right, 0).getPixel(0, 16);
        check(Math.abs(leftWeight.r - .5f) < .005 && Math.abs(leftWeight.g - .5f) < .005, "Paint coverage");
        check(leftWeight.equals(rightWeight), "Shared material edge weights differ");
        paint.undo();
        equal(1, raster(right, 0).getPixel(0, 16).r, "Paint undo");
        paint.redo();
        check(raster(right, 0).getPixel(0, 16).equals(rightWeight), "Paint redo was not exact");
        paint.undo();
        byte[] original = bytes(left);
        right.getMaterial().setFloat("Roughness_1", .31f);
        try {
            new TerrainBrushStroke().dab(root, center, 4, 1, TerrainBrushStroke.Mode.PAINT, 1, defaults);
            throw new AssertionError("Different layer definitions accepted");
        } catch (IllegalArgumentException expected) {
            check(Arrays.equals(original, bytes(left)), "Mismatched layer definitions partially painted");
        }
        right.getMaterial().clearParam("Roughness_1");
        right.getMaterial().clearParam("AlphaMap_2");
        try {
            new TerrainBrushStroke().dab(root, center, 4, 1, TerrainBrushStroke.Mode.PAINT, 1, defaults);
            throw new AssertionError("Invalid second tile accepted");
        } catch (IllegalArgumentException expected) {
            check(Arrays.equals(original, bytes(left)), "Failed dab partially painted the first tile");
        }
        for (int z = 0; z <= 32; z++) {
            for (int x = 0; x <= 32; x++) {
                left.setHeight(new Vector2f(x - 16, z - 16), x * .25f);
                right.setHeight(new Vector2f(x - 16, z - 16), (x + 32) * .25f);
            }
        }
        var flatOnly = new TerrainBrushSettings(0, 1, -100, 100, 0, 5, 0, 0, .5f, null);
        TerrainBrushStroke slopeFiltered = new TerrainBrushStroke();
        slopeFiltered.dab(root, center, 4, 1, TerrainBrushStroke.Mode.RAISE, 0, flatOnly);
        check(slopeFiltered.isEmpty(), "Slope filter painted a 26.565-degree plane");
        var slopeOnly = new TerrainBrushSettings(0, 1, -100, 100, 20, 30, 0, 0, .5f, null);
        slopeFiltered.dab(root, center, 4, 2, TerrainBrushStroke.Mode.RAISE, 0, slopeOnly);
        equal(9, sample(left, 16, 0), "Slope filter rejected the valid plane");
        equal(9, sample(right, -16, 0), "Slope sample differed across tile boundary");
        slopeFiltered.undo();
        equal(8, sample(right, -16, 0), "Slope undo");
        verifyDiagnostics(left);
        System.out.println("TERRAIN_BRUSH_STROKE_PASS cross-tile scaled heights masks falloff stamp filters paint atomic-dab exact-undo");
    }

    private static void verifyDiagnostics(TerrainQuad terrain) {
        com.jme3.app.state.AppStateManager[] holder = new com.jme3.app.state.AppStateManager[1];
        var app = (com.jme3.app.Application) java.lang.reflect.Proxy.newProxyInstance(
                com.jme3.app.Application.class.getClassLoader(), new Class<?>[]{com.jme3.app.Application.class},
                (proxy, method, arguments) -> method.getName().equals("getStateManager") ? holder[0] : null);
        var manager = new com.jme3.app.state.AppStateManager(app);
        holder[0] = manager;
        float[] before = terrain.getHeightMap();
        try {
            for (var view : TerrainDiagnosticCapture.View.values()) {
                TerrainDiagnosticCapture.Result[] result = new TerrainDiagnosticCapture.Result[1];
                Throwable[] failure = new Throwable[1];
                var capture = new TerrainDiagnosticCapture(terrain, view, 0, () -> 1,
                        value -> result[0] = value, value -> failure[0] = value);
                manager.attach(capture);
                for (int frame = 0; frame < 1000 && result[0] == null && failure[0] == null; frame++) {
                    manager.update(0);
                }
                check(failure[0] == null && result[0] != null, "Diagnostic capture failed: " + failure[0]);
                var image = result[0].image();
                if (view == TerrainDiagnosticCapture.View.HEIGHT) {
                    check(image.getRGB(0, 128) != image.getRGB(255, 128), "Height diagnostic lost the slope");
                } else if (view == TerrainDiagnosticCapture.View.WEIGHT) {
                    check((image.getRGB(128, 128) & 0xffffff) == 0xffffff, "Weight diagnostic changed linear coverage");
                }
                check(Arrays.equals(before, terrain.getHeightMap()), "Diagnostic preview mutated terrain heights");
            }
            java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong(1);
            Throwable[] failure = new Throwable[1];
            var capture = new TerrainDiagnosticCapture(terrain, TerrainDiagnosticCapture.View.HEIGHT, 0, revision::get,
                    value -> { throw new AssertionError("Mixed-revision diagnostic accepted"); }, value -> failure[0] = value);
            manager.attach(capture);
            manager.update(0);
            revision.incrementAndGet();
            manager.update(0);
            check(failure[0] instanceof IllegalStateException, "Changed diagnostic was not rejected");
            System.out.println("TERRAIN_DIAGNOSTICS_PASS height slope linear-weights read-only changed-revision-rejection");
        } finally {
            manager.cleanup();
        }
    }

    private static TerrainQuad tile(String name, float x, DesktopAssetManager assets) {
        TerrainQuad tile = new TerrainQuad(name, 17, 33, new float[33 * 33]);
        tile.setLocalTranslation(x, 8, 16);
        tile.setLocalScale(1, 2, 1);
        Material material = new Material(assets, "Common/MatDefs/Terrain/PBRTerrain.j3md");
        Texture2D color = new Texture2D(new Image(Image.Format.RGBA8, 1, 1, BufferUtils.createByteBuffer(4), ColorSpace.sRGB));
        material.setTexture("AlbedoMap_0", color);
        material.setTexture("AlbedoMap_1", color);
        for (int i = 0; i < 3; i++) {
            Image image = new Image(Image.Format.RGBA8, 33, 33, BufferUtils.createByteBuffer(33 * 33 * 4), ColorSpace.Linear);
            ImageRaster raster = ImageRaster.create(image);
            for (int z = 0; z < 33; z++) {
                for (int col = 0; col < 33; col++) {
                    raster.setPixel(col, z, new ColorRGBA(i == 0 ? 1 : 0, 0, 0, 0));
                }
            }
            material.setTexture(i == 0 ? "AlphaMap" : "AlphaMap_" + i, new Texture2D(image));
        }
        tile.setMaterial(material);
        return tile;
    }

    private static ImageRaster raster(TerrainQuad tile, int channel) {
        return ImageRaster.create(((Texture2D) tile.getMaterial().getParamValue(channel == 0 ? "AlphaMap" : "AlphaMap_" + channel)).getImage());
    }

    private static byte[] bytes(TerrainQuad tile) {
        var buffer = ((Texture2D) tile.getMaterial().getParamValue("AlphaMap")).getImage().getData(0).duplicate();
        buffer.clear();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return bytes;
    }

    private static float sample(TerrainQuad terrain, float x, float z) {
        return terrain.getHeightmapHeight(new Vector2f(x, z));
    }

    private static void equal(float expected, float actual, String message) {
        if (!Float.isFinite(actual) || Math.abs(expected - actual) > .0001f) {
            throw new AssertionError(message + ": expected=" + expected + " actual=" + actual);
        }
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
