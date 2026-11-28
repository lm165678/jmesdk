package com.jme3.gde.texturetools;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import javax.swing.JFrame;
import org.openide.awt.ActionID;
import org.openide.awt.ActionReference;
import org.openide.awt.ActionRegistration;

/**
 * Opens the offline physical-atmosphere LUT tool; no renderer is started.
 * 第一步：Tools → Textures → SkyLutTool，编辑大气光学参数和 LUT 分辨率。
 * 第二步：Generate 在后台生成真实透射率与多次散射表，预览显示尺寸和线性数据。
 * 第三步：Browse 选择当前打开工程的 Assets，填写相对资产键并 Export。
 * 第四步：天空选择 PhysicalAtmosphere，使用导出 SkySettings 中相同参数与 LUT 路径。
 * 参数不匹配时引擎重新计算；本工具不会替换场景或自动保存 J3O 场景。
 * Closing cancels generation. A publication already in progress completes or
 * restores its original files; ordinary replacement is the non-atomic fallback.
 */
@ActionID(category = "Textures", id = "com.jme3.gde.texturetools.SkyLutAction")
@ActionRegistration(displayName = "#CTL_SkyLutTool")
@ActionReference(path = "Menu/Tools/Textures", position = 130)
public final class SkyLutAction implements ActionListener {
    @Override
    public void actionPerformed(ActionEvent event) {
        JFrame window = new JFrame("SkyLutTool");
        SkyLutPanel panel = new SkyLutPanel();
        window.setContentPane(panel);
        window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        window.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent event) {
                panel.close();
            }
        });
        window.setSize(820, 740);
        window.setLocationByPlatform(true);
        window.setVisible(true);
    }
}
