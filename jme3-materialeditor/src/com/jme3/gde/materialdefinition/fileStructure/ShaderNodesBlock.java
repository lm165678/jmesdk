/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package com.jme3.gde.materialdefinition.fileStructure;

import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.shader.ShaderGenerator;
import com.jme3.util.blockparser.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * The shader nodes for one stage of a material technique.
 *
 * @author Nehon
 */
public class ShaderNodesBlock extends UberStatement {

    private TechniqueBlock technique;

    protected ShaderNodesBlock(int lineNumber, String line) {
        super(lineNumber, line);
    }

    public ShaderNodesBlock(Statement sta) {
        this(sta.getLineNumber(), sta.getLine());
        for (Statement statement : sta.getContents()) {
            ShaderNodeBlock node = new ShaderNodeBlock(statement);
            node.attachTo(this);
            addStatement(node);
        }
    }

    void attachTo(TechniqueBlock technique) {
        this.technique = technique;
    }

    public List<ShaderNodeBlock> getShaderNodes() {
        return getBlocks(ShaderNodeBlock.class);
    }

    public void addShaderNode(ShaderNodeBlock node) {
        validateName(node, node.getName());
        node.attachTo(this);
        addStatement(node);
        List<ShaderNodeBlock> ordered = orderNodes(null, null, null);
        if (ordered == null) {
            removeShaderNode(node);
            throw new IllegalArgumentException("Shader node dependencies form a cycle: " + node.getName());
        }
        applyOrder(ordered);
    }

    public boolean removeShaderNode(ShaderNodeBlock node) {
        if (contents.remove(node)) {
            node.attachTo(null);
            return true;
        }
        return false;
    }

    void validateName(ShaderNodeBlock node, String name) {
        if (name == null || name.isBlank() || name.matches(".*[.\\s].*")) {
            throw new IllegalArgumentException("Invalid shader node name: " + name);
        }
        ShaderNodesBlock existingStage = technique == null ? this : technique.getStage(name);
        if (isExternalNamespace(name) || (existingStage != null
                && existingStage.getShaderNodes().stream()
                        .anyMatch(existing -> existing != node && existing.getName().equals(name)))) {
            throw new IllegalArgumentException("Shader node name is already in use: " + name);
        }
    }

    boolean canConnect(ShaderNodeBlock target, String source) {
        return orderNodes(target, source, null) != null;
    }

    List<ShaderNodeBlock> planInputMapping(ShaderNodeBlock target, InputMappingBlock mapping) {
        String source = mapping.getRightNameSpace();
        if (mapping.getRightExpression() != null) {
            return getShaderNodes();
        }
        if (this instanceof FragmentShaderNodesBlock
                && ShaderGenerator.NAME_SPACE_VERTEX_ATTRIBUTE.equals(source)) {
            throw new IllegalArgumentException("Vertex attributes cannot be mapped directly into fragment nodes");
        }
        if (!isExternalNamespace(source) && technique != null) {
            ShaderNodesBlock sourceStage = technique.getStage(source);
            if (sourceStage == null) {
                throw new IllegalArgumentException("Unknown shader node: " + source);
            }
            if (this instanceof VertexShaderNodesBlock && sourceStage != this) {
                throw new IllegalArgumentException("Fragment nodes cannot provide vertex inputs");
            }
        }
        List<ShaderNodeBlock> ordered = orderNodes(target, source, mapping.getRightVar());
        if (ordered == null) {
            throw new IllegalArgumentException("Shader node dependencies form a cycle: "
                    + source + " -> " + target.getName());
        }
        return ordered;
    }

    private static boolean isExternalNamespace(String namespace) {
        return ShaderGenerator.NAME_SPACE_GLOBAL.equals(namespace)
                || ShaderGenerator.NAME_SPACE_VERTEX_ATTRIBUTE.equals(namespace)
                || ShaderGenerator.NAME_SPACE_MAT_PARAM.equals(namespace)
                || ShaderGenerator.NAME_SPACE_WORLD_PARAM.equals(namespace);
    }

    void applyOrder(List<ShaderNodeBlock> order) {
        if (!contents.equals(order)) {
            contents.clear();
            contents.addAll(order);
        }
    }

