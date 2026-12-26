package com.jme3.gde.core.scene;

import com.jme3.post.Filter;
import com.jme3.post.FilterPostProcessor;
import com.jme3.post.WorldSettings.DisplayOutput;
import com.jme3.post.filters.*;
import com.jme3.renderer.deferred.SSGIFilter;
import com.jme3.renderer.deferred.ScreenSpaceShadowFilter;
import com.jme3.math.Vector3f;
import com.jme3.texture.Image;
import com.jme3.renderer.Caps;
import com.jme3.renderer.rgi.RGIInterface;
import com.jme3.renderer.rgi.RGIRenderer;
import com.jme3.renderer.upscaling.TemporalUpscalingBackend;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Scene-owned HDR configuration with render-thread-only preview GPU state. Tone mapping
 * and FXAA start enabled; optional effects start disabled. A scene-owned FPP
 * or non-Lit diagnostic view bypasses this chain to avoid processing twice.
 * RGBA16F is preferred, RGBA32F is the fallback; unsupported GPUs bypass it.
 * This processor never attaches to GI capture viewports. Explicit edits snapshot
 * configuration into the active root WorldSettings for normal J3O serialization.
 * Modern preview defaults to histogram automatic exposure, multi-scale Bloom,
 * Neutral tone mapping and FXAA; AO stays optional. LegacyPipeline shows the old
 * fixed ToneMap+FXAA reference preset; modern controls keep their settings.
 * AntiAliasing: 0=off, 1=FXAA (default), 2=TAA. TAA runs first in single-sample
 * HDR; FXAA runs after tone mapping. The legacy reference retains fixed FXAA.
 * Removing/switching preview resets adaptation and releases inactive GPU targets.
 * <pre>
 * 第一步：展开 Scene Details 的 Post processing，默认启用 HDR、ToneMap 和 FXAA。
 * 第二步：勾选所需效果，展开各效果子分组，调整参数；关闭效果会保留其参数。
 * 第三步：关闭 Global HDR / FPP 进行原始结果对照，再开启恢复配置。
 * 第四步：展开 Exposure，调节 Compensation (EV)；+1 加倍、-1 减半，0 恢复。
 * 第五步：Automatic exposure 默认开启，Min/Max 限制曝光乘数的 EV 范围，非 EV100。
 * 第六步：AO 的 Show Only 输出不经过后续曝光、Bloom、调色；取消后自动恢复。
 * 第七步：勾选 Legacy reference 查看旧的固定 ToneMap+FXAA；取消恢复新链及参数。
 * 第八步：在延迟或 Forward 视口打开 FPP 的 SSGI，至少选中一个子项。
 * 第九步：保留 Specular GI 并关闭 Diffuse GI 可单独预览 SSR，关闭 SSGI 恢复。
 * 第十步：取消 Half resolution 使用全分辨率，重新勾选恢复默认。调节 Diffuse denoise passes（0–8），默认 1，设为 0 跳过降噪。
 * 第十一步：Temporal diffuse 和 Temporal reflections 默认开启，分别关闭即可释放对应历史。
 * Shader sRGB output 默认开启，关闭后优先使用硬件 sRGB。
 * 开启后先在线性浮点目标合成，再由 shader 编码读回；关闭恢复硬件 sRGB 目标。
 * SDR output dithering 默认勾选，缓解 SDR 输出中的色带；已有场景恢复保存的选择。
 * 这两项随 WorldSettings 保存。新场景的 Game display output 默认选择 SDR。
 * 选择 HDR (scRGB) 可在兼容的 Windows 3DViewer 中预览，游戏输出保存到 WorldSettings。
 * 新链支持曲线选择、饱和度、对比度和 RGB Gain，最后由呈现阶段编码一次。
 * Upscaling 默认 Off。FSR1 保留前置抗锯齿，FSR2、Vulkan FSR3/FSR4 和 SGSR2 自动旁路 TAA/FXAA。
 * FSR4 需要 Vulkan 1.2 以上及可用的 ML 后端。不满足条件时该项显示为灰色，保留场景选择。
 * 不支持时只暂停预览，保留场景的算法编号。关闭超分后恢复原选择。
 * 超分配置随 FPP 写入 WorldSettings，标准游戏挂载场景后恢复；需要配套 LWJGL3 引擎。
 * LWJGL3 和 Vulkan 的 SimpleApplication 窗口在场景挂载后使用已保存的两项设置。
 * 未保存的项沿用 AppSettings，移除场景后恢复应用设置或下一优先级场景的设置。
 * 抗锯齿分组选择 Off / FXAA / TAA；切换保留参数，TAA 从新历史开始。
 * 选择 TAA 后默认启用 HDR weighting，取消后恢复线性混合并重置历史。
 * 选择 TAA 或时序超分后，在 Post processing 的 Opaque velocity pass 选择速度生成方式。
 * 默认 GBufferPass；选择 Separate Pass 重新绘制不透明物体的速度，切回可恢复。
 * 保存场景后 TAA 和时序超分共用新选择，旧场景原有的 TAA 选项保留到首次切换。
 * 第八步：保存场景将 WorldSettings 写入 J3O；游戏加载并挂到 rootNode 后自动恢复。
 * 第九步：Exposure 勾选 Histogram adaptation，ToneMap 勾选 Film / combined LUT。
 * 新模式使用亮度上下限和 Film 参数；Combine LUTs 分组调节 Gamma、Offset 和分区增益。
 * 取消这两个开关恢复旧模式；旧场景不会自动迁移。外部 LUT 纹理由 Java API 设置。
 * 切换场景会恢复各自设置和曝光历史；旧场景未编辑时使用默认预览，不用于 GI 烘焙。
 * </pre>
 */
