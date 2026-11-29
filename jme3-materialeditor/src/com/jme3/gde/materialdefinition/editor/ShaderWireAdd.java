package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.ConnectionEndpoint.ParamType;
import com.jme3.gde.core.editor.nodes.NodePanel;
import com.jme3.gde.materialdefinition.fileStructure.ShaderNodeBlock;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeDefinition;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Component;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import javax.swing.SwingUtilities;

/**
 * Creates a node and its wire as one editor transaction, using ordinary port validation.
 * All component inspection and mutations run on EDT.
 *
 * <p>第一步：从输入或输出端口拖到空白画布，搜索可连接的节点。
 * 第二步：选择标有端口名称和类型的结果，编辑器创建节点并连接该端口。
 * 第三步：一次 Undo 撤销本次创建和连线；Esc 关闭菜单不会修改材质。
 * 兼容性沿用手动连线的阶段、类型、插值与数值转换规则。</p>
 */
final class ShaderWireAdd {
    interface Candidate {
        ShaderNodePanel probe();
        List<ShaderNodeVariable> variables(boolean inputs);
    }

    record Definition(ShaderNodeDefinition definition, String path) implements Candidate {
        @Override
        public ShaderNodePanel probe() {
            return new ShaderNodePanel(new ShaderNodeBlock(definition, path), definition);
        }

        @Override
        public List<ShaderNodeVariable> variables(boolean inputs) {
            return inputs ? definition.getInputs() : definition.getOutputs();
        }
    }

    record Provider(ShaderNodeVariable variable, ShaderNodePanel.NodeType kind) implements Candidate {
        @Override
        public ShaderNodePanel probe() {
            return new ShaderNodePanel(variable, kind);
        }

        @Override
        public List<ShaderNodeVariable> variables(boolean inputs) {
            return inputs ? List.of() : List.of(variable);
        }
    }

    record Port(String name, String type, String multiplicity, Shader.ShaderType stage) {
    }

    private ShaderWireAdd() {
    }

    static boolean valid(ShaderNodeDiagram diagram, ShaderNodeDot origin, String technique) {
        return origin != null && origin.getDiagram() == diagram
                && SwingUtilities.isDescendingFrom(origin, diagram)
                && java.util.Objects.equals(technique, diagram.getCurrentTechniqueName());
    }

    static List<Port> compatible(ShaderNodeDot origin, Candidate candidate) {
        boolean inputs = origin.getParamType() == ParamType.Output;
        ShaderNodePanel panel = candidate.probe();
        try {
            panel.setDiagram(origin.getDiagram());
            panel.setNameAndTitle("__wireCandidate" + UUID.randomUUID().toString().replace("-", ""));
            List<Port> result = new ArrayList<>();
            for (ShaderNodeVariable variable : candidate.variables(inputs)) {
                ShaderNodeDot port = (ShaderNodeDot) (inputs ? panel.getInputConnectPoint(variable.getName())
                        : panel.getOutputConnectPoint(variable.getName()));
                if (port != null && (inputs ? origin.allowNewNodeConnection(port) : port.allowNewNodeConnection(origin))) {
                    result.add(new Port(variable.getName(), port.getType(), variable.getMultiplicity(), port.stage()));
                }
            }
            // Exact types come first; ties retain the definition's declaration order.
            result.sort(Comparator.comparing(port -> !origin.getType().equals(port.type())));
            return List.copyOf(result);
        } finally {
            panel.cleanup();
        }
    }

    static void createAndConnect(ShaderNodeDiagram diagram, ShaderNodeDot origin, String technique,
            Port chosen, Runnable create) throws IOException {
        if (!valid(diagram, origin, technique)) {
            return;
        }
        boolean originOutput = origin.getParamType() == ParamType.Output;
        MatDefEditorlElement editor = diagram.getEditorParent() instanceof MatDefEditorlElement value ? value : null;
        if (editor != null && origin.multiplicity() == null && chosen.multiplicity() == null) {
            String sourceType = originOutput ? origin.getType() : chosen.type();
            String targetType = originOutput ? chosen.type() : origin.getType();
            if (ShaderNodeNumericConversions.required(sourceType, targetType)) {
                ShaderNodeNumericConversions.prepare(editor.getAssetManager(), sourceType, targetType,
                        originOutput ? chosen.stage() : origin.stage());
            }
        }
        Runnable mutation = () -> {
            List<Component> before = Arrays.asList(diagram.getComponents());
            create.run();
            ShaderNodePanel created = Arrays.stream(diagram.getComponents())
                    .filter(component -> component instanceof ShaderNodePanel && !before.contains(component))
                    .map(ShaderNodePanel.class::cast).findFirst()
                    .orElseThrow(() -> new IllegalStateException(ShaderEditorMessages.text("ShaderEditor.wireMissingCreation")));
            ShaderNodeDot endpoint = (ShaderNodeDot) (originOutput ? created.getInputConnectPoint(chosen.name())
                    : created.getOutputConnectPoint(chosen.name()));
            ShaderNodeDot source = originOutput ? origin : endpoint;
            ShaderNodeDot target = originOutput ? endpoint : origin;
            if (source == null || target == null || !source.allowConnection(target)) {
                throw new IllegalArgumentException(ShaderEditorMessages.text("ShaderEditor.wireIncompatible"));
            }
            diagram.connectUserPorts(source, target);
            if (editor != null) {
                editor.savePositionToMetaData(created.getKey(), created.getX(), created.getY());
            }
        };
        if (editor == null) {
            mutation.run();
        } else {
            editor.runConnectionEdit(mutation);
        }
    }
}
