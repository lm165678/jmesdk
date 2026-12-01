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

import com.jme3.gde.core.editor.icons.Icons;
import com.jme3.gde.core.editor.nodes.ConnectionEndpoint.ParamType;
import com.jme3.gde.core.editor.nodes.DraggablePanel;
import com.jme3.gde.core.editor.nodes.Selectable;
import com.jme3.gde.materialdefinition.fileStructure.leaves.InputMappingBlock;
import com.jme3.gde.materialdefinition.fileStructure.leaves.OutputMappingBlock;
import com.jme3.material.Material;
import com.jme3.shader.Shader;
import com.jme3.shader.ShaderNodeVariable;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.JButton;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.MouseInputAdapter;

/**
 * Stage output card. The rows have ordinary global input/output ports. Vertex
 * interpolators are editor-only ports backed by a real vertex node output.
 *
 * <p>第一步：点击 VertexShaderOutput 的 Add Interpolator，填写名称和类型，再连入顶点输出。
 * 第二步：添加 VsToFsInterpolator，从对应输出端口连接片段节点。
 * 第三步：从 VertexShaderOutput 编辑或删除共享通道。各片段读取节点显示同一组通道。
 * 第四步：将片段节点最终颜色连到 FragmentShaderOutput 的 color，再保存材质定义。</p>
 */
public class ShaderOutputPanel extends DraggablePanel implements Selectable, InOut {
    static final String INTERPOLATOR_READER_TITLE = "VsToFsInterpolator";
    static final String VERTEX_OUTPUT_TITLE = "VertexShaderOutput";
    static final String PIXEL_OUTPUT_TITLE = "FragmentShaderOutput";
    private static final int MIN_WIDTH = 120;
    private static final int HEADER_HEIGHT = 17;
    private static final int ROW_HEIGHT = 20;
    private static final int PORT_SIZE = 10;
    private static final Color BACKGROUND = new Color(170, 170, 170);
    private static final Color TITLE_SEPARATOR = new Color(190, 190, 190);
    private static final Color[] SELECTION = {
        new Color(0.6f, 0.6f, 1.0f, 0.8f), new Color(0.6f, 0.6f, 1.0f, 0.5f)
    };
    private static final float[] SELECTION_STOPS = {0f, 1f};
    private static final Font TITLE_FONT = new Font("Tahoma", Font.BOLD, 10);
    private static final Font PORT_FONT = new Font("Tahoma", Font.PLAIN, 10);

    private final String key;
    private final Shader.ShaderType stage;
    private final boolean globalReader;
    private final Map<String, Ports> globals = new LinkedHashMap<>();
    private final Map<String, Ports> channelPorts = new LinkedHashMap<>();
    private final JLabel title;
    private final MatPanel preview;
    private final JButton addInterpolator;
    private final String readerId;
    private boolean subtractSelection;

    public ShaderOutputPanel(Shader.ShaderType stage) {
        this(stage, false, null);
    }

    static ShaderOutputPanel globalReader(Shader.ShaderType stage) {
        return new ShaderOutputPanel(stage, true, null);
    }

    static ShaderOutputPanel interpolatorReader(String id) {
        return new ShaderOutputPanel(Shader.ShaderType.Fragment, true, id);
    }

    private ShaderOutputPanel(Shader.ShaderType stage, boolean globalReader, String readerId) {
        super(false);
        this.stage = stage;
        this.globalReader = globalReader;
        this.readerId = readerId;
        String stagePrefix = stage == Shader.ShaderType.Vertex ? "VS" : "FS";
        key = readerId == null ? stagePrefix + (globalReader ? "Globals" : "Output") : "InterpolatorReader." + readerId;
        setLayout(null);
        setFocusable(true);
        setOpaque(false);
        String outputTitle = stage == Shader.ShaderType.Vertex ? VERTEX_OUTPUT_TITLE : PIXEL_OUTPUT_TITLE;
        title = label(readerId != null ? INTERPOLATOR_READER_TITLE
                : globalReader ? stagePrefix + " Global Reads" : outputTitle);
        title.setFont(TITLE_FONT);
        title.setIcon(stage == Shader.ShaderType.Vertex ? Icons.vert : Icons.frag);
        title.setToolTipText(ShaderEditorMessages.text(readerId != null
                ? "ShaderEditor.interpolatorHint"
                : globalReader ? "ShaderEditor.globalReadsHint"
                : stage == Shader.ShaderType.Vertex
                        ? "ShaderEditor.vertexOutputHint"
                        : "ShaderEditor.pixelOutputHint"));
        if (!globalReader && stage == Shader.ShaderType.Vertex) {
            addInterpolator = new JButton("Add Interpolator");
            addInterpolator.setFont(PORT_FONT);
            addInterpolator.addActionListener(event -> shaderDiagram().editInterpolator(null));
            add(addInterpolator);
        } else {
            addInterpolator = null;
        }
        if (globalReader) {
            preview = null;
        } else {
            preview = new MatPanel();
            preview.setExpandActionListener(event -> ((ShaderNodeDiagram) getDiagram()).displayBackdrop());
            add(preview);
        }
        layoutRows();
    }

