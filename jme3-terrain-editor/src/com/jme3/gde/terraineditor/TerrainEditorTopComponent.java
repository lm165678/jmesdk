/*
 * Copyright (c) 2009-2010 jMonkeyEngine
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 * * Redistributions of source code must retain the above copyright
 *   notice, this list of conditions and the following disclaimer.
 *
 * * Redistributions in binary form must reproduce the above copyright
 *   notice, this list of conditions and the following disclaimer in the
 *   documentation and/or other materials provided with the distribution.
 *
 * * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *   may be used to endorse or promote products derived from this software
 *   without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 * TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 * PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.terraineditor;

import com.jme3.gde.core.assets.AssetDataObject;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.properties.TexturePropertyEditor;
import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.sceneexplorer.nodes.JmeNode;
import com.jme3.gde.core.sceneexplorer.nodes.JmeSpatial;
import com.jme3.gde.core.sceneexplorer.nodes.NodeUtility;
import com.jme3.gde.core.sceneviewer.SceneViewerTopComponent;
import com.jme3.gde.core.util.DataObjectSaveNode;
import com.jme3.gde.core.util.ToggleButtonGroup;
import com.jme3.gde.terraineditor.sky.SkyboxWizardAction;
import com.jme3.gde.terraineditor.tools.*;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.terrain.ProgressMonitor;
import com.jme3.terrain.Terrain;
import com.jme3.terrain.heightmap.AbstractHeightMap;
import com.jme3.texture.Texture;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeEvent;
import java.io.File;
import java.io.IOException;
import java.text.NumberFormat;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.*;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.filechooser.FileFilter;
import javax.swing.filechooser.FileSystemView;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import org.netbeans.api.progress.ProgressHandle;
import org.netbeans.api.settings.ConvertAsProperties;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.NotifyDescriptor.Confirmation;
import org.openide.WizardDescriptor;
import org.openide.explorer.ExplorerManager;
import org.openide.explorer.ExplorerUtils;
import org.openide.nodes.NodeEvent;
import org.openide.nodes.NodeListener;
import org.openide.nodes.NodeMemberEvent;
import org.openide.nodes.NodeReorderEvent;
import org.openide.util.*;
import org.openide.util.Lookup.Result;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/**
 * Top component which displays something.
 */
@ConvertAsProperties(dtd = "-//com.jme3.gde.terraineditor//TerrainEditor//EN",
autostore = false)
@SuppressWarnings({"unchecked", "rawtypes"})
public final class TerrainEditorTopComponent extends TopComponent implements SceneListener, LookupListener {

    private static TerrainEditorTopComponent instance;
    /** path to the icon used by the component and its open action */
    static final String ICON_PATH = "com/jme3/gde/terraineditor/TerraMonkey.png";
    private static final String PREFERRED_ID = "TerrainEditorTopComponent";
    private final Result<JmeSpatial> result;
    TerrainCameraController camController;
    TerrainToolController toolController;
    TerrainEditorController editorController;
    private SceneRequest currentRequest;
    private SceneRequest sentRequest;
    private boolean alreadyChoosing = false; // used for texture table selection
    private CreateTerrainWizardAction terrainWizard;
    private SkyboxWizardAction skyboxWizard;
    private JmeSpatial selectedSpat;
    //private TerrainNodeListener terrainDeletedNodeListener;
    private boolean availableNormalTextures;
    private HelpCtx ctx = new HelpCtx("sdk.terrain_editor");
    private TerrainTexturePreviews texturePreviews;
    private Map<String, JButton> buttons = new HashMap<>();
    private JPanel insideToolSettings;
    private boolean pbrTerrain;
    private final Map<Integer, Texture> colorTextures = new HashMap<>();
    private final Map<Integer, Texture> normalTextures = new HashMap<>();
    private final Map<Integer, Texture> packedSurfaceTextures = new HashMap<>();
    private final Map<Integer, Texture> heightTextures = new HashMap<>();
    private final JButton layerSettingsButton = new JButton("Layer settings…");
    private final JButton generateDetailButton = new JButton("Generate detail maps…");
    private final JLabel paintTargetLabel = new JLabel("Paint target — select a layer below");
    private final JButton pbrSettingsButton = new JButton("PBR settings…");
    private boolean packedSurfaceSupported;
    private volatile TerrainBrushSettings advancedBrushSettings = TerrainBrushSettings.defaults();
    
    //private InstanceContent content;

    public TerrainEditorTopComponent() {
        initComponents();
        configureTerrainWorkspace();
        setName(NbBundle.getMessage(TerrainEditorTopComponent.class, "CTL_TerrainEditorTopComponent"));
        setToolTipText(NbBundle.getMessage(TerrainEditorTopComponent.class, "HINT_TerrainEditorTopComponent"));
        //content = new InstanceContent();
        
        /*ActionMap actionMap = getActionMap();
        for (Object key : actionMap.allKeys() ) {
            System.out.println("key: "+key+ actionMap.get(key));
            Action value = actionMap.get(key);
        }*/
        //actionMap.put(, terrainWizard);
        Lookup lookup = ExplorerUtils.createLookup(new ExplorerManager(), getActionMap());
        associateLookup(lookup);
        setIcon(ImageUtilities.loadImage(ICON_PATH, true));
        result = Utilities.actionsGlobalContext().lookupResult(JmeSpatial.class);
    }

