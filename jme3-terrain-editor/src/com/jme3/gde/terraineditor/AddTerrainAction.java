/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package com.jme3.gde.terraineditor;

import com.jme3.asset.TextureKey;
import com.jme3.bounding.BoundingBox;
import com.jme3.bullet.control.RigidBodyControl;
import com.jme3.bullet.util.CollisionShapeFactory;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.sceneexplorer.nodes.actions.AbstractNewSpatialWizardAction;
import com.jme3.gde.core.sceneexplorer.nodes.actions.NewSpatialAction;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.terrain.Terrain;
import com.jme3.terrain.geomipmap.TerrainLodControl;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.terrain.geomipmap.lodcalc.DistanceLodCalculator;
import com.jme3.terrain.heightmap.AbstractHeightMap;
import com.jme3.texture.Texture;
import com.jme3.texture.Texture.WrapMode;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.text.MessageFormat;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import jme3tools.converters.ImageToAwt;
import org.openide.DialogDisplayer;
import org.openide.WizardDescriptor;
import org.openide.loaders.DataObject;
import org.openide.util.Exceptions;

/**
 *
 * @author normenhansen
 */
@org.openide.util.lookup.ServiceProvider(service = NewSpatialAction.class)
@SuppressWarnings({"unchecked", "rawtypes"})
public class AddTerrainAction extends AbstractNewSpatialWizardAction {

    private WizardDescriptor.Panel[] panels;

    public AddTerrainAction() {
        name = "Terrain..";
    }

    @Override
    protected Object showWizard(org.openide.nodes.Node node) {
        WizardDescriptor wizardDescriptor = new WizardDescriptor(getPanels());
        wizardDescriptor.setTitleFormat(new MessageFormat("{0}"));
        wizardDescriptor.setTitle("Terrain Wizard");
        wizardDescriptor.putProperty("main_node", node);
        Dialog dialog = DialogDisplayer.getDefault().createDialog(wizardDescriptor);
        dialog.setVisible(true);
        dialog.toFront();
        boolean cancelled = wizardDescriptor.getValue() != WizardDescriptor.FINISH_OPTION;
        if (!cancelled) {
            return wizardDescriptor;
        }
        return null;
    }

    @Override
    protected Spatial doCreateSpatial(Node parent, Object properties) {
        if (properties != null) {
            try {
                return generateTerrain(parent, (WizardDescriptor) properties);
            } catch (IOException ex) {
                Exceptions.printStackTrace(ex);
            }
        }
        return null;
    }

    protected Spatial generateTerrain(Node parent, final WizardDescriptor wizardDescriptor) throws IOException {
        org.openide.nodes.Node selectedNode = (org.openide.nodes.Node) wizardDescriptor.getProperty("main_node");
        final Spatial spatial = selectedNode.getLookup().lookup(Spatial.class);


        String sceneName = selectedNode.getLookup().lookup(DataObject.class).getName();

        int totalSize = (Integer) wizardDescriptor.getProperty("totalSize");
        int patchSize = (Integer) wizardDescriptor.getProperty("patchSize");
        int alphaTextureSize = (Integer) wizardDescriptor.getProperty("alphaTextureSize");

        float[] heightmapData = null;
        AbstractHeightMap heightmap = null;
        if (wizardDescriptor.getProperty("abstractHeightMap") != null)
            heightmap = (AbstractHeightMap) wizardDescriptor.getProperty("abstractHeightMap");
        if (heightmap != null) {
            heightmap.load(); // can take a while
            Float smooth = (Float) wizardDescriptor.getProperty("heightMapSmooth");
            if (smooth > 0)
                heightmap.smooth(smooth, 2);
            heightmapData = heightmap.getHeightMap();
        }

        Number spacing = (Number) wizardDescriptor.getProperty("vertexSpacing");
        return doCreateTerrain(parent, totalSize, patchSize, alphaTextureSize, heightmapData,
                sceneName, selectedNode, spacing == null ? 1f : spacing.floatValue(),
                Boolean.TRUE.equals(wizardDescriptor.getProperty("legacyMaterial")),
                heightmap instanceof TerrainTemplate.Heightmap template ? template : null,
                !Boolean.FALSE.equals(wizardDescriptor.getProperty("advancedMaterial")));
    }


    protected Spatial doCreateTerrain(Node parent,
                                    int totalSize,
                                    int patchSize,
                                    int alphaTextureSize,
                                    float[] heightmapData,
                                    String sceneName,
                                    org.openide.nodes.Node selectedNode) throws IOException
    {
        return doCreateTerrain(parent, totalSize, patchSize, alphaTextureSize, heightmapData,
                sceneName, selectedNode, 1f);
    }

    /** Creates a single PBR tile on the render thread; spacing scales X/Z before collision creation. */
    protected Spatial doCreateTerrain(Node parent, int totalSize, int patchSize,
            int alphaTextureSize, float[] heightmapData, String sceneName,
            org.openide.nodes.Node selectedNode, float vertexSpacing) throws IOException {
        return doCreateTerrain(parent, totalSize, patchSize, alphaTextureSize, heightmapData,
                sceneName, selectedNode, vertexSpacing, false);
    }

