package com.jme3.gde.core.scene.lightmapper;

import com.jme3.bounding.BoundingBox;
import com.jme3.material.RenderState;
import com.jme3.math.*;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.Renderer;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.VertexBuffer.Type;
import com.jme3.terrain.geomipmap.LODGeomap;
import com.jme3.terrain.geomipmap.TerrainPatch;
import com.jme3.texture.*;
import com.jme3.texture.image.ColorSpace;
import com.jme3.util.BufferUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Set;

/**
 * A terrain patch changes strip indices with the camera. Only the bake proxy
 * uses a triangle list. Its UV2 addresses the same grid at every runtime LOD.
 */
final class TerrainSurface {
    private static final Set<String> MATERIALS = Set.of(
            "Common/MatDefs/Terrain/Terrain.j3md",
            "Common/MatDefs/Terrain/HeightBasedTerrain.j3md",
            "Common/MatDefs/Terrain/TerrainLighting.j3md",
            "Common/MatDefs/Terrain/PBRTerrain.j3md",
            "Common/MatDefs/Terrain/AdvancedPBRTerrain.j3md");

    private TerrainSurface() {
    }

    static boolean layered(Geometry target) {
        return MATERIALS.contains(target.getMaterial().getMaterialDef().getAssetName());
    }

    static void fullDetail(TerrainPatch patch, Mesh mesh) {
        int side = patch.getSize();
        if (side < 2 || side * side != mesh.getVertexCount()) {
            throw new IllegalArgumentException("Invalid grid on " + patch.getName());
        }
        var grid = new LODGeomap(side, patch.getHeightMap());
        var strip = grid.writeIndexArrayLodDiff(1, false, false, false, false, patch.getTotalSize());
        int[] triangles = new int[6 * (side - 1) * (side - 1)];
        int count = 0;
        for (int i = 2; i < strip.size(); i++) {
            int a = strip.get(i - 2 + (i & 1));
            int b = strip.get(i - 1 - (i & 1));
            int c = strip.get(i);
            if (a == b || b == c || a == c) {
                continue;
            }
            if (count == triangles.length) {
                throw new IllegalArgumentException("Invalid terrain strip on " + patch.getName());
            }
            triangles[count++] = a;
            triangles[count++] = b;
            triangles[count++] = c;
        }
        if (count != triangles.length) {
            throw new IllegalArgumentException("Incomplete terrain strip on " + patch.getName());
        }
        mesh.clearBuffer(Type.Index);
        mesh.setMode(Mesh.Mode.Triangles);
        mesh.setBuffer(Type.Index, 3, triangles);
        mesh.updateBound();
    }

    static void unwrap(Mesh mesh, int side, int size) {
        float[] uv = new float[2 * side * side];
        float step = (size - 1f) / (size * (side - 1f));
        for (int i = 0; i < side * side; i++) {
            uv[2 * i] = .5f / size + i % side * step;
            uv[2 * i + 1] = .5f / size + i / side * step;
        }
        mesh.clearBuffer(Type.TexCoord2);
        mesh.setBuffer(Type.TexCoord2, 2, uv);
        // Terrain supplies tangent and binormal separately. Export the
        // handedness expected by the worker without changing the live mesh.
        var tangents = mesh.getBuffer(Type.Tangent);
        if (tangents != null && tangents.getNumComponents() == 3) {
            var t = mesh.getFloatBuffer(Type.Tangent);
            var b = mesh.getFloatBuffer(Type.Binormal);
            var n = mesh.getFloatBuffer(Type.Normal);
            var v = new Vector3f();
            var cross = new Vector3f();
            float[] result = new float[side * side * 4];
            for (int i = 0; i < side * side; i++) {
                BufferUtils.populateFromBuffer(v, t, i);
                result[4 * i] = v.x;
                result[4 * i + 1] = v.y;
                result[4 * i + 2] = v.z;
                BufferUtils.populateFromBuffer(cross, n, i);
                cross.crossLocal(v);
                if (b != null) {
                    BufferUtils.populateFromBuffer(v, b, i);
                }
                result[4 * i + 3] = b != null && cross.dot(v) < 0 ? -1 : 1;
            }
            mesh.clearBuffer(Type.Tangent);
            mesh.setBuffer(Type.Tangent, 4, result);
        }
    }

    // Use the terrain materials' own layer, slope, triplanar and array logic.
    // These five specific GBuffer writers store linear diffuse response in
    // record 0.rgb and world shading normal in record 1.xyz. Other materials
    // can have arbitrary layouts and must not be interpreted this way.
    static record Capture(ByteBuffer color, ByteBuffer normal, int size, boolean flipX, boolean flipZ) {
        Texture2D diffuse() {
            return texture(color, size, flipX, flipZ);
        }