final class EditorPostProcessing {
    // Older engine exports only define FSR1 and FSR2.
    private static final UpscalingPass.Algorithm FSR3 = optionalAlgorithm("FSR3");
    private static final UpscalingPass.Algorithm SGSR2 = optionalAlgorithm("SGSR2");
    private static final UpscalingPass.Algorithm FSR4 = optionalAlgorithm("FSR4");
    private final SceneApplication app;
    private final Map<String, Double> options = new LinkedHashMap<>();
    private SceneRequest owner;
    private final Map<String, Filter> filters = new LinkedHashMap<>();
    private FilterPostProcessor processor;
    private FilterPostProcessor legacyProcessor;
    private boolean legacy;
    private float minEV = -8f;
    private float maxEV = 8f;
    private float speedUp = 3f;
    private float speedDown = 1f;
    private void migrateOption(String oldKey, String key) {
        Double value = options.remove(oldKey);
        if (value != null) {
            options.putIfAbsent(key, value);
        }
    }

    private Vector3f gain = new Vector3f(1, 1, 1);
    private boolean enabled = true;
    private boolean lit = true;
    private boolean supported = true;
    private boolean upscalingSupported = true;
    private Boolean fsr3Supported;
    private WeakReference<RGIInterface> fsr4Device = new WeakReference<>(null);
    private boolean fsr4Supported;
    private boolean sgsr2Supported;
    private Filter.CaptureSuspension unavailableUpscaling;
    private DisplayOutput gameDisplayOutput = DisplayOutput.Sdr;

    EditorPostProcessing(SceneApplication app) {
        this.app = app;
    }

    private static UpscalingPass.Algorithm optionalAlgorithm(String name) {
        for (var algorithm : UpscalingPass.Algorithm.values()) {
            if (algorithm.name().equals(name)) {
                return algorithm;
            }
        }
        return null;
    }

    private void create() {
        var caps = app.getRenderer().getCaps();
        upscalingSupported = caps.contains(Caps.GLSL430);
        // SGSR2 uses a half-float motion target and filtered scene history.
        sgsr2Supported = SGSR2 != null && upscalingSupported
                && caps.contains(Caps.HalfFloatColorBufferRGBA) && caps.contains(Caps.HalfFloatTextureFilter)
                && (PreviewRgi.active() == PreviewRgi.Backend.OpenGL || PreviewRgi.active() == PreviewRgi.Backend.Vulkan);
        supported = caps.contains(Caps.HalfFloatColorBufferRGBA)
                || caps.contains(Caps.FloatColorBufferRGBA);
        if (!supported) {
            return;
        }
        processor = new FilterPostProcessor(app.getAssetManager());
        processor.setFrameBufferFormat(caps.contains(Caps.HalfFloatColorBufferRGBA)
                ? Image.Format.RGBA16F : Image.Format.RGBA32F);
        processor.setNumSamples(1);
        add("TAA", new TemporalAAFilter(), false);
        add("ScreenSpaceShadow", new ScreenSpaceShadowFilter(), false);
        add("SSGI", new SSGIFilter(), false);
        add("SSAO", new HorizonAOFilter(), false);
        add("Fog", new FogFilter(), false);
        add("DepthOfField", new DepthOfFieldFilter(), false);
        add("Exposure", new AutoExposureFilter(), true);
        add("Bloom", new CinematicBloomFilter(), true);
        add("ToneMap", new ColorGradingFilter(), true);
        add("FXAA", new FXAAFilter(), true);
        add("Upscaling", new UpscalingPass(), false);
    }

