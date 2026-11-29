/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.core.assets.actions;

import com.jme3.gde.core.assets.MaterialInstances;
import com.jme3.gde.core.assets.ProjectAssetManager;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.SwingUtilities;
import org.openide.awt.ActionID;
import org.openide.awt.ActionReference;
import org.openide.awt.ActionReferences;
import org.openide.awt.ActionRegistration;
import org.openide.explorer.ExplorerManager;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataObject;
import org.openide.nodes.Node;
import org.openide.util.ContextAwareAction;
import org.openide.util.Lookup;
import org.openide.util.RequestProcessor;
import org.openide.util.Utilities;

/** Native Project Assets counterpart of the Asset Browser material-instance action. */
@ActionID(category = "Assets", id = "com.jme3.gde.core.assets.actions.CreateMaterialInstanceAction")
@ActionRegistration(displayName = "Create Material Instance...", lazy = false)
@ActionReferences({
    @ActionReference(path = "Loaders/text/jme3material/Actions", position = 150),
    @ActionReference(path = "Loaders/text/jme-materialdefinition/Actions", position = 150)
})
public final class CreateMaterialInstanceAction extends AbstractAction implements ContextAwareAction {
    private final Lookup context;

    public CreateMaterialInstanceAction() {
        this(Utilities.actionsGlobalContext());
    }

    private CreateMaterialInstanceAction(Lookup context) {
        super("Create Material Instance...");
        this.context = context;
    }

    private FileObject source() {
        DataObject data = context.lookup(DataObject.class);
        return data == null ? context.lookup(FileObject.class) : data.getPrimaryFile();
    }

    private ProjectAssetManager manager() {
        ProjectAssetManager manager = context.lookup(ProjectAssetManager.class);
        DataObject data = context.lookup(DataObject.class);
        return manager != null || data == null ? manager : data.getLookup().lookup(ProjectAssetManager.class);
    }

    @Override
    public boolean isEnabled() {
        return MaterialInstances.supports(manager(), source());
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> actionPerformed(event));
            return;
        }
        ExplorerManager explorer = null;
        Component focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        for (Component component = focused; component != null; component = component.getParent()) {
            if (component instanceof ExplorerManager.Provider provider) {
                explorer = provider.getExplorerManager();
                break;
            }
        }
        Node selected = explorer != null && explorer.getSelectedNodes().length == 1
                ? explorer.getSelectedNodes()[0] : context.lookup(Node.class);
        ExplorerManager target = explorer;
        Action action = MaterialInstances.action(manager(), source(), created -> select(target, selected, created));
        if (action != null) {
            action.actionPerformed(event);
        }
    }

    private static void select(ExplorerManager explorer, Node source, FileObject created) {
        if (explorer == null || source == null || source.getParentNode() == null) {
            return;
        }
        Node parent = source.getParentNode();
        RequestProcessor.getDefault().post(() -> {
            for (Node child : parent.getChildren().getNodes(true)) {
                DataObject data = child.getLookup().lookup(DataObject.class);
                FileObject file = data == null ? child.getLookup().lookup(FileObject.class) : data.getPrimaryFile();
                if (created.equals(file)) {
                    SwingUtilities.invokeLater(() -> {
                        if (explorer.getSelectedNodes().length == 1 && explorer.getSelectedNodes()[0] == source) {
                            try {
                                explorer.setSelectedNodes(new Node[]{child});
                            } catch (java.beans.PropertyVetoException ignored) {
                                // A closed/switched project keeps its current selection.
                            }
                        }
                    });
                    return;
                }
            }
        });
    }

    @Override
    public Action createContextAwareInstance(Lookup context) {
        return new CreateMaterialInstanceAction(context);
    }
}
