package com.jme3.gde.core.scene.lightmapper;

import com.jme3.environment.gi.ProbeLightmapControl;
import com.jme3.gde.core.assets.LightmapUvGenerator;
import com.jme3.light.*;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.*;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.*;
import com.jme3.scene.VertexBuffer.Type;
import com.jme3.terrain.geomipmap.TerrainPatch;
import com.jme3.texture.*;
import com.jme3.texture.image.ImageRaster;

import com.jme3.util.BufferUtils;
import gr.zdimensions.jsquish.Squish;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.function.Consumer;

/** Freeze the scene on its owning thread. Only private copies reach the worker. */
final class BakeScene {
    record Stamp(Geometry target, Mesh source, Material material, long revision,
            Transform transform, ProbeLightmapControl binding, RenderQueue.ShadowMode shadow) {
        static Stamp of(Geometry g) {
            long revision = g.getMaterial().getContentRevision();
            for (VertexBuffer buffer : g.getMesh().getBufferList()) {
                if (g instanceof TerrainPatch && buffer.getBufferType() == Type.Index) {
                    continue;
                }
                revision = revision * 31 + buffer.getDataRevision();
            }
            for (var override : g.getWorldMatParamOverrides()) {
                if (!override.getName().startsWith("Gi")) {
                    revision = revision * 31 + Objects.hash(override.getName(), override.getValue(), override.isEnabled());
                }
            }
            for (var param : g.getMaterial().getParams()) {
                if (param.getValue() instanceof Texture t && t.getImage() != null) {
                    revision = revision * 31 + t.getImage().getContentRevision();
                }
            }
            return new Stamp(g, g.getMesh(), g.getMaterial(), revision, g.getWorldTransform().clone(),
                    g.getControl(ProbeLightmapControl.class), g.getShadowMode());
        }
    }

    static final class Receiver {
        final Stamp stamp;
        final Integer resolutionBefore;
        final Material material;
        final int[] maps = new int[5];
        final int gridSize;
        final boolean layered;
        Mesh mesh;
        int size;
        boolean remapped;

        Receiver(Geometry g) {
            stamp = Stamp.of(g);
            resolutionBefore = g.getUserData(LightmapUvGenerator.RESOLUTION_KEY);
            material = g.getMaterial().clone();
            for (var override : g.getWorldMatParamOverrides()) {
                var declaration = material.getMaterialDef().getMaterialParam(override.getName());
                if (!override.isEnabled() || declaration == null || declaration.getVarType() != override.getVarType()
                        || override.getName().startsWith("Gi")) {
                    continue;
                }
                if (override.getValue() == null) {
                    material.clearParam(override.getName());
                } else {
                    material.setParam(override.getName(), override.getVarType(), override.getValue());
                }
            }
            mesh = g.getMesh().deepClone();
            gridSize = g instanceof TerrainPatch patch ? patch.getSize() : 0;
            layered = gridSize > 0 && TerrainSurface.layered(g);
            if (g instanceof TerrainPatch patch) {
                TerrainSurface.fullDetail(patch, mesh);
            }
        }

        // Take the current strip at commit time, even when the viewer changed LOD mid-bake.
        Mesh displayMesh() {
            if (gridSize == 0) {
                return mesh;
            }
            Mesh live = stamp.source().clone();
            live.clearBuffer(Type.TexCoord2);
            live.setBuffer(mesh.getBuffer(Type.TexCoord2).clone());
            return live;
        }

        void prepare(BakeSettings settings) throws IOException {
            if (gridSize > 0) {
                if (layered && maps[0] < 0) {
                    throw new IOException("Capture the terrain material before export.");
                }
                prepareGrid(settings);
                return;
            }
            size = settings.resolution();
            // Respect layouts that xatlas enlarged to keep the requested chart margins.
            if (!settings.regenerateUv() && resolutionBefore != null && resolutionBefore >= size
                    && resolutionBefore <= 4096 && Integer.bitCount(resolutionBefore) == 1) {
                size = resolutionBefore;
            }
            if (maps[1] >= 0 && mesh.getBuffer(Type.Tangent) == null && mesh.getBuffer(Type.TexCoord) != null) {
                com.jme3.util.mikktspace.MikktspaceTangentGenerator.generate(mesh);
                if (mesh.getBuffer(Type.Tangent) == null) {
                    throw new IOException("Cannot generate tangents for NormalMap on " + stamp.target().getName());
                }
                remapped = true;
            }
            if (settings.regenerateUv() || mesh.getBuffer(Type.TexCoord2) == null) {
                var layout = LightmapUvGenerator.generateForBake(mesh,
                        new LightmapUvGenerator.Settings(size, 4, 2), Math.max(size, 2048));
                mesh = layout.mesh();
                size = layout.resolution();
                remapped = true;
            }
        }