    /** The unchecked legacy option keeps the standard metallic/roughness default. */
    protected Spatial doCreateTerrain(Node parent, int totalSize, int patchSize,
            int alphaTextureSize, float[] heightmapData, String sceneName,
            org.openide.nodes.Node selectedNode, float vertexSpacing, boolean legacyMaterial) throws IOException {
        return doCreateTerrain(parent, totalSize, patchSize, alphaTextureSize, heightmapData, sceneName,
                selectedNode, vertexSpacing, legacyMaterial, null);
    }

    protected Spatial doCreateTerrain(Node parent, int totalSize, int patchSize,
            int alphaTextureSize, float[] heightmapData, String sceneName,
            org.openide.nodes.Node selectedNode, float vertexSpacing, boolean legacyMaterial,
            TerrainTemplate.Heightmap template) throws IOException {
        return doCreateTerrain(parent, totalSize, patchSize, alphaTextureSize, heightmapData, sceneName,
                selectedNode, vertexSpacing, legacyMaterial, template, true);
    }

    /** Fits imported/template samples to an existing world's grid without changing its physical span. */
    private static float[] resampleWorldHeightmap(float[] source, int size, int target) {
        if (source == null) {
            return null;
        }
        float[] result = new float[target * target];
        for (int z = 0; z < target; z++) {
            float pz = (float) z * (size - 1) / (target - 1);
            int z0 = (int) pz;
            int z1 = Math.min(size - 1, z0 + 1);
            float wz = pz - z0;
            for (int x = 0; x < target; x++) {
                float px = (float) x * (size - 1) / (target - 1);
                int x0 = (int) px;
                int x1 = Math.min(size - 1, x0 + 1);
                float wx = px - x0;
                float a = source[z0 * size + x0] * (1 - wx) + source[z0 * size + x1] * wx;
                float b = source[z1 * size + x0] * (1 - wx) + source[z1 * size + x1] * wx;
                result[z * target + x] = a * (1 - wz) + b * wz;
            }
        }
        return result;
    }

