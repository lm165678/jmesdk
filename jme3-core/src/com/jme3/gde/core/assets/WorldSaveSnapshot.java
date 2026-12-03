package com.jme3.gde.core.assets;

import com.jme3.asset.TextureKey;
import com.jme3.material.MatParam;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.scene.Geometry;
import com.jme3.scene.Spatial;
import com.jme3.scene.world.WorldContent;
import com.jme3.scene.world.WorldNode;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.image.ImageRaster;
import com.jme3.util.BufferUtils;
import com.jme3.util.clone.Cloner;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;

/**
 * Detached world save payload. Meshes and mutable material values are copied on
 * the scene thread; eight-bit terrain weights get immutable, private PNG keys.
 * Other weight formats are stored inline losslessly. Existing
 * keyed model/color/normal/lightmap assets retain their references. No source
 * material or image is modified during capture or worker IO.
 * <pre>{@code
 * // 第一步：场景线程复制可编辑内容，之后只把快照交给工作线程。
 * WorldSaveSnapshot snapshot = WorldSaveSnapshot.capture(content, worldId);
 * // 第二步：工作线程先写新权重图，再提交 WorldFileStore，最后发布世界入口。
 * snapshot.writeImages(assetRoot);
 * // 第三步：入口保存成功后回场景线程更新仍使用的原纹理 key。
 * snapshot.publishKeys();
 * // 保存期间的新笔刷修改仍在原图像上，必须保留新的 dirty 状态再次保存。
 * }</pre>
 */
public final class WorldSaveSnapshot {
    private Spatial spatial;
    long reservation;
    private final List<WeightImage> weights = new ArrayList<>();

    private WorldSaveSnapshot(Spatial spatial) {
        this.spatial = spatial;
    }

    public Spatial getSpatial() {
        return spatial;
    }

    public static WorldSaveSnapshot capture(Spatial source, String worldId) {
        return capture(source, worldId, null);
    }

    /**
     * Uses the entry's reserved data directory for editable private images.
     * 第一步：世界会话传入相对入口键（例如 Worlds/Test.j3o）；第二步：按类示例
     * 写快照、提交并发布。省略入口键的兼容重载使用 terrain-alpha 独立命名空间。
     * @param entryKey project-relative world entry, or null for the standalone namespace
     */
    public static WorldSaveSnapshot capture(Spatial source, String worldId, String entryKey) {
        if (entryKey != null) {
            new com.jme3.scene.world.WorldObject("snapshot", entryKey, 0, 0, 0, 0);
        }
        Cloner graph = new Cloner() {
            @Override
            public <T> T clone(T object, boolean useFunctions) {
                if (object instanceof Spatial spatial && !isCloned(object)) {
                    if (source instanceof WorldNode world && world.isRuntimeChild(spatial)) {
                        throw new IllegalStateException("WORLD_REFERENCE: Runtime containers cannot be persisted by reference");
                    }
                    for (Spatial owner = spatial; owner != null && owner != source; owner = owner.getParent()) {
                        if (owner instanceof WorldContent || owner instanceof WorldNode) {
                            throw new IllegalStateException("WORLD_REFERENCE: Cross-object Spatial references must use WorldObjectRef IDs");
                        }
                    }
                }
                return super.clone(object, useFunctions);
            }
        };
        graph.setClonedValue(source.getParent(), null);
        WorldSaveSnapshot snapshot = new WorldSaveSnapshot(graph.clone(source));
        snapshot.spatial.setLocalTransform(snapshot.spatial.getLocalTransform());
        String namespace = UUID.nameUUIDFromBytes(worldId.getBytes(StandardCharsets.UTF_8)).toString();
        String generation = UUID.randomUUID().toString();
        String directory = entryKey == null ? "Textures/terrain-alpha/" + namespace + "/snapshots/" + generation
                : entryKey + ".world-data/terrain-weights/" + generation;
        Set<Material> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        IdentityHashMap<Texture, Texture> copied = new IdentityHashMap<>();
        Cloner values = new Cloner();
        snapshot.spatial.depthFirstTraversal(child -> {
            if (!(child instanceof Geometry geometry)) {
                return;
            }
            Material material = geometry.getMaterial();
            if (material == null || !visited.add(material)) {
                return;
            }
            String definition = material.getMaterialDef().getAssetName();
            boolean terrain = definition != null && (definition.endsWith("/PBRTerrain.j3md")
                    || definition.endsWith("/AdvancedPBRTerrain.j3md") || definition.endsWith("/TerrainLighting.j3md"));
            for (MatParam parameter : new ArrayList<>(material.getParams())) {
                Object value = parameter.getValue();
                if (value instanceof Texture texture) {
                    boolean weight = terrain && (parameter.getName().equals("AlphaMap")
                            || parameter.getName().equals("AlphaMap_1") || parameter.getName().equals("AlphaMap_2"));
                    Image image = texture.getImage();
                    if (image == null || (!weight && texture.getKey() != null)) {
                        continue;
                    }
                    Texture replacement = copied.get(texture);
                    if (replacement == null) {
                        replacement = texture.clone();
                        replacement.setImage(copyImage(image));
                        if (weight && rgba8(image.getFormat())) {
                            String key = directory + "/" + snapshot.weights.size() + ".png";
                            replacement.setKey(new TextureKey(key, false));
                            snapshot.weights.add(new WeightImage(texture, replacement, key));
                        } else if (weight) {
                            // Preserve higher precision weights inline; PNG would quantize their channels.
                            replacement.setKey(null);
                        }
                        copied.put(texture, replacement);
                    }
                    material.setTexture(parameter.getName(), replacement);
                } else if (value != null && (value.getClass().isArray()
                        || value.getClass().getPackageName().equals("com.jme3.math"))) {
                    parameter.setValue(values.clone(value));
                }
            }
        });
        return snapshot;
    }

