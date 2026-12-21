/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package com.jme3.gde.materials.multiview;

import com.jme3.asset.MaterialKey;
import com.jme3.gde.core.assets.AssetDataObject;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.sceneexplorer.SceneExplorerTopComponent;
import com.jme3.gde.materials.EditableMaterialFile;
import com.jme3.gde.materials.MaterialProperty;
import com.jme3.gde.core.sceneexplorer.MaterialChangeListener;
import com.jme3.gde.core.sceneexplorer.MaterialChangeProvider;
import com.jme3.gde.materials.multiview.widgets.MaterialPropertyWidget;
import com.jme3.gde.materials.multiview.widgets.MaterialWidgetListener;
import com.jme3.gde.materials.multiview.widgets.WidgetFactory;
import com.jme3.material.Material;
import com.jme3.gde.texturetools.SkinMaterialUpdates;
import java.awt.GridLayout;
import java.awt.event.ComponentEvent;
import java.awt.event.ComponentListener;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.openide.loaders.DataObjectNotFoundException;
import org.openide.util.Exceptions;
import org.openide.util.NbBundle;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;
import org.netbeans.api.settings.ConvertAsProperties;
import org.openide.cookies.SaveCookie;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.nodes.Node;
import org.openide.util.HelpCtx;
import org.openide.windows.CloneableTopComponent;

/**
 * Top component for Material Editor
 */
@ConvertAsProperties(dtd = "-//com.jme3.gde.materials.multiview//MaterialEditor//EN",
autostore = false)
@SuppressWarnings({"unchecked", "rawtypes"})
public final class MaterialEditorTopComponent extends CloneableTopComponent implements MaterialWidgetListener, MaterialChangeProvider {

    private static MaterialEditorTopComponent instance;
    private static final String PREFERRED_ID = "MaterialEditorTopComponent";
    private DataObject dataObject;
    private EditableMaterialFile materialFile;
    private String materialFileName;
    private String relativeMaterialFileName;
    private ProjectAssetManager manager;
    private final SaveCookie saveCookie = new SaveCookieImpl();
    private boolean saveImmediate = true;
    private boolean updateProperties = false;
    private boolean importingGeneratedParameters;
    private MaterialDefinitionSearch materialDefinitionSearch;
    private final JTextField propertySearch = new JTextField();
    private final List<MaterialPropertyWidget> optionRows = new ArrayList<>();
    private final List<MaterialPropertyWidget> textureRows = new ArrayList<>();
    private final List<MaterialPropertyWidget> stateRows = new ArrayList<>();
    private final SkinMaterialUpdates.Listener skinExportListener = this::skinMaterialExported;
    private final List<MaterialChangeListener> materialListeners = new ArrayList<>();

    public MaterialEditorTopComponent() {
    }

    public MaterialEditorTopComponent(DataObject dataObject) {
        this.dataObject = dataObject;
        materialFileName = dataObject.getPrimaryFile().getPath();
        initWindow();

    }