    void addGlobal(ShaderNodeVariable variable) {
        String name = variable.getName();
        if (globals.containsKey(name)) {
            return;
        }
        ParamType direction = globalReader ? ParamType.Output : ParamType.Input;
        ShaderNodeDot dot = port(name, variable.getType(), direction);
        dot.setToolTipText((globalReader ? "Read Global." : "Write Global.") + name + " (" + variable.getType() + ")");
        if (stage == Shader.ShaderType.Vertex && "position".equals(name)) {
            dot.setToolTipText("<html>" + dot.getToolTipText() + "<br>"
                    + ShaderEditorMessages.text("ShaderEditor.globalPositionHint") + "</html>");
        }
        String label = (globalReader ? "Global." : "") + name + "   " + variable.getType();
        JLabel rowLabel = label(label);
        rowLabel.setToolTipText(dot.getToolTipText());
        globals.put(name, new Ports(rowLabel, globalReader ? null : dot, globalReader ? dot : null));
        layoutRows();
    }

    ShaderNodeDot globalPort(String name, boolean input) {
        Ports ports = globals.get(name);
        if (ports == null) {
            return null;
        }
        return input ? ports.input : ports.output;
    }

    void addColorOutput() {
        int index = 1;
        while (globals.containsKey("color" + index)) {
            index++;
        }
        addGlobal(new ShaderNodeVariable("vec4", "color" + index));
    }

    String readerId() {
        return readerId;
    }

    ShaderNodeDot channelPort(String id) {
        Ports row = channelPorts.get(id);
        return row == null ? null : readerId == null ? row.input : row.output;
    }

    void synchronizeChannels(List<ShaderInterpolatorState.Channel> values) {
        channelPorts.keySet().removeIf(id -> {
            if (values.stream().anyMatch(channel -> channel.id().equals(id))) {
                return false;
            }
            Ports row = channelPorts.get(id);
            remove(row.label);
            remove(channelPort(id));
            return true;
        });
        for (ShaderInterpolatorState.Channel channel : values) {
            Ports row = channelPorts.computeIfAbsent(channel.id(), id -> createChannelPort(channel));
            ShaderNodeDot dot = channelPort(channel.id());
            String name = ShaderInterpolatorState.POSITION_ID.equals(channel.id()) ? "Screen Position" : channel.name();
            dot.setText(name);
            dot.setType(channel.type());
            row.label.setText(name + "   " + channel.type());
            ShaderNodeDot provider = shaderDiagram().resolveInterpolatorSource(channel);
            if (readerId == null) {
                dot.setInterpolatorConnected(provider != null);
                dot.setToolTipText(provider == null ? "Connect a vertex output of type " + channel.type()
                        : "Provided by " + provider.getNode().getName() + "." + provider.getText());
            } else {
                String expression = shaderDiagram().interpolatorExpression(channel.id());
                dot.setInterpolatorSource(provider);
                dot.setSourceExpression(expression);
                String hint = switch (channel.id()) {
                    case ShaderInterpolatorState.POSITION_ID -> "Window coordinates (XY), window depth (Z), and inverse clip W";
                    case ShaderInterpolatorState.DEPTH_ID -> "Window-space depth";
                    default -> provider == null ? "Connect the channel at VertexShaderOutput first"
                            : "Interpolated " + provider.getNode().getName() + "." + provider.getText();
                };
                dot.setToolTipText(hint);
            }
        }
        layoutRows();
    }

