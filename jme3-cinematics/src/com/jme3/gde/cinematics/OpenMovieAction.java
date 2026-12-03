package com.jme3.gde.cinematics;

import com.jme3.gde.core.assets.BinaryModelDataObject;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import org.openide.awt.*;
import org.openide.util.NbBundle.Messages;

@ActionID(category = "Edit", id = "com.jme3.gde.cinematics.OpenMovieAction")
@ActionRegistration(displayName = "#CTL_OpenMovie")
@ActionReference(path = "Loaders/application/jme3model/Actions", position = 185)
@Messages("CTL_OpenMovie=Open in Cinematics")
public final class OpenMovieAction implements ActionListener {

    private final BinaryModelDataObject data;

    public OpenMovieAction(BinaryModelDataObject data) {
        this.data = data;
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        CinematicsTopComponent.openScene(data);
    }
}
