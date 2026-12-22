package com.segfault03.ideadb.sql.format;

import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.psi.codeStyle.CodeStyleManager;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;

/** Format SQL in Java strings. */
public class SqlStringFormatJavaFixtureTest extends H2SqlFixtureTestCase {
    @Override protected String[] schemaStatements() { return new String[0]; }

    private void format(String before, String after) {
        myFixture.configureByText("A.java", "class A {\n    String q = " + before + ";\n}");
        myFixture.performEditorAction("com.segfault03.lattice.sql.format");
        myFixture.checkResult("class A {\n    String q = " + after + ";\n}");
    }

    public void testAOneLineStringStaysOnOneLine() {
        format("\"select a,b from t<caret> where id=? and c in (1,2)\"", "\"SELECT a, b FROM t WHERE id = ? AND c IN (1, 2)\"");
    }

    public void testATextBlockIsLaidOutInItsIndentation() {
        String quotes = "\"\"\"";
        format(quotes + """

                            select o.id,o.total from orders o join customers c<caret> on c.id=o.customer_id
                              where o.status=? order by o.id
                            """.indent(4) + "        " + quotes, quotes + """

                            SELECT o.id, o.total
                            FROM orders o
                            JOIN customers c ON c.id = o.customer_id
                            WHERE o.status = ?
                            ORDER BY o.id
                            """.indent(4) + "        " + quotes);
    }

    public void testRunTimePartsAndLiteralEdgesAreLeftAlone() {
        format("\"select a,b from tbl_<caret>\" + name + \" where id=\" + id + \" and  b=1\"", "\"SELECT a, b FROM tbl_\" + name + \" WHERE id =\" + id + \" AND b = 1\"");
        format("\"select a,b \" +\n            \"from<caret> t  where id=1\"", "\"SELECT a, b \" +\n            \"FROM t WHERE id = 1\"");
    }

    public void testEscapesAreReadThroughAndKept() {
        format("\"select \\\"Name\\\",b<caret> from t\\n where id=1\"", "\"SELECT \\\"Name\\\", b FROM t\\n WHERE id = 1\"");
    }

    public void testReformattingTheJavaFileLeavesItsSqlAlone() {
        String source = "class A {\n    String q = \"select a,b from t where id=1\";\n    String r = \"\"\"\n            select a,b\n              from t where id=1\n            \"\"\";\n}\n";
        myFixture.configureByText("A.java", source);
        WriteCommandAction.runWriteCommandAction(getProject(), () -> { CodeStyleManager.getInstance(getProject()).reformat(myFixture.getFile()); });
        myFixture.checkResult(source);
    }
}
