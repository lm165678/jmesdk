package com.jme3.gde.modelimporter;

import static com.jme3.gde.core.assets.WorldEditorMessages.text;
import com.jme3.bounding.BoundingBox;
import com.jme3.bounding.BoundingSphere;
import com.jme3.gde.core.assets.SkinnedPreviewBounds;
import com.jme3.gde.core.scene.OffScenePanel;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.light.AmbientLight;
import com.jme3.light.DirectionalLight;
import com.jme3.math.ColorRGBA;
import com.jme3.math.FastMath;
import com.jme3.math.Vector3f;
import com.jme3.scene.Spatial;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Lighting and camera belong to this preview, never to the imported model.
 * 第一步：在 Import Model 的预览页查看自动取景的模型。
 * 第二步：按住左键拖动环绕模型，滚轮缩放。第三步：Fit 以当前角度重新完整取景。
 * Input runs on the EDT. Only the preview render queue touches camera and lights.
 */
class ImportPreview extends OffScenePanel {
    private final Consumer<Runnable> render;
    private float yaw;
    private float pitch;
    private float radius;
    private float distance;
    private boolean lit;

    ImportPreview() {
        this(task -> SceneApplication.getApplication().enqueue(() -> {
            task.run();
            return null;
        }));
    }

    ImportPreview(Consumer<Runnable> render) {
        super(320, 320);
        this.render = render;
        setToolTipText(text("importOrbit"));
        var mouse = new MouseAdapter() {
            private int x;
            private int y;

            @Override
            public void mousePressed(MouseEvent event) {
                x = event.getX();
                y = event.getY();
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) {
                    orbit((x - event.getX()) * .012f, (event.getY() - y) * .012f);
                    x = event.getX();
                    y = event.getY();
                }
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent event) {
                zoom((float) event.getPreciseWheelRotation());
                event.consume();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    void showModel(Spatial model) {
        render.accept(() -> {
            if (getCamera() == null) {
                return;
            }
            var root = getRootNode();
            root.detachAllChildren();
            if (!lit) {
                root.removeLight(light);
                DirectionalLight key = new DirectionalLight();
                key.setDirection(new Vector3f(-.55f, -.8f, -1f).normalizeLocal());
                key.setColor(new ColorRGBA(.95f, .92f, .9f, 1f));
                root.addLight(key);
                AmbientLight fill = new AmbientLight();
                fill.setColor(new ColorRGBA(.10f, .11f, .12f, 1f));
                root.addLight(fill);
                root.addLight(environment());
                lit = true;
            }
            if (model != null) {
                // Pose fitting can change cull hints. Keep these on a private
                // preview copy, never on the model passed to the next page.
                root.attachChild(model.clone());
                root.updateLogicalState(0f);
                yaw = FastMath.QUARTER_PI;
                pitch = .32f;
                fitNow();
            }
        });
    }

    // PBR samples the native SH polynomial and a prefiltered reflection map.
    // A constant radiance needs just coefficient zero and a single texel per face.
    private static com.jme3.light.EnvironmentLight environment() {
        var sky = new com.jme3.light.EnvironmentLight();
        Vector3f[] sh = new Vector3f[9];
        java.util.Arrays.setAll(sh, i -> new Vector3f());
        sh[0].set(.20f, .22f, .25f);
        sky.setShCoeffs(sh);
        var map = new com.jme3.texture.TextureCubeMap(1, 1, com.jme3.texture.Image.Format.RGBA8);
        map.setMinFilter(com.jme3.texture.Texture.MinFilter.BilinearNoMipMaps);
        for (int face = 0; face < 6; face++) {
            var color = com.jme3.util.BufferUtils.createByteBuffer(4);
            color.put((byte) 51).put((byte) 56).put((byte) 64).put((byte) 255).flip();
            map.getImage().setData(face, color);
        }
        sky.setPrefilteredMap(map);
        sky.setNbMipMaps(1);
        sky.setReady(true);
        return sky;
    }

    void fit() {
        render.accept(this::fitNow);
    }

    private void fitNow() {
        var camera = getCamera();
        if (camera == null || getRootNode().getQuantity() == 0) {
            return;
        }
        getRootNode().updateGeometricState();
        var bound = SkinnedPreviewBounds.fit(getRootNode().getChild(0));
        radius = 1f;
        focus.set(Vector3f.ZERO);
        if (bound != null && Vector3f.isValidVector(bound.getCenter())) {
            focus.set(bound.getCenter());
            float extent = bound instanceof BoundingBox box ? box.getExtent(null).length()
                    : bound instanceof BoundingSphere sphere ? sphere.getRadius() : 1f;
            if (Float.isFinite(extent) && extent > 0f) {
                radius = extent;
            }
        }
        float aspect = (float) camera.getWidth() / camera.getHeight();
        float halfAngle = FastMath.atan(FastMath.tan(22.5f * FastMath.DEG_TO_RAD) * Math.min(1f, aspect));
        distance = radius * 1.08f / FastMath.sin(halfAngle);
        updateCamera();
    }

    void orbit(float horizontal, float vertical) {
        render.accept(() -> {
            yaw = (yaw + horizontal) % FastMath.TWO_PI;
            pitch = FastMath.clamp(pitch + vertical, -1.55f, 1.55f);
            updateCamera();
        });
    }

    void zoom(float steps) {
        render.accept(() -> {
            distance = FastMath.clamp(distance * FastMath.pow(1.15f, steps), radius * .02f, radius * 100f);
            updateCamera();
        });
    }

    private void updateCamera() {
        var camera = getCamera();
        if (camera == null || distance <= 0f) {
            return;
        }
        float horizontal = FastMath.cos(pitch) * distance;
        Vector3f offset = new Vector3f(horizontal * FastMath.sin(yaw), FastMath.sin(pitch) * distance,
                horizontal * FastMath.cos(yaw));
        float near = Math.max(radius * .0005f, distance - radius * 1.2f);
        camera.setFrustumPerspective(45f, (float) camera.getWidth() / camera.getHeight(),
                near, distance + radius * 1.5f);
        camera.setLocation(focus.add(offset));
        camera.lookAt(focus, Vector3f.UNIT_Y);
    }
}
