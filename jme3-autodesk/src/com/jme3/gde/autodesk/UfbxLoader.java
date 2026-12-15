package com.jme3.gde.autodesk;

import com.jme3.anim.AnimClip;
import com.jme3.anim.AnimComposer;
import com.jme3.anim.AnimTrack;
import com.jme3.anim.Armature;
import com.jme3.anim.Joint;
import com.jme3.anim.SkinningControl;
import com.jme3.anim.TransformTrack;
import com.jme3.anim.util.HasLocalTransform;
import com.jme3.asset.AssetInfo;
import com.jme3.asset.AssetLoader;
import com.jme3.asset.AssetNotFoundException;
import com.jme3.asset.TextureKey;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Matrix4f;
import com.jme3.math.Quaternion;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.Node;
import com.jme3.scene.VertexBuffer;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.Texture2D;
import com.jme3.texture.plugins.AWTLoader;
import com.jme3.util.BufferUtils;
import com.jme3.util.mikktspace.MikktspaceTangentGenerator;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openide.modules.InstalledFileLocator;

/**
 * Imports FBX through the SDK's native ufbx library. J3O serialization and DDS
 * preparation are performed by the normal SDK conversion action.
 *
 * <pre>
 * 第一步：用 tools/build-ufbx-jni.ps1 构建并安装当前平台的原生库。
 * 第二步：在项目资产目录中放入 FBX 和其外置纹理，右键 Convert to J3O。
 * 外置纹理可使用模型相对路径、同级 textures/Textures 子目录或同级文件名。
 * 第三步：用动画面板检查导入的片段，纹理 DDS 由 SDK 在保存模型时生成。
 * 同一套源骨骼的多个网格共享一个 SkinningControl，给角色配置一对脚部 IK 即可。
 * 独立骨架保持独立。旧 J3O 不会自动重组。
 * 第四步：需要旧导入器时，以 -J-Djme.sdk.fbx.backend=legacy 重启 SDK。
 * </pre>
 */
public final class UfbxLoader implements AssetLoader {
    private static final int TRANSFER_LIMIT = 512 * 1024 * 1024;
    private static boolean loaded;

