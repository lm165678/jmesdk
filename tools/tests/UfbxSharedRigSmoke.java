package com.jme3.gde.autodesk;

import com.jme3.anim.AnimComposer;
import com.jme3.anim.Joint;
import com.jme3.anim.SkinningControl;
import com.jme3.anim.TransformTrack;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.VertexBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Standalone shared-skeleton import test. Supply the absolute path to the
 * bundled jme-ufbx library and a temporary output directory. No user assets.
 */
public final class UfbxSharedRigSmoke {
    public static void main(String[] args) throws Exception {
        System.setProperty("jme.sdk.fbx.library", args[0]);
        Path directory = Files.createTempDirectory(Path.of(args[1]), "shared-rig-");
        Files.writeString(directory.resolve("shared.fbx"), fixture());
        var assets = new DesktopAssetManager(true);
        assets.registerLocator(directory.toString(), FileLocator.class);
        assets.registerLoader(UfbxLoader.class, "fbx");
        Node model = (Node) assets.loadModel("shared.fbx");
        new BinaryExporter().save(model, directory.resolve("shared.j3o").toFile());
        verify(model);
        verify((Node) assets.loadModel("shared.j3o"));
        System.out.println("UFBX_SHARED_RIG_PASS");
    }

    private static void verify(Node model) {
        List<SkinningControl> skins = new ArrayList<>();
        model.depthFirstTraversal(spatial -> {
            var control = spatial.getControl(SkinningControl.class);
            if (control != null) {
                skins.add(control);
            }
        });
        require(skins.size() == 2, "Expected two independent armatures, found " + skins.size());
        Geometry body = (Geometry) model.getChild("Body 0");
        Geometry hat = (Geometry) model.getChild("Hat 0");
        Geometry coat = (Geometry) model.getChild("Coat 0");
        Geometry sleeve = (Geometry) model.getChild("Sleeve 0");
        Geometry other = (Geometry) model.getChild("Other 0");
        require(body.getParent() == hat.getParent() && body.getParent() == coat.getParent()
                && body.getParent() == sleeve.getParent(), "Split skin on a shared skeleton");
        require(other.getParent() != body.getParent(), "Merged an independent rig with the same bone name");
        var skin = body.getParent().getControl(SkinningControl.class);
        var armature = skin.getArmature();
        Joint root = armature.getJoint("RootBone");
        require(armature.getJoint("Hand").getParent() == root, "Lost source joint hierarchy");
        Joint bodyBind = binding(body, 0);
        Joint hatBind = binding(hat, 0);
        require(bodyBind == binding(coat, 0), "Repeated inverse bind duplicated its palette slot");
        require(bodyBind != hatBind && bodyBind.getParent() == root && hatBind.getParent() == root,
                "Distinct inverse binds must share only the animated source joint");
        require(binding(hat, 2).getParent().getName().equals("Hat"), "Unweighted fallback lost mesh transform");
        require(hat.getMaterial() != null && body.getMaterial() != null, "Missing material");
        var composer = model.getControl(AnimComposer.class);
        String clip = composer.getAnimClipsNames().iterator().next();
        int tracks = 0;
        for (var track : composer.getAnimClip(clip).getTracks()) {
            if (track instanceof TransformTrack transform && transform.getTarget() == root) {
                tracks++;
            }
        }
        require(tracks == 1, "Expected one source joint track, found " + tracks);
        composer.setCurrentAction(clip);
        model.updateLogicalState(0f);
        float start = translation(bodyBind);
        float offset = translation(hatBind) - start;
        require(Math.abs(offset - 0.25f) < 0.0001f, "Lost per-mesh bind transform: " + offset);
        model.updateLogicalState(0.5f);
        float delta = translation(bodyBind) - start;
        require(Math.abs(delta - 0.5f) < 0.0001f, "Animation did not drive shared bone: " + delta);
        require(Math.abs(translation(hatBind) - translation(bodyBind) - offset) < 0.0001f,
                "An animated mesh lost its bind transform");
        // On a J3O reload, targets are collected lazily at the first render.
        skin.setHardwareSkinningPreferred(false);
        skin.render(null, null);
        require(skin.getTargets().length == 4, "Not all meshes are driven by the shared skin");
        require(Math.abs(hat.getMesh().getFloatBuffer(VertexBuffer.Type.Position).get(0) - 0.75f) < 0.0001f,
                "Software skinning did not use both mesh bind and animated source");
        require(Math.abs(translation(binding(other, 0))) < 0.0001f, "Animation escaped into other rig");
    }