    private void add(String key, Filter filter, boolean active) {
        filter.setEnabled(active);
        filters.put(key, filter);
        processor.addFilter(filter);
    }

    private boolean supportsFsr3() {
        if (FSR3 == null || !supported || !upscalingSupported || app == null
                || PreviewRgi.active() != PreviewRgi.Backend.Vulkan) {
            return false;
        }
        if (fsr3Supported == null) {
            fsr3Supported = findVulkanProvider(FSR3);
        }
        return fsr3Supported;
    }

    private boolean supportsFsr4() {
        if (FSR4 == null || !supported || !upscalingSupported || app == null
                || PreviewRgi.active() != PreviewRgi.Backend.Vulkan
                || !(app.getRenderer() instanceof RGIRenderer renderer)
                || app.getContext().getSettings().getVulkanApiVersion() < ((1 << 22) | (2 << 12))) {
            return false;
        }
        // PanelRenderer keeps its facade when replacing the Vulkan device.
        RGIInterface device = renderer.getRGI();
        if (fsr4Device.get() != device) {
            fsr4Supported = findVulkanProvider(FSR4);
            fsr4Device = new WeakReference<>(device);
        }
        return fsr4Supported;
    }

    private boolean findVulkanProvider(UpscalingPass.Algorithm algorithm) {
        try {
            for (TemporalUpscalingBackend backend : ServiceLoader.load(TemporalUpscalingBackend.class)) {
                try (backend) {
                    if (algorithm.name().equals(backend.getAlgorithmId()) && backend.supports(app.getRenderer())) {
                        return true;
                    }
                }
            }
        } catch (ServiceConfigurationError | LinkageError | RuntimeException error) {
            Logger.getLogger(EditorPostProcessing.class.getName()).log(Level.WARNING,
                    algorithm + " preview provider unavailable", error);
        }
        return false;
    }

    private void configureUpscaling(int mode) {
        UpscalingPass upscale = (UpscalingPass) filters.get("Upscaling");
        UpscalingPass.Algorithm algorithm = switch (mode) {
            case 0, 1 -> UpscalingPass.Algorithm.FSR1;
            case 2 -> UpscalingPass.Algorithm.FSR2;
            case 3 -> FSR3;
            case 4 -> SGSR2;
            case 5 -> FSR4;
            default -> null;
        };
        if (algorithm != null) {
            upscale.setAlgorithm(algorithm);
        }
        // Suspend only the preview. WorldSettings serializes the user's enabled preference.
        boolean active = mode != 0 && algorithm != null;
        boolean available = upscalingSupported && switch (mode) {
            case 3 -> supportsFsr3();
            case 4 -> sgsr2Supported;
            case 5 -> supportsFsr4();
            default -> true;
        };
        if (active && !available) {
            if (unavailableUpscaling == null) {
                unavailableUpscaling = upscale.suspendForCapture();
            }
        } else {
            releaseUpscalingSuspension();
        }
        upscale.setEnabled(active);
        ((TemporalAAFilter) filters.get("TAA")).resetHistory();
    }

    private void releaseUpscalingSuspension() {
        if (unavailableUpscaling != null) {
            unavailableUpscaling.close();
            unavailableUpscaling = null;
        }
    }