        void prepareGrid(BakeSettings settings) {
            if (remapped) {
                return;
            }
            size = settings.resolution();
            if (!settings.regenerateUv() && resolutionBefore != null && resolutionBefore > size
                    && resolutionBefore <= 4096 && Integer.bitCount(resolutionBefore) == 1) {
                size = resolutionBefore;
            }
            TerrainSurface.unwrap(mesh, gridSize, size);
            remapped = true;
        }

        float number(String key, float fallback) {
            var param = material.getParam(key);
            return param != null && param.getValue() instanceof Number number ? number.floatValue() : fallback;
        }

        ColorRGBA color(String key, ColorRGBA fallback) {
            var param = material.getParam(key);
            return param != null && param.getValue() instanceof ColorRGBA color ? color : fallback;
        }

        private FloatBuffer buffer(Type type, int components, boolean required) throws IOException {
            var data = mesh.getBuffer(type);
            if (data == null && !required) {
                return null;
            }
            if (data == null || data.getNumComponents() != components || data.getStride() != 0
                    || !(data.getDataReadOnly() instanceof FloatBuffer f)) {
                throw new IOException(stamp.target().getName() + " needs float" + components + " " + type);
            }
            return f;
        }

        void write(Binary out) throws IOException {
            out.integer(size);
            var base = color("BaseColor", color("Diffuse", ColorRGBA.White));
            if (layered || ("Common/MatDefs/Light/Lighting.j3md".equals(material.getMaterialDef().getAssetName())
                    && !Boolean.TRUE.equals(material.getParamValue("UseMaterialColors")))) {
                base = ColorRGBA.White;
            }
            out.color(base);
            var glow = color("Emissive", maps[2] < 0 ? ColorRGBA.Black : ColorRGBA.White);
            float power = number("EmissivePower", 3);
            float intensity = number("EmissiveIntensity", 2) * FastMath.pow(Math.max(0, glow.a), power);
            out.floats(glow.r * intensity, glow.g * intensity, glow.b * intensity,
                    layered ? 0 : number("Metallic", 0), number("Roughness", 1), number("AlphaDiscardThreshold", 0),
                    layered ? 1 : number("NormalScale", 1), layered ? 1 : number("NormalType", -1), power);
            for (int map : maps) {
                out.integer(map);
            }
            var positions = buffer(Type.Position, 3, true);
            var normals = buffer(Type.Normal, 3, true);
            var tangents = buffer(Type.Tangent, 4, false);
            var uv = buffer(Type.TexCoord, 2, Arrays.stream(maps).anyMatch(i -> i >= 0));
            var uv2 = buffer(Type.TexCoord2, 2, true);
            var indices = mesh.getIndicesAsList();
            out.integer(mesh.getVertexCount());
            out.integer(indices.size());
            var world = stamp.transform();
            var scale = world.getScale();
            float parity = Math.signum(scale.x * scale.y * scale.z);
            if (parity == 0) {
                throw new IOException("Zero world scale on " + stamp.target().getName());
            }
            Vector3f v = new Vector3f();
            for (int i = 0; i < mesh.getVertexCount(); i++) {
                BufferUtils.populateFromBuffer(v, positions, i);
                out.vector(world.transformVector(v, v));
                BufferUtils.populateFromBuffer(v, normals, i);
                world.getRotation().multLocal(v.divideLocal(scale)).normalizeLocal();
                out.vector(v);
                if (tangents == null) {
                    out.floats(0, 0, 0, 1);
                } else {
                    v.set(tangents.get(i * 4), tangents.get(i * 4 + 1), tangents.get(i * 4 + 2));
                    out.vector(world.getRotation().multLocal(v.multLocal(scale)).normalizeLocal());
                    out.floating(tangents.get(i * 4 + 3) * parity);
                }
                float u = uv2.get(i * 2);
                float t = uv2.get(i * 2 + 1);
                if (u < 0 || u > 1 || t < 0 || t > 1) {
                    throw new IOException("UV2 outside [0,1]. Enable Regenerate UV2.");
                }
                if (layered) {
                    out.floats((i % gridSize) / (gridSize - 1f), (i / gridSize) / (gridSize - 1f), u, t);
                } else {
                    out.floats(uv == null ? 0 : uv.get(i * 2), uv == null ? 0 : uv.get(i * 2 + 1), u, t);
                }
            }
            for (int i = 0; i < indices.size(); i += 3) {
                out.integer(indices.get(i));
                out.integer(indices.get(i + (parity > 0 ? 1 : 2)));
                out.integer(indices.get(i + (parity > 0 ? 2 : 1)));
            }
        }
    }

