package com.jme3.gde.core.scene.instances;

import static com.jme3.gde.core.assets.WorldEditorMessages.text;
import com.jme3.scene.instancing.ClusteredInstancedNode;
import java.awt.GridLayout;
import java.text.ParseException;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

/**
 * Shared scene/import settings. ClusteredInstanceNode uses the engine's adaptive spatial tree.
 * 第一步：在导入窗口勾选实例化，或多选后选择 Tools / Instance。
 * 第二步：选择 InstancedNode 或 ClusteredInstanceNode，后者可设置叶容量和 CPU 剔除。
 * 第三步：确认后仅合并兼容的静态对象，未勾选时保留原始层级。
 */
public record InstanceOptions(InstanceSceneEdit.Mode mode, int leafCapacity, boolean cpuCulling) {
    public InstanceOptions {
        if (mode == null || leafCapacity < 4 || leafCapacity > 1024) {
            throw new IllegalArgumentException(text("instanceCapacity"));
        }
    }

    void configure(ClusteredInstancedNode node) {
        node.setLeafCapacity(leafCapacity);
        node.setCpuClusterCullingEnabled(cpuCulling);
    }

    /** EDT-only form. Pass immutable settings to the scene or import owner. */
    public static final class Form extends JPanel {
        private final JComboBox<String> type = new JComboBox<>(new String[]{"InstancedNode", text("clusteredInstances")});
        private final JSpinner capacity = new JSpinner(new SpinnerNumberModel(32, 4, 1024, 1));
        private final JCheckBox culling = new JCheckBox(text("instanceCpu"), true);

        public Form() {
            super(new GridLayout(0, 1, 4, 3));
            add(type);
            JPanel leaf = new JPanel(new java.awt.BorderLayout(6, 0));
            leaf.add(new JLabel(text("instanceCapacity")), java.awt.BorderLayout.WEST);
            leaf.add(capacity);
            add(leaf);
            add(culling);
            type.addActionListener(e -> active(type.isEnabled()));
            active(true);
        }

        public void active(boolean enabled) {
            type.setEnabled(enabled);
            boolean hierarchy = enabled && type.getSelectedIndex() == 1;
            capacity.setEnabled(hierarchy);
            culling.setEnabled(hierarchy);
        }

        public InstanceOptions value() throws ParseException {
            if (capacity.isEnabled()) {
                capacity.commitEdit();
            }
            return new InstanceOptions(type.getSelectedIndex() == 1
                    ? InstanceSceneEdit.Mode.CLUSTERED : InstanceSceneEdit.Mode.INSTANCE,
                    (Integer) capacity.getValue(), culling.isSelected());
        }
    }
}
