package com.jme3.gde.scenecomposer.gizmo;

import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.FastMath;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.VertexBuffer;
import com.jme3.scene.control.AbstractControl;
import com.jme3.scene.control.FogVolume;
import com.jme3.scene.debug.WireBox;

/** Shows the local unit bounds in the editor, including when global fog is disabled. */
final class FogVolumeGizmo extends AbstractControl {
    private static final Mesh BOX = new WireBox(1f, 1f, 1f);
    private static final Mesh ELLIPSOID = rings();

    private final Spatial source;
    private final FogVolume volume;
    private final Vector3f translation = new Vector3f();
    private final Vector3f scale = new Vector3f();
    private final Quaternion rotation = new Quaternion();
    private final Geometry marker;

    private FogVolumeGizmo(Spatial source, FogVolume volume, Geometry marker) {
        this.source = source;
        this.volume = volume;
        this.marker = marker;
    }

    static Spatial create(AssetManager assets, Spatial source, FogVolume volume) {
        Geometry marker = new Geometry("Fog Volume Bounds", mesh(volume));
        Material material = new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md");
        material.setColor("Color", new ColorRGBA(0.43f, 0.75f, 0.86f, 1f));
        marker.setMaterial(material);
        marker.setShadowMode(RenderQueue.ShadowMode.Off);
        marker.addControl(new FogVolumeGizmo(source, volume, marker));
        return marker;
    }

    @Override
    protected void controlUpdate(float tpf) {
        Node parent = marker.getParent();
        if (parent != null) {
            parent.worldToLocal(source.getWorldTranslation(), translation);
            rotation.set(parent.getWorldRotation()).inverseLocal().multLocal(source.getWorldRotation());
            scale.set(source.getWorldScale()).divideLocal(parent.getWorldScale());
            marker.setLocalTranslation(translation);
            marker.setLocalRotation(rotation);
            marker.setLocalScale(scale);
        }
        Mesh wanted = mesh(volume);
        if (marker.getMesh() != wanted) {
            marker.setMesh(wanted);
        }
    }

    @Override
    protected void controlRender(RenderManager manager, ViewPort view) {
    }

    private static Mesh mesh(FogVolume volume) {
        return volume.getShape() == FogVolume.Shape.Box ? BOX : ELLIPSOID;
    }

    private static Mesh rings() {
        int sides = 32;
        float[] positions = new float[3 * sides * 3];
        short[] indices = new short[3 * sides * 2];
        for (int axis = 0; axis < 3; axis++) {
            for (int i = 0; i < sides; i++) {
                int point = axis * sides + i;
                float angle = FastMath.TWO_PI * i / sides;
                positions[3 * point + (axis + 1) % 3] = FastMath.cos(angle);
                positions[3 * point + (axis + 2) % 3] = FastMath.sin(angle);
                indices[2 * point] = (short) point;
                indices[2 * point + 1] = (short) (axis * sides + (i + 1) % sides);
            }
        }
        Mesh mesh = new Mesh();
        mesh.setMode(Mesh.Mode.Lines);
        mesh.setBuffer(VertexBuffer.Type.Position, 3, positions);
        mesh.setBuffer(VertexBuffer.Type.Index, 2, indices);
        mesh.updateBound();
        mesh.setStatic();
        return mesh;
    }
}
