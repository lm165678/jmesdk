package com.jme3.gde.materialdefinition.dialog;

import com.jme3.shader.Shader.ShaderType;
import com.jme3.shader.ShaderNodeDefinition;
import java.util.List;
import java.util.Map;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class AddNodeSearchTest {

    private static final String PBR = "Common/Lighting/Surface.j3sn";
    private static final String MATH = "Common/Math/Vectors.j3sn";
    private static final String SAMPLER = "Custom/Textures/Sample.j3sn";

    public static void main(String[] args) throws Exception {
        AddNodeSearchTest smoke = new AddNodeSearchTest();
        smoke.matchesNamesStagesDocumentsAndPaths();
        smoke.preservesCategoriesSelectionAndKeyboardNavigation();
        smoke.showsStageBadgesAndFindsBothMathStages();
        smoke.sdkFragmentArithmeticCounterpartsHaveTypedDefaults();
        System.out.println("SHADER_NODE_SEARCH_PASS");
    }

    @Test
    public void matchesNamesStagesDocumentsAndPaths() {
        var lighting = definition("PBRLighting", ShaderType.Fragment, "Metallic roughness and ambient light");
        var transform = definition("Project", ShaderType.Vertex, "Model-view projection");
        var fallback = definition("Fallback", ShaderType.Fragment, null);
        assertTrue(AddNodeDialog.matchesSearch(PBR, List.of(lighting), " pbrLIGHTING "));
        assertTrue(AddNodeDialog.matchesSearch(PBR, List.of(lighting), "frag   roughness"));
        assertTrue(AddNodeDialog.matchesSearch(PBR, List.of(), "common/lighting"));
        assertTrue(AddNodeDialog.matchesSearch(PBR, List.of(transform), "common vertex projection"));
        assertTrue(AddNodeDialog.matchesSearch(MATH, List.of(fallback), "fallback"));
        assertFalse(AddNodeDialog.matchesSearch(PBR, List.of(lighting, transform), "vertex roughness"));
        assertFalse(AddNodeDialog.matchesSearch(PBR, List.of(lighting), "fragment refraction"));
    }

    @Test
    public void preservesCategoriesSelectionAndKeyboardNavigation() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTree tree = new JTree();
            var paths = List.of(PBR, MATH, SAMPLER);
            var definitions = Map.of(PBR, List.of(definition("PBRLighting", ShaderType.Fragment, null)));
            var selected = AddNodeDialog.filterTree(tree, paths, definitions, "PBRLighting", null);
            assertEquals(PBR, AddNodeDialog.leafPath(selected));
            assertEquals("Lighting", selected.getParentPath().getLastPathComponent().toString());
            assertEquals("Common", selected.getParentPath().getParentPath().getLastPathComponent().toString());

            var temporarilyFiltered = AddNodeDialog.filterTree(tree, paths, definitions, "textures", PBR);
            assertEquals(SAMPLER, AddNodeDialog.leafPath(temporarilyFiltered));
            var restored = AddNodeDialog.filterTree(tree, paths, definitions, "", PBR);
            assertEquals(PBR, AddNodeDialog.leafPath(restored));
            tree.setSelectionPath(restored);
            var next = AddNodeDialog.nextResult(tree, 1);
            assertEquals(MATH, AddNodeDialog.leafPath(next));
            tree.setSelectionPath(next);
            assertEquals(PBR, AddNodeDialog.leafPath(AddNodeDialog.nextResult(tree, -1)));
            assertNull(AddNodeDialog.filterTree(tree, paths, definitions, "no matching node", PBR));
            assertNull(AddNodeDialog.nextResult(tree, 1));
        });
    }

    @Test
    public void showsStageBadgesAndFindsBothMathStages() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String fragment = "Common/Math/NormalizeVec4.j3sn";
            String vertex = "Common/Math/VertexNormalizeVec4.j3sn";
            var definitions = Map.of(
                    fragment, List.of(definition("NormalizeVec4", ShaderType.Fragment, "Normalizes a vec4 in steps")),
                    vertex, List.of(definition("VertexNormalizeVec4", ShaderType.Vertex, "Normalizes a vec4")));
            assertTrue(AddNodeDialog.matchesSearch(fragment, definitions.get(fragment), "ps normalize"));
            assertTrue(AddNodeDialog.matchesSearch(fragment, definitions.get(fragment), "fs normalize"));
            assertTrue(AddNodeDialog.matchesSearch(fragment, definitions.get(fragment), "pixel normalize"));
            assertTrue(AddNodeDialog.matchesSearch(vertex, definitions.get(vertex), "vs normalize"));
            assertFalse(AddNodeDialog.matchesSearch(vertex, definitions.get(vertex), "ps normalize"));
            assertFalse(AddNodeDialog.matchesSearch(fragment, definitions.get(fragment), "vs normalize"));
            assertFalse(AddNodeDialog.matchesSearch(vertex, List.of(), "ps normalize"));
            JTree tree = new JTree();
            AddNodeDialog.configureDefinitionTree(tree, definitions);
            var match = AddNodeDialog.filterTree(tree, List.of(fragment, vertex), definitions, "ps normalize", null);
            assertEquals(fragment, AddNodeDialog.leafPath(match));
            var label = (javax.swing.JLabel) tree.getCellRenderer().getTreeCellRendererComponent(tree,
                    match.getLastPathComponent(), false, false, true, 0, false);
            assertTrue(label.getText().startsWith("[FS] "));
            assertEquals(com.jme3.gde.core.editor.icons.Icons.frag, label.getIcon());
            assertTrue(label.getToolTipText().contains(fragment));
            match = AddNodeDialog.filterTree(tree, List.of(fragment, vertex), definitions, "vs normalize", null);
            label = (javax.swing.JLabel) tree.getCellRenderer().getTreeCellRendererComponent(tree,
                    match.getLastPathComponent(), false, false, true, 0, false);
            assertTrue(label.getText().startsWith("[VS] "));
            assertEquals(com.jme3.gde.core.editor.icons.Icons.vert, label.getIcon());
        });
    }

    @Test
    public void sdkFragmentArithmeticCounterpartsHaveTypedDefaults() throws Exception {
        var manager = new com.jme3.asset.DesktopAssetManager(true);
        var paths = List.of("Common/MatDefs/ShaderNodes/Basic/FragmentMat3Vec3Mult.j3sn",
                "Common/MatDefs/ShaderNodes/Basic/FragmentTransformPosition.j3sn",
                "Common/MatDefs/ShaderNodes/Misc/FragmentPerspectiveDivide.j3sn",
                "Common/MatDefs/ShaderNodes/Environment/FragmentReflect.j3sn");
        assertTrue(com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets.additionalDefinitions().containsAll(paths));
        for (String path : paths) {
            var nodes = com.jme3.gde.materialdefinition.utils.BuiltinShaderNodeAssets.loadForSelection(manager, path);
            assertEquals(1, nodes.size());
            var node = nodes.getFirst();
            assertEquals(ShaderType.Fragment, node.getType());
            assertTrue(AddNodeDialog.matchesSearch(path, nodes, "ps"));
            for (var input : node.getInputs()) {
                assertTrue(input.getDefaultValue() != null && !input.getDefaultValue().isBlank(),
                        node.getName() + "." + input.getName() + " has a typed, finite default");
            }
        }
    }

    private static ShaderNodeDefinition definition(String name, ShaderType type, String documentation) {
        var definition = new ShaderNodeDefinition();
        definition.setName(name);
        definition.setType(type);
        definition.setDocumentation(documentation);
        return definition;
    }
}
