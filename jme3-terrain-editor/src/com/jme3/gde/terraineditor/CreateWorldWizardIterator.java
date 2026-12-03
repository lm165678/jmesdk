package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.assets.WorldAssetGuard;
import com.jme3.gde.core.assets.WorldEditorMessages;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.ChangeListener;
import org.netbeans.api.progress.ProgressHandle;
import org.netbeans.api.project.SourceGroup;
import org.netbeans.api.templates.TemplateRegistration;
import org.netbeans.spi.project.ui.templates.support.Templates;
import org.openide.WizardDescriptor;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.ChangeSupport;
import org.openide.util.HelpCtx;

/**
 * New File > Scene world creation. UI snapshots belong to EDT; tile generation
 * and entry publication run on the template wizard worker. Defaults match the
 * former folder action (4x4 tiles, 256 quads/span/weights, Advanced PBR).
 * 第一步：New File → Scene → World jME3 Scene，选择 Assets 内的目录和名称。
 * 第二步：配置分块和材质；第三步：Finish 后等待生成，再打开世界入口加载区域。
 * Cancelling before Finish creates nothing. Existing entries are never replaced.
 */
@TemplateRegistration(folder = "Scene", displayName = "#WorldSceneTemplate",
        description = "WorldScene.html", iconBase = "com/jme3/gde/terraineditor/world-template.png",
        position = 200)
public final class CreateWorldWizardIterator implements WizardDescriptor.AsynchronousInstantiatingIterator<WizardDescriptor> {
    private WizardDescriptor wizard;
    private List<WizardDescriptor.Panel<WizardDescriptor>> panels;
    private int index;
    private Options options;
    private ProjectAssetManager assets;

    @Override
    public void initialize(WizardDescriptor wizard) {
        this.wizard = wizard;
        index = 0;
        var project = Templates.getProject(wizard);
        assets = project == null ? null : project.getLookup().lookup(ProjectAssetManager.class);
        if (assets != null) {
            FileObject target = Templates.getTargetFolder(wizard);
            if (target == null || FileUtil.getRelativePath(assets.getAssetFolder(), target) == null) {
                Templates.setTargetFolder(wizard, assets.getAssetFolder());
            }
        }
        if (Templates.getTargetName(wizard) == null) {
            Templates.setTargetName(wizard, "World");
        }
        options = new Options();
        SourceGroup[] groups = assets == null ? new SourceGroup[0]
                : new SourceGroup[]{assetSourceGroup(assets.getAssetFolder())};
        panels = List.of(Templates.buildSimpleTargetChooser(project, groups).create(), options);
        String[] before = (String[]) wizard.getProperty(WizardDescriptor.PROP_CONTENT_DATA);
        int prefix = before == null ? 0 : Math.max(0, before.length - 1);
        String[] steps = new String[prefix + panels.size()];
        if (prefix > 0) {
            System.arraycopy(before, 0, steps, 0, prefix);
        }
        for (int i = 0; i < panels.size(); i++) {
            steps[prefix + i] = panels.get(i).getComponent().getName();
        }
        for (int i = 0; i < panels.size(); i++) {
            JComponent component = (JComponent) panels.get(i).getComponent();
            component.putClientProperty(WizardDescriptor.PROP_CONTENT_DATA, steps);
            component.putClientProperty(WizardDescriptor.PROP_CONTENT_SELECTED_INDEX, prefix + i);
        }
    }

    /** The template creates assets, regardless of Java source-root configuration. */
    static SourceGroup assetSourceGroup(FileObject root) {
        return new SourceGroup() {
            @Override
            public FileObject getRootFolder() {
                return root;
            }

            @Override
            public String getName() {
                return "world-assets";
            }

            @Override
            public String getDisplayName() {
                return root.getNameExt();
            }

            @Override
            public javax.swing.Icon getIcon(boolean opened) {
                return null;
            }

            @Override
            public boolean contains(FileObject file) {
                return (file == root || FileUtil.isParentOf(root, file))
                        && !WorldAssetGuard.isManagedPath(file);
            }

            @Override
            public void addPropertyChangeListener(java.beans.PropertyChangeListener listener) {
            }

            @Override
            public void removePropertyChangeListener(java.beans.PropertyChangeListener listener) {
            }
        };
    }

    @Override
    public Set<FileObject> instantiate() throws IOException {
        FileObject target = Templates.getTargetFolder(wizard);
        String relative = assets == null ? null : FileUtil.getRelativePath(assets.getAssetFolder(), target);
        String name = Templates.getTargetName(wizard);
        if (relative == null || WorldAssetGuard.isManagedPath(target)) {
            throw new IOException(WorldEditorMessages.text("requiresLocal"));
        }
        if (name == null || !name.matches("[\\p{L}\\p{N}_ -]{1,80}")) {
            throw new IOException(WorldEditorMessages.text("invalidName"));
        }
        String entry = (relative.isEmpty() ? "" : relative + "/") + name + ".j3o";
        if (assets.getAssetFolder().getFileObject(entry) != null) {
            throw new IOException("World already exists: " + entry);
        }
        WorldTerrainCreation.Settings settings = options.snapshot;
        if (settings == null) {
            throw new IOException(WorldEditorMessages.text("invalidName"));
        }
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        ProgressHandle progress = ProgressHandle.createHandle(WorldEditorMessages.text("newWorld"), () -> {
            cancelled.set(true);
            return true;
        });
        progress.start(settings.tilesPerSide() * settings.tilesPerSide());
        try {
            WorldTerrainCreation.create(assets, entry, settings, cancelled::get, progress::progress);
            target.refresh();
            return Set.of(assets.getAssetFolder().getFileObject(entry));
        } finally {
            progress.finish();
        }
    }