    private Ports createChannelPort(ShaderInterpolatorState.Channel value) {
        JLabel row = label("");
        boolean output = readerId != null;
        ShaderNodeDot dot = port(value.name(), value.type(), output ? ParamType.Output : ParamType.Input);
        dot.setInterpolatorChannel(value.id(), readerId);
        if (!output) {
            JPopupMenu actions = new JPopupMenu();
            JMenuItem edit = new JMenuItem("Edit Interpolator");
            edit.addActionListener(event -> shaderDiagram().editInterpolator(value.id()));
            actions.add(edit);
            JMenuItem disconnect = new JMenuItem("Disconnect Vertex Input");
            disconnect.addActionListener(event -> shaderDiagram().disconnectInterpolator(value.id()));
            actions.add(disconnect);
            JMenuItem remove = new JMenuItem("Delete Interpolator");
            remove.addActionListener(event -> shaderDiagram().removeInterpolator(value.id()));
            actions.add(remove);
            row.setComponentPopupMenu(actions);
            row.addMouseListener(new MouseInputAdapter() {
                @Override
                public void mouseClicked(MouseEvent event) {
                    if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2) {
                        shaderDiagram().editInterpolator(value.id());
                    }
                }
            });
        }
        return new Ports(row, output ? null : dot, output ? dot : null);
    }

    private ShaderNodeDiagram shaderDiagram() {
        return (ShaderNodeDiagram) getDiagram();
    }

    private ShaderNodeDot port(String name, String type, ParamType direction) {
        ShaderNodeDot dot = new ShaderNodeDot();
        dot.setNode(this);
        dot.setShaderType(stage);
        dot.setParamType(direction);
        dot.setText(name);
        dot.setType(type);
        // Leave the adjacent label behind the port's expanded hit area.
        add(dot, 0);
        return dot;
    }

    private JLabel label(String text) {
        JLabel label = new JLabel(text);
        label.setOpaque(false);
        label.setForeground(Color.BLACK);
        label.setFont(PORT_FONT);
        MouseInputAdapter listener = new MouseInputAdapter() {
            private void forward(MouseEvent event) {
                MouseEvent forwarded = SwingUtilities.convertMouseEvent(label, event, ShaderOutputPanel.this);
                if (event.getID() == MouseEvent.MOUSE_DRAGGED) {
                    ShaderOutputPanel.this.processMouseMotionEvent(forwarded);
                } else {
                    ShaderOutputPanel.this.processMouseEvent(forwarded);
                }
            }
            @Override
            public void mousePressed(MouseEvent event) {
                forward(event);
            }
            @Override
            public void mouseDragged(MouseEvent event) {
                forward(event);
            }
            @Override
            public void mouseReleased(MouseEvent event) {
                forward(event);
            }
        };
        label.addMouseListener(listener);
        label.addMouseMotionListener(listener);
        add(label);
        return label;
    }

    private void layoutRows() {
        int titleWidth = title.getFontMetrics(title.getFont()).stringWidth(title.getText());
        var icon = title.getIcon();
        if (icon != null) {
            titleWidth += icon.getIconWidth() + title.getIconTextGap();
        }
        // Allow for glyph metrics to round differently when Swing paints at fractional DPI.
        int width = Math.max(MIN_WIDTH, Math.max(titleWidth, title.getPreferredSize().width) + 24);
        for (Ports ports : globals.values()) {
            width = Math.max(width, ports.label.getPreferredSize().width + 26);
        }
        for (Ports ports : channelPorts.values()) {
            width = Math.max(width, ports.label.getPreferredSize().width + 26);
        }
        if (addInterpolator != null) {
            width = Math.max(width, addInterpolator.getPreferredSize().width + 24);
        }
        if (preview != null) {
            width = Math.max(width, preview.getWidth() + 16);
        }
        title.setBounds(6, 0, width - 12, HEADER_HEIGHT);
        int y = HEADER_HEIGHT + 5;
        for (Ports ports : globals.values()) {
            ports.layout(y, width);
            y += ROW_HEIGHT;
        }
        for (Ports row : channelPorts.values()) {
            row.layout(y, width);
            y += ROW_HEIGHT;
        }
        if (addInterpolator != null) {
            int height = addInterpolator.getPreferredSize().height;
            addInterpolator.setBounds(12, y + 2, width - 24, height);
            y += height + 4;
        }
        if (preview != null) {
            preview.setLocation((width - preview.getWidth()) / 2, y + 4);
            y += preview.getHeight() + 4;
        }
        setSize(width, y + 8);
        revalidate();
        if (getDiagram() instanceof ShaderNodeDiagram diagram) {
            diagram.refreshConnectionRoutes();
        }
    }

    /**
     * Uses the shared NodePanel's geometry and shader-stage colors. This card
     * keeps custom row layout and actions because its ports are synchronized.
     */
    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int width = getWidth();
        int height = getHeight();
        boolean selected = diagram != null && diagram.getSelectedItems().contains(this);
        Color border = selected ? Color.WHITE : Color.BLACK;
        if (selected) {
            g.setPaint(new RadialGradientPaint(width / 2f, height / 2f, width / 2f, SELECTION_STOPS, SELECTION));
            g.fillRoundRect(8, 3, width - 10, height - 6, 15, 15);
        }

        g.setColor(BACKGROUND);
        g.fillRoundRect(5, 1, width - 9, height - 6, 15, 15);
        g.setColor(border);
        g.drawRoundRect(4, 0, width - 9, height - 6, 15, 15);
        g.setColor(BACKGROUND);
        g.fillRect(4, 1, 10, 10);
        g.setColor(border);
        g.drawLine(4, 0, 14, 0);
        g.drawLine(4, 0, 4, 10);

        g.setColor(Color.BLACK);
        g.drawLine(5, 15, width - 6, 15);
        g.setColor(TITLE_SEPARATOR);
        g.drawLine(5, 16, width - 6, 16);
        Color accent = (stage == Shader.ShaderType.Vertex ? ShaderNodePanel.NodeType.Vertex
                : ShaderNodePanel.NodeType.Fragment).getColor();
        Color near = new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 150);
        Color far = new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 0);
        g.setPaint(new GradientPaint(0, 15, near, width, 15, far));
        g.fillRect(5, 1, width - 10, 14);
        g.dispose();
    }

    @Override
    public void mousePressed(MouseEvent event) {
        if (!SwingUtilities.isLeftMouseButton(event)) {
            return;
        }
        subtractSelection = event.isShiftDown() && diagram.getSelectedItems().remove(this);
        if (subtractSelection) {
            diagram.repaint();
            event.consume();
            return;
        }
        diagram.select(this, event.isControlDown() || event.isShiftDown());
        super.mousePressed(event);
        ((ShaderNodeDiagram) diagram).beginPanelDrag(this, event);
    }

    @Override
    public void mouseDragged(MouseEvent event) {
        if (!subtractSelection && SwingUtilities.isLeftMouseButton(event)) {
            ((ShaderNodeDiagram) diagram).dragPanel(this, event);
        }
    }

    @Override
    public void mouseReleased(MouseEvent event) {
        if (!SwingUtilities.isLeftMouseButton(event)) {
            return;
        }
        if (subtractSelection) {
            subtractSelection = false;
            return;
        }
        // The controller may already have committed this gesture on a wheel zoom.
        ((ShaderNodeDiagram) diagram).endPanelDrag(this);
    }

    void useForwardSurfacePreview() {
        String message = "Forward surface preview. GBuffer rendering is verified in the Deferred pipeline.";
        setToolTipText(message);
        preview.setToolTipText(message);
    }

    public void updatePreview(Material material, String technique) {
        if (stage == Shader.ShaderType.Fragment) {
            preview.showMaterial(material, technique);
        } else {
            Material wireframe = material.clone();
            wireframe.getAdditionalRenderState().setWireframe(true);
            preview.showMaterial(wireframe, technique);
        }
    }

    public void cleanup() {
        if (preview != null) {
            preview.cleanup();
        }
    }

    void refreshOnly() {
        if (preview != null) {
            preview.refreshOnly();
        }
    }

    @Override
    public String getName() {
        return "Global";
    }

    @Override
    public String getKey() {
        return key;
    }

    @Override
    public void addInputMapping(InputMappingBlock block) {
    }

    @Override
    public void removeInputMapping(InputMappingBlock block) {
    }

    @Override
    public void addOutputMapping(OutputMappingBlock block) {
    }

    @Override
    public void removeOutputMapping(OutputMappingBlock block) {
    }


    private static final class Ports {
        private final JLabel label;
        private final ShaderNodeDot input;
        private final ShaderNodeDot output;

        Ports(JLabel label, ShaderNodeDot input, ShaderNodeDot output) {
            this.label = label;
            this.input = input;
            this.output = output;
            label.setHorizontalAlignment(output == null ? SwingConstants.LEFT : SwingConstants.RIGHT);
        }

        void layout(int y, int width) {
            int portY = y + (ROW_HEIGHT - PORT_SIZE) / 2;
            if (input != null) {
                input.setBounds(1, portY, PORT_SIZE, PORT_SIZE);
            }
            label.setBounds(13, y, width - 26, ROW_HEIGHT);
            if (output != null) {
                output.setBounds(width - PORT_SIZE - 1, portY, PORT_SIZE, PORT_SIZE);
            }
        }
    }
}