    void configure(String option, double value) {
        if (option.equals("GameDisplayOutput")) {
            gameDisplayOutput = value == 2 ? DisplayOutput.Hdr
                    : value == 1 ? DisplayOutput.Sdr : DisplayOutput.Application;
            return;
        }
        if (option.equals("FXAA") || option.equals("TAA")) {
            int mode = option.equals("TAA") ? 2 : 1;
            if (value != 0 || options.getOrDefault("AntiAliasing", 1d) == mode) {
                configure("AntiAliasing", value != 0 ? mode : 0);
            }
            return;
        }
        if (option.equals("TAABaseVelocity") && options.containsKey("OpaqueVelocityPass")) {
            // Once a shared choice exists, the legacy setter updates that choice.
            configure("OpaqueVelocityPass", value != 0 ? 0 : 1);
            return;
        }
        if (option.equals("OpaqueVelocityPass")) {
            options.remove("TAABaseVelocity");
        }
        if (!option.equals("Lit") && !option.equals("ResetExposure")) {
            options.put(option, value);
        }
        if (processor == null && supported) {
            create();
        }
        if (processor != null && option.equals("Upscaling")) {
            configureUpscaling((int) value);
        } else if (processor != null && option.equals("UpscalingScale")) {
            ((UpscalingPass) filters.get("Upscaling")).setRenderScale((float) value);
        } else if (processor != null && option.equals("UpscalingSharpness")) {
            ((UpscalingPass) filters.get("Upscaling")).setSharpness((float) value);
        } else if (processor != null && option.equals("AntiAliasing")) {
            filters.get("TAA").setEnabled(value == 2);
            filters.get("FXAA").setEnabled(value == 1);
            ((TemporalAAFilter) filters.get("TAA")).resetHistory();
        } else if (processor != null && option.equals("TAAHdrWeighting")) {
            ((TemporalAAFilter) filters.get("TAA")).setHdrWeighting(value != 0);
        } else if (processor != null && option.equals("TAACurrentWeight")) {
            ((TemporalAAFilter) filters.get("TAA")).setCurrentFrameWeight((float) value);
        } else if (processor != null && option.equals("OpaqueVelocityPass")) {
            boolean basePass = value == 0;
            ((TemporalAAFilter) filters.get("TAA")).setBasePassOutputsVelocity(basePass);
            ((UpscalingPass) filters.get("Upscaling")).setBasePassOutputsVelocity(basePass);
        } else if (processor != null && option.equals("TAABaseVelocity")) {
            // Old scenes used this only for TAA; FSR2 keeps the existing integrated opaque velocity default.
            ((TemporalAAFilter) filters.get("TAA")).setBasePassOutputsVelocity(value != 0);
        } else if (processor != null && option.equals("TAATransparentVelocity")) {
            ((TemporalAAFilter) filters.get("TAA")).setTranslucentVelocityEnabled(value != 0);
        } else if (processor != null && option.equals("TAAAlphaThreshold")) {
            ((TemporalAAFilter) filters.get("TAA")).setTranslucentAlphaThreshold((float) value);
        } else if (processor != null && option.equals("HistogramExposure")) {
            ((AutoExposureFilter) filters.get("Exposure")).setMode(value != 0
                    ? AutoExposureFilter.Mode.SceneHistogram : AutoExposureFilter.Mode.Legacy);
        } else if (processor != null && java.util.Set.of("MinBrightness", "MaxBrightness", "HistogramMin", "HistogramMax", "TransitionDistance", "LowPercent", "HighPercent").contains(option)) {
            AutoExposureFilter exposure = (AutoExposureFilter) filters.get("Exposure");
            double min = options.getOrDefault("MinBrightness", .03d);
            double max = Math.max(min, options.getOrDefault("MaxBrightness", 2d));
            options.put("MaxBrightness", max);
            exposure.setBrightnessRange((float) min, (float) max);
            min = options.getOrDefault("HistogramMin", -8d);
            max = Math.max(min + .01, options.getOrDefault("HistogramMax", 4d));
            options.put("HistogramMax", max);
            exposure.setHistogramRange((float) min, (float) max);
            exposure.setTransitionDistance(options.getOrDefault("TransitionDistance", 1.5d).floatValue());
            double low = options.getOrDefault("LowPercent", .1d);
            double high = Math.max(low + .01, options.getOrDefault("HighPercent", .9d));
            options.put("HighPercent", high);
            exposure.setPercentiles((float) low, (float) high);
        } else if (processor != null && (option.equals("FilmLutTonemap") || option.startsWith("Film")
                || option.equals("Temperature") || option.equals("Tint") || option.equals("BlueCorrection") || option.equals("ExpandGamut")
                || option.startsWith("GradingGamma") || option.startsWith("GradingOffset")
                || option.startsWith("ShadowGain") || option.startsWith("MidtoneGain") || option.startsWith("HighlightGain"))) {
            configureGrading();
        } else if (option.equals("LegacyPipeline")) {
            legacy = value != 0;
        } else if (option.equals("Enabled")) {
            enabled = value != 0;
        } else if (option.equals("Lit")) {
            lit = value != 0;
        } else if (processor != null && option.equals("ExposureCompensation")) {
            ((AutoExposureFilter) filters.get("Exposure")).setExposureCompensation((float) value);
        } else if (processor != null && option.equals("BloomIntensity")) {
            ((CinematicBloomFilter) filters.get("Bloom")).setIntensity((float) value);
        } else if (processor != null && option.equals("WhitePoint")) {
            ((ColorGradingFilter) filters.get("ToneMap")).setWhitePoint((float) value);
        } else if (processor != null && option.equals("BloomThreshold")) {
            ((CinematicBloomFilter) filters.get("Bloom")).setThreshold((float) value);
        } else if (processor != null && option.equals("BloomSoftKnee")) {
            ((CinematicBloomFilter) filters.get("Bloom")).setSoftKnee((float) value);
        } else if (processor != null && option.equals("BloomScatter")) {
            ((CinematicBloomFilter) filters.get("Bloom")).setScatter((float) value);
        } else if (processor != null && option.equals("ResetExposure")) {
            ((AutoExposureFilter) filters.get("Exposure")).resetHistory();
        } else if (processor != null && option.equals("AutomaticExposure")) {
            ((AutoExposureFilter) filters.get("Exposure")).setAutomatic(value != 0);
        } else if (processor != null && option.equals("ExposureMin")) {
            minEV = Math.min((float) value, maxEV);
            options.put(option, (double) minEV);
            ((AutoExposureFilter) filters.get("Exposure")).setExposureRange(minEV, maxEV);
        } else if (processor != null && option.equals("ExposureMax")) {
            maxEV = Math.max((float) value, minEV);
            options.put(option, (double) maxEV);
            ((AutoExposureFilter) filters.get("Exposure")).setExposureRange(minEV, maxEV);
        } else if (processor != null && option.equals("ExposureSpeedUp")) {
            speedUp = (float) value;
            ((AutoExposureFilter) filters.get("Exposure")).setAdaptationSpeeds(speedUp, speedDown);
        } else if (processor != null && option.equals("ExposureSpeedDown")) {
            speedDown = (float) value;
            ((AutoExposureFilter) filters.get("Exposure")).setAdaptationSpeeds(speedUp, speedDown);
        } else if (processor != null && option.equals("FilmicCurve")) {
            ((ColorGradingFilter) filters.get("ToneMap")).setCurve(value != 0
                    ? ColorGradingFilter.Curve.Filmic : ColorGradingFilter.Curve.Neutral);
        } else if (processor != null && option.equals("Saturation")) {
            ((ColorGradingFilter) filters.get("ToneMap")).setSaturation((float) value);
        } else if (processor != null && option.equals("Contrast")) {
            ((ColorGradingFilter) filters.get("ToneMap")).setContrast((float) value);
        } else if (processor != null && option.startsWith("Gain")) {
            if (option.equals("GainRed")) {
                gain.x = (float) value;
            } else if (option.equals("GainGreen")) {
                gain.y = (float) value;
            } else if (option.equals("GainBlue")) {
                gain.z = (float) value;
            }
            ((ColorGradingFilter) filters.get("ToneMap")).setGain(gain);
        } else if (processor != null && option.equals("FXAASubPixelShift")) {
            ((FXAAFilter) filters.get("FXAA")).setSubPixelShift((float) value);
        } else if (processor != null && option.equals("FXAASpanMax")) {
            ((FXAAFilter) filters.get("FXAA")).setSpanMax((float) value);
        } else if (processor != null && option.equals("FXAAReduceMul")) {
            ((FXAAFilter) filters.get("FXAA")).setReduceMul((float) value);
        } else if (processor != null && option.equals("FXAAVxOffset")) {
            ((FXAAFilter) filters.get("FXAA")).setVxOffset((float) value);
        } else if (processor != null && option.equals("ContactLength")) {
            ((ScreenSpaceShadowFilter) filters.get("ScreenSpaceShadow")).setLength((float) value);
        } else if (processor != null && option.equals("ContactThickness")) {
            ((ScreenSpaceShadowFilter) filters.get("ScreenSpaceShadow")).setThickness((float) value);
        } else if (processor != null && option.equals("ContactStrength")) {
            ((ScreenSpaceShadowFilter) filters.get("ScreenSpaceShadow")).setStrength((float) value);
        } else if (processor != null && option.equals("ContactSteps")) {
            ((ScreenSpaceShadowFilter) filters.get("ScreenSpaceShadow")).setSteps((int) value);
        } else if (processor != null && option.equals("SsgiHalfResolution")) {
            ((SSGIFilter) filters.get("SSGI")).setHalfResolution(value != 0);
        } else if (processor != null && option.equals("SsgiTemporalDiffuse")) {
            ((SSGIFilter) filters.get("SSGI")).setTemporalDiffuse(value != 0);
        } else if (processor != null && option.equals("SsgiTemporal")) {
            ((SSGIFilter) filters.get("SSGI")).setTemporalReflections(value != 0);
        } else if (processor != null && option.equals("SsgiHiZ")) {
            ((SSGIFilter) filters.get("SSGI")).setHiZEnabled(value != 0);
        } else if (processor != null && option.equals("DiffuseGI")) {
            ((SSGIFilter) filters.get("SSGI")).setDiffuseGI(value != 0);
        } else if (processor != null && option.equals("SpecularGI")) {
            ((SSGIFilter) filters.get("SSGI")).setSpecularGI(value != 0);
        } else if (processor != null && option.equals("SsgiDenoise")) {
            ((SSGIFilter) filters.get("SSGI")).setDiffuseDenoisePasses((int) value);
        } else if (processor != null && option.equals("SsgiRadius")) {
            ((SSGIFilter) filters.get("SSGI")).setRadius((float) value);
        } else if (processor != null && option.equals("SsgiIntensity")) {
            ((SSGIFilter) filters.get("SSGI")).setIntensity((float) value);
        } else if (processor != null && option.equals("SsgiDistance")) {
            ((SSGIFilter) filters.get("SSGI")).setMaxDistance((float) value);
        } else if (processor != null && option.equals("SsgiSteps")) {
            ((SSGIFilter) filters.get("SSGI")).setMaxSteps((int) value);
        } else if (processor != null && option.equals("SSAORadius")) {
            ((HorizonAOFilter) filters.get("SSAO")).setRadius((float) value);
        } else if (processor != null && option.equals("SSAOIntensity")) {
            ((HorizonAOFilter) filters.get("SSAO")).setIntensity((float) value);
        } else if (processor != null && option.equals("SSAOBias")) {
            ((HorizonAOFilter) filters.get("SSAO")).setBias((float) value);
        } else if (processor != null && option.equals("FogDensity")) {
            ((FogFilter) filters.get("Fog")).setFogDensity((float) value);
        } else if (processor != null && option.equals("FogDistance")) {
            ((FogFilter) filters.get("Fog")).setFogDistance((float) value);
        } else if (processor != null && option.equals("FocusDistance")) {
            ((DepthOfFieldFilter) filters.get("DepthOfField")).setFocusDistance((float) value);
        } else if (processor != null && option.equals("FocusRange")) {
            ((DepthOfFieldFilter) filters.get("DepthOfField")).setFocusRange((float) value);
        } else if (processor != null && option.equals("DofBlurScale")) {
            ((DepthOfFieldFilter) filters.get("DepthOfField")).setBlurScale((float) value);
        } else if (processor != null && option.equals("DofBlurThreshold")) {
            ((DepthOfFieldFilter) filters.get("DepthOfField")).setBlurThreshold((float) value);
        } else if (processor != null && option.equals("SSAOOnly")) {
            ((HorizonAOFilter) filters.get("SSAO")).setShowOnly(value != 0);
        } else if (processor != null && option.equals("DofDebug")) {
            ((DepthOfFieldFilter) filters.get("DepthOfField")).setDebugUnfocus(value != 0);
        } else if (processor != null && (option.equals("FogRed") || option.equals("FogGreen") || option.equals("FogBlue"))) {
            FogFilter fog = (FogFilter) filters.get("Fog");
            com.jme3.math.ColorRGBA color = fog.getFogColor().clone();
            if (option.equals("FogRed")) {
                color.r = (float) value;
            } else if (option.equals("FogGreen")) {
                color.g = (float) value;
            } else {
                color.b = (float) value;
            }
            fog.setFogColor(color);
        } else if (filters.containsKey(option)) {
            filters.get(option).setEnabled(value != 0);
        }
    }

