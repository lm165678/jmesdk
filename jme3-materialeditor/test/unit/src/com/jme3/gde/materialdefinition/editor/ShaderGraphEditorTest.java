package com.jme3.gde.materialdefinition.editor;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.editor.nodes.DiagramZoomLayer;
import com.jme3.gde.materialdefinition.editor.previews.BasePreview;
import com.jme3.gde.materialdefinition.editor.previews.ColorPreview;
import com.jme3.gde.materials.MaterialProperty;
import com.jme3.gde.materials.multiview.widgets.TexturePanelSquare;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.shader.ShaderNodeVariable;
import com.jme3.texture.Texture;
import java.awt.Color;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.JLayer;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class ShaderGraphEditorTest {
    public static void main(String[] args) throws Exception {
        ShaderGraphEditorTest test = new ShaderGraphEditorTest();
        test.selectionAndCommentsAtTwoTimesZoom();
        test.zoomPaintsWholeViewportAndReceivesEmptyAreaInput();
        test.textureOptionsAndPreviewAction();
        test.independentPreviewAndRuntimeDefaults(Files.createTempDirectory("shader-preview-test"));
        System.out.println("SHADER_GRAPH_EDITOR_EDT_AND_PREVIEW_PASS");
    }

    @Test
    public void selectionAndCommentsAtTwoTimesZoom() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram diagram = new ShaderNodeDiagram();
            diagram.setLayout(null);
            ShaderNodePanel a = attribute("attrA");
            ShaderNodePanel b = attribute("attrB");
            diagram.addNode(a);
            diagram.addNode(b);
            a.setLocation(100, 100);
            b.setLocation(245, 100);
            DiagramZoomLayer zoom = ShaderGraphZoom.create(diagram);
            zoom.setSize(900, 600);
            zoom.setZoom(2, new Point());
            zoom.doLayout();
            JLayer<?> layer = (JLayer<?>) zoom.getComponent(0);
            layer.doLayout();
            var glass = layer.getGlassPane();

            mouse(glass, MouseEvent.MOUSE_PRESSED, 140, 130, 0);
            mouse(glass, MouseEvent.MOUSE_DRAGGED, 790, 340, 0);
            mouse(glass, MouseEvent.MOUSE_RELEASED, 790, 340, 0);
            assertEquals(List.of(a, b), diagram.getSelectedItems());
            mouse(glass, MouseEvent.MOUSE_PRESSED, 210, 210, InputEvent.SHIFT_DOWN_MASK);
            mouse(glass, MouseEvent.MOUSE_RELEASED, 210, 210, InputEvent.SHIFT_DOWN_MASK);
            assertEquals(List.of(b), diagram.getSelectedItems());
            mouse(glass, MouseEvent.MOUSE_PRESSED, 210, 210, InputEvent.CTRL_DOWN_MASK);
            mouse(glass, MouseEvent.MOUSE_RELEASED, 210, 210, InputEvent.CTRL_DOWN_MASK);
            assertEquals(List.of(b, a), diagram.getSelectedItems());

            diagram.getActionMap().get("createComment")
                    .actionPerformed(new ActionEvent(diagram, ActionEvent.ACTION_PERFORMED, ""));
            ShaderCommentPanel comment = Arrays.stream(diagram.getComponents())
                    .filter(ShaderCommentPanel.class::isInstance).map(ShaderCommentPanel.class::cast)
                    .findFirst().orElseThrow();
            assertTrue(comment.getBounds().contains(a.getBounds()));
            assertTrue(comment.getBounds().contains(b.getBounds()));
            assertFalse(comment.contains(15, 50), "Comment body passes through to the canvas");
            String encoded = ShaderCommentPanel.encodeComments(List.of(comment));
            diagram.loadComments(encoded);
            assertEquals(1, Arrays.stream(diagram.getComponents()).filter(ShaderCommentPanel.class::isInstance).count());
        });
    }

    @Test
    public void zoomPaintsWholeViewportAndReceivesEmptyAreaInput() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram diagram = new ShaderNodeDiagram();
            diagram.setLayout(null);
            diagram.setBackground(new Color(91, 92, 93));
            ShaderNodePanel node = attribute("position");
            diagram.addNode(node);
            node.setLocation(40, 40);
            DiagramZoomLayer zoom = ShaderGraphZoom.create(diagram);
            javax.swing.JScrollPane pane = new javax.swing.JScrollPane(zoom);
            pane.setSize(1200, 850);
            for (double scale : new double[]{0.25, 0.5, 1.0, 2.5, 1.0}) {
                zoom.setZoom(scale, new Point());
                pane.doLayout();
                pane.getViewport().doLayout();
                zoom.doLayout();
                JLayer<?> layer = (JLayer<?>) zoom.getComponent(0);
                layer.doLayout();
                BufferedImage image = new BufferedImage(zoom.getWidth(), zoom.getHeight(),
                        BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics();
                zoom.paint(graphics);
                graphics.dispose();
                int x = image.getWidth() - 8;
                int y = image.getHeight() - 8;
                assertEquals(diagram.getBackground().getRGB(), image.getRGB(x, y));
                assertEquals(diagram.getBackground().getRGB(), image.getRGB(x, 8));
                assertEquals(diagram.getBackground().getRGB(), image.getRGB(8, y));
                assertTrue(diagram.getWidth() * scale >= layer.getWidth());
                java.awt.Component target = scale == 1.0 ? diagram : layer.getGlassPane();
                diagram.getSelectedItems().add(node);
                mouse(target, MouseEvent.MOUSE_PRESSED, x, y, 0);
                mouse(target, MouseEvent.MOUSE_RELEASED, x, y, 0);
                assertTrue(diagram.getSelectedItems().isEmpty());
            }
        });
    }

    @Test
    public void textureOptionsAndPreviewAction() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MaterialProperty prop = new MaterialProperty("Texture2D", "Detail",
                    "Flip Repeat MinTrilinear \"Textures/Stone [1] Floor.png\"");
            TexturePanelSquare texture = new TexturePanelSquare(null);
            texture.setProperty(prop);
            texture.setTexture("Textures/New [2] Floor.png");
            assertEquals("Flip Repeat MinTrilinear \"Textures/New [2] Floor.png\"", prop.getValue());
            texture.setTexture(null);
            assertEquals("", prop.getValue());
            texture.cleanUp();

            ShaderNodeVariable value = new ShaderNodeVariable("vec4", "MatParam", "Tint");
            value.setDefaultValue("0.0   0.25\t1.5  1.0");
            ColorPreview color = new ColorPreview(value);
            assertEquals(new Color(0f, .25f, 1f, 1f), color.getBackground());
            String[] changes = new String[2];
            color.addPropertyChangeListener(BasePreview.PREVIEW_VALUE, event -> changes[0] = (String) event.getNewValue());
            color.addPropertyChangeListener(BasePreview.MATERIAL_DEFAULT, event -> changes[1] = (String) event.getNewValue());
            color.propertyChanged(new MaterialProperty("Color", "Tint", "1 0 0 1"));
            assertEquals("1 0 0 1", changes[0]);
            assertNull(changes[1]);
            ((JMenuItem) color.getComponentPopupMenu().getComponent(0)).doClick();
            assertEquals("1 0 0 1", changes[1]);
        });
    }

    @Test
    public void independentPreviewAndRuntimeDefaults(@TempDir Path folder) throws Exception {
        Path path = folder.resolve("Stone [1] Floor.png");
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), "png", path.toFile());
        DesktopAssetManager assets = new DesktopAssetManager(true);
        assets.registerLocator(folder.toString(), FileLocator.class);
        String source = """
                MaterialDef PreviewDefaults {
                    MaterialParameters {
                        Color Tint : 0 0 1 1
                        Texture2D Map -LINEAR
                    }
                    Technique {
                        VertexShader GLSL150: Common/MatDefs/Misc/Unshaded.vert
                        FragmentShader GLSL150: Common/MatDefs/Misc/Unshaded.frag
                    }
                }
                """;
        Material original = ShaderGraphPreviewMaterial.create(assets, "Test.j3md", source, Map.of());
        Material preview = ShaderGraphPreviewMaterial.create(assets, "Test.j3md", source,
                Map.of("Tint", "1 0 0 1", "Map", "Flip Repeat \"Stone [1] Floor.png\""));
        assertEquals(ColorRGBA.Blue, original.getParam("Tint").getValue());
        assertNull(original.getParam("Map"));
        assertEquals(ColorRGBA.Red, preview.getParam("Tint").getValue());
        Texture texture = preview.getTextureParam("Map").getTextureValue();
        assertEquals("Stone [1] Floor.png", texture.getKey().getName());
        assertEquals(Texture.WrapMode.Repeat, texture.getWrap(Texture.WrapAxis.S));
        assertEquals(com.jme3.texture.image.ColorSpace.Linear, texture.getImage().getColorSpace());
    }

    private static ShaderNodePanel attribute(String name) {
        return new ShaderNodePanel(new ShaderNodeVariable("vec3", "Attr", name), ShaderNodePanel.NodeType.Attribute);
    }

    private static void mouse(java.awt.Component component, int id, int x, int y, int modifiers) {
        int button = id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1;
        int down = id == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK;
        component.dispatchEvent(new MouseEvent(component, id, 1, modifiers | down, x, y, x, y, 1, false, button));
    }
}