    private record Lamp(int type, Vector3f position, Vector3f direction, ColorRGBA color,
            float range, float inner, float outer, boolean castShadow) {
    }

    private record Illumination(List<Lamp> lights, List<Vector3f> sky, List<DirectionalLight> direct) {
    }

    private static Illumination lighting(Spatial root, BakeSettings s) {
        var lamps = new ArrayList<Lamp>();
        var direct = new ArrayList<DirectionalLight>();
        var sky = new Vector3f[9];
        Arrays.setAll(sky, i -> new Vector3f());
        Set<Light> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        root.depthFirstTraversal(node -> {
            for (Light light : node.getLocalLightList()) {
                if (!light.isEnabled() || !seen.add(light) || light.getMobility() != Mobility.Static) {
                    continue;
                }
                var c = light.getEffectiveColor(null);
                if (light instanceof DirectionalLight l && s.sun()) {
                    lamps.add(new Lamp(0, Vector3f.ZERO, l.getDirection().normalize(), c, 0, 0, 0, l.isCastShadow()));
                    if (l.isCastShadow() && s.direct()) {
                        direct.add(l);
                    }
                } else if (light instanceof PointLight l && s.point()) {
                    lamps.add(new Lamp(1, l.getPosition().clone(), Vector3f.ZERO, c, l.getRadius(), 0, 0, l.isCastShadow()));
                } else if (light instanceof SpotLight l && s.spot()) {
                    lamps.add(new Lamp(2, l.getPosition().clone(), l.getDirection().normalize(), c, l.getSpotRange(),
                            FastMath.cos(l.getSpotInnerAngle()), FastMath.cos(l.getSpotOuterAngle()), l.isCastShadow()));
                } else if (light instanceof EnvironmentLight env && s.sky() && env.isDiffuseEnabled() && env.getShCoeffs() != null) {
                    // JME stores the cosine-convolved polynomial E/pi. Undo its band factors for transport.
                    for (int i = 0; i < 9; i++) {
                        float factor = i == 0 ? 1 : i < 4 ? 1.5f : 4;
                        sky[i].addLocal(env.getShCoeffs()[i].mult(factor * env.getIntensity()));
                    }
                } else if (light instanceof AmbientLight && s.sky()) {
                    sky[0].addLocal(c.r, c.g, c.b);
                }
            }
        });
        if (sky[0].lengthSquared() == 0 && s.sky()) {
            sky[0].set(s.fallbackSky(), s.fallbackSky(), s.fallbackSky());
        }
        return new Illumination(lamps, Arrays.asList(sky), direct);
    }

    final InstanceReceivers instances = new InstanceReceivers();

    private List<Geometry> collect(Spatial root) {
        List<Geometry> result = new ArrayList<>();
        root.depthFirstTraversal(node -> instances.visit(node, g -> {
            if (g.getMobility() != Mobility.Static
                    || g instanceof com.jme3.effect.ParticleEmitter || g.getQueueBucket() == RenderQueue.Bucket.Sky
                    || g.getCullHint() == Spatial.CullHint.Always || g.getMesh() == null
                    || (g.getMesh().getMode() != Mesh.Mode.Triangles && !(g instanceof TerrainPatch))
                    || g.getMesh().getTriangleCount() == 0
                    || g.getMesh().getBuffer(Type.Normal) == null || LightmapUvGenerator.isDeformable(g)) {
                return;
            }
            Material mat = g.getMaterial();
            if (mat == null || mat.getMaterialDef().getMaterialParam("GiStaticLightmap") == null
                    || mat.getMaterialDef().getMaterialParam("GiLightmapAtlasInset") == null
                    || mat.getAdditionalRenderState().getBlendMode() != RenderState.BlendMode.Off
                    || mat.getMaterialDef().getName().toLowerCase(Locale.ROOT).matches(".*(fur|foliage|wind|grass|water).*")
                    || mat.getParam("WindStrength") != null || mat.getParam("MorphWeights") != null) {
                return;
            }
            result.add(g);
        }));
        return result;
    }

