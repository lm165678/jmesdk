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
package com.jme3.gde.materialdefinition;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.project.Project;
import org.netbeans.api.templates.CreateDescriptor;
import org.netbeans.api.templates.CreateFromTemplateHandler;
import org.openide.filesystems.FileObject;

/** Creates the visual PBR template and its portable fragment definition. */
public final class PbrShaderNodeTemplateHandler extends CreateFromTemplateHandler {

    @Override
    protected boolean accept(CreateDescriptor descriptor) {
        return true;
    }

    @Override
    protected List<FileObject> createFromTemplate(CreateDescriptor descriptor) throws IOException {
        Project project = FileOwnerQuery.getOwner(descriptor.getTarget());
        ProjectAssetManager manager = project == null ? null : project.getLookup().lookup(ProjectAssetManager.class);
        if (manager == null) {
            throw new IOException("Create a Shader Nodes material inside a jMonkeyEngine asset project");
        }
        String definition = BuiltinShaderNodeAssets.prepare(manager, manager.getAssetFolder(),
                BuiltinShaderNodeAssets.PBR_DEFINITION);
        String material = descriptor.getTemplate().asText(StandardCharsets.UTF_8.name())
                .replace(BuiltinShaderNodeAssets.PBR_DEFINITION, definition);
        String targetName = descriptor.getProposedName();
        if (descriptor.getTarget().getFileObject(targetName, "j3md") != null) {
            throw new IOException("Material already exists: " + targetName + ".j3md");
        }
        FileObject output = descriptor.getTarget().createData(targetName, "j3md");
        try (OutputStream stream = output.getOutputStream()) {
            stream.write(material.getBytes(StandardCharsets.UTF_8));
        } catch (IOException failure) {
            try {
                output.delete();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        return List.of(output);
    }
}