    private Vector3f optionVector(String prefix, double fallback) {
        return new Vector3f(options.getOrDefault(prefix + "Red", fallback).floatValue(),
                options.getOrDefault(prefix + "Green", fallback).floatValue(),
                options.getOrDefault(prefix + "Blue", fallback).floatValue());
    }

    private void configureGrading() {
        ColorGradingFilter grade = (ColorGradingFilter) filters.get("ToneMap");
        grade.setCurve(options.getOrDefault("FilmLutTonemap", 0d) != 0 ? ColorGradingFilter.Curve.FilmLut
                : options.getOrDefault("FilmicCurve", 0d) != 0 ? ColorGradingFilter.Curve.Filmic
                : ColorGradingFilter.Curve.Neutral);
        grade.setFilm(options.getOrDefault("FilmSlope", .88d).floatValue(),
                options.getOrDefault("FilmToe", .55d).floatValue(),
                options.getOrDefault("FilmShoulder", .26d).floatValue(),
                options.getOrDefault("FilmBlackClip", 0d).floatValue(),
                options.getOrDefault("FilmWhiteClip", .04d).floatValue());
        grade.setWhiteBalance(options.getOrDefault("Temperature", 6500d).floatValue(),
                options.getOrDefault("Tint", 0d).floatValue());
        grade.setExpandGamut(options.getOrDefault("ExpandGamut", 1d).floatValue());
        grade.setBlueCorrection(options.getOrDefault("BlueCorrection", .6d).floatValue());
        grade.setGamma(optionVector("GradingGamma", 1d));
        grade.setOffset(optionVector("GradingOffset", 0d));
        grade.setTonalGains(optionVector("ShadowGain", 1d), optionVector("MidtoneGain", 1d),
                optionVector("HighlightGain", 1d));
    }

