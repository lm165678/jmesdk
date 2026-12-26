package com.jme3.gde.core.scene.vegetation;

import com.jme3.collision.CollisionResults;
import com.jme3.gde.core.assets.WorldEditorMessages;
import com.jme3.gde.core.assets.WorldEditorSupport;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.gde.core.scene.controller.AbstractCameraController;
import com.jme3.gde.core.undoredo.AbstractUndoableSceneEdit;
import com.jme3.gde.core.undoredo.SceneUndoRedoManager;
import com.jme3.input.KeyInput;
import com.jme3.input.event.KeyInputEvent;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Ray;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.VertexBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.openide.util.Lookup;

/** Owns camera/brush input while the independent vegetation workspace is active. */
final class VegetationCameraController extends AbstractCameraController {
    private final SceneRequest scene;
    private final SceneUndoRedoManager undo;
    private final Consumer<String> status;
    private final Runnable exit;
    private final Geometry outline;
    private VegetationEditorPanel.Settings settings;
    private VegetationStroke stroke;
    private final List<AbstractUndoableSceneEdit> selections = new ArrayList<>();
    private Vector3f lastDab;
    private float elapsed;
    private boolean armed;
    private boolean reported;
    private boolean leftShift;
    private boolean rightShift;

    VegetationCameraController(SceneRequest scene, Consumer<String> status, Runnable exit) {
        super(SceneApplication.getApplication().getCamera(), SceneApplication.getApplication().getInputManager());
        this.scene = scene;
        VegetationStroke.prepareSurfaces(scene.getRootNode());
        this.status = status;
        this.exit = exit;
        undo = java.util.Objects.requireNonNull(Lookup.getDefault().lookup(SceneUndoRedoManager.class), "Scene undo service is unavailable");
        Mesh mesh = new Mesh();
        mesh.setMode(Mesh.Mode.LineStrip);
        float[] points = new float[97 * 3];
        for (int i = 0; i <= 96; i++) {
            double angle = i * Math.PI * 2 / 96;
            points[i * 3] = (float) Math.cos(angle);
            points[i * 3 + 2] = (float) Math.sin(angle);
        }
        mesh.setBuffer(VertexBuffer.Type.Position, 3, points);
        mesh.updateBound();
        outline = new Geometry("Vegetation brush", mesh);
        Material material = new Material(scene.getManager(), "Common/MatDefs/Misc/Unshaded.j3md");
        material.setColor("Color", new ColorRGBA(.3f, 1, .5f, 1));
        material.getAdditionalRenderState().setDepthTest(true);
        outline.setMaterial(material);
        outline.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
        outline.setCullHint(Spatial.CullHint.Always);
        scene.getToolNode().attachChild(outline);
    }

    void configure(VegetationEditorPanel.Settings settings) {
        finish();
        armed = false;
        this.settings = settings;
        outline.setCullHint(Spatial.CullHint.Always);
    }

    @Override
    public boolean useCameraControls() {
        return settings == null || !settings.active() || settings.types().isEmpty() || shiftModifier;
    }

    @Override
    public void onAction(String action, boolean pressed, float tpf) {
        if (action.equals("MouseButtonLeft")) {
            if (pressed) {
                armed = !useCameraControls();
                reported = false;
            } else {
                finish();
                armed = false;
            }
        }
        super.onAction(action, pressed, tpf);
    }

    @Override
    public void onKeyEvent(KeyInputEvent event) {
        super.onKeyEvent(event);
        if (event.getKeyCode() == KeyInput.KEY_LSHIFT) {
            leftShift = event.isPressed();
        } else if (event.getKeyCode() == KeyInput.KEY_RSHIFT) {
            rightShift = event.isPressed();
        }
        shiftModifier = leftShift || rightShift;
        if (event.isPressed() && (event.getKeyCode() == KeyInput.KEY_LSHIFT || event.getKeyCode() == KeyInput.KEY_RSHIFT)) {
            finish();
            armed = false;
        }
        if (event.isPressed() && event.getKeyCode() == KeyInput.KEY_ESCAPE) {
            finish();
            armed = false;
            java.awt.EventQueue.invokeLater(exit);
        }
    }

    @Override
    protected void checkClick(int button, boolean pressed) {
        if (button == 0 && pressed && armed) {
            dab();
        }
    }

    @Override
    protected void checkDragged(int button, boolean pressed) {
        if (button == 0 && pressed && armed && elapsed >= .05f) {
            dab();
        }
    }

    @Override
    public void update(float tpf) {
        elapsed += tpf;
        super.update(tpf);
        if (useCameraControls()) {
            outline.setCullHint(Spatial.CullHint.Always);
            return;
        }
        Vector3f hit = pick();
        if (hit != null && !useCameraControls()) {
            outline.setLocalTranslation(hit.add(0, .06f, 0));
            outline.setLocalScale(settings.radius());
            outline.setCullHint(Spatial.CullHint.Never);
        } else {
            outline.setCullHint(Spatial.CullHint.Always);
        }
    }

