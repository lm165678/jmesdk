package com.jme3.gde.cinematics;

import com.jme3.gde.core.scene.PreviewRequest;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneListener;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.input.awt.AwtMouseInput;
import com.jme3.renderer.Camera;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.function.Consumer;
import org.openide.filesystems.FileObject;

/**
 * Temporary left-button tool for the bound AWT Viewer. Motion, wheel and
 * navigation stay connected. Only copied data crosses the render/EDT boundary.
 */
final class ViewerPathTool extends MouseAdapter implements SceneListener, AutoCloseable {
    private final SceneApplication app;
    private final SceneRequest request;
    private final Component panel;
    private final Consumer<PathGizmo.Edit> edited;
    private final Consumer<String> ended;
    private final MouseListener input;
    private volatile boolean closed;
    private volatile long version;
    private PathGizmo gizmo;
    private boolean pressed;

    static SceneRequest requireScene(SceneApplication app, FileObject source) {
        SceneRequest current = app == null ? null : app.getCurrentSceneRequest();
        if (current == null || source == null || current.getDataObject() == null
                || !source.equals(current.getDataObject().getPrimaryFile())) {
            throw new IllegalStateException("Open the bound source scene in 3D Viewer first");
        }
        return current;
    }

    ViewerPathTool(FileObject source, Consumer<PathGizmo.Edit> edited, Consumer<String> ended) {
        app = SceneApplication.getExistingApplication();
        request = requireScene(app, source);
        this.edited = edited;
        this.ended = ended;
        panel = app.getMainPanel();
        input = java.util.Arrays.stream(panel.getMouseListeners())
                .filter(AwtMouseInput.class::isInstance).findFirst()
                .orElseThrow(() -> new IllegalStateException("Path editing requires an active AWT Viewer"));
        // Route only primary clicks away from the scene selection/transform tool.
        panel.removeMouseListener(input);
        panel.addMouseListener(this);
        panel.addMouseMotionListener(this);
        app.addSceneListener(this);
    }

    void show(MoviePath snapshot, int index, float distance) {
        version++;
        submit(g -> g.set(snapshot, index, distance, app.getCamera()));
    }

    private void submit(Consumer<PathGizmo> task) {
        long token = version;
        app.enqueuePreviewTask(() -> {
            if (closed || version != token) {
                return null;
            }
            try {
                if (request != app.getCurrentSceneRequest()) {
                    throw new IllegalStateException("Viewer scene changed");
                }
                if (gizmo == null) {
                    gizmo = new PathGizmo(app.getAssetManager(), request.getRootNode());
                    app.getOverlayView().attachScene(gizmo.overlay);
                    app.getStateManager().attach(gizmo);
                }
                task.accept(gizmo);
            } catch (RuntimeException ex) {
                if (gizmo != null) {
                    gizmo.setEnabled(false);
                }
                EventQueue.invokeLater(() -> {
                    if (!closed) {
                        finish(ex.getMessage());
                    }
                });
            }
            return null;
        });
    }

    private void pointer(MouseEvent event, boolean start) {
        float nx = event.getX() / (float) Math.max(1, panel.getWidth());
        float ny = 1f - event.getY() / (float) Math.max(1, panel.getHeight());
        boolean remove = event.isAltDown();
        boolean insert = event.isShiftDown();
        boolean vertical = event.isControlDown();
        submit(g -> {
            Camera camera = app.getCamera();
            float x = nx * camera.getWidth();
            float y = ny * camera.getHeight();
            if (start) {
                g.press(camera, x, y, remove, insert);
            } else {
                g.drag(camera, x, y, vertical);
            }
        });
    }

    @Override
    public void mousePressed(MouseEvent event) {
        if (event.getButton() == MouseEvent.BUTTON1) {
            pressed = true;
            pointer(event, true);
        } else {
            input.mousePressed(event);
        }
    }

    @Override
    public void mouseDragged(MouseEvent event) {
        if (pressed && (event.getModifiersEx() & MouseEvent.BUTTON1_DOWN_MASK) != 0) {
            pointer(event, false);
        }
    }

    @Override
    public void mouseReleased(MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1) {
            input.mouseReleased(event);
        } else if (pressed) {
            pressed = false;
            long token = version;
            submit(g -> {
                var edit = g.release();
                EventQueue.invokeLater(() -> {
                    if (!closed && token == version && app.getCurrentSceneRequest() == request) {
                        edited.accept(edit);
                    }
                });
            });
        }
    }

    @Override
    public void mouseEntered(MouseEvent event) {
        input.mouseEntered(event);
    }

    @Override
    public void mouseExited(MouseEvent event) {
        input.mouseExited(event);
    }

    @Override
    public void sceneClosed(SceneRequest scene) {
        if (request == scene) {
            EventQueue.invokeLater(() -> finish("Path editing ended when the source scene closed"));
        }
    }

    @Override
    public void sceneOpened(SceneRequest scene) {
        if (request != scene) {
            EventQueue.invokeLater(() -> finish("Path editing ended when the scene changed"));
        }
    }

    @Override
    public void previewCreated(PreviewRequest preview) {
    }

    private void finish(String message) {
        if (!closed) {
            close();
            ended.accept(message);
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        app.removeSceneListener(this);
        panel.removeMouseListener(this);
        panel.removeMouseMotionListener(this);
        if (!java.util.Arrays.asList(panel.getMouseListeners()).contains(input)) {
            panel.addMouseListener(input);
        }
        app.enqueuePreviewTask(() -> {
            if (gizmo != null) {
                app.getStateManager().detach(gizmo);
                app.getOverlayView().detachScene(gizmo.overlay);
                gizmo = null;
            }
            return null;
        });
    }
}
