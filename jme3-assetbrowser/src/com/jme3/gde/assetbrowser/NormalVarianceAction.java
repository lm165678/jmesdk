package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.PortableModelDds;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.texturetools.GeneratedTextures;
import com.jme3.vt.PagePack;
import com.jme3.vt.ProjectPagePacks;
import java.awt.Dialog;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.netbeans.api.project.FileOwnerQuery;
import org.openide.awt.ActionID;
import org.openide.awt.ActionReference;
import org.openide.awt.ActionRegistration;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.ContextAwareAction;
import org.openide.util.Lookup;
import org.openide.util.RequestProcessor;
import org.openide.util.Utilities;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/**
 * In-place SDK BC3 normal conversion. No asset keys change.
 * <pre>
 * 第一步：在资源浏览器或项目树选中一张或多张法线 DDS，右键选择 Convert to Toksvig。
 * 第二步：关闭 3D Viewer、场景和材质等编辑器后重新检查，取消不写入。
 * 第三步：确认覆盖并等待后台任务完成，已有 VT 自动重建。重新打开场景。
 * </pre>
 */
@ActionID(category = "Assets", id = "com.jme3.gde.assetbrowser.NormalVarianceAction")
@ActionRegistration(displayName = NormalVarianceAction.LABEL, lazy = false)
@ActionReference(path = "Loaders/image/x-jme-compressed-texture/Actions", position = 165)
public final class NormalVarianceAction extends AbstractAction implements ContextAwareAction {
    static final String LABEL = "Convert to Toksvig / Normal Variance Mipmaps...";
    private static final Set<String> EDITORS = Set.of("SceneViewerTopComponent", "SceneEditorTopComponent",
            "SceneComposerTopComponent", "MaterialEditorTopComponent", "ModelDetailTopComponent",
            "ImageEditorTopComponent", "AnimationEditorTopComponent", "WorldEditorTopComponent",
            "ProbeLightmapTopComponent", "LightmapUvView", "VehicleCreatorTopComponent",
            "VegetationEditorTopComponent", "TerrainEditorTopComponent", "NavMeshTopComponent");
    private final Lookup context;

    public NormalVarianceAction() {
        this(Utilities.actionsGlobalContext());
    }

    private NormalVarianceAction(Lookup context) {
        super(LABEL);
        this.context = context;
    }

    @Override
    public Action createContextAwareInstance(Lookup lookup) {
        return new NormalVarianceAction(lookup);
    }

    private List<FileObject> selection() {
        var files = context.lookupAll(FileObject.class);
        return files.isEmpty() ? context.lookupAll(org.openide.loaders.DataObject.class).stream()
                .map(org.openide.loaders.DataObject::getPrimaryFile).distinct().toList() : List.copyOf(files);
    }

    @Override
    public boolean isEnabled() {
        var files = selection();
        return !files.isEmpty() && files.stream().allMatch(file -> file.isData() && file.getExt().equalsIgnoreCase("dds"));
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        var files = selection();
        if (files.isEmpty()) {
            return;
        }
        var project = FileOwnerQuery.getOwner(files.get(0));
        var owner = project == null ? null : project.getLookup().lookup(ProjectAssetManager.class);
        request(owner, files);
    }

    static List<String> blockers() {
        var result = editorNames(TopComponent.getRegistry().getOpened());
        var app = com.jme3.gde.core.scene.SceneApplication.getExistingApplication();
        if (app != null && app.getCurrentSceneRequest() != null) {
            result.add("3D Viewer - close the current scene and finish any pending save");
        }
        if (AssetInspector.hasModelPreview()) {
            result.add("Asset Browser - turn off model Preview");
        }
        for (Window window : Window.getWindows()) {
            if (window instanceof JFrame frame && frame.isShowing()
                    && frame.getClass().getName().endsWith(".TextureToolsAction$Editor")) {
                result.add(frame.getTitle());
            }
        }
        return result;
    }

    static List<String> editorNames(Iterable<? extends TopComponent> opened) {
        var result = new ArrayList<String>();
        for (var editor : opened) {
            if (EDITORS.contains(editor.getClass().getSimpleName())) {
                result.add(editor.getName() + " (" + editor.getClass().getSimpleName() + ")");
            }
        }
        return result;
    }

