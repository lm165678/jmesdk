package com.jme3.gde.core.scene;

import com.jme3.system.NativeLibraryLoader;
import java.io.File;
import java.util.List;
import java.util.Locale;
import org.netbeans.api.extexecution.startup.StartupExtender.StartMode;
import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.project.Project;
import org.netbeans.modules.java.j2seproject.api.J2SEPropertyEvaluator;
import org.netbeans.spi.extexecution.startup.StartupExtenderImplementation;
import org.netbeans.spi.project.support.ant.PropertyEvaluator;
import org.netbeans.spi.project.support.ant.PropertyUtils;
import org.openide.modules.InstalledFileLocator;
import org.openide.util.Lookup;

/**
 * Supplies pre-extracted natives to the separate game JVM on IDE Run and Debug.
 * Only JME Ant projects using this SDK's desktop libraries qualify. Missing
 * binaries or a project override leave native loading to the game. No paths
 * are persisted in the project or its distribution.
 * <pre>{@code
 * // 第一步：创建 Basic Game 工程，保留 SDK 的桌面库，直接运行或调试 Main.java。
 * // 第二步：在游戏的 main 方法中可查看 SDK 自动传入的原生库目录。
 * System.out.println(System.getProperty("com.jme3.NativeLibraryExtractionFolder"));
 * // 第三步：如需自行解压，在工程 VM 选项中设置 -Dcom.jme3.ExtractNativeLibraries=true。
 * // 移除自定义原生库参数后，下次启动恢复自动选择。
 * }</pre>
 */
@StartupExtenderImplementation.Registration(
        displayName = "jMonkeyEngine SDK native libraries",
        startMode = {StartMode.NORMAL, StartMode.DEBUG}, argumentsQuoted = false)
public final class GameNativeStartupExtender implements StartupExtenderImplementation {
    private static final String DIRECTORY = NativeLibraryLoader.CUSTOM_EXTRACTION_FOLDER_PROPERTY;
    private static final String EXTRACT = NativeLibraryLoader.EXTRACT_NATIVE_LIBRARIES_PROPERTY;

    @Override
    public List<String> getArguments(Lookup context, StartMode mode) {
        Project project = context.lookup(Project.class);
        if (project == null) {
            return List.of();
        }
        J2SEPropertyEvaluator provider = project.getLookup().lookup(J2SEPropertyEvaluator.class);
        if (provider == null) {
            return List.of();
        }
        PropertyEvaluator properties = provider.evaluator();
        if (properties.getProperty("jme.project.version") == null
                || hasOverride(properties, DIRECTORY) || hasOverride(properties, EXTRACT)
                || hasOverride(properties, NativeLibraryLoader.CACHE_FOLDER_PROPERTY)
                || !usesSdkLibraries(properties.getProperty("run.classpath"))) {
            return List.of();
        }
        JavaPlatform platform = context.lookup(JavaPlatform.class);
        if (platform != null && !architecture(System.getProperty("os.arch")).equals(
                architecture(platform.getSystemProperties().getOrDefault("os.arch", "")))) {
            return List.of();
        }
        File directory = SdkNativeLibraries.findDirectory();
        if (directory == null) {
            return List.of();
        }
        // NetBeans quotes each argument for the Ant runner, including paths with spaces.
        return List.of("-D" + EXTRACT + "=false",
                "-D" + DIRECTORY + "=" + directory.getPath().replace(File.separatorChar, '/'));
    }

    private static String architecture(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "amd64", "x86_64" -> "x86_64";
            case "arm64", "aarch64" -> "aarch64";
            default -> name;
        };
    }

    private static boolean hasOverride(PropertyEvaluator properties, String key) {
        if (properties.getProperty("run-sys-prop." + key) != null) {
            return true;
        }
        for (String option : List.of("run.jvmargs", "run.jvmargs.ide")) {
            String args = properties.getProperty(option);
            if (args != null && args.contains("-D" + key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean usesSdkLibraries(String classpath) {
        if (classpath == null) {
            return false;
        }
        boolean desktop = false;
        InstalledFileLocator locator = InstalledFileLocator.getDefault();
        for (String entry : PropertyUtils.tokenizePath(classpath)) {
            File jar = new File(entry);
            String name = jar.getName();
            if (!name.endsWith(".jar")) {
                continue;
            }
            String module;
            if (isLibrary(name, "jme3-desktop") || isLibrary(name, "jme3-core")) {
                module = "com.jme3.gde.project.baselibs";
                desktop |= isLibrary(name, "jme3-desktop");
            } else if (isLibrary(name, "Minie") || isLibrary(name, "Libbulletjme")
                    || isLibrary(name, "jme3-bullet")) {
                module = "com.jme3.gde.project.libraries";
            } else {
                continue;
            }
            // A project can override an SDK library with another version of the same name.
            File bundled = locator.locate("libs/" + name, module, false);
            if (!jar.equals(bundled)) {
                return false;
            }
        }
        return desktop;
    }

    private static boolean isLibrary(String file, String artifact) {
        return file.startsWith(artifact + "-") || file.equals(artifact + ".jar");
    }
}
