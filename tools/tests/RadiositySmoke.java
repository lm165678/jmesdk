package com.jme3.gde.core.scene.lightmapper;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.environment.gi.*;
import com.jme3.export.binary.*;
import com.jme3.light.DirectionalLight;
import com.jme3.material.Material;
import com.jme3.math.*;
import com.jme3.scene.*;
import com.jme3.scene.shape.Quad;
import com.jme3.system.NativeLibraryLoader;
import com.jme3.texture.Texture2D;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** SDK-only isolated native JAR, HDR serialization and cache smoke. Never writes to the input project. */
public final class RadiositySmoke {
    public static void main(String[] args) throws Exception {
        var assets = new DesktopAssetManager(true);
        var folder = Files.createTempDirectory("radiosity-qa-");
        var root = new Node("Static test");
        root.setMobility(Mobility.Static);
        boolean sponza = args.length > 1;
        if (sponza) {
            NativeLibraryLoader.loadNativeLibrary("bulletjme", true);
            assets.registerLocator(args[1], FileLocator.class);
            var model = assets.loadModel("Models/Sponza/Sponza.gltf");
            model.depthFirstTraversal(s -> s.setMobility(Mobility.Static));
            if (args.length > 2 && args[2].equals("sample")) {
                List<Geometry> textured = new ArrayList<>();
                model.depthFirstTraversal(s -> {
                    if (s instanceof Geometry g && g.getMaterial().getParam("NormalMap") != null) {
                        textured.add(g);
                    }
                });
                textured.sort(Comparator.comparingInt(Geometry::getTriangleCount));
                if (textured.isEmpty()) {
                    throw new AssertionError("Missing Sponza normal maps");
                }
                for (Geometry geometry : textured.subList(0, Math.min(3, textured.size()))) {
                    root.attachChild(geometry.clone());
                }
            } else {
                root.attachChild(model);
            }
        } else {
            var quad = new Geometry("Receiver", new Quad(2, 2));
            var mat = new Material(assets, "Common/MatDefs/Light/PBRLighting.j3md");
            mat.setFloat("Metallic", 0);
            quad.setMaterial(mat);
            root.attachChild(quad);
            var dynamic = quad.clone();
            dynamic.setMobility(Mobility.Dynamic);
            root.attachChild(dynamic);
        }
        root.addLight(new DirectionalLight(new Vector3f(.2f,-1,.25f).normalizeLocal()));
        root.updateGeometricState();
        var first = new boolean[]{true};
        root.depthFirstTraversal(s -> {
            if (s instanceof Geometry g && first[0]) {
                first[0] = false;
                System.out.println("Input " + g.getName() + " " + g.getMobility() + " " + g.getMesh().getMode()
                        + " " + g.getMaterial().getMaterialDef().getName() + " " + g.getMaterial().getMaterialDef().getAssetName()
                        + " " + g.getMaterial().getMaterialDef().getMaterialParam("GiStaticLightmap") + " " + g.getCullHint()
                        + " " + g.getMaterial().getAdditionalRenderState().getBlendMode() + " " + g.getMaterial().getParam("WindStrength"));
            }
        });
        var options = new BakeSettings(!sponza || args.length > 2, false, 64, 16, 2, 1, 8, .01f, .001f, 100,
                true,true,true,true,true,1,true,false,true,true,true,true,true,false,Boolean.getBoolean("radiosity.dual"),
                false,Boolean.getBoolean("radiosity.gpuBvh"));
        var scene = new BakeScene(root, options);
        System.out.println("Receivers " + scene.receivers.size() + " directory " + folder);
        System.out.println("Engine " + Mesh.class.getProtectionDomain().getCodeSource().getLocation());
        System.out.println("Shader " + assets.locateAsset(new com.jme3.asset.AssetKey<>("Common/MatDefs/Light/PBRLighting.j3md")));
        if (!sponza && scene.receivers.size()!=1) {
            throw new AssertionError("Dynamic receiver leaked");
        }
        int mips = 0;
        int count = 0;
        long start = System.nanoTime();
        try (var worker = new LightmapperWorker(new File(args[0]))) {
            Path result = worker.run(scene, folder.resolve("cache"), line -> {
                if (!line.startsWith("Bounce") || line.endsWith(" 0%")) {
                    System.out.println(line);
                }
            });
            scene.validate(root);
            System.out.println("Transport seconds " + (System.nanoTime()-start)/1e9);
            try (var in = new BufferedInputStream(Files.newInputStream(result))) {
                for (var receiver : scene.receivers) {
                    BakedMaps maps = BakedMaps.read(in, receiver.mesh, receiver.size, options);
                    var asset = new ProbeLightmapAsset(maps.energy(), false);
                    String name = ++count + ".j3o";
                    File base = folder.resolve(name).toFile();
                    new BinaryExporter().save(asset, base);
                    File dir = folder.resolve("d" + name).toFile();
                    new BinaryExporter().save(maps.direction(), dir);
                    var loaded = ProbeLightmapAsset.fromSaved(BinaryImporter.getInstance().load(base));
                    var direction = (Texture2D) BinaryImporter.getInstance().load(dir);
                    var im = loaded.getTexture().getImage();
                    if (!im.getData(0).equals(maps.energy().getImage().getData(0))
                            || !direction.getImage().getData(0).equals(maps.direction().getImage().getData(0))) {
                        throw new AssertionError("Lightmap roundtrip mismatch");
                    }
                    if (im.hasMipmaps()) {
                        mips++;
                    }
                    var g = receiver.stamp.target();
                    g.setMesh(receiver.mesh);
                    g.addControl(new ProbeLightmapControl(name, g.getWorldTransform(), 64, "d"+name));
                    if (!sponza) {
                        new BinaryExporter().save(g, folder.resolve("receiver.j3o").toFile());
                        float center = FastMath.convertHalfToFloat(im.getData(0).getShort((32*64+32)*8));
                        System.out.println("Center " + center);
                        if (Math.abs(center - Math.PI)>.03f) {
                            throw new AssertionError("Irradiance mismatch");
                        }
                    }
                }
            }
        }
        if (!sponza) {
            var repeat = new BakeScene(root, options);
            boolean[] cached = {false};
            Path assetRoot = Files.createDirectories(folder.resolve("assets"));
            Path published = Files.createDirectories(assetRoot.resolve("GI/Lightmaps/Radiosity"));
            Path staging = RadiosityBake.createStaging(assetRoot, published);
            if (!staging.getParent().equals(assetRoot.getParent().toAbsolutePath())) {
                throw new AssertionError("Staged texture files would trigger asset scans");
            }
            Files.delete(staging);
            Path reused;
            try (var worker = new LightmapperWorker(new File(args[0]))) {
                reused = worker.run(repeat, folder.resolve("cache"), line -> cached[0] |= line.startsWith("Reusing"));
            }
            if (!cached[0] || !reused.getParent().equals(folder.resolve("cache")) || Files.size(reused) == 0) {
                throw new AssertionError("Cache miss");
            }
            var g = repeat.receivers.get(0).stamp.target();
            var original = g.getControl(ProbeLightmapControl.class);
            var originalMesh = g.getMesh();
            var replacement = new ProbeLightmapControl("new.j3o", g.getWorldTransform(), 100);
            try {
                RadiosityBake.install(root, repeat, List.of(), List.of(replacement), () -> {}, changed -> {
                    throw new IllegalStateException("Rollback test");
                });
                throw new AssertionError("Missing rollback");
            } catch (IllegalStateException expected) {
                if (original != g.getControl(ProbeLightmapControl.class) || g.getMesh() != originalMesh) {
                    throw new AssertionError("Broken rollback");
                }
            }
            try (var worker = new LightmapperWorker(new File(args[0]))) {
                worker.run(repeat, folder.resolve("uncached"), line -> {
                    if (line.contains("Lighting")) {
                        worker.cancel();
                    }
                });
                throw new AssertionError("Cancellation failed");
            } catch (java.util.concurrent.CancellationException expected) {
                System.out.println("Native cancellation and scene rollback passed");
            }
            root.move(1,0,0);
            try {
                repeat.validate(root);
                throw new AssertionError("Accepted stale scene");
            } catch (IllegalStateException expected) {
                System.out.println("Stale rejected, cache hit");
            }
        }
        File saved = folder.resolve("scene.j3o").toFile();
        new BinaryExporter().save(root, saved);
        var importer = BinaryImporter.getInstance();
        importer.setAssetManager(assets);
        var reloaded = (Node) importer.load(saved);
        int[] bindings = {0};
        reloaded.depthFirstTraversal(s -> {
            if (s.getControl(ProbeLightmapControl.class) != null) {
                bindings[0]++;
            }
        });
        if (bindings[0] != count) {
            throw new AssertionError("Saved receiver count mismatch");
        }
        System.out.println("PASS receivers="  + count + " mips=" + mips + " seconds=" + (System.nanoTime()-start)/1e9);
    }
}