    @Override
    public Node load(AssetInfo info) throws IOException {
        loadLibrary();
        try (InputStream source = info.openStream()) {
            byte[] bytes = source.readNBytes(TRANSFER_LIMIT + 1);
            if (bytes.length == 0 || bytes.length > TRANSFER_LIMIT) {
                throw new IOException("FBX is empty or exceeds the 512 MiB import limit");
            }
            byte[] packet = readScene(bytes);
            try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(packet))) {
                return new SceneReader(info, input).read();
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw new IOException("ufbx import failed for " + info.getKey().getName(), ex);
        }
    }

    private static synchronized void loadLibrary() throws IOException {
        if (loaded) {
            return;
        }
        String override = System.getProperty("jme.sdk.fbx.library");
        String library = System.mapLibraryName("jme-ufbx");
        File installed = override == null ? InstalledFileLocator.getDefault().locate(
                "lib/ufbx/" + host() + "/" + library, "com.jme3.gde.autodesk", false)
                : new File(override);
        if (installed == null || !installed.isFile()) {
            throw new IOException("Install the ufbx JNI library for " + host()
                    + " or select -J-Djme.sdk.fbx.backend=legacy");
        }
        try {
            System.load(installed.getCanonicalPath());
            loaded = true;
        } catch (LinkageError | SecurityException ex) {
            throw new IOException("Cannot load ufbx JNI library " + installed, ex);
        }
    }

    private static String host() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        os = os.startsWith("windows") ? "windows" : os.startsWith("mac") ? "macos" : os;
        arch = switch (arch) {
            case "amd64" -> "x86_64";
            case "aarch64" -> "arm64";
            default -> arch;
        };
        return os + "-" + arch;
    }

    private static native byte[] readScene(byte[] source) throws IOException;

    private static final class SceneReader {
        private final AssetInfo info;
        private final DataInputStream input;
        private final Map<Integer, List<Joint>> animatedJoints = new HashMap<>();
        private Node[] nodes;
        private int[] parents;
        private SourceTexture[] images;
        private Material[] materials;

        SceneReader(AssetInfo info, DataInputStream input) {
            this.info = info;
            this.input = input;
        }

        Node read() throws IOException {
            if (input.readInt() != 0x55464231) {
                throw new IOException("Incompatible ufbx JNI scene format");
            }
            Node root = new Node(info.getKey().getName());
            nodes = new Node[count(40)];
            parents = new int[nodes.length];
            for (int i = 0; i < nodes.length; ++i) {
                nodes[i] = new Node(string());
                parents[i] = input.readInt();
                nodes[i].setLocalTransform(transform());
            }
            for (int i = 0; i < nodes.length; ++i) {
                Node parent = parents[i] < 0 ? root : nodes[parents[i]];
                parent.attachChild(nodes[i]);
            }
            images = new SourceTexture[count(8)];
            for (int i = 0; i < images.length; ++i) {
                images[i] = new SourceTexture(string(), bytes());
            }
            materials = new Material[count(40)];
            for (int i = 0; i < materials.length; ++i) {
                materials[i] = material();
            }
            int meshCount = count(12);
            int[] groups = skinGroups(meshCount);
            Map<Integer, Rig> rigs = new LinkedHashMap<>();
            for (int i = 0; i < meshCount; ++i) {
                mesh(root, groups[i], rigs);
            }
            for (Rig rig : rigs.values()) {
                rig.finish();
            }
            animations(root);
            if (input.read() != -1) {
                throw new IOException("Unexpected trailing ufbx scene data");
            }
            return root;
        }

        private Material material() throws IOException {
            Material material = defaultMaterial();
            material.setName(string());
            ColorRGBA color = new ColorRGBA(input.readFloat(), input.readFloat(),
                    input.readFloat(), input.readFloat());
            material.setColor("BaseColor", color);
            material.setFloat("Metallic", input.readFloat());
            material.setFloat("Roughness", input.readFloat());
            texture(material, "BaseColorMap");
            texture(material, "NormalMap");
            texture(material, "EmissiveMap");
            if (color.a < 1f) {
                material.setTransparent(true);
                material.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
            }
            return material;
        }

        private Material defaultMaterial() {
            Material material = new Material(info.getManager(), "Common/MatDefs/Light/PBRLighting.j3md");
            material.setFloat("Metallic", 0f);
            material.setFloat("Roughness", 1f);
            return material;
        }

        private void texture(Material material, String parameter) throws IOException {
            int index = input.readInt();
            if (index < 0) {
                return;
            }
            SourceTexture image = images[index];
            Texture texture;
            if (image.data().length != 0) {
                Image pixels = new AWTLoader().load(new ByteArrayInputStream(image.data()), true);
                if (pixels == null) {
                    throw new IOException("Unsupported embedded FBX texture " + image.path());
                }
                TextureKey key = new TextureKey("ufbx-image" + index + ".png", true);
                key.setGenerateMips(true);
                texture = new Texture2D(pixels);
                texture.setKey(key);
                texture.setMinFilter(Texture.MinFilter.Trilinear);
            } else {
                texture = externalTexture(image.path());
                String keyName = texture.getKey().getName().toLowerCase(Locale.ROOT);
                if (!keyName.endsWith(".png") && !keyName.endsWith(".jpg")
                        && !keyName.endsWith(".jpeg") && !keyName.endsWith(".dds")) {
                    texture = texture.clone();
                    TextureKey key = new TextureKey("ufbx-image" + index + ".png", true);
                    key.setGenerateMips(true);
                    texture.setKey(key);
                }
            }
            texture.setWrap(Texture.WrapMode.Repeat);
            material.setTexture(parameter, texture);
        }

        private Texture externalTexture(String sourcePath) throws IOException {
            String path = sourcePath.replace('\\', '/');
            String name = path.substring(path.lastIndexOf('/') + 1);
            String folder = info.getKey().getFolder();
            if (name.isBlank()) {
                throw new IOException("FBX material is missing its texture filename");
            }
            if (!path.startsWith("/") && path.indexOf(':') < 0) {
                Path relative = Path.of(folder + path).normalize();
                if (!relative.startsWith("..")) {
                    try {
                        return loadTexture(relative.toString().replace('\\', '/'));
                    } catch (AssetNotFoundException ex) {
                        // FBX exporters frequently leave paths from a different project.
                    }
                }
            }
            // Unity packages often retain an FBX path relative to an ancestor
            // of the model, for example "FPS Framework/Art/Textures/...".
            // Resolve only inside the asset root, never against an OS path.
            if (path.contains("/") && !path.startsWith("/") && path.indexOf(':') < 0
                    && !java.util.Arrays.asList(path.split("/")).contains("..")) {
                String ancestor = folder;
                while (!ancestor.isEmpty()) {
                    int slash = ancestor.lastIndexOf('/', ancestor.length() - 2);
                    ancestor = slash < 0 ? "" : ancestor.substring(0, slash + 1);
                    try {
                        return loadTexture(ancestor + path);
                    } catch (AssetNotFoundException ex) {
                        // Continue toward the asset root.
                    }
                }
            }
            // Absolute exporter paths can refer to a different machine. Retain
            // the conventional texture subfolder when resolving beside the FBX.
            for (String subfolder : new String[]{"textures/", "Textures/"}) {
                try {
                    return loadTexture(folder + subfolder + name);
                } catch (AssetNotFoundException ex) {
                    // Try the next local spelling before the basename fallback.
                }
            }
            try {
                return loadTexture(folder + name);
            } catch (AssetNotFoundException ex) {
                String staged = com.jme3.gde.core.assets.ExternalAssetImport.stageDeclaredFbxTexture(
                        info.getManager(), info.getKey().getName(), sourcePath);
                if (staged != null) {
                    return loadTexture(staged);
                }
                throw new IOException("Missing FBX texture " + sourcePath, ex);
            }
        }

        private Texture loadTexture(String name) {
            TextureKey key = new TextureKey(name, true);
            key.setGenerateMips(true);
            return info.getManager().loadTexture(key);
        }

        // A later mesh may bridge two earlier skins. Read just the cluster IDs
        // before allocating palettes, skipping vertices in the in-memory packet.
        private int[] skinGroups(int meshes) throws IOException {
            int[] component = new int[nodes.length];
            Arrays.fill(component, -1);
            int[] groups = new int[meshes];
            input.mark(input.available());
            for (int i = 0; i < meshes; i++) {
                int source = nodeId();
                int bindings = count(52);
                groups[i] = ~source;
                for (int j = 0; j < bindings; j++) {
                    int bone = nodeId();
                    input.skipNBytes(48);
                    // UfbxBridge appends a mesh-local fallback for unweighted
                    // vertices. It is not evidence that two skeletons are one.
                    if (j == bindings - 1) {
                        continue;
                    }
                    if (component[bone] < 0) {
                        component[bone] = bone;
                    }
                    if (j == 0) {
                        groups[i] = bone;
                    } else {
                        component[leader(component, bone)] = leader(component, groups[i]);
                    }
                }
                int parts = count(8);
                int stride = bindings == 0 ? 32 : 64;
                for (int part = 0; part < parts; part++) {
                    input.readInt();
                    input.skipNBytes((long) count(stride) * stride);
                }
            }
            input.reset();
            // A mesh may weight only a descendant (e.g. a hand). Only an
            // actual cluster ancestor can join it to another mesh. Names and
            // common scene/group transforms do not identify a skeleton.
            for (int bone = 0; bone < component.length; bone++) {
                if (component[bone] < 0) {
                    continue;
                }
                for (int parent = parents[bone]; parent >= 0; parent = parents[parent]) {
                    if (component[parent] >= 0) {
                        component[leader(component, bone)] = leader(component, parent);
                        break;
                    }
                }
            }
            for (int i = 0; i < groups.length; i++) {
                if (groups[i] >= 0) {
                    groups[i] = leader(component, groups[i]);
                }
            }
            return groups;
        }

        private static int leader(int[] component, int bone) {
            while (bone != component[bone]) {
                component[bone] = component[component[bone]];
                bone = component[bone];
            }
            return bone;
        }

        private int nodeId() throws IOException {
            int value = input.readInt();
            if (value < 0 || value >= nodes.length) {
                throw new IOException("Invalid FBX node index");
            }
            return value;
        }

        private record Binding(int bone, Matrix4f inverseBind) {
        }

        private final class Rig {
            final Node target;
            private final Map<Integer, Joint> sources = new HashMap<>();
            private final List<Joint> joints = new ArrayList<>();
            private final Map<Binding, Integer> palette = new HashMap<>();

            Rig(Node source) {
                target = new Node(source.getName() + " skin");
            }

            int bind(int bone, Matrix4f inverseBind) throws IOException {
                // FBX stores inverse binds per mesh cluster, not per bone.
                // Share a palette entry only when BOTH source and bind match.
                Binding key = new Binding(bone, inverseBind);
                Integer existing = palette.get(key);
                if (existing != null) {
                    return existing;
                }
                Joint parent = joint(bone);
                Joint binding = new Joint(parent.getName() + " binding " + palette.size());
                parent.addChild(binding);
                binding.setInverseModelBindMatrix(inverseBind);
                int index = joints.size();
                if (index >= Short.MAX_VALUE) {
                    throw new IOException("FBX skin has too many joints");
                }
                palette.put(key, index);
                joints.add(binding);
                return index;
            }

            private Joint joint(int index) {
                Joint known = sources.get(index);
                if (known != null) {
                    return known;
                }
                Node node = nodes[index];
                Joint result = new Joint(node.getName());
                result.setLocalTransform(node.getLocalTransform().clone());
                int parent = parents[index];
                if (parent >= 0) {
                    joint(parent).addChild(result);
                }
                joints.add(result);
                sources.put(index, result);
                animatedJoints.computeIfAbsent(index, ignored -> new ArrayList<>()).add(result);
                return result;
            }

            void finish() {
                Armature armature = new Armature(joints.toArray(Joint[]::new));
                armature.saveInitialPose();
                target.addControl(new SkinningControl(armature));
            }
        }

        private void mesh(Node root, int group, Map<Integer, Rig> rigs) throws IOException {
            Node source = nodes[nodeId()];
            int bindings = count(52);
            Node target = source;
            int[] boneIndices = new int[bindings];
            if (bindings > 0) {
                Rig rig = rigs.computeIfAbsent(group, ignored -> new Rig(source));
                target = rig.target;
                if (target.getParent() == null) {
                    root.attachChild(target);
                }
                for (int i = 0; i < bindings; ++i) {
                    boneIndices[i] = rig.bind(nodeId(), matrix());
                }
            }
            int parts = count(8);
            for (int i = 0; i < parts; ++i) {
                int materialId = input.readInt();
                int vertices = count(bindings == 0 ? 32 : 64);
                if (vertices != 0) {
                    Material material = materialId < 0 ? defaultMaterial() : materials[materialId];
                    Geometry geometry = new Geometry(source.getName() + " " + i, geometry(vertices, boneIndices, material));
                    geometry.setMaterial(material);
                    if (material.isTransparent()) {
                        geometry.setQueueBucket(com.jme3.renderer.queue.RenderQueue.Bucket.Transparent);
                    }
                    target.attachChild(geometry);
                }
            }
        }

        private Mesh geometry(int vertices, int[] boneIndices, Material material) throws IOException {
            var positions = BufferUtils.createFloatBuffer(vertices * 3);
            var normals = BufferUtils.createFloatBuffer(vertices * 3);
            var uv = BufferUtils.createFloatBuffer(vertices * 2);
            var indices = BufferUtils.createIntBuffer(vertices);
            boolean skinned = boneIndices.length != 0;
            var bones = skinned ? BufferUtils.createShortBuffer(vertices * 4) : null;
            var weights = skinned ? BufferUtils.createFloatBuffer(vertices * 4) : null;
            for (int i = 0; i < vertices; ++i) {
                for (int component = 0; component < 3; ++component) {
                    positions.put(input.readFloat());
                }
                for (int component = 0; component < 3; ++component) {
                    normals.put(input.readFloat());
                }
                uv.put(input.readFloat()).put(input.readFloat());
                indices.put(i);
                if (skinned) {
                    for (int weight = 0; weight < 4; ++weight) {
                        int cluster = input.readInt();
                        if (cluster < 0 || cluster >= boneIndices.length) {
                            throw new IOException("Invalid FBX skin cluster index");
                        }
                        bones.put((short) boneIndices[cluster]);
                        weights.put(input.readFloat());
                    }
                }
            }
            Mesh mesh = new Mesh();
            mesh.setBuffer(VertexBuffer.Type.Position, 3, positions.flip());
            mesh.setBuffer(VertexBuffer.Type.Normal, 3, normals.flip());
            mesh.setBuffer(VertexBuffer.Type.TexCoord, 2, uv.flip());
            mesh.setBuffer(VertexBuffer.Type.Index, 3, indices.flip());
            if (material.getTextureParam("NormalMap") != null) {
                MikktspaceTangentGenerator.generate(mesh);
            }
            if (skinned) {
                mesh.setBuffer(VertexBuffer.Type.BoneIndex, 4, VertexBuffer.Format.UnsignedShort, bones.flip());
                mesh.setBuffer(VertexBuffer.Type.BoneWeight, 4, weights.flip());
                mesh.setMaxNumWeights(4);
                mesh.generateBindPose();
            }
            mesh.updateBound();
            return mesh;
        }

        private void animations(Node root) throws IOException {
            int clips = count(12);
            if (clips == 0) {
                return;
            }
            AnimComposer composer = new AnimComposer();
            for (int i = 0; i < clips; ++i) {
                String name = string();
                if (name.isBlank()) {
                    name = "Take " + (i + 1);
                }
                String original = name;
                for (int suffix = 2; composer.hasAnimClip(name); ++suffix) {
                    name = original + " (" + suffix + ")";
                }
                int frames = count(4);
                float duration = input.readFloat();
                if (frames < 1 || (long) frames * nodes.length * 40 > input.available()) {
                    throw new IOException("Invalid FBX animation sample count");
                }
                float[] times = new float[frames];
                for (int frame = 1; frame < frames; ++frame) {
                    times[frame] = (float) ((double) duration * frame / (frames - 1));
                }
                List<AnimTrack<?>> tracks = new ArrayList<>();
                for (int node = 0; node < nodes.length; ++node) {
                    Vector3f[] positions = new Vector3f[frames];
                    Quaternion[] rotations = new Quaternion[frames];
                    Vector3f[] scales = new Vector3f[frames];
                    for (int frame = 0; frame < frames; ++frame) {
                        positions[frame] = vector();
                        rotations[frame] = quaternion();
                        scales[frame] = vector();
                    }
                    track(tracks, nodes[node], times, positions, rotations, scales);
                    for (Joint joint : animatedJoints.getOrDefault(node, List.of())) {
                        track(tracks, joint, times, positions, rotations, scales);
                    }
                }
                AnimClip clip = new AnimClip(name);
                clip.setTracks(tracks.toArray(AnimTrack[]::new));
                composer.addAnimClip(clip);
            }
            root.addControl(composer);
        }

        private static void track(List<AnimTrack<?>> tracks, HasLocalTransform target, float[] times,
                Vector3f[] positions, Quaternion[] rotations, Vector3f[] scales) {
            tracks.add(new TransformTrack(target, times, positions, rotations, scales));
        }

        private Matrix4f matrix() throws IOException {
            Matrix4f matrix = new Matrix4f();
            for (int column = 0; column < 4; ++column) {
                for (int row = 0; row < 3; ++row) {
                    matrix.set(row, column, input.readFloat());
                }
            }
            return matrix;
        }

        private Transform transform() throws IOException {
            return new Transform(vector(), quaternion(), vector());
        }

        private Vector3f vector() throws IOException {
            return new Vector3f(input.readFloat(), input.readFloat(), input.readFloat());
        }

        private Quaternion quaternion() throws IOException {
            return new Quaternion(input.readFloat(), input.readFloat(), input.readFloat(), input.readFloat());
        }

        private int count(int minimumBytesPerEntry) throws IOException {
            int count = input.readInt();
            if (count < 0 || count > input.available() / minimumBytesPerEntry) {
                throw new IOException("Invalid ufbx scene count");
            }
            return count;
        }

        private byte[] bytes() throws IOException {
            return input.readNBytes(count(1));
        }

        private String string() throws IOException {
            return new String(bytes(), StandardCharsets.UTF_8);
        }
    }

    private record SourceTexture(String path, byte[] data) {
    }
}
