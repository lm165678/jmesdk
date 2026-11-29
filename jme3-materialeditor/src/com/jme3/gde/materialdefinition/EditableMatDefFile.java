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
 */package com.jme3.gde.materialdefinition;

import com.jme3.asset.AssetKey;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.errorreport.ExceptionUtils;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.materialdefinition.fileStructure.MatDefBlock;
import com.jme3.gde.materialdefinition.fileStructure.MatDefParseException;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodesBlock;
import com.jme3.gde.materialdefinition.fileStructure.TechniqueBlock;
import com.jme3.gde.materialdefinition.fileStructure.UberStatement;
import com.jme3.gde.materialdefinition.fileStructure.leaves.DefinitionBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.LeafStatement;
import com.jme3.gde.materialdefinition.navigator.node.MatDefNode;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.material.Material;
import com.jme3.material.MaterialDef;
import com.jme3.material.TechniqueDef;
import com.jme3.material.plugins.J3MLoader;
import com.jme3.material.plugins.MatParseException;
import com.jme3.shader.Glsl100ShaderGenerator;
import com.jme3.shader.Glsl150ShaderGenerator;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderGenerator;
import com.jme3.util.blockparser.BlockLanguageParser;
import com.jme3.util.blockparser.Statement;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyledDocument;
import org.openide.DialogDisplayer;
import org.openide.awt.StatusDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.cookies.EditorCookie;
import org.openide.explorer.ExplorerManager;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.nodes.Node;
import org.openide.text.NbDocument;
import org.openide.util.Exceptions;
import org.openide.util.Lookup;
import org.openide.util.WeakListeners;

/**
 * This is the MatDef representation in the editor. It will update the file with
 * any changes.
 * 
 * @author Nehon
 */
public class EditableMatDefFile {

    private static final String BUILTIN_ROOT = "Common/MatDefs/ShaderNodes/";
    private static final Pattern BUILTIN_REFERENCE = Pattern.compile("//[^\\r\\n]*|\\bDefinition\\h*:\\h*[^\\s:;{}]+"
            + "\\h*:\\h*(" + BUILTIN_ROOT + "[^\\s:;{}]+\\.j3sn)(?=\\h*(?:[;}\\r\\n]|//|$))");

    private FileObject matDefFile;
    private final MatDefDataObject obj;
    private Material material;
    private MatDefBlock matDefStructure;
    private TechniqueBlock currentTechnique;
    private MaterialDef materialDef;
    private ProjectAssetManager assetManager;
    private ShaderGenerator glsl100;
    private ShaderGenerator glsl150;    
    private final static String GLSL100 = "GLSL100";    
    private Lookup lookup;
    private boolean loaded = false;
    private boolean dirty = false;
    private boolean applyingGraphEdit;
    private int graphEditDepth;
    private boolean graphChangePending;
    private boolean builtinCompatibilityChecked;
    private Exception rejectedGraphEdit;
    private Runnable graphRejectedHandler;
    private MatDefParseException parseError = null;
    private final MatStructChangeListener changeListener = new MatStructChangeListener(this);

    public EditableMatDefFile(Lookup lookup) {
        obj = lookup.lookup(MatDefDataObject.class);
        load(lookup);

    }

    /**
     * First visual open stages portable built-in definitions and repairs old raw
     * position assignments as normal undoable document edits.
     * 第一步：打开旧 J3MD 的 Shader Nodes 页面，预览使用修复后的依赖。
     * 第二步：保存材质定义，将项目内的 ShaderNodeBuiltins 一起发布。
     * 第三步：撤销编辑可恢复原引用。重载文档时保留撤销结果。
     * 旧图中将 vec3 inPosition 当成 vec4 的赋值会改为显式构造，
     * 原有转换节点保留；Global.position 的 vec4 契约不变。
     * Call on the EDT. Plain text and navigator loads leave legacy references alone.
     */
    public void loadForGraph(Lookup graphLookup) {
        boolean changed = false;
        if (!builtinCompatibilityChecked) {
            builtinCompatibilityChecked = true;
            try {
                changed = upgradeBuiltinReferences(graphLookup);
            } catch (IOException | BadLocationException | RuntimeException ex) {
                Logger.getLogger(EditableMatDefFile.class.getName()).log(Level.WARNING,
                        "Could not upgrade legacy built-in shader nodes", ex);
            }
            try {
                changed = upgradePositionMappings(graphLookup) || changed;
            } catch (IOException | BadLocationException | RuntimeException ex) {
                Logger.getLogger(EditableMatDefFile.class.getName()).log(Level.WARNING,
                        "Could not upgrade legacy vertex position mappings", ex);
            }
        }
        if (changed || !isLoaded()) {
            load(graphLookup);
        }
    }

