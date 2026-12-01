package com.jme3.gde.core.scene;

/**
 * Optional Scene Composer bridge for returning from a specialized editor on EDT.
 * <pre>
 * // 第一步：在 EDT 获取当前专用编辑器持有的 SceneRequest。
 * SceneComposerOpener opener = Lookup.getDefault().lookup(SceneComposerOpener.class);
 * // 第二步：安装了 Scene Composer 时，返回原场景；不从磁盘重新加载。
 * if (opener != null) {
 *     opener.open(request);
 * }
 * </pre>
 * The service can be absent when the module is disabled. The caller decides its
 * fallback; the terrain editor then uses its normal close lifecycle.
 */
public interface SceneComposerOpener {
    /** Reopens the request's live root and asset without reloading from disk. */
    void open(SceneRequest request);
}
