package com.segfault03.ideadb.sql.lang;

import com.intellij.openapi.editor.Editor;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.testFramework.EditorTestUtil;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;

/** Brackets and quotes typed in SQL inside a Java string, where the string's own quotes stay Java's. */
public class SqlBraceMatchingJavaFixtureTest extends H2SqlFixtureTestCase {
    @Override protected String[] schemaStatements() { return new String[0]; }

    private void typing(String before, String typed, String after) {
        myFixture.configureByText("A.java", "class A { String q = " + before + "; }");
        // The fixture hands out the injected editor here; a person types in the Java one.
        Editor editor = InjectedLanguageEditorUtil.getTopLevelEditor(myFixture.getEditor());
        for (char c : typed.toCharArray()) EditorTestUtil.performTypingAction(editor, c);
        myFixture.checkResult("class A { String q = " + after + "; }");
    }

    public void testBracketsAndQuotesCloseInAString() {
        typing("\"select count<caret> from t where id = 1\"", "(", "\"select count(<caret>) from t where id = 1\"");
        typing("\"select * from t where id = 1 and a = <caret>\"", "'x'", "\"select * from t where id = 1 and a = 'x'<caret>\"");
    }

    public void testTheJavaQuoteStillEndsTheString() {
        typing("\"select * from t where id = 1<caret>\"", "\"", "\"select * from t where id = 1\"<caret>");
    }

    public void testQuotesInATextBlock() {
        typing("\"\"\"\n    select * from t where a = <caret>\n    and b = 'y'\n    \"\"\"", "'",
                "\"\"\"\n    select * from t where a = '<caret>'\n    and b = 'y'\n    \"\"\"");
    }
}
