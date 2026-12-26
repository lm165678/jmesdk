package com.jme3.gde.cinematics;

import com.jme3.app.state.AbstractAppState;
import com.jme3.asset.AssetManager;
import com.jme3.collision.CollisionResults;
import com.jme3.material.Material;
import com.jme3.math.*;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderManager;
import com.jme3.scene.*;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.util.BufferUtils;
import java.nio.FloatBuffer;

/**
 * Render-thread only. One unlit line mesh in the editor overlay, never attached
 * to the saved scene. Picking is in framebuffer pixels, even at high DPI.
 */
final class PathGizmo extends AbstractAppState {
    private static final ColorRGBA ROUTE = new ColorRGBA(.10f, .95f, .85f, 1);
    private static final ColorRGBA SELECTED = new ColorRGBA(1, .60f, .06f, 1);
    private static final ColorRGBA HANDLE = new ColorRGBA(.85f, .45f, 1, 1);
    private static final int SUBDIVISIONS = 24;
    final Node overlay = new Node("Movie route overlay");
    private final Spatial scene;
    private final Mesh mesh = new Mesh();
    private final Matrix4f lastView = new Matrix4f();
    private Camera viewer;
    private int lastHeight;
    private FloatBuffer positions;
    private FloatBuffer colors;
    private MoviePath path;
    private PathSampler sampler;
    private int selected;
    private float progress;
    private int handle;
    private boolean dragging;
    private boolean changed;
    private Vector3f dragOrigin;
    private Vector3f offset;
    private float pressY;

    PathGizmo(AssetManager assets, Spatial scene) {
        this.scene = scene;
        mesh.setMode(Mesh.Mode.Lines);
        Geometry guide = new Geometry("Movie path", mesh);
        Material material = new Material(assets, "Common/MatDefs/Misc/Unshaded.j3md");
        material.setBoolean("VertexColor", true);
        material.getAdditionalRenderState().setDepthTest(false);
        material.getAdditionalRenderState().setDepthWrite(false);
        guide.setMaterial(material);
        overlay.setCullHint(Spatial.CullHint.Always);
        overlay.attachChild(guide);
    }

    void set(MoviePath snapshot, int index, float distance, Camera camera) {
        path = snapshot;
        selected = index;
        progress = distance;
        dragging = false;
        changed = false;
        rebuild(camera);
    }

    private void rebuild(Camera camera) {
        sampler = new PathSampler(path, scene);
        draw(camera);
    }

    @Override
    public void render(RenderManager manager) {
        // Keep the handles facing the user at the same pixel size while navigating.
        if (viewer != null && (lastHeight != viewer.getHeight()
                || !lastView.equals(viewer.getViewProjectionMatrix()))) {
            draw(viewer);
        }
    }

    private Vector3f point(int index, int part) {
        Vector3f p = path.points.get(index).position().clone();
        if (part != 0) {
            p.addLocal(PathSampler.handle(path, index, part > 0));
        }
        return sampler.project(p);
    }

    private boolean hasHandle(int index, int part) {
        return path.curve == MoviePath.Curve.BEZIER && index == selected
                && (part < 0 ? index > 0 : index + 1 < path.points.size());
    }

    private static float units(Camera cam, Vector3f at) {
        float h = Math.abs(cam.getFrustumTop() - cam.getFrustumBottom());
        if (!cam.isParallelProjection()) {
            float depth = at.subtract(cam.getLocation()).dot(cam.getDirection());
            h *= Math.max(cam.getFrustumNear(), depth) / cam.getFrustumNear();
        }
        return h / Math.max(1, cam.getHeight());
    }

    private void line(Vector3f a, Vector3f b, ColorRGBA color) {
        positions.put(a.x).put(a.y).put(a.z).put(b.x).put(b.y).put(b.z);
        for (int i = 0; i < 2; i++) {
            colors.put(color.r).put(color.g).put(color.b).put(1);
        }
    }

    private void marker(Camera cam, Vector3f p, float pixels, ColorRGBA color) {
        float r = units(cam, p) * pixels;
        Vector3f right = cam.getLeft().mult(r);
        Vector3f up = cam.getUp().mult(r);
        Vector3f a = p.add(up);
        Vector3f b = p.add(right);
        Vector3f c = p.subtract(up);
        Vector3f d = p.subtract(right);
        line(a, b, color);
        line(b, c, color);
        line(c, d, color);
        line(d, a, color);
    }