    private void ensureLegacy() {
        if (legacy && legacyProcessor == null && supported) {
            legacyProcessor = new FilterPostProcessor(app.getAssetManager());
            legacyProcessor.setFrameBufferFormat(app.getRenderer().getCaps().contains(Caps.HalfFloatColorBufferRGBA)
                    ? Image.Format.RGBA16F : Image.Format.RGBA32F);
            legacyProcessor.addFilter(new ToneMapFilter());
            legacyProcessor.addFilter(new FXAAFilter());
        }
    }

    void open(SceneRequest request) {
        close();
        options.put("SrgbOutputDithering", 1d);
        owner = request;
        enabled = true;
        legacy = false;
        minEV = -8;
        maxEV = 8;
        speedUp = 3;
        speedDown = 1;
        gain = new Vector3f(1, 1, 1);
        supported = true;
        create();
        if (request.getRootNode() != null) {
            var settings = request.getRootNode().getControl(com.jme3.post.WorldSettings.class);
            if (settings != null) {
                gameDisplayOutput = settings.getDisplayOutput();
                // Restore the pair before replaying either endpoint, so map insertion
                // order cannot clamp a previously valid exposure range.
                minEV = settings.getEditorOptions().getOrDefault("ExposureMin", -8d).floatValue();
                maxEV = settings.getEditorOptions().getOrDefault("ExposureMax", 8d).floatValue();
                options.putAll(settings.getEditorOptions());
                if (options.containsKey("OpaqueVelocityPass")) {
                    options.remove("TAABaseVelocity");
                }
                migrateOption("UE\u0034Exposure", "HistogramExposure");
                migrateOption("UE\u0034Tonemap", "FilmLutTonemap");
                for (var entry : new LinkedHashMap<>(options).entrySet()) {
                    if (!entry.getKey().equals("FXAA") && !entry.getKey().equals("TAA")) {
                        configure(entry.getKey(), entry.getValue());
                    }
                }
                configure("AntiAliasing", options.getOrDefault("AntiAliasing",
                        options.getOrDefault("TAA", 0d) != 0 ? 2d
                        : options.getOrDefault("FXAA", 1d) != 0 ? 1d : 0d));
                options.remove("FXAA");
                options.remove("TAA");
                enabled = settings.isEnabled();
                options.put("Enabled", enabled ? 1d : 0d);
            }
        }
    }

