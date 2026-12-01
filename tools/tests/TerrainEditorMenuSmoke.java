import com.jme3.gde.core.scene.TerrainEditorOpener;
import com.jme3.gde.terraineditor.SceneTerrainEditorOpener;
import com.jme3.scene.Node;
import java.awt.Dialog;
import javax.swing.Action;
import javax.swing.SwingUtilities;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Isolated EDT menu rejection check; does not start the SDK or a renderer. */
public final class TerrainEditorMenuSmoke {
    private static int prompts;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(new SceneTerrainEditorOpener(), new DialogDisplayer() {
                @Override
                public Object notify(NotifyDescriptor descriptor) {
                    throw new AssertionError("Unexpected blocking dialog");
                }

                @Override
                public void notifyLater(NotifyDescriptor descriptor) {
                    if (!descriptor.getMessage().toString().contains("Select a terrain object")) {
                        throw new AssertionError(descriptor.getMessage());
                    }
                    prompts++;
                }

                @Override
                public Dialog createDialog(DialogDescriptor descriptor) {
                    throw new AssertionError("Unexpected editor dialog");
                }
            }));
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        SwingUtilities.invokeAndWait(() -> {
            for (Node selection : new Node[]{null, new Node("ordinary scene node")}) {
                Action action = TerrainEditorOpener.nodeAction(selection);
                if (!action.isEnabled() || !"Open in Terrain Editor".equals(action.getValue(Action.NAME))) {
                    throw new AssertionError("Menu must remain available for the explanatory prompt");
                }
                action.actionPerformed(null);
                if (selection != null && selection.getParent() != null) {
                    throw new AssertionError("Selection was reparented");
                }
            }
            if (prompts != 2) {
                throw new AssertionError("Expected two prompts, got " + prompts);
            }
        });
        System.out.println("PASS: menu label, enabled state, empty/non-terrain prompts on EDT");
    }
}