    private boolean upgradePositionMappings(Lookup graphLookup) throws IOException, BadLocationException {
        ProjectAssetManager assets = graphLookup.lookup(ProjectAssetManager.class);
        EditorCookie editor = graphLookup.lookup(EditorCookie.class);
        FileObject source = obj.getPrimaryFile();
        FileObject assetRoot = assets == null ? null : assets.getAssetFolder();
        if (editor == null || assetRoot == null || !source.canWrite() || !assetRoot.canWrite()
                || !FileUtil.isParentOf(assetRoot, source)) {
            return false;
        }
        StyledDocument document = editor.openDocument();
        String original = document.getText(0, document.getLength());
        String updated = ShaderNodePositionMappings.repair(original, assets);
        if (updated.equals(original)) {
            return false;
        }
        AssetKey<MaterialDef> key = new AssetKey<>(assets.getRelativeAssetPath(source.getPath()));
        new J3MLoader().loadMaterialDef(parseText(updated), assets, key);
        applyingGraphEdit = true;
        try {
            replaceDocument(document, updated);
        } finally {
            applyingGraphEdit = false;
        }
        dirty = true;
        return true;
    }

    private boolean upgradeBuiltinReferences(Lookup graphLookup) throws IOException, BadLocationException {
        ProjectAssetManager assets = graphLookup.lookup(ProjectAssetManager.class);
        EditorCookie editor = graphLookup.lookup(EditorCookie.class);
        FileObject source = obj.getPrimaryFile();
        if (assets == null || editor == null || !source.canWrite()) {
            return false;
        }
        FileObject assetRoot = assets.getAssetFolder();
        if (assetRoot == null || !assetRoot.canWrite() || !FileUtil.isParentOf(assetRoot, source)) {
            return false;
        }
        StyledDocument document = editor.openDocument();
        String original = document.getText(0, document.getLength());
        if (BUILTIN_REFERENCE.matcher(original).results().noneMatch(match -> match.group(1) != null)) {
            return false;
        }
        MatDefBlock graph = new MatDefBlock(parseText(original).getFirst());
        Map<String, String> aliases = new HashMap<>();
        for (TechniqueBlock technique : graph.getTechniques()) {
            for (Statement block : technique.getContents()) {
                if (!(block instanceof ShaderNodesBlock stage)) {
                    continue;
                }
                for (ShaderNodeBlock node : stage.getShaderNodes()) {
                    DefinitionBlock definition = node.getDefinition();
                    String path = definition == null ? null : definition.getPath();
                    // Skinning uses a different matrix input contract in its portable definition.
                    if (path == null || !path.startsWith(BUILTIN_ROOT) || aliases.containsKey(path)
                            || assetRoot.getFileObject(path) != null
                            || path.equals(BUILTIN_ROOT + "HardwareSkinning/HardwareSkinning.j3sn")) {
                        continue;
                    }
                    aliases.put(path, BuiltinShaderNodeAssets.prepare(assets, assetRoot, path));
                }
            }
        }
        String updated = replaceBuiltinReferences(original, aliases);
        if (updated.equals(original)) {
            return false;
        }
        AssetKey<MaterialDef> key = new AssetKey<>(assets.getRelativeAssetPath(source.getPath()));
        new J3MLoader().loadMaterialDef(parseText(updated), assets, key);
        applyingGraphEdit = true;
        try {
            replaceDocument(document, updated);
        } finally {
            applyingGraphEdit = false;
        }
        dirty = true;
        StatusDisplayer.getDefault().setStatusText("Compatible shader-node references are ready to save.");
        return true;
    }

