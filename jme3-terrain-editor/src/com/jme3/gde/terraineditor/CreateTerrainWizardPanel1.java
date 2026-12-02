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

import java.awt.Component;
import javax.swing.event.ChangeListener;
import org.openide.WizardDescriptor;
import org.openide.util.HelpCtx;

@SuppressWarnings({"unchecked", "rawtypes"})
public class CreateTerrainWizardPanel1 implements WizardDescriptor.Panel {

    /**
     * The visual component that displays this panel. If you need to access the
     * component from this class, just use getComponent().
     */
    private Component component;
    private final org.openide.util.ChangeSupport changes = new org.openide.util.ChangeSupport(this);
    private WizardDescriptor wizard;

    // Get the visual component for the panel. In this template, the component
    // is kept separate. This can be more efficient: if the wizard is created
    // but never displayed, or not all panels are displayed, it is better to
    // create only those which really need to be visible.
    @Override
    public Component getComponent() {
        if (component == null) {
            component = new CreateTerrainVisualPanel1();
            CreateTerrainVisualPanel1 panel = (CreateTerrainVisualPanel1) component;
            javax.swing.event.DocumentListener listener = new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent event) {
                    changes.fireChange();
                }
                public void removeUpdate(javax.swing.event.DocumentEvent event) {
                    changes.fireChange();
                }
                public void changedUpdate(javax.swing.event.DocumentEvent event) {
                    changes.fireChange();
                }
            };
            panel.getTotalSizeField().getDocument().addDocumentListener(listener);
            panel.getPatchSizeField().getDocument().addDocumentListener(listener);
            panel.getVertexSpacingField().getDocument().addDocumentListener(listener);
        }
        return component;
    }

    @Override
    public HelpCtx getHelp() {
        // Show no Help button for this panel:
        return HelpCtx.DEFAULT_HELP;
        // If you have context help:
        // return new HelpCtx(SampleWizardPanel1.class);
    }

    @Override
    public boolean isValid() {
        CreateTerrainVisualPanel1 panel = (CreateTerrainVisualPanel1) getComponent();
        boolean valid = false;
        try {
            int total = Integer.parseInt(panel.getTotalSizeField().getText().trim());
            int patch = Integer.parseInt(panel.getPatchSizeField().getText().trim());
            float spacing = Float.parseFloat(panel.getVertexSpacingField().getText().trim());
            valid = total >= 32 && total <= 4096 && (total & (total - 1)) == 0
                    && patch >= 8 && patch < total && (patch & (patch - 1)) == 0
                    && Float.isFinite(spacing) && spacing > 0f;
        } catch (NumberFormatException exception) {
            valid = false;
        }
        if (wizard != null) {
            wizard.putProperty(WizardDescriptor.PROP_ERROR_MESSAGE, valid ? null
                    : "Use power-of-two terrain quads (32–4096), a smaller patch (at least 8), and positive finite spacing.");
        }
        return valid;
        // If it depends on some condition (form filled out...), then:
        // return someCondition();
        // and when this condition changes (last form field filled in...) then:
        // fireChangeEvent();
        // and uncomment the complicated stuff below.
    }

    @Override
    public final void addChangeListener(ChangeListener l) {
        changes.addChangeListener(l);
    }

    @Override
    public final void removeChangeListener(ChangeListener l) {
        changes.removeChangeListener(l);
    }
    /*
    private final Set<ChangeListener> listeners = new HashSet<ChangeListener>(1); // or can use ChangeSupport in NB 6.0
    public final void addChangeListener(ChangeListener l) {
    synchronized (listeners) {
    listeners.add(l);
    }
    }
    public final void removeChangeListener(ChangeListener l) {
    synchronized (listeners) {
    listeners.remove(l);
    }
    }
    protected final void fireChangeEvent() {
    Iterator<ChangeListener> it;
    synchronized (listeners) {
    it = new HashSet<ChangeListener>(listeners).iterator();
    }
    ChangeEvent ev = new ChangeEvent(this);
    while (it.hasNext()) {
    it.next().stateChanged(ev);
    }
    }
     */

    // You can use a settings object to keep track of state. Normally the
    // settings object will be the WizardDescriptor, so you can use
    // WizardDescriptor.getProperty & putProperty to store information entered
    // by the user.
    @Override
    public void readSettings(Object settings) {
        wizard = (WizardDescriptor) settings;
    }

    @Override
    public void storeSettings(Object settings) {
        WizardDescriptor wiz = (WizardDescriptor) settings;
        CreateTerrainVisualPanel1 comp = (CreateTerrainVisualPanel1) getComponent();
        int totalSize = Integer.parseInt(comp.getTotalSizeField().getText().trim()) + 1;
        int patchSize = Integer.parseInt(comp.getPatchSizeField().getText().trim()) + 1;
        wiz.putProperty("totalSize", totalSize );
        wiz.putProperty("patchSize", patchSize );
        wiz.putProperty("vertexSpacing", Float.parseFloat(comp.getVertexSpacingField().getText().trim()));
        wiz.putProperty("legacyMaterial", comp.getLegacyMaterialCheckBox().isSelected());
        wiz.putProperty("advancedMaterial", comp.getAdvancedMaterialCheckBox().isSelected());
    }
}
