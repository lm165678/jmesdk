package com.jme3.gde.core.scene;

import com.jme3.input.event.MouseButtonEvent;

/**
 * Carries the AWT Ctrl state with the click across the render queue. A key
 * pressed before focus entered the viewport has no matching viewer key event.
 * 第一步：在场景树按住 Ctrl，移到视口。第二步：左键点选或取消物体。
 * 第三步：松开 Ctrl，下一次点击恢复单选。普通引擎事件使用键盘状态。
 */
public final class PreviewMouseButtonEvent extends MouseButtonEvent {
    private final boolean controlDown;

    PreviewMouseButtonEvent(int button, boolean pressed, int x, int y, boolean controlDown) {
        super(button, pressed, x, y);
        this.controlDown = controlDown;
    }

    public boolean isControlDown() {
        return controlDown;
    }
}
