package com.jme3.gde.core.scene;

import com.jme3.gde.core.Installer;
import java.util.prefs.Preferences;
import org.openide.util.NbPreferences;

/**
 * SDK preview backend preference. OpenGL remains the default. A selection takes
 * effect on the next SDK start because open editors share one renderer and its
 * GPU resources. Changing this preference never rewrites a scene or game project.
 * The jme.sdk.previewRGI process property overrides the stored preference.
 * <pre>{@code
 * // 第一步：Viewer3D 的 RGI 下拉框保存下一次启动使用的后端。
 * PreviewRgi.setPreferred(PreviewRgi.Backend.Vulkan);
 * // 第二步：重启 SDK 后所有预览使用该后端，现有场景文件不作修改。
 * // 第三步：选择 OpenGL 并重启，恢复 SDK 原有 GL 版本选择规则。
 * PreviewRgi.setPreferred(PreviewRgi.Backend.OpenGL);
 * }</pre>
 */
public final class PreviewRgi {
    public enum Backend {
        OpenGL, Vulkan
    }

    private static final String KEY = "preview_rgi";
    private static final Backend ACTIVE = readPreferred();

    private PreviewRgi() {
    }

    private static Preferences preferences() {
        return NbPreferences.forModule(Installer.class);
    }

    private static Backend readPreferred() {
        String configured = System.getProperty("jme.sdk.previewRGI");
        if (configured == null) {
            configured = preferences().get(KEY, Backend.OpenGL.name());
        }
        for (Backend backend : Backend.values()) {
            if (backend.name().equalsIgnoreCase(configured)) {
                return backend;
            }
        }
        throw new IllegalArgumentException("jme.sdk.previewRGI must be OpenGL or Vulkan");
    }

    public static Backend active() {
        return ACTIVE;
    }

    public static Backend preferred() {
        return readPreferred();
    }

    public static boolean isForcedByProperty() {
        return System.getProperty("jme.sdk.previewRGI") != null;
    }

    /** Save only; the current process retains its active graphics device. */
    public static void setPreferred(Backend backend) {
        preferences().put(KEY, java.util.Objects.requireNonNull(backend).name());
    }
}
