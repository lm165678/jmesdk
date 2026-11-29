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
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.materialdefinition.icons.Icons;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.text.EditorKit;
import org.openide.awt.UndoRedo;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataObject;
import org.openide.text.CloneableEditorSupport;
import org.openide.util.Exceptions;

/**
 *
 * @author Nehon
 */
public class ShaderEditPanel extends JPanel {

    private DataObject currentDataObject = null;
    private MatDefEditorlElement parent = null;
    private final Map<javax.swing.text.Document, UndoRedo.Manager> sourceHistory = new java.util.IdentityHashMap<>();
    private UndoRedo.Manager undoRedoManager;
    private final String MIME = "text/x-glsl";

    /**
     * Creates a source viewer. Built-in/external tabs use detached read-only
     * documents; only project-owned custom node sources have live editor documents.
     *
     * <p>第一步：打开工程自建 J3SN 节点的代码面板并编辑源文件。
     * 第二步：切换标签或按 Ctrl+S 保存。内置节点仅提供只读查看，
     * 切换至内置标签不会向先前的工程文档写入快照。</p>
     */
    public ShaderEditPanel() {
        initComponents();
        
        EditorKit ek = CloneableEditorSupport.getEditorKit(MIME);
        shaderEditorPane.setEditorKit(ek);
        shaderEditorPane.setContentType(MIME);
        shaderEditorPane.getInputMap().put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_Z,
                java.awt.event.InputEvent.CTRL_DOWN_MASK), "shaderSourceUndo");
        shaderEditorPane.getInputMap().put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_Y,
                java.awt.event.InputEvent.CTRL_DOWN_MASK), "shaderSourceRedo");
        shaderEditorPane.getInputMap().put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_Z,
                java.awt.event.InputEvent.CTRL_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK), "shaderSourceRedo");
        shaderEditorPane.getActionMap().put("shaderSourceUndo", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                UndoRedo undo = sourceUndoRedo();
                if (undo.canUndo()) {
                    undo.undo();
                }
            }
        });
        shaderEditorPane.getActionMap().put("shaderSourceRedo", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                UndoRedo undo = sourceUndoRedo();
                if (undo.canRedo()) {
                    undo.redo();
                }
            }
        });

        shaderEditorPane.addKeyListener(new KeyListener() {

            @Override
            public void keyTyped(KeyEvent e) {
            }

            @Override
            public void keyPressed(KeyEvent e) {
                if ((e.getKeyCode() == KeyEvent.VK_S) && ((e.getModifiersEx() & KeyEvent.CTRL_DOWN_MASK) != 0)) {
                    saveCurrent();
                }
            }

            @Override
            public void keyReleased(KeyEvent e) {
            }
        });
    }

    public void setParent(MatDefEditorlElement parent) {
        this.parent = parent;
    }

    public void setFiles(String title, ShaderNodePanel.NodeType type, List<FileObject> fos, final Map<String, String> readOnlyFiles) {       
        saveCurrent();
        detachDocument();
        headerText.setText(title);
        headerText.setIcon(Icons.getIconForShaderType(type));
        boolean firstItem = true;
        for (Component component : buttonPanel.getComponents()) {
            buttonGroup1.remove((JToggleButton) component);
        }
        buttonPanel.removeAll();
        buttonPanel.repaint();

        for (FileObject fo : fos) {
            final Tab b = new Tab();
            b.setText(fo.getNameExt());
            buttonGroup1.add(b);
            try {
                b.dataObject = DataObject.find(fo);
                b.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        try {
                            switchEditableDoc(b);
                        } catch (IOException ex) {
                            Exceptions.printStackTrace(ex);
                        }
                    }
                });
                if (firstItem) {
                    switchEditableDoc(b);
                    b.setSelected(true);
                    firstItem = false;
                }
            } catch (IOException ex) {
                Exceptions.printStackTrace(ex);
            }
            buttonPanel.add(b);
        }

        for (String key : readOnlyFiles.keySet()) {
            final Tab b = new Tab();
            b.setText(key.substring(key.lastIndexOf('/') + 1));
            b.setToolTipText("Read-only: " + key);
            buttonGroup1.add(b);
            final String theKey = key;
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    switchReadOnlyDoc(readOnlyFiles.get(theKey));
                }

            });
            if (firstItem) {
                switchReadOnlyDoc(readOnlyFiles.get(key));
                b.setSelected(true);
                firstItem = false;
            }
            buttonPanel.add(b);
        }

    }

    private void switchEditableDoc(Tab b) throws IOException {
        saveCurrent();
        detachDocument();
        EditorCookie cookie = b.dataObject.getLookup().lookup(EditorCookie.class);
        if (cookie == null) {
            throw new IOException("No text editor for " + b.dataObject.getPrimaryFile().getPath());
        }
        shaderEditorPane.setDocument(cookie.openDocument());
        javax.swing.text.Document document = shaderEditorPane.getDocument();
        undoRedoManager = sourceHistory.computeIfAbsent(document, key -> {
            UndoRedo.Manager manager = new UndoRedo.Manager();
            key.addUndoableEditListener(manager);
            return manager;
        });
        shaderEditorPane.setEditable(true);
        shaderEditorPane.setToolTipText(b.dataObject.getPrimaryFile().getPath());
        currentDataObject = b.dataObject;
        firePropertyChange("sourceUndo", null, undoRedoManager);
    }

    private void switchReadOnlyDoc(String text) {
        saveCurrent();
        detachDocument();
        // A snapshot must not be inserted into the previous project's live document.
        shaderEditorPane.setText(text);
        shaderEditorPane.setCaretPosition(0);
        shaderEditorPane.setToolTipText("Built-in or external shader source (read-only)");
    }

    private void detachDocument() {
        undoRedoManager = null;
        currentDataObject = null;
        // NetBeans caret-row listeners run during setDocument, before the caret
        // model is replaced. Zero is valid in both the old and the empty document.
        shaderEditorPane.setCaretPosition(0);
        shaderEditorPane.setDocument(shaderEditorPane.getEditorKit().createDefaultDocument());
        shaderEditorPane.setEditable(false);
        firePropertyChange("sourceUndo", null, UndoRedo.NONE);
    }

    UndoRedo sourceUndoRedo() {
        return shaderEditorPane.isEditable() && undoRedoManager != null ? undoRedoManager : UndoRedo.NONE;
    }

    void disposeSourceHistory() {
        detachDocument();
        sourceHistory.forEach((document, manager) -> document.removeUndoableEditListener(manager));
        sourceHistory.clear();
    }

    public void saveCurrent() {
        if (shaderEditorPane.isEditable() && currentDataObject != null && currentDataObject.isModified()) {
            try {
                currentDataObject.getLookup().lookup(EditorCookie.class).saveDocument();
                currentDataObject.setModified(false);
                if (parent != null) {
                    if (currentDataObject.getPrimaryFile().getExt().equalsIgnoreCase("j3sn")) {
                        parent.reload();
                    }
                    parent.refresh();
                }
            } catch (IOException exception) {
                Exceptions.printStackTrace(exception);
            }
        }
    }

    private class Tab extends JToggleButton {
        DataObject dataObject;
    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        buttonGroup1 = new javax.swing.ButtonGroup();
        jScrollPane1 = new javax.swing.JScrollPane();
        shaderEditorPane = new javax.swing.JEditorPane();
        header = new javax.swing.JPanel();
        headerText = new javax.swing.JLabel();
        closeButton = new javax.swing.JButton();
        buttonPanel = new javax.swing.JPanel();
        jToggleButton1 = new javax.swing.JToggleButton();

        jScrollPane1.setMinimumSize(new java.awt.Dimension(0, 0));

        shaderEditorPane.setBorder(null);
        shaderEditorPane.setText(org.openide.util.NbBundle.getMessage(ShaderEditPanel.class, "ShaderEditPanel.shaderEditorPane.text")); // NOI18N
        jScrollPane1.setViewportView(shaderEditorPane);

        header.setBorder(javax.swing.BorderFactory.createEtchedBorder());

        headerText.setFont(new java.awt.Font("Tahoma", 1, 11)); // NOI18N
        headerText.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        headerText.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/core/editor/icons/fragment.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(headerText, org.openide.util.NbBundle.getMessage(ShaderEditPanel.class, "ShaderEditPanel.headerText.text")); // NOI18N

        closeButton.setFont(new java.awt.Font("Tahoma", 1, 8)); // NOI18N
        closeButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/com/jme3/gde/core/editor/icons/out.png"))); // NOI18N
        org.openide.awt.Mnemonics.setLocalizedText(closeButton, org.openide.util.NbBundle.getMessage(ShaderEditPanel.class, "ShaderEditPanel.closeButton.text")); // NOI18N
        closeButton.setToolTipText(org.openide.util.NbBundle.getMessage(ShaderEditPanel.class, "ShaderEditPanel.closeButton.toolTipText")); // NOI18N
        closeButton.setMargin(new java.awt.Insets(0, 0, 0, 0));
        closeButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                closeButtonActionPerformed(evt);
            }
        });

        javax.swing.GroupLayout headerLayout = new javax.swing.GroupLayout(header);
        header.setLayout(headerLayout);
        headerLayout.setHorizontalGroup(
            headerLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(headerLayout.createSequentialGroup()
                .addComponent(headerText, javax.swing.GroupLayout.DEFAULT_SIZE, 613, Short.MAX_VALUE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(closeButton, javax.swing.GroupLayout.PREFERRED_SIZE, 16, javax.swing.GroupLayout.PREFERRED_SIZE))
        );
        headerLayout.setVerticalGroup(
            headerLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(headerLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                .addComponent(headerText, javax.swing.GroupLayout.PREFERRED_SIZE, 19, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addComponent(closeButton, javax.swing.GroupLayout.PREFERRED_SIZE, 19, javax.swing.GroupLayout.PREFERRED_SIZE))
        );

        buttonPanel.setAlignmentX(0.0F);
        buttonPanel.setAlignmentY(0.0F);
        buttonPanel.setPreferredSize(new java.awt.Dimension(73, 29));
        buttonPanel.setLayout(new javax.swing.BoxLayout(buttonPanel, javax.swing.BoxLayout.LINE_AXIS));

        org.openide.awt.Mnemonics.setLocalizedText(jToggleButton1, org.openide.util.NbBundle.getMessage(ShaderEditPanel.class, "ShaderEditPanel.jToggleButton1.text")); // NOI18N
        buttonPanel.add(jToggleButton1);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(header, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
            .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 645, Short.MAX_VALUE)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, layout.createSequentialGroup()
                .addComponent(buttonPanel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, layout.createSequentialGroup()
                .addComponent(header, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(buttonPanel, javax.swing.GroupLayout.PREFERRED_SIZE, 21, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 492, Short.MAX_VALUE))
        );
    }// </editor-fold>//GEN-END:initComponents

    private void closeButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_closeButtonActionPerformed
        setVisible(false);
        saveCurrent();
        detachDocument();


    }//GEN-LAST:event_closeButtonActionPerformed


    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.ButtonGroup buttonGroup1;
    private javax.swing.JPanel buttonPanel;
    private javax.swing.JButton closeButton;
    private javax.swing.JPanel header;
    private javax.swing.JLabel headerText;
    private javax.swing.JScrollPane jScrollPane1;
    private javax.swing.JToggleButton jToggleButton1;
    private javax.swing.JEditorPane shaderEditorPane;
    // End of variables declaration//GEN-END:variables
}
