package com.jme3.gde.materialdefinition.editor;

import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.core.assets.ProjectAssetManager;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JFrame;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.lookup.ProxyLookup;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public final class ShaderAddSearchTest {
    public static final class TestLookup extends ProxyLookup {
    }

    public static void main(String[] arguments) throws Exception {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        ShaderAddSearchTest test = new ShaderAddSearchTest();
        test.groupsAllCategoriesByNameTypeAndDocumentation();
        test.matchesShaderInputTypesAndAllResults();
        test.keyboardSkipsHeadersAndDisabledActions();
        test.actualProjectIndexAndSelection();
        if (arguments.length > 0 && arguments[0].equals("native")) {
            test.nativePopup(Path.of(arguments[1]));
        }
        System.out.println("SHADER_UNIFIED_ADD_SEARCH_PASS");
    }

    @Test
    public void actualProjectIndexAndSelection() throws Exception {
        Path work = Files.createTempDirectory("shader-add-catalog");
        String assetPath = "User/Textures.j3sn";
        Path file = work.resolve(assetPath);
        Files.createDirectories(file.getParent());
        String content = """
                ShaderNodeDefinitions {
                    ShaderNodeDefinition CustomTextureFetch {
                        Type: Fragment
                        Shader GLSL150: User/Texture.frag
                        Documentation {
                            Looks up the painted pattern.
                        }
                        Input {
                            sampler2D image
                            vec2 coordinate
                        }
                        Output {
                            vec4 color
                        }
                    }
                    ShaderNodeDefinition UnrelatedMath {
                        Type: Fragment
                        Shader GLSL150: User/Math.frag
                    }
                }
                """;
        Files.writeString(file, content);
        LocalFileSystem filesystem = new LocalFileSystem();
        filesystem.setRootDirectory(work.toFile());
        ProjectAssetManager assets = new SearchAssets(filesystem.getRoot(), work, assetPath);
        RecordingDiagram[] diagram = new RecordingDiagram[1];
        ShaderAddSearch[] picker = new ShaderAddSearch[1];
        JPopupMenu[] popup = new JPopupMenu[1];
        SwingUtilities.invokeAndWait(() -> {
            diagram[0] = new RecordingDiagram();
            popup[0] = new JPopupMenu();
            picker[0] = new ShaderAddSearch(diagram[0], popup[0], () -> new Point(42, 71), () -> assets);
            for (var listener : popup[0].getPopupMenuListeners()) {
                listener.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(popup[0]));
            }
            picker[0].searchField().setText("Texture2D");
        });
        boolean[] indexed = new boolean[1];
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(12);
        while (!indexed[0] && System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> indexed[0] = picker[0].visibleEntries().stream()
                    .anyMatch(item -> item.label.contains("CustomTextureFetch")));
            if (!indexed[0]) {
                Thread.sleep(25);
            }
        }
        assertTrue(indexed[0], "Actual project J3SN was not asynchronously indexed");
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of("MaterialParam", "ShaderNode", "Texture"), picker[0].visibleEntries().stream()
                    .filter(ShaderAddSearch.Entry::isHeader).map(item -> item.label).toList());
            assertTrue(picker[0].visibleEntries().stream().anyMatch(item -> item.category.equals("Texture")
                    && item.label.equals("[VS] VertexTextureSize2D")));
            assertTrue(picker[0].visibleEntries().stream().anyMatch(item -> item.category.equals("Texture")
                    && item.label.equals("[FS] FragmentTextureSize2D")));
            assertTrue(picker[0].visibleEntries().stream().anyMatch(item -> item.label.equals("[FS] CustomTextureFetch")));
            picker[0].searchField().setText("PS painted");
            assertEquals(1, picker[0].visibleEntries().stream().filter(item -> !item.isHeader()).count());
            picker[0].searchField().setText("FS painted");
            assertEquals(1, picker[0].visibleEntries().stream().filter(item -> !item.isHeader()).count());
            picker[0].searchField().setText("FS painted");
            assertEquals(1, picker[0].visibleEntries().stream().filter(item -> !item.isHeader()).count());
            picker[0].searchField().setText("WorldMatrix");
            assertTrue(picker[0].visibleEntries().stream().anyMatch(item -> item.category.equals("WorldParam")
                    && item.label.equals("WorldMatrix")));
            picker[0].searchField().setText("inTexCoord");
            assertEquals(8, picker[0].visibleEntries().stream().filter(item -> !item.isHeader()).count());
            picker[0].searchField().setText("painted pattern");
            assertEquals(1, picker[0].visibleEntries().stream().filter(item -> !item.isHeader()).count());
            picker[0].activateSelection();
        });
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(assetPath, diagram[0].addedPath);
        assertEquals(List.of("CustomTextureFetch"), diagram[0].addedNames);
        assertEquals(new Point(42, 71), diagram[0].addedPosition);
        assertEquals(content, Files.readString(file));
        System.out.println("SHADER_ADD_PROJECT_ASYNC_INDEX_SELECTION_PASS");
    }

    private static final class SearchAssets extends ProjectAssetManager {
        private final String path;

        SearchAssets(FileObject root, Path folder, String path) {
            super(root);
            this.path = path;
            registerLocator(folder.toString(), FileLocator.class);
        }

        @Override
        public java.util.Set<String> getProjectShaderNodeDefs() {
            return java.util.Set.of(path);
        }

        @Override
        public java.util.Set<String> getDependenciesShaderNodeDefs() {
            return java.util.Set.of();
        }
    }

    private static final class RecordingDiagram extends ShaderNodeDiagram {
        String addedPath;
        List<String> addedNames;
        Point addedPosition;

        @Override
        public void addNodesFromDefs(List<ShaderNodeDefinition> nodes, String path, Point position) {
            addedPath = path;
            addedNames = nodes.stream().map(ShaderNodeDefinition::getName).toList();
            addedPosition = new Point(position);
        }
    }

    private static ShaderAddSearch.Entry entry(String category, String name, String fields) {
        return new ShaderAddSearch.Entry(category, name, fields, null, () -> true, point -> {});
    }

    @Test
    public void groupsAllCategoriesByNameTypeAndDocumentation() {
        List<ShaderAddSearch.Entry> entries = List.of(
                entry("WorldParam", "TextureCoordinates", "vec2"),
                entry("MaterialParam", "New Texture2D", "sampler2D"),
                entry("Attribute / Input", "inTexCoord", "vec2"),
                entry("ShaderNode", "SampleTexture", "read a two dimensional image"),
                entry("ShaderNode", "Add", "add vectors"));
        List<ShaderAddSearch.Entry> matches = ShaderAddSearch.groupedMatches(entries, "tEx");
        assertEquals(List.of("WorldParam", "MaterialParam", "Attribute / Input", "ShaderNode"),
                matches.stream().filter(ShaderAddSearch.Entry::isHeader).map(item -> item.label).toList());
        assertEquals(4, matches.stream().filter(item -> !item.isHeader()).count());
        List<ShaderAddSearch.Entry> documentation = ShaderAddSearch.groupedMatches(entries, "dimensional image");
        assertEquals(List.of("ShaderNode", "SampleTexture"), documentation.stream().map(item -> item.label).toList());
        assertTrue(ShaderAddSearch.groupedMatches(entries, "missing phrase").isEmpty());
    }

    @Test
    public void matchesShaderInputTypesAndAllResults() {
        ShaderNodeDefinition definition = new ShaderNodeDefinition();
        definition.setName("Fetch");
        definition.setType(Shader.ShaderType.Fragment);
        definition.getInputs().add(new ShaderNodeVariable("sampler2D", "image"));
        definition.getOutputs().add(new ShaderNodeVariable("vec4", "result"));
        String fields = ShaderAddSearch.shaderFields("User/Fetch.j3sn", definition);
        List<ShaderAddSearch.Entry> entries = new ArrayList<>();
        entries.add(entry("ShaderNode", "Fetch", fields));
        for (int index = 0; index < 257; index++) {
            entries.add(entry("MaterialParam", "Texture2D" + index, "sampler2D"));
        }
        List<ShaderAddSearch.Entry> matches = ShaderAddSearch.groupedMatches(entries, "Texture2D");
        assertEquals(258, matches.stream().filter(item -> !item.isHeader()).count());
        assertEquals(1, ShaderAddSearch.groupedMatches(entries, "User Fetch Fragment").stream()
                .filter(item -> !item.isHeader()).count());
    }

    @Test
    public void keyboardSkipsHeadersAndDisabledActions() throws Exception {
        AtomicInteger executed = new AtomicInteger();
        Point location = new Point(123, 234);
        SwingUtilities.invokeAndWait(() -> {
            JPopupMenu popup = new JPopupMenu();
            JMenuItem original = new JMenuItem("Original");
            popup.add(original);
            ShaderAddSearch picker = new ShaderAddSearch(new ShaderNodeDiagram(), popup, () -> location);
            picker.replaceCatalog(List.of(
                    new ShaderAddSearch.Entry("Output", "Tex disabled", "", null, () -> false,
                            point -> fail("Disabled action executed")),
                    new ShaderAddSearch.Entry("ShaderNode", "Tex first", "", null, () -> true,
                            point -> fail("Wrong entry executed")),
                    new ShaderAddSearch.Entry("WorldParam", "Tex second", "", null, () -> true, point -> {
                        assertEquals(location, point);
                        executed.incrementAndGet();
                    })));
            picker.searchField().setText("Tex");
            assertEquals(6, picker.visibleEntries().size());
            assertFalse(original.isVisible());
            picker.searchField().getActionMap().get("nextAddition")
                    .actionPerformed(new ActionEvent(picker.searchField(), 0, ""));
            picker.searchField().getActionMap().get("activateAddition")
                    .actionPerformed(new ActionEvent(picker.searchField(), 0, ""));
            picker.searchField().setText("");
            assertTrue(original.isVisible());
            picker.activateSelection();
        });
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(1, executed.get());
    }

    private void nativePopup(Path folder) throws Exception {
        Files.createDirectories(folder);
        JFrame[] frame = new JFrame[1];
        ShaderAddSearch[] picker = new ShaderAddSearch[1];
        JPopupMenu[] popup = new JPopupMenu[1];
        SwingUtilities.invokeAndWait(() -> {
            frame[0] = new JFrame("Shader Add search native check");
            frame[0].setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame[0].setContentPane(new ShaderNodeDiagram());
            frame[0].setSize(760, 620);
            frame[0].setLocation(80, 80);
            frame[0].setAlwaysOnTop(true);
            frame[0].setVisible(true);
            popup[0] = new JPopupMenu("Add");
            popup[0].add(new JMenuItem("Node"));
            picker[0] = new ShaderAddSearch((ShaderNodeDiagram) frame[0].getContentPane(), popup[0], Point::new);
            popup[0].show(frame[0].getContentPane(), 40, 40);
        });
        Thread.sleep(300);
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(picker[0].searchField().isFocusOwner(), "Popup input must receive keyboard focus");
            List<ShaderAddSearch.Entry> entries = new ArrayList<>();
            for (String category : List.of("WorldParam", "MaterialParam", "Attribute / Input", "ShaderNode")) {
                entries.add(entry(category, "Tex result", "Texture2D"));
            }
            picker[0].replaceCatalog(entries);
            picker[0].searchField().setText("Tex");
            assertEquals(4, picker[0].visibleEntries().stream().filter(ShaderAddSearch.Entry::isHeader).count());
        });
        Thread.sleep(200);
        java.awt.Rectangle[] bounds = new java.awt.Rectangle[1];
        SwingUtilities.invokeAndWait(() -> bounds[0] = frame[0].getBounds());
        javax.imageio.ImageIO.write(new java.awt.Robot().createScreenCapture(bounds[0]), "png",
                folder.resolve("grouped-search.png").toFile());
        SwingUtilities.invokeAndWait(() -> frame[0].dispose());
        System.out.println("SHADER_UNIFIED_ADD_SEARCH_NATIVE_PASS");
    }
}

