package com.jme3.gde.materialdefinition.editor;

import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.shader.Shader;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.openide.filesystems.AbstractFileSystem;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.lookup.ProxyLookup;

/** Deterministic open/write failure, cleanup, retry and existing-asset preservation without GL/SDK launch. */
public final class NumericConversionPublicationSmoke {
    public static final class TestLookup extends ProxyLookup {
    }

    private static final class FailingFileSystem extends LocalFileSystem {
        final AtomicBoolean armed = new AtomicBoolean(true);
        final AtomicReference<String> failedPath = new AtomicReference<>();

        FailingFileSystem(Path root, String suffix, boolean partial) throws Exception {
            setRootDirectory(root.toFile());
            AbstractFileSystem.Info delegate = info;
            info = (AbstractFileSystem.Info) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{AbstractFileSystem.Info.class}, (proxy, method, args) -> {
                        if (method.getName().equals("outputStream") && ((String) args[0]).endsWith(suffix)
                                && armed.compareAndSet(true, false)) {
                            failedPath.set((String) args[0]);
                            if (!partial) {
                                throw new IOException("Injected output open failure");
                            }
                            OutputStream stream = delegate.outputStream((String) args[0]);
                            return new FilterOutputStream(stream) {
                                @Override
                                public void write(byte[] bytes, int offset, int length) throws IOException {
                                    out.write(bytes, offset, Math.min(7, length));
                                    throw new IOException("Injected partial write failure");
                                }

                                @Override
                                public void write(int value) throws IOException {
                                    out.write(value);
                                    throw new IOException("Injected partial write failure");
                                }
                            };
                        }
                        try {
                            return method.invoke(delegate, args);
                        } catch (InvocationTargetException failure) {
                            throw failure.getCause();
                        }
                    });
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        for (Shader.ShaderType stage : List.of(Shader.ShaderType.Vertex, Shader.ShaderType.Fragment)) {
            for (boolean partial : new boolean[]{false, true}) {
                for (String suffix : List.of("." + stage.getExtension(), ".j3sn")) {
                    Path root = Files.createTempDirectory(Path.of(args[0]), "conversion-publication-");
                    FailingFileSystem fs = new FailingFileSystem(root, suffix, partial);
                    ProjectAssetManager assets = new ProjectAssetManager(fs.getRoot());
                    assets.registerLocator(root.toString(), FileLocator.class);
                    Files.writeString(root.resolve("keep.txt"), "existing asset");
                    boolean failed = false;
                    try {
                        ShaderNodeNumericConversions.prepare(assets, "vec3", "vec4", stage);
                    } catch (IOException expected) {
                        failed = true;
                    }
                    require(failed && fs.failedPath.get() != null, "Injected publication failure did not happen");
                    require(!Files.exists(root.resolve(fs.failedPath.get())), "Failed generated file was left behind");
                    var result = ShaderNodeNumericConversions.prepare(assets, "vec3", "vec4", stage);
                    require(result.definition().getType() == stage && Files.readString(root.resolve(result.path())).contains("vec4 result"),
                            "Retry did not publish/load the typed conversion");
                    require(Files.readString(root.resolve("keep.txt")).equals("existing asset"), "Unrelated asset changed");
                    Files.writeString(root.resolve(result.path()), "existing authored asset");
                    boolean rejected = false;
                    try {
                        ShaderNodeNumericConversions.prepare(assets, "vec3", "vec4", stage);
                    } catch (IOException expected) {
                        rejected = true;
                    }
                    require(rejected && Files.readString(root.resolve(result.path())).equals("existing authored asset"),
                            "Existing different conversion was overwritten or removed");
                    System.out.println("NUMERIC_CONVERSION_PUBLICATION_RETRY_PASS " + stage + " " + suffix + " partial=" + partial);
                }
            }
        }
        require(ShaderNodeNumericConversions.required("int", "float")
                && ShaderNodeNumericConversions.required("vec3", "uvec2")
                && !ShaderNodeNumericConversions.required("mat4", "vec4")
                && !ShaderNodeNumericConversions.required("sampler2D", "vec4"), "Numeric or unsupported conversion availability is wrong");
        System.out.println("NUMERIC_CONVERSION_PUBLICATION_PASS cases=8");
        System.exit(0);
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
