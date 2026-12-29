package com.jme3.gde.core.scene.lightmapper;

/**
 * Immutable parameters for one offline bake. The probe workflow and runtime
 * WorldSettings flags are independent. AO writes white-sky irradiance.
 * The optional direct bands cover static shadow-casting directional lights
 * supported by JME. Local lights contribute to diffuse bounces, with live direct light.
 * OpenGL hemicube is the compatibility default. Alpha cutouts are shared
 * within each GL context using the base texture, opacity and cutoff. A second
 * context gets its own GPU resources and reads only completed bounces.
 * OpenGL BVH is opt-in. It batches cosine-weighted rays in a single desktop
 * GL 3.2 context per worker. It uses rays, not hemicube interpolation, to
 * control quality. It requires sufficient texture-buffer capacity and two
 * float color outputs. If unavailable, select CPU BVH or OpenGL hemicube.
 * All workers run off the editor thread. Changing integrator requires a rebake.
 * OpenGL always rejects invalid interior samples on closed outward-facing
 * components and fills contact edges within the original UV topology.
 * This also applies to AO, independently of post-filtering and UV padding.
 * The opt-in OpenGL softening filter runs after all bounces. Changing it
 * invalidates transport reuse. CPU BVH and AO ignore this option.
 * Static terrain uses the complete LOD0 grid with the same UV2 for all LODs.
 * <pre>{@code
 * // 第一步：在 SceneComposer 展开 Baked Lightmaps，选 Radiosity。
 * // 第二步：选 High，保留现有 UV2，缺失时由 SDK 建立独立副本。
 * BakeSettings high = BakeSettings.defaults();
 * // 可选：大型场景选择 Preview 和 OpenGL BVH，先用每纹素 16 条射线。
 * // OpenGL BVH 在同一遍 GPU 射线采样中计算辐照度和方向，勾选 Soften indirect 可柔化结果。
 * // 如需原来的积分方式，改回 OpenGL hemicube 后重新烘焙。两种结果的采样噪声不同。
 * // 仅 OpenGL hemicube 支持 Two OpenGL contexts。显存不足可取消勾选，或改用 CPU BVH。
 * // 使用 OpenGL hemicube 重新烘焙即可修补封闭物体接触处的背面漏光，可复用已有 UV2。
 * // 可选：使用 OpenGL hemicube 时勾选 Soften indirect (OpenGL) 柔化间接光。
 * // 要恢复清晰版本，取消勾选并再次烘焙。CPU BVH 的降噪保持不变。
 * // 第三步：按 Bake Lightmaps。可取消，成功后 Ctrl+Z 撤销、Ctrl+S 保存。
 * // 第四步：切回 Probe GI 可继续使用原来的 Apply / Regen Lightmaps。
 * }</pre>
 */
public record BakeSettings(boolean openGl, boolean ao, int resolution, int hemisphere,
        int bounces, int interpolation, int rays, float threshold, float near, float far,
        boolean sun, boolean point, boolean spot, boolean emissive, boolean sky, float fallbackSky,
        boolean indirect, boolean direct, boolean directional, boolean dilation, boolean seams,
        boolean mipmaps, boolean incremental, boolean regenerateUv, boolean dualGl,
        boolean softenGl, boolean gpuBvh) {

    /** Existing callers keep the hemicube integrator when OpenGL is requested. */
    public BakeSettings(boolean openGl, boolean ao, int resolution, int hemisphere,
            int bounces, int interpolation, int rays, float threshold, float near, float far,
            boolean sun, boolean point, boolean spot, boolean emissive, boolean sky, float fallbackSky,
            boolean indirect, boolean direct, boolean directional, boolean dilation, boolean seams,
            boolean mipmaps, boolean incremental, boolean regenerateUv, boolean dualGl, boolean softenGl) {
        this(openGl, ao, resolution, hemisphere, bounces, interpolation, rays, threshold, near, far,
                sun, point, spot, emissive, sky, fallbackSky, indirect, direct, directional, dilation,
                seams, mipmaps, incremental, regenerateUv, dualGl, softenGl, false);
    }

    /** Preserve the original constructor and unfiltered OpenGL default. */
    public BakeSettings(boolean openGl, boolean ao, int resolution, int hemisphere,
            int bounces, int interpolation, int rays, float threshold, float near, float far,
            boolean sun, boolean point, boolean spot, boolean emissive, boolean sky, float fallbackSky,
            boolean indirect, boolean direct, boolean directional, boolean dilation, boolean seams,
            boolean mipmaps, boolean incremental, boolean regenerateUv, boolean dualGl) {
        this(openGl, ao, resolution, hemisphere, bounces, interpolation, rays, threshold, near, far,
                sun, point, spot, emissive, sky, fallbackSky, indirect, direct, directional, dilation,
                seams, mipmaps, incremental, regenerateUv, dualGl, false);
    }

    public BakeSettings {
        if (gpuBvh && (!openGl || dualGl)) {
            throw new IllegalArgumentException("OpenGL BVH requires one OpenGL context.");
        }
        if (resolution < 64 || resolution > 4096 || Integer.bitCount(resolution) != 1
                || hemisphere < 16 || hemisphere > 512 || Integer.bitCount(hemisphere) != 1
                || bounces < 1 || bounces > 16 || interpolation < 0 || interpolation > 8
                || rays < 1 || rays > 8192 || !(near > 0 && far > near && Float.isFinite(far))
                || !(threshold >= 0 && Float.isFinite(threshold))
                || !(fallbackSky >= 0 && Float.isFinite(fallbackSky))) {
            throw new IllegalArgumentException("Invalid resolution, sampling or camera settings");
        }
        if (!ao && !indirect && !sky && !direct) {
            throw new IllegalArgumentException("Enable sky, indirect or direct lighting.");
        }
        if (direct && (!sun || ao)) {
            throw new IllegalArgumentException("Direct bands require directional lights and Radiosity mode.");
        }
    }

    /** High quality with linear output, seam stitching and safe mipmaps. */
    public static BakeSettings defaults() {
        return new BakeSettings(true, false, 512, 64, 3, 2, 64, .01f, .001f, 100f,
                true, true, true, true, true, 0f, true, false, true, true, true, true, true, false, false);
    }

    int flags() {
        return (openGl ? 1 : 0) | (ao ? 2 : 0) | (directional ? 4 : 0)
                | (sky ? 8 : 0) | (indirect ? 16 : 0) | (emissive ? 32 : 0)
                | (openGl && dualGl ? 64 : 0)
                | (openGl && !ao && (indirect || sky) && softenGl ? 128 : 0)
                | (gpuBvh ? 256 : 0);
    }
}
