import com.jme3.gde.core.sceneexplorer.nodes.primitives.CreateBoxPanel;
import java.awt.*;
import javax.swing.*;
public class PrimitiveWidthCheck {
    static void check(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JSpinner && (child.getX() < 0 || child.getX()+child.getWidth()>parent.getWidth())) {
                throw new AssertionError("Clipped spinner " + child.getBounds());
            }
            if (child instanceof Container nested) { check(nested); }
        }
    }
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (int size : new int[]{14,18,24}) {
                for (String key : new String[]{"Label.font","ComboBox.font","TextField.font","Spinner.font","CheckBox.font"}) {
                    UIManager.put(key, new Font("Dialog",Font.PLAIN,size));
                }
                CreateBoxPanel panel = new CreateBoxPanel();
                JFrame frame = new JFrame("Primitive width regression");
                frame.setContentPane(panel);
                frame.pack();
                frame.setVisible(true);
                try {
                    Dimension before = panel.getPreferredSize();
                    var field = panel.getNewGeomPanel().getClass().getDeclaredField("inMatDef");
                    field.setAccessible(true);
                    JComboBox<String> combo = (JComboBox<String>)field.get(panel.getNewGeomPanel());
                    combo.addItem("Project/" + "very_long_material_path/".repeat(20) + "Surface.j3md");
                    combo.setSelectedIndex(combo.getItemCount()-1);
                    frame.validate();
                    if (!before.equals(panel.getPreferredSize())) { throw new AssertionError("Async list resized form"); }
                    check(panel);
                    if (!combo.getToolTipText().equals(combo.getSelectedItem())) { throw new AssertionError("Full path tooltip"); }
                    System.out.println("PRIMITIVE_WIDTH_PASS font="+size+" size="+frame.getSize());
                } catch(Exception failure) { throw new RuntimeException(failure); }
                finally { frame.dispose(); }
            }
        });
        System.out.println("PRIMITIVE_DIALOG_WIDTH_PASS");
        System.exit(0);
    }
}
