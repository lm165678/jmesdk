import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.jar.Manifest;
import org.netbeans.Events;
import org.netbeans.Module;
import org.netbeans.ModuleInstaller;
import org.netbeans.ModuleManager;

/**
 * Exercises the viewer's NetBeans dependency boundary without starting the IDE.
 * Compile and run with JDK 25 and only netbeans/platform/lib/* and
 * netbeans/platform/core/* as dependencies. Pass the libraries and baselibs
 * module JARs from build/cluster/modules, in that order. Do not put LWJGL or
 * the engine on the system class path. A flat class path hides missing exports.
 */
public final class ViewerFgModuleSmoke {
    public static void main(String[] args) throws Exception {
        ModuleManager manager = new ModuleManager(new TestInstaller(), new Events() {
            @Override
            protected void logged(String message, Object[] values) {
            }
        });
        manager.mutexPrivileged().enterWriteAccess();
        try {
            // The platform normally supplies this token at IDE startup.
            Manifest manifest = new Manifest();
            var attributes = manifest.getMainAttributes();
            attributes.putValue("OpenIDE-Module", "test.platform");
            attributes.putValue("OpenIDE-Module-Public-Packages", "-");
            attributes.putValue("OpenIDE-Module-Provides", "org.openide.modules.ModuleFormat1");
            Module platform = manager.createFixed(manifest, null, ViewerFgModuleSmoke.class.getClassLoader());
            Module libraries = manager.create(Path.of(args[0]).toFile(), null, false, false);
            Module engine = manager.create(Path.of(args[1]).toFile(), null, false, false);
            manager.enable(Set.of(platform, libraries, engine));

            // LWJGL defines the upcall in DeviceProc's loader. Resolving the
            // binder only through libraries would miss the original failure.
            ClassLoader owner = engine.getClassLoader()
                    .loadClass("com.jme3.renderer.vulkan.Fsr3FrameLibrary$DeviceProc").getClassLoader();
            String binder = "org.lwjgl.system.ffm.UpcallBinder";
            if (owner != engine.getClassLoader()
                    || owner.loadClass(binder).getClassLoader() != libraries.getClassLoader()) {
                throw new AssertionError("Unexpected FSR3 callback class loaders");
            }
            System.out.println("SDK_FG_MODULE_PASS");
        } finally {
            manager.mutexPrivileged().exitWriteAccess();
        }
    }

    private static final class TestInstaller extends ModuleInstaller {
        @Override
        public void prepare(Module module) {
        }

        @Override
        public void dispose(Module module) {
        }

        @Override
        public void load(List<Module> modules) {
        }

        @Override
        public void unload(List<Module> modules) {
        }

        @Override
        public boolean closing(List<Module> modules) {
            return true;
        }

        @Override
        public void close(List<Module> modules) {
        }
    }
}
