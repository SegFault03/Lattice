package com.segfault03.ideadb.sql.format;

import com.intellij.application.options.CodeStyle;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.psi.codeStyle.CodeStyleManager;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;
import com.segfault03.ideadb.sql.binding.SqlEmbeddedBinding;
import com.segfault03.ideadb.sql.lang.LatticeSqlLanguage;
import org.jdom.Element;

/** Reformat Code in a .sql file and in Lattice's own SQL editors, and the code style behind it. */
public class SqlReformatFixtureTest extends H2SqlFixtureTestCase {
    @Override protected String[] schemaStatements() { return new String[0]; }

    private void reformat(String before, String after) {
        myFixture.configureByText("q.sql", before);
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_REFORMAT);
        myFixture.checkResult(after);
    }

    public void testReformatCodeWorksOnTheFileOrTheSelectedStatements() {
        reformat("select a,b from t where<caret> a=1;\n\n\n\nselect  2;", "SELECT a, b FROM t WHERE<caret> a = 1;\n\nSELECT 2;");
        reformat("select  1;\nselect  <selection>2</selection>;\nselect  3;", "select  1;\nSELECT <selection>2</selection>;\nselect  3;");
    }

    public void testAnEditorFieldKeepsItsFragmentOnOneLine() {
        myFixture.configureByText("q.sql", "a=1  and b=2");
        new SqlEmbeddedBinding(h2.getId(), null, "select * from t where ").attachTo(myFixture.getFile().getVirtualFile());
        WriteCommandAction.runWriteCommandAction(getProject(), () -> { CodeStyleManager.getInstance(getProject()).reformat(myFixture.getFile()); });
        myFixture.checkResult("a=1  and b=2");
        myFixture.configureByText("q.sql", "select  1");
        new SqlEmbeddedBinding(h2.getId(), null, "").attachTo(myFixture.getFile().getVirtualFile());
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_REFORMAT);
        myFixture.checkResult("SELECT 1");
    }

    /** The model builder that enables Reformat Code must not bring an indentation of its own. */
    public void testEnterKeepsTheIndentationOfTheLine() {
        myFixture.configureByText("q.sql", "select a\nfrom t\n    where a = 1<caret>");
        myFixture.type("\nand");
        myFixture.checkResult("select a\nfrom t\n    where a = 1\n    and<caret>");
    }

    public void testTheSchemeCarriesTheStyle() throws Exception {
        CodeStyleSettings settings = CodeStyle.createTestSettings(CodeStyle.getSettings(getProject()));
        LatticeSqlCodeStyleSettings sql = settings.getCustomSettings(LatticeSqlCodeStyleSettings.class);
        assertEquals(80, settings.getRightMargin(LatticeSqlLanguage.INSTANCE));
        sql.KEYWORD_CASE = SqlFormatOptions.KeywordCase.LOWER;
        sql.KEEP_SQL_LINE_BREAKS = true;
        settings.getCommonSettings(LatticeSqlLanguage.INSTANCE).getIndentOptions().INDENT_SIZE = 2;
        Element saved = new Element("code_scheme");
        settings.writeExternal(saved);
        CodeStyleSettings loaded = CodeStyle.createTestSettings();
        loaded.readExternal(saved);
        CodeStyle.setTemporarySettings(getProject(), loaded);
        try {
            reformat("SELECT a,b\nFROM t WHERE a IN (\n1)", "select a, b\nfrom t where a in (\n  1)");
        } finally {
            CodeStyle.dropTemporarySettings(getProject());
        }
    }

    public void testTheSettingsPageEditsTheStyle() throws Exception {
        CodeStyleSettings settings = CodeStyle.createTestSettings();
        LatticeSqlCodeStylePanel page = new LatticeSqlCodeStylePanel(settings, settings);
        try {
            page.reset(settings);
            assertFalse(page.isModified(settings));
            JBCheckBox keep = UIUtil.findComponentsOfType(page.getPanel(), JBCheckBox.class).get(0);
            assertEquals("Keep line breaks", keep.getText());
            keep.setSelected(true);
            assertTrue(page.isModified(settings));
            page.apply(settings);
            assertTrue(settings.getCustomSettings(LatticeSqlCodeStyleSettings.class).KEEP_SQL_LINE_BREAKS);
            assertFalse(page.isModified(settings));
        } finally {
            page.dispose();
        }
    }
}
