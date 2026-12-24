package com.jme3.gde.core.scene;

import com.jme3.gde.core.renderdoc.RenderDocSupport;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.SrgbPresentation;
import com.jme3.renderer.ViewPort;
import com.jme3.renderer.vulkan.VulkanPanelContext;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeSystem;
import com.jme3.system.Platform;
import com.jme3.system.awt.AwtPanel;
import com.jme3.system.awt.AwtPanelsContext;
import com.jme3.system.awt.PaintMode;
import com.jme3.system.lwjgl.WindowsHdrAwtPanel;
import com.jme3.texture.FrameBuffer;
import java.awt.Graphics;
import java.util.Locale;

/**
 * Desktop AWT context for custom rendering. Upstream forces OpenGL 3.2, while
 * surface capture/deferred need 3.3 and GPU tiled culling needs 4.3. Defaults to
 * 4.3 on Windows/Linux, 3.3 on macOS. Set jme.sdk.previewOpenGL=3.3 for older GPUs;
 * that mode keeps deferred rendering and uses the engine's CPU tiled fallback.
 * Context/backend version changes require restarting the SDK; path changes are
 * enqueued. Viewer3D's RGI preference selects Vulkan on the next start. Its API
 * version defaults to 1.0, overridable with jme.sdk.previewVulkan=1.0..1.4.
 * Vulkan presents the main viewer directly to its AWT peer when supported.
 * Other panels, explicit repaint mode and unsupported surfaces retain the original AWT transfer.
 * Closing the final scene retires the viewer device on the context thread.
 * Embedded previews use an EDT-owned mouse capture adapter with ordered events
 * and edge-only recentering. Right-button release/focus loss restores the cursor.
 * <pre>{@code
 * // 第一步：SDK 的 Swing 预览使用此上下文（Windows 默认支持 GPU compute）。
 * settings.setCustomRenderer(PreviewPanelsContext.class);
 * // 第二步：旧显卡启动时添加 -J-Djme.sdk.previewOpenGL=3.3，重启后使用 CPU fallback。
 * // 第三步：在渲染线程切换路径；选择 Forward 恢复，不需要重建图形上下文。
 * application.enqueue(() -> application.getViewPort().setRenderPath(RenderPath.Forward));
 * }</pre>
 */
public final class PreviewPanelsContext extends AwtPanelsContext {
    public PreviewPanelsContext() {
        mouseInput = new PreviewMouseInput();
    }

    @Override
    public void create(boolean waitFor) {
        if (PreviewRgi.active() != PreviewRgi.Backend.Vulkan) {
            super.create(waitFor);
            return;
        }
        String renderer = settings.getRenderer();
        settings.putInteger("VulkanApiVersion", settings.getVulkanApiVersion());
        settings.setCustomRenderer(VulkanPanelContext.class);
        try {
            super.create(waitFor);
        } finally {
            settings.setRenderer(renderer);
        }
    }

    boolean openViewer(AwtPanel panel, RenderManager manager, boolean capture) {
        if (!(panel instanceof ViewerPanel viewer) || viewer.open || !viewer.isShowing()
                || viewer.getWidth() <= 0 || viewer.getHeight() <= 0) {
            return false;
        }
        try {
            if (capture) {
                RenderDocSupport.beforeViewerDevice();
            }
            boolean changed = viewer.attachViewer(manager);
            viewer.open = viewer.host().isViewerOpen();
            viewer.closed = false;
            return changed;
        } finally {
            if (capture) {
                RenderDocSupport.graphicsInitialized();
            }
        }
    }

    boolean closeViewer(AwtPanel panel, RenderManager manager) {
        if (!(panel instanceof ViewerPanel viewer)) {
            return false;
        }
        viewer.open = false;
        viewer.closed = true;
        viewer.resources = null;
        viewer.nativeFrame = false;
        return viewer.host().closeViewer(manager);
    }

    // Vulkan reads its frame cap from a snapshot. The outer AWT restart is a
    // no-op, so refresh the offscreen target on the next render-loop iteration.
    void applyVulkanFrameLimit() {
        if (PreviewRgi.active() == PreviewRgi.Backend.Vulkan && actualContext != null) {
            actualContext.restart();
        }
    }