    Map<String, Double> options() {
        Map<String, Double> snapshot = new LinkedHashMap<>(options);
        snapshot.put("PostProcessingSupported", supported ? 1d : 0d);
        snapshot.put("Fsr3Supported", supportsFsr3() ? 1d : 0d);
        snapshot.put("Sgsr2Supported", sgsr2Supported ? 1d : 0d);
        snapshot.put("Fsr4Supported", supportsFsr4() ? 1d : 0d);
        // Never serialize a device capability, a failure or a running counter.
        if (app != null && app.getContext() instanceof PreviewPanelsContext panels) {
            panels.frameGenerationStatus(app.previewPanel(), snapshot);
            if (options.getOrDefault("Upscaling", 0d) != 3d) {
                snapshot.put("FrameGenerationReason", 1d);
                snapshot.put("FrameGenerationSupported", 0d);
            } else if (snapshot.get("FrameGenerationSupported") == 1d) {
                if (!supportsFsr3() || !upscalingSupported) {
                    snapshot.put("FrameGenerationReason", 4d);
                    snapshot.put("FrameGenerationSupported", 0d);
                } else if (processor == null || !app.getViewPort().getProcessors().contains(processor)
                        || processor.getFinalOutputFrameBuffer() != null) {
                    snapshot.put("FrameGenerationReason", 8d);
                    snapshot.put("FrameGenerationSupported", 0d);
                }
            }
        } else {
            snapshot.put("FrameGenerationSupported", 0d);
            snapshot.put("FrameGenerationReason", 2d);
        }
        snapshot.put("GameDisplayOutput", gameDisplayOutput == DisplayOutput.Hdr ? 2d
                : gameDisplayOutput == DisplayOutput.Sdr ? 1d : 0d);
        return snapshot;
    }

