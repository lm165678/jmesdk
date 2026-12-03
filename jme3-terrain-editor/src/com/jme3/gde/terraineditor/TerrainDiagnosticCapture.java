package com.jme3.gde.terraineditor;

import com.jme3.app.Application;
import com.jme3.app.state.BaseAppState;
import com.jme3.math.Vector2f;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.texture.Texture;
import com.jme3.texture.image.ImageRaster;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Read-only diagnostic capture with a per-update two millisecond soft budget. */
final class TerrainDiagnosticCapture extends BaseAppState {
    enum View { HEIGHT, SLOPE, WEIGHT }
    record Result(BufferedImage image, String information) { }
    private final TerrainQuad terrain;
    private final View view;
    private final int layer;
    private final LongSupplier revision;
    private final Consumer<Result> completed;
    private final Consumer<Throwable> failure;
    private final BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
    private long capturedRevision;
    private int row;
    private boolean ended;
    private boolean prepared;
    private float minHeight;
    private float maxHeight;
    private ImageRaster weights;

    TerrainDiagnosticCapture(TerrainQuad terrain, View view, int layer, LongSupplier revision,
            Consumer<Result> completed, Consumer<Throwable> failure) {
        this.terrain = terrain;
        this.view = view;
        this.layer = layer;
        this.revision = revision;
        this.completed = completed;
        this.failure = failure;
    }

    @Override
    protected void initialize(Application app) {
        capturedRevision = revision.getAsLong();
    }

    private void prepare() {
        terrain.updateGeometricState();
        var bound = (com.jme3.bounding.BoundingBox) terrain.getWorldBound();
        minHeight = bound.getCenter().y - bound.getYExtent();
        maxHeight = bound.getCenter().y + bound.getYExtent();
        if (view == View.WEIGHT && layer >= 0 && layer < 12) {
            Texture texture = (Texture) terrain.getMaterial().getParamValue(layer < 4 ? "AlphaMap" : "AlphaMap_" + layer / 4);
            if (texture != null && texture.getImage() != null) {
                weights = ImageRaster.create(texture.getImage());
            }
        }
    }

    @Override
    protected void onEnable() {
    }

    @Override
    protected void onDisable() {
    }

    @Override
    protected void cleanup(Application app) {
    }

    @Override
    public void update(float tpf) {
        if (ended) {
            return;
        }
        try {
            if (!prepared) {
                prepare();
                prepared = true;
            }
            if (revision.getAsLong() != capturedRevision) {
                throw new IllegalStateException(TerrainMessages.text("diagnosticChanged"));
            }
            if (view == View.WEIGHT && weights == null) {
                throw new IllegalStateException(TerrainMessages.text("selectLayer"));
            }
            long start = System.nanoTime();
            int rows = 0;
            while (row < 256 && rows < 4 && System.nanoTime() - start < 2_000_000) {
                for (int column = 0; column < 256; column++) {
                    float u = column / 255f;
                    float v = row / 255f;
                    int color;
                    if (view == View.WEIGHT) {
                        int x = Math.round(u * (weights.getWidth() - 1));
                        int z = Math.round(v * (weights.getHeight() - 1));
                        var value = weights.getPixel(x, z);
                        float coverage = switch (layer % 4) {
                            case 0 -> value.r;
                            case 1 -> value.g;
                            case 2 -> value.b;
                            default -> value.a;
                        };
                        int gray = Math.max(0, Math.min(255, Math.round(coverage * 255)));
                        color = gray * 0x010101;
                    } else if (view == View.HEIGHT) {
                        float height = height(u, v);
                        float normalized = maxHeight - minHeight < .001f ? .5f : (height - minHeight) / (maxHeight - minHeight);
                        color = Color.HSBtoRGB(.65f * (1 - normalized), .6f, .85f);
                    } else {
                        float step = 1f / (terrain.getTerrainSize() - 1);
                        float left = Math.max(0, u - step);
                        float right = Math.min(1, u + step);
                        float top = Math.max(0, v - step);
                        float down = Math.min(1, v + step);
                        float dx = (height(right, v) - height(left, v)) / ((right - left)
                                * (terrain.getTerrainSize() - 1) * terrain.getWorldScale().x);
                        float dz = (height(u, down) - height(u, top)) / ((down - top)
                                * (terrain.getTerrainSize() - 1) * terrain.getWorldScale().z);
                        float slope = (float) Math.atan(Math.hypot(dx, dz));
                        color = Color.HSBtoRGB((1 - slope / ((float) Math.PI * .5f)) / 3, .85f, .9f);
                    }
                    image.setRGB(column, row, color);
                }
                row++;
                rows++;
            }
            if (row == 256) {
                ended = true;
                float width = (terrain.getTerrainSize() - 1) * terrain.getWorldScale().x;
                float depth = (terrain.getTerrainSize() - 1) * terrain.getWorldScale().z;
                String information = java.text.MessageFormat.format(TerrainMessages.text("diagnosticInfo"),
                        terrain.getTerrainSize(), width, depth, terrain.getWorldScale().x, terrain.getWorldScale().z,
                        terrain.getPatchSize() - 1);
                completed.accept(new Result(image, information));
                getStateManager().detach(this);
            }
        } catch (RuntimeException exception) {
            ended = true;
            failure.accept(exception);
            getStateManager().detach(this);
        }
    }

    private float height(float u, float v) {
        float half = (terrain.getTerrainSize() - 1) * .5f;
        return terrain.getHeightmapHeight(new Vector2f((u * (terrain.getTerrainSize() - 1) - half) * terrain.getWorldScale().x,
                (v * (terrain.getTerrainSize() - 1) - half) * terrain.getWorldScale().z))
                * terrain.getWorldScale().y + terrain.getWorldTranslation().y;
    }
}