    /**
     * 第一步：向导默认选中 Advanced；取消后使用普通 PBR，legacy 仍有优先权。
     * 第二步：DDS 图层保留源 key，数组随 J3O 重建，不重复保存纹理像素。
     * Scene-thread creation; compatible array sizes/formats/mips are required.
     */
    protected Spatial doCreateTerrain(Node parent, int totalSize, int patchSize,
            int alphaTextureSize, float[] heightmapData, String sceneName,
            org.openide.nodes.Node selectedNode, float vertexSpacing, boolean legacyMaterial,
            TerrainTemplate.Heightmap template, boolean advancedMaterial) throws IOException {
        if (parent instanceof com.jme3.scene.world.WorldNode world) {
            com.jme3.gde.core.assets.WorldEditorSupport.validateTerrainTarget(world);
            Number quads = world.getUserData("jme.world.terrain.quads");
            Number patch = world.getUserData("jme.world.terrain.patchQuads");
            if (quads != null && quads.intValue() + 1 != totalSize) {
                heightmapData = resampleWorldHeightmap(heightmapData, totalSize, quads.intValue() + 1);
                totalSize = quads.intValue() + 1;
            }
            if (patch != null) {
                patchSize = patch.intValue() + 1;
            }
        }
        if (template != null) {
            legacyMaterial = false;
        }
        final ProjectAssetManager manager = selectedNode.getLookup().lookup(ProjectAssetManager.class);

        Terrain terrain = new TerrainQuad("terrain-"+sceneName, patchSize, totalSize, heightmapData); //TODO make this pluggable for different Terrain implementations
        // New terrain uses metallic/roughness PBR; existing legacy scenes keep their material.
        com.jme3.material.Material mat = new com.jme3.material.Material(manager, legacyMaterial
                ? "Common/MatDefs/Terrain/TerrainLighting.j3md" : "Common/MatDefs/Terrain/PBRTerrain.j3md");

        String assetFolder = "";
        if (manager != null) {
            assetFolder = manager.getAssetFolderName();

        if (template == null) {
            // write out 3 alpha blend images
            for (int i=0; i<TerrainEditorController.NUM_ALPHA_TEXTURES; i++) {
                BufferedImage alphaBlend = new BufferedImage(alphaTextureSize, alphaTextureSize, BufferedImage.TYPE_INT_ARGB);
                if (i == 0) {
                    // the first alpha level should be opaque so we see the first texture over the whole terrain
                    for (int h=0; h<alphaTextureSize; h++)
                        for (int w=0; w<alphaTextureSize; w++)
                            alphaBlend.setRGB(w, h, 0x00FF0000);//argb
                }
                File textureFolder = new File(assetFolder + "/Textures/");
                if (!textureFolder.exists()) {
                    if (!textureFolder.mkdir()) {
                        throw new IOException("Could not create the Texture Folder (assets/Textures)!");
                    }
                }

                File alphaFolder = new File(assetFolder + "/Textures/terrain-alpha/");
                if (!alphaFolder.exists()) {
                    if (!alphaFolder.mkdir()) {
                        throw new IOException("Could not create the Terrain Alpha Folder (assets/Textures/terrain-alpha)!");
                    }
                }
                String alphaBlendFileName = "Textures/terrain-alpha/"+sceneName+"-"+((Node)terrain).getName()+"-alphablend"+i+".png";
                File alphaImageFile = new File(assetFolder, alphaBlendFileName);
                ImageIO.write(alphaBlend, "png", alphaImageFile);
                Texture tex = manager.loadAsset(new TextureKey(alphaBlendFileName, false));
                switch (i) {
                    case 0:
                        mat.setTexture("AlphaMap", tex);
                        break;
                    case 1:
                        mat.setTexture("AlphaMap_1", tex);
                        break;
                    case 2:
                        mat.setTexture("AlphaMap_2", tex);
                        break;
                    default:
                        break;
                }
            }

            // Use the bundled, corrected DDS directly. A generated JPG would be
            // mistaken for a newly imported external image and lose its saved key.
            Texture dirtTexture = TerrainTemplate.defaultSurface(manager);
            if (legacyMaterial) {
                mat.setTexture("DiffuseMap", dirtTexture);
                mat.setFloat("DiffuseMap_0_scale", TerrainEditorController.DEFAULT_TEXTURE_SCALE);
                mat.setBoolean("WardIso", false);
                mat.setFloat("Shininess", 32f);
            } else {
                mat.setTexture("AlbedoMap_0", dirtTexture);
                mat.setFloat("AlbedoMap_0_scale", TerrainEditorController.DEFAULT_TEXTURE_SCALE);
                mat.setFloat("Roughness_0", 0.85f);
                mat.setFloat("Metallic_0", 0f);
            }

        }
        ((Node)terrain).setMaterial(mat);
        ((Node)terrain).setModelBound(new BoundingBox());
        ((Node)terrain).updateModelBound();
        ((Node)terrain).setLocalTranslation(0, 0, 0);
        ((Node)terrain).setLocalScale(vertexSpacing, 1f, vertexSpacing);
        if (template != null) {
            template.template().apply((TerrainQuad) terrain, manager, alphaTextureSize, template.gain());
        }
        if (!legacyMaterial && advancedMaterial) {
            ((TerrainQuad) terrain).setMaterial(TerrainMaterialSupport.advanced(terrain.getMaterial(), manager));
        }

        if (parent instanceof com.jme3.scene.world.WorldNode world) {
            com.jme3.gde.core.assets.WorldEditorSupport.placeTerrain(world, (TerrainQuad) terrain);
        }

        // add the lod control
        TerrainLodControl control = new TerrainLodControl(terrain, SceneApplication.getApplication().getCamera());
        control.setLodCalculator(new DistanceLodCalculator(patchSize, 2.7f));
	((Node)terrain).addControl(control);

        // Terrain uses the same static collision and edit lifecycle as primitives.
        Node terrainNode = (Node) terrain;
        terrainNode.addControl(new RigidBodyControl(CollisionShapeFactory.createMeshShape(terrainNode), 0f));
        if (!(parent instanceof com.jme3.scene.world.WorldNode)) {
            parent.attachChild(terrainNode);
        }

        //setNeedsSave(true);
        //addSpatialUndo(parent, (Node)terrain, jmeNodeParent);
        }

        return (Spatial)terrain;
    }

    /**
     * Initialize panels representing individual wizard's steps and sets
     * various properties for them influencing wizard appearance.
     */
    private WizardDescriptor.Panel[] getPanels() {
        if (panels == null) {
            panels = new WizardDescriptor.Panel[]{
                new CreateTerrainWizardPanel1(),
                new CreateTerrainWizardPanel2(),
                new CreateTerrainWizardPanel3()
            };
            String[] steps = new String[panels.length];
            for (int i = 0; i < panels.length; i++) {
                Component c = panels[i].getComponent();
                // Default step name to component name of panel. Mainly useful
                // for getting the name of the target chooser to appear in the
                // list of steps.
                steps[i] = c.getName();
                if (c instanceof JComponent) { // assume Swing components
                    JComponent jc = (JComponent) c;
                    // Sets step number of a component
                    jc.putClientProperty(WizardDescriptor.PROP_CONTENT_SELECTED_INDEX, i);
                    // Sets steps names for a panel
                    jc.putClientProperty(WizardDescriptor.PROP_CONTENT_DATA, steps);
                    // Turn on subtitle creation on each step
                    jc.putClientProperty(WizardDescriptor.PROP_AUTO_WIZARD_STYLE, Boolean.TRUE);
                    // Show steps on the left side with the image on the background
                    jc.putClientProperty(WizardDescriptor.PROP_CONTENT_DISPLAYED, Boolean.TRUE);
                    // Turn on numbering of all steps
                    jc.putClientProperty(WizardDescriptor.PROP_CONTENT_NUMBERED, Boolean.TRUE);
                }
            }
        }
        return panels;
    }
}