    static void request(ProjectAssetManager owner, List<FileObject> files) {
        var parent = WindowManager.getDefault().getMainWindow();
        if (owner == null || FileUtil.toFile(owner.getAssetFolder()) == null
                || files.stream().anyMatch(file -> !FileUtil.isParentOf(owner.getAssetFolder(), file)
                || !file.isValid() || !file.getExt().equalsIgnoreCase("dds"))) {
            JOptionPane.showMessageDialog(parent, "Select DDS files from one local Assets folder.");
            return;
        }
        var open = blockers();
        if (!open.isEmpty()) {
            // Modeless so the user can save and close editors before retrying.
            var pane = new JOptionPane("Close all listed editors before replacing DDS and VT files.\n"
                    + String.join("\n", open), JOptionPane.WARNING_MESSAGE, JOptionPane.DEFAULT_OPTION,
                    null, new Object[]{"Check again", "Cancel"}, "Check again");
            JDialog dialog = pane.createDialog(parent, LABEL);
            dialog.setModal(false);
            pane.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY, event -> {
                if (event.getNewValue() instanceof String answer) {
                    dialog.dispose();
                    if ("Check again".equals(answer)) {
                        SwingUtilities.invokeLater(() -> request(owner, files));
                    }
                }
            });
            dialog.setVisible(true);
            return;
        }
        var names = new javax.swing.JList<>(files.stream().map(FileObject::getPath).toArray(String[]::new));
        var list = new javax.swing.JScrollPane(names);
        list.setPreferredSize(new java.awt.Dimension(490, 145));
        Object[] message = {"Replace " + files.size() + " normal DDS file(s) in place?", list,
                "Only select tangent-space BC3/DXT5 normals. Packed alpha will be skipped.",
                "Existing VT packs will be rebuilt. Material and model paths stay unchanged."};
        if (JOptionPane.showConfirmDialog(parent, message, LABEL, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        if (!blockers().isEmpty()) {
            request(owner, files);
            return;
        }
        var root = FileUtil.toFile(owner.getAssetFolder()).toPath();
        var progress = new JDialog(parent, LABEL, Dialog.ModalityType.APPLICATION_MODAL);
        progress.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        var status = new JLabel("Preparing normal maps...");
        progress.add(status);
        progress.setSize(520, 100);
        progress.setLocationRelativeTo(parent);
        RequestProcessor.getDefault().post(() -> {
            var report = new ArrayList<String>();
            try {
                // Closing a viewer queues disposal on the render thread.
                var app = com.jme3.gde.core.scene.SceneApplication.getExistingApplication();
                if (app != null && app.getContext() != null && app.getContext().isCreated()) {
                    try {
                        app.enqueuePreviewTask(() -> null).get(10, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        report.add("Interrupted before conversion");
                        return;
                    } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ex) {
                        report.add("Viewer cleanup has not completed. No files changed. Retry after closing the viewer.");
                        return;
                    }
                }
                for (var file : files) {
                    String name = file.getNameExt();
                    SwingUtilities.invokeLater(() -> status.setText("  " + name));
                    try {
                        Path path = FileUtil.toFile(file).toPath();
                        report.add(name + " - " + convert(root, path));
                        FileUtil.refreshFor(path.toFile(), PagePack.path(path).toFile());
                    } catch (IOException | RuntimeException error) {
                        report.add(name + " - Skipped: " + error.getMessage());
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        report.add("Interrupted");
                        break;
                    }
                }
            } finally {
                SwingUtilities.invokeLater(() -> {
                    progress.dispose();
                    owner.clearCache();
                    var results = new javax.swing.JTextArea(String.join("\n", report), 10, 55);
                    results.setEditable(false);
                    JOptionPane.showMessageDialog(parent, new javax.swing.JScrollPane(results),
                            LABEL, JOptionPane.INFORMATION_MESSAGE);
                });
            }
        });
        progress.setVisible(true);
    }

    static String convert(Path root, Path file) throws IOException, InterruptedException {
        root = root.toRealPath();
        if (Files.isSymbolicLink(file) || !file.toRealPath().startsWith(root)
                || !file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".dds")) {
            throw new IOException("Invalid DDS path");
        }
        file = file.toRealPath();
        String revision = GeneratedTextures.contentRevision(file);
        Path staged = Files.createTempFile(file.getParent(), ".normal-", ".dds");
        try {
            if (!PortableModelDds.stageNormal(file, staged)) {
                return "Already converted";
            }
            synchronized (ProjectPagePacks.class) {
                boolean rebuild = Files.exists(PagePack.path(file));
                if (rebuild) {
                    ProjectPagePacks.build(root, staged);
                    try (PagePack check = PagePack.open(staged)) {
                        if (check.layout().format != com.jme3.texture.Image.Format.DXT5) {
                            throw new IOException("Unexpected VT format");
                        }
                    }
                }
                new GeneratedTextures(root).publishNormal(file, staged, revision);
                return rebuild ? "Converted and rebuilt VT" : "Converted";
            }
        } finally {
            Files.deleteIfExists(PagePack.path(staged));
            Files.deleteIfExists(staged);
        }
    }
}
