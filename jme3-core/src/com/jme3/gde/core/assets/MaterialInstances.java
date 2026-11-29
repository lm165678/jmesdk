/*
 * Copyright (c) 2009-2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.core.assets;

import com.jme3.asset.AssetInfo;
import com.jme3.asset.MaterialKey;
import com.jme3.material.Material;
import com.jme3.material.MaterialDef;
import com.jme3.material.plugin.export.material.J3MExporter;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.awt.event.ActionEvent;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.SwingUtilities;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.RequestProcessor;

/**
 * Creates independent J3M files from saved definitions or saved materials.
 * A definition snapshots all of its non-null defaults as explicit instance
 * values while retaining its J3MD reference for shader logic. Later changes to
 * those definition defaults do not replace the snapshot. A J3M
 * keeps its saved parameter text, texture keys and additional render state;
 * its outer material name changes and a missing terminal newline is supplied.
 * Unsaved editor changes are not read.
 * <pre>
 * 第一步：在 Project Assets 或 Asset Browser 右键 J3MD/J3M，选择 Create Material Instance。
 * 第二步：输入同目录的新名称；默认后缀为 _Instance，输出扩展名为 .j3m。
 * 第三步：确认后后台校验并创建独立材质；取消不写文件，已有文件不会被覆盖。
 * </pre>
 * Actions prompt on EDT and perform validation/I/O on a worker. Their completion
 * callback runs on EDT. The synchronous create method is for workers only.
 */
public final class MaterialInstances {
    private static final RequestProcessor IO = new RequestProcessor("Create material instance", 1, true);

    private MaterialInstances() {
    }

    public static boolean supports(ProjectAssetManager manager, FileObject source) {
        if (manager == null || source == null || !source.isValid() || !source.isData()
                || !source.getExt().equalsIgnoreCase("j3m") && !source.getExt().equalsIgnoreCase("j3md")) {
            return false;
        }
        FileObject root = manager.getAssetFolder();
        FileObject parent = source.getParent();
        return root != null && parent != null && parent.canWrite()
                && FileUtil.isParentOf(root, source) && FileUtil.toFile(source) != null && FileUtil.toFile(root) != null;
    }

