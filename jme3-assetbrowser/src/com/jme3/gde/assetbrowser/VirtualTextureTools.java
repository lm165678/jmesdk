package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.vt.PagePack;
import com.jme3.vt.ProjectPagePacks;
import com.jme3.vt.TextureCatalog;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.netbeans.api.progress.ProgressHandle;
import org.openide.filesystems.FileUtil;

/**
 * 第一步：在 Asset Browser 选择 DDS、已转码的源纹理或 J3O，右键 Build virtual textures。
 * 第二步：在状态栏查看扫描和逐文件进度。相同路径只处理一次，重烘焙后再次执行以更新 Lightmap。
 * 第三步：打开模型 Preview，点击 VT 预览，悬停查看页池统计，再点一次恢复。
 * 仅操作独立加载的模型。保持 J3O、材质和原始纹理不变。
 */
final class VirtualTextureTools {
    private VirtualTextureTools() {
    }

    static boolean supported(String path) {
        return path.toLowerCase(Locale.ROOT).matches(".*\\.(dds|png|jpg|jpeg|j3o)");
    }

    static void build(ProjectAssetManager project, List<String> keys) {
        var problems = new ArrayList<String>();
        var paths = new LinkedHashSet<Path>();
        int built = 0;
        int reused = 0;
        ProgressHandle progress = ProgressHandle.createHandle("Build virtual textures");
        progress.setInitialDelay(0);
        progress.start();
        try {
            var root = FileUtil.toFile(project.getAssetFolder());
            if (root == null) {
                throw new IOException("Virtual textures require a local Assets folder");
            }
            var catalog = new TextureCatalog(root.toPath());
            var loader = AssetDependencies.isolated(project);
            for (String key : keys) {
                progress.progress("Scanning " + key);
                try {
                    if (key.toLowerCase(Locale.ROOT).endsWith(".j3o")) {
                        paths.addAll(catalog.collect(AssetModelPreview.loadPrivate(loader, key)));
                    } else {
                        Path dds = catalog.resolve(key);
                        if (dds == null) {
                            problems.add(key + " — generate DDS with mipmaps first");
                        } else {
                            paths.add(dds);
                        }
                    }
                } catch (RuntimeException error) {
                    problems.add(key + " — " + error.getMessage());
                }
            }
            int completed = 0;
            if (!paths.isEmpty()) {
                progress.switchToDeterminate(paths.size());
            }
            for (Path path : paths) {
                progress.progress((completed + 1) + "/" + paths.size() + "  " + path.getFileName());
                try {
                    if (ProjectPagePacks.build(root.toPath(), path)) {
                        built++;
                    } else {
                        reused++;
                    }
                    FileUtil.refreshFor(PagePack.path(path).toFile());
                } catch (IOException | RuntimeException error) {
                    problems.add(path.getFileName() + " — " + error.getMessage());
                }
                completed++;
                progress.progress(completed);
            }
        } catch (IOException | RuntimeException error) {
            problems.add(error.toString());
        } finally {
            progress.finish();
        }
        String report = built + " generated, " + reused + " current, " + problems.size() + " skipped"
                + "\n" + String.join("\n", problems.subList(0, Math.min(10, problems.size())));
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null, report, "Virtual textures",
                problems.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE));
    }
}
