/*
 *  Copyright (c) 2009-2018 jMonkeyEngine
 *  All rights reserved.
 * 
 *  Redistribution and use in source and binary forms, with or without
 *  modification, are permitted provided that the following conditions are
 *  met:
 * 
 *  * Redistributions of source code must retain the above copyright
 *    notice, this list of conditions and the following disclaimer.
 * 
 *  * Redistributions in binary form must reproduce the above copyright
 *    notice, this list of conditions and the following disclaimer in the
 *    documentation and/or other materials provided with the distribution.
 * 
 *  * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *    may be used to endorse or promote products derived from this software
 *    without specific prior written permission.
 * 
 *  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 *  "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 *  TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 *  PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 *  CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 *  EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 *  PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 *  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 *  LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 *  NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 *  SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.materialdefinition.editor;

import com.jme3.gde.core.editor.nodes.ConnectionEndpoint;
import com.jme3.gde.core.editor.icons.Icons;
import com.jme3.shader.Shader;
import java.awt.event.MouseEvent;
import java.util.Objects;
import javax.swing.SwingUtilities;

/**
 * Shader graph connector with stage and GLSL type validation.
 */
public class ShaderNodeDot extends ConnectionEndpoint {
    protected Shader.ShaderType shaderType;
    private ShaderNodeDot interpolatorSource;
    private String interpolatorChannel;
    private String readerId;
    private String sourceExpression;
    private boolean interpolatorConnected;
    private String multiplicity;

    public void setShaderType(Shader.ShaderType shaderType) {
        this.shaderType = shaderType;
    }

    Shader.ShaderType stage() {
        return shaderType;
    }

    boolean needsNumericConversion(ShaderNodeDot target) {
        return multiplicity == null && target.multiplicity == null
                && ShaderNodeNumericConversions.required(getType(), target.getType());
    }

    void setMultiplicity(String multiplicity) {
        this.multiplicity = multiplicity;
    }

    String multiplicity() {
        return multiplicity;
    }

    void setInterpolatorChannel(String channel, String reader) {
        this.interpolatorChannel = channel;
        this.readerId = reader;
    }

    String channelId() {
        return interpolatorChannel;
    }

    String readerId() {
        return readerId;
    }

    void setSourceExpression(String expression) {
        sourceExpression = expression;
    }

    public String getSourceExpression() {
        return sourceExpression;
    }

    void setInterpolatorSource(ShaderNodeDot interpolatorSource) {
        this.interpolatorSource = interpolatorSource;
    }

    void setInterpolatorConnected(boolean active) {
        interpolatorConnected = active;
        reset();
    }

    @Override
    public boolean isConnected() {
        return interpolatorConnected || super.isConnected();
    }

    boolean isInterpolatorTarget() {
        return interpolatorChannel != null && readerId == null;
    }

    ShaderNodeDot logicalSource() {
        return interpolatorSource == null ? this : interpolatorSource;
    }

    boolean crossesStage(ShaderNodeDot target) {
        return shaderType == Shader.ShaderType.Vertex && target.shaderType == Shader.ShaderType.Fragment
                && getNode() instanceof ShaderNodePanel && target.getNode() instanceof ShaderNodePanel;
    }

    @Override
    public boolean canConnect(ConnectionEndpoint pair) {
        boolean allowed = pair != null && allowConnection(pair);
        setIcon(pair == null ? Icons.imgOrange : allowed ? Icons.imgGreen : Icons.imgRed);
        return allowed;
    }

    @Override
    protected boolean allowConnection(ConnectionEndpoint pair) {
        return allowConnection(pair, true);
    }

    boolean allowNewNodeConnection(ShaderNodeDot pair) {
        // Detached candidates have no graph edges yet. The final connection is
        // validated again after adding the real node to the technique.
        return allowConnection(pair, false);
    }

