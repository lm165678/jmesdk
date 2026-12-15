/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.scene;

import com.jme3.app.state.AppStateManager;
import com.jme3.renderer.RenderPath;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Spatial;
import com.jme3.scene.plugins.sdf.SDFGIAppState;
import com.jme3.scene.plugins.sdf.SDFGISettings;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Editor-only controls for the current scene's live SDFGI state. The EDT can request
 * changes and read the last reported status. The render thread owns the state,
 * the loaded scene and the project snapshot. Closing the scene discards overrides.
 * <pre>{@code
 * // 第一步：打开有 SDF 和表面缓存的场景，选择 Forward 或 Deferred 和 Lit。
 * SdfGiPreview preview = SceneApplication.getApplication().getSdfGiPreview();
 * // 第二步：Visualize → SDFGI → Indirect light，按项目参数临时开启并只显示间接光。
 * preview.setMode(SdfGiPreview.Mode.INDIRECT);
 * // 第三步：冻结探针检查可见度，恢复更新时可以重置历史。
 * preview.setFrozen(true);
 * preview.setMode(SdfGiPreview.Mode.VISIBILITY);
 * // 查看实际体素单元，切回 PROJECT 恢复项目配置。
 * preview.setMode(SdfGiPreview.Mode.VOXELS);
 * preview.setFrozen(false);
 * preview.resetHistory();
 * // 第四步：恢复项目默认值。所有可视化操作均不写项目或场景。
 * preview.setMode(SdfGiPreview.Mode.PROJECT);
 * }</pre>
 */
public final class SdfGiPreview {
    /** PROJECT follows Render → SDFGI. OFF disables the preview. Other modes force it on. */
    public enum Mode {
        PROJECT(0), OFF(0), LIGHTING(0), INDIRECT(1), CASCADES(2), VISIBILITY(3), COVERAGE(4),
        POSITIONS(5), IRRADIANCE(6), MOMENTS(7), VOXELS(8);

        private final int debug;

        Mode(int debug) {
            this.debug = debug;
        }
    }

    private volatile Mode mode = Mode.PROJECT;
    private volatile boolean frozen;
    private final AtomicBoolean reset = new AtomicBoolean();
    private volatile String status = "No open scene";
    private volatile boolean running;
    private volatile boolean requested;
    private boolean forwardOverlay;
    private Spatial root;
    private SDFGISettings project = new SDFGISettings();
    private SDFGISettings applied;
    private SDFGIAppState state;
    private AppStateManager manager;

    SdfGiPreview() {
    }

    public Mode getMode() {
        return mode;
    }

    /** Changes the temporary override. Restoring PROJECT or OFF also ends a freeze. */
    public void setMode(Mode value) {
        mode = Objects.requireNonNull(value);
        if (value == Mode.PROJECT || value == Mode.OFF) {
            frozen = false;
        }
    }

    public boolean isFrozen() {
        return frozen;
    }

    /** Hold probe updates without touching the camera or scene simulation. */
    public void setFrozen(boolean value) {
        frozen = value;
    }

    /** Request a history reset on the next active frame. */
    public void resetHistory() {
        reset.set(true);
    }

    /** True when a state is running. Check status for missing inputs or renderer limitations. */
    public boolean isRunning() {
        return running;
    }

    /** Includes paused previews and requests waiting for the Lit view. */
    public boolean isRequested() {
        return requested;
    }

    public String getStatus() {
        return status;
    }

    void open(Spatial scene) {
        root = scene;
    }

    void configure(SDFGISettings settings) {
        project = new SDFGISettings(settings);
    }

    // Called before AppStateManager.update. The viewport processor uses up-to-date transforms.
    void sync(AppStateManager states, ViewPort view, boolean lit, boolean hidden) {
        Mode selection = mode;
        if (root == null || selection == Mode.OFF || (selection == Mode.PROJECT && !project.isEnabled())) {
            detach();
            status = root == null ? "No open scene" : selection == Mode.OFF
                    ? "Disabled in viewer" : "Disabled in Project Properties → Render → SDFGI";
            return;
        }
        requested = true;
        if (hidden) {
            // SceneApplication skips this viewport while hidden. Retain the grid
            // to avoid a full upload each time the user switches editor tabs.
            running = false;
            status = "Viewer hidden";
            return;
        }
        if (!lit) {
            if (state != null && state.isEnabled()) {
                state.setEnabled(false);
            }
            running = false;
            status = "Select the Lit view";
            return;
        }
        if (state == null || applied != project) {
            SDFGISettings active = new SDFGISettings(project);
            active.setEnabled(true);
            if (state == null) {
                state = new SDFGIAppState(root, view, active);
                manager = states;
                manager.attach(state);
            } else {
                state.setSettings(active);
            }
            applied = project;
        }
        state.setEnabled(true);
        forwardOverlay = view.getRenderPath() == RenderPath.Forward && selection.debug >= 5 && selection.debug <= 7;
        state.setDebugMode(forwardOverlay ? 0 : selection.debug);
        state.setFrozen(frozen);
        if (reset.getAndSet(false)) {
            state.resetHistory();
        }
        running = true;
    }

    void publishStatus() {
        if (running) {
            status = forwardOverlay ? "Probe spheres require Deferred. Showing Forward lighting." : state.getStatus();
        }
    }

    private void detach() {
        requested = false;
        running = false;
        if (state != null) {
            // Drop bindings before a final Vulkan viewer close. AppState cleanup is deferred.
            state.setEnabled(false);
            manager.detach(state);
            manager = null;
            state = null;
            applied = null;
        }
    }

    void close() {
        detach();
        root = null;
        project = new SDFGISettings();
        setMode(Mode.PROJECT);
        reset.set(false);
        status = "No open scene";
    }
}