    /** Compact tabs share the available width; scroll increments are in pixels.
     * 第一步：选择 Options / Textures & Colors / Additional RenderState 标签。
     * 第二步：滚轮滚动；窄窗口中参数名称省略显示，悬停查看完整名称。
     */
    private void configureCompactLayout() {
        String textureTitle = texturesAndColorsPane.getTitleAt(0);
        String stateTitle = additionalRenderStatePane.getTitleAt(0);
        optionsPane.addTab(textureTitle, jScrollPane3);
        optionsPane.addTab(stateTitle, jScrollPane10);
        optionsPane.setMinimumSize(new java.awt.Dimension(0, 0));
        optionsPane.setTabLayoutPolicy(javax.swing.JTabbedPane.SCROLL_TAB_LAYOUT);
        for (javax.swing.JScrollPane scroll : new javax.swing.JScrollPane[]{jScrollPane2, jScrollPane3, jScrollPane10}) {
            java.awt.Component content = scroll.getViewport().getView();
            scroll.setViewportView(new WidthPanel(content));
            scroll.setMinimumSize(new java.awt.Dimension(0, 0));
            scroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.getVerticalScrollBar().setUnitIncrement(32);
            scroll.getVerticalScrollBar().setBlockIncrement(160);
        }
        javax.swing.JPanel fields = new javax.swing.JPanel(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
        c.fill = java.awt.GridBagConstraints.HORIZONTAL;
        c.insets = new java.awt.Insets(3, 6, 3, 6);
        c.gridx = 0;
        c.gridy = 0;
        fields.add(new javax.swing.JLabel("Name"), c);
        c.gridy = 1;
        fields.add(new javax.swing.JLabel("Material definition"), c);
        c.gridx = 1;
        c.gridy = 0;
        c.weightx = 1;
        jTextField1.setMinimumSize(new java.awt.Dimension(0, 24));
        fields.add(jTextField1, c);
        c.gridy = 1;
        jComboBox1.setMinimumSize(new java.awt.Dimension(0, 24));
        fields.add(jComboBox1, c);
        javax.swing.JPanel toggles = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        toggles.add(jCheckBox1);
        toggles.add(animationCheckBox);
        c.gridx = 0;
        c.gridy = 2;
        c.gridwidth = 2;
        fields.add(toggles, c);
        javax.swing.JPanel header = new javax.swing.JPanel(new java.awt.BorderLayout(8, 0));
        header.add(materialPreviewWidget1, java.awt.BorderLayout.WEST);
        javax.swing.JPanel details = new javax.swing.JPanel(new java.awt.BorderLayout());
        details.add(fields, java.awt.BorderLayout.NORTH);
        details.add(createPropertySearch(), java.awt.BorderLayout.SOUTH);
        header.add(details, java.awt.BorderLayout.CENTER);
        editorPanel.removeAll();
        editorPanel.setLayout(new java.awt.BorderLayout(0, 6));
        editorPanel.add(header, java.awt.BorderLayout.NORTH);
        editorPanel.add(optionsPane, java.awt.BorderLayout.CENTER);
        jTabbedPane1.setComponentAt(0, editorPanel);
    }

    /**
     * 第一步：在材质预览右下方输入属性名，例如 Wind 或 Wind Strength。
     * 第二步：切换属性标签继续筛选，清空搜索框恢复全部属性。搜索不修改材质。
     */
    private JPanel createPropertySearch() {
        JPanel search = new JPanel(new java.awt.BorderLayout(8, 0));
        search.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 6, 4, 6));
        JLabel label = new JLabel(NbBundle.getMessage(MaterialEditorTopComponent.class, "propertySearch.label"));
        label.setLabelFor(propertySearch);
        search.add(label, java.awt.BorderLayout.WEST);
        propertySearch.putClientProperty("JTextField.showClearButton", true);
        search.add(propertySearch, java.awt.BorderLayout.CENTER);
        propertySearch.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                filterProperties();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                filterProperties();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                filterProperties();
            }
        });
        return search;
    }

    private void filterProperties() {
        String query = searchKey(propertySearch.getText());
        filterRows(jScrollPane2, optionsPanel, optionRows, query);
        filterRows(jScrollPane3, texturePanel, textureRows, query);
        filterRows(jScrollPane10, statesPanel, stateRows, query);
    }

    private static String searchKey(String text) {
        return text.strip().toLowerCase(Locale.ROOT).replace(" ", "");
    }

    private static void filterRows(JScrollPane scroll, JPanel panel, List<MaterialPropertyWidget> rows, String query) {
        // GridLayout reserves cells for invisible widgets. Reuse the same editors
        // in their original order so filtering never reloads textures or values.
        panel.removeAll();
        for (MaterialPropertyWidget row : rows) {
            if (query.isEmpty() || searchKey(row.getProperty().getName()).contains(query)) {
                panel.add(row);
            }
        }
        if (!query.isEmpty() && panel.getComponentCount() == 0) {
            panel.add(new JLabel(NbBundle.getMessage(MaterialEditorTopComponent.class, "propertySearch.empty")));
        }
        panel.revalidate();
        panel.repaint();
        scroll.getViewport().setViewPosition(new java.awt.Point());
    }

    private static final class WidthPanel extends javax.swing.JPanel implements javax.swing.Scrollable {
        WidthPanel(java.awt.Component content) {
            super(new java.awt.BorderLayout());
            add(content, java.awt.BorderLayout.NORTH);
        }
        public java.awt.Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }
        public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return 32;
        }
        public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return Math.max(32, r.height - 32);
        }
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private void initWindow() {
        initComponents();
        materialDefinitionSearch = new MaterialDefinitionSearch(jComboBox1, this::applyMaterialDefinition);
        configureCompactLayout();
        optionsPane.addComponentListener(new ComponentListener() {
            @Override
            public void componentResized(ComponentEvent e) {
                if(optionsPane.getWidth() > 400) {
                    ((GridLayout)optionsPanel.getLayout()).setColumns(2);
                } else {
                    ((GridLayout)optionsPanel.getLayout()).setColumns(1);
                }
            }

            @Override
            public void componentMoved(ComponentEvent e) {
            }

            @Override
            public void componentShown(ComponentEvent e) {
            }

            @Override
            public void componentHidden(ComponentEvent e) {
            }
        });
        setName(NbBundle.getMessage(MaterialEditorTopComponent.class, "CTL_MaterialEditorTopComponent"));
        setToolTipText(NbBundle.getMessage(MaterialEditorTopComponent.class, "HINT_MaterialEditorTopComponent"));
        setActivatedNodes(new Node[]{dataObject.getNodeDelegate()});
        ((AssetDataObject) dataObject).setSaveCookie(saveCookie);
        manager = dataObject.getLookup().lookup(ProjectAssetManager.class);
        materialFile = new EditableMaterialFile(dataObject.getPrimaryFile(), dataObject.getLookup().lookup(ProjectAssetManager.class));
        materialFile.read();
        setMatDefList(manager.getMatDefs(), materialFile.getMatDefName());
        try {
            jTextArea1.setText(dataObject.getPrimaryFile().asText());
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
        jTextArea1.getDocument().addDocumentListener(new DocumentChangeListener());

        updateProperties();
        materialPreviewWidget1.showMaterial(manager, materialFileName);

        relativeMaterialFileName = manager.getRelativeAssetPath(materialFileName);
        
        jTextField1.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateName();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateName();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateName();
            }

            private void updateName() {
                if (materialFile != null) {
                    materialFile.setName(jTextField1.getText());
                    String string = materialFile.getUpdatedContent();
                    jTextArea1.setText(string);
                }
            }

        });
    }

    /** This method is called from within the constructor to
     * initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is
     * always regenerated by the Form Editor.
     */
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        jPanel2 = new javax.swing.JPanel();
        jTabbedPane1 = new javax.swing.JTabbedPane();
        jScrollPane4 = new javax.swing.JScrollPane();
        editorPanel = new javax.swing.JPanel();
        texturesAndColorsPane = new javax.swing.JTabbedPane();
        jScrollPane3 = new javax.swing.JScrollPane();
        texturePanel = new javax.swing.JPanel();
        optionsPane = new javax.swing.JTabbedPane();
        jScrollPane2 = new javax.swing.JScrollPane();
        optionsPanel = new javax.swing.JPanel();
        jToolBar2 = new javax.swing.JToolBar();
        jPanel3 = new javax.swing.JPanel();
        jLabel1 = new javax.swing.JLabel();
        jComboBox1 = new javax.swing.JComboBox();
        jToolBar3 = new javax.swing.JToolBar();
        jPanel1 = new javax.swing.JPanel();
        jLabel3 = new javax.swing.JLabel();
        jTextField1 = new javax.swing.JTextField();
        jCheckBox1 = new javax.swing.JCheckBox();
        animationCheckBox = new javax.swing.JCheckBox();
        materialPreviewWidget1 = new com.jme3.gde.materials.multiview.widgets.MaterialPreviewWidget();
        additionalRenderStatePane = new javax.swing.JTabbedPane();
        jScrollPane10 = new javax.swing.JScrollPane();
        statesPanel = new javax.swing.JPanel();
        jScrollPane1 = new javax.swing.JScrollPane();
        jTextArea1 = new javax.swing.JTextArea();

        javax.swing.GroupLayout jPanel2Layout = new javax.swing.GroupLayout(jPanel2);
        jPanel2.setLayout(jPanel2Layout);
        jPanel2Layout.setHorizontalGroup(
            jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 100, Short.MAX_VALUE)
        );
        jPanel2Layout.setVerticalGroup(
            jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 100, Short.MAX_VALUE)
        );

        jTabbedPane1.setTabLayoutPolicy(javax.swing.JTabbedPane.SCROLL_TAB_LAYOUT);
        jTabbedPane1.setMinimumSize(new java.awt.Dimension(0, 0));
        jTabbedPane1.setPreferredSize(new java.awt.Dimension(0, 0));

        jScrollPane4.setPreferredSize(new java.awt.Dimension(0, 0));

        texturesAndColorsPane.setTabLayoutPolicy(javax.swing.JTabbedPane.SCROLL_TAB_LAYOUT);
        texturesAndColorsPane.setMinimumSize(new java.awt.Dimension(150, 31));
        texturesAndColorsPane.setPreferredSize(new java.awt.Dimension(480, 355));

        jScrollPane3.setBorder(null);
        jScrollPane3.setMinimumSize(new java.awt.Dimension(0, 0));

        texturePanel.setLayout(new javax.swing.BoxLayout(texturePanel, javax.swing.BoxLayout.PAGE_AXIS));
        jScrollPane3.setViewportView(texturePanel);

        texturesAndColorsPane.addTab(org.openide.util.NbBundle.getMessage(MaterialEditorTopComponent.class, "MaterialEditorTopComponent.jScrollPane3.TabConstraints.tabTitle"), jScrollPane3); // NOI18N

        optionsPane.setTabLayoutPolicy(javax.swing.JTabbedPane.SCROLL_TAB_LAYOUT);
        optionsPane.setMinimumSize(new java.awt.Dimension(200, 355));
        optionsPane.setPreferredSize(new java.awt.Dimension(500, 355));

        jScrollPane2.setBorder(null);
        jScrollPane2.setMinimumSize(new java.awt.Dimension(220, 0));

        optionsPanel.setLayout(new java.awt.GridLayout(0, 2));
        jScrollPane2.setViewportView(optionsPanel);

        optionsPane.addTab(org.openide.util.NbBundle.getMessage(MaterialEditorTopComponent.class, "MaterialEditorTopComponent.jScrollPane2.TabConstraints.tabTitle_1"), jScrollPane2); // NOI18N

        jToolBar2.setRollover(true);

        jPanel3.setPreferredSize(new java.awt.Dimension(0, 21));

        org.openide.awt.Mnemonics.setLocalizedText(jLabel1, org.openide.util.NbBundle.getMessage(MaterialEditorTopComponent.class, "MaterialEditorTopComponent.jLabel1.text")); // NOI18N

        javax.swing.GroupLayout jPanel3Layout = new javax.swing.GroupLayout(jPanel3);
        jPanel3.setLayout(jPanel3Layout);
        jPanel3Layout.setHorizontalGroup(
            jPanel3Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(jPanel3Layout.createSequentialGroup()
                .addContainerGap()
                .addComponent(jLabel1)
                .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
        );
        jPanel3Layout.setVerticalGroup(
            jPanel3Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(jPanel3Layout.createSequentialGroup()
                .addComponent(jLabel1)
                .addGap(0, 4, Short.MAX_VALUE))
        );

        jToolBar2.add(jPanel3);

        jComboBox1.setModel(new javax.swing.DefaultComboBoxModel(new String[] { " ", "Common/MatDefs/Misc/SolidColor.j3md", "Common/MatDefs/Misc/VertexColor.j3md", "Common/MatDefs/Misc/SimpleTextured.j3md", "Common/MatDefs/Misc/ColoredTextured.j3md", "Common/MatDefs/Misc/Particle.j3md", "Common/MatDefs/Misc/Sky.j3md", "Common/MatDefs/Gui/Gui.j3md", "Common/MatDefs/Light/Lighting.j3md", "Common/MatDefs/Light/Reflection.j3md", "Common/MatDefs/Misc/ShowNormals.j3md", "Common/MatDefs/Hdr/LogLum.j3md", "Common/MatDefs/Hdr/ToneMap.j3md", "Common/MatDefs/Shadow/PreShadow.j3md", "Common/MatDefs/Shadow/PostShadow.j3md" }));
        jComboBox1.setMaximumSize(new java.awt.Dimension(32767, 27));
        jComboBox1.setMinimumSize(new java.awt.Dimension(256, 27));
        jComboBox1.setPreferredSize(new java.awt.Dimension(390, 23));
        jComboBox1.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                jComboBox1ActionPerformed(evt);
            }
        });
        jToolBar2.add(jComboBox1);

        jToolBar3.setRollover(true);

        jPanel1.setPreferredSize(new java.awt.Dimension(140, 21));

        org.openide.awt.Mnemonics.setLocalizedText(jLabel3, org.openide.util.NbBundle.getMessage(MaterialEditorTopComponent.class, "MaterialEditorTopComponent.jLabel3.text")); // NOI18N

        javax.swing.GroupLayout jPanel1Layout = new javax.swing.GroupLayout(jPanel1);
        jPanel1.setLayout(jPanel1Layout);
        jPanel1Layout.setHorizontalGroup(
            jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(jPanel1Layout.createSequentialGroup()
                .addContainerGap()
                .addComponent(jLabel3)
                .addContainerGap(100, Short.MAX_VALUE))
        );
        jPanel1Layout.setVerticalGroup(
            jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, jPanel1Layout.createSequentialGroup()
                .addGap(0, 4, Short.MAX_VALUE)
                .addComponent(jLabel3))
        );

        jToolBar3.add(jPanel1);

        jTextField1.setText(org.openide.util.NbBundle.getMessage(MaterialEditorTopComponent.class, "MaterialEditorTopComponent.jTextField1.text")); // NOI18N
        jToolBar3.add(jTextField1);

        jCheckBox1.setSelected(true);
        org.openide.awt.Mnemonics.setLocalizedText(jCheckBox1, org.openide.util.NbBundle.getMessage(MaterialEditorTopComponent.class, "MaterialEditorTopComponent.jCheckBox1.text")); // NOI18N
        jCheckBox1.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                jCheckBox1ActionPerformed(evt);
            }
        });

        animationCheckBox.setSelected(false);
        animationCheckBox.setText("Enable Animation"); // NOI18N
        animationCheckBox.setToolTipText("Enable continuous rendering for animated materials");
        animationCheckBox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                animationCheckBoxActionPerformed(evt);
            }
        });

        additionalRenderStatePane.setTabLayoutPolicy(javax.swing.JTabbedPane.SCROLL_TAB_LAYOUT);
        additionalRenderStatePane.setMinimumSize(new java.awt.Dimension(100, 100));
        additionalRenderStatePane.setPreferredSize(new java.awt.Dimension(380, 355));

        jScrollPane10.setBorder(null);

        statesPanel.setLayout(new javax.swing.BoxLayout(statesPanel, javax.swing.BoxLayout.PAGE_AXIS));
        jScrollPane10.setViewportView(statesPanel);

        additionalRenderStatePane.addTab(org.openide.util.NbBundle.getMessage(MaterialEditorTopComponent.class, "MaterialEditorTopComponent.jScrollPane10.TabConstraints.tabTitle"), jScrollPane10); // NOI18N

        javax.swing.GroupLayout editorPanelLayout = new javax.swing.GroupLayout(editorPanel);
        editorPanel.setLayout(editorPanelLayout);
        editorPanelLayout.setHorizontalGroup(
            editorPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(editorPanelLayout.createSequentialGroup()
                .addGroup(editorPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(materialPreviewWidget1, javax.swing.GroupLayout.PREFERRED_SIZE, 255, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(optionsPane, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(editorPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addGroup(editorPanelLayout.createSequentialGroup()
                        .addComponent(texturesAndColorsPane, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(additionalRenderStatePane, javax.swing.GroupLayout.DEFAULT_SIZE, 331, Short.MAX_VALUE)
                        .addContainerGap(16, Short.MAX_VALUE))
                    .addGroup(editorPanelLayout.createSequentialGroup()
                        .addGroup(editorPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                            .addComponent(jToolBar3, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                            .addComponent(jToolBar2, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(jCheckBox1, javax.swing.GroupLayout.PREFERRED_SIZE, 148, javax.swing.GroupLayout.PREFERRED_SIZE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(animationCheckBox, javax.swing.GroupLayout.PREFERRED_SIZE, 148, javax.swing.GroupLayout.PREFERRED_SIZE)
                        .addGap(39, 39, 39))))
        );
        editorPanelLayout.setVerticalGroup(
            editorPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(editorPanelLayout.createSequentialGroup()
                .addGroup(editorPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addGroup(editorPanelLayout.createSequentialGroup()
                        .addContainerGap()
                        .addGroup(editorPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.TRAILING)
                            .addComponent(jToolBar3, javax.swing.GroupLayout.PREFERRED_SIZE, 25, javax.swing.GroupLayout.PREFERRED_SIZE)
                            .addComponent(jCheckBox1)
                            .addComponent(animationCheckBox))
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(jToolBar2, javax.swing.GroupLayout.PREFERRED_SIZE, 25, javax.swing.GroupLayout.PREFERRED_SIZE))
                    .addComponent(materialPreviewWidget1, javax.swing.GroupLayout.PREFERRED_SIZE, 225, javax.swing.GroupLayout.PREFERRED_SIZE))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(editorPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(optionsPane, javax.swing.GroupLayout.Alignment.TRAILING, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(texturesAndColorsPane, javax.swing.GroupLayout.Alignment.TRAILING, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(additionalRenderStatePane, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)))
        );

        jScrollPane4.setViewportView(editorPanel);

        jTabbedPane1.addTab(org.openide.util.NbBundle.getMessage(MaterialEditorTopComponent.class, "MaterialEditorTopComponent.jScrollPane4.TabConstraints.tabTitle"), jScrollPane4); // NOI18N

        jTextArea1.setColumns(20);
        jTextArea1.setRows(5);
        jScrollPane1.setViewportView(jTextArea1);

        jTabbedPane1.addTab(org.openide.util.NbBundle.getMessage(MaterialEditorTopComponent.class, "MaterialEditorTopComponent.jScrollPane1.TabConstraints.tabTitle"), jScrollPane1); // NOI18N

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jTabbedPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 1351, Short.MAX_VALUE)
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jTabbedPane1, javax.swing.GroupLayout.Alignment.TRAILING, javax.swing.GroupLayout.DEFAULT_SIZE, 619, Short.MAX_VALUE)
        );
    }// </editor-fold>//GEN-END:initComponents

    private void jCheckBox1ActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_jCheckBox1ActionPerformed
        saveImmediate = jCheckBox1.isSelected();
    }//GEN-LAST:event_jCheckBox1ActionPerformed

    private void jComboBox1ActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_jComboBox1ActionPerformed
        if (materialDefinitionSearch == null) {
            applyMaterialDefinition((String) jComboBox1.getSelectedItem());
        }
    }//GEN-LAST:event_jComboBox1ActionPerformed

    private void applyMaterialDefinition(String definition) {
        if (materialFile != null && definition != null && !definition.isBlank()) {
            updateProperties = true;
            materialFile.setMatDefName(definition);
            String string = materialFile.getUpdatedContent();
            jTextArea1.setText(string);
        }
    }

    private void animationCheckBoxActionPerformed(java.awt.event.ActionEvent evt) {
        boolean enabled = animationCheckBox.isSelected();
        materialPreviewWidget1.setAnimationEnabled(enabled);
    }

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JTabbedPane additionalRenderStatePane;
    private javax.swing.JCheckBox animationCheckBox;
    private javax.swing.JPanel editorPanel;
    private javax.swing.JCheckBox jCheckBox1;
    private javax.swing.JComboBox jComboBox1;
    private javax.swing.JLabel jLabel1;
    private javax.swing.JLabel jLabel3;
    private javax.swing.JPanel jPanel1;
    private javax.swing.JPanel jPanel2;
    private javax.swing.JPanel jPanel3;
    private javax.swing.JScrollPane jScrollPane1;
    private javax.swing.JScrollPane jScrollPane10;
    private javax.swing.JScrollPane jScrollPane2;
    private javax.swing.JScrollPane jScrollPane3;
    private javax.swing.JScrollPane jScrollPane4;
    private javax.swing.JTabbedPane jTabbedPane1;
    private javax.swing.JTextArea jTextArea1;
    private javax.swing.JTextField jTextField1;
    private javax.swing.JToolBar jToolBar2;
    private javax.swing.JToolBar jToolBar3;
    private com.jme3.gde.materials.multiview.widgets.MaterialPreviewWidget materialPreviewWidget1;
    private javax.swing.JTabbedPane optionsPane;
    private javax.swing.JPanel optionsPanel;
    private javax.swing.JPanel statesPanel;
    private javax.swing.JPanel texturePanel;
    private javax.swing.JTabbedPane texturesAndColorsPane;
    // End of variables declaration//GEN-END:variables

    /**
     * Gets default instance. Do not use directly: reserved for *.settings files only,
     * i.e. deserialization routines; otherwise you could get a non-deserialized instance.
     * To obtain the singleton instance, use {@link #findInstance}.
     */
    public static synchronized MaterialEditorTopComponent getDefault() {
        if (instance == null) {
            instance = new MaterialEditorTopComponent();
        }
        return instance;
    }

    /**
     * Obtain the MaterialEditorTopComponent instance. Never call {@link #getDefault} directly!
     */
    public static synchronized MaterialEditorTopComponent findInstance() {
        TopComponent win = WindowManager.getDefault().findTopComponent(PREFERRED_ID);
        if (win == null) {
            Logger.getLogger(MaterialEditorTopComponent.class.getName()).warning(
                    "Cannot find " + PREFERRED_ID + " component. It will not be located properly in the window system.");
            return getDefault();
        }
        if (win instanceof MaterialEditorTopComponent) {
            return (MaterialEditorTopComponent) win;
        }
        Logger.getLogger(MaterialEditorTopComponent.class.getName()).warning(
                "There seem to be multiple components with the '" + PREFERRED_ID
                + "' ID. That is a potential source of errors and unexpected behavior.");
        return getDefault();
    }

    @Override
    public int getPersistenceType() {
        return TopComponent.PERSISTENCE_NEVER;//ALWAYS;
    }

    @Override
    public HelpCtx getHelpCtx() {
        HelpCtx ctx = new HelpCtx("sdk.material_editing");
        return ctx;
    }

    @Override
    public void componentOpened() {
        SceneExplorerTopComponent.getDefault().addMaterialChangeProvider(this);
        SkinMaterialUpdates.addListener(skinExportListener);
    }

    @Override
    public void componentClosed() {
        SkinMaterialUpdates.removeListener(skinExportListener);
        materialPreviewWidget1.cleanUp();
        textureRows.forEach(MaterialPropertyWidget::cleanUp);

        clearMaterialChangeListeners();
        SceneExplorerTopComponent.getDefault().removeMaterialChangeProvider(this);

    }

    void writeProperties(java.util.Properties p) {
        p.setProperty("version", "1.0");
        p.setProperty("MaterialFileName", materialFileName);
    }

    Object readProperties(java.util.Properties p) {
        if (instance == null) {
            instance = this;
        }
        instance.readPropertiesImpl(p);
        return instance;
    }

    private void readPropertiesImpl(java.util.Properties p) {
        try {
            String version = p.getProperty("version");
            materialFileName = p.getProperty("MaterialFileName");
            // TODO read your settings according to their version
            dataObject = DataObject.find(FileUtil.toFileObject(new File(materialFileName)));
            initWindow();
        } catch (DataObjectNotFoundException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    @Override
    protected String preferredID() {
        return PREFERRED_ID;
    }

    @Override
    public String getKey() {
        return relativeMaterialFileName;
    }

    @Override
    public void addMaterialChangeListener(MaterialChangeListener listener) {
        materialListeners.add(listener);
    }

    @Override
    public void removeMaterialChangeListener(MaterialChangeListener listener) {
        materialListeners.remove(listener);
    }

    @Override
    public void clearMaterialChangeListeners() {
        materialListeners.clear();

    }

    @Override
    public void addAllMaterialChangeListener(List<MaterialChangeListener> listeners) {
        materialListeners.addAll(listeners);
    }

    private class DocumentChangeListener implements DocumentListener {

        @Override
        public void insertUpdate(DocumentEvent e) {
            checkSave();
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            checkSave();
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
            checkSave();
        }

        public void updateLog(DocumentEvent e, String action) {
        }

        private void checkSave() {
            if (importingGeneratedParameters) {
                return;
            }
            if (saveImmediate) {
                try {
                    saveCookie.save();
                } catch (IOException ex) {
                    Exceptions.printStackTrace(ex);
                }
            } else {
                dataObject.setModified(true);
            }
            if (updateProperties) {
                updateProperties();
                updateProperties = false;
            }
        }
    }

    private void skinMaterialExported(java.nio.file.Path path, String savedText) throws IOException {
        if (materialFileName == null || !path.equals(java.nio.file.Path.of(materialFileName).toAbsolutePath().normalize())) {
            return;
        }
        String current = jTextArea1.getText();
        String merged = SkinMaterialUpdates.merge(current, savedText);
        boolean dirty = dataObject.isModified();
        importingGeneratedParameters = true;
        try {
            jTextArea1.setText(merged);
            materialFile.readText(merged);
            updateProperties();
            dataObject.setModified(dirty);
        } finally {
            importingGeneratedParameters = false;
        }
        materialPreviewWidget1.showMaterial(manager, materialFileName);
    }

    private class SaveCookieImpl implements SaveCookie {

        @Override
        public void save() throws IOException {
            String text = jTextArea1.getText();
            materialFile.setAsText(text);
            dataObject.setModified(false);
            if( ! text.trim().equals("")){
                materialPreviewWidget1.showMaterial(manager, materialFileName);
            }
        }
    }

    public void setMatDefList(final String[] matDefs, String selected) {
        if (materialDefinitionSearch != null) {
            Set<String> definitions = new TreeSet<>(Arrays.asList(matDefs));
            materialDefinitionSearch.setChoices(definitions, selected);
            return;
        }
        EditableMaterialFile prop = materialFile;
        materialFile = null;
        jComboBox1.removeAllItems();
        Set<String> matDefList = new TreeSet<>(Arrays.asList(matDefs));
        for (String string : matDefList) {
            jComboBox1.addItem(string);
        }
        jComboBox1.setSelectedItem(selected);
        materialFile = prop;
    }

    private static void allowLabelShrink(java.awt.Container container) {
        for (java.awt.Component child : container.getComponents()) {
            if (child instanceof javax.swing.JLabel label) {
                label.setMinimumSize(new java.awt.Dimension(0, label.getPreferredSize().height));
                if (label.getText() != null && !label.getText().isEmpty()) {
                    label.setToolTipText(label.getText());
                }
            } else if (child instanceof java.awt.Container nested) {
                allowLabelShrink(nested);
            }
        }
    }

    private static void clearRows(List<MaterialPropertyWidget> rows) {
        for (MaterialPropertyWidget row : rows) {
            row.registerChangeListener(null);
            row.cleanUp();
        }
        rows.clear();
    }

    private void updateProperties() {
        clearRows(optionRows);
        clearRows(textureRows);
        clearRows(stateRows);
        List<MaterialPropertyWidget> colorList = new ArrayList<>();
        List<MaterialPropertyWidget> valueList = new ArrayList<>();
        List<MaterialPropertyWidget> otherList = new ArrayList<>();
        Map<String, MaterialProperty> sorted = materialFile.getParameterMap().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                        (oldValue, newValue) -> oldValue, LinkedHashMap::new));
        for (Entry<String, MaterialProperty> entry : sorted.entrySet()) {
            MaterialPropertyWidget widget = WidgetFactory.getWidget(entry.getValue(), manager);
            widget.registerChangeListener(this);
            if ("Boolean".equals(entry.getValue().getType())) {
                optionRows.add(widget);
            } else if (entry.getValue().getType().contains("Texture")) {
                textureRows.add(widget);
            } else if ("Color".equals(entry.getValue().getType())) {
                colorList.add(widget);
            } else if ("Float".equals(entry.getValue().getType())) {
                valueList.add(widget);
            } else if ("Int".equals(entry.getValue().getType())) {
                valueList.add(widget);
            } else {
                otherList.add(widget);
            }
        }
        textureRows.addAll(colorList);
        optionRows.addAll(valueList);
        optionRows.addAll(otherList);
        updateStates();
        // Only parameter names may shrink. Keep built-in render states at their full text width.
        optionRows.forEach(MaterialEditorTopComponent::allowLabelShrink);
        textureRows.forEach(MaterialEditorTopComponent::allowLabelShrink);
        filterProperties();
        setDisplayName(materialFile.getName() + " - " + materialFile.getMaterialPath());
        EditableMaterialFile prop = materialFile;
        materialFile = null;
        jTextField1.setText(prop.getName());
        materialFile = prop;
    }

    private void updateStates() {
        MaterialPropertyWidget coverage = WidgetFactory.getWidget(materialFile.getOpaqueMasked(), manager);
        coverage.registerChangeListener(this);
        stateRows.add(coverage);
        for (Entry<String, MaterialProperty> entry : materialFile.getStateMap().entrySet()) {
            MaterialPropertyWidget widget = WidgetFactory.getWidget(entry.getValue(), manager);
            widget.registerChangeListener(this);
            stateRows.add(widget);
        }
    }

    @Override
    public void propertyChanged(MaterialProperty property) {
        String string = materialFile.getUpdatedContent();
        jTextArea1.setText(string);
        try {
            MaterialKey key = new MaterialKey(manager.getRelativeAssetPath(materialFileName));
            manager.deleteFromCache(key);
            Material material = manager.loadAsset(key);
            if (material != null) {
                for (MaterialChangeListener listener : materialListeners) {
                    listener.setMaterial(material);
                }
            }
        } catch (Exception e) {
        }

    }
}
