/*
 *  Copyright (c) 2009-2018 jMonkeyEngine
 *  All rights reserved.
 * 
 *  Redistribution and use in source and binary forms, with or without
 *  modification, are permitted provided that the following conditions are
 *  met:
 * 
 *  * Redistributions of source code must retain the above copyright
 *    notice, this list of conditions and the following disclaimer.
 * 
 *  * Redistributions in binary form must reproduce the above copyright
 *    notice, this list of conditions and the following disclaimer in the
 *    documentation and/or other materials provided with the distribution.
 * 
 *  * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *    may be used to endorse or promote products derived from this software
 *    without specific prior written permission.
 * 
 *  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 *  "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 *  TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 *  PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 *  CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 *  EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 *  PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 *  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 *  LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 *  NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 *  SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.asset.AssetInfo;
import com.jme3.asset.AssetKey;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/** Classifies author-owned sources independently of whether generated files are writable. */
final class ShaderNodeSourceFiles {
    private ShaderNodeSourceFiles() {
    }

    record Sources(List<FileObject> editable, Map<String, String> readOnly) {
    }

    static Sources resolve(ProjectAssetManager assets, List<String> paths) throws IOException {
        String definition = paths.stream().filter(path -> path.toLowerCase(Locale.ROOT).endsWith(".j3sn"))
                .reduce((first, second) -> second).orElse(null);
        boolean custom = definition != null && projectFile(assets, definition) != null;
        List<FileObject> editable = new ArrayList<>();
        Map<String, String> readOnly = new LinkedHashMap<>();
        for (String path : paths) {
            FileObject file = custom ? projectFile(assets, path) : null;
            if (file != null && file.canWrite()) {
                editable.add(file);
            } else {
                AssetInfo info = assets.locateAsset(new AssetKey<>(path));
                if (info == null) {
                    throw new IOException("Shader source not found: " + path);
                }
                try (InputStream stream = info.openStream()) {
                    readOnly.put(path, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        return new Sources(List.copyOf(editable), readOnly);
    }

    private static FileObject projectFile(ProjectAssetManager assets, String path) throws IOException {
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains(":") || normalized.contains("..")) {
            return null;
        }
        String key = normalized.toLowerCase(Locale.ROOT);
        if (key.startsWith("common/matdefs/shadernodes/") || key.startsWith("shaders/shadernodebuiltins/")) {
            return null;
        }
        FileObject root = assets.getAssetFolder();
        FileObject file = root == null ? null : root.getFileObject(normalized);
        if (file == null || !file.isData() || !FileUtil.isParentOf(root, file)) {
            return null;
        }
        java.io.File rootFile = FileUtil.toFile(root);
        java.io.File localFile = FileUtil.toFile(file);
        if (rootFile != null && localFile != null) {
            Path realRoot = rootFile.toPath().toRealPath();
            if (!localFile.toPath().toRealPath().startsWith(realRoot)) {
                return null;
            }
        }
        return file;
    }
}
