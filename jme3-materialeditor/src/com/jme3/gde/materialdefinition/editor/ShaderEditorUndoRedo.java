/*
 * Copyright (c) 2009-2018 jMonkeyEngine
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
package com.jme3.gde.materialdefinition.editor;

import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.beans.PropertyChangeListener;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;
import org.openide.awt.UndoRedo;
import org.openide.util.ChangeSupport;

/** Routes editor actions while leaving graph and source document histories separate. */
final class ShaderEditorUndoRedo implements UndoRedo {
    private final Component owner;
    private final ShaderEditPanel source;
    private final Supplier<UndoRedo> graph;
    private final ChangeSupport changes = new ChangeSupport(this);
    private boolean sourceFocused;
    private final ChangeListener relay = event -> changes.fireChange();
    private final PropertyChangeListener sourceChange = event -> refresh();
    private final PropertyChangeListener focusChange = this::focusChanged;
    private UndoRedo observedGraph = UndoRedo.NONE;
    private UndoRedo observedSource = UndoRedo.NONE;

    ShaderEditorUndoRedo(Component owner, ShaderEditPanel source, Supplier<UndoRedo> graph) {
        this.owner = owner;
        this.source = source;
        this.graph = graph;
        source.addPropertyChangeListener("sourceUndo", sourceChange);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("permanentFocusOwner", focusChange);
        refresh();
    }

    private void focusChanged(java.beans.PropertyChangeEvent event) {
        if (event.getNewValue() instanceof Component focused
                && SwingUtilities.isDescendingFrom(focused, owner)) {
            sourceFocused = SwingUtilities.isDescendingFrom(focused, source);
            refresh();
        }
    }

    private UndoRedo active() {
        return sourceFocused ? source.sourceUndoRedo() : graph.get();
    }

    private void refresh() {
        UndoRedo nextGraph = graph.get();
        UndoRedo nextSource = source.sourceUndoRedo();
        if (observedGraph != nextGraph) {
            observedGraph.removeChangeListener(relay);
            observedGraph = nextGraph;
            observedGraph.addChangeListener(relay);
        }
        if (observedSource != nextSource) {
            observedSource.removeChangeListener(relay);
            observedSource = nextSource;
            observedSource.addChangeListener(relay);
        }
        changes.fireChange();
    }

    void dispose() {
        source.removePropertyChangeListener("sourceUndo", sourceChange);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removePropertyChangeListener("permanentFocusOwner", focusChange);
        observedGraph.removeChangeListener(relay);
        observedSource.removeChangeListener(relay);
    }

    @Override
    public boolean canUndo() {
        return active().canUndo();
    }

    @Override
    public boolean canRedo() {
        return active().canRedo();
    }

    @Override
    public void undo() {
        active().undo();
    }

    @Override
    public void redo() {
        active().redo();
    }

    @Override
    public void addChangeListener(ChangeListener listener) {
        changes.addChangeListener(listener);
    }

    @Override
    public void removeChangeListener(ChangeListener listener) {
        changes.removeChangeListener(listener);
    }

    @Override
    public String getUndoPresentationName() {
        return active().getUndoPresentationName();
    }

    @Override
    public String getRedoPresentationName() {
        return active().getRedoPresentationName();
    }
}