    private static String replaceBuiltinReferences(String original, Map<String, String> aliases) {
        Matcher matcher = BUILTIN_REFERENCE.matcher(original);
        StringBuilder updated = new StringBuilder(original.length());
        int offset = 0;
        while (matcher.find()) {
            String path = matcher.group(1);
            String alias = aliases.get(path);
            if (alias != null && !alias.equals(path)) {
                updated.append(original, offset, matcher.start(1)).append(alias);
                offset = matcher.end(1);
            }
        }
        return updated.append(original, offset, original.length()).toString();
    }

    private static List<Statement> parseText(String text) throws IOException {
        return BlockLanguageParser.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    public final void load(Lookup lookup) {
        String selectedTechnique = currentTechnique == null ? null : currentTechnique.getName();
        currentTechnique = null;
        loaded = false;
        parseError = null;
        this.matDefFile = obj.getPrimaryFile();
        this.assetManager = lookup.lookup(ProjectAssetManager.class);
        this.glsl100 = new Glsl100ShaderGenerator(assetManager);
        this.glsl150 = new Glsl150ShaderGenerator(assetManager);
        this.lookup = lookup;

        if (matDefStructure != null) {
            obj.getLookupContents().remove(matDefStructure);
            matDefStructure = null;
        }
        if (materialDef != null) {
            obj.getLookupContents().remove(materialDef);
            materialDef = null;
        }
        if (material != null) {
            obj.getLookupContents().remove(material);
            matToRemove = material;
            material = null;
        }
        boolean matParseError = false;
        EditorCookie cookie = lookup.lookup(EditorCookie.class);
        StyledDocument document = cookie == null ? null : cookie.getDocument();
        try (InputStream in = document == null ? matDefFile.getInputStream()
                : new ByteArrayInputStream(document.getText(0, document.getLength()).getBytes(StandardCharsets.UTF_8))) {
            List<Statement> statements = BlockLanguageParser.parse(in);
            matDefStructure = new MatDefBlock(statements.get(0));
            if (assetManager != null) {
                String name = assetManager.getRelativeAssetPath(matDefFile.getPath());
                AssetKey<MaterialDef> key = new AssetKey<>(name);
                if (document == null) {
                    assetManager.deleteFromCache(key);
                    materialDef = assetManager.loadAsset(key);
                } else {
                    materialDef = new J3MLoader().loadMaterialDef(statements, assetManager, key);
                }
            }
        } catch (MatDefParseException ex) {
            // The SDK's own parser hit a statement it cannot make sense of.
            // Keep whatever was parsed so far and notify the user with a
            // specific message instead of showing the exception report.
            parseError = ex;
            Logger.getLogger(EditableMatDefFile.class.getName()).log(Level.WARNING, ex.getMessage());
            notifyParseError(ex);
        } catch (Exception ex) {
            Throwable t = ex.getCause();

            while (t != null) {
                if (t instanceof MatParseException) {
                    Logger.getLogger(EditableMatDefFile.class.getName()).log(Level.SEVERE, t.getMessage());
                    matParseError = true;
                }
                t = t.getCause();
            }
            if (matParseError) {
                // Show an Exception if it's already in the console?
                ExceptionUtils.caughtException(ex, "This means the related "
                        + "j3md file contained a syntax error of some sort. "
                        + "It has also been logged into the Console.", false);
            } else {
                ExceptionUtils.caughtException(ex, "This means that there was "
                        + "an unexpected exception when parsing the j3md. "
                        + "If this was due to you opening a j3md from a jar "
                        + "(org.openide.filesystems.FSException) then don't "
                        + "report it to us, if it differs, do so!", true);
            }
        }
        if ((materialDef != null || parseError != null) && !matParseError) {
            if (matDefStructure != null && !matDefStructure.getTechniques().isEmpty()) {
                List<TechniqueBlock> techniques = matDefStructure.getTechniques();
                currentTechnique = techniques.stream()
                        .filter(technique -> technique.getName().equals(selectedTechnique))
                        .findFirst().orElse(techniques.get(0));
                registerListener(matDefStructure);

                obj.getLookupContents().add(matDefStructure);
            }
            if (materialDef != null) {
                updateLookupWithMaterialData(obj);
            }
            loaded = true;
        }
    }

    /**
     * @return the parse error encountered while loading the j3md, or null if
     * the file parsed cleanly (or was not loaded yet).
     */
    public MatDefParseException getParseError() {
        return parseError;
    }

    private void notifyParseError(MatDefParseException ex) {
        String fileName = matDefFile != null ? matDefFile.getNameExt() : "material definition";
        StringBuilder msg = new StringBuilder();
        msg.append("Could not fully parse ").append(fileName).append(": ").append(ex.getMessage());
        msg.append("\n\nThe visual editor may be incomplete or broken. ");
        msg.append("Please fix the file in the text editor.");
        DialogDisplayer.getDefault().notifyLater(
                new NotifyDescriptor.Message(msg.toString(), NotifyDescriptor.WARNING_MESSAGE));
    }

    void registerListener(Statement sta) {
        if (sta instanceof UberStatement) {
            ((UberStatement) sta).addPropertyChangeListener(WeakListeners.propertyChange(changeListener, ((UberStatement) sta)));
        } else if (sta instanceof LeafStatement) {
            ((LeafStatement) sta).addPropertyChangeListener(WeakListeners.propertyChange(changeListener, ((LeafStatement) sta)));
        }
        if (sta.getContents() != null) {
            for (Statement statement : sta.getContents()) {
                registerListener(statement);
            }
        }
    }

    public void buildOverview(ExplorerManager mgr) {
        if (materialDef != null) {
            mgr.setRootContext(new MatDefNode(lookup));

        } else {
            mgr.setRootContext(Node.EMPTY);
        }
    }

    public String getShaderCode(String version, Shader.ShaderType type) {
        try {
            material.selectTechnique(currentTechnique.getName(), SceneApplication.getApplication().getRenderManager());
            Shader s;
            StringBuilder sb = new StringBuilder();
            TechniqueDef def = material.getActiveTechnique().getDef();
            sb.append(def.getShaderPrologue());
            material.getActiveTechnique().getDynamicDefines().generateSource(sb, Arrays.asList(def.getDefineNames()), Arrays.asList(def.getDefineTypes()));
            
            if (version.equals(GLSL100)) {
                glsl100.initialize(material.getActiveTechnique().getDef());
                s = glsl100.generateShader(sb.toString());
            } else {
                glsl150.initialize(material.getActiveTechnique().getDef());
                s = glsl150.generateShader(sb.toString());
            }
            for (Shader.ShaderSource source : s.getSources()) {
                if (source.getType() == type) {
                    return source.getSource();
                }
            }
            return "";
        } catch (Exception e) {
            Exceptions.printStackTrace(e);
            return "Error generating shader: " + e.getMessage();
        }
    }

    public TechniqueBlock getCurrentTechnique() {
        return currentTechnique;
    }
    
    public void setCurrentTechnique(TechniqueBlock tech){
        this.currentTechnique = tech;
    }

    public MatDefBlock getMatDefStructure() {
        return matDefStructure;
    }
    
    private void updateLookupWithMaterialData(MatDefDataObject obj) {
        obj.getLookupContents().add(materialDef);
        material = new Material(materialDef);

        try {
            //material.selectTechnique("Default", SceneApplication.getApplication().getRenderManager());
            if (matToRemove != null) {
                obj.getLookupContents().remove(matToRemove);
                matToRemove = null;
            }
            obj.getLookupContents().add(material);
        } catch (Exception e) {
            Logger.getLogger(EditableMatDefFile.class.getName()).log(Level.WARNING, "Error making material {0}", e.getMessage());
            material = matToRemove;
        }
    }

    public boolean isLoaded() {
        return loaded;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void setDirty(boolean dirty) {
        this.dirty = dirty;
    }

    public void setLoaded(boolean loaded) {
        this.loaded = loaded;
    }

    Material matToRemove;

    public boolean isApplyingGraphEdit() {
        return applyingGraphEdit;
    }

    public void setGraphRejectedHandler(Runnable handler) {
        graphRejectedHandler = handler;
    }

    /** Batches structural edits before validating and publishing a single document update. */
    public void runGraphEdit(Runnable mutation) {
        graphEditDepth++;
        boolean success = false;
        try {
            mutation.run();
            success = true;
        } finally {
            graphEditDepth--;
            if (graphEditDepth == 0) {
                boolean changed = graphChangePending;
                graphChangePending = false;
                if (success && changed) {
                    applyChange();
                    if (rejectedGraphEdit != null) {
                        throw new IllegalArgumentException(rejectedGraphEdit.getMessage(), rejectedGraphEdit);
                    }
                }
            }
        }
    }

    protected void applyChange() {
        if (graphEditDepth > 0) {
            graphChangePending = true;
            return;
        }
        applyingGraphEdit = true;
        rejectedGraphEdit = null;
        try {
            if (parseError != null) {
                throw parseError;
            }
            String text = matDefStructure.toString();
            EditorCookie editor = lookup.lookup(EditorCookie.class);
            StyledDocument document = editor.openDocument();
            if (text.equals(document.getText(0, document.getLength()))) {
                return;
            }

            // Validate the same serialized order that the runtime loader will read from disk.
            List<Statement> statements = parseText(text);
            AssetKey<MaterialDef> key = new AssetKey<>(assetManager.getRelativeAssetPath(matDefFile.getPath()));
            MaterialDef updated = new J3MLoader().loadMaterialDef(statements, assetManager, key);
            replaceDocument(document, text);
            if (materialDef != null) {
                obj.getLookupContents().remove(materialDef);
            }
            matToRemove = material;
            materialDef = updated;
            updateLookupWithMaterialData(obj);
        } catch (IOException | BadLocationException | RuntimeException ex) {
            Logger.getLogger(EditableMatDefFile.class.getName()).log(Level.WARNING,
                    "Could not serialize the shader graph", ex);
            StatusDisplayer.getDefault().setStatusText("Shader graph change was rejected: " + ex.getMessage());
            rejectedGraphEdit = ex;
            SwingUtilities.invokeLater(() -> {
                if (rejectedGraphEdit == ex && graphRejectedHandler != null) {
                    // A later edit in the same event may already have repaired the transient graph.
                    graphRejectedHandler.run();
                }
            });
        } finally {
            applyingGraphEdit = false;
        }
    }

    private static void replaceDocument(StyledDocument document, String text) throws BadLocationException {
        BadLocationException[] failure = new BadLocationException[1];
        NbDocument.runAtomicAsUser(document, () -> {
            try {
                int previousLength = document.getLength();
                document.insertString(previousLength, text, SimpleAttributeSet.EMPTY);
                document.remove(0, previousLength);
            } catch (BadLocationException ex) {
                failure[0] = ex;
            }
        });
        if (failure[0] != null) {
            throw failure[0];
        }
    }

    public void cleanup(){
        if (matDefStructure != null) {
            obj.getLookupContents().remove(matDefStructure);
            matDefStructure = null;
        }
        if (materialDef != null) {
            obj.getLookupContents().remove(materialDef);
            materialDef = null;
        }
        if (material != null) {
            obj.getLookupContents().remove(material);
            matToRemove = material;
            material = null;
        }
        
        setCurrentTechnique(null);
        setLoaded(false);
        builtinCompatibilityChecked = false;
    }
    
}