    private Vector3f pick() {
        if (!(scene.getRootNode() instanceof Node root)) {
            return null;
        }
        Vector2f cursor = new Vector2f(mouseX, mouseY);
        Vector3f start = cam.getWorldCoordinates(cursor, 0);
        Vector3f end = cam.getWorldCoordinates(cursor, 1);
        Vector3f direction = end.subtract(start);
        if (!Vector3f.isValidVector(direction) || direction.lengthSquared() == 0) {
            return null;
        }
        CollisionResults results = new CollisionResults();
        VegetationStroke.collideSurfaces(root, new Ray(start, direction.normalizeLocal()), results);
        for (var collision : results) {
            if (collision.getGeometry() != null && !VegetationStroke.insideVegetation(collision.getGeometry())
                    && collision.getGeometry().getCullHint() != Spatial.CullHint.Always && Vector3f.isValidVector(collision.getContactPoint())) {
                return collision.getContactPoint().clone();
            }
        }
        return null;
    }

    private void dab() {
        if (reported || useCameraControls() || SceneApplication.getApplication().getCurrentSceneRequest() != scene) {
            return;
        }
        Vector3f hit = pick();
        if (hit == null || lastDab != null && lastDab.distanceSquared(hit) < settings.radius() * settings.radius() * .04f) {
            return;
        }
        try {
            Node root = (Node) scene.getRootNode();
            if (settings.mode() == 0) {
                if (stroke == null) {
                    stroke = new VegetationStroke(root, settings.types(), settings.collectionSize(), System.nanoTime(),
                            () -> scene.getDataObject().setModified(true), settings.fastCellSize());
                }
                stroke.dab(hit, settings.radius(), settings.strength());
                status.accept(java.text.MessageFormat.format(WorldEditorMessages.text("vegetationStrokeCount"), stroke.getPlacementCount()));
            } else {
                VegetationSelectionEdit.Mode mode = VegetationSelectionEdit.Mode.values()[settings.mode() - 1];
                Runnable dirty = () -> scene.getDataObject().setModified(true);
                if (settings.fastCellSize() > 0) {
                    var edit = FastVegetation.select(root, settings, hit, mode, dirty);
                    if (edit.count() > 0) {
                        edit.sceneRedo();
                        selections.add(edit);
                    }
                } else {
                    var types = new java.util.HashSet<String>();
                    settings.types().forEach(type -> types.add(type.type().getId()));
                    VegetationSelectionEdit edit = VegetationSelectionEdit.prepare(root, types, hit, settings.radius(), mode, dirty);
                    if (edit.getPlacementCount() > 0) {
                        edit.sceneRedo();
                        selections.add(edit);
                    }
                }
            }
            lastDab = hit;
            elapsed = 0;
        } catch (RuntimeException failure) {
            finish();
            reported = true;
            WorldEditorSupport.error(failure);
        }
    }

    private void finish() {
        lastDab = null;
        VegetationStroke finished = stroke;
        stroke = null;
        boolean mutated = finished != null && !finished.isEmpty() || !selections.isEmpty();
        SceneRequest active = SceneApplication.getApplication().getCurrentSceneRequest();
        if (active == null || active.getDataObject() != scene.getDataObject() || active.getRootNode() != scene.getRootNode()) {
            // Closing a document already discarded its history; a late input reset must not append old edits.
            selections.clear();
            return;
        }
        if (finished != null && !finished.isEmpty()) {
            undo.addEdit(this, withRefresh(finished));
        }
        if (!selections.isEmpty()) {
            List<AbstractUndoableSceneEdit> edits = List.copyOf(selections);
            selections.clear();
            undo.addEdit(this, withRefresh(new AbstractUndoableSceneEdit() {
                @Override
                public void sceneUndo() {
                    for (int i = edits.size() - 1; i >= 0; i--) {
                        edits.get(i).sceneUndo();
                    }
                }

                @Override
                public void sceneRedo() {
                    for (AbstractUndoableSceneEdit edit : edits) {
                        edit.sceneRedo();
                    }
                }

                @Override
                public String getPresentationName() {
                    return edits.get(0).getPresentationName();
                }
            }));
        }
        if (mutated) {
            refresh();
        }
    }

    private AbstractUndoableSceneEdit withRefresh(AbstractUndoableSceneEdit edit) {
        return new AbstractUndoableSceneEdit() {
            @Override
            public void sceneUndo() {
                edit.sceneUndo();
            }

            @Override
            public void sceneRedo() {
                edit.sceneRedo();
            }

            @Override
            public void awtUndo() {
                refresh();
            }

            @Override
            public void awtRedo() {
                refresh();
            }

            @Override
            public String getPresentationName() {
                return edit.getPresentationName();
            }
        };
    }

    private void refresh() {
        java.awt.EventQueue.invokeLater(() -> {
            if (SceneApplication.getApplication().getCurrentSceneRequest() == scene) {
                scene.getJmeNode().refresh(true);
            }
        });
    }

    @Override
    public void resetInputState() {
        finish();
        armed = false;
        leftShift = false;
        rightShift = false;
        super.resetInputState();
    }

    @Override
    public void disable() {
        super.disable();
        SceneApplication.getApplication().enqueue(() -> {
            finish();
            outline.removeFromParent();
            return null;
        });
    }
}
