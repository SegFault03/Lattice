package com.segfault03.ideadb.sql.format;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.codeStyle.lineIndent.LineIndentProvider;
import com.segfault03.ideadb.sql.lang.LatticeSqlLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Enter keeps the indentation of the line, as it does in plain text; {@link LatticeSqlFormattingModelBuilder} has none to offer. */
public final class LatticeSqlLineIndentProvider implements LineIndentProvider {
    @Override public @NotNull String getLineIndent(@NotNull Project project, @NotNull Editor editor, @Nullable Language language, int offset) { return DO_NOT_ADJUST; }
    @Override public boolean isSuitableFor(@Nullable Language language) { return language != null && language.isKindOf(LatticeSqlLanguage.INSTANCE); }
}
