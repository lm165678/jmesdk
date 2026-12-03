package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.AnimationEditorSupport;
import com.jme3.gde.core.assets.BinaryModelDataObject;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.icons.EditorToolIcon;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.progress.ProgressHandle;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.awt.ActionID;
import org.openide.awt.ActionReference;
import org.openide.awt.ActionRegistration;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataFolder;
import org.openide.loaders.DataObject;
import org.openide.util.ContextAwareAction;
import org.openide.util.Lookup;
import org.openide.util.RequestProcessor;

/** Creates only a world entry/index; tiles are generated serially on a worker. */
@ActionID(category = "World", id = "com.jme3.gde.terraineditor.CreateWorldAction")
@ActionRegistration(displayName = "#CTL_CreateWorld", lazy = false)
@ActionReference(path = "Loaders/folder/any/Actions", position = 110)
public final class CreateWorldAction extends AbstractAction implements ContextAwareAction {
    private final DataFolder folder;
    private final ProjectAssetManager assets;

    public CreateWorldAction() {
        this(null, null);
    }

    private CreateWorldAction(DataFolder folder, ProjectAssetManager assets) {
        super(WorldEditorMessages.text("newWorld"), new EditorToolIcon("world"));
        this.folder = folder;
        this.assets = assets;
        setEnabled(folder != null && assets != null);
    }

    @Override
    public Action createContextAwareInstance(Lookup lookup) {
        DataFolder selected = lookup.lookup(DataFolder.class);
        var project = selected == null ? null : FileOwnerQuery.getOwner(selected.getPrimaryFile());
        ProjectAssetManager manager = project == null ? null : project.getLookup().lookup(ProjectAssetManager.class);
        if (selected != null && com.jme3.gde.core.assets.WorldAssetGuard.isManagedPath(selected.getPrimaryFile())) {
            manager = null;
        }
        if (selected != null && manager != null
                && FileUtil.getRelativePath(manager.getAssetFolder(), selected.getPrimaryFile()) == null) {
            manager = null;
        }
        return new CreateWorldAction(selected, manager);
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        if (!isEnabled()) {
            return;
        }
        JTextField name = new JTextField("World", 18);
        JSpinner tiles = new JSpinner(new SpinnerNumberModel(4, 1, 128, 1));
        JSpinner quads = new JSpinner(new SpinnerNumberModel(256, 32, 2048, 32));
        JSpinner patch = new JSpinner(new SpinnerNumberModel(64, 16, 256, 16));
        JSpinner span = new JSpinner(new SpinnerNumberModel(256.0, 1.0, 65536.0, 1.0));
        JSpinner weights = new JSpinner(new SpinnerNumberModel(256, 32, 4096, 32));
        JCheckBox legacy = new JCheckBox(WorldEditorMessages.text("legacyMaterial"), false);
        JPanel fields = new JPanel(new GridLayout(0, 2, 12, 10));
        String[] labels = {"worldName", "tiles", "tileQuads", "patchQuads", "tileSpan", "weights"};
        java.awt.Component[] controls = {name, tiles, quads, patch, span, weights};
        for (int i = 0; i < labels.length; i++) {
            JLabel label = new JLabel(WorldEditorMessages.text(labels[i]));
            label.setLabelFor(controls[i]);
            fields.add(label);
            fields.add(controls[i]);
        }
        fields.add(new JLabel(WorldEditorMessages.text("material")));
        fields.add(legacy);
        JPanel content = new JPanel(new BorderLayout(8, 16));
        content.add(fields, BorderLayout.CENTER);
        javax.swing.JTextArea hint = new javax.swing.JTextArea(WorldEditorMessages.text("createHint"), 4, 48);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setEditable(false);
        hint.setOpaque(false);
        content.add(hint, BorderLayout.SOUTH);
        JScrollPane scroll = new JScrollPane(content);
        scroll.setBorder(null);
        NotifyDescriptor descriptor = new NotifyDescriptor(scroll, WorldEditorMessages.text("newWorld"),
                NotifyDescriptor.OK_CANCEL_OPTION, NotifyDescriptor.PLAIN_MESSAGE, null, NotifyDescriptor.OK_OPTION);
        if (DialogDisplayer.getDefault().notify(descriptor) != NotifyDescriptor.OK_OPTION) {
            return;
        }
        try {
            for (JSpinner spinner : new JSpinner[]{tiles, quads, patch, span, weights}) {
                spinner.commitEdit();
            }
            String filename = name.getText().strip();
            if (!filename.matches("[\\p{L}\\p{N}_ -]{1,80}")) {
                throw new IllegalArgumentException(WorldEditorMessages.text("invalidName"));
            }
            String relative = FileUtil.getRelativePath(assets.getAssetFolder(), folder.getPrimaryFile());
            String entry = (relative.isEmpty() ? "" : relative + "/") + filename + ".j3o";
            var settings = new WorldTerrainCreation.Settings(((Number) tiles.getValue()).intValue(),
                    ((Number) quads.getValue()).intValue(), ((Number) patch.getValue()).intValue(),
                    ((Number) span.getValue()).floatValue(), ((Number) weights.getValue()).intValue(), legacy.isSelected());
            AtomicBoolean cancelled = new AtomicBoolean();
            ProgressHandle progress = ProgressHandle.createHandle(WorldEditorMessages.text("newWorld"), () -> {
                cancelled.set(true);
                return true;
            });
            progress.start(settings.tilesPerSide() * settings.tilesPerSide());
            RequestProcessor.getDefault().post(() -> {
                try {
                    WorldTerrainCreation.create(assets, entry, settings, cancelled::get, progress::progress);
                    folder.getPrimaryFile().refresh();
                    var file = assets.getAssetFolder().getFileObject(entry);
                    BinaryModelDataObject data = (BinaryModelDataObject) DataObject.find(file);
                    EventQueue.invokeLater(() -> AnimationEditorSupport.fileAction(data, true)
                            .actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "open")));
                } catch (Exception failure) {
                    WorldEditorSupport.error(failure);
                } finally {
                    progress.finish();
                }
            });
        } catch (Exception failure) {
            WorldEditorSupport.error(failure);
        }
    }
}