    @Override
    protected AwtPanel newPanel(PaintMode paintMode, boolean srgb, int bitsPerPixel) {
        if (paintMode == PaintMode.Repaint && listener instanceof com.jme3.gde.core.editor.SceneApplication) {
            // Standalone editors always paint the whole image. Canvas.update()
            // otherwise exposes a cleared rectangle between consecutive frames.
            return new AwtPanel(paintMode, srgb, bitsPerPixel) {
                @Override
                public void update(Graphics graphics) {
                    paint(graphics);
                }
            };
        }
        if (PreviewRgi.active() == PreviewRgi.Backend.Vulkan) {
            return new ViewerPanel(paintMode, srgb, bitsPerPixel);
        }
        if (PreviewRgi.active() == PreviewRgi.Backend.OpenGL
                && JmeSystem.getPlatform().getOs() == Platform.Os.Windows) {
            return new WindowsHdrAwtPanel(paintMode, srgb, bitsPerPixel);
        }
        return super.newPanel(paintMode, srgb, bitsPerPixel);
    }

    private final class ViewerPanel extends AwtPanel {
        private final boolean repaintMode;
        private boolean open;
        private boolean closed;
        private volatile boolean nativeFrame;
        private PreviewVulkanTargets resources;

        ViewerPanel(PaintMode paintMode, boolean srgb, int bitsPerPixel) {
            super(paintMode, srgb, bitsPerPixel);
            repaintMode = paintMode == PaintMode.Repaint;
        }

        private VulkanPanelContext host() {
            return (VulkanPanelContext) actualContext;
        }

        private boolean attachViewer(RenderManager manager) {
            boolean changed = host().openViewer(manager, this, getNativePeerRevision());
            resources = PreviewVulkanTargets.open(manager.getRenderer());
            return changed;
        }

        @Override
        public void postFrame(FrameBuffer out) {
            super.postFrame(out);
            // AwtPanel skips presentation on resize frames. Subscribe before
            // onFrameEnd disposes the previous targets and reshapes filters.
            if (resources != null) {
                resources.observe();
            }
        }

        @Override
        public void reshape(ViewPort view, int width, int height) {
            super.reshape(view, width, height);
            if (resources != null) {
                resources.releaseDisposed();
            }
        }

        @Override
        public boolean isActiveDrawing() {
            return !closed && super.isActiveDrawing() && isShowing();
        }

        @Override
        public boolean checkVisibilityState() {
            return !closed && super.checkVisibilityState();
        }

        @Override
        protected FrameResult presentNativeFrame(RenderManager manager, FrameBuffer target, SrgbPresentation output) {
            FrameResult result = FrameResult.AWT;
            if (open && !repaintMode) {
                result = host().present(this, getNativePeerRevision(), manager, target, output);
            }
            if (resources != null) {
                // Shader sRGB encoding can import a separate presentation target.
                resources.observe();
            }
            nativeFrame = result != FrameResult.AWT;
            return result;
        }

        @Override
        protected void releaseNativePresentation() {
            if (open) {
                host().detachPanel();
            }
            nativeFrame = false;
        }

        @Override
        public void paint(Graphics graphics) {
            if (!nativeFrame) {
                super.paint(graphics);
            }
        }

        @Override
        public void update(Graphics graphics) {
            if (!nativeFrame) {
                super.update(graphics);
            }
        }
    }

    /** Shared renderer choice for embedded panels and the optional canvas preview. */
    public static String previewRenderer() {
        if (PreviewRgi.active() == PreviewRgi.Backend.Vulkan) {
            String version = System.getProperty("jme.sdk.previewVulkan", "1.0");
            switch (version) {
                case "1.0":
                    return AppSettings.VULKAN_10;
                case "1.1":
                    return AppSettings.VULKAN_11;
                case "1.2":
                    return AppSettings.VULKAN_12;
                case "1.3":
                    return AppSettings.VULKAN_13;
                case "1.4":
                    return AppSettings.VULKAN_14;
                default:
                    throw new IllegalArgumentException("jme.sdk.previewVulkan must be1.0..1.4");
            }
        }
        String fallback = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")
                ? "3.3" : "4.3";
        String version = System.getProperty("jme.sdk.previewOpenGL", fallback);
        if ("3.3".equals(version)) {
            return AppSettings.LWJGL_OPENGL33;
        }
        if ("4.3".equals(version)) {
            return AppSettings.LWJGL_OPENGL43;
        }
        throw new IllegalArgumentException("jme.sdk.previewOpenGL must be 3.3 or 4.3");
    }

    @Override
    protected String selectRenderer(AppSettings settings) {
        return previewRenderer();
    }
}