    private static boolean rgba8(Image.Format format) {
        return format == Image.Format.RGBA8 || format == Image.Format.ABGR8
                || format == Image.Format.ARGB8 || format == Image.Format.BGRA8;
    }

    private static Image copyImage(Image source) {
        Image image = source.clone();
        for (int layer = 0; layer < source.getData().size(); layer++) {
            ByteBuffer data = source.getData(layer);
            if (data != null) {
                ByteBuffer view = data.duplicate();
                view.position(0);
                ByteBuffer copy = BufferUtils.createByteBuffer(view.remaining());
                copy.put(view);
                copy.flip();
                image.setData(layer, copy);
            }
        }
        return image;
    }

    /** Worker-only; writes new private images before the world entry transaction. */
    public void writeImages(Path assetRoot) throws IOException {
        Path root = assetRoot.toRealPath();
        for (WeightImage weight : weights) {
            Path target = root.resolve(weight.key).normalize();
            if (!target.startsWith(root) || Files.exists(target)) {
                throw new IOException("World weight snapshot already exists or escapes asset root");
            }
            for (Path parent = target; !parent.equals(root); parent = parent.getParent()) {
                if (Files.isSymbolicLink(parent)) {
                    throw new IOException("World weight snapshot cannot traverse symbolic links");
                }
            }
            Files.createDirectories(target.getParent());
            Image image = weight.snapshot.getImage();
            ImageRaster raster = ImageRaster.create(image);
            BufferedImage pixels = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
            ColorRGBA color = new ColorRGBA();
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    raster.getPixel(x, y, color);
                    pixels.setRGB(x, y, (byteValue(color.a) << 24) | (byteValue(color.r) << 16)
                            | (byteValue(color.g) << 8) | byteValue(color.b));
                }
            }
            try (java.io.OutputStream output = Files.newOutputStream(target, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                if (!ImageIO.write(pixels, "png", output)) {
                    throw new IOException("No PNG writer for world terrain weights");
                }
            }
        }
    }

    private static int byteValue(float value) {
        return Math.max(0, Math.min(255, Math.round(value * 255)));
    }

    /** Scene-thread publication after the entry has committed; never replaces live pixel data. */
    public void publishKeys() {
        for (WeightImage weight : weights) {
            Texture original = weight.original.get();
            if (original != null) {
                original.setKey(new TextureKey(weight.key, false));
            }
        }
    }


    /** Worker-only after serialization; retains only weak live texture/key publication records. */
    void releasePayload() {
        spatial = null;
        for (WeightImage weight : weights) {
            weight.snapshot = null;
        }
    }

    private static final class WeightImage {
        final java.lang.ref.WeakReference<Texture> original;
        Texture snapshot;
        final String key;

        WeightImage(Texture original, Texture snapshot, String key) {
            this.original = new java.lang.ref.WeakReference<>(original);
            this.snapshot = snapshot;
            this.key = key;
        }
    }
}
