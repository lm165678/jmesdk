package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import java.util.List;
import javax.swing.SwingUtilities;

/** The wire picker shares stage/type/sampler/array validation with normal graph connections. */
public final class ShaderWireCompatibilitySmoke {
    private static int sequence;

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ShaderNodeDiagram diagram = new ShaderNodeDiagram();
            diagram.setCurrentTechniqueName("Default");
            ShaderNodeDefinition fragment = definition("Target", Shader.ShaderType.Fragment,
                    List.of(variable("float", "scalar"), variable("vec3", "vector"), variable("int", "integer"),
                            variable("mat4", "matrix"), variable("sampler2D", "textureMap")), List.of(variable("float", "result")));
            ShaderNodeDot vertexFloat = source(diagram, Shader.ShaderType.Vertex, "float");
            var ports = ShaderWireAdd.compatible(vertexFloat, new ShaderWireAdd.Definition(fragment, "User/Target.j3sn"));
            require(ports.stream().map(ShaderWireAdd.Port::name).toList().equals(List.of("scalar", "vector")),
                    "VS float reaches PS float/numeric vector, exact type first");
            require(ShaderWireAdd.compatible(source(diagram, Shader.ShaderType.Vertex, "int"),
                    new ShaderWireAdd.Definition(fragment, "User/Target.j3sn")).isEmpty(), "Integer VS outputs cannot interpolate to PS");
            ShaderNodeDefinition vertex = definition("VertexTarget", Shader.ShaderType.Vertex,
                    List.of(variable("float", "value")), List.of(variable("float", "result")));
            require(ShaderWireAdd.compatible(source(diagram, Shader.ShaderType.Fragment, "float"),
                    new ShaderWireAdd.Definition(vertex, "User/Target.j3sn")).isEmpty(), "PS output cannot feed VS input");
            ShaderNodePanel texture = new ShaderNodePanel(new ShaderNodeVariable("sampler2D", "MatParam", "OriginalTexture"),
                    ShaderNodePanel.NodeType.MatParam);
            diagram.addNode(texture);
            ShaderNodeDot textureOutput = (ShaderNodeDot) texture.getOutputConnectPoint("OriginalTexture");
            require(ShaderWireAdd.compatible(textureOutput, new ShaderWireAdd.Definition(fragment, "User/Target.j3sn"))
                    .stream().map(ShaderWireAdd.Port::name).toList().equals(List.of("textureMap")), "Texture parameter reaches sampler input");
            ShaderNodePanel target = new ShaderNodePanel(new ShaderNodeBlock(fragment, "User/Target.j3sn"), fragment);
            diagram.addNode(target);
            ShaderNodeDot samplerInput = (ShaderNodeDot) target.getInputConnectPoint("textureMap");
            require(ShaderWireAdd.compatible(samplerInput, new ShaderWireAdd.Provider(
                    new ShaderNodeVariable("sampler2D", "MatParam", "OriginalTexture"), ShaderNodePanel.NodeType.MatParam))
                    .size() == 1, "Reverse sampler drag finds existing texture parameters");
            require(ShaderWireAdd.compatible(source(diagram, Shader.ShaderType.Fragment, "sampler2D"),
                    new ShaderWireAdd.Definition(fragment, "User/Target.j3sn")).isEmpty(), "Sampler must come from a material parameter");
            ShaderNodeVariable array = new ShaderNodeVariable("float", "", "array", "4");
            ShaderNodeDefinition arrayTarget = definition("ArrayTarget", Shader.ShaderType.Fragment,
                    List.of(array), List.of(variable("float", "result")));
            require(ShaderWireAdd.compatible(source(diagram, Shader.ShaderType.Fragment, "float"),
                    new ShaderWireAdd.Definition(arrayTarget, "User/Array.j3sn")).isEmpty(), "Array multiplicity is checked");
            require(ShaderWireAdd.valid(diagram, vertexFloat, "Default"), "Current origin is valid");
            diagram.clear();
            require(!ShaderWireAdd.valid(diagram, vertexFloat, "Default"), "Deleted/reloaded origins cannot create stale nodes");
        });
        System.out.println("SHADER_WIRE_STAGE_TYPE_SAMPLER_REVERSE_ARRAY_STALE_PASS");
    }

    private static ShaderNodeVariable variable(String type, String name) {
        return new ShaderNodeVariable(type, name);
    }

    private static ShaderNodeDefinition definition(String name, Shader.ShaderType stage,
            List<ShaderNodeVariable> inputs, List<ShaderNodeVariable> outputs) {
        ShaderNodeDefinition definition = new ShaderNodeDefinition();
        definition.setName(name);
        definition.setType(stage);
        definition.getInputs().addAll(inputs);
        definition.getOutputs().addAll(outputs);
        return definition;
    }

    private static ShaderNodeDot source(ShaderNodeDiagram diagram, Shader.ShaderType stage, String type) {
        ShaderNodeDefinition definition = definition("Source" + sequence++, stage,
                List.of(), List.of(variable(type, "value")));
        ShaderNodePanel panel = new ShaderNodePanel(new ShaderNodeBlock(definition, "User/Source.j3sn"), definition);
        diagram.addNode(panel);
        return (ShaderNodeDot) panel.getOutputConnectPoint("value");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
