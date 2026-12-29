/*
 * Copyright (c) 2009-2026 jMonkeyEngine All rights reserved. <p/>
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * * Redistributions of source code must retain the above copyright notice,
 * this list of conditions and the following disclaimer. <p/> * Redistributions
 * in binary form must reproduce the above copyright notice, this list of
 * conditions and the following disclaimer in the documentation and/or other
 * materials provided with the distribution. <p/> * Neither the name of
 * 'jMonkeyEngine' nor the names of its contributors may be used to endorse or
 * promote products derived from this software without specific prior written
 * permission. <p/> THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND
 * CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT
 * NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A
 * PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS;
 * OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 * WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR
 * OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF
 * ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.core.scene;

import com.jme3.app.LegacyApplication;
import com.jme3.app.StatsView;
import com.jme3.asset.AssetManager;
import com.jme3.bullet.BulletAppState;
import com.jme3.environment.EnvironmentCamera;
import com.jme3.font.BitmapFont;
import com.jme3.font.BitmapText;
import com.jme3.gde.core.Installer;
import com.jme3.gde.core.assets.AssetData;
import com.jme3.gde.core.assets.AssetDataObject;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.scene.controller.AbstractCameraController;
import com.jme3.gde.core.scene.processors.WireProcessor;
import com.jme3.gde.core.scene.state.NormalViewState;
import com.jme3.gde.core.scene.instances.InstanceBatch;
import com.jme3.gde.core.scene.instances.InstanceOptions;
import com.jme3.gde.core.sceneexplorer.nodes.NodeUtility;
import com.jme3.gde.core.sceneviewer.SceneViewerTopComponent;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.gde.core.util.notify.MessageType;
import com.jme3.gde.core.util.notify.NotifyUtil;
import com.jme3.input.FlyByCamera;
import com.jme3.input.MouseInput;
import com.jme3.input.controls.MouseAxisTrigger;
import com.jme3.input.controls.MouseButtonTrigger;
import com.jme3.light.LightProbe;
import com.jme3.light.PointLight;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.post.WorldSettings;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ProjectRenderSettings;
import com.jme3.renderer.ViewPort;
import com.jme3.renderer.queue.RenderQueue.Bucket;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.plugins.sdf.SDFGISettings;
import com.jme3.scene.world.WorldNode;
import com.jme3.scene.Spatial;
import com.jme3.scene.Spatial.CullHint;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeCanvasContext;
import com.jme3.system.awt.AwtPanel;
import com.jme3.system.awt.AwtPanelsContext;
import com.jme3.system.awt.PaintMode;
import com.jme3.util.SkyFactory;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.spi.project.LookupProvider;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.NotifyDescriptor.Confirmation;
import org.openide.awt.HtmlBrowser;
import org.openide.loaders.DataObject;
import org.openide.util.Exceptions;
import org.openide.util.HelpCtx;
import org.openide.util.Lookup;
import org.openide.util.NbPreferences;
import org.openide.util.lookup.Lookups;

/**
 *
 * @author normenhansen
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public class SceneApplication extends LegacyApplication implements LookupProvider {

    private static final Logger logger = Logger.getLogger(SceneApplication.class.getName());
    private static boolean failMessageShown = false;
    private final ColorRGBA backgroundColor = new ColorRGBA().setAsSrgb(0.25f, 0.25f, 0.25f, 1.0f);
    private PointLight camLight;
    private static volatile SceneApplication application;

    public static SceneApplication getApplication() {
        if (application == null) {
            application = new SceneApplication();
        }
        return application;
    }

    /**
     * Returns the existing editor renderer, or null before its first use.
     * 第一步：文件监听器调用 getExistingApplication；为空时直接返回，避免保存文本时启动 GL。
     * 第二步：存在时通过 enqueue 提交场景和 GPU 操作，并在任务中复查当前 SceneRequest。
     * This accessor starts no renderer and grants no scene-thread ownership.
     * The returned application may be closing; callers must guard its lifecycle.
     *
     * @return the current application, or null if it has not been created
     */
    public static SceneApplication getExistingApplication() {
        return application;
    }
    protected Node rootNode = new Node("Root Node") {
        @Override
        public boolean removeFromParent() {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message("Trying to remove main RootNode!"));
            return false;
        }
    };
    protected Node guiNode = new Node("Gui Node");
    private Node statsGuiNode = new Node("Stats Gui Node");
    protected Node toolsNode = new Node("Tools Node");
    private SceneCameraController camController;
    private AbstractCameraController activeCamController = null;

    protected float secondCounter = 0.0f;
    protected BitmapText fpsText;
    protected StatsView statsView;
    protected FlyByCamera flyCam;
    protected boolean showSettings = true;
    private volatile SceneRequest currentSceneRequest;
    private volatile SceneOpenPresentation openingScene;
    private ConcurrentLinkedQueue<SceneListener> listeners = new ConcurrentLinkedQueue<>();
    private ScenePreviewProcessor previewProcessor;
    private ApplicationLogHandler logHandler = new ApplicationLogHandler();
    private WireProcessor wireProcessor;
    private String lastError = "";
    private boolean started = false;
    private boolean initFailed = false;
    private volatile AwtPanel panel;
    private ViewPort overlayView;
    private ViewPort editorToolsView;
    private EditorToolDepth editorToolDepth;
    boolean useCanvas = false;
    private final boolean renderDocEnabled;
    private BulletAppState physicsState;
    private PhysicsPreview physicsPreview;
    private volatile DataObject physicsPreviewAsset;
    private boolean savingSceneBeforeClose;
    private final EditorCollisionSync editorCollisionSync = new EditorCollisionSync(rootNode);
    private Thread thread;
    private NodeSyncAppState nodeSync;
    private FakeApplication fakeApp;
    private com.jme3.light.SkyLight pbrLightProbe;
    private Spatial pbrSky;
    private com.jme3.light.SkyLight thumbnailLightProbe;

    /** Session-only local shadow policy. Project is the default on scene open. */
    public enum ShadowPreviewMode {
        Project, Traditional, Tiled
    }

    private volatile ShadowPreviewMode shadowPreviewMode = ShadowPreviewMode.Project;
    private volatile boolean projectTileBasedShadows;
    private volatile boolean tileBasedShadowMapVisible;
    private com.jme3.shadow.TiledShadowDebug tileBasedShadowDebug;

    public ShadowPreviewMode getShadowPreviewMode() {
        return shadowPreviewMode;
    }

    /** Requested preview path before device capability and light visibility checks. */
    public boolean isTileBasedShadowPreview() {
        return shadowPreviewMode == ShadowPreviewMode.Project
                ? projectTileBasedShadows : shadowPreviewMode == ShadowPreviewMode.Tiled;
    }

    public boolean isTileBasedShadowMapVisible() {
        return tileBasedShadowMapVisible;
    }

    /** Explicit preview override retained for existing callers. */
    public void setTileBasedShadowPreview(boolean enabled, boolean showAtlas) {
        setTileBasedShadowPreview(enabled ? ShadowPreviewMode.Tiled : ShadowPreviewMode.Traditional, showAtlas);
    }

    /**
     * Called on the EDT. Preview overrides never change project settings or lights.
     * 第一步：在 Visualize → TileBasedShadows 选择跟随项目、普通或分块阴影。
     * 第二步：项目已启用或临时选择分块时，勾选 TileBasedShadowMap 查看左下角图集。
     * 第三步：切到普通时隐藏图集，切回分块可继续对比。跟随项目恢复最新配置。
     */
    public void setTileBasedShadowPreview(ShadowPreviewMode mode, boolean showAtlas) {
        shadowPreviewMode = java.util.Objects.requireNonNull(mode);
        tileBasedShadowMapVisible = showAtlas;
        enqueuePreviewTask(() -> {
            applyShadowPreview();
            return null;
        });
    }

    private void applyShadowPreview() {
        var shadows = renderManager.getShadowManager(viewPort);
        if (shadowPreviewMode == ShadowPreviewMode.Project) {
            shadows.clearTileBasedShadowsOverride();
        } else {
            shadows.setTileBasedShadowsEnabled(shadowPreviewMode == ShadowPreviewMode.Tiled);
        }
        boolean show = tileBasedShadowMapVisible && shadows.isTileBasedShadowsEnabled();
        if (show && tileBasedShadowDebug == null) {
            tileBasedShadowDebug = new com.jme3.shadow.TiledShadowDebug(assetManager, viewPort);
            guiViewPort.addProcessor(tileBasedShadowDebug);
        } else if (!show && tileBasedShadowDebug != null) {
            guiViewPort.removeProcessor(tileBasedShadowDebug);
            tileBasedShadowDebug = null;
        }
    }

    private void resetProjectRenderSettings() {
        ProjectRenderSettings.apply(viewPort, new java.util.Properties());
        projectTileBasedShadows = false;
        shadowPreviewMode = ShadowPreviewMode.Project;
        tileBasedShadowMapVisible = false;
        applyShadowPreview();
    }

    private volatile boolean gBufferVisible;
    private com.jme3.gde.core.scene.processors.GBufferPreview gBufferPreview;

    public boolean isGBufferVisible() {
        return gBufferVisible;
    }

    /** EDT-safe toggle. A diagnostic processor copies real deferred buffers on GPU;
     * disabling releases them. Forward displays black placeholders; rendering paths
     * are never changed by this toggle. No scene data is saved.
     * 第一步：Visualize 勾选 GBuffer；第二步：取消勾选恢复普通预览。
     */
    public void setGBufferVisible(boolean visible) {
        enqueue(() -> {
            if (gBufferVisible == visible) {
                return null;
            }
            gBufferVisible = visible;
            if (visible) {
                gBufferPreview = new com.jme3.gde.core.scene.processors.GBufferPreview(assetManager);
                viewPort.addProcessor(gBufferPreview);
            } else if (gBufferPreview != null) {
                viewPort.removeProcessor(gBufferPreview);
                gBufferPreview = null;
            }
            return null;
        });
    }

    private final GiPreview giPreview = new GiPreview();
    private final SdfGiPreview sdfGiPreview = new SdfGiPreview();
    private final VirtualTexturePreview vtPreview = new VirtualTexturePreview(giPreview::restoreMaterial);
    private volatile boolean vtPreviewEnabled;
    private boolean vtPageOverlay;
    private volatile boolean litPreview = true;
    private long renderSettingsVersion;

    /**
     * Editor commands see source materials, including saves, undo and copies.
     * The preview resumes only after the queued commands have drained.
     * Runnable submissions also pass through this overload in LegacyApplication.
     */
    @Override
    public <V> Future<V> enqueue(Callable<V> command) {
        return super.enqueue(() -> {
            giPreview.beforeSceneTask();
            vtPreview.beforeSceneTask();
            return command.call();
        });
    }

    /**
     * Queues viewer settings or detached asset work without interrupting VT.
     * Use enqueue for anything that reads, changes or copies scene materials.
     * Both run on the render thread. Never wait for the result on the EDT.
     * <pre>{@code
     * // 第一步：仅在独立预览上执行渲染任务，不访问编辑中的模型。
     * app.enqueuePreviewTask(() -> {
     *     app.getRenderManager().preloadScene(detachedModel);
     *     return null;
     * });
     * // 第二步：需要读取或编辑场景时改用普通队列，自动恢复原材质。
     * app.enqueue(() -> geometry.setMaterial(editedMaterial));
     * }</pre>
     */
    public <V> Future<V> enqueuePreviewTask(Callable<V> command) {
        return super.enqueue(command);
    }

    /**
     * Resolve a preview material for editor properties without parking VT.
     * Outside VT the input is returned unchanged. Read on the scene thread
     * and queue edits with enqueue so undo records the source material.
     * <pre>{@code
     * // 第一步：属性同步时读取模型定义的材质。
     * Material source = SceneApplication.getSourceMaterial(geometry.getMaterial());
     * // 第二步：提交修改时使用场景队列。
     * app.enqueue(() -> geometry.setMaterial(editedMaterial));
     * }</pre>
     */
    public static Material getSourceMaterial(Material material) {
        SceneApplication app = application;
        return app == null ? material : app.vtPreview.sourceMaterial(material);
    }

    /**
     * Reload the open project's render defaults after Apply. IO stays off
     * the EDT and the render thread. A later selection supersedes pending IO.
     * 第一步：在项目属性 → Render 下选择 Shadows、DepthPrePass 或 RayFlux。第二步：应用后刷新当前场景。
     */
    public void refreshRenderSettings(org.netbeans.api.project.Project project) {
        enqueue(() -> {
            SceneRequest request = currentSceneRequest;
            if (request != null && request.getManager() != null
                    && request.getManager().getProject() == project) {
                loadRenderSettings(request);
            }
            return null;
        });
    }

    private void loadRenderSettings(SceneRequest request) {
        long version = ++renderSettingsVersion;
        var assets = request.getManager();
        if (assets != null) {
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                var renderDefaults = ProjectRenderSettings.load(assets);
                var sdfgi = SDFGISettings.load(assets, true);
                enqueuePreviewTask(() -> {
                    if (currentSceneRequest == request && version == renderSettingsVersion) {
                        ProjectRenderSettings.apply(viewPort, renderDefaults);
                        projectTileBasedShadows = viewPort.isProjectTileBasedShadowsEnabled();
                        applyShadowPreview();
                        sdfGiPreview.configure(sdfgi);
                    }
                    return null;
                });
            });
        }
    }

    /** Temporary controls for the 3DViewer. See {@link SdfGiPreview} for usage and restoration. */
    public SdfGiPreview getSdfGiPreview() {
        return sdfGiPreview;
    }

    /**
     * Render-thread only. 第一步：View 选择 VT Pages。第二步：回到 Lit 恢复原预览状态。
     */
    public void setVtPageOverlay(boolean enabled) {
        setPreviewMaterialMode(true, enabled);
    }

    /**
     * Render thread, between frames. Diagnostic views pause VT without
     * changing the user's checkbox or the project's runtime setting.
     * 第一步：普通诊断视图传入 false, false。第二步：回到 Lit 传入 true, false，
     * 或用 true, true 在 Lit 上显示 VT Pages。
     */
    public void setPreviewMaterialMode(boolean lit, boolean enabled) {
        litPreview = lit;
        if (!lit) {
            giPreview.beforeSceneTask();
            vtPreview.suspend();
        }
        vtPageOverlay = enabled;
        if (!enabled && !vtPreviewEnabled) {
            vtPreview.close();
        }
    }

    /**
     * Temporary 3DViewer preview, initially off. Called on EDT, applied at a
     * render boundary. Active bindings persist until a scene command, a
     * diagnostic view, a scene change or shutdown restores ordinary materials.
     * VT Pages temporarily requests preview even when this flag is off.
     * Without usable page packs the original materials remain active.
     * <pre>
     * // 第一步：在 Asset Browser 生成 DDS 或场景的 VT 页包。
     * // 第二步：打开场景，勾选 Virtual textures (preview)。
     * SceneApplication.getApplication().setVtPreviewEnabled(true);
     * // 第三步：取消勾选可关闭预览，更新了页包可重新打开。
     * SceneApplication.getApplication().setVtPreviewEnabled(false);
     * </pre>
     */
    public void setVtPreviewEnabled(boolean enabled) {
        vtPreviewEnabled = enabled;
        if (!enabled) {
            enqueuePreviewTask(() -> {
                if (!vtPageOverlay) {
                    giPreview.beforeSceneTask();
                    vtPreview.close();
                }
                return null;
            });
        }
    }

    public boolean isVtPreviewEnabled() {
        return vtPreviewEnabled;
    }

    /** Short toolbar state for the EDT. See setPreviewMaterialMode for the render-thread controls. */
    public String getVtPreviewLabel() {
        return !litPreview && vtPreviewEnabled ? "VT paused" : vtPreview.label();
    }

    public String getVtPreviewStatus() {
        if (!litPreview && vtPreviewEnabled) {
            return "VT paused in diagnostic view. Select Lit or VT Pages.";
        }
        return vtPreview.status();
    }
    /** Editor-only probe layer policy; never serialized into a scene. */
    public enum ProbeDisplayMode {
        AUTO, COARSE, FINE
    }

    private volatile ProbeDisplayMode probeDisplayMode = ProbeDisplayMode.AUTO;
    private volatile boolean giVolumesVisible = true;
    private volatile boolean giPreviewEnabled = true;

    /** Returns the last atlas error, or an empty string. */
    /** Returns the resident bake, including streamed data, or null until it is
     * ready. Use it on the render thread for this frame without disposing it.
     */
    public com.jme3.environment.gi.GiProbeData getGiProbePreviewData(
            com.jme3.environment.gi.GiProbeVolume volume) {
        return giPreview.getProbeData(volume);
    }

    /** Returns the editor probe display policy, initially AUTO. */
    public ProbeDisplayMode getProbeDisplayMode() {
        return probeDisplayMode;
    }

    /**
     * EDT-safe diagnostic selection. AUTO shows published fine regions and coarse
     * fallback elsewhere. FINE marks unloaded fine positions gray rather than
     * forcing I/O; COARSE shows only the fallback. Single-layer bakes keep their
     * original layout in every mode. Lighting and saved J3O data are unchanged.
     * <pre>
     * // 第一步：Visualize → Probe display，默认 Auto 跟随细块驻留。
     * // 第二步：选择 Coarse 或 Fine 固定显示层级，灰色表示尚未加载，浅蓝色表示有效粗层，绿色表示有效细层。
     * // 第三步：选择 Auto 恢复；Show probe volumes 独立控制整体显隐。
     * </pre>
     */
    public void setProbeDisplayMode(ProbeDisplayMode mode) {
        probeDisplayMode = java.util.Objects.requireNonNull(mode);
    }

    /** Borrow published fine payloads on the render thread for this frame only. */
    public java.util.List<com.jme3.environment.gi.GiProbeStreamer.ResidentBrick> getGiProbePreviewBricks(
            com.jme3.environment.gi.GiProbeVolume volume) {
        return giPreview.getProbeBricks(volume);
    }

    public String getGiPreviewStatus() {
        return giPreview.getStatus();
    }

    /** Shows preview helpers by default. This does not affect GI lighting. */
    public boolean isGiVolumesVisible() {
        return giVolumesVisible;
    }

    /** Shows or hides probe markers and volume bounds in the editor. Safe to call from the EDT. */
    public void setGiVolumesVisible(boolean visible) {
        giVolumesVisible = visible;
    }

    /** Returns whether the preview applies completed GI bakes. Enabled by default. */
    public boolean isGiPreviewEnabled() {
        return giPreviewEnabled;
    }

    /**
     * EDT-safe preview toggle. The render thread keeps published probe bindings
     * across frames and restores them before scene commands and saves. Without
     * baked probes, only independent Lightmap residency needs updating.
     * <pre>
     * // 第一步：添加 GI Volume，设置 Coverage/Probe counts 并点击 Bake & Apply。
     * // 第二步：烘焙成功后自动预览；关闭辅助线不影响光照。
     * // 第三步：关闭 Apply baked GI 对比原始光照，再开启恢复预览。
     * </pre>
     */
    public void setGiPreviewEnabled(boolean enabled) {
        giPreviewEnabled = enabled;
    }

    private volatile Spatial sdfPreviewSelection;

    /**
     * Sets the selected SDF subtree without changing scene data; null clears it.
     * May be called on the EDT; consumed after world updates on the render thread.
     * <pre>
     * 第一步：选择节点后 setSdfPreviewSelection(node)；第二步：View 选择 SDF Selected。
     * 第三步：清空选择时传 null；SDF Global 始终使用完整场景，不受选择影响。
     * </pre>
     */
    public void setSdfPreviewSelection(Spatial selected) {
        sdfPreviewSelection = selected;
    }

    /** Returns the selected subtree. It may have been detached since selection. */
    public Spatial getSdfPreviewSelection() {
        return sdfPreviewSelection;
    }

    private volatile float editorFlySpeed = Math.max(0.01f, Math.min(10000f,
            NbPreferences.forModule(SceneApplication.class).getFloat("editorFlySpeed", 10f)));

    /** Returns flight speed in world units per second. The default is 10; Shift multiplies it by four. */
    public float getEditorFlySpeed() {
        return editorFlySpeed;
    }

    /**
     * Changes the preview-only flight speed; safe from the EDT, persisted for later sessions.
     * Does not change the scene camera or saved assets. Range: 0.01..10000 units/second.
     * <pre>
     * // 第一步：顶部 Speed 输入移动速度，默认 10。
     * // 第二步：按住右键使用 WASD/QZ 漫游，Shift 临时加速四倍。
     * // 第三步：设回 10 恢复默认，场景保存不会包含此编辑器选项。
     * SceneApplication.getApplication().setEditorFlySpeed(10f);
     * </pre>
     */
    public void setEditorFlySpeed(float speed) {
        if (!Float.isFinite(speed) || speed < 0.01f || speed > 10000f) {
            throw new IllegalArgumentException("Flight speed must be between 0.01 and 10000");
        }
        editorFlySpeed = speed;
        NbPreferences.forModule(SceneApplication.class).putFloat("editorFlySpeed", speed);
    }

    private Spatial previewLodTarget;
    private int previewLodLevel = -1;

    /**
     * Overrides LOD only while drawing the main preview. A Node affects all its
     * descendant geometries; a Geometry affects only itself. -1/null restores
     * automatic/original behavior. Missing levels clamp to each mesh's last LOD;
     * meshes without LOD buffers retain their base mesh. The default is disabled.
     * Changes are queued to the render thread. LOD levels and enabled LodControls
     * are restored in finally before another queued save/edit can execute, so
     * preview state is never serialized or added to undo history.
     * <pre>{@code
     * // 第一步：选择模型节点或单个 Geometry，然后预览指定级别。
     * SceneApplication.getApplication().setPreviewLod(selectedModel, 1);
     * // 第二步：同一节点内缺少该级别的模型使用其最后一级，无 LOD 的仍显示原模型。
     * // 第三步：恢复原有/自动 LOD；切换选择或关闭详情面板也会恢复。
     * SceneApplication.getApplication().setPreviewLod(null, -1);
     * }</pre>
     */
    public void setPreviewLod(Spatial target, int level) {
        if (level < -1) {
            throw new IllegalArgumentException("LOD preview level must be -1 or non-negative");
        }
        enqueue(() -> {
            previewLodTarget = target;
            previewLodLevel = level;
            return null;
        });
    }

    /** Selects the main preview's output path. Call on the render thread. */
    void setPreviewPresentation(boolean shaderSrgb, boolean dither, boolean hdr) {
        if (panel != null) {
            boolean hdrPanel = panel instanceof com.jme3.system.lwjgl.WindowsHdrAwtPanel;
            if (hdrPanel) {
                ((com.jme3.system.lwjgl.WindowsHdrAwtPanel) panel).setHdrPreviewEnabled(hdr);
            }
            panel.setSrgbOutputDithering(dither);
            panel.setShaderSrgbOutput(shaderSrgb || (hdr && hdrPanel) ? getAssetManager() : null);
        } else if (useCanvas && getContext() != null) {
            getContext().getSettings().setSrgbOutputDithering(shaderSrgb && dither);
        }
    }

    private final EditorPostProcessing editorPostProcessing = new EditorPostProcessing(this);

    /**
     * Stores the active scene's display choice before export, on the render thread.
     * 第一步：保存场景前调用此方法；未操作过下拉框的新场景也会保存默认 SDR。
     * 第二步：导出 J3O，游戏加载并挂载后由 SimpleApplication 自动应用。
     * Other assets and existing post-processing filters are left unchanged.
     *
     * @param asset the asset being saved
     * @throws java.io.IOException if settings cannot be stored
     */
    public void saveEditorDisplayOutput(org.openide.loaders.DataObject asset) throws java.io.IOException {
        SceneRequest request = currentSceneRequest;
        if (request != null && request.getDataObject() == asset) {
            editorPostProcessing.saveSettings(request, true);
        }
    }

    // Read the current panel without creating a Canvas or attaching viewports from a snapshot query.
    AwtPanel previewPanel() {
        return panel;
    }

    /**
     * Queues settings for the scene. Frame generation is an opt-in preference
     * for the main SDK viewer only. The render thread suspends it when FSR3,
     * the lit FPP chain or native SDR presentation is unavailable. The EDT
     * receives actual generated / total present counts via readEditorPostProcessing.
     * <pre>{@code
     * // 第一步：打开场景，在 Vulkan 视口启用 FSR3 和着色器 sRGB 输出。
     * app.configureEditorPostProcessing("Upscaling", 3);
     * app.configureEditorPostProcessing("ShaderSrgbOutput", 1);
     * // 第二步：启用插帧，保存 J3O 后重开场景可恢复该偏好。
     * app.configureEditorPostProcessing("FrameGeneration", 1);
     * // 第三步：取消插帧，保留 FSR3 超分。
     * app.configureEditorPostProcessing("FrameGeneration", 0);
     * }</pre>
     */
    public void configureEditorPostProcessing(String option, double value) {
        final SceneRequest owner = currentSceneRequest;
        if (owner != null && owner.getDataObject() != null
                && !option.equals("Lit") && !option.equals("ResetExposure")) {
            // Mark dirty now so closing before the render task still prompts for a save.
            if (java.awt.EventQueue.isDispatchThread()) {
                owner.getDataObject().setModified(true);
            } else {
                java.awt.EventQueue.invokeLater(() -> owner.getDataObject().setModified(true));
            }
        }
        enqueuePreviewTask(() -> {
            if (owner != currentSceneRequest || owner == null) {
                return null;
            }
            editorPostProcessing.configure(option, value);
            if (!option.equals("Lit") && !option.equals("ResetExposure")) {
                try {
                    editorPostProcessing.saveSettings(owner, option.equals("GameDisplayOutput"));
                    java.awt.EventQueue.invokeLater(() -> {
                        if (owner.getDataObject() != null) {
                            owner.getDataObject().setModified(true);
                        }
                    });
                } catch (java.io.IOException exception) {
                    org.openide.util.Exceptions.printStackTrace(exception);
                }
            }
            return null;
        });
    }

    /** Sends the snapshot on the EDT if the request still belongs to the open scene. */
    public void readEditorPostProcessing(java.util.function.Consumer<java.util.Map<String, Double>> receive) {
        final SceneRequest owner = currentSceneRequest;
        enqueue(() -> {
            if (owner != currentSceneRequest) {
                return null;
            }
            var values = editorPostProcessing.options();
            values.put("UpscalingSupported", getRenderer().getCaps().contains(com.jme3.renderer.Caps.GLSL430) ? 1d : 0d);
            java.awt.EventQueue.invokeLater(() -> {
                if (owner == currentSceneRequest) {
                    receive.accept(values);
                }
            });
            return null;
        });
    }

    // Keep independent previews (including OffScenePanel) alive while the
    // Viewer3D tab is hidden. FPP can give the main view its own non-null target.
    private void renderBackgroundPreviews(float tpf) {
        if (!hasBackgroundTarget(renderManager.getPreViews())
                && !hasBackgroundTarget(renderManager.getMainViews())
                && !hasBackgroundTarget(renderManager.getPostViews())) {
            return;
        }
        boolean main = viewPort.isEnabled();
        boolean tools = editorToolsView.isEnabled();
        boolean overlay = overlayView.isEnabled();
        boolean gui = guiViewPort.isEnabled();
        try {
            viewPort.setEnabled(false);
            editorToolsView.setEnabled(false);
            overlayView.setEnabled(false);
            guiViewPort.setEnabled(false);
            renderManager.render(tpf, false);
        } finally {
            viewPort.setEnabled(main);
            editorToolsView.setEnabled(tools);
            overlayView.setEnabled(overlay);
            guiViewPort.setEnabled(gui);
        }
    }

    private boolean hasBackgroundTarget(java.util.List<ViewPort> views) {
        for (ViewPort view : views) {
            if (view != viewPort && view != editorToolsView && view != overlayView && view != guiViewPort
                    && view.isEnabled() && view.getOutputFrameBuffer() != null) {
                return true;
            }
        }
        return false;
    }

    private void renderPreviewFrame(float tpf) {
        // Editor helpers must stay out of the shadow caster queue.
        // Check descendants too: an imported mesh can set Cast explicitly.
        toolsNode.depthFirstTraversal(spatial -> {
            if (spatial.getLocalShadowMode() != com.jme3.renderer.queue.RenderQueue.ShadowMode.Off) {
                spatial.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
            }
        });
        if (overlayView != null) {
            renderManager.getShadowManager(overlayView).setEnabled(false);
            for (Spatial overlay : overlayView.getScenes()) {
                overlay.depthFirstTraversal(spatial -> {
                    if (spatial.getLocalShadowMode() != com.jme3.renderer.queue.RenderQueue.ShadowMode.Off) {
                        spatial.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
                    }
                });
            }
        }
        editorPostProcessing.sync();
        SceneRequest request = getCurrentSceneRequest();
        Spatial previewRoot = request == null ? null : request.getRootNode();
        WorldSettings world = previewRoot == null ? null : previewRoot.getControl(WorldSettings.class);
        // The viewport contains the editor wrapper, while scene settings are on the loaded J3O root.
        if (world != null && world.isVolumetricFogEnabled()) {
            viewPort.setVolumetricFog(world, getAssetManager());
        } else {
            viewPort.setVolumetricFog(null, null);
        }
        // Copy scene depth after FPP so tools in the unfiltered viewport
        // can still be occluded by scene geometry.
        if (editorToolDepth != null && (viewPort.getProcessors().isEmpty()
                || viewPort.getProcessors().get(viewPort.getProcessors().size() - 1) != editorToolDepth)) {
            viewPort.removeProcessor(editorToolDepth);
            viewPort.addProcessor(editorToolDepth);
        }
        boolean useVt = litPreview && (vtPreviewEnabled || vtPageOverlay)
                && request != null && request.getManager() != null;
        // A world save can capture different objects on successive updates.
        // Leave the original materials bound until the last snapshot is safe.
        if (previewRoot instanceof WorldNode && request.getDataObject() instanceof AssetDataObject asset
                && WorldEditorSupport.pendingSave(asset) != null) {
            giPreview.beforeSceneTask();
            vtPreview.suspend();
            renderPreviewLodFrame(tpf);
        } else if (useVt) {
            var folder = request.getManager().getAssetFolder();
            var directory = folder == null ? null : org.openide.filesystems.FileUtil.toFile(folder);
            vtPreview.setPageOverlay(vtPageOverlay);
            vtPreview.render(previewRoot, directory == null ? null : directory.toPath(),
                    request.getManager(), viewPort, () -> giPreview.render(this, request, previewRoot, world,
                            () -> renderPreviewLodFrame(tpf)));
        } else {
            giPreview.render(this, request, previewRoot, world, () -> renderPreviewLodFrame(tpf));
        }
        if (gBufferPreview != null && context.isRenderable()) {
            // Draw the GUI to the AWT presentation target once viewports finish.
            // The scene FPP's temporary HDR target is no longer the output at this point.
            gBufferPreview.drawOverlay(guiViewPort.getOutputFrameBuffer());
        }
    }

    private void renderPreviewLodFrame(float tpf) {
        Spatial target = previewLodTarget;
        if (target == null || previewLodLevel < 0
                || (target != rootNode && !target.hasAncestor(rootNode))) {
            renderManager.render(tpf, context.isRenderable());
            return;
        }
        java.util.Map<com.jme3.scene.Geometry, Integer> levels = new java.util.IdentityHashMap<>();
        java.util.Map<com.jme3.scene.control.LodControl, Boolean> controls = new java.util.IdentityHashMap<>();
        try {
            target.depthFirstTraversal(spatial -> {
                for (int i = 0; i < spatial.getNumControls(); i++) {
                    if (spatial.getControl(i) instanceof com.jme3.scene.control.LodControl control) {
                        controls.put(control, control.isEnabled());
                        control.setEnabled(false);
                    }
                }
                if (spatial instanceof com.jme3.scene.Geometry geometry
                        && geometry.getMesh() != null && geometry.getMesh().getNumLodLevels() > 0) {
                    levels.put(geometry, geometry.getLodLevel());
                    geometry.setLodLevel(Math.min(previewLodLevel, geometry.getMesh().getNumLodLevels() - 1));
                }
            });
            renderManager.render(tpf, context.isRenderable());
        } finally {
            for (var entry : levels.entrySet()) {
                int count = entry.getKey().getMesh().getNumLodLevels();
                if (count > 0) {
                    entry.getKey().setLodLevel(Math.min(entry.getValue(), count - 1));
                }
            }
            for (var entry : controls.entrySet()) {
                entry.getKey().setEnabled(entry.getValue());
            }
        }
    }

    private volatile boolean editorHelpersVisible = true;
    private Spatial.CullHint savedToolCull;
    private Spatial.CullHint savedStatsCull;
    private boolean savedOverlayEnabled;
    private boolean savedToolsViewEnabled;

    /**
     * Editor helpers are visible by default. G hides the tool root, handle
     * viewport and statistics without affecting the game's GUI or lighting. The tools
     * viewport is disabled too: screen-sized markers use Never culling and can bypass
     * ancestor culling in flattened render queues. Individual grid
     * and selection settings are preserved. Called from any thread; mutations
     * are queued on the render thread. Closing the scene restores visibility.
     * <pre>
     * 第一步：在场景视口松开鼠标按钮，按 G 隐藏编辑辅助，仅预览场景。
     * 第二步：再次按 G 恢复网格、选择线框和操作柄原先的显示配置。
     * </pre>
     */
    public boolean isEditorHelpersVisible() {
        return editorHelpersVisible;
    }

    public void toggleEditorHelpers() {
        enqueue(() -> {
            setEditorHelpersVisibleInThread(!editorHelpersVisible);
            return null;
        });
    }

    private void setEditorHelpersVisibleInThread(boolean visible) {
        if (editorHelpersVisible == visible) {
            return;
        }
        if (!visible) {
            savedToolCull = toolsNode.getLocalCullHint();
            savedStatsCull = statsGuiNode.getLocalCullHint();
            savedOverlayEnabled = overlayView != null && overlayView.isEnabled();
            savedToolsViewEnabled = editorToolsView != null && editorToolsView.isEnabled();
            if (editorToolsView != null) {
                editorToolsView.setEnabled(false);
            }
            toolsNode.setCullHint(Spatial.CullHint.Always);
            statsGuiNode.setCullHint(Spatial.CullHint.Always);
            if (overlayView != null) {
                overlayView.setEnabled(false);
            }
        } else {
            toolsNode.setCullHint(savedToolCull);
            if (editorToolsView != null) {
                editorToolsView.setEnabled(savedToolsViewEnabled);
            }
            statsGuiNode.setCullHint(savedStatsCull);
            if (overlayView != null) {
                overlayView.setEnabled(savedOverlayEnabled);
            }
        }
        editorHelpersVisible = visible;
    }

    private volatile int previewFrameLimit = 60;
    private volatile double measuredPreviewFps;
    private volatile double presentedPreviewFps;
    private long fpsSampleStart;
    private int fpsSampleFrames;

    /**
     * Changes the preview frame limit without recreating the graphics device. The
     * default is 60 FPS. Use -1 to remove this cap. Driver overrides and AWT
     * can still limit FPS even though renderer VSync starts disabled. Vulkan
     * applies a changed limit at the next offscreen frame boundary.
     * FPS includes editor rendering and native presentation or AWT transfer.
     * Safe from Swing: settings changes are queued on the render thread.
     * <pre>{@code
     * // 第一步：工具栏帧率按钮选择 30 / 60 / 120 / Unlimited。
     * SceneApplication.getApplication().setPreviewFrameLimit(-1);
     * // 第二步：保持预览可见，读取至少半秒统计窗口的实际帧率。
     * double fps = SceneApplication.getApplication().getMeasuredPreviewFps();
     * // 第三步：测试结束恢复默认限帧；此设置不写入场景文件。
     * SceneApplication.getApplication().setPreviewFrameLimit(60);
     * }</pre>
     */
    public void setPreviewFrameLimit(int limit) {
        if (limit != -1 && limit != 30 && limit != 60 && limit != 120) {
            throw new IllegalArgumentException("Preview limit must be -1, 30, 60 or 120");
        }
        enqueue(() -> {
            settings.setFrameRate(limit);
            context.setSettings(settings);
            if (limit != previewFrameLimit && context instanceof PreviewPanelsContext panels) {
                panels.applyVulkanFrameLimit();
            }
            previewFrameLimit = limit;
            fpsSampleFrames = 0;
            fpsSampleStart = System.nanoTime();
            return null;
        });
    }

    private volatile int hiddenLightGizmos;

    /** Editor-only, session-wide visibility; actual lights and saved scenes are unchanged.
     * Defaults to visible for every type. Safe to call from EDT.
     * <pre>{@code
     * // 第一步：在 Visualize 中关闭点光源组件，不关闭实际照明。
     * app.setLightGizmosVisible(com.jme3.light.Light.Type.Point, false);
     * // 第二步：恢复显示；场景切换保留本次会话的选择。
     * app.setLightGizmosVisible(com.jme3.light.Light.Type.Point, true);
     * }</pre>
     */
    public synchronized void setLightGizmosVisible(com.jme3.light.Light.Type type, boolean visible) {
        int bit = 1 << type.ordinal();
        hiddenLightGizmos = visible ? hiddenLightGizmos & ~bit : hiddenLightGizmos | bit;
    }

    public boolean isLightGizmosVisible(com.jme3.light.Light.Type type) {
        return (hiddenLightGizmos & (1 << type.ordinal())) == 0;
    }

    /** Last applied helper visibility, used to skip unchanged marker trees. */
    public int getHiddenLightGizmos() {
        return hiddenLightGizmos;
    }

    public int getPreviewFrameLimit() {
        return previewFrameLimit;
    }

    /** Returns the visible preview's update rate, excluding generated frames. */
    public double getMeasuredPreviewFps() {
        return measuredPreviewFps;
    }

    /**
     * Returns successful panel presents per second while generating frames,
     * or zero when hidden, warming up or inactive. Safe for the EDT.
     * This display metric never drives the preview timer or frame cap.
     * <pre>{@code
     * // 第一步：在 3D Viewer 选择 Vulkan 和 FSR3，勾选帧生成。
     * SceneApplication app = SceneApplication.getApplication();
     * // 第二步：读取呈现帧率，关闭帧生成或样本不可用时显示渲染帧率。
     * double presented = app.getPresentedPreviewFps();
     * double display = presented > 0 ? presented : app.getMeasuredPreviewFps();
     * }</pre>
     */
    public double getPresentedPreviewFps() {
        return presentedPreviewFps;
    }

    public SceneApplication() {
        // Initialize AWT's DPI handling before SDL creates a window.
        // Use the OS scale for the monitor showing the SDK.
        java.awt.Toolkit.getDefaultToolkit();
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            var configuration = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getDefaultScreenDevice().getDefaultConfiguration();
            logger.log(Level.INFO, "AWT desktop transform before renderer startup: {0}",
                    configuration.getDefaultTransform());
        }
        com.jme3.gde.core.renderdoc.RenderDocSupport.initializeBeforeGraphics();
        renderDocEnabled = com.jme3.gde.core.renderdoc.RenderDocSupport.available();
        Logger.getLogger("com.jme3").addHandler(logHandler);
        useCanvas = "true".equals(NbPreferences.forModule(Installer.class).get("use_lwjgl_canvas", "false"));
        if (PreviewRgi.active() == PreviewRgi.Backend.Vulkan) {
            // Preserve the GL Canvas preference for restoration. Vulkan uses
            // the backend-neutral panels host for this process.
            useCanvas = false;
        }
        Logger.getLogger("com.jme3.renderer.opengl.TextureUtil").setLevel(Level.SEVERE);
        try {
            SdkNativeLibraries.configure();
            AppSettings newSetting = new AppSettings(true);
            // The embedded 3DViewer owns its drawable and readback independently of game settings.
            newSetting.setBitsPerPixel(32);
            newSetting.setAlphaBits(8);
            newSetting.setFrameRate(60);
            // Use the frame limit selected in the toolbar.
            // AWT presentation and driver settings can impose a lower limit.
            newSetting.setVSync(false);
            newSetting.setGammaCorrection(true);
            // RenderDoc injection does not implicitly enable engine debug markers.
            // Enable FrameGraph groups for active captures.
            newSetting.setGraphicsDebug(renderDocEnabled);
            newSetting.setRenderer(com.jme3.gde.core.scene.PreviewPanelsContext.previewRenderer());
            if (!useCanvas) {
                newSetting.setCustomRenderer(PreviewPanelsContext.class);
            }
            setSettings(newSetting);

            setPauseOnLostFocus(false);

            if (useCanvas) {
                createCanvas();
                startCanvas(true);
            }
            fakeApp = new FakeApplication(rootNode, guiNode, assetManager, cam);
            nodeSync = new NodeSyncAppState();
            stateManager.attach(nodeSync);
            if (!useCanvas) {
                start();
            }
        } catch (Exception | Error e) {
            showStartupErrorMessage(e);
        } finally {
        }
    }

    /**
     * Returns the main preview component. Select the AWT paint mode before the
     * panel is first created. Vulkan normally presents directly to the Canvas.
     * Repaint mode instead requests the AWT readback image on the EDT.
     *
     * <pre>
     * 第一步：保留 Windows HDR，退出 SDK。
     * 第二步：用 run-sdk.bat "-J-Djme.sdk.preview.repaint=true" 启动，
     * 打开同一场景和视角，对比预览。此参数仅作用于本次 SDK 进程。
     * 第三步：省略参数并重启，恢复默认的 Accelerated 模式。
     * </pre>
     */
    public Component getMainPanel() {
        if (useCanvas) {
            return ((JmeCanvasContext) getContext()).getCanvas();
        } else {
            if (panel == null) {
                PaintMode paintMode = Boolean.getBoolean("jme.sdk.preview.repaint")
                        ? PaintMode.Repaint : PaintMode.Accelerated;
                panel = ((AwtPanelsContext) getContext()).createPanel(paintMode, true);
                ((AwtPanelsContext) getContext()).setInputSource(panel);
                attachPanel();
            }
            return panel;
        }
    }

    private void attachPanel() {
        enqueue(() -> {
            panel.attachTo(true, viewPort, editorToolsView, overlayView, guiViewPort);
            return null;
        });
    }

    public ViewPort getOverlayView() {
        return overlayView;
    }

    /** Forward viewport for editor tools that need the scene depth. Use on the render thread. */
    public ViewPort getEditorToolsView() {
        return editorToolsView;
    }

    private void loadFPSText() {
        BitmapFont font = assetManager.loadFont("Interface/Fonts/Default.fnt");

        fpsText = new BitmapText(font);
        fpsText.setSize(font.getCharSet().getRenderedSize());
        fpsText.setLocalTranslation(0, fpsText.getLineHeight(), 0);
        fpsText.setText("Frames per second");
        statsGuiNode.attachChild(fpsText);
    }

    public void loadStatsView() {
        statsView = new StatsView("Statistics View", assetManager, renderer.getStatistics());
        // move it up so it appears above fps text
        statsView.setLocalTranslation(0, fpsText.getLineHeight(), 0);
        statsGuiNode.attachChild(statsView);
    }

    @Override
    public void initialize() {
        com.jme3.gde.core.renderdoc.RenderDocSupport.graphicsInitialized();
        if (!initFailed) {
            try {
                super.initialize();
                thread = Thread.currentThread();
                fakeApp.bindPreviewCamera(cam);
                fakeApp.setAudioRenderer(audioRenderer);
                fakeApp.startFakeApp();
                {
                    editorToolsView = getRenderManager().createMainView("Editor tools", cam);
                    editorToolsView.setClearFlags(false, false, false);
                    editorToolsView.setRenderPath(com.jme3.renderer.RenderPath.Forward);
                    renderManager.getShadowManager(editorToolsView).setEnabled(false);
                    editorToolDepth = new EditorToolDepth(editorToolsView);
                    overlayView = getRenderManager().createMainView("Overlay", cam);
                    overlayView.setClearFlags(false, true, false);
                    guiViewPort.setClearFlags(false, false, false);
                }
                
                // Default inherited scene geometry participates in engine-managed shadows.
                // Leave explicit Off, Cast and Receive settings in place.
                rootNode.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.CastAndReceive);
                renderManager.getShadowManager(viewPort).setEnabled(true);
                viewPort.setBackgroundColor(backgroundColor);
                //create camera controller
                camController = new SceneCameraController(cam, inputManager);
                //create preview view

                previewProcessor = new ScenePreviewProcessor();
                previewProcessor.setupPreviewView();

                camLight = new PointLight();
                camLight.setCastShadow(false);
                camLight.setColor(ColorRGBA.White);
                guiNode.setQueueBucket(Bucket.Gui);
                guiNode.setCullHint(CullHint.Never);
                loadFPSText();
                loadStatsView();
                viewPort.attachScene(rootNode);
                editorToolsView.attachScene(toolsNode);
                guiViewPort.attachScene(guiNode);
                cam.setLocation(new Vector3f(0, 0, 10));
                getStateManager().attach(new EnvironmentCamera());

                wireProcessor = new WireProcessor(assetManager);

                inputManager.addMapping("MouseAxisX", new MouseAxisTrigger(MouseInput.AXIS_X, false));
                inputManager.addMapping("MouseAxisY", new MouseAxisTrigger(MouseInput.AXIS_Y, false));
                inputManager.addMapping("MouseAxisX-", new MouseAxisTrigger(MouseInput.AXIS_X, true));
                inputManager.addMapping("MouseAxisY-", new MouseAxisTrigger(MouseInput.AXIS_Y, true));
                inputManager.addMapping("MouseWheel", new MouseAxisTrigger(MouseInput.AXIS_WHEEL, false));
                inputManager.addMapping("MouseWheel-", new MouseAxisTrigger(MouseInput.AXIS_WHEEL, true));
                inputManager.addMapping("MouseButtonLeft", new MouseButtonTrigger(0));
                inputManager.addMapping("MouseButtonMiddle", new MouseButtonTrigger(2));
                inputManager.addMapping("MouseButtonRight", new MouseButtonTrigger(1));
                started = true;
            } catch (Throwable e) {
                showStartupErrorMessage(e);
                initFailed = true;
                if (fakeApp != null) {
                    fakeApp.stopFakeApp();
                }
            } finally {
            }
        }
    }

    @Override
    public void destroy() {
        SceneOpenPresentation pending = openingScene;
        if (pending != null) {
            pending.close();
        }
        giPreview.close();
        vtPreview.close();
        sdfGiPreview.close();
        resetPhysicsInThread();
        fakeApp.stopFakeApp();
        initFailed = false;
        super.destroy();
    }

    static boolean isPreviewVisible(java.awt.Component panel) {
        if (panel == null || !panel.isShowing() || panel.getWidth() <= 0 || panel.getHeight() <= 0) {
            return false;
        }
        // An iconified AWT frame can still report all its children as showing.
        java.awt.Window window = javax.swing.SwingUtilities.getWindowAncestor(panel);
        return !(window instanceof java.awt.Frame frame)
                || (frame.getExtendedState() & java.awt.Frame.ICONIFIED) == 0;
    }

    @Override
    public void update() {
        if (!started) {
            try {
                runQueuedTasks();
                getStateManager().update(0);
            } catch (Exception e) {
                logger.log(Level.INFO, "Exception calling Tasks:", e);
            }
        } else {
            try {
                super.update();
                FakeApplication fakap = fakeApp;
                if (fakap != null) {
                    fakap.runQueuedFake();
                }
                boolean hidden = !useCanvas && !isPreviewVisible(panel);
                if (!hidden && context instanceof PreviewPanelsContext panels
                        && PreviewRgi.active() == PreviewRgi.Backend.Vulkan) {
                    hidden = currentSceneRequest == null;
                    if (!hidden && panels.openViewer(panel, renderManager, renderDocEnabled)) {
                        restorePreviewDeviceState();
                    }
                }
                long sampleNow = System.nanoTime();
                if (fpsSampleStart == 0) {
                    fpsSampleStart = sampleNow;
                }
                if (hidden) {
                    fpsSampleStart = 0;
                    fpsSampleFrames = 0;
                    measuredPreviewFps = 0;
                } else {
                    fpsSampleFrames++;
                }
                long elapsed = sampleNow - fpsSampleStart;
                boolean sampleStats = !hidden && elapsed >= 500_000_000L;
                if (sampleStats) {
                    measuredPreviewFps = fpsSampleFrames * 1_000_000_000.0 / elapsed;
                    fpsSampleFrames = 0;
                    fpsSampleStart = sampleNow;
                }
                float tpf = timer.getTimePerFrame();
                camLight.setPosition(cam.getLocation());
                SceneAudioPreview.updateListener(listener, cam);
                secondCounter += tpf;
                int fps = (int) timer.getFrameRate();
                double presented = !hidden && context instanceof PreviewPanelsContext panels
                        ? panels.samplePresentedFps(panel, sampleNow) : 0d;
                boolean changed = (presentedPreviewFps > 0) != (presented > 0);
                presentedPreviewFps = presented;
                if (secondCounter >= 1.0f || changed) {
                    fpsText.setText("Frames per second: " + (presented > 0
                            ? Math.round(presented) + " (FG)" : Integer.toString(fps)));
                    secondCounter = 0.0f;
                }
                flushEditorCollision();
                sdfGiPreview.sync(getStateManager(), viewPort, litPreview, hidden);
                getStateManager().update(tpf);
                toolsNode.updateLogicalState(tpf);
                if (fakap != null) {
                    fakap.preparePreview();
                    fakap.updateFake(tpf);
                    updateSceneControls(() -> fakap.updateExternalLogicalState(rootNode, tpf));
                    fakap.updateExternalLogicalState(guiNode, tpf);
                    fakap.updateExternalGeometricState(rootNode);
                    fakap.updateExternalGeometricState(guiNode);
                } else {
                    updateSceneControls(() -> rootNode.updateLogicalState(tpf));
                    guiNode.updateLogicalState(tpf);
                    rootNode.updateGeometricState();
                    guiNode.updateGeometricState();
                }
                toolsNode.updateGeometricState();
                if (fakap != null) {
                    fakap.renderFake();
                    // GPU commands belong to the viewer context, never the project worker.
                    if (!hidden) {
                        fakap.renderFoliage(renderManager);
                    }
                }
                getStateManager().render(renderManager);
                // Render callbacks can change bounds beneath the Tools Node.
                // Update the complete helper and HUD roots after the callbacks
                // so culling sees the new bounds.
                // Do not run logical controls a second time.
                toolsNode.updateGeometricState();
                guiNode.updateGeometricState();
                // Overlay roots are outside rootNode and toolsNode. Update them
                // after app-state callbacks because a tool controller can be attached,
                // removed or reordered during those callbacks.
                // Update transforms and bounds without ticking the controls again.
                if (overlayView != null) {
                    for (Spatial overlayRoot : overlayView.getScenes()) {
                        overlayRoot.updateGeometricState();
                    }
                }
                previewProcessor.prepareFrame();
                if (hidden) {
                    giPreview.beforeSceneTask();
                    vtPreview.beforeSceneTask();
                    renderBackgroundPreviews(tpf);
                    getStateManager().postRender();
                    return;
                }
                SceneOpenPresentation opening = openingScene;
                if (renderDocEnabled && com.jme3.gde.core.renderdoc.RenderDocSupport.beginFrame(renderer)) {
                    boolean rendered = false;
                    try {
                        renderPreviewFrame(tpf);
                        rendered = true;
                    } finally {
                        com.jme3.gde.core.renderdoc.RenderDocSupport.endFrame(rendered);
                    }
                } else {
                    renderPreviewFrame(tpf);
                }
                getStateManager().postRender();
                if (sampleStats) {
                    sdfGiPreview.publishStatus();
                }
                if (opening != null && opening == openingScene
                        && opening.request == currentSceneRequest && context.isRenderable()) {
                    opening.rendered(panel);
                }
            } catch (NullPointerException e) {
                handleError("NullPointerException: " + e.getMessage(), e);
            } catch (Exception | Error e) {
                handleError(e.getMessage(), e);
            }
        }
    }

    //TODO: Lookup for Application
    @Override
    public Lookup createAdditionalLookup(Lookup baseContext) {
        return Lookups.fixed(getApplication());
    }

    //TODO: replace with Lookup functionality
    public void addSceneListener(SceneListener listener) {
        listeners.add(listener);
    }

    public void removeSceneListener(SceneListener listener) {
        listeners.remove(listener);
    }

    private void notifyOpen(final SceneRequest opened) {
        for (SceneListener sceneViewerListener : listeners) {
            sceneViewerListener.sceneOpened(opened);
        }
    }

    private void notifyClose(final SceneRequest closed) {
        for (SceneListener sceneViewerListener : listeners) {
            sceneViewerListener.sceneClosed(closed);
        }
    }

    public void notifyPreview(final PreviewRequest request) {
        java.awt.EventQueue.invokeLater(() -> {
            for (SceneListener sceneViewerListener : listeners) {
                sceneViewerListener.previewCreated(request);
            }
        });
    }

    public void createPreview(final PreviewRequest request) {
        previewProcessor.addRequest(request);
    }

    /**
     * method to display the node tree of a plugin (threadsafe)
     *
     * @param request
     */
    public void openScene(final SceneRequest request) {
        var progress = request == null ? null
                : com.jme3.gde.core.assets.AssetOpenProgress.current(request.getDataObject());
        if (!started) {
            if (progress != null) {
                progress.close();
            }
            NotifyUtil.show("OpenGL context not started!", "Click here to go to troubleshooting web page.", MessageType.WARNING, lst, 0);
            return;
        }
        java.awt.EventQueue.invokeLater(() -> {
            try {
                if (request == null || !closeSceneOnEdt(currentSceneRequest, request)) {
                    if (progress != null && !savingSceneBeforeClose) {
                        progress.close();
                    }
                    return;
                }
                showSceneOnEdt(request);
            } catch (Exception exception) {
                if (progress != null) {
                    progress.close();
                }
                Exceptions.printStackTrace(exception);
            }
        });
    }

    private void showSceneOnEdt(SceneRequest request) {
        var opening = com.jme3.gde.core.assets.AssetOpenProgress.current(request.getDataObject());
        currentSceneRequest = request;
        SceneOpenPresentation pending = opening == null ? null : new SceneOpenPresentation(request, opening);
        openingScene = pending;
        if (request.getDataNode() != null) {
            setCurrentFileNode(request.getDataNode());
        } else {
            setCurrentFileNode(null);
        }
        //TODO: handle this differently (no opened file)
        if (request.getRootNode() == null && request.getJmeNode() == null) {
            DataObject dobj = request.getDataObject();
            if (dobj != null) {
                request.setJmeNode(NodeUtility.createNode(rootNode, dobj));
            } else {
                request.setJmeNode(NodeUtility.createNode(rootNode, false));
            }
        }
        setHelpContext(request.getHelpCtx());
        setWindowTitle(request.getWindowTitle());
        if (request.getRequester() instanceof SceneApplication) {
            camController.enable();
        } else {
            camController.disable();
        }
        final AssetManager manager = request.getManager();
        request.setFakeApp(fakeApp);
        fakeApp.newAssetManager(manager);
        var attachment = enqueue(() -> {
            if (request != currentSceneRequest) {
                if (pending != null) {
                    pending.close();
                }
                return null;
            }
            if (manager != null) {
                assetManager = manager;
            }
            resetProjectRenderSettings();
            loadRenderSettings(request);
            Spatial model = request.getRootNode();
            sdfGiPreview.open(model);
            //TODO: use FakeApp internal root node, don't handle model vs clean scene here
            if (model != null && model != rootNode) {
                rootNode.attachChild(model);
                fakeApp.preview.open(rootNode, model, manager);
                fakeApp.preparePreview();
            }
            if (request.getToolNode() != null) {
                toolsNode.attachChild(request.getToolNode());
            }
            editorPostProcessing.open(request);
            request.setDisplayed(true);
            return null;
        });
        com.jme3.gde.core.sceneviewer.SceneViewerTopComponent.findInstance().resetSceneLightingButtons();
        notifyOpen(request);
        if (pending != null) {
            // Listener callbacks enqueue camera, viewport and helper setup.
            // Arm only after those tasks, never on attachment alone.
            enqueue(() -> {
                if (request == currentSceneRequest && openingScene == pending) {
                    pending.attached();
                } else {
                    pending.close();
                }
                return null;
            });
            org.openide.util.RequestProcessor.getDefault().post(() -> {
                try {
                    attachment.get();
                } catch (Exception exception) {
                    pending.close();
                    Exceptions.printStackTrace(exception);
                }
            });
        }
    }

    /**
     * Requests a close on the EDT. Hiding an AWT tab pauses viewer drawing
     * while keeping the scene attached. After a confirmed final close the
     * render thread also releases reusable Vulkan imports with CPU copies.
     * <pre>{@code
     * // 第一步：仅切换标签页时保留场景，重新显示后自动恢复绘制。
     * // 第二步：关闭当前场景，取消保存对话框时保留预览。
     * app.closeScene(request);
     * // 第三步：需要再次查看时，使用新的场景请求打开。
     * app.openScene(nextRequest);
     * }</pre>
     * @param request displayed scene to close
     */
    public void closeScene(final SceneRequest request) {
        closeScene(request, null);
    }

    private void closeScene(final SceneRequest oldRequest, final SceneRequest newRequest) {
        java.awt.EventQueue.invokeLater(() -> {
            if (oldRequest == currentSceneRequest) {
                closeSceneOnEdt(oldRequest, newRequest);
            }
        });
    }

    // Close and open in one EDT task. A modal save dialog pumps the event queue
    // and could otherwise let the new scene open before cleanup finishes.
    private boolean closeSceneOnEdt(final SceneRequest oldRequest, final SceneRequest newRequest) {
        if (oldRequest == null) {
            return true;
        }
        if (newRequest == null || newRequest.getDataObject() != oldRequest.getDataObject()) {
            if (!checkSave(oldRequest, newRequest)) {
                return false;
            }
            SceneUndoRedoManager manager = Lookup.getDefault().lookup(SceneUndoRedoManager.class);
            if (manager != null) {
                manager.discardAllEdits();
            }
        }
        SceneOpenPresentation pending = openingScene;
        if (pending != null && pending.request == oldRequest) {
            openingScene = null;
            pending.close();
        }
        currentSceneRequest = null;
        notifyClose(oldRequest);
        if (newRequest == null) {
            setCurrentFileNode(null);
            setWindowTitle("OpenGL Window");
            setHelpContext(null);
        }
        if (oldRequest.getRequester() instanceof SceneApplication) {
            camController.disable();
        }
        enableCamLight(false);
        viewPort.setBackgroundColor(backgroundColor);
        //TODO: state list is not thread safe..
        fakeApp.removeCurrentStates();
        enqueue(() -> {
            SceneAudioPreview.stop(rootNode);
            SceneAudioPreview.stop(oldRequest.getRootNode());
            resetPhysicsInThread();
            //TODO: possibly dangerous (new var is created in EDT
            if (fakeApp != null) {
                fakeApp.cleanupFakeApp();
            }
            editorPostProcessing.close();
            clearScenePreviewEnvironment();
            renderSettingsVersion++;
            resetProjectRenderSettings();
            giPreview.close();
            vtPreview.close();
            sdfGiPreview.close();
            sdfPreviewSelection = null;
            previewLodTarget = null;
            previewLodLevel = -1;
            setEditorHelpersVisibleInThread(true);
            toolsNode.detachAllChildren();
            rootNode.detachAllChildren();
            // resetCam();
            lastError = "";
            oldRequest.setDisplayed(false);
            // Close and a rapid reopen are queued in order. The EDT may already
            // have published the next request before this old close is consumed.
            if (newRequest == null && PreviewRgi.active() == PreviewRgi.Backend.Vulkan) {
                viewPort.setVolumetricFog(null, null);
                if (context instanceof PreviewPanelsContext panels && panels.closeViewer(panel, renderManager)) {
                    restorePreviewDeviceState();
                }
            }
            return null;
        });
        return true;
    }

    // The long-lived manager and HUD outlive the viewer's Vulkan device.
    private void restorePreviewDeviceState() {
        renderManager.getShadowManager(editorToolsView).setEnabled(false);
        renderManager.getShadowManager(overlayView).setEnabled(false);
        renderManager.getShadowManager(viewPort).setEnabled(true);
        statsView.removeFromParent();
        loadStatsView();
        fpsSampleStart = 0;
        fpsSampleFrames = 0;
    }

    private boolean checkSave(SceneRequest request, SceneRequest next) {
        if (savingSceneBeforeClose) {
            return false;
        }
        if (request != null && request.getDataObject() instanceof AssetDataObject worldAsset) {
            var pending = WorldEditorSupport.pendingSave(worldAsset);
            if (pending != null) {
                savingSceneBeforeClose = true;
                pending.whenComplete((value, failure) -> java.awt.EventQueue.invokeLater(
                        () -> finishSaveBeforeClose(request, next, failure)));
                return false;
            }
        }
        if ((request != null) && request.getDataObject() != null
                && request.getDataObject().isModified()) {
            final DataObject req = request.getDataObject();
            Confirmation mesg = new NotifyDescriptor.Confirmation("Scene has not been saved,\ndo you want to save it?",
                    "Not Saved",
                    NotifyDescriptor.YES_NO_CANCEL_OPTION);
            DialogDisplayer.getDefault().notify(mesg);
            if (mesg.getValue() == Confirmation.YES_OPTION) {
                saveBeforeClose(request, next);
                return false;
            } else if (mesg.getValue() == Confirmation.NO_OPTION) {
                req.setModified(false);
            } else {
                return false;
            }
        }
        if ((request != null) && (request.getDataObject() instanceof AssetDataObject)) {
            AssetDataObject obj = (AssetDataObject) request.getDataObject();
            obj.closeAsset();
        }
        return true;
    }

    private void saveBeforeClose(SceneRequest request, SceneRequest next) {
        savingSceneBeforeClose = true;
        if (request.getDataObject() instanceof AssetDataObject worldAsset
                && WorldEditorSupport.isWorld(worldAsset)) {
            WorldEditorSupport.save(worldAsset).whenComplete((value, failure) ->
                    java.awt.EventQueue.invokeLater(() -> finishSaveBeforeClose(request, next, failure)));
            return;
        }
        enqueue(() -> {
            Throwable failure = null;
            try {
                flushEditorCollision();
                saveEditorDisplayOutput(request.getDataObject());
                request.getDataObject().getLookup().lookup(AssetData.class).saveAsset();
            } catch (IOException | RuntimeException ex) {
                failure = ex;
            }
            Throwable saveFailure = failure;
            java.awt.EventQueue.invokeLater(() -> finishSaveBeforeClose(request, next, saveFailure));
            return null;
        });
    }

    private void finishSaveBeforeClose(SceneRequest request, SceneRequest next, Throwable saveFailure) {
        savingSceneBeforeClose = false;
        if (saveFailure != null) {
            Exceptions.printStackTrace(saveFailure);
            var opening = next == null ? null
                    : com.jme3.gde.core.assets.AssetOpenProgress.current(next.getDataObject());
            if (opening != null) {
                opening.close();
            }
        } else if (currentSceneRequest == request && closeSceneOnEdt(request, next) && next != null) {
            try {
                showSceneOnEdt(next);
            } catch (Exception exception) {
                var opening = com.jme3.gde.core.assets.AssetOpenProgress.current(next.getDataObject());
                if (opening != null) {
                    opening.close();
                }
                Exceptions.printStackTrace(exception);
            }
        } else if (next != null) {
            var opening = com.jme3.gde.core.assets.AssetOpenProgress.current(next.getDataObject());
            if (opening != null) {
                opening.close();
            }
        }
    }


    private void setWindowTitle(final String string) {
        SceneViewerTopComponent.findInstance().setDisplayName(string);
    }

    private void setCurrentFileNode(final org.openide.nodes.Node node) {
        if (node == null) {
            SceneViewerTopComponent.findInstance().setActivatedNodes(new org.openide.nodes.Node[]{});
            SceneViewerTopComponent.findInstance().close();
        } else {
            SceneViewerTopComponent.findInstance().setActivatedNodes(new org.openide.nodes.Node[]{node});
            SceneViewerTopComponent.findInstance().open();
            SceneViewerTopComponent.findInstance().requestVisible();
        }
    }

    private void setHelpContext(final HelpCtx helpContext) {
        if (helpContext == null) {
            SceneViewerTopComponent.findInstance().setHelpContext(new HelpCtx("com.jme3.gde.core.sceneviewer"));
        } else {
            SceneViewerTopComponent.findInstance().setHelpContext(helpContext);
        }
    }

    public void enableCamLight(final boolean enabled) {
        enqueue(() -> {
            if (enabled) {
                rootNode.removeLight(camLight);
                rootNode.addLight(camLight);
                
            } else {
                rootNode.removeLight(camLight);
            }
            enablePBRProbe(enabled);
            return null;
        });
    }

    public void enableStats(final boolean enabled) {
        enqueue(() -> {
            if (enabled) {
                // Show Stats again after it was hidden with G.
                statsGuiNode.setCullHint(Spatial.CullHint.Never);
                savedStatsCull = Spatial.CullHint.Never;
                statsGuiNode.depthFirstTraversal(spatial -> {
                    if (spatial instanceof com.jme3.scene.Geometry geometry) {
                        geometry.getMaterial().getAdditionalRenderState().setDepthTest(false);
                        geometry.getMaterial().getAdditionalRenderState().setDepthWrite(false);
                    }
                });
                guiNode.attachChild(statsGuiNode);
            } else {
                guiNode.detachChild(statsGuiNode);
            }
            return null;
        });
    }

    public void enableWireFrame(final boolean selected) {
        enqueue(() -> {
            if (selected) {
                viewPort.addProcessor(wireProcessor);
            } else {
                viewPort.removeProcessor(wireProcessor);
            }
            return null;
        });
    }
    
    // The render thread owns the preview environment. A disabled request
    // loads no lighting. Thumbnails own separate lights, and a queued click
    // applies only to the scene that issued it.
    private com.jme3.light.SkyLight loadPreviewEnvironment() {
        Spatial environment = assetManager.loadModel("com/jme3/gde/core/sceneviewer/pbrenv.j3o");
        return com.jme3.light.SkyLight.fromEnvironment(
                (LightProbe) environment.getLocalLightList().get(0));
    }

    public void enablePBRProbe(final boolean selected) {
        final SceneRequest owner = currentSceneRequest;
        enqueue(() -> {
            if (owner != currentSceneRequest || owner == null) {
                return null;
            }
            if (selected && pbrLightProbe == null) {
                pbrLightProbe = loadPreviewEnvironment();
            }
            if (pbrLightProbe != null) {
                rootNode.removeLight(pbrLightProbe);
                if (selected) {
                    rootNode.addLight(pbrLightProbe);
                }
            }
            return null;
        });
    }

    public void enablePBRSkybox(final boolean selected) {
        final SceneRequest owner = currentSceneRequest;
        enqueue(() -> {
            if (owner != currentSceneRequest || owner == null) {
                return null;
            }
            if (selected && pbrSky == null) {
                pbrSky = SkyFactory.createSky(assetManager, "Textures/Sky/Path.hdr",
                        SkyFactory.EnvMapType.EquirectMap);
            }
            if (pbrSky != null) {
                pbrSky.removeFromParent();
                if (selected) {
                    rootNode.attachChild(pbrSky);
                }
            }
            return null;
        });
    }

    public void enablePreviewLighting(final boolean selected) {
        enqueue(() -> {
            if (selected && thumbnailLightProbe == null) {
                thumbnailLightProbe = loadPreviewEnvironment();
            }
            if (thumbnailLightProbe != null) {
                previewProcessor.previewNode.removeLight(thumbnailLightProbe);
                if (selected) {
                    previewProcessor.previewNode.addLight(thumbnailLightProbe);
                }
            }
            return null;
        });
    }

    private void clearScenePreviewEnvironment() {
        if (pbrLightProbe != null) {
            rootNode.removeLight(pbrLightProbe);
        }
        if (pbrSky != null) {
            pbrSky.removeFromParent();
        }
    }

    // Composer drags run in AppState.update, after the pre-physics flush.
    // Publish those edits before a child control can replay its old world pose.
    void updateSceneControls(Runnable update) {
        flushEditorCollision();
        editorCollisionSync.updateControls(update);
    }

    /** Synchronizes pending editor transforms on the render thread before exporting the scene. */
    public void flushEditorCollision() {
        editorCollisionSync.flush(physicsState == null ? null : physicsState.getPhysicsSpace(), physicsPreview);
    }

    /**
     * Controls scene physics preview on the render thread.
     * <pre>
     * 第一步：点 Play 开始。在本次预览中，Pause 保留停下时的姿态，Play 从该处继续。
     * 已保存 Foot IK 的角色会在 Auto 或 Physics 模式下检测带刚体的地面。
     * 暂停时仍可查询静止的碰撞体。Auto 在未命中时继续检测场景。
     * 第二步：点 Reset physics 恢复播放前的姿态和物理状态。
     * 第三步：保存场景时也会先 Reset。J3O 保留碰撞形体和其他编辑设置。
     * </pre>
     */
    public void setPhysicsEnabled(final boolean enabled) {
        SceneRequest request = currentSceneRequest;
        enqueue(() -> {
            if (request == null || request != currentSceneRequest) {
                return null;
            }
            if (enabled && physicsState == null) {
                flushEditorCollision();
                physicsPreview = new PhysicsPreview(rootNode);
                physicsPreviewAsset = request.getDataObject();
                physicsState = new BulletAppState();
                getStateManager().attach(physicsState);
                physicsPreview.start(physicsState.getPhysicsSpace());
            }
            if (physicsState != null) {
                physicsState.setEnabled(enabled);
            }
            return null;
        });
    }

    /**
     * Prepares an editor batch without disturbing a running or paused preview.
     * Prepare and install in the same scene task. Undo and redo also end any
     * new preview before changing the hierarchy. Play must be restarted manually.
     * <pre>{@code
     * // 第一步：在场景线程预检全部分组。取消或不匹配时保留模拟现场。
     * InstanceBatch edit = app.prepareSceneBatch(request, sources, options, changed);
     * // 第二步：确认撤销服务可用后执行。此时才恢复播放前的姿态和刚体状态。
     * edit.sceneRedo();
     * undo.addEdit(request, edit);
     * // 第三步：需要继续模拟时，在编辑器重新点击 Play。
     * }</pre>
     */
    public InstanceBatch prepareSceneBatch(SceneRequest request, List<Spatial> sources,
            InstanceOptions options, Consumer<List<Spatial>> changed) {
        checkBatchOwner(request);
        return InstanceBatch.prepare(sources, options, changed,
                physicsPreview == null ? null : physicsPreview::authoredLocal, () -> {
                    checkBatchOwner(request);
                    resetPhysicsInThread();
                });
    }

    private void checkBatchOwner(SceneRequest request) {
        if (!isOgl() || request == null || request != currentSceneRequest) {
            throw new IllegalStateException("Batch edits require the current scene on its render thread.");
        }
    }

    public void resetPhysicsPreview() {
        enqueue(() -> {
            resetPhysicsInThread();
            return null;
        });
    }

    private void resetPhysicsInThread() {
        if (physicsState != null) {
            physicsState.setEnabled(false);
            physicsPreview.restore(physicsState.getPhysicsSpace());
            getStateManager().detach(physicsState);
            physicsState = null;
            physicsPreview = null;
            flushEditorCollision();
            physicsPreviewAsset = null;
        }
    }

    /**
     * Restores temporary scene state before a J3O export or world snapshot.
     * Direct save callers must also respect the editor render thread.
     * 第一步：在场景线程调用 prepareSceneForSave(asset)。
     * 第二步：在同一任务内导出原场景，下次绘制时自动恢复预览。
     *
     * @throws IOException if a worker tries to save live preview bindings
     */
    public static void prepareSceneForSave(DataObject asset) throws IOException {
        SceneApplication app = application;
        SceneRequest request = app == null ? null : app.currentSceneRequest;
        if (request != null && asset != null && request.getDataObject() == asset
                && (app.vtPreview.hasScene() || app.giPreview.hasBindings())) {
            if (!app.isOgl()) {
                throw new IOException("Save the scene on the editor render thread to restore preview materials.");
            }
            app.giPreview.beforeSceneTask();
            app.vtPreview.beforeSceneTask();
        }
        resetPhysicsBeforeSave(asset);
    }

    /**
     * Restores a playing or paused scene before its asset is serialized.
     * Scene saves use the render queue, including Save on Close.
     *
     * @throws IOException if a caller tries to serialize the preview from another thread
     */
    public static void resetPhysicsBeforeSave(DataObject asset) throws IOException {
        SceneApplication app = application;
        if (app != null && asset != null && app.physicsPreviewAsset == asset) {
            if (!app.isOgl()) {
                throw new IOException("Save the scene from the editor to reset its physics preview.");
            }
            app.resetPhysicsInThread();
        }
    }

    /**
     * @return the currentSceneRequest
     */
    public SceneRequest getCurrentSceneRequest() {
        return currentSceneRequest;
    }

    @Override
    public void handleError(String msg, Throwable t) {
        SceneOpenPresentation pending = openingScene;
        if (pending != null) {
            pending.close();
        }
        if (msg == null) {
            msg = t.getMessage();
        }
        if (!started) {
            showStartupErrorMessage(t);
        } else if (lastError != null && !lastError.equals(msg)) {
            logger.log(Level.SEVERE, msg, t);
            lastError = msg;
        }
    }

    public static void showStartupErrorMessage(Throwable exception) {
        com.jme3.gde.core.renderdoc.RenderDocSupport.graphicsInitialized();
        if (failMessageShown) {
            logger.log(Level.INFO, exception.getMessage(), exception);
            return;
        }
        failMessageShown = true;
        NotifyUtil.show("Error starting OpenGL context!", "Click here to go to troubleshooting web page.", MessageType.EXCEPTION, lst, 0);
        logger.log(Level.INFO, exception.getMessage(), exception);
    }

    private static final ActionListener lst = (ActionEvent e) -> {
        try {
            HtmlBrowser.URLDisplayer.getDefault().showURL(
                    URI.create("https://wiki.jmonkeyengine.org/docs/3.4/sdk/troubleshooting.html#troubleshooting-jmonkeyengine3-sdk").toURL());
        } catch (MalformedURLException ex) {
            Exceptions.printStackTrace(ex);
        }
    };

    @Override
    public RenderManager getRenderManager() {
        return renderManager;
    }

    @Override
    public ViewPort getViewPort() {
        return viewPort;
    }

    @Override
    public ViewPort getGuiViewPort() {
        return guiViewPort;
    }

    public Node getGuiNode() {
        return guiNode;
    }

    /**
     * Gets the RootNode of this Application.
     * Warning: With great Power comes great responsibility ;)
     * You shouldn't use this unless you exactly know about it's implications.
     * Adding Spatials here won't make them Serialize into the .j3o file...
     * @return
     */
    public Node getRootNode() {
        return rootNode;
    }

    public AbstractCameraController getActiveCameraController() {
        return activeCamController;
    }

    public void setActiveCameraController(AbstractCameraController activeCamController) {
        this.activeCamController = activeCamController;
    }

    public boolean isOgl() {
        return Thread.currentThread() == thread;
    }

    public boolean isAwt() {
        return java.awt.EventQueue.isDispatchThread();
    }

    public void enableNormalView(boolean selected) {
        if(selected) {
            stateManager.attach(new NormalViewState());
        } else if(stateManager.getState(NormalViewState.class) != null) {
            stateManager.detach(stateManager.getState(NormalViewState.class));
        }
    }
}
