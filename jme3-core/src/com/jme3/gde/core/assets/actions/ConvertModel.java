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
package com.jme3.gde.core.assets.actions;

import com.jme3.gde.core.assets.BinaryModelDataObject;
import com.jme3.gde.core.assets.ModelConversionAnalysis;
import com.jme3.gde.core.assets.ModelConversionOptions;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.assets.SpatialAssetDataObject;
import com.jme3.gde.core.util.notify.MessageUtil;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.progress.ProgressHandle;

/**
 * Imports each source on a worker, then shows its detected conversion defaults on
 * EDT. A normal confirmation applies to the current model; Apply to Same Type
 * reuses the settings for the rest of the current project selection. Cancel stops the batch;
 * already completed conversions remain saved. Inspection never bakes or exports.
 * <pre>
 * 第一步：选择一个或多个 GLTF/GLB 等源文件，执行 Convert to J3O。
 * 第二步：后台加载后逐个显示检测结果；动画模型默认关闭 SDF 和表面属性烘焙。
 * 第三步：选 Apply to Same Type 可让本次所选的同项目模型复用配置。
 * 第四步：取消停止后续转换，已完成的文件保留。
 * </pre>
 */
public final class ConvertModel implements ActionListener {
    protected static final Logger logger = Logger.getLogger(ConvertModel.class.getName());
    private final List<SpatialAssetDataObject> context;

    public ConvertModel(List<SpatialAssetDataObject> context) {
        this.context = List.copyOf(context);
    }

    @Override
    public void actionPerformed(ActionEvent ev) {
        for (SpatialAssetDataObject source : context) {
            if (!(source instanceof BinaryModelDataObject)
                    && source.getPrimaryFile().getParent().getFileObject(source.getPrimaryFile().getName(), "j3o") != null) {
                Object answer = org.openide.DialogDisplayer.getDefault().notify(new org.openide.NotifyDescriptor.Confirmation(
                        "Replace existing " + source.getPrimaryFile().getName() + ".j3o?", org.openide.NotifyDescriptor.YES_NO_OPTION));
                if (answer != org.openide.NotifyDescriptor.YES_OPTION) {
                    return;
                }
            }
        }
        Runnable run = new Runnable() {
            @Override
            public void run() {
                ProgressHandle progressHandle = ProgressHandle.createHandle("Converting Model");
                progressHandle.start();
                Map<ProjectAssetManager, Integer> remaining = new HashMap<>();
                Map<ProjectAssetManager, ModelConversionOptions> batchOptions = new HashMap<>();
                for (SpatialAssetDataObject source : context) {
                    if (!(source instanceof BinaryModelDataObject)) {
                        remaining.merge(source.getLookup().lookup(ProjectAssetManager.class), 1, Integer::sum);
                    }
                }
                for (SpatialAssetDataObject spatialAssetDataObject : context) {
                    if (!(spatialAssetDataObject instanceof BinaryModelDataObject)) {
                        try {
                            ProjectAssetManager assets = spatialAssetDataObject.getLookup().lookup(ProjectAssetManager.class);
                            boolean hasMore = remaining.merge(assets, -1, Integer::sum) > 0;
                            progressHandle.progress("Inspecting " + spatialAssetDataObject.getName());
                            var model = spatialAssetDataObject.loadAsset();
                            // loadAsset reports the original loader failure and returns null.
                            // Do not obscure that diagnostic with a second analysis exception.
                            if (model == null) {
                                logger.log(Level.WARNING, "Skipping conversion after load failure: {0}",
                                        spatialAssetDataObject.getPrimaryFile().getPath());
                                continue;
                            }
                            ModelConversionOptions options = batchOptions.get(assets);
                            if (options == null) {
                                var analysis = ModelConversionAnalysis.inspect(model);
                                var answer = new java.util.concurrent.atomic.AtomicReference<ModelConversionOptions.BatchChoice>();
                                javax.swing.SwingUtilities.invokeAndWait(() -> answer.set(ModelConversionOptions.askForBatch(
                                        analysis, spatialAssetDataObject.getPrimaryFile().getNameExt(), null, assets, hasMore)));
                                ModelConversionOptions.BatchChoice choice = answer.get();
                                if (choice == null) {
                                    progressHandle.finish();
                                    return;
                                }
                                options = choice.options();
                                if (choice.applyToBatch()) {
                                    batchOptions.put(assets, options);
                                }
                            }
                            spatialAssetDataObject.saveAsset(options);
                            spatialAssetDataObject.closeAsset();
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            break;
                        } catch (Exception ex) {
                            //Exceptions.printStackTrace(ex); // does only print the stacktrace when launching the sdk in debug mode
                            //bad for user reports, so we use error() and loggers
                            MessageUtil.error("Unable to convert the model: " + ex.getMessage());
                            logger.log(Level.SEVERE, "An Exception has occured.", ex);
                        }
                    }
                }
                progressHandle.finish();
            }
        };
        new Thread(run).start();
    }
}
