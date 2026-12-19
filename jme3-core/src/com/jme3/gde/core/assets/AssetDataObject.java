/*
 *  Copyright (c) 2009-2010 jMonkeyEngine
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
package com.jme3.gde.core.assets;

import com.jme3.asset.AssetEventListener;
import com.jme3.asset.AssetKey;
import com.jme3.export.Savable;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.gde.core.icons.IconList;
import com.jme3.gde.core.scene.SceneApplication;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.apache.commons.beanutils.BeanUtils;
import org.netbeans.api.progress.ProgressHandle;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectManager;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.cookies.SaveCookie;
import org.openide.filesystems.FileLock;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataNode;
import org.openide.loaders.DataObjectExistsException;
import org.openide.loaders.MultiDataObject;
import org.openide.loaders.MultiFileLoader;
import org.openide.nodes.Children;
import org.openide.nodes.Node;
import org.openide.util.Exceptions;
import org.openide.util.Lookup;
import org.openide.util.lookup.AbstractLookup;
import org.openide.util.lookup.InstanceContent;
import org.openide.util.lookup.ProxyLookup;

/**
 *
 * @author normenhansen
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public class AssetDataObject extends MultiDataObject {

    protected static final Logger logger = Logger.getLogger(AssetDataObject.class.getName());
    protected final InstanceContent lookupContents = new InstanceContent();
    protected final AbstractLookup contentLookup;
    protected final Lookup lookup;
    protected final AssetData assetData;
    protected final ProjectAssetManager assetManager;
    protected final AssetListListener listListener;
    protected final List<FileObject> assetList = new LinkedList<FileObject>();
    protected final List<AssetKey> assetKeyList = new LinkedList<AssetKey>();
    protected final List<AssetKey> failedList = new LinkedList<AssetKey>();
    private final ThreadLocal<ProgressHandle> queuedSaveProgress = new ThreadLocal<>();
    private long modificationRevision;
    protected SaveCookie saveCookie = new SaveCookie() {
        public void save() throws IOException {
            if (WorldEditorSupport.isWorld(AssetDataObject.this)) {
                ProgressHandle progress = ProgressHandle.createHandle(WorldEditorMessages.text("save"));
                progress.start();
                WorldEditorSupport.save(AssetDataObject.this).whenComplete((value, failure) -> {
                    progress.finish();
                    if (failure != null) {
                        WorldEditorSupport.error(failure);
                    }
                });
                return;
            }
            ProgressHandle progress = ProgressHandle.createHandle("Saving " + getPrimaryFile().getNameExt());
            progress.start();
            progress.progress("Waiting for scene thread");
            try {
                SceneApplication.getApplication().enqueue(new Callable() {
                    public Object call() throws Exception {
                        // Keep one handle visible even when an earlier render task is busy.
                        queuedSaveProgress.set(progress);
                        try {
                            progress.progress("Preparing scene");
                            SceneApplication.getApplication().flushEditorCollision();
                            SceneApplication.getApplication().saveEditorDisplayOutput(AssetDataObject.this);
                            saveAsset();
                        } catch (IOException failure) {
                            logger.log(Level.WARNING, "Could not save " + getPrimaryFile().getNameExt(), failure);
                            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                                    failure.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
                        } finally {
                            queuedSaveProgress.remove();
                            progress.finish();
                        }
                        return null;
                    }
                });
            } catch (RuntimeException failure) {
                progress.finish();
                throw failure;
            }
        }
    };
    protected DataNode dataNode;
    protected AssetKey assetKey;
    protected Savable savable;
    protected String saveExtension;

    public AssetDataObject(FileObject pf, MultiFileLoader loader) throws DataObjectExistsException, IOException {
        super(pf, loader);
        contentLookup = new AbstractLookup(lookupContents);
        assetData = new AssetData(this);
        lookupContents.add(assetData);
        lookup = new ProxyLookup(getCookieSet().getLookup(), contentLookup);
        listListener = new AssetListListener(this, assetList, assetKeyList, failedList);
        assetManager = findAssetManager();
        //assign savecookie (same as method)
        setSaveCookie(saveCookie);
    }

    private ProjectAssetManager findAssetManager() {
        FileObject file = getPrimaryFile();
        ProjectManager pm = ProjectManager.getDefault();
        while (file != null) {
            if (file.isFolder() && pm.isProject(file)) {
                try {
                    Project project = ProjectManager.getDefault().findProject(file);
                    if (project != null) {
                        ProjectAssetManager mgr = project.getLookup().lookup(ProjectAssetManager.class);
                        if (mgr != null) {
                            getLookupContents().add(mgr);
                            return mgr;
                        }
                    }
                } catch (IOException ex) {
                } catch (IllegalArgumentException ex) {
                }
            }
            file = file.getParent();
        }
        return null;
    }

    @Override
    protected Node createNodeDelegate() {
        AssetDataNode node = new AssetDataNode(this, Children.LEAF, new ProxyLookup(getCookieSet().getLookup(), contentLookup));
        node.setIconBaseWithExtension(IconList.CARDBOARD_BOX_CLOSED);
        return node;
    }

    @Override
    public synchronized void setModified(boolean modif) {
        if (modif) {
            modificationRevision++;
        }
        super.setModified(modif);
        if (modif && saveCookie != null) {
            getCookieSet().assign(SaveCookie.class, saveCookie);
        } else {
            getCookieSet().assign(SaveCookie.class);
        }
    }

    /**
     * Monotonic editor edit marker, including repeated setModified(true) calls.
     * Used by asynchronous world snapshots to keep edits made during IO dirty.
     * 第一步：场景线程捕获此版本；第二步：工作线程写快照；第三步：调用
     * markSavedRevision，只有仍是同一版本才清除 dirty。No IO or scene mutation.
     * @return current modification revision
     */
    public synchronized long getModificationRevision() {
        return modificationRevision;
    }

    /** Clears dirty only for the exact revision that completed saving. */
    public synchronized void markSavedRevision(long revision) {
        if (modificationRevision == revision) {
            setModified(false);
        }
    }

    @Override
    public Lookup getLookup() {
        return lookup;
    }

    public InstanceContent getLookupContents() {
        return lookupContents;
    }

    public synchronized void setSaveCookie(SaveCookie cookie) {
        this.saveCookie = cookie;
        getCookieSet().assign(SaveCookie.class, saveCookie);
        if (!WorldEditorSupport.isWorld(this)) {
            setModified(false);
        }
    }

    /**
     * Loads the asset from the DataObject via the ProjectAssetManager in the
     * lookup. Returns the currently loaded asset when it has been loaded
     * already, close the asset using closeAsset().
     *
     * @return
     */
    public synchronized Savable loadAsset() {
        if (savable != null) {
            return savable;
        }
        if (!WorldAssetGuard.allowExternalOpen(getPrimaryFile())) {
            return null;
        }
        ProjectAssetManager mgr = getLookup().lookup(ProjectAssetManager.class);
        if (mgr == null) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message("File is not part of a project!\nCannot load without ProjectAssetManager."));
            return null;
        }
        //make sure its actually closed and all data gets reloaded
        closeAsset();
        FileLock lock = null;
        try {
            lock = getPrimaryFile().lock();
            listListener.start();
            Savable spatial = WorldAssetGuard.isWorldEntry(getPrimaryFile())
                    ? com.jme3.scene.world.WorldNode.load(mgr, getAssetKey().getName())
                    : (Savable) mgr.loadAsset(getAssetKey());
            listListener.stop();
            lock.releaseLock();
            savable = spatial;
            logger.log(Level.INFO, "Loaded asset {0}", getName());
        } catch (Exception ex) {
            Exceptions.printStackTrace(ex);
        } finally {
            if (lock != null) {
                lock.releaseLock();
            }
        }
        return savable;
    }

    /**
     * Saves this asset, when a saveExtension is set, saves it as a brother file
     * with that extension.
     *
     * @throws IOException When we cannot write to the file for unknown reasons
     */
    private ModelConversionOptions conversionOptions = ModelConversionOptions.defaults();

    /**
     * Saves with per-call source conversion options. Run on a worker thread:
     * surface capture marshals to the render thread. Existing save callers keep
     * all defaults; ordinary J3O saves ignore generation options.
     * Source conversion also generates/revalidates referenced PNG/JPEG PC DDS
     * variants before opening the J3O output. Material keys remain logical.
     * Supported GLB/glTF stream textures are first extracted to content-hashed
     * PNG files in the source model's ".textures" directory, so their J3O keys
     * remain reloadable instead of pointing at nonexistent imageN.png files.
     * <pre>
     * 第一步：工作线程 loadAsset()，用 ModelConversionAnalysis.inspect(model) 检查动画与蒙皮。
     * 第二步：在 EDT 调用 ModelConversionOptions.ask(analysis, name)，取消则返回。
     * 第三步：回到工作线程调用 saveAsset(options)。
     * 第四步：外部纹理在原位置生成 DDS；支持的内嵌纹理先解到 模型名.textures。
     * 第五步：打开同目录生成的 J3O；内嵌纹理保存稳定路径，本次选项不影响普通保存。
     * </pre>
     */
    public synchronized void saveAsset(ModelConversionOptions options) throws IOException {
        ModelConversionOptions previous = conversionOptions;
        conversionOptions = java.util.Objects.requireNonNull(options);
        try {
            saveAsset();
        } finally {
            conversionOptions = previous;
        }
    }

    public synchronized void saveAsset() throws IOException {
        if (WorldEditorSupport.isWorld(this)) {
            WorldEditorSupport.save(this).whenComplete((value, failure) -> {
                if (failure != null) {
                    WorldEditorSupport.error(failure);
                }
            });
            return;
        }
        if (savable == null) {
            logger.log(Level.WARNING, "Trying to write asset failed, asset data null!\nImport failed?");
            return;
        }
        SceneApplication.prepareSceneForSave(this);
        if (this instanceof BinaryModelDataObject binary && this.savable instanceof com.jme3.scene.Spatial model
                && org.openide.filesystems.FileUtil.toFile(getPrimaryFile()) != null) {
            AnimationEditorSupport.saveSnapshot(binary, model, queuedSaveProgress.get());
            return;
        }
        final Savable savable;
        boolean converting = false;
        if (this instanceof SpatialAssetDataObject && "j3o".equalsIgnoreCase(saveExtension)
                && !"j3o".equalsIgnoreCase(getPrimaryFile().getExt())
                && this.savable instanceof com.jme3.scene.Spatial model) {
            // Prepare conversion before opening the destination, which would truncate it.
            ProjectAssetManager assets = getLookup().lookup(ProjectAssetManager.class);
            savable = ModelConversionPreparation.prepareForExport(model, conversionOptions, assets, assets, getPrimaryFile());
            converting = true;
        } else {
            savable = this.savable;
        }
        ProgressHandle progressHandle = queuedSaveProgress.get();
        boolean ownsProgress = progressHandle == null;
        if (ownsProgress) {
            progressHandle = ProgressHandle.createHandle("Saving File..");
            progressHandle.start();
        }
        progressHandle.progress("Writing asset");
        BinaryExporter exp = BinaryExporter.getInstance();
//        FileLock lock = null;
        OutputStream out = null;
        try {
            if (converting) {
                saveConversion(savable);
            } else if (saveExtension == null) {
                out = getPrimaryFile().getOutputStream();
            } else {
                FileObject outFileObject = getPrimaryFile().getParent().getFileObject(getPrimaryFile().getName(), saveExtension);
                if (outFileObject == null) {
                    outFileObject = getPrimaryFile().getParent().createData(getPrimaryFile().getName(), saveExtension);
                }
                out = outFileObject.getOutputStream();
                outFileObject.getParent().refresh();
            }
            if (out != null) {
                try (BufferedOutputStream bout = new BufferedOutputStream(out)) {
                    exp.save(savable, bout);
                }
            }
        } finally {
//            if (lock != null) {
//                lock.releaseLock();
//            }
            if (out != null) {
                out.close();
            }

            if (ownsProgress) {
                progressHandle.finish();
            }
        }
        setModified(false);
        logger.log(Level.INFO, "File {0} saved successfully", getPrimaryFile().getNameExt());
    }

    /**
     * Complete serialization before touching the target. Local files use a sibling
     * atomic move where available. NetBeans virtual files use a non-atomic stream
     * after staging. Local stream replacement retains a backup on restore failure.
     */
    private void saveConversion(Savable model) throws IOException {
        var folder = getPrimaryFile().getParent();
        var directory = org.openide.filesystems.FileUtil.toFile(folder);
        var staged = directory == null ? java.nio.file.Files.createTempFile("model-", ".tmp")
                : java.nio.file.Files.createTempFile(directory.toPath(), ".model-", ".tmp");
        try {
            new BinaryExporter().save(model, staged.toFile());
            var file = folder.getFileObject(getPrimaryFile().getName(), saveExtension);
            if (file == null) {
                file = folder.createData(getPrimaryFile().getName(), saveExtension);
            }
            try (var lock = file.lock()) {
                var local = org.openide.filesystems.FileUtil.toFile(file);
                if (local == null) {
                    try (var stream = file.getOutputStream(lock)) {
                        java.nio.file.Files.copy(staged, stream);
                    }
                } else {
                    AnimationEditorSupport.replaceStaged(file, lock, staged, local.toPath());
                }
            }
            file.refresh();
            folder.refresh();
        } finally {
            java.nio.file.Files.deleteIfExists(staged);
        }
    }

    @Override
    protected void handleDelete() throws IOException {
        WorldAssetDeletion.delete(this, () -> super.handleDelete());
    }

    /**
     * Closes this asset so that loadAsset will cause it to be loaded
     */
    public synchronized void closeAsset() {
        ProjectAssetManager mgr = getLookup().lookup(ProjectAssetManager.class);
        if (mgr != null && savable != null) {
            //delete referenced assets too
            for (Iterator<AssetKey> it = assetKeyList.iterator(); it.hasNext();) {
                AssetKey assetKey1 = it.next();
                logger.log(Level.INFO, "Removing asset {0}, from cache via main asset {1}.", new Object[]{assetKey1.getName(), getName()});
                if (assetKey1.getCacheType() != null) {
                    mgr.deleteFromCache(assetKey1);
                }
            }
            savable = null;
        } else if (mgr == null) {
            logger.log(Level.WARNING, "Closing asset {0} with no ProjectAssetManager assigned..?", getName());
        }
    }

    /**
     * Returns the AssetKey of this asset type. When extending AssetDataObject
     * or a subtype the class should override this so the key type and
     * properties can be recognized properly:
     * <pre>
     * public synchronized MyKeyType getAssetKey() {
     *     //return key if already set
     *     if(super.getAssetKey() instanceof MyKeyType){
     *         return (MyKeyType)assetKey;
     *     }
     *     //set own key type and return
     *     assetKey = new MyKeyType(super.getAssetKey().getName());
     *     return (MyKeyType)assetKey;
     * }
     * </pre>
     *
     * @return
     */
    public synchronized AssetKey<?> getAssetKey() {
        if (assetKey == null) {
            ProjectAssetManager mgr = getLookup().lookup(ProjectAssetManager.class);
            if (mgr == null) {
                return null;
            }
            String assetKey = mgr.getRelativeAssetPath(getPrimaryFile().getPath());
            if(assetKey != null && assetKey.equals(getPrimaryFile().getPath())){
                DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message("File is not in the assets folder!\nPut file in a place that can be\naccessed by the ProjectAssetManager."));
            }
            this.assetKey = new AssetKey<Object>(assetKey);
        }
        return assetKey;
    }

    /**
     * Applies the supplied keys data to the assets assetKey so it will be
     * loaded with these settings next time loadAsset is actually loading the
     * asset from the ProjectAssetManager.
     *
     * @param key
     */
    public synchronized void setAssetKeyData(AssetKey key) {
        try {
            BeanUtils.copyProperties(getAssetKey(), key);
        } catch (IllegalAccessException ex) {
            Exceptions.printStackTrace(ex);
        } catch (InvocationTargetException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    /**
     * Gets a list of FileObjects that represent all files that have been loaded
     * along this asset. This includes textures for models as well as materials
     * and other files.
     *
     * @return
     */
    public synchronized List<FileObject> getAssetList() {
        return new LinkedList<FileObject>(assetList);
    }

    /**
     * Gets a list of AssetKeys that represent all files that have been loaded
     * along this asset. This includes textures for models as well as materials
     * and other files.
     *
     * @return
     */
    public synchronized List<AssetKey> getAssetKeyList() {
        return new LinkedList<AssetKey>(assetKeyList);
    }

    /**
     * Gets a list of AssetKeys that represent all files that failed to load for
     * this asset. These were tried to be located but could not be found by the
     * import AssetManager.
     *
     * @return
     */
    public synchronized List<AssetKey> getFailedList() {
        return new LinkedList<AssetKey>(failedList);
    }

    protected static class AssetListListener implements AssetEventListener {

        private final AssetDataObject obj;
        private final List<FileObject> assetList;
        private final List<AssetKey> assetKeyList;
        private final List<AssetKey> failedList;
        private Thread loadingThread;

        public AssetListListener(AssetDataObject obj, List<FileObject> assetList, List<AssetKey> assetKeyList, List<AssetKey> failedList) {
            this.obj = obj;
            this.assetList = assetList;
            this.assetKeyList = assetKeyList;
            this.failedList = failedList;
        }

        @Override
        public void assetLoaded(AssetKey ak) {
        }

        @Override
        public void assetRequested(AssetKey ak) {
            ProjectAssetManager pm = obj.getLookup().lookup(ProjectAssetManager.class);
            if (pm == null || loadingThread != Thread.currentThread()) {
                return;
            }
            FileObject fObj = pm.getAssetFileObject(ak);
            if (fObj != null && !assetList.contains(fObj)) {
                assetList.add(fObj);
                assetKeyList.add(ak);
            }
        }

        @Override
        public void assetDependencyNotFound(AssetKey ak, AssetKey ak1) {
            ProjectAssetManager pm = obj.getLookup().lookup(ProjectAssetManager.class);
            if (pm == null || loadingThread != Thread.currentThread()) {
                return;
            }
            FileObject fObj = pm.getAssetFileObject(ak1);
            if (fObj != null && assetList.contains(fObj)) {
                assetList.remove(fObj);
                assetKeyList.remove(ak1);
            }
            if (!failedList.contains(ak1)) {
                failedList.add(ak1);
            }
        }

        public void start() {
            ProjectAssetManager pm = obj.getLookup().lookup(ProjectAssetManager.class);
            loadingThread = Thread.currentThread();
            assetList.clear();
            assetKeyList.clear();
            failedList.clear();
            if (pm == null) {
                return;
            }
            pm.addAssetEventListener(this);
        }

        public void stop() {
            ProjectAssetManager pm = obj.getLookup().lookup(ProjectAssetManager.class);
            if (pm == null) {
                return;
            }
            pm.removeAssetEventListener(this);
        }
    };
}
