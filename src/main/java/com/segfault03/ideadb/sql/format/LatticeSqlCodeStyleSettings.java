package com.segfault03.ideadb.sql.format;

import com.intellij.psi.PsiFile;
import com.intellij.application.options.CodeStyle;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import com.intellij.psi.codeStyle.CustomCodeStyleSettings;
import com.segfault03.ideadb.sql.lang.LatticeSqlLanguage;
import org.jetbrains.annotations.NotNull;

/** The SQL options a code style scheme holds beyond the common ones, which carry the indent and the line width. */
public final class LatticeSqlCodeStyleSettings extends CustomCodeStyleSettings {
    public SqlFormatOptions.KeywordCase KEYWORD_CASE = SqlFormatOptions.KeywordCase.UPPER;
    public boolean KEEP_SQL_LINE_BREAKS = false;
    public boolean KEEP_ONE_LINE_STATEMENTS = true;

    public LatticeSqlCodeStyleSettings(@NotNull CodeStyleSettings container) { super("LatticeSqlCodeStyleSettings", container); }

    /** The style the scheme of this file gives SQL, be it a SQL file or a file with SQL in its strings. */
    static @NotNull SqlFormatOptions options(@NotNull PsiFile file) { return options(CodeStyle.getSettings(file)); }

    static @NotNull SqlFormatOptions options(@NotNull CodeStyleSettings settings) {
        LatticeSqlCodeStyleSettings sql = settings.getCustomSettings(LatticeSqlCodeStyleSettings.class);
        CommonCodeStyleSettings.IndentOptions indent = settings.getCommonSettings(LatticeSqlLanguage.INSTANCE).getIndentOptions();
        return new SqlFormatOptions(sql.KEEP_SQL_LINE_BREAKS ? SqlFormatOptions.Layout.KEEP_LINES : SqlFormatOptions.Layout.CLAUSES, sql.KEYWORD_CASE,
                indent == null ? 4 : Math.max(1, indent.INDENT_SIZE), indent != null && indent.USE_TAB_CHARACTER,
                settings.getRightMargin(LatticeSqlLanguage.INSTANCE), sql.KEEP_ONE_LINE_STATEMENTS, "", false);
    }
}
