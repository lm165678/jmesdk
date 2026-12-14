/*
 * Copyright (c) 2026 jMonkeyEngine
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 * Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation
 * and/or other materials provided with the distribution.
 * Neither the name of jMonkeyEngine nor the names of its contributors may be
 * used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.materialdefinition;

import com.jme3.asset.AssetKey;
import com.jme3.asset.MaterialKey;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.material.Material;
import com.jme3.material.MaterialDef;
import com.jme3.material.MatParam;
import com.jme3.material.TechniqueDef;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.scene.Geometry;
import com.jme3.util.blockparser.BlockLanguageParser;
import java.awt.EventQueue;
import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.openide.awt.StatusDisplayer;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.RequestProcessor;

/**
 * Publishes a saved definition to matching materials in the active editor scene.
 * 第一步：修改 ShaderNode 或 J3MD 源码；第二步：保存定义，当前场景中使用它的材质自动刷新。
 * J3M parameters, texture objects and render state stay as authored; changing a
 * definition's defaults does not overwrite an existing instance's values.
 * Parsing is deferred off EDT and replacements are preloaded on the scene
 * thread before publication. A parse/compile error keeps the last valid scene.
 * Scene changes and newer saves supersede queued work; nothing saves the scene.
 */
public final class MaterialDefinitionReload {
    private static final Logger LOG = Logger.getLogger(MaterialDefinitionReload.class.getName());
    private static final RequestProcessor WORKER = new RequestProcessor("Saved material definitions", 1, true);
    private static final Map<FileObject, Long> REVISIONS = new ConcurrentHashMap<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();

    private MaterialDefinitionReload() {
    }

    static void saved(FileObject file, ProjectAssetManager editorAssets) {
        String editorPath = editorAssets == null ? null
                : FileUtil.getRelativePath(editorAssets.getAssetFolder(), file);
        if (editorPath != null) {
            editorAssets.deleteFromCache(new AssetKey<MaterialDef>(editorPath));
        }
        SceneApplication app = SceneApplication.getExistingApplication();
        SceneRequest owner = app == null ? null : app.getCurrentSceneRequest();
        ProjectAssetManager assets = owner == null ? null : owner.getManager();
        String path = assets == null ? null : FileUtil.getRelativePath(assets.getAssetFolder(), file);
        if (path == null || owner.getRootNode() == null) {
            return;
        }
        long revision = SEQUENCE.incrementAndGet();
        REVISIONS.put(file, revision);
        WORKER.post(() -> prepare(file, revision, app, owner, assets, path), 150);
    }

    private static boolean current(FileObject file, long revision) {
        return Long.valueOf(revision).equals(REVISIONS.get(file));
    }

    private static void prepare(FileObject file, long revision, SceneApplication app, SceneRequest owner,
            ProjectAssetManager assets, String path) {
        if (!current(file, revision)) {
            return;
        }
        if (app.getCurrentSceneRequest() != owner) {
            REVISIONS.remove(file, revision);
            return;
        }
        try {
            MaterialDef definition;
            try (var input = file.getInputStream()) {
                // The legacy block parser needs a newline to terminate an EOF line comment.
                var terminated = new java.io.SequenceInputStream(input,
                        new java.io.ByteArrayInputStream(new byte[]{'\n'}));
                try (var processed = jme3tools.shader.Preprocessor.apply(terminated)) {
                    definition = new J3MLoader().loadMaterialDef(BlockLanguageParser.parse(processed), assets,
                            new AssetKey<MaterialDef>(path));
                }
            }
            app.enqueue(() -> {
                try {
                    if (app.getCurrentSceneRequest() == owner && current(file, revision)) {
                        publish(app, owner, path, definition, file, revision);
                    }
                } catch (RuntimeException failure) {
                    if (app.getCurrentSceneRequest() == owner && current(file, revision)) {
                        failed(path, failure);
                    }
                } finally {
                    REVISIONS.remove(file, revision);
                }
                return null;
            });
        } catch (IOException | RuntimeException failure) {
            if (current(file, revision) && app.getCurrentSceneRequest() == owner) {
                failed(path, failure);
            }
            REVISIONS.remove(file, revision);
        }
    }

