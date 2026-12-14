package com.jme3.gde.core.scene.processors;

import com.jme3.asset.AssetManager;
import com.jme3.gde.core.scene.processors.PreviewDebugProcessor.Mode;
import com.jme3.light.LightList;
import com.jme3.material.Material;
import com.jme3.material.Technique;
import com.jme3.math.ColorRGBA;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.gpuscene.GpuSceneGeometry;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.texture.Texture;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Render-thread override for a single editor viewport. The source geometry
 * remains the draw owner, including its mesh, instance buffers and transforms.
 * No material is ever installed on the edited scene.
 */
final class PreviewDiagnosticMaterial extends Material {
    private static final String UNSHADED = "Common/MatDefs/Misc/Unshaded.j3md";
    private static final String NORMALS = "Common/MatDefs/Misc/ShowNormals.j3md";

    private final AssetManager assets;
    private final Node root;
    private final Material[] normals = new Material[2];
    private final Material[] wire = new Material[2];
    private final Map<Material, Material> unlit = new WeakHashMap<>();
    private Mode mode;
    private LightmapMipDebug mip;
    private Technique active;

    PreviewDiagnosticMaterial(AssetManager assets, Node root) {
        super(assets, UNSHADED);
        this.assets = assets;
        this.root = root;
    }

    void select(Mode mode, LightmapMipDebug mip) {
        this.mode = mode;
        this.mip = mip;
    }

    @Override
    public void render(Geometry geometry, LightList lights, RenderManager manager) {
        // GPU Scene packets are detached from their scene graph parents.
        Material source = geometry.getMaterial();
        Material selected = source;
        if (geometry instanceof GpuSceneGeometry || geometry.hasAncestor(root)) {
            selected = switch (mode) {
                case Normals -> shared(normals, source, false);
                case Wireframe -> shared(wire, source, true);
                case Unlit -> unlit(source);
                case LightmapMip -> mip.material(geometry);
                default -> source;
            };
        }
        selected.render(geometry, lights, manager);
        // RenderManager queries the actual technique after a forced draw.
        active = selected.getActiveTechnique();
    }

    @Override
    public Technique getActiveTechnique() {
        return active;
    }

    private Material shared(Material[] variants, Material source, boolean wireframe) {
        int index = Boolean.TRUE.equals(source.getParamValue("UseInstancing")) ? 1 : 0;
        Material material = variants[index];
        if (material == null) {
            material = new Material(assets, wireframe ? UNSHADED : NORMALS);
            if (wireframe) {
                material.setColor("Color", ColorRGBA.Cyan);
                material.getAdditionalRenderState().setWireframe(true);
            }
            if (index != 0) {
                material.setBoolean("UseInstancing", true);
            }
            variants[index] = material;
        }
        return material;
    }

    private Material unlit(Material source) {
        Material target = unlit.get(source);
        if (target == null) {
            target = new Material(assets, UNSHADED);
            unlit.put(source, target);
        }
        boolean instanced = Boolean.TRUE.equals(source.getParamValue("UseInstancing"));
        if (instanced != Boolean.TRUE.equals(target.getParamValue("UseInstancing"))) {
            target.setBoolean("UseInstancing", instanced);
        }
        Object tint = first(source, "BaseColor", "Diffuse", "Color");
        ColorRGBA color = tint instanceof ColorRGBA value ? value : ColorRGBA.White;
        if (!color.equals(target.getParamValue("Color"))) {
            target.setColor("Color", color.clone());
        }
        Object map = first(source, "BaseColorMap", "DiffuseMap", "ColorMap");
        Texture texture = map instanceof Texture value ? value : null;
        if (texture != target.getParamValue("ColorMap")) {
            if (texture == null) {
                target.clearParam("ColorMap");
            } else {
                target.setTexture("ColorMap", texture);
            }
        }
        return target;
    }

    private static Object first(Material material, String first, String second, String third) {
        Object value = material.getParamValue(first);
        if (value == null) {
            value = material.getParamValue(second);
        }
        return value != null ? value : material.getParamValue(third);
    }
}
