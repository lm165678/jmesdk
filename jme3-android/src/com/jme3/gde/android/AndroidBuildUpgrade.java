package com.jme3.gde.android;

import com.jme3.gde.core.j2seproject.ProjectExtensionManager;
import java.io.IOException;
import org.openide.filesystems.FileUtil;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectManager;
import org.netbeans.api.project.ui.OpenProjects;
import org.netbeans.spi.project.ProjectServiceProvider;
import org.netbeans.spi.project.ui.ProjectOpenedHook;
import org.openide.util.RequestProcessor;

/**
 * Refreshes only an existing SDK-generated Android build extension.
 * 第一步：重建并启动 SDK，已有 Android 项目打开时自动升级构建入口。
 * 第二步：在 Mobile 修改本地 ZIP 并 Apply，之后直接 Build，无须再保存项目属性。
 * 第三步：清空 ZIP 并 Apply，下次 Build 恢复原下载地址。
 * Options publishes machine settings before requesting an asynchronous refresh of open
 * projects. Opening a project refreshes its extension synchronously on the project-open
 * worker. Per-build selection is handled by Ant, including command-line builds after
 * this one-time upgrade. No project assets or application sources are rewritten.
 */
@ProjectServiceProvider(service = ProjectOpenedHook.class, projectType = "org-netbeans-modules-java-j2seproject")
public final class AndroidBuildUpgrade extends ProjectOpenedHook {
    private static final Logger LOG = Logger.getLogger(AndroidBuildUpgrade.class.getName());
    private static final RequestProcessor WORKER = new RequestProcessor(AndroidBuildUpgrade.class);
    private final Project project;

    public AndroidBuildUpgrade(Project project) {
        this.project = project;
    }

    public static void refreshOpenProjects() {
        WORKER.post(() -> {
            for (Project project : OpenProjects.getDefault().getOpenProjects()) {
                upgrade(project);
            }
        });
    }

    @Override
    protected void projectOpened() {
        upgrade(project);
    }

    @Override
    protected void projectClosed() {
    }

    private static void upgrade(Project project) {
        if (project.getProjectDirectory().getFileObject("android/.jme-sdk-android") == null
                || project.getProjectDirectory().getFileObject("nbproject/mobile-impl.xml") == null) {
            return;
        }
        ProjectManager.mutex().writeAccess(() -> {
            try {
                ProjectExtensionManager extension = new ProjectExtensionManager("mobile", "gradle-2",
                        new String[]{"jar", "-mobile-deployment"});
                extension.loadTargets("nbres:/com/jme3/gde/android/mobile-gradle-targets.xml");
                extension.checkExtension(project);
                var directory = FileUtil.toFile(project.getProjectDirectory());
                if (directory != null) {
                    AndroidGradleProject.upgradeBuildTemplate(directory.toPath().resolve("android"));
                }
            } catch (IOException | RuntimeException ex) {
                LOG.log(Level.WARNING, "Could not update the Android build entry point", ex);
            }
        });
    }
}