    private void draw(Camera cam) {
        viewer = cam;
        lastHeight = cam.getHeight();
        lastView.set(cam.getViewProjectionMatrix());
        int n = path.points.size();
        if (n == 0) {
            overlay.setCullHint(Spatial.CullHint.Always);
            return;
        }
        int vertices = 2 * (n * (SUBDIVISIONS + 6) + 16);
        if (positions == null || positions.capacity() < 3 * vertices) {
            int capacity = Integer.highestOneBit(vertices) * 2;
            positions = BufferUtils.createFloatBuffer(capacity * 3);
            colors = BufferUtils.createFloatBuffer(capacity * 4);
        }
        positions.clear();
        colors.clear();
        for (int i = 0; i < n; i++) {
            Vector3f p = point(i, 0);
            marker(cam, p, i == selected ? 9 : 6, i == selected ? SELECTED : ColorRGBA.White);
            if (i == selected) {
                for (int part = -1; part <= 1; part += 2) {
                    if (hasHandle(i, part)) {
                        Vector3f tip = point(i, part);
                        line(p, tip, HANDLE);
                        marker(cam, tip, 5, HANDLE);
                    }
                }
            }
            if (i + 1 < n) {
                for (int j = 1; j <= SUBDIVISIONS; j++) {
                    Vector3f q = sampler.segment(i, j / (float) SUBDIVISIONS);
                    line(p, q, ROUTE);
                    if (j == SUBDIVISIONS / 2) {
                        Vector3f back = p.subtract(q).normalizeLocal().multLocal(units(cam, q) * 12);
                        Vector3f side = back.cross(cam.getDirection()).multLocal(.45f);
                        line(q, q.add(back).addLocal(side), ROUTE);
                        line(q, q.add(back).subtractLocal(side), ROUTE);
                    }
                    p = q;
                }
            }
        }
        marker(cam, sampler.position(progress), 12, ColorRGBA.Yellow);
        positions.flip();
        colors.flip();
        mesh.setBuffer(VertexBuffer.Type.Position, 3, positions);
        mesh.setBuffer(VertexBuffer.Type.Color, 4, colors);
        mesh.updateCounts();
        mesh.updateBound();
        overlay.setCullHint(Spatial.CullHint.Never);
        overlay.updateGeometricState();
    }

    private static Ray ray(Camera cam, float x, float y) {
        Vector2f mouse = new Vector2f(x, y);
        Vector3f near = cam.getWorldCoordinates(mouse, 0);
        Vector3f far = cam.getWorldCoordinates(mouse, .5f);
        return new Ray(near, far.subtractLocal(near).normalizeLocal());
    }

    private Vector3f hit(Camera cam, float x, float y, Vector3f plane) {
        Ray ray = ray(cam, x, y);
        TerrainQuad ground = PathSampler.terrain(path, scene);
        if (ground != null) {
            CollisionResults hits = new CollisionResults();
            ground.collideWith(ray, hits);
            if (hits.size() == 0) {
                return null;
            }
            return sampler.project(hits.getClosestCollision().getContactPoint().clone());
        }
        // Free camera points start ten units ahead. Drag in a view-parallel plane.
        if (plane == null) {
            plane = cam.getLocation().add(cam.getDirection().mult(10));
        }
        float distance = plane.subtract(ray.getOrigin()).dot(cam.getDirection())
                / ray.getDirection().dot(cam.getDirection());
        if (!Float.isFinite(distance) || distance <= 0) {
            return null;
        }
        return ray.getOrigin().add(ray.getDirection().mult(distance));
    }

    void press(Camera cam, float x, float y, boolean remove, boolean insert) {
        dragging = false;
        changed = false;
        int index = -1;
        float best = 12 * 12;
        for (int i = 0; i < path.points.size(); i++) {
            for (int part = -1; part <= 1; part++) {
                if (part != 0 && !hasHandle(i, part)) {
                    continue;
                }
                Vector3f p = cam.getScreenCoordinates(point(i, part));
                float d = (p.x - x) * (p.x - x) + (p.y - y) * (p.y - y);
                if (p.z >= 0 && p.z <= 1 && d < best) {
                    best = d;
                    index = i;
                    handle = part;
                }
            }
        }
        if (remove) {
            if (index >= 0 && handle == 0) {
                path.points.remove(index);
                selected = Math.min(index, path.points.size() - 1);
                changed = true;
                rebuild(cam);
            }
            return;
        }
        if (index < 0) {
            if (path.points.size() >= MoviePath.MAX_POINTS) {
                throw new IllegalArgumentException("Maximum path point count reached");
            }
            Vector3f p = hit(cam, x, y, selected < 0 ? null : point(selected, 0));
            if (p == null) {
                throw new IllegalArgumentException("Click inside the selected terrain or in front of the camera");
            }
            index = insert && selected >= 0 ? selected + 1 : path.points.size();
            path.points.add(index, new MoviePath.Point(p));
            handle = 0;
            changed = true;
        }
        selected = index;
        dragOrigin = point(index, handle);
        Vector3f start = hit(cam, x, y, dragOrigin);
        offset = start == null ? new Vector3f() : dragOrigin.subtract(start);
        pressY = y;
        dragging = true;
        rebuild(cam);
    }

    void drag(Camera cam, float x, float y, boolean vertical) {
        if (!dragging) {
            return;
        }
        Vector3f p;
        if (vertical && path.terrain.isEmpty()) {
            p = dragOrigin.add(0, (y - pressY) * units(cam, dragOrigin), 0);
        } else {
            p = hit(cam, x, y, dragOrigin);
            if (p == null) {
                return;
            }
            p.addLocal(offset);
        }
        MoviePath.Point old = path.points.get(selected);
        if (handle == 0) {
            path.points.set(selected, new MoviePath.Point(sampler.project(p), old.incoming(), old.outgoing()));
        } else {
            Vector3f relative = p.subtract(old.position());
            path.points.set(selected, new MoviePath.Point(old.position(),
                    handle < 0 ? relative : old.incoming(), handle > 0 ? relative : old.outgoing()));
        }
        changed = true;
        rebuild(cam);
    }

    record Edit(int selected, MoviePath changedPath) {
    }

    Edit release() {
        dragging = false;
        Edit result = new Edit(selected, changed ? path.copy() : null);
        changed = false;
        return result;
    }
}
