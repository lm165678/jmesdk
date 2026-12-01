/*
 *  Copyright (c) 2009-2022 jMonkeyEngine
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
package com.jme3.gde.materialdefinition.editor.previews;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.materials.MaterialProperty;
import com.jme3.gde.materials.multiview.widgets.TexturePanelSquare;
import com.jme3.shader.ShaderNodeVariable;

/**
 * Edits the Texture2D default shared by every reference to this parameter.
 *
 * <p>第一步：在节点上选择或拖入纹理，并设置 flip / repeat。
 * 第二步：保存 J3MD。新建材质实例会取保存的默认值；清除纹理可移除此声明的默认值。</p>
 *
 * @author rickard
 */
public class TexturePreview extends BasePreview {

    private final TexturePanelSquare texturePanel;

    public TexturePreview(ShaderNodeVariable output, ProjectAssetManager assets) {
        super(output);
        String texture = output.getDefaultValue();
        texturePanel = new TexturePanelSquare(assets);
        MaterialProperty property = new MaterialProperty(output.getType(), output.getName(), texture != null ? texture : "");
        texturePanel.setProperty(property);
        texturePanel.registerChangeListener(this);
        add(texturePanel);
        setSize(texturePanel.getPreferredSize());
    }

    @Override
    protected void onDefaultValueChanged(String value) {
        firePropertyChange(MATERIAL_DEFAULT, currentValue(), value);
    }

    @Override
    public void cleanup() {
        texturePanel.cleanUp();
    }

}
