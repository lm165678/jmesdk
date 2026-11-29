package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.gde.core.properties.SceneExplorerProperty;
import java.lang.reflect.InvocationTargetException;
import java.util.function.Predicate;

/** Rejects invalid fog values before they reach the scene queue and undo history. */
final class FogProperty<T> extends SceneExplorerProperty<T> {
    private final Predicate<T> valid;

    @SuppressWarnings("unchecked")
    private FogProperty(AbstractSceneExplorerNode owner, Object object, Class<T> type,
                        String getter, String setter, Predicate<T> valid) throws NoSuchMethodException {
        // The inherited signature uses the property value type for its separate reflection target.
        super((T) object, type, getter, owner.isReadOnly() ? null : setter, owner);
        this.valid = valid;
    }

    static <T> FogProperty<T> create(AbstractSceneExplorerNode owner, Object object, Class<T> type,
                                     String getter, String setter, String name, Predicate<T> valid) {
        try {
            FogProperty<T> property = new FogProperty<>(owner, object, type, getter, setter, valid);
            property.setName(name);
            return property;
        } catch (NoSuchMethodException failure) {
            throw new IllegalStateException("Missing engine property " + getter, failure);
        }
    }

    static boolean nonnegative(float value) {
        return Float.isFinite(value) && value >= 0f;
    }

    static boolean unit(float value) {
        return nonnegative(value) && value <= 1f;
    }

    @Override
    public void setValue(T value) throws IllegalAccessException, InvocationTargetException {
        if (!canWrite()) {
            throw new IllegalAccessException("Read-only fog property");
        }
        if (value == null || !valid.test(value)) {
            throw new IllegalArgumentException("Invalid value for " + getName());
        }
        super.setValue(value);
    }
}
