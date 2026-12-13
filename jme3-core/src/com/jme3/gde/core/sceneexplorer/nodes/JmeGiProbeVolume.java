package com.jme3.gde.core.sceneexplorer.nodes;



import com.jme3.environment.gi.GiProbeVolume;

import com.jme3.math.Vector3f;

import org.openide.loaders.DataObject;

import org.openide.nodes.Sheet;

import org.openide.util.lookup.ServiceProvider;



/**

 * GI volume properties. Creation, reparenting and transforms use JmeNode's

 * existing undoable workflow. Coverage/count property setters invalidate old data.

 * Scale multiplies local Coverage; Probe counts controls density independently.

 * Rotation is unsupported. After a move/resize, rebake before expecting lighting.

 * Bake from the Properties inspector or Tools / Bake GI volume; save the scene

 * to persist completed probe data. The SDK applies valid data only while drawing.
 * EnvironmentLight specular GI intensity is a finite nonnegative runtime multiplier,
 * defaulting to 0.05. With EnvironmentLight, dynamic GI receivers apply it to
 * the combined local and distant reflection. Diffuse GI is unchanged.
 * Editing this value does not invalidate the bake; one restores unscaled reflections.

 */

@ServiceProvider(service = SceneExplorerNode.class)

public final class JmeGiProbeVolume extends JmeNode {

    private GiProbeVolume volume;



    public JmeGiProbeVolume() {

    }



    public JmeGiProbeVolume(GiProbeVolume volume, JmeSpatialChildren children) {

        super(volume, children);

        this.volume = volume;

        // The superclass may create its sheet before this field is assigned.

        refreshProperties();

    }



    @Override

    protected Sheet createSheet() {

        Sheet sheet = super.createSheet();

        if (volume != null) {

            Sheet.Set properties = Sheet.createPropertiesSet();

            properties.setName("giVolume");

            properties.setDisplayName("GI Light Probe Volume");

            properties.put(makeProperty(volume, Vector3f.class, "getCoverage", "setCoverage", "Coverage"));

            properties.put(makeProperty(volume, Vector3f.class, "getProbeCounts", "setProbeCounts", "Probe counts"));

            properties.put(makeProperty(volume, float.class, "getIntensity", "setIntensity", "GI intensity"));
            // 第一步：在 GI Light Probe Volume 属性中调整环境镜面 GI，默认 0.05。
            // 第二步：直接预览并保存 J3O；无需重新烘焙，也不需要设置材质参数。
            // 第三步：设为 1 恢复未缩放的环境反射；漫反射和局部反射探针不变。
            properties.put(environmentSpecularIntensityProperty());
            // Poll on the render thread and keep using the last bake until the new one succeeds.
            properties.put(makeProperty(volume, String.class, "getSkyBakeStatus", null, "Sky bake status"));

            org.openide.nodes.Node.Property<?> blending = makeProperty(volume, boolean.class,

                    "isStabilizedBlending", "setStabilizedBlending", "Stabilized probe blending");

            blending.setShortDescription("Smooth low-confidence probe mixing without rebaking. May reduce dark patches but increase light leaks. Disable to restore strict visibility.");

            properties.put(blending);

            // 第一步：默认八探针。第二步：按需开启宽邻域，保存 J3O 保留设置。

            // 第三步：关闭恢复八探针；不需要重新烘焙。

            org.openide.nodes.Node.Property<?> wide = makeProperty(volume, boolean.class,

                    "isWideProbeSampling", "setWideProbeSampling", "27-probe quality mode");

            wide.setShortDescription("Off by default: eight-probe mixing. Enable the more expensive 27-probe regular-grid stencil without rebaking. Ignored by surface layouts.");

            properties.put(wide);

            // 第一步：默认关闭以兼容旧 GI；第二步：曲面出现分面亮条时开启。
            // 第三步：关闭恢复旧平面修正；保存场景保留选项，无需重烘焙。
            org.openide.nodes.Node.Property<?> curved = makeProperty(volume, boolean.class,
                    "isCurvedReceiverCorrection", "setCurvedReceiverCorrection", "Curved receiver correction");
            curved.setShortDescription("Off by default: preserve the original receiver-plane projection. Enable to reduce smooth curved-surface GI seams. Eight-probe grids only; no rebake needed. Disable to restore old lighting.");
            properties.put(curved);

            org.openide.nodes.Node.Property<?> layout = makeProperty(volume, boolean.class,

                    "isSurfaceLayout", "setSurfaceLayout", "Surface probe layout");

            layout.setShortDescription("Free probes outside surfaces; replaces lattice interpolation. Requires rebaking. Counts set bin resolution and slot budget; no GI beyond local probe support.");

            properties.put(layout);

            properties.put(makeProperty(volume, float.class, "getFadeDistance", "setFadeDistance", "Boundary fade distance"));

            sheet.put(properties);

        }

        return sheet;

    }



    @Override

    public Class<?> getExplorerObjectClass() {

        return GiProbeVolume.class;

    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private org.openide.nodes.Node.Property<Float> environmentSpecularIntensityProperty() {
        try {
            var property = new com.jme3.gde.core.properties.SceneExplorerProperty(volume,
                    float.class, "getEnvironmentSpecularIntensity",
                    readOnly ? null : "setEnvironmentSpecularIntensity", this) {
                @Override
                public boolean canWrite() {
                    return !JmeGiProbeVolume.this.readOnly && super.canWrite();
                }

                @Override
                public void setValue(Object value) throws IllegalAccessException,
                        java.lang.reflect.InvocationTargetException {
                    if (!canWrite()) {
                        throw new IllegalAccessException("Read-only GI volume");
                    }
                    if (!(value instanceof Float) || !Float.isFinite((Float) value) || (Float) value < 0f) {
                        throw new IllegalArgumentException("Environment specular GI intensity must be finite and nonnegative");
                    }
                    super.setValue(value);
                }

                @Override
                public boolean supportsDefaultValue() {
                    return canWrite();
                }

                @Override
                public void restoreDefaultValue() throws IllegalAccessException,
                        java.lang.reflect.InvocationTargetException {
                    setValue(0.05f);
                }
            };
            property.setName("EnvironmentLight specular GI intensity");
            property.setShortDescription(">=0, default 0.05. With EnvironmentLight, dynamic Probe GI scales both sky "
                    + "and local reflections. Static lightmaps scale sky only. Diffuse is unchanged. "
                    + "Use 1 for unscaled reflections. No rebake required.");
            return property;
        } catch (NoSuchMethodException failure) {
            throw new IllegalStateException("The matching engine must provide GI environment specular intensity", failure);
        }
    }



    @Override

    public Class<?> getExplorerNodeClass() {

        return JmeGiProbeVolume.class;

    }



    @Override

    public org.openide.nodes.Node[] createNodes(Object key, DataObject file, boolean readOnly) {

        JmeSpatialChildren children = new JmeSpatialChildren((GiProbeVolume) key);

        children.setReadOnly(readOnly);

        children.setDataObject(file);

        return new org.openide.nodes.Node[]{new JmeGiProbeVolume((GiProbeVolume) key, children).setReadOnly(readOnly)};

    }

}