    void saveSettings(SceneRequest request) throws java.io.IOException {
        saveSettings(request, false);
    }

    void saveSettings(SceneRequest request, boolean displayOnly) throws java.io.IOException {
        if (owner != request || request.getRootNode() == null || (!displayOnly && processor == null)) {
            return;
        }
        var root = request.getRootNode();
        var settings = root.getControl(com.jme3.post.WorldSettings.class);
        boolean added = settings == null;
        if (added) {
            settings = new com.jme3.post.WorldSettings();
        }
        if (!displayOnly) {
            ensureLegacy();
            settings.setPostProcessing(legacy ? legacyProcessor : processor, options);
            settings.setEnabled(enabled);
        }
        settings.setDisplayOutput(gameDisplayOutput);
        if (added) {
            root.addControl(settings);
        }
    }

    void close() {
        if (app.getContext() instanceof PreviewPanelsContext panels) {
            panels.setFrameGeneration(app.previewPanel(), app.getViewPort(), null, false);
        }
        app.setPreviewPresentation(true, false, false);
        for (FilterPostProcessor chain : new FilterPostProcessor[]{processor, legacyProcessor}) {
            if (chain != null && app.getViewPort().getProcessors().contains(chain)) {
                app.getViewPort().removeProcessor(chain);
            }
        }
        releaseUpscalingSuspension();
        fsr3Supported = null;
        sgsr2Supported = false;
        processor = null;
        legacyProcessor = null;
        filters.clear();
        options.clear();
        gameDisplayOutput = DisplayOutput.Sdr;
        owner = null;
    }

    void sync() {
        app.setPreviewPresentation(options.getOrDefault("ShaderSrgbOutput", 1d) != 0,
                options.getOrDefault("SrgbOutputDithering", 1d) != 0,
                supported && owner != null && gameDisplayOutput == DisplayOutput.Hdr);
        if (owner == null) {
            return;
        }
        if (processor == null && supported) {
            create();
        }
        if (processor == null) {
            return;
        }
        var view = app.getViewPort();
        ensureLegacy();
        FilterPostProcessor selected = legacy ? legacyProcessor : processor;
        FilterPostProcessor inactive = legacy ? processor : legacyProcessor;
        if (inactive != null && view.getProcessors().contains(inactive)) {
            view.removeProcessor(inactive);

        }
        boolean other = false;
        for (var candidate : view.getProcessors()) {
            if (candidate instanceof FilterPostProcessor && candidate != selected) {
                other = true;
            }
        }
        boolean attached = view.getProcessors().contains(selected);
        boolean wanted = enabled && lit && !other;
        if (attached && !wanted) {
            view.removeProcessor(selected);

        } else if (!attached && wanted) {
            ((AutoExposureFilter) filters.get("Exposure")).resetHistory();
            view.addProcessor(selected);
        }
        if (app.getContext() instanceof PreviewPanelsContext panels) {
            boolean generate = wanted && !legacy && options.getOrDefault("FrameGeneration", 0d) != 0
                    && options.getOrDefault("Upscaling", 0d) == 3d && unavailableUpscaling == null
                    && processor.getFinalOutputFrameBuffer() == null;
            panels.setFrameGeneration(app.previewPanel(), view, (UpscalingPass) filters.get("Upscaling"), generate);
        }
    }
}