    private static Joint binding(Geometry geometry, int vertex) {
        var mesh = geometry.getMesh();
        ShortBuffer indices = (ShortBuffer) mesh.getBuffer(VertexBuffer.Type.BoneIndex).getData();
        int index = indices.get(vertex * 4);
        return geometry.getParent().getControl(SkinningControl.class).getArmature().getJoint(index);
    }

    private static float translation(Joint binding) {
        var matrix = binding.getModelTransform().toTransformMatrix();
        return matrix.mult(binding.getInverseModelBindMatrix()).mult(Vector3f.ZERO).x;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static String fixture() {
        StringBuilder objects = new StringBuilder("""
                ; FBX 7.4.0 project file
                FBXHeaderExtension:  {
                    FBXHeaderVersion: 1003
                    FBXVersion: 7400
                }
                GlobalSettings:  {
                    Version: 1000
                    Properties70:  {
                        P: "UpAxis", "int", "Integer", "",1
                        P: "UpAxisSign", "int", "Integer", "",1
                        P: "FrontAxis", "int", "Integer", "",2
                        P: "FrontAxisSign", "int", "Integer", "",-1
                        P: "CoordAxis", "int", "Integer", "",0
                        P: "CoordAxisSign", "int", "Integer", "",1
                        P: "UnitScaleFactor", "double", "Number", "",100
                    }
                }
                Objects:  {
                    Model: 1, "Model::Group", "Null" { }
                    Model: 2, "Model::RootBone", "LimbNode" {
                        Properties70: {
                            P: "Lcl Translation", "Lcl Translation", "", "A",0,0,0
                        }
                    }
                    Model: 3, "Model::Hand", "LimbNode" { }
                    Model: 4, "Model::RootBone", "LimbNode" { }
                    AnimationStack: 5, "AnimStack::Move", "" {
                        Properties70: {
                            P: "LocalStart", "KTime", "Time", "",0
                            P: "LocalStop", "KTime", "Time", "",46186158000
                        }
                    }
                    AnimationLayer: 6, "AnimLayer::Base", "" { }
                    AnimationCurveNode: 7, "AnimCurveNode::T", "" {
                        Properties70: {
                            P: "d|X", "Number", "", "A",0
                            P: "d|Y", "Number", "", "A",0
                            P: "d|Z", "Number", "", "A",0
                        }
                    }
                    AnimationCurve: 8, "AnimCurve::X", "" {
                        Default: 0
                        KeyVer: 4008
                        KeyTime: *2 { a: 0,46186158000 }
                        KeyValueFloat: *2 { a: 0,1 }
                        KeyAttrFlags: *1 { a: 4 }
                        KeyAttrDataFloat: *4 { a: 0,0,0,0 }
                        KeyAttrRefCount: *1 { a: 2 }
                    }
                """);
        StringBuilder connections = new StringBuilder("""
                }
                Connections: {
                    C: "OO",1,0
                    C: "OO",2,1
                    C: "OO",3,2
                    C: "OO",4,1
                    C: "OO",6,5
                    C: "OO",7,6
                    C: "OP",7,2,"Lcl Translation"
                    C: "OP",8,7,"d|X"
                """);
        part(objects, connections, 10, "Sleeve", 3, 0);
        part(objects, connections, 20, "Other", 4, 0);
        part(objects, connections, 30, "Body", 2, 0);
        part(objects, connections, 40, "Hat", 2, 0.25f);
        part(objects, connections, 50, "Coat", 2, 0);
        return objects.append(connections).append("}\n").toString();
    }

    private static void part(StringBuilder objects, StringBuilder connections, int id,
            String name, int bone, float offset) {
        objects.append("""
                    Geometry: %d, "Geometry::%s", "Mesh" {
                        Vertices: *9 { a: 0,0,0,1,0,0,0,1,0 }
                        PolygonVertexIndex: *3 { a: 0,1,-3 }
                    }
                    Model: %d, "Model::%s", "Mesh" { }
                    Deformer: %d, "Deformer::Skin", "Skin" { }
                    Deformer: %d, "SubDeformer::Bone", "Cluster" {
                        Indexes: *2 { a: 0,1 }
                        Weights: *2 { a: 1,1 }
                        Transform: *16 { a: 1,0,0,0,0,1,0,0,0,0,1,0,%s,0,0,1 }
                        TransformLink: *16 { a: 1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1 }
                    }
                """.formatted(id, name, id + 1, name, id + 2, id + 3, offset));
        connections.append("""
                    C: "OO",%d,0
                    C: "OO",%d,%d
                    C: "OO",%d,%d
                    C: "OO",%d,%d
                    C: "OO",%d,%d
                """.formatted(id + 1, id, id + 1, id + 2, id, id + 3, id + 2, bone, id + 3));
    }
}
