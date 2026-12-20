package com.jme3.gde.core.assets;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.ModelKey;
import com.jme3.asset.TextureKey;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.gde.texturetools.GeneratedTextures;
import com.jme3.material.Material;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.Texture2D;
import com.jme3.texture.image.ColorSpace;
import com.jme3.util.BufferUtils;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/** Checks conversion preparation and both linked J3M and embedded J3O materials without a GPU. */
public final class ModelTextureMappingSmoke {
    public static void main(String[] args) {
        try {
            run(Path.of(args[0]));
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void run(Path work) throws Exception {
        // The standalone versioning interceptor resolves this on the first file refresh.
        if (System.getProperty("netbeans.user") == null) {
            System.setProperty("netbeans.user", Files.createTempDirectory(work, "mapping-user-").toRealPath().toString());
        }
        Path root = Files.createTempDirectory(work, "model-mapping-").toAbsolutePath();
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xffff0000);
        ImageIO.write(image, "png", root.resolve("color.png").toFile());
        FileUtil.refreshFor(root.toFile());
        ProjectAssetManager manager = new ProjectAssetManager(FileUtil.toFileObject(root.toFile()));
        verifyNormalVariance(root, manager);
        DesktopAssetManager runtimePolicy = manager;
        require(runtimePolicy.isUseGeneratedTextures(), "Generated textures must default on in both loaders");
        TextureKey key = new TextureKey("color.png", true);
        key.setGenerateMips(true);
        key.setAnisotropy(4);
        Texture original = manager.loadTexture(key);
        require(!original.getImage().getFormat().isCompressed(), "Source should initially load PNG");
        Material material = new Material(manager, "Common/MatDefs/Misc/Unshaded.j3md");
        material.setTexture("ColorMap", original);
        Geometry geometry = new Geometry("model", new Box(1, 1, 1));
        geometry.setMaterial(material);
        Node model = new Node("root");
        model.attachChild(geometry);
        verifyStagedFailure(model, manager);
        ModelTexturePreparation.prepare(model, manager);
        GeneratedTextures store = new GeneratedTextures(root);
        Path output = store.resolve("color.png");
        require(output != null, "Conversion did not generate texture");
        Texture mapped = manager.loadTexture(key);
        require(mapped.getImage().getFormat().isCompressed(), "DDS variant was not loaded");
        require(mapped.getKey().equals(key), "Logical key or texture flags changed");
        require(mapped.getAnisotropicFilter() == 4, "Anisotropy lost");
        BinaryExporter.getInstance().save(model, root.resolve("model.j3o").toFile());
        FileUtil.refreshFor(root.toFile());
        Node restored = (Node) manager.loadModel("model.j3o");
        Texture embedded = ((Geometry) restored.getChild(0)).getMaterial().getTextureParam("ColorMap").getTextureValue();
        require(embedded.getImage().getFormat().isCompressed(), "Embedded J3O material bypassed mapping");
        require(embedded.getKey().getName().equals("color.png"), "J3O persisted a physical DDS key");
        ModelKey modelKey = new ModelKey("model.j3o");
        require(manager.getFromCache(modelKey) != null, "Model cache fixture is missing");
        manager.setUseGeneratedTextures(true);
        require(manager.getFromCache(modelKey) == null, "Repeated SDK selection must refresh model caches");
        Files.writeString(root.resolve("external.j3m"), "Material test : Common/MatDefs/Misc/Unshaded.j3md {\n"
                + "MaterialParameters {\nColorMap : color.png\n}\n}\n");
        Texture external = manager.loadMaterial("external.j3m").getTextureParam("ColorMap").getTextureValue();
        require(external.getImage().getFormat().isCompressed(), "External J3M bypassed mapping");
        runtimePolicy.setUseGeneratedTextures(false);
        require(!manager.isUseGeneratedTextures(), "SDK and runtime source-preview policies diverged");
        require(!manager.loadTexture(key).getImage().getFormat().isCompressed(), "Source preview switch failed");
        manager.setUseGeneratedTextures(true);
        require(runtimePolicy.isUseGeneratedTextures(), "SDK restore did not enable the runtime policy");
        require(manager.loadTexture(key).getImage().getFormat().isCompressed(), "DDS restore switch failed");
        Files.delete(output);
        require(!manager.loadTexture(key).getImage().getFormat().isCompressed(), "Missing DDS fallback failed");
        System.out.println("PASS conversion, logical key flags, external J3M, embedded J3O, switching and missing-output fallback");
        verifyEmbeddedGltf(root, manager, store);
    }

    private static void verifyEmbeddedGltf(Path root, ProjectAssetManager manager,
            GeneratedTextures store) throws Exception {
        byte[] pixels = new byte[]{
            1, 2, 3, 4,
            11, 12, 13, 14,
            21, 22, 23, 24,
            31, 32, 33, 34
        };
        BufferedImage unrelated = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        unrelated.setRGB(0, 0, 0xffabcdef);
        ImageIO.write(unrelated, "png", root.resolve("image0.png").toFile());
        byte[] unrelatedBytes = Files.readAllBytes(root.resolve("image0.png"));
        Node source = embeddedModel(manager, Image.Format.RGBA8, pixels);
        FileObject glb = file(root.resolve("Models/Embedded.glb"));
        ModelTexturePreparation.prepare(source, manager, glb);
        require(Arrays.equals(unrelatedBytes, Files.readAllBytes(root.resolve("image0.png"))),
                "Embedded extraction modified an unrelated root texture");
        Texture extracted = texture(source);
        TextureKey stableKey = (TextureKey) extracted.getKey();
        String stableName = stableKey.getName();
        require(stableName.startsWith("Models/Embedded.textures/image0-"), "Embedded key is not model-specific");
        require(stableName.endsWith(".png"), "Embedded source was not normalized to PNG");
        require(!stableKey.isFlipY(), "Extracted pixels would be flipped twice");
        require(stableKey.isGenerateMips() && stableKey.getAnisotropy() == 8, "TextureKey flags were lost");
        Path extractedFile = root.resolve(stableName);
        require(Files.isRegularFile(extractedFile), "Embedded PNG was not extracted");
        Path dds = store.resolve(stableName);
        require(dds != null, "Embedded PNG did not generate DDS");
        manager.setUseGeneratedTextures(false);
        Texture decoded = manager.loadTexture(stableKey);
        require(Arrays.equals(pixels, pixelBytes(decoded.getImage())), "Embedded pixel order changed");
        manager.setUseGeneratedTextures(true);
        BinaryExporter.getInstance().save(source, root.resolve("Models/Embedded.j3o").toFile());
        FileUtil.refreshFor(root.toFile());
        Node restored = (Node) manager.loadModel("Models/Embedded.j3o");
        Texture persisted = texture(restored);
        require(persisted.getKey().getName().equals(stableName), "J3O lost the stable embedded key");
        require(persisted.getImage().getFormat().isCompressed(), "Reloaded J3O did not use embedded DDS");
        System.out.println("PASS GLB extraction, pixel orientation, stable J3O key and DDS reload");

        var ddsTimestamp = Files.getLastModifiedTime(dds);
        Node repeated = embeddedModel(manager, Image.Format.RGBA8, pixels);
        ModelTexturePreparation.prepare(repeated, manager, glb);
        require(texture(repeated).getKey().getName().equals(stableName), "Equal content changed its stable key");
        require(Files.getLastModifiedTime(dds).equals(ddsTimestamp), "Fresh embedded DDS was rewritten");
        byte[] changedPixels = pixels.clone();
        changedPixels[0] = 99;
        byte[] originalExtractedBytes = Files.readAllBytes(extractedFile);
        Node changed = embeddedModel(manager, Image.Format.RGBA8, changedPixels);
        ModelTexturePreparation.prepare(changed, manager, glb);
        String changedName = texture(changed).getKey().getName();
        require(!changedName.equals(stableName), "Changed content reused the old hash key");
        require(Arrays.equals(originalExtractedBytes, Files.readAllBytes(extractedFile)),
                "Changed content overwrote the old extracted PNG");
        System.out.println("PASS embedded extraction reuse and non-overwriting content revisions");

        Node other = embeddedModel(manager, Image.Format.RGBA8, pixels);
        ModelTexturePreparation.prepare(other, manager, file(root.resolve("Models/Other.glb")));
        require(texture(other).getKey().getName().startsWith("Models/Other.textures/image0-"),
                "Two GLB files collided on image0.png");
        byte[] grayAlpha = new byte[]{0, 1, 63, 2, 127, 3, -1, 4};
        Node twoChannel = embeddedModel(manager, Image.Format.Luminance8Alpha8, grayAlpha);
        ModelTexturePreparation.prepare(twoChannel, manager, file(root.resolve("Models/Gray.glb")));
        TextureKey grayKey = (TextureKey) texture(twoChannel).getKey();
        manager.setUseGeneratedTextures(false);
        Texture grayDecoded = manager.loadTexture(grayKey);
        require(grayDecoded.getImage().getFormat() == Image.Format.Luminance8Alpha8,
                "Gray-alpha PNG changed channel layout");
        require(Arrays.equals(grayAlpha, pixelBytes(grayDecoded.getImage())), "Gray-alpha pixels changed");
        manager.setUseGeneratedTextures(true);
        require(store.resolve(grayKey.getName()) != null, "Gray-alpha embedded texture did not generate DDS");
        System.out.println("PASS model collision isolation and gray-alpha channel preservation");
        verifyRealGlb(root, manager, store, pixels);
    }

    private static void verifyStagedFailure(Node model, ProjectAssetManager manager) throws Exception {
        try {
            ModelTexturePreparation.prepareAlongsideMeshes(model, manager, null, message -> {
                throw new IllegalArgumentException("texture failure");
            }, true, () -> {
                // No mesh work needed to verify error propagation.
            });
            throw new AssertionError("Ignored texture failure");
        } catch (java.io.IOException expected) {
            if (!(expected.getCause() instanceof IllegalArgumentException)) {
                throw expected;
            }
        }
        var started = new java.util.concurrent.CountDownLatch(1);
        var cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        var meshError = new IllegalStateException("mesh failure");
        try {
            ModelTexturePreparation.prepareAlongsideMeshes(model, manager, null, message -> {
                started.countDown();
                try {
                    Thread.sleep(10_000);
                    throw new AssertionError("Texture task was not cancelled");
                } catch (InterruptedException expected) {
                    Thread.currentThread().interrupt();
                    cancelled.set(true);
                    throw new java.util.concurrent.CancellationException();
                }
            }, true, () -> {
                try {
                    require(started.await(10, java.util.concurrent.TimeUnit.SECONDS), "No texture overlap");
                } catch (InterruptedException unexpected) {
                    throw new AssertionError(unexpected);
                }
                throw meshError;
            });
            throw new AssertionError("Ignored mesh failure");
        } catch (IllegalStateException expected) {
            require(expected == meshError, "Mesh failure was masked");
        }
        require(cancelled.get(), "Did not wait for the cancelled encoder");
        System.out.println("MODEL_STAGED_FAILURE_PASS");
    }

    private static void verifyNormalVariance(Path root, ProjectAssetManager manager) throws Exception {
        String key = "unlabelled.png";
        var pixels = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                pixels.setRGB(x, y, x % 2 == 0 ? 0x1980cc : 0xe680cc);
            }
        }
        ImageIO.write(pixels, "png", root.resolve(key).toFile());
        FileUtil.refreshFor(root.toFile());
        var options = new ModelConversionOptions(false, ModelConversionOptions.Collision.MESH,
                false, 1, false, false, false, false, true);
        var store = new GeneratedTextures(root);
        for (boolean variance : new boolean[]{true, false, true}) {
            var geometry = new Geometry("normal", new Box(1, 1, 1));
            var material = new Material(manager, "Common/MatDefs/Light/PBRLighting.j3md");
            material.setTexture("NormalMap", manager.loadTexture(key));
            geometry.setMaterial(material);
            ModelConversionPreparation.prepareForExport(geometry, options.withNormalVariance(variance),
                    manager, manager, null);
            Path dds = store.resolve(key);
            require(dds != null && manager.loadTexture(key).getImage().hasNormalVariance() == variance,
                    "Model NormalMap conversion did not follow the checkbox");
        }
        Path cached = store.ensureNormalBc3(key, true, (image, output, levels) -> {
            throw new AssertionError("Valid normal cache must skip encoding");
        });
        byte[] damaged = Files.readAllBytes(cached);
        damaged[damaged.length - 1] ^= 1;
        Files.write(cached, damaged);
        require(store.resolve(key) == null, "Modified output must invalidate the cache");
        store.ensureNormalBc3(key, true, PortableModelDds::writeNormal);
        require(store.resolve(key) != null && !Arrays.equals(damaged, Files.readAllBytes(cached)),
                "Modified DDS must be regenerated");
        pixels.setRGB(0, 0, 0xff8080ff);
        ImageIO.write(pixels, "png", root.resolve(key).toFile());
        require(store.resolve(key) == null, "Modified source must invalidate the cache");
        store.ensureNormalBc3(key, true, PortableModelDds::writeNormal);
        require(store.resolve(key) != null, "Updated source must be registered");
        System.out.println("MODEL_NORMAL_VARIANCE_TOGGLE_PASS");
    }

    private static void verifyRealGlb(Path root, ProjectAssetManager manager,
            GeneratedTextures store, byte[] pixels) throws Exception {
        Path path = root.resolve("Models/Real.glb");
        writeRealGlb(path, pixels, false);
        FileUtil.refreshFor(path.toFile());
        Node loaded = (Node) manager.loadModel("Models/Real.glb");
        Texture imported = texture(loaded);
        require("image0.png".equals(imported.getName()), "GLB loader lost its stream name");
        if (imported.getKey() instanceof TextureKey key) {
            require(!key.isFlipY(), "Unexpected glTF default texture orientation");
        }
        require(Arrays.equals(pixels, pixelBytes(imported.getImage())), "Real GLB/Stb decode changed pixels");
        ModelTexturePreparation.prepare(loaded, manager, file(path));
        TextureKey stableKey = (TextureKey) texture(loaded).getKey();
        require(stableKey.getName().startsWith("Models/Real.textures/image0-"),
                "Real GLB texture was not extracted");
        require(store.resolve(stableKey.getName()) != null, "Real GLB texture did not generate DDS");
        BinaryExporter.getInstance().save(loaded, root.resolve("Models/Real.j3o").toFile());
        FileUtil.refreshFor(root.toFile());
        Node restored = (Node) manager.loadModel("Models/Real.j3o");
        require(texture(restored).getKey().getName().equals(stableKey.getName()),
                "Real GLB J3O lost its extracted key");
        require(texture(restored).getImage().getFormat().isCompressed(),
                "Real GLB J3O did not reload generated DDS");
        System.out.println("PASS real GLB container, Stb decode, extraction, DDS and J3O round trip");
        Path normal = root.resolve("Models/Normal.glb");
        byte[] opaque = pixels.clone();
        for (int i = 3; i < opaque.length; i += 4) {
            opaque[i] = (byte) 255;
        }
        writeRealGlb(normal, opaque, true);
        FileUtil.refreshFor(normal.toFile());
        var options = new ModelConversionOptions(false, ModelConversionOptions.Collision.MESH,
                false, 1, false, false, false, false, true);
        var prepared = ModelConversionPreparation.prepareForExport(manager.loadModel("Models/Normal.glb"),
                options, manager, manager, file(normal));
        BinaryExporter.getInstance().save(prepared, root.resolve("Models/Normal.j3o").toFile());
        FileUtil.refreshFor(root.toFile());
        Texture normalMap = texture((Node) manager.loadModel("Models/Normal.j3o"));
        require(normalMap.getImage().hasNormalVariance() && normalMap.getMinFilter().usesMipMapLevels(),
                "Embedded GLB normal lost variance or mip filtering");
        require(normalMap.getMinFilter() == Texture.MinFilter.Trilinear
                && normalMap.getMagFilter() == Texture.MagFilter.Bilinear, "Default sampler after J3O reload");
        Node source = (Node) manager.loadModel("Models/Normal.glb");
        for (var preset : ModelConversionOptions.TextureFiltering.values()) {
            var configured = options.withTextureFiltering(preset).withNormalVariance(true).withInstancing(null);
            var model = ModelConversionPreparation.prepareForExport(source, configured, manager, manager, file(normal));
            String exportPath = "Models/" + preset.name() + ".j3o";
            BinaryExporter.getInstance().save(model, root.resolve(exportPath).toFile());
            FileUtil.refreshFor(root.resolve(exportPath).toFile());
            Texture actual = texture((Node) manager.loadModel(exportPath));
            Texture.MinFilter expected = switch (preset) {
                case NEAREST, SOURCE -> Texture.MinFilter.NearestNoMipMaps;
                case BILINEAR -> Texture.MinFilter.BilinearNoMipMaps;
                default -> Texture.MinFilter.Trilinear;
            };
            require(actual.getMinFilter() == expected, preset.name() + " min " + actual.getMinFilter());
            require(actual.getMagFilter() == (expected == Texture.MinFilter.NearestNoMipMaps
                    ? Texture.MagFilter.Nearest : Texture.MagFilter.Bilinear), preset.name() + " mag");
            if (preset == ModelConversionOptions.TextureFiltering.ANISO_4
                    || preset == ModelConversionOptions.TextureFiltering.ANISO_8) {
                require(actual.getAnisotropicFilter() == (preset == ModelConversionOptions.TextureFiltering.ANISO_4
                        ? 4 : 8), "Anisotropy lost on reload");
            }
        }
        require(texture(source).getMagFilter() == Texture.MagFilter.Nearest, "Source sampler changed");
        System.out.println("MODEL_GLB_FILTERS_PASS");
        Path gltf = root.resolve("Models/External.gltf");
        FileUtil.refreshFor(gltf.getParent().toFile());
        Node externalSource = (Node) manager.loadModel("Models/External.gltf");
        require(texture(externalSource).getMinFilter() == Texture.MinFilter.NearestNoMipMaps
                && texture(externalSource).getMagFilter() == Texture.MagFilter.Nearest, "Expected nearest glTF input");
        // Match the drag-and-drop importer with its own conversion manager.
        var staged = new ProjectAssetManager(manager.getAssetFolder());
        var withLods = new ModelConversionOptions(false, ModelConversionOptions.Collision.MESH,
                true, 5, false, false, false, false, true);
        var externalModel = ModelConversionPreparation.prepareForExport(externalSource, withLods,
                staged, manager, file(gltf));
        require(texture(externalSource).getMagFilter() == Texture.MagFilter.Nearest, "Source sampler changed");
        Path exported = root.resolve("Models/External.j3o");
        BinaryExporter.getInstance().save(externalModel, exported.toFile());
        FileUtil.refreshFor(exported.toFile());
        Texture color = texture((Node) manager.loadModel("Models/External.j3o"));
        require(color.getMinFilter() == Texture.MinFilter.Trilinear
                && color.getMagFilter() == Texture.MagFilter.Bilinear, "glTF embedded material sampler lost");
        require(color.getImage().hasMipmaps(), "glTF embedded material needs mip levels");
        System.out.println("MODEL_GLTF_EMBEDDED_FILTER_PASS");
        System.out.println("MODEL_GLB_NORMAL_VARIANCE_PASS");
    }

    private static void writeRealGlb(Path path, byte[] pixels, boolean normal) throws Exception {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 4; i++) {
            int offset = i * 4;
            // The fixture contains RGBA8 bytes. BufferedImage takes packed ARGB.
            int argb = (pixels[offset + 3] & 0xff) << 24
                    | (pixels[offset] & 0xff) << 16
                    | (pixels[offset + 1] & 0xff) << 8
                    | pixels[offset + 2] & 0xff;
            image.setRGB(i % 2, i / 2, argb);
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        require(ImageIO.write(image, "png", png), "No PNG writer for real GLB test");
        byte[] pngBytes = png.toByteArray();
        ByteBuffer binary = ByteBuffer.allocate(44 + pngBytes.length).order(ByteOrder.LITTLE_ENDIAN);
        float[] positions = new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0};
        for (float position : positions) {
            binary.putFloat(position);
        }
        binary.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        binary.put(pngBytes);
        String json = """
                {"asset":{"version":"2.0"},
                "buffers":[{"byteLength":%d}],
                "bufferViews":[
                {"buffer":0,"byteOffset":0,"byteLength":36,"target":34962},
                {"buffer":0,"byteOffset":36,"byteLength":6,"target":34963},
                {"buffer":0,"byteOffset":44,"byteLength":%d}],
                "accessors":[
                {"bufferView":0,"componentType":5126,"count":3,"type":"VEC3","min":[0,0,0],"max":[1,1,0]},
                {"bufferView":1,"componentType":5123,"count":3,"type":"SCALAR"}],
                "images":[{"bufferView":2,"mimeType":"image/png"}],
                "samplers":[{"magFilter":9728,"minFilter":9728}],
                "textures":[{"source":0,"sampler":0}],
                "materials":[%s],
                "meshes":[{"primitives":[{"attributes":{"POSITION":0},"indices":1,"material":0}]}],
                "nodes":[{"mesh":0}],"scenes":[{"nodes":[0]}],"scene":0}
                """.formatted(binary.capacity(), pngBytes.length, normal ? "{\"normalTexture\":{\"index\":0}}"
                        : "{\"pbrMetallicRoughness\":{\"baseColorTexture\":{\"index\":0}}}");
        if (!normal) {
            Files.write(path.resolveSibling("External.bin"), binary.array());
            Files.write(path.resolveSibling("External.png"), pngBytes);
            Files.writeString(path.resolveSibling("External.gltf"), json
                    .replace("\"buffers\":[{", "\"buffers\":[{\"uri\":\"External.bin\",")
                    .replace("\"bufferView\":2,\"mimeType\":\"image/png\"", "\"uri\":\"External.png\""));
        }
        byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
        int jsonLength = (jsonBytes.length + 3) & ~3;
        int binaryLength = (binary.capacity() + 3) & ~3;
        ByteBuffer output = ByteBuffer.allocate(28 + jsonLength + binaryLength).order(ByteOrder.LITTLE_ENDIAN);
        output.putInt(0x46546c67).putInt(2).putInt(output.capacity());
        output.putInt(jsonLength).putInt(0x4e4f534a).put(jsonBytes);
        while (output.position() < 20 + jsonLength) {
            output.put((byte) 0x20);
        }
        output.putInt(binaryLength).putInt(0x004e4942).put(binary.array());
        while (output.hasRemaining()) {
            output.put((byte) 0);
        }
        Files.createDirectories(path.getParent());
        Files.write(path, output.array());
    }

    private static Node embeddedModel(ProjectAssetManager manager, Image.Format format, byte[] pixels) {
        ColorSpace colorSpace = format == Image.Format.RGB8 || format == Image.Format.RGBA8
                ? ColorSpace.sRGB : ColorSpace.Linear;
        Image image = new Image(format, 2, 2, BufferUtils.createByteBuffer(pixels), colorSpace);
        Texture2D texture = new Texture2D(image);
        TextureKey key = new TextureKey("image0.png", true);
        key.setGenerateMips(true);
        key.setAnisotropy(8);
        texture.setKey(key);
        Material material = new Material(manager, "Common/MatDefs/Misc/Unshaded.j3md");
        material.setTexture("ColorMap", texture);
        Geometry geometry = new Geometry("embedded", new Box(1, 1, 1));
        geometry.setMaterial(material);
        Node result = new Node("root");
        result.attachChild(geometry);
        return result;
    }

    private static Texture texture(Node model) {
        Texture[] result = new Texture[1];
        model.depthFirstTraversal(spatial -> {
            if (result[0] != null || !(spatial instanceof Geometry geometry) || geometry.getMaterial() == null) {
                return;
            }
            for (var parameter : geometry.getMaterial().getParams()) {
                if (parameter instanceof com.jme3.material.MatParamTexture textureParameter
                        && textureParameter.getTextureValue() != null) {
                    result[0] = textureParameter.getTextureValue();
                    return;
                }
            }
        });
        require(result[0] != null, "Model has no texture parameter");
        return result[0];
    }

    private static byte[] pixelBytes(Image image) {
        byte[] result = new byte[image.getWidth() * image.getHeight() * image.getFormat().getBitsPerPixel() / 8];
        ByteBuffer data = image.getData(0).duplicate();
        for (int i = 0; i < result.length; i++) {
            result[i] = data.get(i);
        }
        return result;
    }

    private static FileObject file(Path path) throws Exception {
        Files.createDirectories(path.getParent());
        if (!Files.exists(path)) {
            Files.write(path, new byte[]{0});
        }
        FileUtil.refreshFor(path.toFile());
        return FileUtil.toFileObject(FileUtil.normalizeFile(path.toFile()));
    }
}
