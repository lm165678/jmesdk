/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package com.jme3.gde.materialdefinition.fileStructure.leaves;

import com.jme3.gde.materialdefinition.fileStructure.MatDefParseException;
import com.jme3.util.blockparser.Statement;

/**
 *
 * @author Nehon
 */
public class InputMappingBlock extends MappingBlock {

    public static final String BUILTIN_SAMPLER_PREFIX = "ShaderNodeFallback";

    private String rightExpression;

    public boolean isBuiltinSamplerFallback() {
        return "MatParam".equals(rightNameSpace) && rightVar != null && rightVar.startsWith(BUILTIN_SAMPLER_PREFIX);
    }

    protected InputMappingBlock(int lineNumber, String line) {
        super(lineNumber, line);
    }

    public InputMappingBlock(Statement sta, String name) {
        this(sta.getLineNumber(), sta.getLine());
        parse(sta);
        leftNameSpace = name;
        updateLine();
    }

    public InputMappingBlock(String leftVar, String rightVar, String leftVarSwizzle, String rightVarSwizzle, String leftNameSpace,String rightNameSpace, String condition) {
        super(0, "");
        this.leftVar = leftVar;
        this.rightVar = rightVar;
        this.leftVarSwizzle = normalizedSwizzle(leftVarSwizzle);
        this.leftNameSpace = leftNameSpace;
        this.rightVarSwizzle = normalizedSwizzle(rightVarSwizzle);
        this.rightNameSpace = rightNameSpace;        
        this.condition = condition;
        updateLine();
    }

    /**
     * Creates an initializer for a port without introducing a connection.
     * The expression is serialized using the J3MD expression-mapping syntax.
     */
    public static InputMappingBlock expression(String nodeName, String inputName, String expression) {
        return new InputMappingBlock(nodeName, inputName, expression);
    }

    private InputMappingBlock(String nodeName, String inputName, String expression) {
        super(0, "");
        leftNameSpace = nodeName;
        leftVar = inputName;
        rightExpression = expression;
        updateLine();
    }

    /**
     * @return the engine's raw GLSL expression, without the %% delimiters,
     * or null when this mapping comes from a variable
     */
    public String getRightExpression() {
        return rightExpression;
    }

    @Override
    protected final void updateLine() {
        String right = rightExpression == null
                ? rightNameSpace + "." + rightVar + (rightVarSwizzle == null ? "" : "." + rightVarSwizzle)
                : "%%" + rightExpression + "%%";
        this.line = leftVar + (leftVarSwizzle == null ? "" : "." + leftVarSwizzle) + " = " + right
                + (condition == null ? "" : " : " + condition);
    }

    private void parse(Statement sta) {
        String[] split = sta.getLine().split(":");
        if (split.length > 1) {
            condition = split[1].trim();
        }
        String mapping = split[0].trim();
        String[] s = mapping.split("=");
        if (s.length < 2) {
            throw new MatDefParseException("Input mapping is missing \"=\", expected \"inputVar = NameSpace.var\"", sta.getLineNumber(), sta.getLine());
        }
        String[] left = s[0].split("\\.");
        leftVar = left[0].trim();
        if (left.length > 1) {
            leftVarSwizzle = left[1].trim();
        }
        String rightSide = s[1].trim();
        if (rightSide.startsWith("%%") && rightSide.endsWith("%%") && rightSide.length() > 4) {
            rightExpression = rightSide.substring(2, rightSide.length() - 2);
            return;
        }
        String[] right = rightSide.split("\\.");
        if (right.length < 2) {
            throw new MatDefParseException("Input mapping is missing a variable name, expected \"inputVar = NameSpace.var\"", sta.getLineNumber(), sta.getLine());
        }
        rightNameSpace = right[0].trim();
        rightVar = right[1].trim();
        if (right.length > 2) {
            rightVarSwizzle = right[2].trim();
        }
    }
}
