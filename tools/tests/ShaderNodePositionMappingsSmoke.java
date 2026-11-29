package com.jme3.gde.materialdefinition;

import com.jme3.asset.DesktopAssetManager;
import com.jme3.asset.plugins.FileLocator;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.utils.MaterialUtils;
import com.jme3.shader.ShaderNodeVariable;
import java.nio.file.Files;
import java.nio.file.Path;

/** Preserves legacy node/source text while repairing only implicit raw-position width mismatches. */
public final class ShaderNodePositionMappingsSmoke {
    public static void main(String[] args) throws Exception {
        Path work = Files.createTempDirectory(Path.of(args[0]), "position-mappings-");
        Files.writeString(work.resolve("Legacy.j3sn"), """
                ShaderNodeDefinitions {
                    ShaderNodeDefinition Legacy {
                        Type: Vertex
                        Shader GLSL150: Legacy.vert
                        Input { vec4 value }
                        Output { vec3 result }
                    }
                    ShaderNodeDefinition Direct {
                        Type: Vertex
                        Shader GLSL150: Direct.vert
                        Input { vec3 value }
                        Output { vec3 result }
                    }
                }
                """);
        DesktopAssetManager assets = new DesktopAssetManager(true);
        assets.registerLocator(work.toString(), FileLocator.class);
        String source = """
                MaterialDef Test {
                    Technique {
                        VertexShaderNodes {
                            ShaderNode OldConversion {
                                Definition : Legacy : Legacy.j3sn
                                InputMappings {
                                    value = Attr.inPosition // keep this comment and formatting
                                }
                            }
                        }
                    }
                }
                """;
        String expected = source.replace("value = Attr.inPosition", "value = %%vec4(inPosition, 1.0)%%");
        String repaired = ShaderNodePositionMappings.repair(source, assets);
        require(expected.equals(repaired), "Only RHS is changed; comments/format/node identity remain");
        require(repaired.equals(ShaderNodePositionMappings.repair(repaired, assets)), "Repair is idempotent");
        require(source.replace("Attr.inPosition", "Global.position").equals(ShaderNodePositionMappings.repair(
                source.replace("Attr.inPosition", "Global.position"), assets)), "Mutable vec4 Global.position is preserved");
        require(source.replace("Attr.inPosition", "Attr.inTangent").equals(ShaderNodePositionMappings.repair(
                source.replace("Attr.inPosition", "Attr.inTangent"), assets)), "Other attribute component contracts are preserved");
        require(source.replace("Attr.inPosition", "Attr.inPosition.xyz").equals(ShaderNodePositionMappings.repair(
                source.replace("Attr.inPosition", "Attr.inPosition.xyz"), assets)), "Explicit swizzle is preserved");
        require(source.replace("Definition : Legacy", "Definition : Direct").equals(ShaderNodePositionMappings.repair(
                source.replace("Definition : Legacy", "Definition : Direct"), assets)), "Correct vec3 consumer is unchanged");
        String inline = "MaterialDef Test { Technique { VertexShaderNodes { "
                + "ShaderNode First { Definition : Direct : Legacy.j3sn InputMappings { value = Attr.inPosition } } "
                + "ShaderNode Second { Definition : Legacy : Legacy.j3sn InputMappings { value = Attr.inPosition } } } } }";
        // Use physical lines for Definition directives, whose parser contract is line-based.
        inline = inline.replace(" : Legacy.j3sn InputMappings", " : Legacy.j3sn\nInputMappings");
        String fixedInline = ShaderNodePositionMappings.repair(inline, assets);
        require(fixedInline.contains("value = Attr.inPosition") && fixedInline.contains("value = %%vec4(inPosition, 1.0)%%"),
                "Good and bad mappings on compact source remain distinct");
        InputMappingBlock mapping = new InputMappingBlock("value", "inPosition", null, null, "OldConversion", "Attr", null);
        require("vec3".equals(MaterialUtils.guessType(mapping, new ShaderNodeVariable("vec4", "value"))),
                "Reloaded raw position port stays vec3 even for old vec4 consumers");
        require("vec3".equals(MaterialUtils.attributeType("inPosition", "vec4")), "Programmatic position creation is canonical");
        require("vec4".equals(MaterialUtils.attributeType("inTangent", "vec4"))
                && "vec3".equals(MaterialUtils.attributeType("inColor", "vec3")), "Other/custom attribute widths are retained");
        System.out.println("SHADER_POSITION_MAPPING_REPAIR_TYPES_FORMAT_IDEMPOTENCE_PASS");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
