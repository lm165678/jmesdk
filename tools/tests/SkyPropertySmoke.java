package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.environment.sky.SkySettings;
import com.jme3.light.EnvironmentLight;
import com.jme3.light.SkyLight;
import com.jme3.scene.Node;
import javax.swing.SwingUtilities;
import org.openide.nodes.Children;
import org.openide.nodes.Sheet;

/** Verifies real property reflection and legacy explorer routing on EDT. */
public final class SkyPropertySmoke {
    private SkyPropertySmoke() {
    }

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SourceOwner owner = new SourceOwner();
            for (SkySettings.Mode mode : SkySettings.Mode.values()) {
                SkySettings source = new SkySettings();
                source.setMode(mode);
                for (SkySettings.TextureMode layout : SkySettings.TextureMode.values()) {
                    source.setTextureMode(layout);
                    Sheet sheet = Sheet.createDefault();
                    SkyPropertySupport.add(owner, sheet, source, false);
                    require(sheet.get("SkySource") != null, "Missing sky source group");
                    if (mode == SkySettings.Mode.Texture && layout == SkySettings.TextureMode.SixFaces) {
                        for (String face : new String[]{"+X texture", "-X texture", "+Y texture (top)",
                            "-Y texture (bottom)", "+Z texture", "-Z texture"}) {
                            require(sheet.get("SkySource").get(face) != null, "Missing independently editable face " + face);
                        }
                    }
                }
            }
            SkySettings sunSource = new SkySettings();
            sunSource.setMode(SkySettings.Mode.PhysicalAtmosphere);
            sunSource.setSunMode(SkySettings.SunMode.DirectionalLight);
            Sheet boundSun = Sheet.createDefault();
            SkyPropertySupport.add(owner, boundSun, sunSource, false);
            require(boundSun.get("SkyAtmosphere").get("Sun light") != null, "Missing explicit sun picker");
            sunSource.setSunMode(SkySettings.SunMode.Manual);
            Sheet manualSun = Sheet.createDefault();
            SkyPropertySupport.add(owner, manualSun, sunSource, false);
            require(manualSun.get("SkyAtmosphere").get("Sun elevation (degrees)") != null, "Missing manual elevation");
            require(manualSun.get("SkyAtmosphere").get("Sun azimuth (degrees)") != null, "Missing manual azimuth");
            EnvironmentLight light = new EnvironmentLight();
            JmeEnvironmentLight explorer = new JmeEnvironmentLight(new Node("Owner"), light);
            require("EnvironmentLight".equals(explorer.getName()), "Incorrect component display name");
            light.setSourceMode(EnvironmentLight.SourceMode.Custom);
            require(explorer.createSheet().get("EnvironmentSource") != null, "Missing Custom source properties");
            light.setSourceMode(EnvironmentLight.SourceMode.Off);
            require(explorer.createSheet().get("EnvironmentSource") == null, "Off must hide retained Custom source fields");
            SkyLight legacy = new SkyLight();
            JmeSkyLight compatibility = new JmeSkyLight(new Node("Legacy owner"), legacy);
            require(compatibility.getSkyLight() == legacy, "Compatibility node replaced original light identity");
            require("EnvironmentLight".equals(compatibility.getName()), "Old SkyLight displayed obsolete component name");
        });
        System.out.println("SKY_PROPERTY_SMOKE_PASS");
    }

    private static final class SourceOwner extends AbstractSceneExplorerNode {
        SourceOwner() {
            super(Children.LEAF);
        }

        @Override
        public Class getExplorerObjectClass() {
            return SkySettings.class;
        }
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
