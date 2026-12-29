package com.jme3.gde.core.scene.lightmapper;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mobility;
import com.jme3.scene.Node;
import com.jme3.scene.VertexBuffer.Type;
import com.jme3.scene.shape.Quad;
import com.jme3.texture.Image;
import com.jme3.texture.Texture2D;
import com.jme3.texture.image.ColorSpace;
import com.jme3.util.BufferUtils;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/** Mixed UV layouts must not strip textures from another use of the same material. */
public final class RadiosityUvSmoke {
    public static void main(String[] args) throws Exception {
        var assets = new DesktopAssetManager(true);
        var pixels = BufferUtils.createByteBuffer(new byte[] {12, 20, 80, 0});
        var map = new Texture2D(new Image(Image.Format.RGBA8, 1, 1, pixels, ColorSpace.Linear));
        for (boolean pbr : new boolean[] {true, false}) {
            String name = pbr ? "PBRLighting" : "Lighting";
            String color = pbr ? "BaseColorMap" : "DiffuseMap";
            var material = new Material(assets, "Common/MatDefs/Light/" + name + ".j3md");
            material.setTexture(color, map);
            material.setTexture("NormalMap", map);
            if (pbr) {
                material.setTexture("EmissiveMap", map);
                material.setTexture("MetallicRoughnessMap", map);
                material.setColor("BaseColor", new ColorRGBA(.8f, .7f, .3f, 1));
            }
            var root = new Node("Mixed");
            root.setMobility(Mobility.Static);
            var missing = new Geometry("null_0", new Quad(1, 1));
            missing.getMesh().clearBuffer(Type.TexCoord);
            missing.setMaterial(material);
            root.attachChild(missing);
            var textured = new Geometry("null_0", new Quad(1, 1));
            textured.setLocalTranslation(2, 0, 0);
            textured.setMaterial(material);
            root.attachChild(textured);
            var scene = new BakeScene(root, BakeSettings.defaults());
            if (scene.receivers.size() != 2 || scene.missingMaterialUvs.size() != 1) {
                throw new AssertionError("Incorrect receiver or warning count");
            }
            var bytes = new ByteArrayOutputStream();
            scene.write(bytes, line -> {});
            scene.validate(root);
            for (var r : scene.receivers) {
                if (r.mesh.getBuffer(Type.TexCoord2) == null) {
                    throw new AssertionError("Missing generated UV2");
                }
                if (r.stamp.target() == missing) {
                    if (Arrays.stream(r.maps).anyMatch(i -> i >= 0) || r.mesh.getBuffer(Type.TexCoord) != null) {
                        throw new AssertionError("Missing UV0 must use constant material terms");
                    }
                } else if (r.maps[0] < 0 || r.maps[1] < 0 || r.mesh.getBuffer(Type.Tangent) == null) {
                    throw new AssertionError("Lost texture input on the mapped mesh");
                }
            }
            if (missing.getMesh().getBuffer(Type.TexCoord2) != null || missing.getMaterial() != material
                    || material.getParamValue(color) != map || material.getParamValue("NormalMap") != map) {
                throw new AssertionError("Bake snapshot modified the source");
            }
            // A textureless copy should export exactly the same worker input.
            var plain = material.clone();
            plain.clearParam(color);
            plain.clearParam("NormalMap");
            if (pbr) {
                plain.clearParam("EmissiveMap");
                plain.clearParam("MetallicRoughnessMap");
            }
            missing.setMaterial(plain);
            var reference = new BakeScene(root, BakeSettings.defaults());
            var expected = new ByteArrayOutputStream();
            reference.write(expected, line -> {});
            if (!reference.missingMaterialUvs.isEmpty() || !Arrays.equals(bytes.toByteArray(), expected.toByteArray())) {
                throw new AssertionError("Unmapped receiver differs from its constant-only material");
            }
        }
        System.out.println("MISSING_UV0_PASS");
    }
}
