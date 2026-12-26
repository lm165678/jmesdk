package com.jme3.gde.core.scene.instances;

import static com.jme3.gde.core.assets.WorldEditorMessages.text;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.properties.Vector3fPropertyEditor;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.math.FastMath;
import com.jme3.math.Transform;
import com.jme3.math.Vector3f;
import com.jme3.scene.instancing.FastInstancedNode;
import java.awt.EventQueue;
import java.beans.PropertyEditor;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.openide.nodes.PropertySupport;
import org.openide.nodes.Sheet;

/**
 * A single editor selection per layer wrapper. Swing reads snapshots only.
 * 第一步：在场景树单选快速层，在 Properties 查看实例数、分块数和边长。
 * 第二步：点击视口中的一株，或输入 ID。位置、角度和缩放使用层内局部坐标。
 * 第三步：修改属性或使用 W/E/R，Delete 删除该株，输入 -1 回到整层。可撤销和重做。
 */
public final class FastInstanceProperties {
    private record Snapshot(long revision, int count, int cells, float size, int id, Transform local) {
    }

    private final FastInstancedNode layer;
    private final Runnable refresh;
    private final boolean readOnly;
    private volatile Snapshot state;

    public FastInstanceProperties(FastInstancedNode layer, boolean readOnly, Runnable refresh) {
        this.layer = layer;
        this.readOnly = readOnly;
        this.refresh = refresh;
        state = snapshot(-1);
    }

    public FastInstancedNode layer() {
        return layer;
    }

    public int id() {
        return state.id;
    }

    private Snapshot snapshot(int id) {
        Transform local = id >= 0 ? layer.getInstanceTransform(id, null) : null;
        return new Snapshot(layer.getInstanceRevision(), layer.getInstanceCount(), layer.getCellCount(),
                layer.getCellSize(), id, local);
    }

    /** Scene thread. A deleted slot may be reused, so clear it on membership changes. */
    public void sync() {
        Snapshot previous = state;
        if (previous.revision != layer.getInstanceRevision()) {
            int id = previous.count == layer.getInstanceCount() && layer.hasInstance(previous.id)
                    ? previous.id : -1;
            select(id);
        }
    }

    /** Scene thread. The selection itself is never saved or added to undo history. */
    public void select(int id) {
        if (id != -1 && !layer.hasInstance(id)) {
            throw new IllegalArgumentException(text("fastEmpty"));
        }
        Snapshot next = snapshot(id);
        if (!next.equals(state)) {
            state = next;
            EventQueue.invokeLater(refresh);
        }
    }

    private void submit(Consumer<SceneRequest> change) {
        SceneApplication app = SceneApplication.getApplication();
        SceneRequest request = app.getCurrentSceneRequest();
        Snapshot expected = state;
        app.enqueue(() -> {
            try {
                if (!readOnly && InstanceSceneAction.active(request)) {
                    InstanceSceneAction.check(request, layer);
                    if (state != expected || layer.getInstanceRevision() != expected.revision) {
                        throw new IllegalStateException(text("fastStale"));
                    }
                    change.accept(request);
                }
            } catch (RuntimeException failure) {
                WorldEditorSupport.error(failure);
                EventQueue.invokeLater(refresh);
            }
            return null;
        });
    }

    /** Scene thread. Delete never detaches the owner. */
    public void delete(SceneRequest request) {
        sync();
        if (readOnly || id() < 0 || !InstanceSceneAction.active(request)) {
            return;
        }
        try {
            InstanceSceneAction.check(request, layer);
            InstanceSceneAction.install(request, new FastInstanceAction.Change(layer, id(), null,
                    () -> request.getDataObject().setModified(true)));
            select(-1);
        } catch (RuntimeException failure) {
            WorldEditorSupport.error(failure);
        }
    }

    public void install(Sheet sheet) {
        Sheet.Set set = Sheet.createPropertiesSet();
        set.setName("FastInstancedNode");
        set.setDisplayName("FastInstancedNode");
        set.put(property("fastLive", Integer.class, () -> state.count, null));
        set.put(property("fastCellCount", Integer.class, () -> state.cells, null));
        set.put(property("fastCellSize", Float.class, () -> state.size, size -> {
            if (!Float.isFinite(size) || size <= 0) {
                throw new IllegalArgumentException(text("instanceNumber"));
            }
            submit(request -> {
                if (size != layer.getCellSize()) {
                    InstanceSceneAction.install(request, new FastInstanceAction.Resize(layer, size,
                            () -> request.getDataObject().setModified(true)));
                    sync();
                }
            });
        }));
        set.put(property("fastSelectedId", Integer.class, this::id, value -> submit(request -> select(value))));
        set.put(vector("fastPosition", 0));
        set.put(vector("fastAngles", 1));
        set.put(vector("fastSize", 2));
        sheet.put(set);
    }

    private <T> PropertySupport<T> property(String key, Class<T> type, Supplier<T> get, Consumer<T> set) {
        String label = text(key);
        return new PropertySupport<T>(key, type, label, label, true, !readOnly && set != null) {
            @Override
            public T getValue() {
                return get.get();
            }

            @Override
            public void setValue(T value) {
                if (canWrite()) {
                    set.accept(value);
                }
            }
        };
    }

    private PropertySupport<Vector3f> vector(String key, int component) {
        return new PropertySupport<Vector3f>(key, Vector3f.class, text(key), text("fastHelp"), true, !readOnly) {
            @Override
            public boolean canWrite() {
                return !readOnly && id() >= 0;
            }

            @Override
            public PropertyEditor getPropertyEditor() {
                return new Vector3fPropertyEditor();
            }

            @Override
            public Vector3f getValue() {
                Transform local = state.local;
                if (local == null) {
                    return null;
                }
                if (component == 1) {
                    float[] angles = local.getRotation().toAngles(null);
                    return new Vector3f(angles[0], angles[1], angles[2]).multLocal(FastMath.RAD_TO_DEG);
                }
                return (component == 0 ? local.getTranslation() : local.getScale()).clone();
            }

            @Override
            public void setValue(Vector3f input) {
                if (!canWrite()) {
                    return;
                }
                if (!Vector3f.isValidVector(input)
                        || component == 2 && (input.x == 0 || input.y == 0 || input.z == 0)) {
                    throw new IllegalArgumentException(text("instanceNumber"));
                }
                Vector3f value = input.clone();
                submit(request -> {
                    Transform local = state.local.clone();
                    if (component == 0) {
                        local.setTranslation(value);
                    } else if (component == 1) {
                        value.multLocal(FastMath.DEG_TO_RAD);
                        local.getRotation().fromAngles(value.x, value.y, value.z);
                    } else {
                        local.setScale(value);
                    }
                    if (!local.equals(state.local)) {
                        InstanceSceneAction.install(request, new FastInstanceAction.Change(layer, id(), local,
                                () -> request.getDataObject().setModified(true)));
                        sync();
                    }
                });
            }
        };
    }
}
