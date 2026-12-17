/* Copyright (c) 2009-2026 jMonkeyEngine. Licensed under the BSD 3-Clause license. */
package com.jme3.gde.core.scene;

import com.jme3.app.state.AppStateManager;
import com.jme3.material.Material;
import com.jme3.post.WorldSettings;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Spatial;
import com.jme3.scene.plugins.sdf.SDFGIAppState;
import com.jme3.scene.plugins.sdf.SDFGISettings;
import java.beans.PropertyChangeListener;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.event.SwingPropertyChangeSupport;

/**
 * Editor-only controls for the current scene's live SDFGI state. The EDT can request
 * changes and read the last reported status. The render thread owns the state,
 * the loaded scene and the project snapshot. Closing the scene discards overrides.
 * <pre>{@code
 * // 第一步：打开有 SDF 和表面缓存的场景，选择 Forward 或 Deferred 和 Lit。
 * SdfGiPreview preview = SceneApplication.getApplication().getSdfGiPreview();
 * // 第二步：Visualize → SDFGI → Indirect light，按场景和项目参数临时开启并只显示间接光。
 * preview.setMode(SdfGiPreview.Mode.INDIRECT);
 * // 第三步：冻结探针检查可见度，恢复更新时可以重置历史。
 * preview.setFrozen(true);
 * preview.setMode(SdfGiPreview.Mode.VISIBILITY);
 * // Forward 和 Deferred 均可查看探针球，使用 POSITIONS、IRRADIANCE 或 MOMENTS。
 * preview.setMode(SdfGiPreview.Mode.IRRADIANCE);
 * // 查看遮挡格子。先在 WorldSetting → SDFGI 启用 GPU near field，再看距离场。
 * preview.setMode(SdfGiPreview.Mode.VOXELS);
 * preview.setMode(SdfGiPreview.Mode.GPU_DISTANCE);
 * // 在 SDK 中查看带表面颜色的连续距离场。切回 PROJECT 后不再渲染该视图。
 * preview.setMode(SdfGiPreview.Mode.GPU_SURFACE);
 * // 关闭 Near surface cards 后用 MESH_ALBEDO、MESH_NORMAL、MESH_EMISSION 检查网格属性。
 * preview.setMode(SdfGiPreview.Mode.MESH_ALBEDO);
 * preview.setFrozen(false);
 * preview.resetHistory();
 * // 第四步：恢复场景配置，未覆盖的字段继承项目设置。所有可视化操作均不写项目或场景。
 * preview.setMode(SdfGiPreview.Mode.PROJECT);
 * }</pre>
 */
public final class SdfGiPreview {
    /** PROJECT follows the scene over Render → SDFGI. OFF disables the preview. Other modes force it on. */
    public enum Mode {
        PROJECT(0), OFF(0), LIGHTING(0), INDIRECT(1), CASCADES(2), VISIBILITY(3), COVERAGE(4),
        POSITIONS(5), IRRADIANCE(6), MOMENTS(7), VOXELS(8),
        GPU_DISTANCE(9), GPU_SURFACE(9), MESH_ALBEDO(10), MESH_NORMAL(11), MESH_EMISSION(12);

        private final int debug;

        Mode(int debug) {
            this.debug = debug;
        }
    }

    private Material surface;
    private volatile Mode mode = Mode.PROJECT;
    private volatile boolean frozen;
    private final AtomicBoolean reset = new AtomicBoolean();
    private volatile String status = "No open scene";
    private volatile boolean running;
    private volatile boolean requested;
    private Spatial root;
    private final SwingPropertyChangeSupport changes = new SwingPropertyChangeSupport(this, true);
    private volatile SDFGISettings project = new SDFGISettings();
    private WorldSettings world;
    private long revision;
    private SDFGISettings effective;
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
        effective = null;
    }

    void configure(SDFGISettings settings) {
        SDFGISettings previous = project;
        project = new SDFGISettings(settings);
        effective = null;
        changes.firePropertyChange("project", previous, new SDFGISettings(project));
    }

    /** Returns an independent copy of the project defaults for inherited inspector fields. */
    public SDFGISettings getProjectDefaults() {
        return new SDFGISettings(project);
    }

    /** Notify the EDT after the asynchronous project load or a project settings edit. */
    public void addProjectListener(PropertyChangeListener listener) {
        changes.addPropertyChangeListener(listener);
    }

    /** Remove the inspector listener when the panel is no longer displayed. */
    public void removeProjectListener(PropertyChangeListener listener) {
        changes.removePropertyChangeListener(listener);
    }

    // The render thread owns WorldSettings. Merge only when an input changes,
    // including an undo that removes the control or a redo that reattaches it.
    private void resolveSettings() {
        WorldSettings current = root == null ? null : root.getControl(WorldSettings.class);
        // Disabling a control leaves its override revision unchanged. Treat it
        // as absent so re-enabling the same instance also refreshes the merge.
        if (current != null && !current.isEnabled()) {
            current = null;
        }
        long version = current == null ? 0L : current.getSdfGiOverridesVersion();
        if (effective == null || current != world || version != revision) {
            world = current;
            revision = version;
            effective = project;
            if (world != null) {
                try {
                    effective = project.withOverrides(world.getSdfGiOverrides());
                } catch (IllegalArgumentException invalid) {
                    Logger.getLogger(SdfGiPreview.class.getName()).log(Level.WARNING,
                            "Invalid scene SDFGI overrides. Restoring project settings.", invalid);
                }
            }
        }
    }

    // Called before AppStateManager.update. The viewport processor uses up-to-date transforms.
    void sync(AppStateManager states, ViewPort view, boolean lit, boolean hidden) {
        resolveSettings();
        Mode selection = mode;
        if (root == null || selection == Mode.OFF || (selection == Mode.PROJECT && !effective.isEnabled())) {
            detach();
            status = root == null ? "No open scene" : selection == Mode.OFF
                    ? "Disabled in viewer" : "Disabled in scene or project settings";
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
        if (state == null || applied != effective) {
            SDFGISettings active = new SDFGISettings(effective);
            active.setEnabled(true);
            if (state == null) {
                state = new SDFGIAppState(root, view, active);
                manager = states;
                manager.attach(state);
            } else {
                state.setSettings(active);
            }
            applied = effective;
        }
        state.setEnabled(true);
        if (selection == Mode.GPU_SURFACE && effective.isGpuDistanceField()) {
            if (surface == null) {
                surface = new Material(states.getApplication().getAssetManager(),
                        "com/jme3/gde/core/scene/processors/sdf/NearSurface.j3md");
                state.setDistanceDebugMaterial(surface);
            }
        } else if (surface != null) {
            state.setDistanceDebugMaterial(null);
            surface = null;
        }
        state.setDebugMode(selection.debug);
        state.setFrozen(frozen);
        if (reset.getAndSet(false)) {
            state.resetHistory();
        }
        running = true;
    }

    void publishStatus() {
        if (running) {
            status = state.getStatus();
        }
    }

    private void detach() {
        requested = false;
        running = false;
        if (state != null) {
            // Drop bindings before a final Vulkan viewer close. AppState cleanup is deferred.
            state.setEnabled(false);
            state.setDistanceDebugMaterial(null);
            surface = null;
            manager.detach(state);
            manager = null;
            state = null;
            applied = null;
        }
    }

    void close() {
        detach();
        root = null;
        world = null;
        effective = null;
        project = new SDFGISettings();
        setMode(Mode.PROJECT);
        reset.set(false);
        status = "No open scene";
    }
}
