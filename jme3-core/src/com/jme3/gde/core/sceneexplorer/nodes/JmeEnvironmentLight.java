package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.environment.EnvironmentLightControl;
import com.jme3.light.EnvironmentLight;
import com.jme3.scene.Spatial;
import org.openide.nodes.PropertySupport;
import org.openide.nodes.Sheet;

/**
 * Scene environment lighting, independent from the visible background mode.
 * 第一步：选择 EnvironmentLight，Source mode 选择 FollowSky、Custom 或 Off。
 * 第二步：Custom 中设置 HDRI、Cubemap 或六个独立方向纹理；FollowSky 使用配对 Sky。
 * 第三步：Off 只关闭光照贡献，保留组件、参数和绑定；恢复原模式可继续使用。
 * 第四步：Ctrl+S 保存 J3O。纹理内容原地修改后点击 Refresh maps。
 * Property edits and capture requests are queued to the scene thread. Sky and
 * EnvironmentLight deletion uses one paired undo operation, matched by identity.
 */
@org.openide.util.lookup.ServiceProvider(service = SceneExplorerNode.class)
public class JmeEnvironmentLight extends JmeLight {
    protected EnvironmentLight environmentLight;

    public JmeEnvironmentLight() {
    }

    public JmeEnvironmentLight(Spatial spatial, EnvironmentLight light) {
        super(spatial, light);
        environmentLight = light;
        setName("EnvironmentLight");
    }

    @Override
    protected Sheet createSheet() {
        Sheet sheet = super.createSheet();
        if (environmentLight == null) {
            return sheet;
        }
        Sheet.Set lighting = Sheet.createPropertiesSet();
        lighting.setName(EnvironmentLight.class.getName());
        lighting.setDisplayName("EnvironmentLight");
        lighting.put(makeEmbedProperty(environmentLight, EnvironmentLight.class, EnvironmentLight.SourceMode.class,
                "getSourceMode", "setSourceMode", "Source mode"));
        lighting.put(makeEmbedProperty(environmentLight, EnvironmentLight.class, float.class,
                "getIntensity", "setIntensity", "Environment intensity (>=0)"));
        lighting.put(makeEmbedProperty(environmentLight, EnvironmentLight.class, boolean.class,
                "isDiffuseEnabled", "setDiffuseEnabled", "Diffuse enabled"));
        EnvironmentLightControl control = findEnvironmentControl();
        if (control != null) {
            lighting.put(makeEmbedProperty(control, EnvironmentLightControl.class, int.class,
                    "getResolution", "setResolution", "Capture resolution"));
            lighting.put(new PropertySupport.ReadWrite<String>("refresh", String.class, "Refresh maps", "Recapture the selected environment source") {
                @Override
                public String getValue() {
                    return "Refresh";
                }
                @Override
                public java.beans.PropertyEditor getPropertyEditor() {
                    return new JmeEnvironmentLightButtonProperty(JmeEnvironmentLight.this, getSpatial());
                }
                @Override
                public void setValue(String value) {
                }
            });
        }
        sheet.put(lighting);
        if (environmentLight.getSourceMode() == EnvironmentLight.SourceMode.Custom) {
            SkyPropertySupport.add(this, sheet, environmentLight.getCustomSource(), true);
        }
        return sheet;
    }

    EnvironmentLightControl findEnvironmentControl() {
        EnvironmentLightControl[] result = {null};
        getSpatial().depthFirstTraversal(child -> {
            EnvironmentLightControl control = child.getControl(EnvironmentLightControl.class);
            if (control != null && control.getLight() == environmentLight) {
                result[0] = control;
            }
        });
        return result[0];
    }

    public EnvironmentLight getEnvironmentLight() {
        return environmentLight;
    }

    @Override
    public void propertyChange(String type, String name, Object before, Object after) {
        super.propertyChange(type, name, before, after);
        if (!com.jme3.gde.core.properties.SceneExplorerProperty.PROP_INIT_CHANGE.equals(type)
                && ("Source mode".equals(name) || "Texture layout".equals(name))) {
            com.jme3.gde.core.scene.SceneApplication.getApplication().enqueue(() -> {
                java.awt.EventQueue.invokeLater(() -> setSheet(createSheet()));
                return null;
            });
        }
    }

    @Override
    public Class getExplorerObjectClass() {
        return EnvironmentLight.class;
    }

    @Override
    public Class getExplorerNodeClass() {
        return JmeEnvironmentLight.class;
    }

}
