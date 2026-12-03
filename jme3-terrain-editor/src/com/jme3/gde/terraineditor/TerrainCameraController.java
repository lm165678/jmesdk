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

import com.jme3.app.Application;
import com.jme3.collision.CollisionResult;
import com.jme3.collision.CollisionResults;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.controller.AbstractCameraController;
import com.jme3.input.KeyInput;
import com.jme3.input.event.KeyInputEvent;
import com.jme3.input.event.MouseMotionEvent;
import com.jme3.math.Ray;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;


/**
 * Runs in the JME thread, not awt thread.
 * Listens to mouse/camera input and relays the movements
 * to other controllers: editorController, toolController
 * 
 * @author normenhansen, bowens
 */
public class TerrainCameraController extends AbstractCameraController {

    private final TerrainCursorGesture cursorGesture = new TerrainCursorGesture();
    private TerrainToolController toolController;
    private TerrainEditorController editorController;
    private boolean forceCameraControls = false; // when user holds shift, this is true
    private boolean useCameraControls = true; // based on what a tool specifies
    private boolean terrainEditToolActivated = false;
    protected Application app;
    private float toolModifyRate = 0.05f; // how frequently (in seconds) it should update to throttle down the tool effect
    private float lastModifyTime; // last time the tool executed

    public TerrainCameraController(Camera cam) {
        super(cam, SceneApplication.getApplication().getInputManager());
        app = SceneApplication.getApplication();
    }

    public void setToolController(TerrainToolController toolController) {
        this.toolController = toolController;
    }

    public void setEditorController(TerrainEditorController editorController) {
        this.editorController = editorController;
    }

    @Override
    public void onMouseMotionEvent(MouseMotionEvent mme) {
        if ((buttonDownL || buttonDownR || buttonDownM)
                && (mme.getDX() != 0 || mme.getDY() != 0)) {
            cursorGesture.cancel();
        }
        super.onMouseMotionEvent(mme);


        // if one of the terrain edit buttons is not enabled, return
        if (!isTerrainEditButtonEnabled()) {
            return;
        }
        
        // move the marker
        Vector3f pos = getTerrainCollisionPoint();
        toolController.doMoveEditTool(pos);
        if (pos != null) {
            toolController.getCurrentTerrainTool().updateOutline(
                    (com.jme3.terrain.Terrain) editorController.getTerrain(null));
        }
    }

    private boolean isTerrainEditButtonEnabled() {
        return toolController.isTerrainEditButtonEnabled();
    }

    @Override
    public void update(float f) {
        super.update(f);

        doTerrainUpdates(f);
    }

    @Override
    protected void checkClick(int button, boolean pressed) {
        checkMouseButtonState(button, pressed);
    }
    
    @Override
    protected void checkDragged(int button, boolean pressed) {
        checkMouseButtonState(button, pressed);
    }
    
    private void checkMouseButtonState(int button, boolean pressed) {
        if (isTerrainEditButtonEnabled() && !forceCameraControls) {
            if (terrainEditToolActivated != pressed)
                toolController.doTerrainEditToolActionEnded(); // button state change, trigger undo action
            terrainEditToolActivated = pressed;
        }
        
        
        if (button == 0) {
            if (isTerrainEditButtonEnabled() && !forceCameraControls) {
                toolController.setPrimary(pressed);
                //System.out.println("primary "+pressed);

            }
        }
        
        if (button == 1) {
            if (isTerrainEditButtonEnabled() && !forceCameraControls) {
                toolController.setAlternate(pressed);
                //System.out.println("alternate "+pressed);
            }
        }
    }

    /**
     * Camera mode: double-click a terrain surface to move the green cursor and
     * orbit pivot. Single releases and camera drags never pick a new pivot.
     * Brush input keeps its existing press/hold/release behavior.
     * 第一步：退出画刷或选择相机模式；第二步：双击地表定位绿色箭头。
     * 第三步：拖动旋转镜头，松手后定位点保持不变。
     */
    @Override
    public void onAction(String name, boolean pressed, float tpf) {
        if ("MouseButtonLeft".equals(name)) {
            if (!isTerrainEditButtonEnabled() && !forceCameraControls) {
                if (pressed) {
                    cursorGesture.press(System.nanoTime(), mouseX, mouseY);
                } else if (cursorGesture.release(System.nanoTime(), mouseX, mouseY, 5f)) {
                    Vector3f pick = getTerrainCollisionPoint();
                    if (Vector3f.isValidVector(pick)) {
                        toolController.setCursorLocation(pick);
                    }
                }
            } else {
                cursorGesture.cancel();
            }
        } else if (pressed) {
            cursorGesture.cancel();
        }
        super.onAction(name, pressed, tpf);
    }

    @Override
    public void onAnalog(String name, float value, float tpf) {
        if ((name.startsWith("MouseAxis") && (buttonDownL || buttonDownR || buttonDownM))
                || name.startsWith("MouseWheel")) {
            // Record the gesture even if no motion occurs in the release frame.
            cursorGesture.cancel();
        }
        super.onAnalog(name, value, tpf);
    }

    @Override
    public void resetInputState() {
        super.resetInputState();
        cursorGesture.cancel();
    }

    @Override
    protected void checkMoved() {
    }

    /**
     * Update the terrain if it has had any editing done on it.
     * We do it with a Timer to control the intensity and frequency
     * of the editing.
     */
    private void doTerrainUpdates(float dt) {
        if (terrainEditToolActivated) {
            lastModifyTime += dt;

            if (lastModifyTime >= toolModifyRate) {
                lastModifyTime = 0;
                toolController.doTerrainEditToolActivated();
                toolController.doTerrainEditToolAlternateActivated();
                //terrainEditToolActivated = false;
                lastModifyTime = app.getContext().getTimer().getTime();
            }
        }
    }

    @Override
    public void onKeyEvent(KeyInputEvent kie) {
        cursorGesture.cancel();
        super.onKeyEvent(kie);
        if (kie.isPressed()) {
            if (KeyInput.KEY_LSHIFT == kie.getKeyCode()) {
                forceCameraControls = true;
            }
        } else if (kie.isReleased()) {
            if (KeyInput.KEY_LSHIFT == kie.getKeyCode()) {
                forceCameraControls = false;
            }
        }
        toolController.doKeyPressed(kie);
    }

    /**
     * Find where on the terrain the mouse intersects.
     */
    protected Vector3f getTerrainCollisionPoint() {

        if (editorController.getTerrain(null) == null) {
            return null;
        }

        CollisionResults results = new CollisionResults();
        Ray ray = new Ray();
        Vector3f pos = cam.getWorldCoordinates(new Vector2f(mouseX, mouseY), 0).clone();
        Vector3f dir = cam.getWorldCoordinates(new Vector2f(mouseX, mouseY), 0.3f).clone();
        dir.subtractLocal(pos).normalizeLocal();
        ray.setOrigin(pos);
        ray.setDirection(dir);
        editorController.getTerrainCollisionRoot().collideWith(ray, results);
        if (results.size() == 0) {
            return null;
        }
        for (int i = 0; i < results.size(); i++) {
            CollisionResult result = results.getCollision(i);
            if (result.getGeometry() instanceof com.jme3.terrain.geomipmap.TerrainPatch) {
                return result.getContactPoint();
            }
        }
        return null;
    }

    public void setUseCameraControls(boolean useCameraControls) {
        this.useCameraControls = useCameraControls;
    }

    @Override
    public boolean useCameraControls() {
        return useCameraControls || forceCameraControls;
    }
}
