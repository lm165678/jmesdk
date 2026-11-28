package com.jme3.gde.terraineditor.sky;

import com.jme3.asset.AssetManager;
import com.jme3.asset.TextureKey;
import com.jme3.environment.sky.AtmosphereSettings;
import com.jme3.environment.sky.SkySettings;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.texture.Texture;

/** Immutable wizard input; asset loading belongs to the scene render thread. */
final class SkyCreationOptions {
    final SkySettings.Mode mode;
    final SkySettings.TextureMode textureMode;
    final String[] textures;
    final ColorRGBA color;
    final float turbidity;
    final float sunElevation;
    final SkySettings.SunMode sunMode;

    SkyCreationOptions(SkySettings.Mode mode, SkySettings.TextureMode textureMode,
            String[] textures, ColorRGBA color, float turbidity, float sunElevation, SkySettings.SunMode sunMode) {
        this.mode = mode;
        this.textureMode = textureMode;
        this.textures = textures.clone();
        this.color = color.clone();
        this.turbidity = turbidity;
        this.sunElevation = sunElevation;
        this.sunMode = sunMode;
    }

    SkySettings createSettings(AssetManager assets) {
        SkySettings settings = new SkySettings();
        settings.setMode(mode);
        settings.setColor(color);
        settings.setTextureMode(textureMode);
        settings.setSunMode(sunMode);
        if (mode == SkySettings.Mode.Texture) {
            if (textureMode == SkySettings.TextureMode.SixFaces) {
                settings.setPositiveX(load(assets, textures[1], false));
                settings.setNegativeX(load(assets, textures[2], false));
                settings.setPositiveY(load(assets, textures[3], false));
                settings.setNegativeY(load(assets, textures[4], false));
                settings.setPositiveZ(load(assets, textures[5], false));
                settings.setNegativeZ(load(assets, textures[6], false));
            } else {
                settings.setTexture(load(assets, textures[0], textureMode == SkySettings.TextureMode.CubeMap));
            }
        }
        AtmosphereSettings atmosphere = new AtmosphereSettings();
        atmosphere.setTurbidity(turbidity);
        float radians = sunElevation * com.jme3.math.FastMath.DEG_TO_RAD;
        atmosphere.setSunDirection(new Vector3f(com.jme3.math.FastMath.cos(radians),
                com.jme3.math.FastMath.sin(radians), 0));
        settings.setAtmosphere(atmosphere);
        return settings;
    }

    private static Texture load(AssetManager assets, String name, boolean cubeMap) {
        TextureKey key = new TextureKey(name, true);
        key.setGenerateMips(false);
        if (cubeMap) {
            key.setTextureTypeHint(Texture.Type.CubeMap);
        }
        return assets.loadTexture(key);
    }
}
