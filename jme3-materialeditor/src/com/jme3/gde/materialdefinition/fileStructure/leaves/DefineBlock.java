package com.jme3.gde.materialdefinition.fileStructure.leaves;

import com.jme3.gde.materialdefinition.fileStructure.MatDefParseException;
import com.jme3.util.blockparser.Statement;
import java.util.Objects;

/**
 * Handles a material-parameter mapping or an always-enabled constant define.
 * @author rickard
 */
public final class DefineBlock extends LeafStatement {

    private String name;
    private String define;

    protected DefineBlock(int lineNumber, String line) {
        super(lineNumber, line);
    }

    public DefineBlock(Statement sta) {
        this(sta.getLineNumber(), sta.getLine());
        parse(sta);
        updateLine();
    }

    public DefineBlock(String name, String define) {
        super(0, "");
        this.name = name;
        this.define = define;
        updateLine();
    }

    private void updateLine() {
        this.line = define == null ? name : name + " : " + define;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
        updateLine();
    }

    public String getDefine() {
        return define;
    }

    public void setDefine(String define) {
        this.define = define;
        updateLine();
    }

    private void parse(Statement sta) {
        String content = sta.getLine();
        int commentIndex = content.indexOf("//");
        if (commentIndex != -1) {
            content = content.substring(0, commentIndex);
        }
        String[] values = content.split(":", 2);
        name = values[0].trim();
        if (name.isEmpty()) {
            throw new MatDefParseException("Define has no name, expected \"DEFINE_NAME : MaterialParam\"", sta.getLineNumber(), sta.getLine());
        }
        if (values.length < 2 || values[1].trim().isEmpty()) {
            // Constant defines are valid J3MD syntax and need no material mapping.
            define = null;
            return;
        }
        define = values[1].trim();
    }

    @Override
    public int hashCode() {
        int hash = 7;
        hash = 67 * hash + Objects.hashCode(this.name);
        hash = 67 * hash + Objects.hashCode(this.define);
        return hash;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof DefineBlock)) {
            return false;
        }
        return ((DefineBlock) obj).getName().equals(name) && Objects.equals(((DefineBlock) obj).getDefine(), define);
    }

}
