package com.segfault03.ideadb.sql.format;

import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;

/** Format SQL in Kotlin strings: raw strings have no escapes, and templates are run-time parts. */
public class SqlStringFormatKotlinFixtureTest extends H2SqlFixtureTestCase {
    @Override protected String[] schemaStatements() { return new String[0]; }

    private void format(String before, String after) {
        myFixture.configureByText("A.kt", "fun f(id: Int) {\n    val q = " + before + "\n}");
        myFixture.performEditorAction("com.segfault03.lattice.sql.format");
        myFixture.checkResult("fun f(id: Int) {\n    val q = " + after + "\n}");
    }

    public void testPlainAndRawStringsWithTemplates() {
        format("\"select a,b from t<caret> where id=$id and b='x'\"", "\"SELECT a, b FROM t WHERE id =$id AND b = 'x'\"");
        format("\"\"\"\n        select a,b from t<caret> where id = $id\n          and b='\\d'\n    \"\"\".trimIndent()",
                "\"\"\"\n        SELECT a, b\n        FROM t\n        WHERE id = $id AND b = '\\d'\n    \"\"\".trimIndent()");
    }

    public void testAMarginIsLeftAlone() {
        String margin = "\"\"\"\n        |select a,b from t<caret> where id=1\n        |and b=2\n    \"\"\".trimMargin()";
        format(margin, margin);
    }
}
