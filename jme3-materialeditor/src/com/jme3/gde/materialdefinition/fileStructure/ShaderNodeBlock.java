/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package com.jme3.gde.materialdefinition.fileStructure;

import com.jme3.gde.materialdefinition.fileStructure.leaves.ConditionBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.DefinitionBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.shader.ShaderGenerator;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import com.jme3.util.blockparser.Statement;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.List;

/**
 * A ShaderNodeBlock is a shader node in the MatDef file.
 * 
 * @author Nehon
 */
public class ShaderNodeBlock extends UberStatement implements PropertyChangeListener {

    public final static String POSITION = "position";
    public final static String INPUT = "input";
    public final static String OUTPUT = "output";
    public static final String ADD_MAPPING = "addMapping";
    public static final String REMOVE_MAPPING = "removeMapping";
    public static final String VALUE = "defaultValue";
    protected String name;
    private ShaderNodesBlock owner;

    protected ShaderNodeBlock(int lineNumber, String line) {
        super(lineNumber, line);
    }

    public ShaderNodeBlock(Statement sta) {
        this(sta.getLineNumber(), sta.getLine());
        String[] s = line.trim().split("\\s+");
        if (s.length < 2) {
            throw new MatDefParseException("ShaderNode statement is missing a name, expected \"ShaderNode MyNode\"", getLineNumber(), getLine());
        }
        name = s[1];
        for (Statement statement : sta.getContents()) {
            if (statement.getLine().trim().startsWith("Definition")) {
                addStatement(new DefinitionBlock(statement));
            } else if (statement.getLine().trim().startsWith("Condition")) {
                addStatement(new ConditionBlock(statement));
            } else if (statement.getLine().trim().startsWith("InputMapping")) {
                addStatement(new InputMappingsBlock(statement, name));
            } else if (statement.getLine().trim().startsWith("OutputMapping")) {
                addStatement(new OutputMappingsBlock(statement, name));
            } else {
                addStatement(statement);
            }
        }

    }

    public ShaderNodeBlock(ShaderNodeDefinition def, String path) {
        super(0, "ShaderNode " + def.getName());
        name = def.getName();
        DefinitionBlock b = new DefinitionBlock(name, path);
        addStatement(0, b);
    }

    /**
     * Supplies portable initializers for built-in inputs without an initializer
     * in their node definition. Explicit mappings appended by the editor can
     * override these values. Texture samplers and arrays require typed bindings.
     *
     * <p>第一步：添加内置节点。没有连线的普通输入会使用内置默认值。</p>
     * <p>第二步：连到需要覆盖的输入。移除连线后，该输入重新使用默认值。</p>
     * <p>第三步：保存 J3MD，游戏加载同一个 J3MD 时会使用这些默认值。</p>
     */
    public void addBuiltinInputDefaults(ShaderNodeDefinition definition) {
        String path = getDefinition().getPath();
        if (!path.startsWith("Common/MatDefs/ShaderNodes/") && !path.startsWith("Shaders/ShaderNodeBuiltins/")) {
            return;
        }
        List<InputMappingBlock> inputs = getInputs();
        for (ShaderNodeVariable input : definition.getInputs()) {
            if (input.getDefaultValue() != null || input.getMultiplicity() != null) {
                continue;
            }
            if (inputs != null && inputs.stream().anyMatch(mapping -> input.getName().equals(mapping.getLeftVar()))) {
                continue;
            }
            String value = builtinDefaultValue(input);
            if (value != null) {
                addInputMapping(InputMappingBlock.expression(name, input.getName(), value));
            }
        }
    }

    private static String builtinDefaultValue(ShaderNodeVariable input) {
        return switch (input.getType()) {
            case "float" -> switch (input.getName()) {
                case "alpha", "size" -> "1.0";
                default -> "0.0";
            };
            case "int" -> "0";
            case "bool" -> "false";
            case "vec2" -> "vec2(0.0)";
            case "vec3" -> switch (input.getName()) {
                case "normal", "modelNormal", "worldNormal", "viewNormal", "viewDir",
                        "cameraDir", "refVec" -> "vec3(0.0,0.0,1.0)";
                default -> "vec3(0.0)";
            };
            case "vec4" -> switch (input.getName()) {
                case "color", "inColor", "vertColor", "matColor" -> "vec4(1.0)";
                case "ambientLightColor" -> "vec4(0.2,0.2,0.2,1.0)";
                case "lightPosition" -> "vec4(0.0,0.0,-1.0,0.0)";
                case "viewport" -> "vec4(0.0,0.0,1.0,1.0)";
                case "modelPosition", "inVec", "startPos" -> "vec4(0.0,0.0,0.0,1.0)";
                default -> "vec4(0.0)";
            };
            case "mat2", "mat3", "mat4" -> input.getType() + "(1.0)";
            default -> null;
        };
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        if (owner != null) {
            owner.validateName(this, name);
        }
        String oldName = this.name;
        this.name = name;
        line = "ShaderNode " + name;
        fire("name", oldName, name);
    }

