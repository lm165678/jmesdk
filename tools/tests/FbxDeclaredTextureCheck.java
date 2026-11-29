import com.jme3.asset.*;
import com.jme3.gde.autodesk.UfbxLoader;
import java.nio.file.*;
/** Tests on-demand FBX sidecars with the real SDK asset manager and native loader. */
public class FbxDeclaredTextureCheck {
    public static void main(String[] args) throws Exception {
        Path original = Path.of(args[0]); Path copied = Files.createTempDirectory(Path.of(args[1]).toAbsolutePath(), "copied-source-"); Path source = Files.copy(original, copied.resolve("Idle.fbx"));
        Path stage = Files.createTempDirectory(Path.of(args[1]).toAbsolutePath(), "fbx-stage-");
        Path key = Path.of(args.length > 2 ? args[2] : "Models/FuturisticRobot/Idle.fbx");
        Files.createDirectories(stage.resolve(key).getParent());
        Files.copy(source, stage.resolve(key));
        var method = com.jme3.gde.core.assets.ExternalAssetImport.class.getDeclaredMethod(
                "stageFbxDependency", Path.class, Path.class, Path.class, Path.class);
        method.setAccessible(true);
        org.openide.filesystems.FileUtil.refreshFor(stage.toFile());
        var assets = new com.jme3.gde.core.assets.ProjectAssetManager(
                org.openide.filesystems.FileUtil.toFileObject(stage.toFile()));

        assets.registerLocator(stage.toFile().getCanonicalPath(), com.jme3.gde.core.assets.RootLockingFileLocator.class); assets.registerLoader(UfbxLoader.class, "fbx");
        java.util.List<String> missing = new java.util.ArrayList<>();
        assets.addAssetEventListener(new AssetEventListener() {
            public void assetLoaded(AssetKey asset) { missing.removeIf(candidate -> Path.of(candidate).getFileName().equals(Path.of(asset.getName()).getFileName())); }
            public void assetDependencyNotFound(AssetKey parent, AssetKey dependency) {
                missing.add(dependency.getName());
            }
            public void assetRequested(AssetKey asset) {
                try {
                    method.invoke(null, source, key, Path.of(asset.getName()), stage);
                } catch (Exception error) {
                    throw new RuntimeException(error);
                }
            }
        });
        var cls = Class.forName("com.jme3.gde.core.assets.ExternalAssetImport$FbxImportContext"); var ctor = cls.getDeclaredConstructors()[0]; ctor.setAccessible(true); var field = com.jme3.gde.core.assets.ExternalAssetImport.class.getDeclaredField("FBX_IMPORT"); field.setAccessible(true); var context = (ThreadLocal)field.get(null); context.set(ctor.newInstance(assets, stage));  var model = assets.loadModel(key.toString().replace('\\', '/'));
        int[] totals = new int[3];
        model.depthFirstTraversal(spatial -> {
            if (spatial instanceof com.jme3.scene.Geometry geometry) {
                totals[0]++;
                for (var parameter : geometry.getMaterial().getParams()) {
                    if (parameter instanceof com.jme3.material.MatParamTexture) {
                        totals[1]++;
                    }
                }
            }
            var composer = spatial.getControl(com.jme3.anim.AnimComposer.class);
            if (composer != null) {
                totals[2] += composer.getAnimClips().size();
            }
        });
        if (!missing.isEmpty() || totals[0] == 0 || totals[1] == 0 || totals[2] == 0) {
            throw new AssertionError(java.util.Arrays.toString(totals));
        }
        try (var files = Files.walk(stage)) {
            System.out.println("STAGED=" + files.filter(Files::isRegularFile).toList());
        }
        System.out.println("FBX_DEPENDENCY_PASS meshes/textures/clips=" + java.util.Arrays.toString(totals));
    }
}