    final List<Receiver> receivers = new ArrayList<>();
    final List<String> missingMaterialUvs = new ArrayList<>();
    final BakeSettings settings;
    private final Illumination illumination;
    private final List<Texture> images = new ArrayList<>();

    BakeScene(Spatial root, BakeSettings settings) {
        this.settings = settings;
        root.updateGeometricState();
        illumination = lighting(root, settings);
        Map<Texture, Integer> textureIds = new IdentityHashMap<>();
        for (Geometry g : collect(root)) {
            instances.request(g);
            Receiver r = new Receiver(g);
            if (r.layered) {
                Arrays.fill(r.maps, -1);
                receivers.add(r);
                continue;
            }
            // UV2 unwraps the lightmap, not the original material. Without UV0,
            // keep this receiver and its constant material terms, but never
            // sample every texture at (0,0) or generate tangents from UV2.
            boolean hasUv = r.mesh.getBuffer(Type.TexCoord) != null;
            boolean missingUv = false;
            String[] keys = {"BaseColorMap", "NormalMap", "EmissiveMap", "MetallicRoughnessMap", "MetallicMap"};
            for (int i = 0; i < keys.length; i++) {
                var param = r.material.getParam(keys[i]);
                if (i == 0 && param == null) {
                    param = r.material.getParam("DiffuseMap");
                }
                if (!hasUv || param == null) {
                    missingUv |= param != null;
                    r.maps[i] = -1;
                    continue;
                }
                r.maps[i] = textureIds.computeIfAbsent((Texture) param.getValue(), tex -> {
                    Texture snapshot = tex.clone();
                    if (tex.getImage() != null) {
                        Image original = tex.getImage();
                        var planes = new ArrayList<ByteBuffer>();
                        for (ByteBuffer plane : original.getData()) {
                            planes.add(plane == null ? null : plane.duplicate().order(plane.order()));
                        }
                        snapshot.setImage(new Image(original.getFormat(), original.getWidth(), original.getHeight(),
                                original.getDepth(), planes, original.getMipMapSizes(), original.getColorSpace()));
                    }
                    images.add(snapshot);
                    return images.size() - 1;
                });
            }
            receivers.add(r);
            if (missingUv) {
                missingMaterialUvs.add("#" + receivers.size() + " " + g.getName());
            }
        }
        if (receivers.isEmpty()) {
            throw new IllegalArgumentException("No static rigid Lightmap receivers with normals.");
        }
        if (settings.direct() && illumination.direct().isEmpty()) {
            throw new IllegalArgumentException("Bake direct requires a static directional light with Cast Shadow.");
        }
    }

    void addSurface(Receiver r, TerrainSurface.Capture capture) {
        r.prepareGrid(settings);
        r.maps[0] = images.size();
        images.add(capture.diffuse());
        if (capture.normal() != null) {
            r.maps[1] = images.size();
            images.add(capture.normals(r));
        }
    }

    List<DirectionalLight> directLights() {
        return illumination.direct();
    }

    void validate(Spatial root) {
        root.updateGeometricState();
        var current = collect(root);
        if (!illumination.equals(lighting(root, settings)) || current.size() != receivers.size()) {
            throw new IllegalStateException("Scene changed during bake.");
        }
        for (int i = 0; i < current.size(); i++) {
            if (!receivers.get(i).stamp.equals(Stamp.of(current.get(i)))) {
                throw new IllegalStateException("Receiver changed during bake. No Lightmaps applied.");
            }
        }
    }