    void attachTo(ShaderNodesBlock owner) {
        if (owner != null && this.owner != null) {
            throw new IllegalStateException("Shader node already belongs to a stage: " + name);
        }
        this.owner = owner;
    }

    public DefinitionBlock getDefinition() {
        return getBlock(DefinitionBlock.class);
    }

    public void setDefinition(String name, String path) {
        DefinitionBlock b = getDefinition();

        if (b == null) {
            b = new DefinitionBlock(name, path);
            addStatement(0, b);
        } else {
            b.setName(name);
            b.setPath(path);
        }
        fire("definition", null, b);
    }

    public String getCondition() {
        ConditionBlock b = getBlock(ConditionBlock.class);
        if (b == null) {
            return null;
        }
        return b.getCondition();
    }

    public void setCondition(String condition) {
        ConditionBlock b = getBlock(ConditionBlock.class);
        String prevCond = null;
        if (condition == null || condition.isBlank() || condition.equals("<null value>")) {
            condition = null;
        }
        if (b == null) {
            if (condition == null) {
                return;
            }
            b = new ConditionBlock(condition);
            addStatement(b);
        } else {
            if (condition == null) {
                contents.remove(b);
            }
            prevCond = b.getCondition();
            b.setCondition(condition);
        }
        fire("condition", prevCond, condition);
    }

    public List<InputMappingBlock> getInputs() {
        InputMappingsBlock b = getBlock(InputMappingsBlock.class);
        if (b == null) {
            return null;
        }
        return b.getMappings();
    }

    public List<OutputMappingBlock> getOutputs() {
        OutputMappingsBlock b = getBlock(OutputMappingsBlock.class);
        if (b == null) {
            return null;
        }
        return b.getMappings();
    }

    public void addInputMapping(InputMappingBlock mapping) {
        List<ShaderNodeBlock> order = owner == null ? null : owner.planInputMapping(this, mapping);
        InputMappingsBlock b = getBlock(InputMappingsBlock.class);
        if (b == null) {
            b = new InputMappingsBlock(0, "InputMappings");
            addStatement(b);
        }
        b.addMapping(mapping);
        if (owner != null) {
            owner.applyOrder(order);
        }
        fire(ADD_MAPPING, null, mapping);
    }

    public void addOutputMapping(OutputMappingBlock mapping) {
        if (!ShaderGenerator.NAME_SPACE_GLOBAL.equals(mapping.getLeftNameSpace())) {
            throw new IllegalArgumentException("Shader node outputs can only be mapped to Global");
        }
        OutputMappingsBlock b = getBlock(OutputMappingsBlock.class);
        if (b == null) {
            b = new OutputMappingsBlock(0, "OutputMappings");
            addStatement(b);
        }
        b.addMapping(mapping);
        fire(ADD_MAPPING, null, mapping);
    }

    public void removeInputMapping(InputMappingBlock mapping) {
        InputMappingsBlock b = getBlock(InputMappingsBlock.class);
        if (b != null) {
            b.removeMapping(mapping);
        }
        fire(REMOVE_MAPPING, mapping, null);
    }

    public void removeOutputMapping(OutputMappingBlock mapping) {
        OutputMappingsBlock b = getBlock(OutputMappingsBlock.class);
        if (b != null) {
            b.removeMapping(mapping);
        }
        fire(REMOVE_MAPPING, mapping, null);
    }

    public void propertyChange(PropertyChangeEvent evt) {
        switch (evt.getPropertyName()) {
            case INPUT -> {
                if (evt.getNewValue() instanceof InputMappingBlock mapping) {
                    addInputMapping(mapping);
                } else {
                    removeInputMapping((InputMappingBlock) evt.getOldValue());
                }
            }
            case OUTPUT -> {
                if (evt.getNewValue() instanceof OutputMappingBlock mapping) {
                    addOutputMapping(mapping);
                } else {
                    removeOutputMapping((OutputMappingBlock) evt.getOldValue());
                }
            }
            default -> {
            }
        }
    }
}
