package com.jme3.gde.cinematics;

import com.jme3.gde.core.assets.BinaryModelDataObject;
import java.awt.BorderLayout;
import java.awt.Dimension;
import org.openide.util.ImageUtilities;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/**
 * Movie editor entry point. Source scenes are referenced, never overwritten.
 * <pre>
 * 第一步：Window / Cinematics 打开电影编辑器，Bind current saved scene 绑定场景。
 * 第二步：也可右键项目 J3O，选择 Open in Cinematics。
 * 第三步：编辑独立电影文档，保存后输出 PNG 帧序列。
 * </pre>
 */
public final class CinematicsTopComponent extends TopComponent {

    private static CinematicsTopComponent instance;

    private final MovieEditorPanel editor = new MovieEditorPanel();

    public CinematicsTopComponent() {
        setName("Cinematics");
        setToolTipText("Camera shots, animation tracks and frame sequence output");
        setIcon(ImageUtilities.loadImage("com/jme3/gde/cinematics/movie16.png", true));
        setLayout(new BorderLayout());
        add(editor);
        setPreferredSize(new Dimension(1100, 760));
    }

    public static synchronized CinematicsTopComponent getDefault() {
        if (instance == null) {
            instance = new CinematicsTopComponent();
        }
        return instance;
    }

    public static synchronized CinematicsTopComponent findInstance() {
        TopComponent window = WindowManager.getDefault().findTopComponent("CinematicsTopComponent");
        return window instanceof CinematicsTopComponent ? (CinematicsTopComponent) window : getDefault();
    }

    /**
     * Opens a saved scene from its context menu, on EDT.
     */
    public static void openScene(BinaryModelDataObject data) {
        CinematicsTopComponent window = findInstance();
        window.open();
        window.requestActive();
        window.editor.bind(data);
    }

    @Override
    public boolean canClose() {
        return editor.canClose();
    }

    @Override
    public int getPersistenceType() {
        return PERSISTENCE_NEVER;
    }

    @Override
    protected String preferredID() {
        return "CinematicsTopComponent";
    }

    @Override
    public void componentOpened() {
        editor.reopen();
    }

    @Override
    public void componentClosed() {
        editor.close();
    }
}