    private static void publish(SceneApplication app, SceneRequest owner, String path, MaterialDef definition,
            FileObject file, long revision) {
        List<Geometry> targets = new ArrayList<>();
        owner.getRootNode().depthFirstTraversal(spatial -> {
            if (spatial instanceof Geometry geometry && geometry.getMaterial() != null
                    && path.equals(geometry.getMaterial().getMaterialDef().getAssetName())) {
                targets.add(geometry);
            }
        });
        Map<Material, Material> replacements = new IdentityHashMap<>();
        for (Geometry geometry : targets) {
            Material original = geometry.getMaterial();
            Material replacement = replacements.computeIfAbsent(original,
                    material -> rebuildMaterial(material, definition, app.getRenderManager()));
            // Overrides, mobility and vertex-buffer defines can differ even for a shared material.
            replacement.preload(app.getRenderManager(), geometry);
        }
        if (app.getCurrentSceneRequest() != owner || !current(file, revision)) {
            return;
        }
        // No receiver changes until every replacement needed by this scene has compiled.
        for (Geometry geometry : targets) {
            geometry.setMaterial(replacements.get(geometry.getMaterial()));
        }
        ProjectAssetManager assets = owner.getManager();
        assets.deleteFromCache(new AssetKey<MaterialDef>(path));
        for (Material original : replacements.keySet()) {
            if (original.getAssetName() != null) {
                assets.deleteFromCache(new MaterialKey(original.getAssetName()));
            }
        }
        if (!targets.isEmpty()) {
            EventQueue.invokeLater(() -> {
                if (app.getCurrentSceneRequest() == owner) {
                    StatusDisplayer.getDefault().setStatusText("Updated material definition in the current scene: " + path);
                }
            });
        }
    }

    /**
     * Rebuilds a private editor material with its existing instance values.
     * 第一步：在工作线程读取已保存的 MaterialDef。第二步：在渲染线程调用本方法，
     * 对所有接收物 preload 成功后再替换；失败时继续使用原材质。
     * Removed parameters are omitted; incompatible changed types fail without
     * modifying the original. Custom Material subclasses are rejected rather
     * than replaced by a base Material. This does not preload or publish the result.
     *
     * @param original material whose authored values are retained
     * @param definition freshly parsed saved definition
     * @param manager owning render manager with a current graphics context
     * @return a replacement with a fresh technique and unchanged instance values
     * @throws UnsupportedOperationException if original is a custom Material subclass
     */
    public static Material rebuildMaterial(Material original, MaterialDef definition,
            com.jme3.renderer.RenderManager manager) {
        if (original.getClass() != Material.class) {
            throw new UnsupportedOperationException("Live definition reload keeps custom Material classes unchanged: "
                    + original.getClass().getName());
        }
        Material replacement = new Material(definition);
        for (MatParam parameter : original.getParams()) {
            MatParam declared = definition.getMaterialParam(parameter.getName());
            if (declared == null) {
                // A deliberately deleted parameter no longer belongs to this definition.
                continue;
            }
            if (declared.getVarType() != parameter.getVarType()) {
                throw new IllegalArgumentException("Parameter type changed: " + parameter.getName());
            }
            replacement.setParam(parameter.getName(), parameter.getVarType(), parameter.getValue());
        }
        replacement.setName(original.getName());
        replacement.setKey(original.getKey());
        replacement.setTransparent(original.isTransparent());
        replacement.setOpaqueMasked(original.getOpaqueMaskedOverride());
        replacement.setReceivesShadows(original.isReceivesShadows());
        replacement.getAdditionalRenderState().set(original.getAdditionalRenderState());
        String technique = original.getActiveTechnique() == null ? TechniqueDef.DEFAULT_TECHNIQUE_NAME
                : original.getActiveTechnique().getDef().getName();
        if (!definition.getTechniqueDefsNames().contains(technique)) {
            technique = TechniqueDef.DEFAULT_TECHNIQUE_NAME;
        }
        replacement.selectTechnique(technique, manager);
        return replacement;
    }

    private static void failed(String path, Exception failure) {
        LOG.log(Level.WARNING, "Saved definition could not update the scene; keeping its previous materials: " + path,
                failure);
        EventQueue.invokeLater(() -> StatusDisplayer.getDefault().setStatusText(
                "Material update failed; the scene keeps its last valid shader: " + path));
    }
}
