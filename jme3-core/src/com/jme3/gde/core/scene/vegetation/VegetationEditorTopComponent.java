package com.jme3.gde.core.scene.vegetation;

import com.jme3.gde.core.assets.AssetDataObject;
import com.jme3.gde.core.assets.WorldAssetGuard;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.dnd.AssetNameHolder;
import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneComposerOpener;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.instancing.FastInstancedNode;
import com.jme3.scene.vegetation.VegetationType;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JFileChooser;
import javax.swing.JScrollPane;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.RequestProcessor;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/** Independent workspace using the current live level/world rather than reloading it. */
public final class VegetationEditorTopComponent extends TopComponent implements SceneListener {
    private static VegetationEditorTopComponent instance;
    private final VegetationEditorPanel panel;
    private final AtomicBoolean typeBusy = new AtomicBoolean();
    private volatile SceneRequest request;
    private volatile VegetationCameraController controller;
    private volatile VegetationEditorPanel.Settings settings;
    private boolean exiting;

    private VegetationEditorTopComponent(SceneRequest previous) {
        setLayout(new BorderLayout());
        setDisplayName(WorldEditorMessages.text("vegetationTitle"));
        request = new SceneRequest(this, previous.getJmeNode(), previous.getManager());
        request.setDataObject(previous.getDataObject());
        request.setToolNode(new Node("Vegetation editor tools"));
        request.setWindowTitle(WorldEditorMessages.text("vegetationTitle") + " — " + previous.getDataObject().getName());
        panel = new VegetationEditorPanel(new VegetationEditorPanel.Commands() {
            @Override
            public void addModel() {
                choose(false);
            }

            @Override
            public void loadType() {
                choose(true);
            }

            @Override
            public void chooseLayer() {
                pickLayer();
            }

            @Override
            public void editType(VegetationStroke.BrushType brush) {
                if (request == null || typeBusy.get()) {
                    return;
                }
                VegetationType edited = configure(brush.type(), brush.destination() != null);
                if (brush.destination() != null) {
                    if (edited != null && request != null) {
                        panel.install(new VegetationStroke.BrushType(edited, "", null, brush.destination()));
                    }
                    return;
                }
                if (edited != null && typeBusy.compareAndSet(false, true)) {
                    prepareAndInstall(request, edited, brush.asset(), null, true);
                }
            }

            @Override
            public void dropped(Transferable transferable) {
                drop(transferable);
            }

            @Override
            public void changed(VegetationEditorPanel.Settings incoming) {
                settings = incoming;
                VegetationCameraController current = controller;
                if (current != null) {
                    SceneApplication.getApplication().enqueue(() -> {
                        if (controller == current) {
                            current.configure(incoming);
                        }
                        return null;
                    });
                }
            }

            @Override
            public void exit() {
                exitEditor();
            }
        });
        JScrollPane scroll = new JScrollPane(panel);
        scroll.setBorder(null);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        add(scroll, BorderLayout.CENTER);
    }

    public static Action nodeAction() {
        return new AbstractAction(WorldEditorMessages.text("vegetationOpen"), new com.jme3.gde.core.icons.EditorToolIcon("vegetation")) {
            @Override
            public void actionPerformed(ActionEvent event) {
                openEditor();
            }
        };
    }

    @Override
    public int getPersistenceType() {
        return PERSISTENCE_NEVER;
    }

