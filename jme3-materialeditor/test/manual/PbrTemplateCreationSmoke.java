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
package com.jme3.gde.materialdefinition.tests;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.materialdefinition.PbrShaderNodeTemplateHandler;
import com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets;
import com.jme3.material.Material;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.project.Project;
import org.netbeans.api.templates.FileBuilder;
import org.netbeans.spi.project.FileOwnerQueryImplementation;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * Runs the registered PBR template handler via NetBeans FileBuilder in a
 * scratch project, then reloads the result through a clean asset manager.
 *
 * <p>Include the SDK module's compiled classes and resources, engine runtime
 * jars and NetBeans template/filesystem/project APIs on the classpath.</p>
 * <p>第一步：将第一个参数设为可写的诊断目录，第二个参数设为 SDK 模板 MatDef.j3md 的路径。</p>
 * <p>第二步：运行本类。测试会检查实际写出的 J3MD 引用可移植的 PBR 节点定义。</p>
 */
public final class PbrTemplateCreationSmoke {
    private static Project testProject;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.singleton(new FileOwnerQueryImplementation() {
                @Override public Project getOwner(URI uri) { return testProject; }
                @Override public Project getOwner(FileObject file) { return testProject; }
            }));
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        Path work = Files.createTempDirectory(Path.of(args[0]), "template-project");
        LocalFileSystem fileSystem = new LocalFileSystem();
        fileSystem.setRootDirectory(work.toFile());
        FileObject assetRoot = fileSystem.getRoot();
        FileObject destination = assetRoot.createFolder("Materials");
        ProjectAssetManager manager = new ProjectAssetManager(assetRoot);
        Project project = new Project() {
            @Override public FileObject getProjectDirectory() { return assetRoot; }
            @Override public Lookup getLookup() { return Lookups.singleton(manager); }
        };
        testProject = project;
        if (FileOwnerQuery.getOwner(destination) != project) {
            throw new AssertionError("Test project is not registered with FileOwnerQuery");
        }
        FileObject template = FileUtil.createMemoryFileSystem().getRoot().createData("MatDef.j3md");
        try (OutputStream output = template.getOutputStream()) {
            Files.copy(Path.of(args[1]), output);
        }
        template.setAttribute(FileBuilder.ATTR_TEMPLATE_HANDLER, new PbrShaderNodeTemplateHandler());
        List<FileObject> files = new FileBuilder(template, destination).name("TestPbr").build();
        if (files.size() != 1 || !files.getFirst().asText().contains("Shaders/ShaderNodeBuiltins/")
                || files.getFirst().asText().contains(BuiltinShaderNodeAssets.PBR_DEFINITION)) {
            throw new AssertionError("PBR material was not created with its portable definition");
        }
        DesktopAssetManager runtime = new DesktopAssetManager(true);
        runtime.registerLocator(work.toString(), FileLocator.class);
        Material material = new Material(runtime, "Materials/TestPbr.j3md");
        if (material.getParam("Roughness") == null) {
            throw new AssertionError("Created material cannot be loaded");
        }
        System.out.println("PBR_TEMPLATE_CREATE_FROM_TEMPLATE_PASS");
        System.exit(0);
    }
}