        Texture2D normals(BakeScene.Receiver receiver) {
            // Project the captured normal into the interpolated worker basis.
            var mesh = receiver.mesh;
            var rotation = receiver.stamp.transform().getRotation();
            var scale = receiver.stamp.transform().getScale();
            float parity = Math.signum(scale.x * scale.y * scale.z);
            var ns = mesh.getFloatBuffer(Type.Normal);
            var ts = mesh.getFloatBuffer(Type.Tangent);
            int side = receiver.gridSize;
            Vector3f[] n = new Vector3f[side * side];
            Vector3f[] t = new Vector3f[n.length];
            for (int i = 0; i < n.length; i++) {
                n[i] = new Vector3f();
                BufferUtils.populateFromBuffer(n[i], ns, i);
                rotation.multLocal(n[i].divideLocal(scale)).normalizeLocal();
                t[i] = new Vector3f(ts.get(i * 4), ts.get(i * 4 + 1), ts.get(i * 4 + 2));
                rotation.multLocal(t[i].multLocal(scale)).normalizeLocal();
            }
            Vector3f vn = new Vector3f();
            Vector3f vt = new Vector3f();
            Vector3f mapped = new Vector3f();
            Vector3f tmp = new Vector3f();
            var triangles = mesh.getIndicesAsList();
            // Identify the diagonal of each cell from the actual LOD0 strip.
            boolean[] slash = new boolean[(side - 1) * (side - 1)];
            for (int i = 0; i < triangles.size(); i += 3) {
                int a = triangles.get(i);
                int b = triangles.get(i + 1);
                int c = triangles.get(i + 2);
                int x = Math.min(a % side, Math.min(b % side, c % side));
                int z = Math.min(a / side, Math.min(b / side, c / side));
                slash[x + z * (side - 1)] = Math.max(a, Math.max(b, c)) - Math.min(a, Math.min(b, c)) == side;
            }
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    float u = (x + .5f) * (side - 1) / size;
                    float v = (y + .5f) * (side - 1) / size;
                    int ix = (int) u;
                    int iz = (int) v;
                    int a = iz * side + ix;
                    int dx = 1;
                    int dz = side;
                    u -= ix;
                    v -= iz;
                    if (!slash[ix + iz * (side - 1)]) {
                        u = 1 - u;
                        a++;
                        dx = -1;
                    }
                    if (u + v > 1) {
                        a += dx + dz;
                        dx = -dx;
                        dz = -dz;
                        u = 1 - u;
                        v = 1 - v;
                    }
                    interpolate(vn, tmp, n, a, dx, dz, u, v);
                    interpolate(vt, tmp, t, a, dx, dz, u, v);
                    vt.subtractLocal(tmp.set(vn).multLocal(vn.dot(vt))).normalizeLocal();
                    int pos = offset(size, x, y, flipX, flipZ);
                    mapped.set(normal.getFloat(pos), normal.getFloat(pos + 4), normal.getFloat(pos + 8));
                    if (mapped.lengthSquared() < .1f) {
                        mapped.set(vn);
                    }
                    float sign = ts.get(4 * a + 3) * parity;
                    normal.putFloat(pos, .5f + .5f * mapped.dot(vt));
                    normal.putFloat(pos + 4, .5f + .5f * sign * mapped.dot(vn.cross(vt, tmp)));
                    normal.putFloat(pos + 8, .5f + .5f * mapped.dot(vn));
                }
            }
            return texture(normal, size, flipX, flipZ);
        }

        private static void interpolate(Vector3f out, Vector3f tmp, Vector3f[] source,
                int a, int dx, int dz, float u, float v) {
            out.set(source[a]).multLocal(1 - u - v);
            out.addLocal(tmp.set(source[a + dx]).multLocal(u));
            out.addLocal(tmp.set(source[a + dz]).multLocal(v)).normalizeLocal();
        }

        private static int offset(int size, int x, int y, boolean flipX, boolean flipZ) {
            return 16 * ((flipZ ? size - 1 - y : y) * size + (flipX ? size - 1 - x : x));
        }

        private static Texture2D texture(ByteBuffer pixels, int size, boolean flipX, boolean flipZ) {
            ByteBuffer half = ByteBuffer.allocate(size * size * 8).order(ByteOrder.nativeOrder());
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    int pos = offset(size, x, y, flipX, flipZ);
                    for (int k = 0; k < 3; k++) {
                        half.putShort(FastMath.convertFloatToHalf(pixels.getFloat(pos + k * 4)));
                    }
                    half.putShort(FastMath.convertFloatToHalf(1));
                }
            }
            half.flip();
            Texture2D result = new Texture2D(new Image(Image.Format.RGBA16F, size, size, half, ColorSpace.Linear));
            result.setWrap(Texture.WrapMode.EdgeClamp);
            return result;
        }
    }

    static Capture capture(RenderManager manager, BakeScene.Receiver receiver, int size) throws IOException {
        Renderer renderer = manager.getRenderer();
        var previousTarget = renderer.getCurrentFrameBuffer();
        var previousCamera = manager.getCurrentCamera();
        var previousTechnique = manager.getForcedTechnique();
        var previousMaterial = manager.getForcedMaterial();
        var previousState = manager.getForcedRenderState();
        var world = receiver.stamp.transform();
        var scale = world.getScale();
        BoundingBox box = (BoundingBox) receiver.mesh.getBound();
        float width = box.getXExtent() * Math.abs(scale.x);
        float depth = box.getZExtent() * Math.abs(scale.z);
        float height = box.getYExtent() * Math.abs(scale.y);
        if (width == 0 || depth == 0 || scale.y == 0) {
            throw new IOException("Degenerate terrain dimensions.");
        }
        var camera = new Camera(size, size);
        camera.setParallelProjection(true);
        camera.setFrustum(.01f, 2 * height + 2, -width, width, depth, -depth);
        var up = world.getRotation().mult(Vector3f.UNIT_Y);
        camera.setLocation(world.transformVector(box.getCenter(), null).addLocal(up.mult(height + 1)));
        camera.lookAtDirection(up.negate(), world.getRotation().mult(Vector3f.UNIT_Z).negateLocal());
        camera.update();
        var proxy = new Geometry("Lightmapper terrain", receiver.mesh);
        proxy.setLocalTransform(world);
        var material = receiver.material.clone();
        for (String key : new String[]{"GiStaticLightmap", "GiDirectionalLightmap", "GiBakedDirect", "SceneDepthEqual"}) {
            if (material.getParam(key) != null) {
                material.clearParam(key);
            }
        }
        material.setInt("DeferredShadingId", 2);
        material.getAdditionalRenderState().setFaceCullMode(RenderState.FaceCullMode.Off);
        material.getAdditionalRenderState().setDepthTest(false);
        material.getAdditionalRenderState().setDepthWrite(false);
        proxy.setMaterial(material);
        proxy.updateGeometricState();
        var frame = new FrameBuffer(size, size, 1);
        Texture2D[] targets = new Texture2D[2];
        for (int i = 0; i < targets.length; i++) {
            targets[i] = new Texture2D(size, size, Image.Format.RGBA32F);
            frame.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(targets[i]));
        }
        for (int i = 2; i < 5; i++) {
            frame.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.RGBA16F));
        }
        frame.setMultiTarget(true);
        try {
            manager.setForcedTechnique("GBuffer");
            manager.setForcedMaterial(null);
            manager.setForcedRenderState(null);
            renderer.setFrameBuffer(frame);
            manager.setCamera(camera, false);
            renderer.setBackgroundColor(ColorRGBA.BlackNoAlpha);
            renderer.clearBuffers(true, false, false);
            manager.renderGeometry(proxy);
            var colors = read(renderer, targets[0], size);
            boolean mapped = material.getParams().stream().anyMatch(p -> p.getName().startsWith("NormalMap")
                    || p.getName().equals("NormalParallaxTextureArray") || p.getName().equals("DetailTextureArray"));
            var normals = mapped ? read(renderer, targets[1], size) : null;
            int center = (size * size / 2 + size / 2) * 16;
            if (!(colors.getFloat(center + 12) >= 1f)) {
                throw new IOException("Missing terrain GBuffer on " + receiver.stamp.target().getName());
            }
            return new Capture(colors, normals, size, scale.x < 0, scale.z > 0);
        } finally {
            manager.setForcedTechnique(previousTechnique);
            manager.setForcedMaterial(previousMaterial);
            manager.setForcedRenderState(previousState);
            renderer.setFrameBuffer(previousTarget);
            if (previousCamera != null) {
                manager.setCamera(previousCamera, false);
            }
            renderer.deleteFrameBuffer(frame);
            for (Texture2D target : targets) {
                renderer.deleteImage(target.getImage());
            }
        }
    }

    private static ByteBuffer read(Renderer renderer, Texture2D target, int size) {
        FrameBuffer single = new FrameBuffer(size, size, 1);
        single.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(target));
        try {
            ByteBuffer data = BufferUtils.createByteBuffer(size * size * 16);
            renderer.setFrameBuffer(single);
            renderer.readFrameBufferWithFormat(single, data, Image.Format.RGBA32F);
            data.rewind();
            return data;
        } finally {
            renderer.setFrameBuffer(null);
            renderer.deleteFrameBuffer(single);
        }
    }
}
