package com.jme3.gde.core.assets;

import com.jme3.asset.TextureKey;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector2f;
import com.jme3.scene.world.WorldContent;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.Texture2D;
import com.jme3.texture.image.ColorSpace;
import com.jme3.texture.image.ImageRaster;
import com.jme3.texture.plugins.AWTLoader;
import com.jme3.util.BufferUtils;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.openide.filesystems.LocalFileSystem;

/** Captured weights/geometry must remain stable when live editing continues during IO. */
public final class WorldSaveSnapshotSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output);
        Path root = Files.createTempDirectory(output, "snapshot-project-");
        LocalFileSystem filesystem = new LocalFileSystem();
        filesystem.setRootDirectory(root.toFile());
        ProjectAssetManager assets = new ProjectAssetManager(filesystem.getRoot());
        assets.registerLocator(root.toString(), RootLockingFileLocator.class);
        assets.registerLoader(AWTLoader.class, "png");
        ByteBuffer pixels = BufferUtils.createByteBuffer(4 * 4 * 4);
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                pixels.put((byte) (x * 17 + y * 5));
                pixels.put((byte) (128 - x * 13));
                pixels.put((byte) (y * 27));
                pixels.put((byte) (255 - y * 31));
            }
        }
        pixels.flip();
        Image image = new Image(Image.Format.RGBA8, 4, 4, pixels, ColorSpace.Linear);
        Texture2D texture = new Texture2D(image);
        texture.setKey(new TextureKey("original-weight.png", false));
        byte[] originalFile = {1, 2, 3, 4};
        Files.write(root.resolve("original-weight.png"), originalFile);
        Material material = new Material(assets, "Common/MatDefs/Terrain/PBRTerrain.j3md");
        material.setTexture("AlphaMap", texture);
        ColorRGBA emission = new ColorRGBA(.1f, .2f, .3f, 1);
        material.setColor("EmissiveColor_0", emission);
        TerrainQuad terrain = new TerrainQuad("terrain", 17, 33, new float[33 * 33]);
        terrain.setMaterial(material);
        WorldContent live = new WorldContent("world", "object");
        live.attachChild(terrain);
        live.updateGeometricState();
        WorldSaveSnapshot captured = WorldSaveSnapshot.capture(live, "world");
        TerrainQuad copy = (TerrainQuad) ((WorldContent) captured.getSpatial()).getChild(0);
        Texture copyTexture = (Texture) copy.getMaterial().getParamValue("AlphaMap");
        check(!copyTexture.getKey().equals(texture.getKey()), "Snapshot reused mutable weight key");
        check(texture.getKey().getName().equals("original-weight.png"), "Capture changed live texture key");
        ImageRaster.create(image).setPixel(0, 0, ColorRGBA.Red);
        terrain.adjustHeight(List.of(new Vector2f(0, 0)), List.of(3f));
        emission.set(1, 2, 3, 1);
        check(copy.getHeight(new Vector2f(0, 0)) == 0, "Snapshot shared editable heights");
        check(((ColorRGBA) copy.getMaterial().getParamValue("EmissiveColor_0")).r == .1f,
                "Snapshot shared mutable material values");
        captured.writeImages(root);
        check(java.util.Arrays.equals(originalFile, Files.readAllBytes(root.resolve("original-weight.png"))),
                "Saving changed the previous weight asset");
        Texture loaded = assets.loadTexture(new TextureKey(copyTexture.getKey().getName(), false));
        ImageRaster raster = ImageRaster.create(loaded.getImage());
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                ColorRGBA value = raster.getPixel(x, y);
                check(Math.abs(value.r - (x * 17 + y * 5) / 255f) < .001
                        && Math.abs(value.g - (128 - x * 13) / 255f) < .001
                        && Math.abs(value.b - y * 27 / 255f) < .001
                        && Math.abs(value.a - (255 - y * 31) / 255f) < .001,
                        "Saved weights changed channels, orientation or captured values at " + x + "," + y);
            }
        }
        captured.publishKeys();
        check(texture.getKey().equals(copyTexture.getKey()), "Successful publication lost the new key");
        check(ImageRaster.create(image).getPixel(0, 0).r == 1,
                "Publication overwrote a later live paint edit");
        WorldContent other = new WorldContent("world", "another-object");
        com.jme3.scene.Node external = new com.jme3.scene.Node("external actor child");
        other.attachChild(external);
        terrain.setUserData("externalSpatial", external);
        try {
            WorldSaveSnapshot.capture(live, "world");
            throw new AssertionError("Snapshot duplicated a cross-payload Spatial reference");
        } catch (IllegalStateException expected) {
            check(expected.getMessage().startsWith("WORLD_REFERENCE"), "Unexpected reference failure");
        }
        terrain.setUserData("externalSpatial", null);
        terrain.setUserData("externalIdentity", new com.jme3.scene.world.WorldObjectRef("world", "another-object"));
        WorldSaveSnapshot identities = WorldSaveSnapshot.capture(live, "world");
        var identity = (com.jme3.scene.world.WorldObjectRef) ((WorldContent) identities.getSpatial()).getChild(0)
                .getUserData("externalIdentity");
        check(identity.getObjectId().equals("another-object"), "Weak cross-object identity was lost");
        var world = new com.jme3.scene.world.WorldNode("world", 256);
        var streaming = new com.jme3.scene.world.WorldStreamingState(world);
        world.attachChild(streaming.getRuntimeRoot());
        WorldContent actorContent = new WorldContent(world.getWorldId(), "actor");
        var actor = new com.jme3.scene.Node("actor");
        var composer = new com.jme3.anim.AnimComposer();
        var clip = new com.jme3.anim.AnimClip("move");
        clip.setTracks(new com.jme3.anim.AnimTrack[]{new com.jme3.anim.TransformTrack(actor, new float[]{0, 1},
                new com.jme3.math.Vector3f[]{new com.jme3.math.Vector3f(), new com.jme3.math.Vector3f(1, 0, 0)}, null, null)});
        composer.addAnimClip(clip);
        actor.addControl(composer);
        actorContent.attachChild(actor);
        streaming.getRuntimeRoot().attachChild(actorContent);
        var preview = AnimationEditorSupport.cloneForPreview(world, actor);
        check(preview.model() instanceof WorldContent && preview.owner() != actor,
                "World actor preview cloned the filtered entry instead of its owned content");
        var clonedTrack = (com.jme3.anim.TransformTrack) preview.owner().getControl(com.jme3.anim.AnimComposer.class)
                .getAnimClip("move").getTracks()[0];
        check(clonedTrack.getTarget() == preview.owner(), "World actor preview animation targeted the live scene");
        highPrecisionWeights(assets, root);
        System.out.println("WORLD_SAVE_SNAPSHOT_PASS independent-height/material/pixels immutable-old-assets orientation publish");
    }


    private static void highPrecisionWeights(ProjectAssetManager assets, Path root) throws Exception {
        ByteBuffer values = BufferUtils.createByteBuffer(16);
        values.asFloatBuffer().put(new float[]{.1234567f, .2345678f, .3456789f, .2962966f});
        Texture2D weight = new Texture2D(new Image(Image.Format.RGBA32F, 1, 1, values, ColorSpace.Linear));
        weight.setKey(new TextureKey("old-high-precision-weight.hdr", false));
        Material material = new Material(assets, "Common/MatDefs/Terrain/PBRTerrain.j3md");
        material.setTexture("AlphaMap", weight);
        TerrainQuad terrain = new TerrainQuad("HDR weights", 17, 33, new float[33 * 33]);
        terrain.setMaterial(material);
        WorldContent live = new WorldContent("hdr-world", "hdr-object");
        live.attachChild(terrain);
        WorldSaveSnapshot snapshot = WorldSaveSnapshot.capture(live, "hdr-world");
        Texture captured = (Texture) ((TerrainQuad) ((WorldContent) snapshot.getSpatial()).getChild(0))
                .getMaterial().getParamValue("AlphaMap");
        check(captured.getKey() == null, "Higher precision weights still reference an external mutable asset");
        ImageRaster.create(weight.getImage()).setPixel(0, 0, ColorRGBA.Red);
        snapshot.writeImages(root);
        new com.jme3.export.binary.BinaryExporter().save(snapshot.getSpatial(), root.resolve("hdr-content.j3o").toFile());
        WorldContent restored = WorldContent.load(assets, "hdr-content.j3o", "hdr-world", "hdr-object");
        Texture result = (Texture) ((TerrainQuad) restored.getChild(0)).getMaterial().getParamValue("AlphaMap");
        ColorRGBA pixel = ImageRaster.create(result.getImage()).getPixel(0, 0);
        check(result.getImage().getFormat() == Image.Format.RGBA32F && Math.abs(pixel.r - .1234567f) < .0000001f
                && Math.abs(pixel.g - .2345678f) < .0000001f, "Floating point weights were lost or quantized during save");
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
