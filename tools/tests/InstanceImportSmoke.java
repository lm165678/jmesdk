package com.jme3.gde.core.assets;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.scene.instances.InstanceItems;
import com.jme3.gde.core.scene.instances.InstanceOptions;
import com.jme3.gde.core.scene.instances.InstanceSceneEdit.Mode;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.ClusteredInstancedNode;
import com.jme3.scene.instancing.InstancedNode;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.openide.filesystems.LocalFileSystem;

/** Generates a repeated glTF and optionally loads a static FBX fixture twice. */
public final class InstanceImportSmoke {
    public static void main(String[] args) throws Exception {
        Path work = Files.createTempDirectory("instance-import");
        var fs = new LocalFileSystem();
        fs.setRootDirectory(work.toFile());
        ProjectAssetManager project = new ProjectAssetManager(fs.getRoot());
        var assets = new DesktopAssetManager(true);
        assets.registerLocator(work.toString(), FileLocator.class);
        ByteBuffer buffer = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
        buffer.asFloatBuffer().put(new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0});
        String data = Base64.getEncoder().encodeToString(buffer.array());
        Files.writeString(work.resolve("two.gltf"), """
                {"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0,1]}],
                 "nodes":[{"mesh":0},{"mesh":0,"translation":[3,0,0]}],
                 "meshes":[{"primitives":[{"attributes":{"POSITION":0},"material":0}]}],
                 "materials":[{"name":"stone","pbrMetallicRoughness":{"metallicFactor":0}}],
                 "buffers":[{"byteLength":36,"uri":"data:application/octet-stream;base64,%s"}],
                 "bufferViews":[{"buffer":0,"byteLength":36}],
                 "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3",
                 "min":[0,0,0],"max":[1,1,0]}]}
                """.formatted(data));
        verify(assets.loadModel("two.gltf"), project, "gltf");
        if (args.length > 0) {
            Path file = Path.of(args[0]);
            assets.registerLocator(file.getParent().toString(), FileLocator.class);
            Spatial source = assets.loadModel(file.getFileName().toString());
            Node parent = new Node("two models");
            parent.attachChild(source);
            parent.attachChild(source.clone(true).move(4, 0, 0));
            verify(parent, project, "fbx");
        }
    }

    private static void verify(Spatial source, ProjectAssetManager project, String extension) throws Exception {
        var defaults = new ModelConversionOptions(false, ModelConversionOptions.Collision.MESH, true, 3,
                true, false, false, false, !"fbx".equals(extension));
        for (Mode mode : new Mode[]{null, Mode.INSTANCE, Mode.CLUSTERED}) {
            var options = mode == null ? defaults : defaults.withInstancing(new InstanceOptions(mode, 13, false));
            Spatial result = ModelConversionPreparation.prepareForExport(source, options, project, project, null);
            var bytes = new ByteArrayOutputStream();
            BinaryExporter.getInstance().save(result, bytes);
            var reader = BinaryImporter.getInstance();
            reader.setAssetManager(project);
            Spatial restored = (Spatial) reader.load(new ByteArrayInputStream(bytes.toByteArray()));
            int[] count = {0};
            restored.depthFirstTraversal(spatial -> {
                if (spatial instanceof InstancedNode node) {
                    count[0]++;
                    if (InstanceItems.children(node).size() != 2) {
                        throw new AssertionError("Unmatched instance source count");
                    }
                    if (mode == Mode.CLUSTERED && (!(node instanceof ClusteredInstancedNode hism)
                            || hism.getLeafCapacity() != 13 || hism.isCpuClusterCullingEnabled())) {
                        throw new AssertionError("Missing HISM settings");
                    }
                }
            });
            if (count[0] != (mode == null ? 0 : 1)) {
                source.depthFirstTraversal(s -> System.err.println(s.getClass() + " " + s.getName()
                        + " controls=" + s.getNumControls()
                        + (s instanceof Geometry g ? " " + g.getMaterial() : "")));
                throw new AssertionError(extension + " groups " + count[0]);
            }
        }
        System.out.println("INSTANCE_IMPORT_PASS " + extension + " disabled/ordinary/HISM J3O");
    }
}
