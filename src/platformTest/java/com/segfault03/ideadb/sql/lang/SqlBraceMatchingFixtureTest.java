package com.segfault03.ideadb.sql.lang;

import com.intellij.codeInsight.highlighting.BraceMatchingUtil;
import com.intellij.openapi.actionSystem.IdeActions;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;
import com.segfault03.ideadb.sql.binding.SqlBindingsState;

/** Typing, deleting and jumping between brackets and quotes in a .sql file. */
public class SqlBraceMatchingFixtureTest extends H2SqlFixtureTestCase {
    @Override protected String[] schemaStatements() { return new String[0]; }

    private void typing(String before, String typed, String after) {
        myFixture.configureByText("q.sql", before);
        myFixture.type(typed);
        myFixture.checkResult(after);
    }

    private void bind(DatabaseType type) {
        ConnectionConfig config = new ConnectionConfig(type, "bound");
        connections.addConnection(config);
        SqlBindingsState.getInstance(getProject()).setDefaultConnectionId(config.getId());
    }

    public void testBracketsCloseAndAreTypedOver() {
        typing("select count<caret> from t", "(", "select count(<caret>) from t");
        typing("select count<caret> from t", "(id)", "select count(id)<caret> from t");
        typing("select a<caret>;", "[1]", "select a[1]<caret>;");
        typing("select <caret>a + b", "(", "select (<caret>a + b");
        typing("select count(<caret>) from t", "\b", "select count<caret> from t");
    }

    public void testBracketsInStringsAndCommentsAreText() {
        typing("select '<caret> x'", "(", "select '(<caret> x'");
        typing("-- note <caret>\nselect 1", "(", "-- note (<caret>\nselect 1");
    }

    public void testQuotesCloseAndAreTypedOver() {
        typing("select * from t where a = <caret>", "'x'", "select * from t where a = 'x'<caret>");
        typing("select * from t where a = <caret>;\nselect 'later';\n", "'", "select * from t where a = '<caret>';\nselect 'later';\n");
        typing("select * from <caret>", "\"", "select * from \"<caret>\"");
        typing("select '<caret>'", "\b", "select <caret>");
        typing("-- it<caret>\nselect 1", "'s", "-- it's<caret>\nselect 1");
    }

    public void testQuotesFollowTheDialect() {
        bind(DatabaseType.MYSQL);
        typing("select * from <caret>", "`", "select * from `<caret>`");
    }

    public void testTheCaretJumpsToTheMatchingBrace() {
        myFixture.configureByText("q.sql", "select * from t where <caret>(a = ')' and (b = 1)) and c = 2");
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_MATCH_BRACE);
        myFixture.checkResult("select * from t where (a = ')' and (b = 1))<caret> and c = 2");
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_MATCH_BRACE);
        myFixture.checkResult("select * from t where <caret>(a = ')' and (b = 1)) and c = 2");
        assertEquals(42, BraceMatchingUtil.getMatchedBraceOffset(myFixture.getEditor(), true, myFixture.getFile()));
    }
}