    void write(OutputStream stream, Consumer<String> report) throws IOException {
        Binary out = new Binary(stream);
        out.integer(0x52414433);
        out.integer(settings.flags());
        out.integer(settings.hemisphere());
        out.integer(settings.bounces());
        out.integer(settings.interpolation());
        out.integer(settings.rays());
        out.floats(settings.threshold(), settings.near(), settings.far());
        for (Vector3f coefficient : illumination.sky()) {
            out.vector(coefficient);
        }
        out.integer(images.size());
        int n = 0;
        for (Texture texture : images) {
            report.accept("Texture " + ++n + "/" + images.size());
            Image image = decoded(texture.getImage());
            int width = image.getWidth();
            int height = image.getHeight();
            out.integer(width);
            out.integer(height);
            out.integer((texture.getWrap(Texture.WrapAxis.S) == Texture.WrapMode.Repeat ? 1 : 0)
                    | (texture.getWrap(Texture.WrapAxis.T) == Texture.WrapMode.Repeat ? 2 : 0));
            ImageRaster pixels = ImageRaster.create(image, 0, 0, true);
            ColorRGBA color = new ColorRGBA();
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    out.color(pixels.getPixel(x, y, color));
                }
            }
        }
        out.integer(illumination.lights().size());
        for (Lamp l : illumination.lights()) {
            out.integer(l.type());
            out.vector(l.position());
            out.vector(l.direction());
            out.floats(l.color().r, l.color().g, l.color().b, l.range(), l.inner(), l.outer());
            out.integer(l.castShadow() ? 1 : 0);
        }
        out.integer(receivers.size());
        n = 0;
        Map<Mesh, Receiver> layouts = new IdentityHashMap<>();
        for (Receiver receiver : receivers) {
            report.accept("UV2 Geometry " + ++n + "/" + receivers.size());
            Receiver first = instances.contains(receiver.stamp.target())
                    ? layouts.putIfAbsent(receiver.stamp.source(), receiver) : null;
            if (first == null) {
                receiver.prepare(settings);
            } else {
                receiver.mesh = first.mesh;
                receiver.size = first.size;
                receiver.remapped = first.remapped;
            }
            receiver.write(out);
        }
        out.flush();
    }

    private static Image decoded(Image image) throws IOException {
        if (image == null || image.getData().isEmpty() || image.getData(0) == null) {
            throw new IOException("Missing CPU texture data. Load the source texture before baking.");
        }
        if (!image.getFormat().isCompressed()) {
            return image;
        }
        var format = switch (image.getFormat()) {
            case DXT1, DXT1A -> Squish.CompressionType.DXT1;
            case DXT3 -> Squish.CompressionType.DXT3;
            case DXT5 -> Squish.CompressionType.DXT5;
            default -> throw new IOException("Unsupported compressed map " + image.getFormat());
        };
        var src = image.getData(0).duplicate();
        src.rewind();
        byte[] blocks = new byte[image.getMipMapSizes() == null ? src.remaining() : image.getMipMapSizes()[0]];
        src.get(blocks);
        byte[] rgba = Squish.decompressImage(null, image.getWidth(), image.getHeight(), blocks, format);
        return new Image(Image.Format.RGBA8, image.getWidth(), image.getHeight(),
                ByteBuffer.wrap(rgba), image.getColorSpace());
    }

    private static final class Binary {
        final OutputStream stream;
        final ByteBuffer buffer = ByteBuffer.allocate(131072).order(ByteOrder.LITTLE_ENDIAN);

        Binary(OutputStream stream) {
            this.stream = stream;
        }

        void flush() throws IOException {
            stream.write(buffer.array(), 0, buffer.position());
            buffer.clear();
        }

        void integer(int value) throws IOException {
            if (!buffer.hasRemaining()) {
                flush();
            }
            buffer.putInt(value);
        }

        void floating(float value) throws IOException {
            if (!Float.isFinite(value)) {
                throw new IOException("Invalid floating-point data in bake snapshot.");
            }
            integer(Float.floatToRawIntBits(value));
        }

        void floats(float... values) throws IOException {
            for (float value : values) {
                floating(value);
            }
        }

        void vector(Vector3f v) throws IOException {
            floats(v.x, v.y, v.z);
        }

        void color(ColorRGBA c) throws IOException {
            floating(c.r);
            floating(c.g);
            floating(c.b);
            floating(c.a);
        }
    }
}
