/*
 * Copyright (c) 2026 jMonkeyEngine
 * All rights reserved.
 */
package com.jme3.gde.glsl.highlighter.recognizer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import org.netbeans.api.templates.CreateDescriptor;
import org.netbeans.api.templates.CreateFromTemplateHandler;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;

/**
 * Copies the installed engine's shader source, keeping imports and license text.
 * This avoids shipping a second, stale copy of Lighting/PBRLighting/Unshaded.
 * <p>第一步：New File / GLSL，选择 Lighting、PBRLighting 或 Unshaded 的 VS/FS 模板。
 * 第二步：输入名称并完成向导；生成独立、可编辑的 .vert/.frag 文件。
 * 第三步：在 J3MD 的 VertexShader/FragmentShader 项引用这些文件。
 * 使用原材质定义相同的 MaterialParameters、WorldParameters、Defines 和 GLSL 版本；
 * 单独复制 Shader 源码不会自动创建对应的 J3MD 参数声明。
 * 空白 VS/FS 模板仍可使用。取消向导不创建文件，同名文件不会覆盖。
 * 创建操作应在向导工作线程执行，不启动渲染器。</p>
 */
public final class BuiltinShaderTemplateHandler extends CreateFromTemplateHandler {
    private static final Map<String, String> SOURCES = Map.of(
            "LightingVS", "Common/MatDefs/Light/Lighting.vert",
            "LightingFS", "Common/MatDefs/Light/Lighting.frag",
            "PBRLightingVS", "Common/MatDefs/Light/PBRLighting.vert",
            "PBRLightingFS", "Common/MatDefs/Light/PBRLighting.frag",
            "UnshadedVS", "Common/MatDefs/Misc/Unshaded.vert",
            "UnshadedFS", "Common/MatDefs/Misc/Unshaded.frag");

    @Override
    protected boolean accept(CreateDescriptor descriptor) {
        return SOURCES.containsKey(descriptor.getTemplate().getName());
    }

    @Override
    protected List<FileObject> createFromTemplate(CreateDescriptor descriptor) throws IOException {
        return List.of(create(descriptor.getTarget(), descriptor.getProposedName(), descriptor.getTemplate().getName()));
    }

    static FileObject create(FileObject target, String name, String template) throws IOException {
        String resource = SOURCES.get(template);
        if (resource == null) {
            throw new IOException("Unknown built-in shader template: " + template);
        }
        if (name == null || name.isBlank() || name.equals(".") || name.equals("..")
                || name.chars().anyMatch(character -> Character.isISOControl(character)
                        || "/\\:*?\"<>|".indexOf(character) >= 0)
                || name.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?")) {
            throw new IOException("Enter one shader filename without folders.");
        }
        ClassLoader loader = Lookup.getDefault().lookup(ClassLoader.class);
        if (loader == null) {
            loader = BuiltinShaderTemplateHandler.class.getClassLoader();
        }
        byte[] bytes;
        try (InputStream input = loader.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("Installed engine shader not found: " + resource);
            }
            bytes = input.readAllBytes();
        }
        String extension = resource.substring(resource.lastIndexOf('.') + 1);
        String filename = name + "." + extension;
        var disk = FileUtil.toFile(target);
        if (disk != null) {
            var path = disk.toPath().resolve(filename);
            boolean owned = false;
            try {
                try (OutputStream output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    owned = true;
                    output.write(bytes);
                }
                FileUtil.refreshFor(path.toFile());
                target.refresh();
                FileObject result = target.getFileObject(filename);
                if (result == null) {
                    throw new IOException("Created shader could not be refreshed: " + filename);
                }
                return result;
            } catch (IOException failure) {
                if (owned) {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException cleanup) {
                        failure.addSuppressed(cleanup);
                    }
                }
                throw failure;
            }
        }
        FileObject[] created = new FileObject[1];
        target.getFileSystem().runAtomicAction(() -> {
            if (target.getFileObject(filename) != null) {
                throw new IOException("Shader already exists: " + filename);
            }
            FileObject file = target.createData(filename);
            try (OutputStream output = file.getOutputStream()) {
                output.write(bytes);
                created[0] = file;
            } catch (IOException failure) {
                file.delete();
                throw failure;
            }
        });
        return created[0];
    }
}
