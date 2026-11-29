package com.jme3.gde.glsl.highlighter.recognizer;

import com.jme3.asset.AssetKey;
import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import org.netbeans.api.templates.FileBuilder;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Actual FileBuilder creation, exact engine source copies, no overwrite and loader suffix checks. */
public final class ShaderTemplateSmoke {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(ShaderTemplateSmoke.class.getClassLoader(),
                    (org.netbeans.modules.progress.spi.RunOffEDTProvider)
                            (task, text, canceled, wait, start, end) -> task.run()),
                    Lookups.exclude(Lookups.metaInfServices(ShaderTemplateSmoke.class.getClassLoader()),
                            org.openide.windows.WindowManager.class, org.openide.util.ContextGlobalProvider.class,
                            org.netbeans.spi.project.FileOwnerQueryImplementation.class));
        }
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            Path scratch = Files.createTempDirectory(Path.of(args[0]), "shader-templates-");
            LocalFileSystem fs = new LocalFileSystem();
            fs.setRootDirectory(scratch.toFile());
            FileObject folder = fs.getRoot();
            for (String name : List.of("../escape", "C:escape", "CON", "bad\nname")) {
                try {
                    BuiltinShaderTemplateHandler.create(folder, name, "LightingVS");
                    throw new AssertionError("Invalid filename accepted: " + name);
                } catch (java.io.IOException expected) {
                    require(folder.getChildren().length == 0, "Invalid name created a file");
                }
            }
            String prefix = "com/jme3/gde/glsl/highlighter/recognizer/";
            for (String family : List.of("Lighting", "PBRLighting", "Unshaded")) {
                String base = family.equals("Unshaded") ? "Common/MatDefs/Misc/" : "Common/MatDefs/Light/";
                for (String stage : List.of("VS", "FS")) {
                    String extension = stage.equals("VS") ? "vert" : "frag";
                    String templateName = family + stage;
                    FileObject template = FileUtil.createMemoryFileSystem().getRoot().createData(templateName, extension);
                    template.setAttribute(FileBuilder.ATTR_TEMPLATE_HANDLER, new BuiltinShaderTemplateHandler());
                    List<FileObject> created = new FileBuilder(template, folder).name("Custom" + templateName).build();
                    require(created.size() == 1, "One shader output");
                    byte[] expected;
                    try (InputStream input = ShaderTemplateSmoke.class.getClassLoader().getResourceAsStream(base + family + "." + extension)) {
                        expected = input.readAllBytes();
                    }
                    byte[] actual = Files.readAllBytes(scratch.resolve("Custom" + templateName + "." + extension));
                    require(Arrays.equals(expected, actual), "Template differs from actual engine shader: " + templateName);
                    try {
                        BuiltinShaderTemplateHandler.create(folder, "Custom" + templateName, templateName);
                        throw new AssertionError("Existing shader was overwritten");
                    } catch (java.nio.file.FileAlreadyExistsException expectedFailure) {
                        require(Arrays.equals(expected, Files.readAllBytes(scratch.resolve("Custom" + templateName + "." + extension))),
                                "Failed duplicate changed original bytes");
                    }
                    System.out.println("SHADER_TEMPLATE_COPY_PASS " + templateName);
                }
            }
            DesktopAssetManager runtime = new DesktopAssetManager(true);
            runtime.registerLocator(scratch.toString(), FileLocator.class);
            String[][] stages = {{"PassthroughGeometry.geo", "EmitVertex"}, {"EmptyGeometry.geo", "void main"},
                {"TriangleControl.tsctrl", "gl_TessLevelOuter"}, {"EmptyControl.tsctrl", "void main"},
                {"TriangleEvaluation.tseval", "gl_TessCoord"}, {"EmptyEvaluation.tseval", "void main"}};
            for (String[] stage : stages) {
                try (InputStream input = ShaderTemplateSmoke.class.getClassLoader().getResourceAsStream(prefix + stage[0])) {
                    Files.copy(input, scratch.resolve(stage[0]));
                }
                String source = runtime.loadAsset(new AssetKey<String>(stage[0]));
                require(source.contains(stage[1]), "Default loader does not recognize " + stage[0]);
                folder.refresh();
                FileObject file = folder.getFileObject(stage[0]);
                require("text/x-glsl".equals(FileUtil.getMIMEType(file)), "GLSL editor MIME: " + stage[0]);
                require(org.openide.loaders.DataObject.find(file) instanceof GlslDataObject,
                        "GLSL data object: " + stage[0]);
            }
            Files.copy(scratch.resolve("TriangleControl.tsctrl"), scratch.resolve("Alias.tesc"));
            Files.copy(scratch.resolve("TriangleEvaluation.tseval"), scratch.resolve("Alias.tese"));
            require(runtime.loadAsset(new AssetKey<String>("Alias.tesc")).contains("gl_TessLevelOuter"), "TCS alias loader");
            require(runtime.loadAsset(new AssetKey<String>("Alias.tese")).contains("gl_TessCoord"), "TES alias loader");
            System.out.println("SHADER_TEMPLATE_STAGE_SUFFIXES_PASS");
            System.out.println("SHADER_TEMPLATES_PASS root=" + scratch);
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
