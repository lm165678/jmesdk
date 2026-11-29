package com.jme3.gde.core.assets;

import com.jme3.gde.core.assets.actions.CreateMaterialInstanceAction;
import com.jme3.material.Material;
import com.jme3.material.MatParamTexture;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import java.awt.Dialog;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import javax.swing.Action;
import javax.swing.SwingUtilities;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Real J3MD/J3M load and safe publication checks without launching the SDK. */
public final class MaterialInstanceCreationSmoke {
    private static volatile String promptName;
    private static volatile boolean cancel;

    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(MaterialInstanceCreationSmoke.class.getClassLoader(), projects(),
                    (org.openide.util.ContextGlobalProvider) () -> org.openide.util.Lookup.EMPTY,
                    (org.netbeans.modules.progress.spi.RunOffEDTProvider) (task, text, canceled, wait, start, end) -> task.run(),
                    new DialogDisplayer() {
                @Override
                public Object notify(NotifyDescriptor descriptor) {
                    require(SwingUtilities.isEventDispatchThread(), "Prompt outside EDT");
                    if (!(descriptor instanceof NotifyDescriptor.InputLine input)) {
                        throw new AssertionError("Unexpected dialog: " + descriptor.getMessage());
                    }
                    input.setInputText(promptName);
                    return cancel ? NotifyDescriptor.CANCEL_OPTION : NotifyDescriptor.OK_OPTION;
                }

                @Override
                public Dialog createDialog(DialogDescriptor descriptor) {
                    throw new AssertionError("No native windows in this test");
                }
            }), Lookups.exclude(Lookups.metaInfServices(MaterialInstanceCreationSmoke.class.getClassLoader()),
                    org.openide.windows.WindowManager.class, org.netbeans.spi.project.FileOwnerQueryImplementation.class));
        }

        private static Object projects() {
            Class<?> type = org.netbeans.modules.project.uiapi.OpenProjectsTrampoline.class;
            return java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "getOpenProjectsAPI" -> new org.netbeans.api.project.Project[0];
                        case "openProjectsAPI" -> java.util.concurrent.CompletableFuture.completedFuture(
                                new org.netbeans.api.project.Project[0]);
                        default -> null;
                    });
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            Path root = Files.createTempDirectory(Path.of(args[0]), "material-instance-");
            LocalFileSystem fs = new LocalFileSystem();
            fs.setRootDirectory(root.toFile());
            ProjectAssetManager manager = new ProjectAssetManager(fs.getRoot());
            manager.unregisterLocator("/", com.jme3.asset.plugins.ClasspathLocator.class);
            manager.unregisterLocator("", RootLockingFileLocator.class);
            manager.registerLocator(root.toString(), RootLockingFileLocator.class);
            manager.registerLocator("/", com.jme3.asset.plugins.ClasspathLocator.class);
            Files.createDirectories(root.resolve("Materials"));
            Files.createDirectories(root.resolve("Textures"));
            ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), "png", root.resolve("Textures/pixel.png").toFile());
            ImageIO.write(new BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB), "png", root.resolve("Textures/other.png").toFile());
            String definition = """
                    MaterialDef CustomInstance {
                        MaterialParameters {
                            Float Amount : 0.25
                            Int Count : 3
                            Vector2 Offset : 1 2
                            Vector3 Direction : 0 1 0
                            Color Tint : 0.1 0.2 0.3 1
                            Boolean Enabled : true
                            Texture2D Map : Flip Repeat Textures/pixel.png
                        }
                        Technique {
                            VertexShader GLSL100: Common/MatDefs/Misc/Unshaded.vert
                            FragmentShader GLSL100: Common/MatDefs/Misc/Unshaded.frag
                            WorldParameters { WorldViewProjectionMatrix }
                        }
                    }
                    """;
            Files.writeString(root.resolve("Materials/Custom.j3md"), definition);
            fs.getRoot().refresh();
            FileObject def = fs.getRoot().getFileObject("Materials/Custom.j3md");
            FileObject defaults = MaterialInstances.create(manager, def, "Default instance.j3m");
            Material defaultMaterial = manager.loadMaterial("Materials/" + defaults.getNameExt());
            require(defaultMaterial.getMaterialDef().getAssetName().equals("Materials/Custom.j3md"), "Definition reference changed");
            require(defaultMaterial.getParam("Amount").getValue().equals(0.25f), "Float default missing");
            require(defaultMaterial.getParam("Count").getValue().equals(3), "Integer default missing");
            require(defaultMaterial.getParam("Enabled").getValue().equals(true), "Boolean default missing");
            require(defaultMaterial.getParam("Offset").getValue().equals(new Vector2f(1, 2)), "Vector2 default missing");
            require(defaultMaterial.getParam("Direction").getValue().equals(Vector3f.UNIT_Y), "Vector3 default missing");
            require(defaultMaterial.getParam("Tint").getValue().equals(new ColorRGBA(.1f, .2f, .3f, 1)), "Color default missing");
            require(((MatParamTexture) defaultMaterial.getParam("Map")).getTextureValue().getKey().getName().equals("Textures/pixel.png"),
                    "Default logical texture key missing");
            String snapshot = Files.readString(root.resolve("Materials/" + defaults.getNameExt()));
            require(snapshot.contains("Amount : 0.25") && snapshot.contains("Tint : 0.1 0.2 0.3 1.0")
                    && snapshot.contains("Textures/pixel.png"), "Defaults were not saved as explicit snapshot values");
            require(Files.readString(root.resolve("Materials/Custom.j3md")).equals(definition), "Source definition changed");
            String changedDefinition = definition.replace("CustomInstance", "UpdatedLogic")
                    .replace("Amount : 0.25", "Amount : 0.9").replace("Tint : 0.1 0.2 0.3 1", "Tint : 1 0 0 1")
                    .replace("Textures/pixel.png", "Textures/other.png");
            Files.writeString(root.resolve("Materials/Custom.j3md"), changedDefinition);
            manager.clearCache();
            Material retained = manager.loadMaterial("Materials/" + defaults.getNameExt());
            require(retained.getMaterialDef().getName().equals("UpdatedLogic"), "Instance stopped referencing definition logic");
            require(retained.getParam("Amount").getValue().equals(.25f)
                    && retained.getParam("Tint").getValue().equals(new ColorRGBA(.1f, .2f, .3f, 1))
                    && ((MatParamTexture) retained.getParam("Map")).getTextureValue().getKey().getName().equals("Textures/pixel.png"),
                    "Later definition defaults replaced saved instance values");
            FileObject next = MaterialInstances.create(manager, def, "AfterDefaultChange");
            require(manager.loadMaterial("Materials/" + next.getNameExt()).getParam("Amount").getValue().equals(.9f),
                    "New instance did not snapshot latest saved definition");
            Files.writeString(root.resolve("Materials/Custom.j3md"), definition);
            manager.clearCache();
            System.out.println("MATERIAL_INSTANCE_DEFINITION_DEFAULTS_PASS");

            String body = """
                     {
                        // Preserve saved text and all authoring options verbatim.
                        MaterialParameters {
                            Amount : 0.75
                            Count : 7
                            Offset : 0.3 0.7
                            Direction : 1 2 3
                            Tint : 0.2 0.4 0.6 0.8
                            Enabled : false
                            Map : Flip Repeat_S Clamp_T MinBilinearNoMipMaps MagNearest Textures/pixel.png
                        }
                        AdditionalRenderState {
                            Wireframe On
                            FaceCull Off
                            DepthWrite Off
                            DepthTest On
                            Blend Alpha
                            PolyOffset 1 2
                            ColorWrite Off
                            DepthFunc Greater
                            LineWidth 2
                        }
                        Transparent On
                        ReceivesShadows Off
                    }
                    """;
            String original = "// source prelude\nMaterial Original : Materials/Custom.j3md" + body;
            Files.writeString(root.resolve("Materials/Original.j3m"), original);
            fs.getRoot().getFileObject("Materials").refresh();
            FileObject source = fs.getRoot().getFileObject("Materials/Original.j3m");
            FileObject result = MaterialInstances.create(manager, source, "Copied");
            String copied = Files.readString(root.resolve("Materials/Copied.j3m"));
            require(copied.equals("// source prelude\nMaterial Copied : Materials/Custom.j3md" + body), "Saved body was rewritten");
            Material before = manager.loadMaterial("Materials/Original.j3m");
            Material after = manager.loadMaterial("Materials/Copied.j3m");
            require(before.getParams().size() == after.getParams().size(), "Saved parameter count differs");
            for (var param : before.getParams()) {
                var other = after.getParam(param.getName());
                require(other != null && param.getVarType() == other.getVarType()
                        && param.getValue().equals(other.getValue()), "Saved parameter differs: " + param.getName());
            }
            require(before.getAdditionalRenderState().equals(after.getAdditionalRenderState()), "Render state differs");
            require(before.isTransparent() == after.isTransparent() && before.isReceivesShadows() == after.isReceivesShadows(), "Material flags differ");
            MatParamTexture tex = (MatParamTexture) after.getParam("Map");
            require(tex.getTextureValue().getKey().getName().equals("Textures/pixel.png"), "Logical texture key changed");
            require(after.getName().equals("Copied") && result.isValid(), "New name/file missing");
            require(Files.readString(root.resolve("Materials/Original.j3m")).equals(original), "Source material changed");
            Files.writeString(root.resolve("Materials/Original.j3m"), original.replace("Amount : 0.75", "Amount : 0.95"));
            manager.clearCache();
            require(manager.loadMaterial("Materials/Copied.j3m").getParam("Amount").getValue().equals(.75f),
                    "Copy followed a later source material parameter edit");
            Files.writeString(root.resolve("Materials/Original.j3m"), original);
            manager.clearCache();
            System.out.println("MATERIAL_INSTANCE_SAVED_VALUES_AND_RENDER_STATE_PASS");

            String future = "Material Old : Materials/Custom.j3md {\nMaterialParameters {\nMatrix : 1 0 0 1\n}\n}\n";
            String futureCopy = MaterialInstances.copyText(future, "Future");
            require(futureCopy.substring(futureCopy.indexOf('{')).equals(future.substring(future.indexOf('{'))),
                    "Unknown/matrix payload not copied intact");
            byte[] existing = Files.readAllBytes(root.resolve("Materials/Copied.j3m"));
            expectFailure(() -> MaterialInstances.create(manager, source, "Copied"));
            require(Arrays.equals(existing, Files.readAllBytes(root.resolve("Materials/Copied.j3m"))), "Existing output overwritten");
            for (String bad : new String[]{"", "../Escape", "bad/name", "bad\\name", "bad:name", "bad{block}", "bad;statement", "a\nb", "CON", "NUL.txt", "LPT1", ".hidden", "bad."}) {
                expectFailure(() -> MaterialInstances.create(manager, source, bad));
            }
            Files.writeString(root.resolve("Materials/Broken.j3m"), "Material Broken : Missing.j3md {\n}\n");
            fs.getRoot().getFileObject("Materials").refresh();
            expectFailure(() -> MaterialInstances.create(manager, fs.getRoot().getFileObject("Materials/Broken.j3m"), "NeverPublished"));
            require(!Files.exists(root.resolve("Materials/NeverPublished.j3m")), "Invalid material was published");
            require(!MaterialInstances.supports(manager, fs.getRoot().getFileObject("Textures/pixel.png")), "Unsupported extension enabled");
            FileObject memorySource = org.openide.filesystems.FileUtil.createMemoryFileSystem().getRoot().createData("ReadOnlyJarEquivalent.j3md");
            require(!MaterialInstances.supports(manager, memorySource), "Nonlocal/outside source enabled");
            System.out.println("MATERIAL_INSTANCE_SAFE_NAMES_NO_OVERWRITE_AND_VALIDATION_PASS");

            String eofText = "Material EOF : Materials/Custom.j3md {\n}\n// trailing comment without LF";
            Files.writeString(root.resolve("Materials/EOF.j3m"), eofText);
            fs.getRoot().getFileObject("Materials").refresh();
            var eofTask = new java.util.concurrent.FutureTask<>(() -> MaterialInstances.create(manager,
                    fs.getRoot().getFileObject("Materials/EOF.j3m"), "EofCopy"));
            Thread eofWorker = new Thread(eofTask, "EOF material copy check");
            eofWorker.setDaemon(true);
            eofWorker.start();
            FileObject eofCopy = eofTask.get(5, TimeUnit.SECONDS);
            require(eofCopy.asText().endsWith("// trailing comment without LF\n")
                    && Files.readString(root.resolve("Materials/EOF.j3m")).equals(eofText),
                    "EOF comment was lost or original changed");
            require(manager.loadMaterial("Materials/EofCopy.j3m").getParam("Amount").getValue().equals(.25f),
                    "EOF copied material cannot be loaded");
            Files.writeString(root.resolve("Materials/Custom.j3md"), definition + "// definition EOF comment");
            var eofDefinitionTask = new java.util.concurrent.FutureTask<>(() -> MaterialInstances.create(manager, def, "EofDefinition"));
            Thread eofDefinitionWorker = new Thread(eofDefinitionTask, "EOF definition snapshot check");
            eofDefinitionWorker.setDaemon(true);
            eofDefinitionWorker.start();
            require(eofDefinitionTask.get(5, TimeUnit.SECONDS).isValid(), "Definition EOF comment blocked snapshot");
            Files.writeString(root.resolve("Materials/Custom.j3md"), definition);
            manager.clearCache();
            System.out.println("MATERIAL_INSTANCE_EOF_COMMENT_COPY_AND_DEFINITION_PASS");

            var constructor = CreateMaterialInstanceAction.class.getDeclaredConstructor(org.openide.util.Lookup.class);
            constructor.setAccessible(true);
            var contextual = constructor.newInstance(Lookups.fixed(manager, source));
            Action nativeAction = contextual.createContextAwareInstance(Lookups.fixed(manager, source));
            require(nativeAction.isEnabled(), "Native asset action disabled");
            Action unsupported = contextual.createContextAwareInstance(
                    Lookups.fixed(manager, fs.getRoot().getFileObject("Textures/pixel.png")));
            require(!unsupported.isEnabled(), "Native action enabled on texture");
            for (FileObject nativeFile : new FileObject[]{def, source}) {
                var data = org.openide.loaders.DataObject.find(nativeFile);
                if (data instanceof AssetDataObject asset) {
                    asset.getLookupContents().add(manager);
                } else if (data instanceof com.jme3.gde.materialdefinition.MatDefDataObject materialDefinition) {
                    materialDefinition.getLookupContents().add(manager);
                }
                var node = data.getNodeDelegate();
                Action registered = Arrays.stream(node.getActions(false)).filter(java.util.Objects::nonNull)
                        .filter(action -> action instanceof CreateMaterialInstanceAction).findFirst().orElseThrow(
                                () -> new AssertionError("Native node popup is missing material instance for " + nativeFile));
                require(((org.openide.util.ContextAwareAction) registered).createContextAwareInstance(node.getLookup()).isEnabled(),
                        "Native node context could not resolve project Assets manager");
            }
            System.out.println("MATERIAL_INSTANCE_ACTUAL_NATIVE_NODE_ACTIONS_PASS");
            cancel = true;
            promptName = "Canceled";
            SwingUtilities.invokeAndWait(() -> nativeAction.actionPerformed(null));
            require(!Files.exists(root.resolve("Materials/Canceled.j3m")), "Cancel created a file");
            CountDownLatch done = new CountDownLatch(1);
            AtomicBoolean callbackEdt = new AtomicBoolean();
            cancel = false;
            promptName = "ActionResult";
            Action popup = MaterialInstances.action(manager, source, created -> {
                callbackEdt.set(SwingUtilities.isEventDispatchThread());
                require(created.getNameExt().equals("ActionResult.j3m"), "Callback returned wrong file");
                done.countDown();
            });
            SwingUtilities.invokeAndWait(() -> popup.actionPerformed(null));
            require(done.await(10, TimeUnit.SECONDS) && callbackEdt.get(), "Worker/callback lifecycle failed");
            AtomicBoolean edtRejected = new AtomicBoolean();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    MaterialInstances.create(manager, source, "WrongThread");
                } catch (IllegalStateException expected) {
                    edtRejected.set(true);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
            require(edtRejected.get(), "Synchronous create allowed EDT disk work");
            System.out.println("MATERIAL_INSTANCE_CANCEL_NATIVE_CONTEXT_AND_EDT_WORKER_PASS");
            System.out.println("MATERIAL_INSTANCE_CREATION_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void expectFailure(Throwing task) throws Exception {
        try {
            task.run();
        } catch (java.io.IOException expected) {
            return;
        }
        throw new AssertionError("Expected safe validation failure");
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private interface Throwing {
        void run() throws Exception;
    }
}