    /**
     * Computes a stable topological order, including a proposed mapping when
     * supplied. Conditions and swizzles remain attached to the mappings. A
     * conditional dependency is still a dependency in variants that enable it.
     *
     * <p>第一步：连接一个节点的输出和下游节点的输入，可先添加任意一端。</p>
     * <p>第二步：生成的 J3MD 按连接顺序计算依赖。上下或左右移动节点只改变画布布局。</p>
     */
    private List<ShaderNodeBlock> orderNodes(ShaderNodeBlock target, String source, String sourceVariable) {
        List<ShaderNodeBlock> nodes = getShaderNodes();
        Map<String, Integer> indices = new HashMap<>();
        List<Set<Integer>> dependents = new ArrayList<>(nodes.size());
        int[] predecessors = new int[nodes.size()];
        for (int index = 0; index < nodes.size(); index++) {
            indices.put(nodes.get(index).getName(), index);
            dependents.add(new HashSet<>());
        }

        Map<String, GlobalAccess> globals = new HashMap<>();
        for (int index = 0; index < nodes.size(); index++) {
            ShaderNodeBlock node = nodes.get(index);
            List<InputMappingBlock> inputs = node.getInputs();
            if (inputs != null) {
                for (InputMappingBlock input : inputs) {
                    if (input.getRightExpression() == null) {
                        addRead(input.getRightNameSpace(), input.getRightVar(), index, indices,
                                globals, dependents, predecessors);
                    }
                }
            }
            if (node == target) {
                addRead(source, sourceVariable, index, indices, globals, dependents, predecessors);
            }

            List<OutputMappingBlock> outputs = node.getOutputs();
            if (outputs != null) {
                for (OutputMappingBlock output : outputs) {
                    if (ShaderGenerator.NAME_SPACE_GLOBAL.equals(output.getLeftNameSpace())) {
                        GlobalAccess access = globals.computeIfAbsent(output.getLeftVar(), key -> new GlobalAccess());
                        if (access.writer != -1 && access.writer != index) {
                            addDependency(access.writer, index, dependents, predecessors);
                        }
                        for (int reader : access.readers) {
                            if (reader != index) {
                                addDependency(reader, index, dependents, predecessors);
                            }
                        }
                        access.writer = index;
                        access.readers.clear();
                    }
                }
            }
        }

        PriorityQueue<Integer> ready = new PriorityQueue<>();
        for (int index = 0; index < predecessors.length; index++) {
            if (predecessors[index] == 0) {
                ready.add(index);
            }
        }
        List<ShaderNodeBlock> ordered = new ArrayList<>(nodes.size());
        while (!ready.isEmpty()) {
            int index = ready.remove();
            ordered.add(nodes.get(index));
            for (int dependent : dependents.get(index)) {
                predecessors[dependent]--;
                if (predecessors[dependent] == 0) {
                    ready.add(dependent);
                }
            }
        }
        return ordered.size() == nodes.size() ? ordered : null;
    }

    private static void addRead(String namespace, String variable, int reader,
            Map<String, Integer> indices, Map<String, GlobalAccess> globals,
            List<Set<Integer>> dependents, int[] predecessors) {
        if (ShaderGenerator.NAME_SPACE_GLOBAL.equals(namespace)) {
            GlobalAccess access = globals.computeIfAbsent(variable, key -> new GlobalAccess());
            if (access.writer != -1) {
                addDependency(access.writer, reader, dependents, predecessors);
            }
            access.readers.add(reader);
        } else if (!isExternalNamespace(namespace)) {
            Integer producer = indices.get(namespace);
            if (producer != null) {
                addDependency(producer, reader, dependents, predecessors);
            }
        }
    }

    private static void addDependency(int producer, int consumer,
            List<Set<Integer>> dependents, int[] predecessors) {
        if (dependents.get(producer).add(consumer)) {
            predecessors[consumer]++;
        }
    }

    /**
     * Each Global is mutable GLSL state. Preserve the material's authored read
     * and write ordering, including reads of the stage's initial value and
     * conditional or partial writes. Do not order accesses to different globals.
     */
    private static final class GlobalAccess {
        private int writer = -1;
        private final Set<Integer> readers = new HashSet<>();
    }
}