    /**
     * 第一步：打开普通关卡或世界；第二步：场景树右键打开植被编辑器；第三步：拖入
     * 项目 J3O、保存类型并勾选混刷。退出按钮恢复原场景编辑器，保存仍使用原资产会话。
     * 快速实例模式用无独立碰撞的单网格模型。设好新层分块边长后启用笔刷并拖动左键，
     * 或通过“选择已有快速层”指定目标。修改已有层边长请使用场景树的“编辑快速实例”。
     * EDT-only entry point. Model/type IO uses workers and cannot publish into a
     * different scene after a late completion. Closing/scene switching removes input.
     */
    public static void openEditor() {
        if (!EventQueue.isDispatchThread()) {
            EventQueue.invokeLater(VegetationEditorTopComponent::openEditor);
            return;
        }
        SceneRequest previous = SceneApplication.getApplication().getCurrentSceneRequest();
        if (instance != null && instance.request == previous) {
            instance.exiting = false;
            instance.open();
            instance.requestActive();
            return;
        }
        if (previous == null || !(previous.getRootNode() instanceof Node) || previous.getJmeNode() == null
                || !(previous.getDataObject() instanceof AssetDataObject) || previous.getManager() == null) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(WorldEditorMessages.text("vegetationNeedsScene"), NotifyDescriptor.INFORMATION_MESSAGE));
            return;
        }
        VegetationEditorTopComponent editor = new VegetationEditorTopComponent(previous);
        instance = editor;
        var mode = WindowManager.getDefault().findMode("properties");
        if (mode == null) {
            mode = WindowManager.getDefault().findMode("output");
        }
        if (mode != null) {
            mode.dockInto(editor);
        }
        editor.open();
        editor.requestActive();
        SceneApplication.getApplication().addSceneListener(editor);
        SceneApplication.getApplication().openScene(editor.request);
    }

    private record LayerChoice(String label, FastInstancedNode layer, VegetationType type, float size) {
        @Override
        public String toString() {
            return label;
        }
    }

    private void pickLayer() {
        SceneRequest scene = request;
        if (scene == null) {
            return;
        }
        SceneApplication.getApplication().enqueue(() -> {
            if (request != scene) {
                return null;
            }
            var layers = new java.util.ArrayList<LayerChoice>();
            FastVegetation.scan(scene.getRootNode(), layer -> {
                String name = layer.getName() == null || layer.getName().isBlank() ? "FastInstancedNode" : layer.getName();
                String label = (layers.size() + 1) + ". " + name + " · " + layer.getInstanceCount()
                        + " · " + WorldEditorMessages.text("fastCellSize") + " " + layer.getCellSize();
                VegetationType type = FastVegetation.type(layer);
                if (type == null) {
                    // A direct brush edits the embedded mesh. No type file is written or model reloaded.
                    type = VegetationType.defaults(name.substring(0, Math.min(256, name.length())),
                            scene.getDataObject().getPrimaryFile().getNameExt());
                }
                layers.add(new LayerChoice(label, layer, type, layer.getCellSize()));
            });
            EventQueue.invokeLater(() -> {
                if (scene != request) {
                    return;
                }
                if (layers.isEmpty()) {
                    panel.status(WorldEditorMessages.text("fastNoLayers"));
                    return;
                }
                var picker = new javax.swing.JComboBox<>(layers.toArray(LayerChoice[]::new));
                var dialog = new NotifyDescriptor.Confirmation(picker, WorldEditorMessages.text("fastPickLayer"),
                        NotifyDescriptor.OK_CANCEL_OPTION);
                if (DialogDisplayer.getDefault().notify(dialog) == NotifyDescriptor.OK_OPTION && scene == request) {
                    LayerChoice selected = (LayerChoice) picker.getSelectedItem();
                    panel.useLayer(new VegetationStroke.BrushType(selected.type(), "", null, selected.layer()), selected.size());
                }
            });
            return null;
        });
    }

    private void choose(boolean type) {
        if (request == null || typeBusy.get()) {
            return;
        }
        java.io.File folder = FileUtil.toFile(request.getManager().getAssetFolder());
        JFileChooser chooser = new JFileChooser(folder);
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(type ? "J3V" : "J3O", type ? "j3v" : "j3o"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            accept(FileUtil.toFileObject(chooser.getSelectedFile()));
        }
    }

    private void drop(Transferable transfer) {
        try {
            if (transfer.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                var files = (java.util.List<?>) transfer.getTransferData(DataFlavor.javaFileListFlavor);
                if (!files.isEmpty() && files.get(0) instanceof java.io.File file) {
                    accept(FileUtil.toFileObject(file));
                }
                return;
            }
            for (var flavor : transfer.getTransferDataFlavors()) {
                Object value = transfer.getTransferData(flavor);
                if (value instanceof AssetNameHolder holder) {
                    accept(holder.getAssetFile());
                    return;
                }
            }
            var node = org.openide.nodes.NodeTransfer.node(transfer, org.openide.nodes.NodeTransfer.DND_COPY_OR_MOVE);
            if (node != null) {
                var data = node.getLookup().lookup(org.openide.loaders.DataObject.class);
                accept(data == null ? node.getLookup().lookup(FileObject.class) : data.getPrimaryFile());
            }
        } catch (Exception failure) {
            WorldEditorSupport.error(failure);
        }
    }

    private void accept(FileObject file) {
        SceneRequest scene = request;
        if (scene == null || typeBusy.get()) {
            return;
        }
        String key = file == null ? null : FileUtil.getRelativePath(scene.getManager().getAssetFolder(), file);
        if (key == null || WorldAssetGuard.isManagedPath(file) || !file.hasExt("j3o") && !file.hasExt("j3v")) {
            WorldEditorSupport.error(new IOException(WorldEditorMessages.text("vegetationProjectOnly")));
            return;
        }
        if (!typeBusy.compareAndSet(false, true)) {
            return;
        }
        panel.status(WorldEditorMessages.text("vegetationBusy"));
        RequestProcessor.getDefault().post(() -> {
            try {
                if (file.hasExt("j3v")) {
                    VegetationType type = VegetationTypeStorage.load(assetRoot(scene), key);
                    prepareAndInstall(scene, type, key, null, false);
                    return;
                }
                if (WorldAssetGuard.isInternal(file) || WorldAssetGuard.isWorldEntry(file)) {
                    throw new IOException(WorldEditorMessages.text("vegetationProjectOnly"));
                }
                Spatial model = scene.getManager().loadModel(key);
                VegetationCollisionSupport.validateModel(model);
                EventQueue.invokeLater(() -> {
                    if (request != scene) {
                        typeBusy.set(false);
                        return;
                    }
                    VegetationType type = configure(VegetationType.defaults(file.getName(), key), false);
                    if (type == null) {
                        typeBusy.set(false);
                        panel.status(WorldEditorMessages.text("vegetationReady"));
                    } else {
                        prepareAndInstall(scene, type, "Vegetation/" + type.getId() + ".j3v", model, true);
                    }
                });
            } catch (Exception failure) {
                failed(scene, failure);
            }
        });
    }

    private void prepareAndInstall(SceneRequest scene, VegetationType type, String key, Spatial loaded, boolean save) {
        panelStatus(WorldEditorMessages.text("vegetationBusy"));
        RequestProcessor.getDefault().post(() -> {
            try {
                if (request != scene) {
                    typeBusy.set(false);
                    return;
                }
                FileObject modelFile = scene.getManager().getAssetFolder().getFileObject(type.getModel());
                if (modelFile == null || WorldAssetGuard.isManagedPath(modelFile) || WorldAssetGuard.isInternal(modelFile) || WorldAssetGuard.isWorldEntry(modelFile)) {
                    throw new IOException(WorldEditorMessages.text("vegetationProjectOnly"));
                }
                Spatial model = loaded == null ? scene.getManager().loadModel(type.getModel()) : loaded;
                VegetationStroke.BrushType brush = VegetationStroke.BrushType.prepare(type, key, model);
                if (save) {
                    VegetationTypeStorage.save(assetRoot(scene), key, type);
                    FileUtil.refreshFor(assetRoot(scene).resolve(key).toFile());
                }
                EventQueue.invokeLater(() -> {
                    typeBusy.set(false);
                    if (request == scene) {
                        panel.install(brush);
                        panel.status(WorldEditorMessages.text("vegetationReady"));
                    }
                });
            } catch (Exception failure) {
                failed(scene, failure);
            }
        });
    }

    private VegetationType configure(VegetationType type, boolean direct) {
        VegetationTypePanel form = new VegetationTypePanel(type, direct);
        JScrollPane scroll = new JScrollPane(form);
        scroll.setPreferredSize(new java.awt.Dimension(620, 450));
        while (DialogDisplayer.getDefault().notify(new NotifyDescriptor.Confirmation(scroll,
                WorldEditorMessages.text("vegetationEditType"), NotifyDescriptor.OK_CANCEL_OPTION)) == NotifyDescriptor.OK_OPTION) {
            try {
                return form.value();
            } catch (Exception invalid) {
                DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(WorldEditorMessages.text("vegetationSettingsInvalid"), NotifyDescriptor.ERROR_MESSAGE));
            }
        }
        return null;
    }

    private static Path assetRoot(SceneRequest scene) throws IOException {
        java.io.File root = FileUtil.toFile(scene.getManager().getAssetFolder());
        if (root == null) {
            throw new IOException(WorldEditorMessages.text("requiresLocal"));
        }
        return root.toPath();
    }

    private void failed(SceneRequest scene, Throwable failure) {
        EventQueue.invokeLater(() -> {
            typeBusy.set(false);
            if (request == scene) {
                panel.status(failure.getMessage());
                WorldEditorSupport.error(failure);
            }
        });
    }

    private void panelStatus(String message) {
        EventQueue.invokeLater(() -> panel.status(message));
    }

    private void exitEditor() {
        if (request == null || exiting) {
            return;
        }
        var composer = Lookup.getDefault().lookup(SceneComposerOpener.class);
        if (composer == null) {
            panel.deactivate();
            return;
        }
        exiting = true;
        composer.open(request);
    }

    @Override
    public void sceneOpened(SceneRequest opened) {
        if (opened != request) {
            return;
        }
        SceneApplication.getApplication().enqueue(() -> {
            if (request != opened || controller != null) {
                return null;
            }
            try {
                controller = new VegetationCameraController(opened, this::panelStatus, this::exitEditor);
                controller.setMaster(this);
                if (settings != null) {
                    controller.configure(settings);
                }
                VegetationCameraController installed = controller;
                EventQueue.invokeLater(() -> {
                    if (request == opened && controller == installed) {
                        installed.enable();
                    }
                });
            } catch (RuntimeException failure) {
                WorldEditorSupport.error(failure);
            }
            return null;
        });
    }

    @Override
    public void sceneClosed(SceneRequest closed) {
        if (closed != request) {
            return;
        }
        request = null;
        settings = null;
        if (controller != null) {
            controller.disable();
            controller = null;
        }
        panel.clear();
        settings = null;
        SceneApplication.getApplication().removeSceneListener(this);
        if (instance == this) {
            instance = null;
        }
        close();
    }

    @Override
    protected void componentClosed() {
        if (request != null) {
            panel.deactivate();
            exitEditor();
        }
    }

    @Override
    public void previewCreated(PreviewRequest preview) {
    }
}