    @Override
    public void uninitialize(WizardDescriptor wizard) {
        panels = null;
        options = null;
        assets = null;
        this.wizard = null;
    }

    @Override
    public WizardDescriptor.Panel<WizardDescriptor> current() {
        return panels.get(index);
    }

    @Override
    public String name() {
        return (index + 1) + " / " + panels.size();
    }

    @Override
    public boolean hasNext() {
        return index < panels.size() - 1;
    }

    @Override
    public boolean hasPrevious() {
        return index > 0;
    }

    @Override
    public void nextPanel() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        index++;
    }

    @Override
    public void previousPanel() {
        if (!hasPrevious()) {
            throw new NoSuchElementException();
        }
        index--;
    }

    @Override
    public void addChangeListener(ChangeListener listener) {
    }

    @Override
    public void removeChangeListener(ChangeListener listener) {
    }

    private final class Options implements WizardDescriptor.Panel<WizardDescriptor> {
        private final ChangeSupport changes = new ChangeSupport(this);
        private final JPanel content = new JPanel(new BorderLayout(8, 16));
        private final JScrollPane scroll = new JScrollPane(content);
        private final JSpinner tiles = new JSpinner(new SpinnerNumberModel(4, 1, 128, 1));
        private final JSpinner quads = new JSpinner(new SpinnerNumberModel(256, 32, 2048, 32));
        private final JSpinner patch = new JSpinner(new SpinnerNumberModel(64, 16, 256, 16));
        private final JSpinner span = new JSpinner(new SpinnerNumberModel(256.0, 1.0, 65536.0, 1.0));
        private final JSpinner weights = new JSpinner(new SpinnerNumberModel(256, 32, 4096, 32));
        private final JCheckBox legacy = new JCheckBox(WorldEditorMessages.text("legacyMaterial"));
        private volatile WorldTerrainCreation.Settings snapshot;

        Options() {
            scroll.setName(WorldEditorMessages.text("newWorld"));
            scroll.setBorder(null);
            JPanel fields = new JPanel(new GridLayout(0, 2, 12, 10));
            String[] labels = {"tiles", "tileQuads", "patchQuads", "tileSpan", "weights"};
            JSpinner[] controls = {tiles, quads, patch, span, weights};
            for (int i = 0; i < controls.length; i++) {
                JLabel label = new JLabel(WorldEditorMessages.text(labels[i]));
                label.setLabelFor(controls[i]);
                fields.add(label);
                fields.add(controls[i]);
                controls[i].addChangeListener(event -> changes.fireChange());
            }
            fields.add(new JLabel(WorldEditorMessages.text("material")));
            fields.add(legacy);
            content.add(fields, BorderLayout.NORTH);
            JTextArea hint = new JTextArea(WorldEditorMessages.text("createHint"), 6, 38);
            hint.setLineWrap(true);
            hint.setWrapStyleWord(true);
            hint.setEditable(false);
            hint.setOpaque(false);
            content.add(hint, BorderLayout.CENTER);
        }

        @Override
        public Component getComponent() {
            return scroll;
        }

        @Override
        public HelpCtx getHelp() {
            return HelpCtx.DEFAULT_HELP;
        }

        @Override
        public boolean isValid() {
            try {
                FileObject target = Templates.getTargetFolder(wizard);
                if (assets == null || target == null
                        || FileUtil.getRelativePath(assets.getAssetFolder(), target) == null
                        || WorldAssetGuard.isManagedPath(target)) {
                    throw new IllegalArgumentException(WorldEditorMessages.text("requiresLocal"));
                }
                String name = Templates.getTargetName(wizard);
                if (name != null && target.getFileObject(name + ".j3o") != null) {
                    throw new IllegalArgumentException("World already exists: " + name + ".j3o");
                }
                values();
                wizard.putProperty(WizardDescriptor.PROP_ERROR_MESSAGE, null);
                return true;
            } catch (Exception failure) {
                wizard.putProperty(WizardDescriptor.PROP_ERROR_MESSAGE, failure.getMessage());
                return false;
            }
        }

        private WorldTerrainCreation.Settings settings() throws java.text.ParseException {
            for (JSpinner spinner : new JSpinner[]{tiles, quads, patch, span, weights}) {
                spinner.commitEdit();
            }
            return values();
        }

        private WorldTerrainCreation.Settings values() {
            return new WorldTerrainCreation.Settings(((Number) tiles.getValue()).intValue(),
                    ((Number) quads.getValue()).intValue(), ((Number) patch.getValue()).intValue(),
                    ((Number) span.getValue()).floatValue(), ((Number) weights.getValue()).intValue(), legacy.isSelected());
        }

        @Override
        public void readSettings(WizardDescriptor descriptor) {
        }

        @Override
        public void storeSettings(WizardDescriptor descriptor) {
            try {
                snapshot = settings();
            } catch (Exception failure) {
                snapshot = null;
            }
        }

        @Override
        public void addChangeListener(ChangeListener listener) {
            changes.addChangeListener(listener);
        }

        @Override
        public void removeChangeListener(ChangeListener listener) {
            changes.removeChangeListener(listener);
        }
    }
}
