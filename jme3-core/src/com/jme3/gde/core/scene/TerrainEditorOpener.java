package com.jme3.gde.core.scene;

import com.jme3.scene.Spatial;
import java.awt.event.ActionEvent;
import javax.swing.AbstractAction;
import javax.swing.Action;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.Lookup;

/** Optional terrain module entry point. Calls and editor installation belong to EDT. */
public interface TerrainEditorOpener {
    /** Opens the selected terrain in the current editable scene, or explains why it cannot open. */
    void open(Spatial selected);

    /**
     * 第一步：在 Scene Explorer 选中地形对象。
     * 第二步：右键选择 Open in Terrain Editor；非地形对象会显示提示。
     * 第三步：编辑后保存场景；入口使用当前场景，不重新加载磁盘文件。
     * The optional terrain module is resolved on invocation on EDT.
     */
    static Action nodeAction(Spatial selected) {
        return new AbstractAction("Open in Terrain Editor") {
            @Override
            public void actionPerformed(ActionEvent event) {
                TerrainEditorOpener opener = Lookup.getDefault().lookup(TerrainEditorOpener.class);
                if (opener == null) {
                    DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                            "The Terrain Editor module is unavailable.", NotifyDescriptor.INFORMATION_MESSAGE));
                    return;
                }
                opener.open(selected);
            }
        };
    }
}