    /**
     * 第一步：选择 Sculpt 工具调整地形，或 Paint 绘制选中的材质层。
     * 第二步：在 Surface layers 中选择 Albedo/Normal，设置 Tiling 和 PBR 数值。
     * 第三步：Ctrl+S 保存；Exit terrain 返回场景编辑器，保留当前场景对象。
     * The responsive workspace reuses the original tools and their stroke undo history.
     * Ordinary PBRTerrain exposes scalar roughness/metallic, not packed texture arrays.
     */
    private void configureTerrainWorkspace() {
        removeAll();
        setLayout(new java.awt.BorderLayout(8, 0));
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JPanel actions = new JPanel(new java.awt.GridLayout(0, 1, 0, 4));
        JPanel sidebar = new JPanel(new java.awt.BorderLayout()) {
            @Override
            public java.awt.Dimension getPreferredSize() {
                // Let the viewport set the width even when docked in a narrow window.
                return new java.awt.Dimension(0, actions.getPreferredSize().height);
            }
        };
        sidebar.add(actions, java.awt.BorderLayout.NORTH);
        AbstractButton[] controls = {createTerrainButton, raiseTerrainButton, smoothTerrainButton,
            roughTerrainButton, levelTerrainButton, slopeTerrainButton, paintButton};
        String[] names = {"Create", "Raise / lower", "Smooth", "Noise", "Flatten", "Slope", "Paint"};
        String[] icons = {"create", "raise", "smooth", "rough", "level", "slope", "paint"};
        for (int i = 0; i < controls.length; i++) {
            controls[i].setText(names[i]);
            controls[i].setIcon(new TerrainIcons(icons[i]));
            controls[i].setHorizontalTextPosition(SwingConstants.RIGHT);
            controls[i].setVerticalTextPosition(SwingConstants.CENTER);
            controls[i].setMargin(new java.awt.Insets(5, 8, 5, 8));
            controls[i].setMinimumSize(new java.awt.Dimension(0, 30));
            controls[i].setPreferredSize(new java.awt.Dimension(120, 32));
            controls[i].setToolTipText(names[i]);
            actions.add(controls[i]);
        }
        JButton exit = new JButton("Exit terrain", new TerrainIcons("exit"));
        exit.setPreferredSize(new java.awt.Dimension(120, 32));
        exit.addActionListener(event -> exitTerrainEditor());
        actions.add(exit);
        JButton rebuild = new JButton(TerrainMessages.text("rebuild"), new TerrainIcons("create"));
        rebuild.setPreferredSize(new java.awt.Dimension(120, 32));
        rebuild.addActionListener(event -> resizeTerrain(rebuild));
        actions.add(rebuild);
        JButton streaming = new JButton("RVT / AVT…");
        streaming.setPreferredSize(new java.awt.Dimension(120, 32));
        streaming.addActionListener(event -> {
            TerrainEditorController controller = editorController;
            SceneRequest request = currentRequest;
            if (controller != null && request != null) {
                TerrainStreamingPanel.open(this, controller, request,
                        () -> editorController == controller && currentRequest == request);
            }
        });
        actions.add(streaming);
        exit.setToolTipText(exit.getText());
        rebuild.setToolTipText(rebuild.getText());
        // Keep the tool list on the left and scroll it independently in a short dock.
        JScrollPane toolScroll = new JScrollPane(sidebar, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public java.awt.Dimension getPreferredSize() {
                int width = TerrainEditorTopComponent.this.getWidth();
                return new java.awt.Dimension(width == 0 ? 168 : Math.min(168, Math.max(112, width / 3)),
                        sidebar.getPreferredSize().height);
            }
        };
        toolScroll.setBorder(null);
        toolScroll.getVerticalScrollBar().setUnitIncrement(36);
        add(toolScroll, java.awt.BorderLayout.WEST);

        JTabbedPane tabs = new JTabbedPane();
        JPanel brush = new JPanel(new java.awt.BorderLayout(0, 8));
        JPanel sliders = new JPanel(new java.awt.GridLayout(0, 1, 0, 4));
        radiusLabel.setText("Brush radius");
        heightLabel.setText("Strength / weight");
        sliders.add(radiusLabel);
        sliders.add(radiusSlider);
        sliders.add(heightLabel);
        sliders.add(heightSlider);
        brush.add(sliders, java.awt.BorderLayout.NORTH);
        toolSettingsPanel.setPreferredSize(null);
        toolSettingsPanel.setMinimumSize(new java.awt.Dimension(0, 0));
        brush.add(toolSettingsPanel, java.awt.BorderLayout.CENTER);
        tabs.addTab("Brush", new JScrollPane(brush));
        AdvancedTerrainBrushPanel advanced = new AdvancedTerrainBrushPanel(settings -> {
            advancedBrushSettings = settings;
            if (toolController != null) {
                toolController.setBrushSettings(settings);
            }
        }, mode -> {
            if (toolController != null) {
                toolController.setBrushSettings(advancedBrushSettings);
                toolController.selectAdvancedBrush(mode);
            }
        });
        tabs.addTab(TerrainMessages.text("advancedBrush"), new JScrollPane(advanced));
        tabs.addTab(TerrainMessages.text("diagnostics"), new TerrainDiagnosticsPanel(
                () -> editorController != null && editorController.getTerrain(null) instanceof com.jme3.terrain.geomipmap.TerrainQuad terrain
                        ? terrain : null,
                () -> editorController == null ? null : (AssetDataObject) editorController.getCurrentDataObject(),
                () -> textureTable.getSelectedRow()));

        paintingPanel.removeAll();
        paintingPanel.setBorder(null);
        paintingPanel.setLayout(new java.awt.BorderLayout(0, 6));
        JPanel layerActions = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING, 4, 0));
        addTextureButton.setText("Add layer");
        addTextureButton.setIcon(new TerrainIcons("add"));
        removeTextureButton.setText("Remove last");
        removeTextureButton.setIcon(new TerrainIcons("remove"));
        layerActions.add(addTextureButton);
        layerActions.add(removeTextureButton);
        layerSettingsButton.setEnabled(false);
        layerSettingsButton.addActionListener(event -> editPbrSettings(true));
        layerActions.add(layerSettingsButton);
        generateDetailButton.setEnabled(false);
        generateDetailButton.addActionListener(event -> generateDetailMaps());
        layerActions.add(generateDetailButton);
        layerActions.add(remainingTexturesLabel);
        JScrollPane layerActionScroll = new JScrollPane(layerActions, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
                JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED) {
            @Override
            public java.awt.Dimension getPreferredSize() {
                java.awt.Dimension size = super.getPreferredSize();
                int width = paintingPanel.getWidth();
                if (width > 0 && width < layerActions.getPreferredSize().width) {
                    size.height += getHorizontalScrollBar().getPreferredSize().height;
                }
                return size;
            }
        };
        layerActionScroll.setBorder(null);
        JPanel layerHeader = new JPanel(new java.awt.BorderLayout(0, 6));
        layerHeader.add(layerActionScroll, java.awt.BorderLayout.NORTH);
        paintTargetLabel.setFont(paintTargetLabel.getFont().deriveFont(java.awt.Font.BOLD));
        paintTargetLabel.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        layerHeader.add(paintTargetLabel, java.awt.BorderLayout.CENTER);
        javax.swing.JTextArea channels = new javax.swing.JTextArea(
                "Surface map: R = AO, G = Roughness, B = Metallic, A = Emissive mask. Scalars multiply channels. Height is linear microheight (disp), not terrain geometry. Tile size uses world units when World mapping is enabled.", 2, 0);
        channels.setEditable(false);
        channels.setOpaque(false);
        channels.setLineWrap(true);
        channels.setWrapStyleWord(true);
        channels.setFont(paintTargetLabel.getFont().deriveFont(java.awt.Font.PLAIN));
        channels.setBorder(BorderFactory.createEmptyBorder(2, 6, 4, 6));
        layerHeader.add(channels, java.awt.BorderLayout.SOUTH);
        paintingPanel.add(layerHeader, java.awt.BorderLayout.NORTH);
        textureTable.setRowHeight(40);
        textureTable.setRowSelectionAllowed(true);
        textureTable.setColumnSelectionAllowed(false);
        int[] columnWidths = {76, 96, 78, 96, 88, 76, 104, 88};
        for (int column = 0; column < columnWidths.length; column++) {
            textureTable.getColumnModel().getColumn(column).setPreferredWidth(columnWidths[column]);
        }
        int preferredTableWidth = java.util.Arrays.stream(columnWidths).sum();
        jScrollPane2.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                int mode = jScrollPane2.getViewport().getWidth() < preferredTableWidth
                        ? JTable.AUTO_RESIZE_OFF : JTable.AUTO_RESIZE_ALL_COLUMNS;
                if (textureTable.getAutoResizeMode() == mode) {
                    return;
                }
                textureTable.setAutoResizeMode(mode);
                if (mode == JTable.AUTO_RESIZE_OFF) {
                    for (int column = 0; column < columnWidths.length; column++) {
                        textureTable.getColumnModel().getColumn(column).setWidth(columnWidths[column]);
                    }
                }
            }
        });
        textureTable.setFillsViewportHeight(true);
        textureTable.setToolTipText("Paint blends the selected layer. Surface map: R AO, G roughness, B metallic, A emissive mask. "
                + "Roughness and metallic values multiply the map channels. Use 1 for the unscaled channel.");
        textureTable.getTableHeader().setReorderingAllowed(false);
        jScrollPane2.setMinimumSize(new java.awt.Dimension(0, 80));
        paintingPanel.add(jScrollPane2, java.awt.BorderLayout.CENTER);
        tabs.addTab("Surface layers", paintingPanel);

        JPanel material = new JPanel(new java.awt.BorderLayout(0, 8));
        jPanel2.removeAll();
        jPanel2.setBorder(null);
        jPanel2.setLayout(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING));
        jPanel2.add(triPlanarCheckBox);
        jPanel2.add(new JLabel("Legacy shininess"));
        jPanel2.add(shininessField);
        pbrSettingsButton.setEnabled(false);
        pbrSettingsButton.addActionListener(event -> editPbrSettings(false));
        material.add(pbrSettingsButton, java.awt.BorderLayout.SOUTH);
        material.add(jPanel2, java.awt.BorderLayout.NORTH);
        hintTextArea.setLineWrap(true);
        hintTextArea.setWrapStyleWord(true);
        material.add(new JScrollPane(hintTextArea), java.awt.BorderLayout.CENTER);
        tabs.addTab("Material / help", material);
        add(tabs, java.awt.BorderLayout.CENTER);
        setMinimumSize(new java.awt.Dimension(220, 160));
        setPreferredSize(new java.awt.Dimension(720, 320));
    }

    private void exitTerrainEditor() {
        if (currentRequest == null) {
            close();
            return;
        }
        com.jme3.gde.core.scene.SceneComposerOpener opener =
                Lookup.getDefault().lookup(com.jme3.gde.core.scene.SceneComposerOpener.class);
        if (opener != null) {
            opener.open(currentRequest);
        } else {
            close();
        }
    }

    /** Resamples height data while retaining the tile's layer coverage; installation/undo run on scene thread. */
    private void resizeTerrain(JButton button) {
        TerrainEditorController controller = editorController;
        SceneRequest request = currentRequest;
        if (controller == null || request == null) {
            return;
        }
        SceneApplication.getApplication().enqueue(() -> {
            if (!(controller.getTerrain(null) instanceof com.jme3.terrain.geomipmap.TerrainQuad terrain)) {
                DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                        TerrainMessages.text("rebuildUnavailable"), NotifyDescriptor.INFORMATION_MESSAGE));
                return null;
            }
            int quads = terrain.getTerrainSize() - 1;
            if (request.getRootNode() == terrain) {
                DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                        TerrainMessages.text("rebuildAssetRoot"), NotifyDescriptor.INFORMATION_MESSAGE));
                return null;
            }
            int patch = terrain.getPatchSize() - 1;
            float width = quads * terrain.getLocalScale().x;
            float depth = quads * terrain.getLocalScale().z;
            SwingUtilities.invokeLater(() -> {
                if (editorController != controller || currentRequest != request) {
                    return;
                }
                JComboBox<Integer> resolution = new JComboBox<>(new Integer[]{32, 64, 128, 256, 512, 1024, 2048, 4096});
                JComboBox<Integer> patchSize = new JComboBox<>(new Integer[]{8, 16, 32, 64, 128, 256, 512});
                resolution.setSelectedItem(quads);
                patchSize.setSelectedItem(patch);
                JTextField widthField = new JTextField(Float.toString(width));
                JTextField depthField = new JTextField(Float.toString(depth));
                boolean worldTerrain = request.getRootNode() instanceof com.jme3.scene.world.WorldNode;
                widthField.setEnabled(!worldTerrain);
                depthField.setEnabled(!worldTerrain);
                JPanel form = new JPanel(new java.awt.BorderLayout(0, 12));
                JPanel fields = new JPanel(new java.awt.GridLayout(0, 2, 12, 8));
                fields.add(new JLabel(TerrainMessages.text("quads")));
                fields.add(resolution);
                fields.add(new JLabel(TerrainMessages.text("patch")));
                fields.add(patchSize);
                fields.add(new JLabel(TerrainMessages.text("width")));
                fields.add(widthField);
                fields.add(new JLabel(TerrainMessages.text("depth")));
                fields.add(depthField);
                form.add(fields, java.awt.BorderLayout.NORTH);
                JTextArea hint = new JTextArea(TerrainMessages.text(worldTerrain ? "worldRebuildHint" : "rebuildHint"));
                hint.setLineWrap(true);
                hint.setWrapStyleWord(true);
                hint.setOpaque(false);
                hint.setEditable(false);
                hint.setColumns(45);
                hint.setRows(4);
                form.add(hint, java.awt.BorderLayout.CENTER);
                if (DialogDisplayer.getDefault().notify(new NotifyDescriptor.Confirmation(form,
                        TerrainMessages.text("rebuildTitle"), NotifyDescriptor.OK_CANCEL_OPTION))
                        != NotifyDescriptor.OK_OPTION) {
                    return;
                }
                final float newWidth;
                final float newDepth;
                try {
                    newWidth = Float.parseFloat(widthField.getText().trim());
                    newDepth = Float.parseFloat(depthField.getText().trim());
                } catch (NumberFormatException exception) {
                    DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                            TerrainMessages.text("rebuildFailed") + exception.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
                    return;
                }
                button.setEnabled(false);
                int newQuads = (Integer) resolution.getSelectedItem();
                int newPatch = (Integer) patchSize.getSelectedItem();
                SceneApplication app = SceneApplication.getApplication();
                app.enqueue(() -> {
                    try {
                        if (editorController != controller || currentRequest != request || terrain.getParent() == null) {
                            return null;
                        }
                        if (toolController != null) {
                            toolController.doTerrainEditToolActionEnded();
                        }
                        if (request.getRootNode() instanceof com.jme3.scene.world.WorldNode world) {
                            rebuildWorldTerrain(world, terrain, newQuads, newPatch, controller, request, button);
                            return null;
                        }
                        var replacement = TerrainRebuildEdit.build(terrain, newQuads, newPatch,
                                newWidth, newDepth, app.getCamera());
                        if (editorController != controller || currentRequest != request) {
                            return null;
                        }
                        TerrainRebuildEdit edit = new TerrainRebuildEdit(terrain, replacement, incoming -> {
                            controller.setTerrainTarget(incoming);
                            controller.setNeedsSave(true);
                            app.resetPhysicsPreview();
                            SwingUtilities.invokeLater(() -> {
                                request.getJmeNode().refresh(true);
                                if (editorController == controller && currentRequest == request) {
                                    terrainModButtonGroup.clearSelection();
                                    sceneOpened(request);
                                }
                            });
                        });
                        edit.sceneRedo();
                        com.jme3.gde.core.undoredo.SceneUndoRedoManager undo =
                                Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class);
                        if (undo != null) {
                            undo.addEdit(this, edit);
                        }
                    } catch (Exception exception) {
                        SwingUtilities.invokeLater(() -> button.setEnabled(true));
                        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                                TerrainMessages.text("rebuildFailed") + exception.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
                    } finally {
                        if (!(request.getRootNode() instanceof com.jme3.scene.world.WorldNode)) {
                            SwingUtilities.invokeLater(() -> button.setEnabled(true));
                        }
                    }
                    return null;
                });
            });
            return null;
        });
    }


    private void rebuildWorldTerrain(com.jme3.scene.world.WorldNode world,
            com.jme3.terrain.geomipmap.TerrainQuad selected, int quads, int patch,
            TerrainEditorController controller, SceneRequest request, JButton button) {
        var data = (com.jme3.gde.core.assets.AssetDataObject) request.getDataObject();
        long revision = data.getModificationRevision();
        WorldTerrainRebuild plan = WorldTerrainRebuild.capture(world, selected, quads, patch);
        java.util.concurrent.CompletableFuture.supplyAsync(plan::build).whenComplete((candidates, failure) -> {
            SceneApplication.getApplication().enqueue(() -> {
                try {
                    if (failure != null) {
                        throw new IllegalStateException(failure);
                    }
                    if (editorController != controller || currentRequest != request) {
                        return null;
                    }
                    if (revision != data.getModificationRevision()) {
                        throw new IllegalStateException(TerrainMessages.text("worldRebuildChanged"));
                    }
                    var edit = plan.edit(candidates, incoming -> {
                        controller.setTerrainTarget(incoming);
                        controller.setNeedsSave(true);
                        SceneApplication.getApplication().resetPhysicsPreview();
                        SwingUtilities.invokeLater(() -> {
                            request.getJmeNode().refresh(true);
                            if (editorController == controller && currentRequest == request) {
                                reinitTextureTable();
                            }
                        });
                    });
                    edit.sceneRedo();
                    var undo = Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class);
                    if (undo != null) {
                        undo.addEdit(this, edit);
                    }
                } catch (Exception exception) {
                    DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                            TerrainMessages.text("rebuildFailed") + exception.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
                } finally {
                    SwingUtilities.invokeLater(() -> button.setEnabled(true));
                }
                return null;
            });
        });
    }

    class EntropyCalcProgressMonitor implements ProgressMonitor {

        private ProgressHandle progressHandle;
        private float progress = 0;
        private float max = 0;
        private final Object lock = new Object();

        @Override
        public void incrementProgress(float f) {
            progress += f;
            progressHandle.progress((int) progress);
        }

        @Override
        public void setMonitorMax(float f) {
            max = f;
            if (progressHandle == null) {
                progressHandle = ProgressHandle.createHandle("Calculating terrain entropies...");
                progressHandle.start((int) max);
            }
        }

        @Override
        public float getMonitorMax() {
            return max;
        }

        @Override
        public void progressComplete() {
            progressHandle.finish();
        }
    }

    private void setHintText(String text) {
        hintTextArea.setText(text);
    }

    private void setHintText(TerrainTool tool) {
        if (tool != null) {
            hintTextArea.setText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, tool.getToolHintTextKey()));
        } else {
            hintTextArea.setText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.toolHint.default"));
        }
        
        // show/hide the extra tool variables scroll pane
        if (insideToolSettings != null) {
            insideToolSettings.setVisible(false);
            toolSettingsPanel.remove(insideToolSettings);
            insideToolSettings = null;
        }

        if (tool != null) {
            if (tool.getClass() == RoughTerrainTool.class) {
                if (roughTerrainButton.isSelected()) {
                    toolSettingsPanel.add(fractalBrushPanel);
                    insideToolSettings = fractalBrushPanel;
                }
            } else if (tool.getClass() == LevelTerrainTool.class) {
                if (levelTerrainButton.isSelected()) {
                    toolSettingsPanel.add(levelBrushPanel);
                    insideToolSettings = levelBrushPanel;
                }
            } else if (tool.getClass() == SlopeTerrainTool.class) {
                if (slopeTerrainButton.isSelected()) {
                    toolSettingsPanel.add(slopeBrushPanel);
                    insideToolSettings = slopeBrushPanel;
                }
            }
        }
        
        if (insideToolSettings != null)
            insideToolSettings.setVisible(true);
        
        toolSettingsPanel.validate();
        validate();
        
    }

    /** This method is called from within the constructor to
     * initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is
     * always regenerated by the Form Editor.
     */
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        terrainModButtonGroup = new ToggleButtonGroup();
        textureFileChooser = new javax.swing.JFileChooser();
        levelBrushPanel = new javax.swing.JPanel();
        levelPrecisionCheckbox = new javax.swing.JCheckBox();
        jLabel6 = new javax.swing.JLabel();
        levelAbsoluteCheckbox = new javax.swing.JCheckBox();
        levelAbsoluteHeightField = new javax.swing.JFormattedTextField(NumberFormat.getInstance());
        fractalBrushPanel = new javax.swing.JPanel();
        jLabel3 = new javax.swing.JLabel();
        lacunarityField = new javax.swing.JTextField();
        jLabel4 = new javax.swing.JLabel();
        octavesField = new javax.swing.JTextField();
        scaleLabel = new javax.swing.JLabel();
        scaleField = new javax.swing.JTextField();
        slopeBrushPanel = new javax.swing.JPanel();
        slopePrecisionCheckbox = new javax.swing.JCheckBox();
        slopeLockCheckbox = new javax.swing.JCheckBox();
        jToolBar1 = new javax.swing.JToolBar();
        createTerrainButton = new javax.swing.JButton();
        jSeparator1 = new javax.swing.JToolBar.Separator();
        raiseTerrainButton = new javax.swing.JToggleButton();
        smoothTerrainButton = new javax.swing.JToggleButton();
        roughTerrainButton = new javax.swing.JToggleButton();
        levelTerrainButton = new javax.swing.JToggleButton();
        slopeTerrainButton = new javax.swing.JToggleButton();
        jSeparator2 = new javax.swing.JToolBar.Separator();
        addTextureButton = new javax.swing.JButton();
        removeTextureButton = new javax.swing.JButton();
        paintButton = new javax.swing.JToggleButton();
        jSeparator3 = new javax.swing.JToolBar.Separator();
        radiusLabel = new javax.swing.JLabel();
        radiusSlider = new javax.swing.JSlider();
        heightLabel = new javax.swing.JLabel();
        heightSlider = new javax.swing.JSlider();
        toolSettingsPanel = new javax.swing.JPanel();
        paintingPanel = new javax.swing.JPanel();
        jScrollPane2 = new javax.swing.JScrollPane();
        textureTable = new javax.swing.JTable();
        remainingTexTitleLabel = new javax.swing.JLabel();
        remainingTexturesLabel = new javax.swing.JLabel();
        jPanel2 = new javax.swing.JPanel();
        shininessField = new javax.swing.JTextField();
        jLabel1 = new javax.swing.JLabel();
        triPlanarCheckBox = new javax.swing.JCheckBox();
        hintPanel = new javax.swing.JPanel();
        jScrollPane1 = new javax.swing.JScrollPane();
        hintTextArea = new javax.swing.JTextArea();

        textureFileChooser.setApproveButtonText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.textureFileChooser.approveButtonText_1")); // NOI18N
        textureFileChooser.setCurrentDirectory(new java.io.File("/Users/darki/assets/Textures"));
        textureFileChooser.setDialogTitle(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.textureFileChooser.dialogTitle_1")); // NOI18N
        textureFileChooser.setFileFilter(new ImageFilter());

        levelBrushPanel.setBackground(new java.awt.Color(204, 204, 204));
        levelBrushPanel.setOpaque(false);
        levelBrushPanel.setLayout(new java.awt.GridLayout(3, 2));

        org.openide.awt.Mnemonics.setLocalizedText(levelPrecisionCheckbox, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.PrecisionCheckbox.text")); // NOI18N
        levelPrecisionCheckbox.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.PrecisionCheckbox.tooltip")); // NOI18N
        levelPrecisionCheckbox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                levelPrecisionCheckboxActionPerformed(evt);
            }
        });
        levelBrushPanel.add(levelPrecisionCheckbox);

        org.openide.awt.Mnemonics.setLocalizedText(jLabel6, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.jLabel6.text")); // NOI18N
        levelBrushPanel.add(jLabel6);

        org.openide.awt.Mnemonics.setLocalizedText(levelAbsoluteCheckbox, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.AbsoluteCheckbox.text")); // NOI18N
        levelAbsoluteCheckbox.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.AbsoluteCheckbox.tooltip")); // NOI18N
        levelAbsoluteCheckbox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                levelAbsoluteCheckboxActionPerformed(evt);
            }
        });
        levelBrushPanel.add(levelAbsoluteCheckbox);

        levelAbsoluteHeightField.setText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.levelAbsoluteHeightField.text")); // NOI18N
        levelAbsoluteHeightField.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyTyped(java.awt.event.KeyEvent evt) {
                levelAbsoluteHeightFieldKeyTyped(evt);
            }
        });
        levelBrushPanel.add(levelAbsoluteHeightField);

        fractalBrushPanel.setBackground(new java.awt.Color(204, 204, 204));
        fractalBrushPanel.setOpaque(false);
        fractalBrushPanel.setLayout(new java.awt.GridLayout(3, 2));

        org.openide.awt.Mnemonics.setLocalizedText(jLabel3, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.jLabel3.text")); // NOI18N
        jLabel3.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.jLabel3.toolTipText")); // NOI18N
        fractalBrushPanel.add(jLabel3);

        lacunarityField.setText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.lacunarityField.text")); // NOI18N
        lacunarityField.setInputVerifier(new NumberInputVerifier());
        lacunarityField.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                lacunarityFieldActionPerformed(evt);
            }
        });
        lacunarityField.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyTyped(java.awt.event.KeyEvent evt) {
                lacunarityFieldKeyTyped(evt);
            }
        });
        fractalBrushPanel.add(lacunarityField);

        org.openide.awt.Mnemonics.setLocalizedText(jLabel4, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.jLabel4.text")); // NOI18N
        jLabel4.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.jLabel4.toolTipText")); // NOI18N
        fractalBrushPanel.add(jLabel4);

        octavesField.setText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.octavesField.text")); // NOI18N
        octavesField.setInputVerifier(new NumberInputVerifier());
        octavesField.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                octavesFieldActionPerformed(evt);
            }
        });
        octavesField.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyTyped(java.awt.event.KeyEvent evt) {
                octavesFieldKeyTyped(evt);
            }
        });
        fractalBrushPanel.add(octavesField);

        org.openide.awt.Mnemonics.setLocalizedText(scaleLabel, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.scaleLabel.text")); // NOI18N
        scaleLabel.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.scaleLabel.toolTipText")); // NOI18N
        fractalBrushPanel.add(scaleLabel);

        scaleField.setText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.scaleField.text")); // NOI18N
        scaleField.setInputVerifier(new NumberInputVerifier());
        scaleField.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                scaleFieldActionPerformed(evt);
            }
        });
        scaleField.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyTyped(java.awt.event.KeyEvent evt) {
                scaleFieldKeyTyped(evt);
            }
        });
        fractalBrushPanel.add(scaleField);

        slopeBrushPanel.setBackground(new java.awt.Color(204, 204, 204));
        slopeBrushPanel.setOpaque(false);
        slopeBrushPanel.setLayout(new java.awt.GridLayout(3, 2));

        org.openide.awt.Mnemonics.setLocalizedText(slopePrecisionCheckbox, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.PrecisionCheckbox.text")); // NOI18N
        slopePrecisionCheckbox.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.PrecisionCheckbox.tooltip")); // NOI18N
        slopePrecisionCheckbox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                slopePrecisionCheckboxActionPerformed(evt);
            }
        });
        slopeBrushPanel.add(slopePrecisionCheckbox);

        org.openide.awt.Mnemonics.setLocalizedText(slopeLockCheckbox, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.slopeLockCheckbox.text")); // NOI18N
        slopeLockCheckbox.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.slopeLockCheckbox.tooltip")); // NOI18N
        slopeLockCheckbox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                slopeLockCheckboxActionPerformed(evt);
            }
        });
        slopeBrushPanel.add(slopeLockCheckbox);

        jToolBar1.setFloatable(false);
        jToolBar1.setRollover(true);
        jToolBar1.setOpaque(false);

        createTerrainButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/terraineditor/icon_terrain-new.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(createTerrainButton, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.createTerrainButton.text")); // NOI18N
        createTerrainButton.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.createTerrainButton.toolTipText")); // NOI18N
        createTerrainButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                createTerrainButtonActionPerformed(evt);
            }
        });
        jToolBar1.add(createTerrainButton);
        jToolBar1.add(jSeparator1);

        terrainModButtonGroup.add(raiseTerrainButton);
        raiseTerrainButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/terraineditor/icon_terrain-up.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(raiseTerrainButton, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.raiseTerrainButton.text")); // NOI18N
        raiseTerrainButton.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.raiseTerrainButton.toolTipText")); // NOI18N
        raiseTerrainButton.setActionCommand(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.raiseTerrainButton.actionCommand")); // NOI18N
        raiseTerrainButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                raiseTerrainButtonActionPerformed(evt);
            }
        });
        jToolBar1.add(raiseTerrainButton);

        terrainModButtonGroup.add(smoothTerrainButton);
        smoothTerrainButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/terraineditor/icon_terrain-smooth.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(smoothTerrainButton, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.smoothTerrainButton.text")); // NOI18N
        smoothTerrainButton.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.smoothTerrainButton.toolTipText")); // NOI18N
        smoothTerrainButton.setActionCommand(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.smoothTerrainButton.actionCommand")); // NOI18N
        smoothTerrainButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                smoothTerrainButtonActionPerformed(evt);
            }
        });
        jToolBar1.add(smoothTerrainButton);

        terrainModButtonGroup.add(roughTerrainButton);
        roughTerrainButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/terraineditor/icon_terrain-rough.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(roughTerrainButton, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.roughTerrainButton.text")); // NOI18N
        roughTerrainButton.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.roughTerrainButton.toolTipText")); // NOI18N
        roughTerrainButton.setActionCommand(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.roughTerrainButton.actionCommand")); // NOI18N
        roughTerrainButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                roughTerrainButtonActionPerformed(evt);
            }
        });
        jToolBar1.add(roughTerrainButton);

        terrainModButtonGroup.add(levelTerrainButton);
        levelTerrainButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/terraineditor/icon_terrain-level.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(levelTerrainButton, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.levelTerrainButton.text")); // NOI18N
        levelTerrainButton.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.levelTerrainButton.toolTipText")); // NOI18N
        levelTerrainButton.setFocusable(false);
        levelTerrainButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        levelTerrainButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        levelTerrainButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                levelTerrainButtonActionPerformed(evt);
            }
        });
        jToolBar1.add(levelTerrainButton);

        terrainModButtonGroup.add(slopeTerrainButton);
        slopeTerrainButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/terraineditor/icon_terrain-slope.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(slopeTerrainButton, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.slopeTerrainButton.text")); // NOI18N
        slopeTerrainButton.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.slopeTerrainButton.toolTipText")); // NOI18N
        slopeTerrainButton.setFocusable(false);
        slopeTerrainButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        slopeTerrainButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        slopeTerrainButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                slopeTerrainButtonActionPerformed(evt);
            }
        });
        jToolBar1.add(slopeTerrainButton);
        jToolBar1.add(jSeparator2);

        addTextureButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/terraineditor/icon_terrain-add-texture.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(addTextureButton, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.addTextureButton.text")); // NOI18N
        addTextureButton.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.addTextureButton.toolTipText")); // NOI18N
        addTextureButton.setBorderPainted(false);
        addTextureButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                addTextureButtonActionPerformed(evt);
            }
        });
        jToolBar1.add(addTextureButton);

        removeTextureButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/terraineditor/icon_terrain-remove-texture.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(removeTextureButton, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.removeTextureButton.text")); // NOI18N
        removeTextureButton.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.removeTextureButton.toolTipText")); // NOI18N
        removeTextureButton.setBorderPainted(false);
        removeTextureButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                removeTextureButtonActionPerformed(evt);
            }
        });
        jToolBar1.add(removeTextureButton);

        terrainModButtonGroup.add(paintButton);
        paintButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/terraineditor/icon_terrain-paint-circle.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(paintButton, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.paintButton.text")); // NOI18N
        paintButton.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.paintButton.toolTipText")); // NOI18N
        paintButton.setFocusable(false);
        paintButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        paintButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        paintButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                paintButtonActionPerformed(evt);
            }
        });
        jToolBar1.add(paintButton);
        jToolBar1.add(jSeparator3);

        org.openide.awt.Mnemonics.setLocalizedText(radiusLabel, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.radiusLabel.text")); // NOI18N
        jToolBar1.add(radiusLabel);

        radiusSlider.setMajorTickSpacing(10);
        radiusSlider.setMinorTickSpacing(5);
        radiusSlider.setPaintTicks(true);
        radiusSlider.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.radiusSlider.toolTipText")); // NOI18N
        radiusSlider.setValue(5);
        radiusSlider.addChangeListener(new javax.swing.event.ChangeListener() {
            public void stateChanged(javax.swing.event.ChangeEvent evt) {
                radiusSliderStateChanged(evt);
            }
        });
        jToolBar1.add(radiusSlider);

        org.openide.awt.Mnemonics.setLocalizedText(heightLabel, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.heightLabel.text")); // NOI18N
        jToolBar1.add(heightLabel);

        heightSlider.setMajorTickSpacing(20);
        heightSlider.setMaximum(200);
        heightSlider.setPaintTicks(true);
        heightSlider.addChangeListener(new javax.swing.event.ChangeListener() {
            public void stateChanged(javax.swing.event.ChangeEvent evt) {
                heightSliderStateChanged(evt);
            }
        });
        jToolBar1.add(heightSlider);

        toolSettingsPanel.setBorder(javax.swing.BorderFactory.createTitledBorder(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.toolSettingsPanel.border.title"))); // NOI18N
        toolSettingsPanel.setOpaque(false);
        toolSettingsPanel.setLayout(new java.awt.FlowLayout(java.awt.FlowLayout.CENTER, 0, 0));

        paintingPanel.setBorder(javax.swing.BorderFactory.createTitledBorder(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.paintingPanel.border.title"))); // NOI18N
        paintingPanel.setOpaque(false);

        textureTable.setModel(new TextureTableModel());
        textureTable.setAutoResizeMode(javax.swing.JTable.AUTO_RESIZE_OFF);
        textureTable.setCellEditor(new TextureCellRendererEditor());
        textureTable.setColumnSelectionAllowed(true);
        textureTable.setSelectionModel(new TableSelectionModel());
        textureTable.getTableHeader().setReorderingAllowed(false);
        jScrollPane2.setViewportView(textureTable);
        textureTable.getColumnModel().getSelectionModel().setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);

        org.openide.awt.Mnemonics.setLocalizedText(remainingTexTitleLabel, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.remainingTexTitleLabel.text")); // NOI18N

        org.openide.awt.Mnemonics.setLocalizedText(remainingTexturesLabel, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.remainingTexturesLabel.text")); // NOI18N

        javax.swing.GroupLayout paintingPanelLayout = new javax.swing.GroupLayout(paintingPanel);
        paintingPanel.setLayout(paintingPanelLayout);
        paintingPanelLayout.setHorizontalGroup(
            paintingPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(paintingPanelLayout.createSequentialGroup()
                .addComponent(remainingTexTitleLabel)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(remainingTexturesLabel, javax.swing.GroupLayout.PREFERRED_SIZE, 24, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addContainerGap())
            .addComponent(jScrollPane2, javax.swing.GroupLayout.DEFAULT_SIZE, 281, Short.MAX_VALUE)
        );
        paintingPanelLayout.setVerticalGroup(
            paintingPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, paintingPanelLayout.createSequentialGroup()
                .addComponent(jScrollPane2, javax.swing.GroupLayout.DEFAULT_SIZE, 85, Short.MAX_VALUE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(paintingPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(remainingTexTitleLabel)
                    .addComponent(remainingTexturesLabel)))
        );

        jPanel2.setBorder(javax.swing.BorderFactory.createTitledBorder(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.jPanel2.border.title"))); // NOI18N
        jPanel2.setOpaque(false);

        shininessField.setText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.shininessField.text")); // NOI18N
        shininessField.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.shininessField.toolTipText")); // NOI18N
        shininessField.setInputVerifier(new ShininessVerifier());
        shininessField.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                shininessFieldActionPerformed(evt);
            }
        });
        shininessField.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyTyped(java.awt.event.KeyEvent evt) {
                shininessFieldKeyTyped(evt);
            }
        });

        org.openide.awt.Mnemonics.setLocalizedText(jLabel1, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.jLabel1.text")); // NOI18N

        org.openide.awt.Mnemonics.setLocalizedText(triPlanarCheckBox, org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.triPlanarCheckBox.text")); // NOI18N
        triPlanarCheckBox.setToolTipText(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.triPlanarCheckBox.toolTipText")); // NOI18N
        triPlanarCheckBox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                triPlanarCheckBoxActionPerformed(evt);
            }
        });

        javax.swing.GroupLayout jPanel2Layout = new javax.swing.GroupLayout(jPanel2);
        jPanel2.setLayout(jPanel2Layout);
        jPanel2Layout.setHorizontalGroup(
            jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(jPanel2Layout.createSequentialGroup()
                .addComponent(shininessField, javax.swing.GroupLayout.PREFERRED_SIZE, 41, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(jLabel1, javax.swing.GroupLayout.DEFAULT_SIZE, 66, Short.MAX_VALUE))
            .addComponent(triPlanarCheckBox, javax.swing.GroupLayout.DEFAULT_SIZE, 111, Short.MAX_VALUE)
        );
        jPanel2Layout.setVerticalGroup(
            jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(jPanel2Layout.createSequentialGroup()
                .addComponent(triPlanarCheckBox)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(shininessField, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(jLabel1))
                .addContainerGap())
        );

        hintPanel.setBorder(javax.swing.BorderFactory.createTitledBorder(org.openide.util.NbBundle.getMessage(TerrainEditorTopComponent.class, "TerrainEditorTopComponent.hintPanel.border.title"))); // NOI18N
        hintPanel.setOpaque(false);

        hintTextArea.setEditable(false);
        hintTextArea.setColumns(20);
        hintTextArea.setLineWrap(true);
        hintTextArea.setRows(2);
        hintTextArea.setTabSize(4);
        hintTextArea.setWrapStyleWord(true);
        hintTextArea.setFocusable(false);
        hintTextArea.setRequestFocusEnabled(false);
        jScrollPane1.setViewportView(hintTextArea);

        javax.swing.GroupLayout hintPanelLayout = new javax.swing.GroupLayout(hintPanel);
        hintPanel.setLayout(hintPanelLayout);
        hintPanelLayout.setHorizontalGroup(
            hintPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 361, Short.MAX_VALUE)
        );
        hintPanelLayout.setVerticalGroup(
            hintPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 105, Short.MAX_VALUE)
        );

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addComponent(toolSettingsPanel, javax.swing.GroupLayout.PREFERRED_SIZE, 208, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(paintingPanel, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(jPanel2, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(hintPanel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
            .addComponent(jToolBar1, javax.swing.GroupLayout.DEFAULT_SIZE, 1015, Short.MAX_VALUE)
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addComponent(jToolBar1, javax.swing.GroupLayout.PREFERRED_SIZE, 27, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.TRAILING)
                    .addComponent(hintPanel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(paintingPanel, javax.swing.GroupLayout.Alignment.LEADING, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(toolSettingsPanel, javax.swing.GroupLayout.Alignment.LEADING, javax.swing.GroupLayout.DEFAULT_SIZE, 132, Short.MAX_VALUE)
                    .addComponent(jPanel2, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)))
        );
    }// </editor-fold>//GEN-END:initComponents

    private void createTerrainButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_createTerrainButtonActionPerformed
        addSpatial("Terrain");
    }//GEN-LAST:event_createTerrainButtonActionPerformed

    private void raiseTerrainButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_raiseTerrainButtonActionPerformed

        //toolController.setShowGrid(true);

        if (raiseTerrainButton.isSelected()) {
            RaiseTerrainTool tool = new RaiseTerrainTool();
            toolController.setTerrainEditButtonState(tool);
            setHintText(tool);
        } else {
            toolController.setTerrainEditButtonState(null);
            setHintText((TerrainTool) null);
        }
    }//GEN-LAST:event_raiseTerrainButtonActionPerformed

    private void addTextureButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_addTextureButtonActionPerformed
        if (editorController == null) {
            return;
        }
        int index = getTableModel().getRowCount(); // get the last row
        addNewTextureLayer(index);
        //  editorController.enableTextureButtons();
    }//GEN-LAST:event_addTextureButtonActionPerformed

    protected void enableAddTextureButton(boolean enabled) {
        addTextureButton.setEnabled(enabled);
    }

    protected void enableRemoveTextureButton(boolean enabled) {
        removeTextureButton.setEnabled(enabled);
    }

    protected void updateTextureCountLabel(int count) {
        remainingTexturesLabel.setText("Free texture slots: " + count);
    }

    protected void setAddNormalTextureEnabled(boolean enabled) {
        availableNormalTextures = enabled;
    }

    private void removeTextureButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_removeTextureButtonActionPerformed
        if (editorController == null) {
            return;
        }
        if (getTableModel().getRowCount() == 0) {
            return;
        }
        int index = getTableModel().getRowCount() - 1; // get the last row
        removeTextureLayer(index);
        for (int column : new int[]{1, 2, 6, 7}) {
            JButton removed = buttons.remove(index + "-" + column);
            if (texturePreviews != null && removed != null) {
                texturePreviews.remove(removed);
            }
        }
    }//GEN-LAST:event_removeTextureButtonActionPerformed

    private void paintButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_paintButtonActionPerformed
        if (paintButton.isSelected()) {
            PaintTerrainTool tool = new PaintTerrainTool(editorController);
            toolController.setTerrainEditButtonState(tool);
            setHintText(tool);
        } else {
            toolController.setTerrainEditButtonState(null);
            setHintText((TerrainTool) null);
        }
    }//GEN-LAST:event_paintButtonActionPerformed

    private void triPlanarCheckBoxActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_triPlanarCheckBoxActionPerformed
        boolean selected = triPlanarCheckBox.isSelected();
        mutateTerrain(controller -> controller.setTriPlanarEnabled(selected));
        if (triPlanarCheckBox.isSelected()) {
            setHintText("Make sure your scale is a power of 2, (1/2^n), when in tri-planar mode");
        }
    }//GEN-LAST:event_triPlanarCheckBoxActionPerformed

    private void levelTerrainButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_levelTerrainButtonActionPerformed
        if (levelTerrainButton.isSelected()) {
            LevelTerrainTool tool = new LevelTerrainTool();
            toolController.setTerrainEditButtonState(tool);
            updateLevelToolParams();
            setHintText(tool);
        } else {
            toolController.setTerrainEditButtonState(null);
            setHintText((TerrainTool) null);
        }
    }//GEN-LAST:event_levelTerrainButtonActionPerformed

    private void radiusSliderStateChanged(javax.swing.event.ChangeEvent evt) {//GEN-FIRST:event_radiusSliderStateChanged
        if (toolController != null) {
            toolController.setHeightToolRadius((float) radiusSlider.getValue() / (float) radiusSlider.getMaximum());
        }
    }//GEN-LAST:event_radiusSliderStateChanged

    private void heightSliderStateChanged(javax.swing.event.ChangeEvent evt) {//GEN-FIRST:event_heightSliderStateChanged
        if (toolController != null) {
            toolController.setHeightToolHeight((float) heightSlider.getValue() / (float) heightSlider.getMaximum());
        }
    }//GEN-LAST:event_heightSliderStateChanged

    private void smoothTerrainButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_smoothTerrainButtonActionPerformed
        if (smoothTerrainButton.isSelected()) {
            SmoothTerrainTool tool = new SmoothTerrainTool();
            toolController.setTerrainEditButtonState(tool);
            setHintText(tool);
        } else {
            toolController.setTerrainEditButtonState(null);
            setHintText((TerrainTool) null);
        }
    }//GEN-LAST:event_smoothTerrainButtonActionPerformed

    private void shininessFieldActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_shininessFieldActionPerformed
        try {
            Float f = Float.valueOf(shininessField.getText());
            editorController.setShininess(Math.max(0, f));
        } catch (Exception e) {
            Logger.getLogger(TerrainEditorTopComponent.class.getName()).log(Level.WARNING,
                    "Error accessing shininess field in terrain material.", e);
        }
        
    }//GEN-LAST:event_shininessFieldActionPerformed

    private void shininessFieldKeyTyped(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_shininessFieldKeyTyped
        if (KeyEvent.VK_ENTER == evt.getKeyCode() ||
            KeyEvent.VK_TAB == evt.getKeyCode() ){
            shininessFieldActionPerformed(null);
        }
    }//GEN-LAST:event_shininessFieldKeyTyped

    private void octavesFieldActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_octavesFieldActionPerformed
        // TODO add your handling code here:
    }//GEN-LAST:event_octavesFieldActionPerformed

    private void roughTerrainButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_roughTerrainButtonActionPerformed
        if (roughTerrainButton.isSelected()) {
            RoughTerrainTool tool = new RoughTerrainTool();
            toolController.setTerrainEditButtonState(tool);
            updateRoughenFractalToolParams();
            setHintText(tool);
        } else {
            toolController.setTerrainEditButtonState(null);
            setHintText((TerrainTool) null);
        }
    }//GEN-LAST:event_roughTerrainButtonActionPerformed

    private void lacunarityFieldKeyTyped(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_lacunarityFieldKeyTyped
        updateRoughenFractalToolParams();
    }//GEN-LAST:event_lacunarityFieldKeyTyped

    private void octavesFieldKeyTyped(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_octavesFieldKeyTyped
        updateRoughenFractalToolParams();
    }//GEN-LAST:event_octavesFieldKeyTyped

    private void scaleFieldKeyTyped(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_scaleFieldKeyTyped
        updateRoughenFractalToolParams();
    }//GEN-LAST:event_scaleFieldKeyTyped

    private void lacunarityFieldActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_lacunarityFieldActionPerformed
        // TODO add your handling code here:
    }//GEN-LAST:event_lacunarityFieldActionPerformed

    private void scaleFieldActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_scaleFieldActionPerformed
        // TODO add your handling code here:
    }//GEN-LAST:event_scaleFieldActionPerformed

    private void slopeTerrainButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_slopeTerrainButtonActionPerformed
        if (slopeTerrainButton.isSelected()) {
            SlopeTerrainTool tool = new SlopeTerrainTool();
            toolController.setTerrainEditButtonState(tool);
            updateSlopeToolParams();
            setHintText(tool);
        } else {
            toolController.setTerrainEditButtonState(null);
            setHintText((TerrainTool) null);
        }
    }//GEN-LAST:event_slopeTerrainButtonActionPerformed

    private void levelPrecisionCheckboxActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_levelPrecisionCheckboxActionPerformed
        updateLevelToolParams();
    }//GEN-LAST:event_levelPrecisionCheckboxActionPerformed

    private void levelAbsoluteHeightFieldKeyTyped(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_levelAbsoluteHeightFieldKeyTyped
        updateLevelToolParams();
    }//GEN-LAST:event_levelAbsoluteHeightFieldKeyTyped

    private void slopePrecisionCheckboxActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_slopePrecisionCheckboxActionPerformed
        updateSlopeToolParams();
    }//GEN-LAST:event_slopePrecisionCheckboxActionPerformed

    private void slopeLockCheckboxActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_slopeLockCheckboxActionPerformed
        updateSlopeToolParams();
    }//GEN-LAST:event_slopeLockCheckboxActionPerformed

    private void levelAbsoluteCheckboxActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_levelAbsoluteCheckboxActionPerformed
        updateLevelToolParams();
        levelAbsoluteHeightField.setEnabled(levelAbsoluteCheckbox.isEnabled());
    }//GEN-LAST:event_levelAbsoluteCheckboxActionPerformed

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JButton addTextureButton;
    private javax.swing.JButton createTerrainButton;
    private javax.swing.JPanel fractalBrushPanel;
    private javax.swing.JLabel heightLabel;
    private javax.swing.JSlider heightSlider;
    private javax.swing.JPanel hintPanel;
    private javax.swing.JTextArea hintTextArea;
    private javax.swing.JLabel jLabel1;
    private javax.swing.JLabel jLabel3;
    private javax.swing.JLabel jLabel4;
    private javax.swing.JLabel jLabel6;
    private javax.swing.JPanel jPanel2;
    private javax.swing.JScrollPane jScrollPane1;
    private javax.swing.JScrollPane jScrollPane2;
    private javax.swing.JToolBar.Separator jSeparator1;
    private javax.swing.JToolBar.Separator jSeparator2;
    private javax.swing.JToolBar.Separator jSeparator3;
    private javax.swing.JToolBar jToolBar1;
    private javax.swing.JTextField lacunarityField;
    private javax.swing.JCheckBox levelAbsoluteCheckbox;
    private javax.swing.JFormattedTextField levelAbsoluteHeightField;
    private javax.swing.JPanel levelBrushPanel;
    private javax.swing.JCheckBox levelPrecisionCheckbox;
    private javax.swing.JToggleButton levelTerrainButton;
    private javax.swing.JTextField octavesField;
    private javax.swing.JToggleButton paintButton;
    private javax.swing.JPanel paintingPanel;
    private javax.swing.JLabel radiusLabel;
    private javax.swing.JSlider radiusSlider;
    private javax.swing.JToggleButton raiseTerrainButton;
    private javax.swing.JLabel remainingTexTitleLabel;
    private javax.swing.JLabel remainingTexturesLabel;
    private javax.swing.JButton removeTextureButton;
    private javax.swing.JToggleButton roughTerrainButton;
    private javax.swing.JTextField scaleField;
    private javax.swing.JLabel scaleLabel;
    private javax.swing.JTextField shininessField;
    private javax.swing.JPanel slopeBrushPanel;
    private javax.swing.JCheckBox slopeLockCheckbox;
    private javax.swing.JCheckBox slopePrecisionCheckbox;
    private javax.swing.JToggleButton slopeTerrainButton;
    private javax.swing.JToggleButton smoothTerrainButton;
    private javax.swing.ButtonGroup terrainModButtonGroup;
    private javax.swing.JFileChooser textureFileChooser;
    private javax.swing.JTable textureTable;
    private javax.swing.JPanel toolSettingsPanel;
    private javax.swing.JCheckBox triPlanarCheckBox;
    // End of variables declaration//GEN-END:variables

    /**
     * Validate text fields for Float number values
     */
    protected class NumberInputVerifier extends InputVerifier {
        @Override
        public boolean verify(JComponent input) {
            try {
                javax.swing.JTextField textField = (javax.swing.JTextField)input;
                String a=textField.getText();
                Float.valueOf(a);
            }
            catch (NumberFormatException e) {
                Toolkit.getDefaultToolkit().beep();
                return false;
            }
            return true;
        }
    }
    
    private class ShininessVerifier extends InputVerifier {
        @Override
        public boolean verify(JComponent input) {
            if (input instanceof javax.swing.JTextField) {
                String text = ((javax.swing.JTextField)input).getText();
                try {
                    Float f = Float.valueOf(text);
                    if (f > 0)
                        return true;
                } catch (Exception e) {
                    Toolkit.getDefaultToolkit().beep();
                    return false;
                }
            }
            return false;
        }
        
    }
    
     private void updateSlopeToolParams() {
         SlopeExtraToolParams params = new SlopeExtraToolParams();
         params.precision = slopePrecisionCheckbox.isSelected();
         params.lock = slopeLockCheckbox.isSelected();
         toolController.setExtraToolParams(params);
    }
    
    private void updateLevelToolParams() {
        try {
            LevelExtraToolParams params = new LevelExtraToolParams();
            params.absolute = levelAbsoluteCheckbox.isSelected();
            params.precision = levelPrecisionCheckbox.isSelected();
            params.height = Float.parseFloat(levelAbsoluteHeightField.getText());
            toolController.setExtraToolParams(params);
        } catch (NumberFormatException e) {}
    }
    
    private void updateRoughenFractalToolParams() {
        try {
            RoughExtraToolParams params = new RoughExtraToolParams();
            //params.amplitude = new Float(amplitudeField.getText());
            //params.frequency = new Float(frequencyField.getText());
            params.lacunarity = Float.parseFloat(lacunarityField.getText());
            params.octaves = Float.parseFloat(octavesField.getText());
            //params.roughness = new Float(roughnessField.getText());
            params.scale = Float.parseFloat(scaleField.getText());
            toolController.setExtraToolParams(params);
            
        } catch (NumberFormatException e) {}
    }
    
    protected void getExtraToolParams() {
        if (toolController.getCurrentTerrainTool() != null) {
            if (toolController.getCurrentTerrainTool().getClass() == RoughTerrainTool.class)
                updateRoughenFractalToolParams();
            else if (toolController.getCurrentTerrainTool().getClass() == LevelTerrainTool.class)
                updateLevelToolParams();
            else if (toolController.getCurrentTerrainTool().getClass() == SlopeTerrainTool.class)
                updateSlopeToolParams();
        }
    }
    
    /**
     * Gets default instance. Do not use directly: reserved for *.settings files only,
     * i.e. deserialization routines; otherwise you could get a non-deserialized instance.
     * To obtain the singleton instance, use {@link #findInstance}.
     */
    public static synchronized TerrainEditorTopComponent getDefault() {
        if (instance == null) {
            instance = new TerrainEditorTopComponent();
        }
        return instance;
    }

    public void addSpatial(final String name) {
        if (selectedSpat == null) {

            Confirmation msg = new NotifyDescriptor.Confirmation(
                    "You must select a Node to add the " + name + " to in the Scene Explorer window",
                    NotifyDescriptor.OK_CANCEL_OPTION,
                    NotifyDescriptor.ERROR_MESSAGE);
            DialogDisplayer.getDefault().notify(msg);
            return;
        }

        final Spatial node = selectedSpat.getLookup().lookup(Spatial.class);
        if (node != null) {
            if (null != name) switch (name) {
                case "Terrain" -> {
                    if (terrainWizard == null) {
                        terrainWizard = new CreateTerrainWizardAction(this);
                    }   terrainWizard.performAction();
                }
                case "Sky", "Skybox" -> {
                    if (skyboxWizard == null) {
                        skyboxWizard = new SkyboxWizardAction(this);
                    }   skyboxWizard.performAction();
                }
                case "Ocean" -> {
                }
                default -> {
                }
            }
        }

    }

    protected void generateTerrain(final WizardDescriptor wizardDescriptor) {
        final Spatial node = selectedSpat.getLookup().lookup(Spatial.class);

        int totalSize = (Integer) wizardDescriptor.getProperty("totalSize");
        int patchSize = (Integer) wizardDescriptor.getProperty("patchSize");
        int alphaTextureSize = (Integer) wizardDescriptor.getProperty("alphaTextureSize");

        float[] heightmapData = null;
        AbstractHeightMap heightmap = (AbstractHeightMap) wizardDescriptor.getProperty("abstractHeightMap");
        if (heightmap != null) {
            heightmap.load(); // can take a while
            heightmapData = heightmap.getHeightMap();
        }

        // eg. Scenes/newScene1.j3o
        String[] split1 = currentRequest.getWindowTitle().split("/");
        String[] split2 = split1[split1.length - 1].split("\\.");

        Terrain terrain = null;
        try {
            terrain = editorController.createTerrain((Node) node,
                    totalSize,
                    patchSize,
                    alphaTextureSize,
                    heightmapData,
                    split2[0],
                    selectedSpat, ((Number) wizardDescriptor.getProperty("vertexSpacing")).floatValue(),
                    Boolean.TRUE.equals(wizardDescriptor.getProperty("legacyMaterial")),
                    heightmap instanceof TerrainTemplate.Heightmap template ? template : null,
                    !Boolean.FALSE.equals(wizardDescriptor.getProperty("advancedMaterial")));
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }

        addSaveNode(selectedSpat);

        editorController.setNeedsSave(true);

        editorController.enableTextureButtons();

        reinitTextureTable(); // update the UI

        refreshSelected();

        //createTerrainButton.setEnabled(false); // only let the user add one terrain

    }

    public void generateSkybox(WizardDescriptor wiz) {

        if (wiz.getProperty("skyCreation") != null) {
            final JmeSpatial explorer = selectedSpat;
            final Node parent = explorer.getLookup().lookup(Node.class);
            SceneApplication.getApplication().enqueue(() -> {
                Spatial sky = com.jme3.gde.terraineditor.sky.AddSkyboxAction.createConfiguredSky(
                        SceneApplication.getApplication().getAssetManager(), wiz);
                parent.attachChild(sky);
                org.openide.util.Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class)
                        .addEdit(this, new com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit() {
                    @Override
                    public void sceneUndo() {
                        sky.removeFromParent();
                    }
                    @Override
                    public void sceneRedo() {
                        parent.attachChild(sky);
                    }
                    @Override
                    public void awtUndo() {
                        editorController.setNeedsSave(true);
                        explorer.refresh(false);
                    }
                    @Override
                    public void awtRedo() {
                        awtUndo();
                    }
                });
                java.awt.EventQueue.invokeLater(() -> {
                    editorController.setNeedsSave(true);
                    explorer.refresh(false);
                });
                return null;
            });
            return;
        }

        Spatial sky = null;
        final Spatial node = selectedSpat.getLookup().lookup(Spatial.class);

        if ((Boolean) wiz.getProperty("multipleTextures")) {
            Texture south = (Texture) wiz.getProperty("textureSouth");
            Texture north = (Texture) wiz.getProperty("textureNorth");
            Texture east = (Texture) wiz.getProperty("textureEast");
            Texture west = (Texture) wiz.getProperty("textureWest");
            Texture top = (Texture) wiz.getProperty("textureTop");
            Texture bottom = (Texture) wiz.getProperty("textureBottom");
            Vector3f normalScale = (Vector3f) wiz.getProperty("normalScale");
            sky = editorController.createSky((Node) node, west, east, north, south, top, bottom, normalScale);
        } else {
            Texture textureSingle = (Texture) wiz.getProperty("textureSingle");
            Vector3f normalScale = (Vector3f) wiz.getProperty("normalScale");
            boolean useSpheremap = (Boolean) wiz.getProperty("useSpheremap");
            sky = editorController.createSky((Node) node, textureSingle, useSpheremap, normalScale);
        }

        editorController.setNeedsSave(true);
        refreshSelected();
    }

    private void refreshSelected() {
        java.awt.EventQueue.invokeLater(new Runnable() {

            @Override
            public void run() {
                if (selectedSpat != null) {
                    selectedSpat.refresh(false);
                }
            }
        });

    }

    /**
     * listener for node selection changes
     */
    @Override
    public void resultChanged(LookupEvent ev) {
        if (currentRequest == null || !currentRequest.isDisplayed()) {
            return;
        }
        Collection<JmeSpatial> items = (Collection<JmeSpatial>) result.allInstances();
        if (items.isEmpty()) {
            selectedSpat = null;
            editorController.setSelectedSpat(null);
        }
        for (JmeSpatial spatial : items) {
            selectSpatial(spatial);
            return;
        }
    }

    private void selectSpatial(JmeSpatial spatial) {
        selectedSpat = spatial;
        editorController.setSelectedSpat(spatial);
        /*if (selectedSpat instanceof JmeTerrainQuad) { //TODO shouldn't be terrainQuad, should be a generic JmeTerrain
        selectedSpat.removeNodeListener(terrainDeletedNodeListener); // remove it if it exists, no way to check if it is there already
        selectedSpat.addNodeListener(terrainDeletedNodeListener); // add it back
        }*/
    }

    /**
     * When the terrain is deleted, enable the 'add terrain' button again
     * and reinitialize the texture table
     */
    private class TerrainNodeListener implements NodeListener {

        @Override
        public void childrenAdded(NodeMemberEvent nme) {
        }

        @Override
        public void childrenRemoved(NodeMemberEvent nme) {
        }

        @Override
        public void childrenReordered(NodeReorderEvent nre) {
        }

        @Override
        public void nodeDestroyed(NodeEvent ne) {
            createTerrainButton.setEnabled(true);
            reinitTextureTable();
        }

        @Override
        public void propertyChange(PropertyChangeEvent evt) {
        }
    }

    /*
     *
     *******************************************************************/
    /**
     * Obtain the TerrainEditorTopComponent instance. Never call {@link #getDefault} directly!
     */
    public static synchronized TerrainEditorTopComponent findInstance() {
        TopComponent win = WindowManager.getDefault().findTopComponent(PREFERRED_ID);
        if (win == null) {
            Logger.getLogger(TerrainEditorTopComponent.class.getName()).warning(
                    "Cannot find " + PREFERRED_ID + " component. It will not be located properly in the window system.");
            return getDefault();
        }
        if (win instanceof TerrainEditorTopComponent) {
            return (TerrainEditorTopComponent) win;
        }
        Logger.getLogger(TerrainEditorTopComponent.class.getName()).warning(
                "There seem to be multiple components with the '" + PREFERRED_ID
                + "' ID. That is a potential source of errors and unexpected behavior.");
        return getDefault();
    }

    @Override
    public int getPersistenceType() {
        return TopComponent.PERSISTENCE_ALWAYS;
    }

    @Override
    public void componentOpened() {
        super.componentOpened();
        if (currentRequest == null) {
            close();
        }
    }

    @Override
    public void componentClosed() {
        super.componentClosed();
        clearLayerPreviews();
        if (currentRequest != null) {
            SceneApplication.getApplication().closeScene(currentRequest);
        }

    }

    @Override
    protected void componentActivated() {
        SceneViewerTopComponent.findInstance().requestVisible();
    }

    void writeProperties(java.util.Properties p) {
        // better to version settings since initial version as advocated at
        // http://wiki.apidesign.org/wiki/PropertyFiles
        p.setProperty("version", "1.0");
        // TODO store your settings
    }

    Object readProperties(java.util.Properties p) {
        if (instance == null) {
            instance = this;
        }
        instance.readPropertiesImpl(p);
        return instance;
    }

    private void readPropertiesImpl(java.util.Properties p) {
        String version = p.getProperty("version");
        // TODO read your settings according to their version
    }

    @Override
    protected String preferredID() {
        return PREFERRED_ID;
    }

    @Override
    public HelpCtx getHelpCtx() {
        return ctx;
    }

    public void openScene(Spatial spat, AssetDataObject file, ProjectAssetManager manager) {
        openScene(spat, file, manager, null);
    }

    /** Opens on EDT, retaining the full scene for saving and targeting the selected terrain. */
    void openScene(Spatial spat, AssetDataObject file, ProjectAssetManager manager, Spatial terrain) {
        if (spat instanceof com.jme3.scene.world.WorldNode world) {
            try {
                com.jme3.gde.core.assets.WorldEditorSupport.prepare(world, file, manager);
            } catch (java.io.IOException failure) {
                com.jme3.gde.core.assets.WorldEditorSupport.error(failure);
                return;
            }
        }
        cleanupControllers();
        SceneApplication.getApplication().addSceneListener(this);
        result.addLookupListener(this);
        //TODO: handle request change
        Node node;
        if (spat instanceof Node) {
            node = (Node) spat;
        } else {
            node = new Node();
            node.attachChild(spat);
        }
        JmeNode jmeNode = NodeUtility.createNode(node, file, false);
        SceneRequest request = new SceneRequest(this, jmeNode, manager);
        request.setDataObject(file);
        request.setHelpCtx(ctx);

        addSaveNode(jmeNode);

        //SceneUndoRedoManager m = Lookup.getDefault().lookup(SceneUndoRedoManager.class);//TODO remove this line

        Logger.getLogger(TerrainEditorTopComponent.class.getName()).log(Level.FINER, "Terrain openScene {0}", file.getName());

        if (editorController != null) {
            editorController.cleanup();
        }
        
        //this.associateLookup( new AbstractLookup(content) ); // for saving alpha images
        
        editorController = new TerrainEditorController(jmeNode, file, this);
        if (terrain != null) {
            editorController.getTerrain(terrain);
        }
        
        
        this.sentRequest = request;
        request.setWindowTitle("TerrainEditor - " + manager.getRelativeAssetPath(file.getPrimaryFile().getPath()));
        request.setToolNode(new Node("TerrainEditorToolNode"));
        SceneApplication.getApplication().openScene(request);

        //terrainDeletedNodeListener = new TerrainNodeListener();
        //editorController.enableTextureButtons();

    }

    // runs on AWT thread now
    @Override
    public void sceneOpened(SceneRequest request) {

        if (request.equals(sentRequest) && editorController != null) {
            currentRequest = request;
            //Logger.getLogger(TerrainEditorTopComponent.class.getName()).finer("Terrain sceneRequested " + request.getWindowTitle());

            setSceneInfo(currentRequest.getJmeNode(), true);

            //editorController.doGetAlphaSaveDataObject(this);

            // if the opened scene has terrain, add it to a save node
            Terrain terrain = (Terrain) editorController.getTerrain(null);
            if (terrain != null) {
                // add the terrain root save node

                ((Node) terrain).setMaterial(terrain.getMaterial(null));
                // it appears when loading the actual applied material on the terrain
                // does not reflect the material that we get from the terrain.

                refreshSelected();
            }

            if (camController != null) {
                camController.disable();
            }
            if (toolController != null) {
                toolController.cleanup();
            }

            Node targetTerrain = editorController.getTerrain(null);
            JmeNode toolRoot = targetTerrain == null || request.getRootNode() instanceof com.jme3.scene.world.WorldNode ? request.getJmeNode()
                    : NodeUtility.createNode(targetTerrain, request.getDataObject(), false);
            toolController = new TerrainToolController(currentRequest.getToolNode(), currentRequest.getManager(), toolRoot);
            camController = new TerrainCameraController(SceneApplication.getApplication().getCamera());
            camController.setMaster(this);
            camController.enable();

            camController.setToolController(toolController);
            camController.setEditorController(editorController);
            toolController.setEditorController(editorController);
            toolController.setCameraController(camController);
            toolController.setTopComponent(this);
            toolController.setBrushRoot(request.getRootNode() instanceof com.jme3.scene.world.WorldNode
                    || targetTerrain == null ? request.getRootNode() : targetTerrain);
            toolController.setBrushSettings(advancedBrushSettings);

            toolController.setHeightToolRadius((float) radiusSlider.getValue() / (float) radiusSlider.getMaximum());
            toolController.setHeightToolHeight((float) heightSlider.getValue() / (float) heightSlider.getMaximum());
            //toolController.setToolMesh(meshForm.isSelected()); // future for adding brush shape

            editorController.setTerrainLodCamera();
            
            reinitTextureTable(); // update the UI
            if (editorController.getTerrain(null) != null) {
                //createTerrainButton.setEnabled(false); // only let the user add one terrain
            }
            fractalBrushPanel.setVisible(false);
        }
    }

    protected synchronized void addDataObject(final DataObjectSaveNode dataObject) {
        java.awt.EventQueue.invokeLater(new Runnable() {

            @Override
            public void run() {
                addSaveNode(dataObject);
            }
        });
    }

    protected void addSaveNode(org.openide.nodes.Node node) {
        setActivatedNodes(new org.openide.nodes.Node[]{node});
    }

    private void setSceneInfo(final JmeNode jmeNode, final boolean active) {
        final TerrainEditorTopComponent inst = this;
     
        if (!active) {
            result.removeLookupListener(inst);
            close();
        } else {
            open();
            requestActive();
        }
    }

    @Override
    public void sceneClosed(SceneRequest request) {
        if (request.equals(currentRequest)) {
            if (sentRequest != null && sentRequest != request && sentRequest.getRequester() == this) {
                // openScene already prepared the replacement controllers for this editor.
                currentRequest = null;
                return;
            }
            setActivatedNodes(new org.openide.nodes.Node[]{});
            SceneApplication.getApplication().removeSceneListener(this);
            currentRequest = null;
            setSceneInfo(null, false);
            cleanupControllers();
        }
    }

    public void previewCreated(PreviewRequest request) {
    }

    private void cleanupControllers() {
        selectedSpat = null;
        if (camController != null) {
            camController.disable();
            camController = null;
        }
        if (toolController != null) {
            toolController.cleanup();
            toolController = null;
        }
        if (editorController != null) {
            editorController.cleanup();
            editorController = null;
        }
        setActivatedNodes(new org.openide.nodes.Node[]{});
    }

    /**
     * re-initialize the texture rows in the texture table to match the given terrain.
     */
    protected void reinitTextureTable() {

        TerrainEditorController controller = editorController;
        if (controller == null || toolController == null) {
            return;
        }
        SceneApplication.getApplication().enqueue(() -> {
            Terrain terrain = (Terrain) controller.getTerrain(null);
            if (terrain == null) {
                SwingUtilities.invokeLater(() -> {
                    if (editorController == controller) {
                        colorTextures.clear();
                        normalTextures.clear();
                        packedSurfaceTextures.clear();
                        heightTextures.clear();
                        clearTextureTable();
                    }
                });
                return null;
            }
            com.jme3.material.Material material = terrain.getMaterial();
            boolean pbr = TerrainMaterialSupport.isPbr(material);
            java.util.List<Object[]> rows = new java.util.ArrayList<>();
            Map<Integer, Texture> colors = new HashMap<>();
            Map<Integer, Texture> normals = new HashMap<>();
            Map<Integer, Texture> packedMaps = new HashMap<>();
            Map<Integer, Texture> heightMaps = new HashMap<>();
            boolean supportsPacked = TerrainMaterialSupport.supportsPackedSurface(material);
            for (int layer = 0; layer < controller.MAX_DIFFUSE; layer++) {
                Texture color = controller.getDiffuseTexture(layer);
                if (color != null) {
                    colors.put(layer, color);
                    normals.put(layer, controller.getNormalMap(layer));
                    if (supportsPacked) {
                        packedMaps.put(layer, controller.getPackedSurfaceMap(layer));
                        heightMaps.put(layer, controller.getHeightMap(layer));
                    }
                    rows.add(new Object[]{"Layer " + (layer + 1), layer, layer,
                        controller.getTextureScale(layer),
                        pbr ? material.getParam("Roughness_" + layer).getValue() : "—",
                        pbr ? material.getParam("Metallic_" + layer).getValue() : "—",
                        supportsPacked ? layer : null, pbr ? layer : null});
                }
            }
            boolean triplanar = controller.isTriPlanarEnabled();
            float shininess = controller.getShininess();
            SwingUtilities.invokeLater(() -> {
                if (editorController != controller) {
                    return;
                }
                int selected = textureTable.getSelectedRow();
                pbrTerrain = pbr;
                packedSurfaceSupported = supportsPacked;
                pbrSettingsButton.setEnabled(pbr);
                layerSettingsButton.setEnabled(pbr && !rows.isEmpty());
                generateDetailButton.setEnabled(pbr && !rows.isEmpty());
                colorTextures.clear();
                colorTextures.putAll(colors);
                normalTextures.clear();
                normalTextures.putAll(normals);
                packedSurfaceTextures.clear();
                packedSurfaceTextures.putAll(packedMaps);
                heightTextures.clear();
                heightTextures.putAll(heightMaps);
                clearLayerPreviews();
                buttons.clear();
                getTableModel().setRowCount(0);
                for (Object[] row : rows) {
                    getTableModel().addRow(row);
                }
                clearTextureRenderers();
                if (!rows.isEmpty()) {
                    textureTable.setRowSelectionInterval(Math.max(0, Math.min(selected, rows.size() - 1)),
                            Math.max(0, Math.min(selected, rows.size() - 1)));
                }
                triPlanarCheckBox.setSelected(triplanar);
                shininessField.setEnabled(!pbr);
                shininessField.setText(Float.toString(shininess));
                shininessField.setToolTipText(pbr ? "Use per-layer roughness and metallic in Surface layers." : "Legacy specular exponent");
            });
            controller.enableTextureButtons();
            return null;
        });
    }

    private void clearLayerPreviews() {
        if (texturePreviews != null) {
            texturePreviews.clear();
        }
    }

    private void clearTextureRenderers() {
        TextureCellRendererEditor color = new TextureCellRendererEditor();
        NormalCellRendererEditor normal = new NormalCellRendererEditor();
        textureTable.getColumnModel().getColumn(1).setCellRenderer(color);
        textureTable.getColumnModel().getColumn(1).setCellEditor(color);
        textureTable.getColumnModel().getColumn(2).setCellRenderer(normal);
        textureTable.getColumnModel().getColumn(2).setCellEditor(normal);
        PackedSurfaceCellEditor packed = new PackedSurfaceCellEditor();
        textureTable.getColumnModel().getColumn(6).setCellRenderer(packed);
        textureTable.getColumnModel().getColumn(6).setCellEditor(packed);
        HeightCellEditor height = new HeightCellEditor();
        textureTable.getColumnModel().getColumn(7).setCellRenderer(height);
        textureTable.getColumnModel().getColumn(7).setCellEditor(height);
    }

    protected void clearTextureTable() {
        clearLayerPreviews();
        buttons.clear();
        packedSurfaceSupported = false;
        layerSettingsButton.setEnabled(false);
        generateDetailButton.setEnabled(false);
        pbrSettingsButton.setEnabled(false);
        clearTextureRenderers();

        // empty out the table
        while (textureTable.getModel().getRowCount() > 0) {
            ((TextureTableModel) textureTable.getModel()).removeRow(0);
        }
    }

    /**
     * Adds another texture layer to the material, sets a default texture for it.
     * Assumes that the new index is in the range of the amount of available textures
     * the material can support.
     * Assumes this is the last index, or else messy stuff in the material will happen.
     * @param the index it is being placed at.
     */
    private void addNewTextureLayer(int newIndex) {
        getTableModel().addNewTexture(newIndex);
    }

    /**
     * Removes the selected index.
     * If the index is -1, it just returns.
     * Assumes this is the last index, or else messy stuff in the material will happen.
     * @param selectedIndex
     */
    private void removeTextureLayer(int selectedIndex) {
        if (selectedIndex < 0) {
            return; // abort
        }
        getTableModel().removeTexture(selectedIndex);
    }

    private TextureTableModel getTableModel() {
        if (textureTable == null) {
            return null;
        }
        return (TextureTableModel) textureTable.getModel();
    }

    /**
     * Holds the table information and relays changes to that data to the actual
     * terrain material. Info such as textures and texture scales.
     */
    public class TextureTableModel extends DefaultTableModel {
        //private Material terrainMaterial;

        public TextureTableModel() {
            super(new String[]{"Layer", "Base color", "Normal", "Tile size / tiling", "Roughness", "Metallic", "Surface map", "Height"}, 0);
        }

        public void initModel() {

            // empty the table
            while (getRowCount() > 0) {
                removeRow(0);
            }

            // fill the table with the proper data
            for (int i = 0; i < editorController.MAX_TEXTURES; i++) {
                if (!editorController.hasTextureAt(i)) {
                    continue;
                }

                Float scale = editorController.getTextureScale(i);
                if (scale == null) {
                    scale = TerrainEditorController.DEFAULT_TEXTURE_SCALE;
                }
                addRow(new Object[]{"Layer " + (i + 1), i, i, scale, 0.85f, 0f,
                    packedSurfaceSupported ? i : null, pbrTerrain ? i : null});
            }
        }

        protected void updateScales() {
            for (int i = 0; i < editorController.getNumUsedTextures(); i++) {
                float scale = editorController.getTextureScale(i);
                setValueAt("" + scale, i, 3); // don't call this one's setValueAt, it will re-set the scales
            }
        }

        // it seems to keep the selection when we delete the row
        @Override
        public void setValueAt(Object aValue, int row, int column) {
            if (row < 0 || row >= getRowCount() || column < 3 || column > 5 || !isCellEditable(row, column)) {
                return;
            }
            final float number;
            try {
                number = Float.parseFloat(aValue.toString());
                if (!Float.isFinite(number) || (column == 3 ? number <= 0 : number < 0 || number > 1)) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException exception) {
                DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                        column == 3 ? "Tiling must be a positive finite number." : "Surface values must be between 0 and 1.",
                        NotifyDescriptor.INFORMATION_MESSAGE));
                return;
            }
            int layer = ((Number) getValueAt(row, 1)).intValue();
            TerrainEditorController controller = editorController;
            SceneApplication.getApplication().enqueue(() -> {
                if (editorController != controller) {
                    return null;
                }
                Terrain terrain = (Terrain) controller.getTerrain(null);
                if (terrain == null) {
                    return null;
                }
                String parameter = column == 3 ? TerrainMaterialSupport.scale(terrain.getMaterial(), layer)
                        : (column == 4 ? "Roughness_" : "Metallic_") + layer;
                TerrainLayerScalarEdit edit = new TerrainLayerScalarEdit(terrain.getMaterial(), parameter, number, () -> {
                    controller.setNeedsSave(true);
                    SwingUtilities.invokeLater(() -> reinitTextureTable());
                });
                edit.sceneRedo();
                com.jme3.gde.core.undoredo.SceneUndoRedoManager undo =
                        Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class);
                if (undo != null) {
                    undo.addEdit(TerrainEditorTopComponent.this, edit);
                }
                return null;
            });
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 7 ? pbrTerrain : column == 6 ? packedSurfaceSupported : column > 0 && (column < 4 || pbrTerrain);
        }

        protected void addNewTexture(int newIndex) {
            mutateTerrain(controller -> {
                controller.setTextureScale(newIndex, TerrainEditorController.DEFAULT_TEXTURE_SCALE);
                controller.setDiffuseTexture(newIndex, (String) null);
            });
        }

        protected void setTexture(final int index, final Texture texture) {
            mutateTerrain(controller -> controller.setDiffuseTexture(index, texture));
        }

        protected void setTexture(final int index, final String texturePath) {
            mutateTerrain(controller -> controller.setDiffuseTexture(index, texturePath));
        }

        protected void setNormal(final int index, final String texturePath) {
            mutateTerrain(controller -> controller.setNormalMap(index, texturePath));
        }

        protected void setNormal(final int index, final Texture texture) {
            mutateTerrain(controller -> controller.setNormalMap(index, texture));
        }

        protected void setTextureScale(int index, float scale) {
            mutateTerrain(controller -> controller.setTextureScale(index, scale));
        }

        protected void removeTexture(final int index) {
            int layer = ((Number) getValueAt(index, 1)).intValue();
            mutateTerrain(controller -> controller.removeTextureLayer(layer));
        }
    }

    /**
     * 第一步：选择 Surface layers 的图层并设置 Surface map（线性 RGBA）。
     * 第二步：在 Layer settings 调整自发光与三平面投影，在 Material / help 修改公共 PBR 设置。
     * Shared material changes are applied to the same terrain on the scene thread.
     */
    private void generateDetailMaps() {
        int row = textureTable.getSelectedRow();
        TerrainEditorController controller = editorController;
        SceneRequest request = currentRequest;
        if (row < 0 || controller == null || request == null) {
            return;
        }
        int layer = ((Number) textureTable.getValueAt(row, 1)).intValue();
        java.io.File directory = org.openide.filesystems.FileUtil.toFile(request.getManager().getAssetFolder());
        if (directory == null) {
            return;
        }
        java.nio.file.Path assetRoot = directory.toPath().toAbsolutePath().normalize();
        SceneApplication.getApplication().enqueue(() -> {
            if (editorController != controller || currentRequest != request
                    || !(controller.getTerrain(null) instanceof Terrain terrain)) {
                return null;
            }
            var material = terrain.getMaterial();
            if (!TerrainMaterialSupport.isPbr(material)
                    || material.getMaterialDef().getMaterialParam("DetailMap_" + layer) == null) {
                return null;
            }
            var snapshot = material.clone();
            SwingUtilities.invokeLater(() -> {
                if (editorController != controller || currentRequest != request) {
                    return;
                }
                java.util.function.Consumer<java.util.function.Consumer<com.jme3.material.Material>> update = change -> {
                    if (editorController != controller || currentRequest != request) {
                        return;
                    }
                    mutateTerrain(active -> {
                        if (active == controller && currentRequest == request
                                && active.getTerrain(null) == terrain && terrain.getMaterial() == material
                                && material.getParam(TerrainMaterialSupport.color(material, layer)) != null) {
                            TerrainMaterialSettingsEdit edit = new TerrainMaterialSettingsEdit(material,
                                    change, () -> {
                                        active.setNeedsSave(true);
                                        SwingUtilities.invokeLater(() -> reinitTextureTable());
                                    });
                            edit.sceneRedo();
                            var undo = Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class);
                            if (undo != null) {
                                undo.addEdit(TerrainEditorTopComponent.this, edit);
                            }
                        }
                    });
                };
                TerrainMicroDetailTool.show(snapshot, layer, assetRoot, request.getManager(),
                        saved -> update.accept(candidate -> TerrainMicroDetailTool.configure(candidate, layer,
                                request.getManager(), assetRoot, saved)),
                        () -> update.accept(candidate -> TerrainMaterialSupport.setTexture(candidate, "DetailMap_" + layer, null)));
            });
            return null;
        });
    }

    private void editPbrSettings(boolean perLayer) {
        int row = textureTable.getSelectedRow();
        if (perLayer && row < 0) {
            return;
        }
        int layer = perLayer ? ((Number) textureTable.getValueAt(row, 1)).intValue() : -1;
        TerrainEditorController controller = editorController;
        SceneRequest request = currentRequest;
        if (controller == null) {
            return;
        }
        SceneApplication.getApplication().enqueue(() -> {
            if (editorController != controller || currentRequest != request
                    || !(controller.getTerrain(null) instanceof Terrain terrain)) {
                return null;
            }
            com.jme3.material.Material material = terrain.getMaterial();
            if (!TerrainMaterialSupport.isPbr(material)) {
                return null;
            }
            var snapshot = material.clone();
            SwingUtilities.invokeLater(() -> {
                if (editorController != controller || currentRequest != request) {
                    return;
                }
                var edit = TerrainPbrSettings.show(snapshot, layer);
                if (edit == null || editorController != controller || currentRequest != request) {
                    return;
                }
                mutateTerrain(active -> {
                    if (active.getTerrain(null) == terrain && terrain.getMaterial() == material
                            && (layer < 0 || material.getParam(TerrainMaterialSupport.color(material, layer)) != null)) {
                        TerrainMaterialSettingsEdit settingsEdit = new TerrainMaterialSettingsEdit(material, edit, () -> {
                            active.setNeedsSave(true);
                            SwingUtilities.invokeLater(() -> reinitTextureTable());
                        });
                        settingsEdit.sceneRedo();
                        com.jme3.gde.core.undoredo.SceneUndoRedoManager undo =
                                Lookup.getDefault().lookup(com.jme3.gde.core.undoredo.SceneUndoRedoManager.class);
                        if (undo != null) {
                            undo.addEdit(TerrainEditorTopComponent.this, settingsEdit);
                        }
                    }
                });
            });
            return null;
        });
    }

    private void mutateTerrain(java.util.function.Consumer<TerrainEditorController> change) {
        TerrainEditorController controller = editorController;
        SceneRequest request = currentRequest;
        if (controller == null) {
            return;
        }
        SceneApplication.getApplication().enqueue(() -> {
            if (editorController == controller && currentRequest == request && controller.getTerrain(null) != null) {
                try {
                    change.accept(controller);
                    SwingUtilities.invokeLater(() -> reinitTextureTable());
                } catch (IllegalArgumentException failure) {
                    DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                            failure.getMessage(), NotifyDescriptor.WARNING_MESSAGE));
                }
            }
            return null;
        });
    }

    /**
     * signals to the tool controller when a different row is selected
     */
    public class TableSelectionModel extends DefaultListSelectionModel {

        public TableSelectionModel() {
            super.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

            addListSelectionListener(new ListSelectionListener() {

                @Override
                public void valueChanged(ListSelectionEvent e) {
                    int row = textureTable.getSelectedRow();
                    paintTargetLabel.setText(row < 0 ? "Paint target — select a layer below"
                            : "Paint target — " + textureTable.getValueAt(row, 0));
                    paintTargetLabel.setToolTipText(row < 0 ? "Select a layer before painting."
                            : "Choose Paint, then brush in the viewport to apply this layer.");
                    if (toolController != null) {
                        toolController.setSelectedTextureIndex(row < 0 ? -1
                                : ((Number) textureTable.getValueAt(row, 1)).intValue());
                    }
                    textureTable.repaint();
                }
            });
        }
    }

    /**
     * The renderer and editor for the Diffuse and Normal texture buttons in the texture table.
     * Delegates texture changes and queries to the table model, which then delegates to
     * the TerrainEditorController.
     */
    public abstract class CellRendererEditor extends AbstractCellEditor implements TableCellEditor, TableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            return textureButton(value, row, column, isSelected);

        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
            return textureButton(value, row, column, isSelected);
        }

        private JButton textureButton(Object value, int row, int column, boolean selected) {
            JButton button = getButton(value, row, column);
            java.awt.Color color = selected ? textureTable.getSelectionBackground()
                    : javax.swing.UIManager.getColor("Button.background");
            button.setBackground(color);
            button.setForeground(selected ? textureTable.getSelectionForeground() : textureTable.getForeground());
            button.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(selected ? textureTable.getSelectionBackground()
                            : textureTable.getGridColor(), selected ? 2 : 1),
                    BorderFactory.createEmptyBorder(2, 3, 2, 3)));
            return button;
        }

        protected abstract void setTextureInModel(int row, String path);

        protected abstract void setTextureInModel(int row, Texture tex);

        protected abstract Texture getTextureFromModel(int index);

        protected abstract boolean supportsNullTexture();
        
        private TerrainTexturePreviews getTexturePreviews() {
            if (texturePreviews == null) {
                texturePreviews = new TerrainTexturePreviews(
                        (ProjectAssetManager) SceneApplication.getApplication().getAssetManager(), textureTable::repaint);
            }
            return texturePreviews;
        }

        private JButton getButton(Object value, final int row, final int column) {

            JButton button = buttons.get(row + "-" + column);
            if (button == null) {
                final JButton lbl = new JButton("Choose…");
                lbl.setMargin(new java.awt.Insets(2, 3, 2, 3));
                buttons.put(row + "-" + column, lbl);

                //TODO check if there is a normal or a texture here at this index
                if (value == null) {
                    value = getTableModel().getValueAt(row, column);
                }

                if (value != null) {
                    int index = 0;
                    // this is messy, fix it so we know what values are coming in from where:
                    if (value instanceof String) {
                        index = (int) Float.parseFloat((String) value);
                    } else if (value instanceof Float) {
                        index = ((Float) value).intValue();
                    } else if (value instanceof Integer) {
                        index = (Integer) value;
                    }

                    Texture tex = getTextureFromModel(index); // delegate to sub-class
                    if (tex != null) {
                        String selected = tex.getKey() == null ? null : tex.getKey().getName();
                        lbl.setText(selected == null ? "Embedded" : "");
                        lbl.setToolTipText(selected);
                        if (selected != null) {
                        getTexturePreviews().request(selected, lbl);
                        }
                    }

                }

                lbl.addActionListener(new ActionListener() {

                    @Override
                    public void actionPerformed(ActionEvent e) {

                        if (alreadyChoosing) {
                            return;
                        }

                        alreadyChoosing = true;

                        try {
                            Texture selectedTex = getTextureFromModel(((Number) getTableModel().getValueAt(row, 1)).intValue()); // selected layer
                            if (selectedTex == null && !availableNormalTextures) // bail if we are at our texture limit
                            {
                                return;
                            }
                            TexturePropertyEditor editor = new TexturePropertyEditor(selectedTex);
                            Component view = editor.getCustomEditor();
                            view.setVisible(true);
                            
                            if (editor.getAsText() != null) {
                                
                                String selected = editor.getAsText();
                                lbl.setText("");
                                getTexturePreviews().request(selected, lbl);
                                Texture tex = SceneApplication.getApplication().getAssetManager().loadTexture(selected);
                                setTextureInModel(((Number) getTableModel().getValueAt(row, 1)).intValue(), tex);
                            } else if (supportsNullTexture()) {
                                if (texturePreviews != null) {
                                    texturePreviews.remove(lbl);
                                }
                                lbl.setIcon(null);
                                lbl.setText("Choose…");
                                lbl.setToolTipText(null);
                                setTextureInModel(((Number) getTableModel().getValueAt(row, 1)).intValue(), (Texture) null);
                            }
                            
                        } finally {
                            alreadyChoosing = false;
                        }
                    }
                });

                return lbl;
            }
            return button;
        }
    }

    public class TextureCellRendererEditor extends CellRendererEditor {

        @Override
        public Object getCellEditorValue() {
            int row = textureTable.getSelectedRow();
            if (row < 0) {
                return null;
            }
            return getTableModel().getValueAt(row, 1);
        }

        @Override
        protected void setTextureInModel(int row, String path) {
            if (path != null) {
                getTableModel().setTexture(row, path);
            }
        }

        @Override
        protected void setTextureInModel(int row, Texture tex) {
            if (tex != null) {
                getTableModel().setTexture(row, tex);
            }
        }

        @Override
        protected Texture getTextureFromModel(int index) {
            return colorTextures.get(index);
        }

        @Override
        protected boolean supportsNullTexture() {
            return false;
        }
    }

    private final class PackedSurfaceCellEditor extends CellRendererEditor {

        @Override
        public Object getCellEditorValue() {
            int row = textureTable.getSelectedRow();
            return row < 0 ? null : getTableModel().getValueAt(row, 6);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                boolean focus, int row, int column) {
            if (!packedSurfaceSupported) {
                return new JLabel("—", SwingConstants.CENTER);
            }
            return super.getTableCellRendererComponent(table, value, selected, focus, row, column);
        }

        @Override
        protected void setTextureInModel(int layer, String path) {
            Texture texture = path == null ? null : SceneApplication.getApplication().getAssetManager().loadTexture(path);
            setTextureInModel(layer, texture);
        }

        @Override
        protected void setTextureInModel(int layer, Texture texture) {
            mutateTerrain(controller -> controller.setPackedSurfaceMap(layer, texture));
        }

        @Override
        protected Texture getTextureFromModel(int layer) {
            return packedSurfaceTextures.get(layer);
        }

        @Override
        protected boolean supportsNullTexture() {
            return true;
        }
    }

    private final class HeightCellEditor extends CellRendererEditor {

        @Override
        public Object getCellEditorValue() {
            int row = textureTable.getSelectedRow();
            return row < 0 ? null : getTableModel().getValueAt(row, 7);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                boolean focus, int row, int column) {
            if (!pbrTerrain) {
                return new JLabel("—", SwingConstants.CENTER);
            }
            return super.getTableCellRendererComponent(table, value, selected, focus, row, column);
        }

        @Override
        protected void setTextureInModel(int layer, String path) {
            Texture texture = path == null ? null : SceneApplication.getApplication().getAssetManager().loadTexture(path);
            setTextureInModel(layer, texture);
        }

        @Override
        protected void setTextureInModel(int layer, Texture texture) {
            mutateTerrain(controller -> controller.setHeightMap(layer, texture));
        }

        @Override
        protected Texture getTextureFromModel(int layer) {
            return heightTextures.get(layer);
        }

        @Override
        protected boolean supportsNullTexture() {
            return true;
        }
    }

    public class NormalCellRendererEditor extends CellRendererEditor {

        @Override
        public Object getCellEditorValue() {
            int row = textureTable.getSelectedRow();
            if (row < 0) {
                return null;
            }
            return getTableModel().getValueAt(row, 2);
        }

        @Override
        protected void setTextureInModel(int row, String path) {
            getTableModel().setNormal(row, path);
        }

        @Override
        protected void setTextureInModel(int row, Texture tex) {
            getTableModel().setNormal(row, tex);
        }

        @Override
        protected Texture getTextureFromModel(int index) {
            return normalTextures.get(index);
        }

        @Override
        protected boolean supportsNullTexture() {
            return true;
        }
    }

    /**
     * A file filter to only show images
     */
    public class ImageFilter extends FileFilter {

        Utils utils = new Utils();
        //Accept all directories and all gif, jpg, tiff, or png files.

        @Override
        public boolean accept(File f) {
            if (f.isDirectory()) {
                return true;
            }

            String extension = utils.getExtension(f);
            if (extension != null) {
                if (extension.equals(utils.tiff)
                        || extension.equals(utils.tif)
                        || extension.equals(utils.gif)
                        || extension.equals(utils.jpeg)
                        || extension.equals(utils.jpg)
                        || extension.equals(utils.png)
                        || extension.equals(utils.dds)) {
                    return true;
                } else {
                    return false;
                }
            }

            return false;
        }

        //The description of this filter
        @Override
        public String getDescription() {
            return "Just Images";
        }
    }

    /**
     * restricts the file chooser to a specified directory tree, such as the assets folder
     */
    class DirectoryRestrictedFileSystemView extends FileSystemView {

        private final File[] rootDirectories;

        DirectoryRestrictedFileSystemView(File rootDirectory) {
            this.rootDirectories = new File[]{rootDirectory};
        }

        DirectoryRestrictedFileSystemView(File[] rootDirectories) {
            this.rootDirectories = rootDirectories;
        }

        @Override
        public Boolean isTraversable(File f) {
            if (f.getAbsolutePath().contains(rootDirectories[0].getAbsolutePath())) {
                return f.isDirectory();
            } else {
                return false;
            }
        }

        @Override
        public File getDefaultDirectory() {
            return rootDirectories[0];
        }

        @Override
        public File getHomeDirectory() {
            return rootDirectories[0];
        }

        @Override
        public File[] getRoots() {
            return rootDirectories;
        }

        @Override
        public File createNewFolder(File containingDir) throws IOException {
            throw new UnsupportedOperationException("Unable to create directory");
        }
        /*
        @Override
        public File[] getRoots()
        {
        return rootDirectories;
        }
        
        @Override
        public boolean isRoot(File file)
        {
        for (File root : rootDirectories) {
        if (root.equals(file)) {
        return true;
        }
        }
        return false;
        }*/
    }

    public class Utils {

        public final String jpeg = "jpeg";
        public final String jpg = "jpg";
        public final String gif = "gif";
        public final String tiff = "tiff";
        public final String tif = "tif";
        public final String png = "png";
        public final String dds = "dds";

        /*
         * Get the extension of a file.
         */
        public String getExtension(File f) {
            String ext = null;
            String s = f.getName();
            int i = s.lastIndexOf('.');

            if (i > 0 && i < s.length() - 1) {
                ext = s.substring(i + 1).toLowerCase();
            }
            return ext;
        }

        /** Returns an ImageIcon, or null if the path was invalid. */
        protected ImageIcon createImageIcon(String path) {
            java.net.URL imgURL = Utils.class.getResource(path);
            if (imgURL != null) {
                return new ImageIcon(imgURL);
            } else {
                //System.err.println("Couldn't find file: " + path);
                return null;
            }
        }
    }
}
