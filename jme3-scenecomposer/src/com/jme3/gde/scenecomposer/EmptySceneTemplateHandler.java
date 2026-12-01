package com.jme3.gde.scenecomposer;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.environment.sky.SkySettings;
import com.jme3.export.binary.BinaryExporter;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.core.options.ScenePresetPreferences;
import com.jme3.math.FastMath;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.util.SkyFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import org.netbeans.api.templates.CreateDescriptor;
import org.netbeans.api.templates.CreateFromTemplateHandler;
import org.openide.filesystems.FileObject;

/** Applies the saved SDK preset only when creating the Empty jME3 Scene template. */
public final class EmptySceneTemplateHandler extends CreateFromTemplateHandler {
    @Override
    protected boolean accept(CreateDescriptor descriptor) {
        return true;
    }

    @Override
    protected List<FileObject> createFromTemplate(CreateDescriptor descriptor) throws IOException {
        FileObject template = descriptor.getTemplate();
        byte[] data = ScenePresetPreferences.addSkyToNewScenes() ? withSky(template) : template.asBytes();
        FileObject target = descriptor.getTarget();
        String name = descriptor.getProposedName();
        if (target.getFileObject(name, template.getExt()) != null) {
            throw new IOException("Scene already exists: " + name + "." + template.getExt());
        }
        FileObject output = target.createData(name, template.getExt());
        try (OutputStream stream = output.getOutputStream()) {
            stream.write(data);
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

    private static byte[] withSky(FileObject template) throws IOException {
        // The detached template only uses built-in assets; rendering starts when the scene opens.
        DesktopAssetManager assets = new DesktopAssetManager(true);
        BinaryImporter importer = new BinaryImporter();
        importer.setAssetManager(assets);
        Node root;
        try (InputStream input = template.getInputStream()) {
            root = (Node) importer.load(input);
        }

        SkySettings settings = new SkySettings();
        settings.setMode(SkySettings.Mode.Procedural);
        // Match the Add Sky wizard's default sun elevation when no directional light is set.
        float elevation = 35f * FastMath.DEG_TO_RAD;
        settings.getAtmosphere().setSunDirection(new Vector3f(FastMath.cos(elevation), FastMath.sin(elevation), 0f));
        root.attachChild(SkyFactory.createSky(assets, settings));

        ByteArrayOutputStream data = new ByteArrayOutputStream();
        new BinaryExporter().save(root, data);
        return data.toByteArray();
    }
}
