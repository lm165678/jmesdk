package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.properties.preview.TexturePreview;
import javax.swing.*;
import java.nio.file.*;
import org.openide.filesystems.LocalFileSystem;
import org.openide.modules.InstalledFileLocator;
import org.openide.util.lookup.*;
import java.io.File;
import java.util.Map;
import java.util.concurrent.*;
import com.jme3.app.SimpleApplication;
import com.jme3.texture.*;
import com.jme3.texture.image.ColorSpace;
import com.jme3.scene.*;
import com.jme3.scene.shape.Quad;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.system.*;

/**
 * Isolated CPU preview, cache/policy and native shader regression.
 * Arguments: assets root, writable scratch directory, installed SDK cluster.
 * Requires the Skin DDS fixtures and MatDefs/TestMatDef.j3md with repeated
 * ColorMap declarations. OpenGL 4.3 and task-owned native libraries are needed.
 * 第一步：指定只读项目资源及独立诊断目录。第二步：运行并检查各项 PASS 标记。
 * No project asset is written and no full SDK application is launched.
 */
public class TextureFastCheck extends SimpleApplication {
    static String root;
    static String cluster;
    static Path work;
    static CompletableFuture<Void> result=new CompletableFuture<>();
    public static class Services extends ProxyLookup {
        public Services() { super(Lookups.singleton(new InstalledFileLocator() {
            public File locate(String relative,String module,boolean localized) {
                File file=new File(cluster,relative);
                return file.exists()?file:null;
            }
        })); }
    }
    static void require(boolean value,String message) {if(!value)throw new AssertionError(message);}
    static JLabel image=new JLabel(), info=new JLabel();
    static TexturePreview preview;
    static void request(String name) throws Exception {
        SwingUtilities.invokeAndWait(()->preview.requestPreview(name,name,450,450,image,info));
    }
    static void await(String expected) throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        while(System.nanoTime()<until) {
            boolean[] ready={false};
            SwingUtilities.invokeAndWait(()->ready[0]=image.getIcon()!=null&&info.getText().contains(expected));
            if(ready[0])return;
            Thread.sleep(10);
        }
        throw new AssertionError("Preview timeout "+info.getText());
    }
    public static void main(String[] args)throws Exception {
        root=args[0];work=Path.of(args[1]);cluster=args[2];
        var declarations=new com.jme3.gde.materialdefinition.fileStructure.MatDefBlock(
                com.jme3.util.blockparser.BlockLanguageParser.parse(new java.io.ByteArrayInputStream(
                        "MaterialDef Shared {\nMaterialParameters {\n}\n}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8))).getFirst());
        declarations.addMatParam(new com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock("Texture2D","Shared",null,null));
        declarations.addMatParam(new com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock("Texture2D","Shared",null,null));
        require(declarations.getMatParams().size()==1,"Only one shared material parameter");
        try {
            declarations.addMatParam(new com.jme3.gde.materialdefinition.fileStructure.leaves.MatParamBlock("Float","Shared",null,null));
            throw new AssertionError("Conflicting parameter type accepted");
        } catch(IllegalArgumentException expected) { }
        System.setProperty("org.openide.util.Lookup",Services.class.getName());
        LocalFileSystem fs=new LocalFileSystem();fs.setRootDirectory(new File(root));
        ProjectAssetManager manager=new ProjectAssetManager(fs.getRoot());
        manager.registerLocator(root,FileLocator.class);
        SwingUtilities.invokeAndWait(()->preview=new TexturePreview(manager));
        require(com.jme3.gde.core.scene.SceneApplication.getExistingApplication()==null,"No renderer at construction");
        long start=System.nanoTime();request("Textures/Skin/SkinLut.dds");await("SkinLut.dds");
        System.out.println("LUT_COLD_MS="+(System.nanoTime()-start)/1e6);
        start=System.nanoTime();request("Textures/Skin/SkinLut.dds");await("SkinLut.dds");
        System.out.println("LUT_CACHED_MS="+(System.nanoTime()-start)/1e6);
        start=System.nanoTime();request("Textures/Skin/SkinNormals-diffuse.dds");await("SkinNormals-diffuse.dds");
        System.out.println("BC_TEXTURE_COLD_MS="+(System.nanoTime()-start)/1e6);
        request("Textures/Skin/SkinSurface-curvature.dds");request("Textures/Skin/SkinLut.dds");await("SkinLut.dds");
        SwingUtilities.invokeAndWait(()->{
            preview.requestPreview("Textures/Skin/SkinNormals-diffuse.dds","old",450,450,image,info);
            // Hold publication to force an already-decoded stale callback.
            try { Thread.sleep(100); } catch(InterruptedException error) { throw new RuntimeException(error); }
            preview.requestPreview("Textures/Skin/SkinLut.dds","SkinLut.dds",450,450,image,info);
        });
        await("SkinLut.dds");
        require(com.jme3.gde.core.scene.SceneApplication.getExistingApplication()==null,"CPU path must not initialize renderer");
        SwingUtilities.invokeAndWait(()->preview.cleanUp());
        System.out.println("CPU_TEXTURE_PREVIEW_LAST_SELECTION_AND_NO_RENDERER_PASS");
        Path scratch=Files.createTempDirectory(work,"png-");
        var colored=new java.awt.image.BufferedImage(8,8,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<8;y++)for(int x=0;x<8;x++)colored.setRGB(x,y,0xffff0000);
        javax.imageio.ImageIO.write(colored,"png",scratch.resolve("sample.png").toFile());
        LocalFileSystem pngFs=new LocalFileSystem();pngFs.setRootDirectory(scratch.toFile());
        ProjectAssetManager pngAssets=new ProjectAssetManager(pngFs.getRoot());
        SwingUtilities.invokeAndWait(()->preview=new TexturePreview(pngAssets));
        request("sample.png");await("sample.png");
        SwingUtilities.invokeAndWait(()->require(((java.awt.image.BufferedImage)((ImageIcon)image.getIcon()).getImage()).getRGB(0,0)==0xffff0000,"PNG red"));
        for(int y=0;y<8;y++)for(int x=0;x<8;x++)colored.setRGB(x,y,0xff0000ff);
        javax.imageio.ImageIO.write(colored,"png",scratch.resolve("sample.png").toFile());
        Files.setLastModifiedTime(scratch.resolve("sample.png"),java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()+2000));
        request("sample.png");await("sample.png");
        SwingUtilities.invokeAndWait(()->require(((java.awt.image.BufferedImage)((ImageIcon)image.getIcon()).getImage()).getRGB(0,0)==0xff0000ff,"Changed PNG invalidates cache"));
        new com.jme3.gde.texturetools.GeneratedTextures(scratch).ensurePortableBc3("sample.png",
                (original, output, levels)->Files.copy(Path.of(root,"Textures/Skin/SkinLut.dds"),output,StandardCopyOption.REPLACE_EXISTING));
        pngAssets.setUseGeneratedTextures(true);
        request("sample.png");await("sample.png");
        SwingUtilities.invokeAndWait(()->require(info.getText().contains("w : 256"),"Generated DDS selected"));
        pngAssets.setUseGeneratedTextures(false);
        request("sample.png");await("sample.png");
        SwingUtilities.invokeAndWait(()->require(info.getText().contains("w : 8"),"Source selected while generated disabled"));
        pngAssets.setUseGeneratedTextures(true);
        request("sample.png");await("sample.png");
        SwingUtilities.invokeAndWait(()->require(info.getText().contains("w : 256"),"Generated selection restored"));
        SwingUtilities.invokeAndWait(()->preview.cleanUp());
        require(com.jme3.gde.core.scene.SceneApplication.getExistingApplication()==null,"No renderer after PNG cache test");
        System.out.println("CPU_PNG_CACHE_INVALIDATION_PASS");
        System.out.println("CPU_GENERATED_TEXTURE_POLICY_TOGGLE_PASS");
        TextureFastCheck app=new TextureFastCheck();AppSettings settings=new AppSettings(true);
        settings.setRenderer(AppSettings.LWJGL_OPENGL43);settings.setAudioRenderer(null);settings.setResolution(8,8);
        app.setSettings(settings);app.setShowSettings(false);app.start(JmeContext.Type.OffscreenSurface);
        try {result.get(35,TimeUnit.SECONDS);} finally{app.stop(true);}
        System.out.println("TEXTURE_GRAPH_NATIVE_PASS");System.exit(0);
    }
    @Override public void simpleInitApp() {
        try {
            assetManager.registerLocator(root,FileLocator.class);
            String source=Files.readString(Path.of(root,"MatDefs/TestMatDef.j3md"));
            var oldGraph=new com.jme3.gde.materialdefinition.fileStructure.MatDefBlock(
                    com.jme3.util.blockparser.BlockLanguageParser.parse(new java.io.ByteArrayInputStream(source.getBytes(java.nio.charset.StandardCharsets.UTF_8))).getFirst());
            oldGraph.getMatParam("ColorMap").setDefaultValue("Textures/Skin/SkinLut.dds");
            var oldDefinition=new com.jme3.material.plugins.J3MLoader().loadMaterialDef(
                    com.jme3.util.blockparser.BlockLanguageParser.parse(new java.io.ByteArrayInputStream(oldGraph.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))),assetManager,new com.jme3.asset.AssetKey<>("MatDefs/TestMatDef.j3md"));
            var oldMaterial=new com.jme3.material.Material(oldDefinition);
            require(oldMaterial.getTextureParam("ColorMap")==null,"Baseline duplicate declaration must reproduce lost texture value");
            System.out.println("BASELINE_DUPLICATE_TEXTURE_VALUE_LOSS_REPRODUCED");
            var material=ShaderGraphPreviewMaterial.create(assetManager,"MatDefs/TestMatDef.j3md",source,
                    Map.of("ColorMap","Textures/Skin/SkinLut.dds"));
            var parameter=material.getTextureParam("ColorMap");
            require(parameter!=null&&parameter.getTextureValue()!=null,"Selected texture applied after repeated declarations");
            require(parameter.getTextureValue().getKey().getName().equals("Textures/Skin/SkinLut.dds"),"Selected texture key");
            require(((com.jme3.material.MatParamTexture)material.getMaterialDef().getMaterialParam("ColorMap")).getColorSpace()==ColorSpace.Linear,"Linear requirement");
            var options=ShaderGraphPreviewMaterial.create(assetManager,"MatDefs/TestMatDef.j3md",source,
                    Map.of("ColorMap","Flip Repeat \"Textures/Skin/SkinLut.dds\""));
            require(options.getTextureParam("ColorMap").getTextureValue().getWrap(Texture.WrapAxis.S)==Texture.WrapMode.Repeat,"Texture repeat preserved");
            require(((com.jme3.material.MatParamTexture)options.getMaterialDef().getMaterialParam("ColorMap")).getColorSpace()==ColorSpace.Linear,"Quoted linear requirement");
            Geometry quad=new Geometry("texture",new Quad(2,2));quad.setLocalTranslation(-1,-1,-1);quad.setMaterial(material);
            cam.setParallelProjection(true);cam.setFrustum(.1f,10,-1,1,1,-1);
            cam.setLocation(com.jme3.math.Vector3f.ZERO);
            cam.lookAtDirection(new com.jme3.math.Vector3f(0,0,-1),com.jme3.math.Vector3f.UNIT_Y);
            cam.update();quad.updateGeometricState();
            renderManager.setTimer(timer);
            var bindings=com.jme3.renderer.RenderManager.class.getDeclaredField("uniformBindingManager");
            bindings.setAccessible(true);
            ((com.jme3.shader.UniformBindingManager)bindings.get(renderManager)).newFrame();
            FrameBuffer target=new FrameBuffer(8,8,1);target.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(new Texture2D(8,8,Image.Format.RGBA32F)));
            renderer.setFrameBuffer(target);renderer.clearBuffers(true,true,true);renderManager.setCamera(cam,false);renderer.setViewPort(0,0,8,8);renderManager.renderGeometry(quad);
            var pixels=com.jme3.util.BufferUtils.createByteBuffer(8*8*16);renderer.readFrameBufferWithFormat(target,pixels,Image.Format.RGBA32F);
            float min=Float.POSITIVE_INFINITY,max=0;
            for(int pixel=0;pixel<64;pixel++){float value=pixels.getFloat(pixel*16);require(Float.isFinite(value),"Finite pixel");min=Math.min(min,value);max=Math.max(max,value);}
            System.out.println("LUT_GPU_RED_RANGE="+min+".."+max);require(max-min>.1f,"LUT output must not be fallback white");
            renderer.setFrameBuffer(null);renderer.deleteFrameBuffer(target);result.complete(null);
        }catch(Throwable failure){result.completeExceptionally(failure);}
    }
}