    private boolean allowConnection(ConnectionEndpoint pair, boolean checkDependencies) {
        if (!(pair instanceof ShaderNodeDot target) || getParamType() != ParamType.Output
                || target.getParamType() != ParamType.Input || getNode() == target.getNode()) {
            return false;
        }
        ShaderNodeDot source = logicalSource();
        if (target.isInterpolatorTarget()) {
            return readerId == null && source.shaderType == Shader.ShaderType.Vertex
                    && source.getNode() instanceof ShaderNodePanel
                    && source.multiplicity == null && source.getType().equals(target.getType())
                    && isSmoothVaryingType(source.getType());
        }
        if (readerId != null && (target.shaderType != Shader.ShaderType.Fragment
                || !(target.getNode() instanceof ShaderNodePanel)
                || interpolatorSource == null && sourceExpression == null)) {
            return false;
        }
        if (target.getNode() instanceof ShaderOutputPanel) {
            if (interpolatorSource != null || !(source.getNode() instanceof ShaderNodePanel)
                    || source.shaderType != target.shaderType) {
                return false;
            }
        } else if (source.getNode() instanceof ShaderOutputPanel) {
            if (source.shaderType != target.shaderType) {
                return false;
            }
        } else if (target.shaderType == Shader.ShaderType.Vertex
                && source.shaderType == Shader.ShaderType.Fragment) {
            return false;
        } else if (target.shaderType == Shader.ShaderType.Fragment && source.getNode() instanceof ShaderNodePanel panel
                && panel.getType() == ShaderNodePanel.NodeType.Attribute) {
            return false;
        }
        if (source.crossesStage(target) && (source.multiplicity != null || !isSmoothVaryingType(source.getType()))) {
            return false;
        }
        if (target.getType().startsWith("sampler") && (!(source.getNode() instanceof ShaderNodePanel panel)
                || panel.getType() != ShaderNodePanel.NodeType.MatParam)) {
            return false;
        }
        if (source.getNode() instanceof ShaderNodePanel && target.getNode() instanceof ShaderNodePanel
                && checkDependencies
                && source.shaderType != null && target.shaderType != null
                && getDiagram() instanceof ShaderNodeDiagram diagram
                && !diagram.canConnectNodes(source.getNode().getName(), target.getNode().getName())) {
            return false;
        }
        return Objects.equals(source.multiplicity, target.multiplicity)
                && (matches(source.getType(), target.getType()) || source.needsNumericConversion(target));
    }

    static boolean isSmoothVaryingType(String type) {
        return isFloatType(type) || type.equals("mat2") || type.equals("mat3") || type.equals("mat4");
    }

    private static boolean isFloatType(String type) {
        return type.equals("float") || type.equals("vec2") || type.equals("vec3") || type.equals("vec4");
    }

    private static boolean matches(String first, String second) {
        for (String firstType : first.split("\\|")) {
            for (String secondType : second.split("\\|")) {
                if (firstType.equals(secondType)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 第一步：按住端口圆点或紧邻节点内侧的位置。第二步：拖到目标端口连线。
     * The hit area extends into the row without moving the dot or wire anchor.
     */
    @Override
    public boolean contains(int x, int y) {
        if (y < -2 || y >= getHeight() + 2) {
            return false;
        }
        int left = getParamType() == ParamType.Output ? -8 : 0;
        int right = getWidth() + (getParamType() == ParamType.Input ? 8 : 0);
        return x >= left && x < right;
    }

    @Override
    public void mousePressed(MouseEvent event) {
        if (SwingUtilities.isLeftMouseButton(event)) {
            super.mousePressed(event);
        }
    }

    @Override
    public void mouseReleased(MouseEvent event) {
        if (SwingUtilities.isLeftMouseButton(event) && getDiagram() instanceof ShaderNodeDiagram diagram) {
            diagram.finishConnection(this, SwingUtilities.convertMouseEvent(this, event, diagram));
        }
    }

    @Override
    public void mouseEntered(MouseEvent event) {
        // ShaderNodeDiagram resolves the target at the current cursor position while dragging.
    }

    @Override
    public void mouseExited(MouseEvent event) {
    }
}
