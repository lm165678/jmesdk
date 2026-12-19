/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package com.jme3.gde.modelimporter;

import java.awt.Component;
import javax.swing.event.ChangeListener;
import org.openide.WizardDescriptor;
import org.openide.util.HelpCtx;

@SuppressWarnings({"unchecked", "rawtypes"})
public class ModelImporterWizardPanel4 implements WizardDescriptor.ValidatingPanel {

    /**
     * The visual component that displays this panel. If you need to access the
     * component from this class, just use getComponent().
     */
    private ModelImporterVisualPanel4 component;
    private javax.swing.JPanel page;
    private javax.swing.JCheckBox instances;
    private com.jme3.gde.core.scene.instances.InstanceOptions.Form form;
    private com.jme3.gde.core.scene.instances.InstanceOptions settings;

    // Get the visual component for the panel. In this template, the component
    // is kept separate. This can be more efficient: if the wizard is created
    // but never displayed, or not all panels are displayed, it is better to
    // create only those which really need to be visible.
    public Component getComponent() {
        if (component == null) {
            component = new ModelImporterVisualPanel4();
            page = new javax.swing.JPanel(new java.awt.BorderLayout(6, 6));
            page.setName(com.jme3.gde.core.assets.WorldEditorMessages.text("instanceDestination"));
            page.add(component, java.awt.BorderLayout.CENTER);
            instances = new javax.swing.JCheckBox(
                    com.jme3.gde.core.assets.WorldEditorMessages.text("instanceImport"));
            form = new com.jme3.gde.core.scene.instances.InstanceOptions.Form();
            form.active(false);
            instances.addActionListener(event -> form.active(instances.isSelected()));
            var options = new javax.swing.JPanel(new java.awt.BorderLayout());
            options.add(instances, java.awt.BorderLayout.NORTH);
            options.add(form, java.awt.BorderLayout.CENTER);
            var help = new javax.swing.JTextArea(com.jme3.gde.core.assets.WorldEditorMessages.text("instanceToolsHint"), 3, 36);
            help.setLineWrap(true);
            help.setWrapStyleWord(true);
            help.setEditable(false);
            help.setOpaque(false);
            options.add(help, java.awt.BorderLayout.SOUTH);
            page.add(options, java.awt.BorderLayout.SOUTH);
        }
        return page;
    }

    /** Commit on the EDT before the importer worker starts copying files. */
    @Override
    public void validate() throws org.openide.WizardValidationException {
        try {
            settings = instances.isSelected() ? form.value() : null;
        } catch (java.text.ParseException error) {
            throw new org.openide.WizardValidationException(form, error.getMessage(), error.getMessage());
        }
    }

    public HelpCtx getHelp() {
        // Show no Help button for this panel:
        return new HelpCtx("sdk.model_loader_and_viewer");
        // If you have context help:
        // return new HelpCtx(SampleWizardPanel1.class);
    }

    public boolean isValid() {
        // If it is always OK to press Next or Finish, then:
        return true;
        // If it depends on some condition (form filled out...), then:
        // return someCondition();
        // and when this condition changes (last form field filled in...) then:
        // fireChangeEvent();
        // and uncomment the complicated stuff below.
    }

    public final void addChangeListener(ChangeListener l) {
    }

    public final void removeChangeListener(ChangeListener l) {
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
    public void readSettings(Object settings) {
        WizardDescriptor wizard = (WizardDescriptor) settings;
        component.loadSettings(wizard);
        var key = (com.jme3.asset.AssetKey<?>) wizard.getProperty("mainkey");
        boolean converting = key == null || !"j3o".equalsIgnoreCase(key.getExtension());
        instances.setEnabled(converting);
        if (!converting) {
            instances.setSelected(false);
        }
        form.active(instances.isSelected());
    }

    public void storeSettings(Object settings) {
        component.applySettings((WizardDescriptor)settings);
        ((WizardDescriptor) settings).putProperty("instanceOptions", this.settings);
    }
}
