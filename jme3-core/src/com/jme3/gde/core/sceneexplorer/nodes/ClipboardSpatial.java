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
package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.scene.Spatial;
import java.awt.datatransfer.ClipboardOwner;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.openide.util.Exceptions;

/**
 * This class handles the clipboard management of Spatials
 * @author normenhansen
 */
public class ClipboardSpatial implements Transferable, ClipboardOwner {
    private final byte[] data;
    private java.lang.ref.WeakReference<Spatial> original;
    private Spatial cutSource;
    private com.jme3.gde.core.scene.SceneRequest sourceScene;

    /** Captures a deferred cut on the render thread; querying clipboard never detaches it. */
    public static ClipboardSpatial cut(Spatial source) {
        ClipboardSpatial result = new ClipboardSpatial(source);
        result.cutSource = source;
        result.sourceScene = SceneApplication.getApplication().getCurrentSceneRequest();
        return result;
    }

    Spatial cutSource() {
        return cutSource;
    }

    boolean cutBelongsToCurrentScene() {
        return sourceScene == SceneApplication.getApplication().getCurrentSceneRequest();
    }


    public ClipboardSpatial(Spatial spat) {
        original = new java.lang.ref.WeakReference<>(spat);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            BinaryExporter.getInstance().save(spat, out);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not copy model", ex);
        }
        data = out.toByteArray();
    }

    public ClipboardSpatial(byte[] spatial) {
        data = spatial;
    }

    /**
     * The live source, if still available in this process. This accessor never
     * deserializes, moves or copies the object. Consumers must verify ownership.
     * 第一步：在 SceneExplorer 拖动节点。第二步：在 Rig / IK 的 Node 输入框松开，
     * 只记录相对路径。外部剪贴板字节没有源节点，返回 null。
     * @return source spatial or null
     */
    public Spatial getOriginalSpatial() {
        return original == null ? null : original.get();
    }

    @Override
    public DataFlavor[] getTransferDataFlavors() {
        return new DataFlavor[]{new DataFlavor(Spatial.class, "Spatial")};
    }

    @Override
    public boolean isDataFlavorSupported(DataFlavor flavor) {
        return new DataFlavor(Spatial.class, "Spatial").equals(flavor);
    }

    @Override
    public Object getTransferData(DataFlavor flavor) throws
            UnsupportedFlavorException {
        if (!isDataFlavorSupported(flavor)) {
            return null;
//            throw new UnsupportedFlavorException(flavor);
        }
        return createSpatial();
    }

    @Override
    public void lostOwnership(java.awt.datatransfer.Clipboard clip,
            java.awt.datatransfer.Transferable tr) {}

    public Spatial createSpatial(){
        try {
            BinaryImporter importer = BinaryImporter.getInstance();
            //TODO: unsafe..
            importer.setAssetManager(SceneApplication.getApplication().getCurrentSceneRequest().getManager());
            Spatial copy = (Spatial) importer.load(data);
            com.jme3.gde.core.scene.SceneCopyIdentity.renew(copy);
            return copy;
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
        return null;
    }
}
