package com.jme3.gde.core.scene.vegetation;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.assets.WorldAssetGuard;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.icons.EditorToolIcon;
import com.jme3.scene.vegetation.VegetationType;
import java.awt.EventQueue;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import javax.swing.JScrollPane;
import org.netbeans.api.project.FileOwnerQuery;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.cookies.OpenCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.MIMEResolver;
import org.openide.loaders.DataNode;
import org.openide.loaders.DataObject;
import org.openide.loaders.DataObjectExistsException;
import org.openide.loaders.MultiDataObject;
import org.openide.loaders.MultiFileLoader;
import org.openide.nodes.Children;
import org.openide.nodes.Node;
import org.openide.util.RequestProcessor;

/**
 * Dedicated binary type asset editor; type files are never opened as scene models.
 * 第一步：在资源浏览器双击 .j3v；第二步：编辑类型设置并确认；第三步：文件在
 * 工作线程原子保存。画刷列表重新载入此类型后使用新配置，已有集合保留其快照。
 */
@MIMEResolver.ExtensionRegistration(displayName = "#CTL_VegetationType", extension = {"j3v"},
        mimeType = "application/x-jme-vegetation-type", position = 280)
@DataObject.Registration(mimeType = "application/x-jme-vegetation-type", displayName = "#CTL_VegetationType", position = 280)
public final class VegetationTypeDataObject extends MultiDataObject {
    private static final Image ICON = icon();

    public VegetationTypeDataObject(FileObject file, MultiFileLoader loader) throws DataObjectExistsException, IOException {
        super(file, loader);
        getCookieSet().add((OpenCookie) this::open);
    }

    @Override
    protected int associateLookup() {
        return 1;
    }

    @Override
    protected Node createNodeDelegate() {
        return new DataNode(this, Children.LEAF, getLookup()) {
            @Override
            public Image getIcon(int type) {
                return ICON;
            }

            @Override
            public Image getOpenedIcon(int type) {
                return ICON;
            }

            @Override
            public javax.swing.Action getPreferredAction() {
                return org.openide.util.actions.SystemAction.get(org.openide.actions.OpenAction.class);
            }

            @Override
            public javax.swing.Action[] getActions(boolean context) {
                return new javax.swing.Action[]{getPreferredAction(),
                    org.openide.util.actions.SystemAction.get(org.openide.actions.RenameAction.class),
                    org.openide.util.actions.SystemAction.get(org.openide.actions.DeleteAction.class)};
            }
        };
    }

    private void open() {
        RequestProcessor.getDefault().post(() -> {
            try {
                if (WorldAssetGuard.isManagedPath(getPrimaryFile())) {
                    throw new IOException(WorldEditorMessages.text("internalData"));
                }
                var project = FileOwnerQuery.getOwner(getPrimaryFile());
                ProjectAssetManager assets = project == null ? null : project.getLookup().lookup(ProjectAssetManager.class);
                String key = assets == null ? null : FileUtil.getRelativePath(assets.getAssetFolder(), getPrimaryFile());
                java.io.File directory = assets == null ? null : FileUtil.toFile(assets.getAssetFolder());
                if (key == null || directory == null) {
                    throw new IOException(WorldEditorMessages.text("vegetationTypeProject"));
                }
                Path root = directory.toPath();
                VegetationType type = VegetationTypeStorage.load(root, key);
                EventQueue.invokeLater(() -> edit(root, key, type));
            } catch (Exception failure) {
                WorldEditorSupport.error(failure);
            }
        });
    }

    private void edit(Path root, String key, VegetationType type) {
        if (!isValid()) {
            return;
        }
        VegetationTypePanel form = new VegetationTypePanel(type);
        JScrollPane scroll = new JScrollPane(form);
        scroll.setBorder(null);
        if (DialogDisplayer.getDefault().notify(new NotifyDescriptor.Confirmation(scroll,
                WorldEditorMessages.text("vegetationEditType"), NotifyDescriptor.OK_CANCEL_OPTION)) != NotifyDescriptor.OK_OPTION) {
            return;
        }
        try {
            VegetationType changed = form.value();
            RequestProcessor.getDefault().post(() -> {
                try {
                    VegetationTypeStorage.save(root, key, changed);
                    getPrimaryFile().refresh();
                } catch (Exception failure) {
                    WorldEditorSupport.error(failure);
                }
            });
        } catch (Exception failure) {
            WorldEditorSupport.error(failure);
        }
    }

    private static Image icon() {
        BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            new EditorToolIcon("vegetation").paintIcon(null, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        return image;
    }
}
