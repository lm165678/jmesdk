package com.jme3.gde.terraineditor;

/** Scene-thread double-click gate. Any camera drag cancels the entire click pair. */
final class TerrainCursorGesture {
    private static final long INTERVAL = 500_000_000L;
    private boolean down;
    private boolean pending;
    private long pressTime;
    private long lastTime;
    private float pressX;
    private float pressY;
    private float lastX;
    private float lastY;

    void press(long time, float x, float y) {
        down = true;
        pressTime = time;
        pressX = x;
        pressY = y;
    }

    void cancel() {
        down = false;
        pending = false;
    }

    boolean release(long time, float x, float y, float tolerance) {
        if (!down) {
            return false;
        }
        down = false;
        if (time - pressTime > INTERVAL || distance(x, y, pressX, pressY) > tolerance * tolerance) {
            pending = false;
            return false;
        }
        boolean doubleClick = pending && time - lastTime <= INTERVAL
                && distance(x, y, lastX, lastY) <= tolerance * tolerance;
        pending = !doubleClick;
        lastTime = time;
        lastX = x;
        lastY = y;
        return doubleClick;
    }

    private static float distance(float x, float y, float otherX, float otherY) {
        float dx = x - otherX;
        float dy = y - otherY;
        return dx * dx + dy * dy;
    }
}
