package com.jme3.gde.core.scene.vegetation;

import com.jme3.scene.vegetation.VegetationType;
import java.nio.file.Files;
import java.nio.file.Path;
import org.openide.cookies.OpenCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import org.openide.loaders.DataObjectExistsException;
import org.openide.loaders.FileEntry;
import org.openide.loaders.MultiDataObject;
import org.openide.loaders.MultiFileLoader;

/** Dedicated type asset cookie/node integration; never opens an SDK window. */
public final class VegetationTypeDataObjectSmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory(Path.of(args[0]), "type-node-");
        VegetationTypeStorage.save(directory, "Grass.j3v", VegetationType.defaults("Grass", "Models/Grass.j3o"));
        LocalFileSystem filesystem = new LocalFileSystem();
        filesystem.setRootDirectory(directory.toFile());
        var object = (VegetationTypeDataObject) new Loader().findDataObject(
                filesystem.findResource("Grass.j3v"), new java.util.HashSet<>());
        if (object.getLookup().lookup(OpenCookie.class) == null || object.getNodeDelegate().getPreferredAction() == null
                || object.getNodeDelegate().getIcon(java.beans.BeanInfo.ICON_COLOR_16x16).getWidth(null) != 20) {
            throw new AssertionError("Type assets lack their dedicated open action or SDK icon");
        }
        if (object.getLookup().lookup(com.jme3.gde.core.assets.AssetDataObject.class) != null) {
            throw new AssertionError("Vegetation type was incorrectly registered as a scene model");
        }
        System.out.println("VEGETATION_TYPE_DATAOBJECT_PASS cookie default-open icon isolated-from-scene-models");
    }

    private static final class Loader extends MultiFileLoader {
        Loader() {
            super(VegetationTypeDataObject.class.getName());
        }

        @Override
        protected FileObject findPrimaryFile(FileObject file) {
            return file.hasExt("j3v") ? file : null;
        }

        @Override
        protected MultiDataObject createMultiObject(FileObject file) throws DataObjectExistsException, java.io.IOException {
            return new VegetationTypeDataObject(file, this);
        }

        @Override
        protected MultiDataObject.Entry createPrimaryEntry(MultiDataObject object, FileObject file) {
            return new FileEntry(object, file);
        }

        @Override
        protected MultiDataObject.Entry createSecondaryEntry(MultiDataObject object, FileObject file) {
            return new FileEntry(object, file);
        }
    }
}
