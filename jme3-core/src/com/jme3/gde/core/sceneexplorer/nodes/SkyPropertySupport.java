package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.environment.sky.AtmosphereSettings;
import com.jme3.environment.sky.SkySettings;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import org.openide.nodes.Sheet;

/** Shared property views of engine-owned, J3O-persisted sky source settings. */
final class SkyPropertySupport {
    private SkyPropertySupport() {
    }

    static void add(AbstractSceneExplorerNode owner, Sheet sheet, SkySettings settings, boolean custom) {
        Sheet.Set source = Sheet.createPropertiesSet();
        source.setName(custom ? "EnvironmentSource" : "SkySource");
        source.setDisplayName(custom ? "Custom environment source" : "Sky");
        if (!custom) {
            put(owner, source, settings, SkySettings.Mode.class, "Mode", "Sky mode");
        }
        put(owner, source, settings, Quaternion.class, "Rotation", "Source rotation");
        put(owner, source, settings, float.class, "Intensity", "Source intensity");
        if (!custom && settings.getMode() == SkySettings.Mode.SolidColor) {
            put(owner, source, settings, ColorRGBA.class, "Color", "Linear HDR color");
        }
        if (custom || settings.getMode() == SkySettings.Mode.Texture) {
            put(owner, source, settings, SkySettings.TextureMode.class, "TextureMode", "Texture layout");
            if (settings.getTextureMode() == SkySettings.TextureMode.SixFaces) {
                putTexture(owner, source, settings, "PositiveX", "+X texture");
                putTexture(owner, source, settings, "NegativeX", "-X texture");
                putTexture(owner, source, settings, "PositiveY", "+Y texture (top)");
                putTexture(owner, source, settings, "NegativeY", "-Y texture (bottom)");
                putTexture(owner, source, settings, "PositiveZ", "+Z texture");
                putTexture(owner, source, settings, "NegativeZ", "-Z texture");
            } else {
                putTexture(owner, source, settings, "Texture", "HDRI / Cubemap");
            }
        }
        sheet.put(source);
        if (!custom && (settings.getMode() == SkySettings.Mode.Procedural
                || settings.getMode() == SkySettings.Mode.PhysicalAtmosphere)) {
            Sheet.Set atmosphere = Sheet.createPropertiesSet();
            atmosphere.setName("SkyAtmosphere");
            atmosphere.setDisplayName(settings.getMode() == SkySettings.Mode.Procedural ? "Preetham sky" : "Physical atmosphere");
            AtmosphereSettings value = settings.getAtmosphere();
            put(owner, atmosphere, settings, SkySettings.SunMode.class, "SunMode", "Sun binding");
            if (settings.getSunMode() == SkySettings.SunMode.DirectionalLight) {
                try {
                    atmosphere.put(new SkySunLightProperty(settings, owner));
                } catch (NoSuchMethodException error) {
                    throw new IllegalStateException(error);
                }
            } else if (settings.getSunMode() == SkySettings.SunMode.Manual) {
                putAtmosphere(owner, atmosphere, value, float.class, "SunElevationDegrees", "Sun elevation (degrees)");
                putAtmosphere(owner, atmosphere, value, float.class, "SunAzimuthDegrees", "Sun azimuth (degrees)");
                putAtmosphere(owner, atmosphere, value, Vector3f.class, "SunDirection", "Direction to sun");
                putAtmosphere(owner, atmosphere, value, float.class, "SunIntensity", "Sun intensity");
                putAtmosphere(owner, atmosphere, value, Vector3f.class, "SunColor", "Sun color");
            }
            putAtmosphere(owner, atmosphere, value, float.class, "SunAngularRadius", "Sun angular radius (radians)");
            putAtmosphere(owner, atmosphere, value, float.class, "Turbidity", "Turbidity");
            if (settings.getMode() == SkySettings.Mode.Procedural) {
                putAtmosphere(owner, atmosphere, value, float.class, "Rayleigh", "Rayleigh strength");
                putAtmosphere(owner, atmosphere, value, float.class, "MieCoefficient", "Mie coefficient");
            }
            if (settings.getMode() == SkySettings.Mode.PhysicalAtmosphere) {
                putAtmosphere(owner, atmosphere, value, float.class, "PlanetRadius", "Planet radius (km)");
                putAtmosphere(owner, atmosphere, value, float.class, "AtmosphereHeight", "Atmosphere height (km)");
                putAtmosphere(owner, atmosphere, value, Vector3f.class, "RayleighScattering", "Rayleigh scattering (1/km)");
                putAtmosphere(owner, atmosphere, value, float.class, "RayleighScaleHeight", "Rayleigh scale height (km)");
                putAtmosphere(owner, atmosphere, value, float.class, "MieScattering", "Mie scattering (1/km)");
                putAtmosphere(owner, atmosphere, value, float.class, "MieAbsorption", "Mie absorption (1/km)");
                putAtmosphere(owner, atmosphere, value, float.class, "MieScaleHeight", "Mie scale height (km)");
                putAtmosphere(owner, atmosphere, value, float.class, "MieG", "Mie anisotropy");
                putAtmosphere(owner, atmosphere, value, Vector3f.class, "OzoneAbsorption", "Ozone absorption (1/km)");
                putAtmosphere(owner, atmosphere, value, float.class, "OzoneCenterHeight", "Ozone center height (km)");
                putAtmosphere(owner, atmosphere, value, float.class, "OzoneWidth", "Ozone half width (km)");
                putAtmosphere(owner, atmosphere, value, Vector3f.class, "GroundAlbedo", "Ground albedo");
                putAtmosphere(owner, atmosphere, value, float.class, "WorldUnitsPerKilometer", "World units per km");
                putAtmosphere(owner, atmosphere, value, float.class, "AerialPerspectiveDistance", "Aerial perspective distance (km)");
                put(owner, atmosphere, settings, String.class, "LutAssetPath", "LUT asset path");
                putAtmosphere(owner, atmosphere, value, int.class, "TransmittanceWidth", "Transmittance width");
                putAtmosphere(owner, atmosphere, value, int.class, "TransmittanceHeight", "Transmittance height");
                putAtmosphere(owner, atmosphere, value, int.class, "MultiScatteringSize", "Multiple scattering size");
                putAtmosphere(owner, atmosphere, value, int.class, "TransmittanceSamples", "Transmittance samples");
                putAtmosphere(owner, atmosphere, value, int.class, "ScatteringSamples", "Scattering samples");
                putAtmosphere(owner, atmosphere, value, int.class, "MultiScatteringSamples", "Multiple scattering directions");
            }
            sheet.put(atmosphere);
        }
    }

    private static void put(AbstractSceneExplorerNode owner, Sheet.Set set, SkySettings settings,
            Class<?> type, String property, String label) {
        set.put(owner.makeEmbedProperty(settings, SkySettings.class, type, "get" + property, "set" + property, label));
    }

    private static void putTexture(AbstractSceneExplorerNode owner, Sheet.Set set, SkySettings settings,
            String property, String label) {
        try {
            set.put(new SkyTextureProperty(settings, owner, property, label));
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void putAtmosphere(AbstractSceneExplorerNode owner, Sheet.Set set, AtmosphereSettings settings,
            Class<?> type, String property, String label) {
        set.put(owner.makeEmbedProperty(settings, AtmosphereSettings.class, type,
                "get" + property, "set" + property, label));
    }
}