    /** Returns the shared popup action, or null for unsupported/read-only sources. */
    public static Action action(ProjectAssetManager manager, FileObject source, Consumer<FileObject> created) {
        if (!supports(manager, source)) {
            return null;
        }
        return new AbstractAction("Create Material Instance...") {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (!SwingUtilities.isEventDispatchThread()) {
                    SwingUtilities.invokeLater(() -> actionPerformed(event));
                    return;
                }
                NotifyDescriptor.InputLine name = new NotifyDescriptor.InputLine(
                        "New material name (.j3m):", "Create Material Instance");
                name.setInputText(source.getName() + "_Instance");
                if (!NotifyDescriptor.OK_OPTION.equals(DialogDisplayer.getDefault().notify(name))) {
                    return;
                }
                String requested;
                try {
                    requested = materialName(name.getInputText());
                } catch (IOException failure) {
                    report(failure);
                    return;
                }
                IO.post(() -> {
                    try {
                        FileObject result = create(manager, source, requested);
                        SwingUtilities.invokeLater(() -> {
                            if (created != null) {
                                created.accept(result);
                            }
                        });
                    } catch (Exception failure) {
                        report(failure);
                    }
                });
            }
        };
    }

    /**
     * Validates and creates one new material beside its saved source, on a worker.
     * All text is validated before CREATE_NEW publication. A failed write removes
     * only the newly created file; source assets and existing destinations remain
     * untouched. The returned file has been refreshed but is not opened.
     */
    public static FileObject create(ProjectAssetManager manager, FileObject source, String requested) throws IOException {
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Material instance I/O belongs on a worker");
        }
        if (!supports(manager, source)) {
            throw new IOException("Select a writable J3MD or J3M inside the project's Assets folder.");
        }
        String name = materialName(requested);
        Path root = FileUtil.toFile(manager.getAssetFolder()).toPath().toRealPath();
        Path original = FileUtil.toFile(source).toPath();
        Path parent = original.getParent().toRealPath();
        if (!parent.startsWith(root) || !original.toRealPath().startsWith(root)) {
            throw new IOException("Material source is outside the project's Assets folder.");
        }
        Path output = parent.resolve(name + ".j3m");
        if (Files.exists(output)) {
            throw new java.nio.file.FileAlreadyExistsException(output.toString());
        }
        String key = FileUtil.getRelativePath(manager.getAssetFolder(), source);
        String text = source.getExt().equalsIgnoreCase("j3md")
                ? definitionSnapshot(manager, key, name)
                : copyText(Files.readString(original, StandardCharsets.UTF_8), name);
        if (!text.endsWith("\n")) {
            text += "\n";
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        String parentKey = key.contains("/") ? key.substring(0, key.lastIndexOf('/') + 1) : "";
        validate(manager, parentKey + name + ".j3m", bytes);
        boolean owned = false;
        try {
            try (var stream = Files.newOutputStream(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                owned = true;
                stream.write(bytes);
            }
            FileUtil.refreshFor(output.toFile());
            source.getParent().refresh();
            manager.deleteFromCache(new MaterialKey(parentKey + name + ".j3m"));
            FileObject result = source.getParent().getFileObject(name + ".j3m");
            if (result == null) {
                throw new IOException("Created material could not be refreshed: " + output);
            }
            return result;
        } catch (IOException failure) {
            if (owned) {
                try {
                    Files.deleteIfExists(output);
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    static String materialName(String value) throws IOException {
        String name = value == null ? "" : value.trim();
        if (name.toLowerCase(Locale.ROOT).endsWith(".j3m")) {
            name = name.substring(0, name.length() - 4).trim();
        }
        if (name.isEmpty() || name.startsWith(".") || name.endsWith(".")
                || name.chars().anyMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029
                        || "/\\:*?\"<>|{};".indexOf(c) >= 0)
                || name.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?")) {
            throw new IOException("Enter one valid material filename without folders or reserved characters.");
        }
        return name;
    }

    static String copyText(String source, String name) throws IOException {
        var statements = BlockLanguageParser.parse(new ByteArrayInputStream((source + "\n").getBytes(StandardCharsets.UTF_8)));
        if (statements.size() != 1) {
            throw new IOException("Expected one Material block.");
        }
        String header = statements.getFirst().getLine();
        int colon = header.indexOf(':');
        if (!header.startsWith("Material ") || colon < 9 || header.substring(colon + 1).isBlank()) {
            throw new IOException("Expected a Material with an existing material definition.");
        }
        int start = 0;
        int brace = -1;
        boolean content = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '/') {
                int newline = source.indexOf('\n', i + 2);
                i = newline < 0 ? source.length() : newline;
                continue;
            }
            if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                if (end < 0) {
                    throw new IOException("Unclosed material comment.");
                }
                i = end + 1;
                continue;
            }
            if (!content && !Character.isWhitespace(c)) {
                start = i;
                content = true;
            }
            if (c == '{') {
                brace = i;
                break;
            }
        }
        if (brace < 0) {
            throw new IOException("Material block is missing.");
        }
        return source.substring(0, start) + "Material " + name + " : " + header.substring(colon + 1).trim()
                + " " + source.substring(brace);
    }

    private static ProjectAssetManager isolated(ProjectAssetManager source) {
        ProjectAssetManager isolated = new ProjectAssetManager(source.getAssetFolder());
        isolated.unregisterLocator("/", com.jme3.asset.plugins.ClasspathLocator.class);
        isolated.unregisterLocator(source.getAssetFolder().getPath(), RootLockingFileLocator.class);
        isolated.registerLocator(FileUtil.toFile(source.getAssetFolder()).getAbsolutePath(), RootLockingFileLocator.class);
        isolated.registerLocator("/", com.jme3.asset.plugins.ClasspathLocator.class);
        for (ClassLoader loader : source.getClassLoaders()) {
            isolated.addClassLoader(loader);
        }
        isolated.setUseGeneratedTextures(source.isUseGeneratedTextures());
        return isolated;
    }

    private static String definitionSnapshot(ProjectAssetManager source, String key, String name) throws IOException {
        ProjectAssetManager isolated = isolated(source);
        try {
            MaterialDef definition = isolated.loadAsset(new com.jme3.asset.AssetKey<MaterialDef>(key));
            Material material = new Material(definition);
            material.setName(name);
            for (var parameter : material.getParams()) {
                boolean supported = parameter.getVarType().isTextureType() || switch (parameter.getVarType()) {
                    case Boolean, Float, Int, Vector2, Vector3, Vector4 -> true;
                    default -> false;
                };
                if (!supported) {
                    throw new IOException("J3M cannot snapshot default " + parameter.getName()
                            + " of type " + parameter.getVarType());
                }
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            new J3MExporter().save(material, output);
            return output.toString(StandardCharsets.UTF_8);
        } catch (RuntimeException failure) {
            throw new IOException("Could not snapshot material definition defaults: " + failure.getMessage(), failure);
        } finally {
            isolated.clearCache();
        }
    }

    private static void validate(ProjectAssetManager source, String key, byte[] text) throws IOException {
        ProjectAssetManager isolated = isolated(source);
        try {
            Object material = new J3MLoader().load(new AssetInfo(isolated, new MaterialKey(key)) {
                @Override
                public InputStream openStream() {
                    byte[] terminated = java.util.Arrays.copyOf(text, text.length + 1);
                    terminated[text.length] = '\n';
                    return new ByteArrayInputStream(terminated);
                }
            });
            if (!(material instanceof Material)) {
                throw new IOException("The new file is not a material instance.");
            }
        } catch (RuntimeException failure) {
            throw new IOException("Material validation failed: " + failure.getMessage(), failure);
        } finally {
            isolated.clearCache();
        }
    }

    private static void report(Exception failure) {
        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                "Could not create material instance: " + failure.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
    }
}
