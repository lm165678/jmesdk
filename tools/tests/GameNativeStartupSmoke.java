import com.jme3.gde.core.scene.GameNativeStartupExtender;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeSystem;
import com.jme3.system.NativeLibraryLoader;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.netbeans.api.extexecution.startup.StartupExtender;
import org.netbeans.api.extexecution.startup.StartupExtender.StartMode;
import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.project.Project;
import org.netbeans.modules.java.j2seproject.api.J2SEPropertyEvaluator;
import org.netbeans.spi.project.support.ant.PropertyUtils;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.Repository;
import org.openide.filesystems.XMLFileSystem;
import org.openide.modules.InstalledFileLocator;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Run from the SDK source root with the compiled extender, generated layer,
 * NetBeans APIs and desktop engine on the classpath. Uses the existing
 * cluster and testuserdir library definitions without starting the SDK.
 */
public final class GameNativeStartupSmoke {
    private static final Path CLUSTER = Path.of("build/cluster").toAbsolutePath();
    private static final String FOLDER = "com.jme3.NativeLibraryExtractionFolder";

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            require(NativeLibraryLoader.isUsingNativeBullet(), "Minie missing from game classpath");
            require(!NativeLibraryLoader.isExtractNativeLibraries(), "automatic extraction still enabled");
            require(NativeLibraryLoader.getExtractionFolder().toPath().equals(Path.of(args[0])), "directory");
            JmeSystem.initialize(new AppSettings(true));
            System.out.println("Initialized desktop engine with Bullet from " + args[0]);
            return;
        }
        var layer = new XMLFileSystem(GameNativeStartupExtender.class.getResource("/META-INF/generated-layer.xml"));
        var properties = read("BasicGameTemplate/nbproject/project.properties");
        properties.putAll(read("build/testuserdir/build.properties"));
        class ClusterLocator extends InstalledFileLocator {
            boolean missing;

            @Override
            public File locate(String relative, String module, boolean localized) {
                if (missing && relative.startsWith("native-libs/")) {
                    return null;
                }
                File file = CLUSTER.resolve(relative).toFile();
                return file.isFile() ? file : null;
            }
        }
        var locator = new ClusterLocator();
        List<String> flags = new ArrayList<>();
        Lookup services = Lookups.fixed(locator, new Repository(layer));
        Lookups.executeWith(new ProxyLookup(services, Lookup.getDefault()), () -> {
            require(arguments(Lookup.EMPTY, StartMode.NORMAL).isEmpty(), "no project");
            Lookup context = project(properties);
            flags.addAll(arguments(context, StartMode.NORMAL));
            require(flags.size() == 2 && flags.contains("-Dcom.jme3.ExtractNativeLibraries=false"), "run");
            require(flags.equals(arguments(context, StartMode.DEBUG)), "debug");
            require(arguments(context, StartMode.TEST_NORMAL).isEmpty(), "tests");
            locator.missing = true;
            require(arguments(context, StartMode.NORMAL).isEmpty(), "missing SDK native");
            locator.missing = false;
            properties.put("javac.classpath", properties.get("javac.classpath")
                    .replace("${libs.jme3-jbullet.classpath}", "${libs.Minie.classpath}"));
            require(flags.equals(arguments(project(properties), StartMode.NORMAL)), "Minie");
            for (var change : Map.of(
                    "run.jvmargs", "-Xmx1g -Dcom.jme3.ExtractNativeLibraries=true",
                    "run.jvmargs.ide", "-D" + FOLDER + "=custom",
                    "run-sys-prop." + FOLDER, "custom",
                    "run-sys-prop.com.jme3.CacheFolder", "cache",
                    "libs.Minie.classpath", "external/Minie-1.jar",
                    "javac.classpath", "${libs.jme3-desktop.classpath}:external/Minie.jar",
                    "libs.jme3-desktop.classpath", "external/jme3-desktop-other.jar",
                    "run.classpath", "classes").entrySet()) {
                var modified = new HashMap<>(properties);
                modified.put(change.getKey(), change.getValue());
                require(arguments(project(modified), StartMode.NORMAL).isEmpty(), change.getKey());
            }
            properties.remove("jme.project.version");
            require(arguments(project(properties), StartMode.NORMAL).isEmpty(), "non-JME");
        });
        String directory = flags.get(1).substring(("-D" + FOLDER + "=").length());
        var command = new ArrayList<>(List.of(ProcessHandle.current().info().command().orElseThrow(),
                "--enable-native-access=ALL-UNNAMED"));
        command.addAll(flags);
        String gameClasspath = System.getProperty("java.class.path") + File.pathSeparator
                + properties.get("libs.Minie.classpath");
        command.addAll(List.of("-cp", gameClasspath,
                GameNativeStartupSmoke.class.getName(), directory));
        require(new ProcessBuilder(command).inheritIO().start().waitFor() == 0, "game JVM");
        System.out.println("PASS game native startup");
    }

    private static List<String> arguments(Lookup context, StartMode mode) {
        return StartupExtender.getExtenders(context, mode).stream()
                .flatMap(extender -> extender.getRawArguments().stream()).toList();
    }

    private static Lookup project(Map<String, String> properties) {
        var evaluator = PropertyUtils.sequentialPropertyEvaluator(PropertyUtils.fixedPropertyProvider(Map.of()),
                PropertyUtils.fixedPropertyProvider(properties));
        return Lookups.fixed(JavaPlatform.getDefault(), new Project() {
            @Override
            public FileObject getProjectDirectory() {
                return null;
            }

            @Override
            public Lookup getLookup() {
                return Lookups.singleton((J2SEPropertyEvaluator) () -> evaluator);
            }
        });
    }

    private static Map<String, String> read(String path) throws IOException {
        Properties properties = new Properties();
        try (var stream = Files.newInputStream(Path.of(path))) {
            properties.load(stream);
        }
        var result = new HashMap<String, String>();
        properties.stringPropertyNames().forEach(key -> result.put(key, properties.getProperty(key)));
        return result;
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
