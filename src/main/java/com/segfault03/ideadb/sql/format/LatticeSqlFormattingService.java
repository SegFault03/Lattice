package com.segfault03.ideadb.sql.format;

import com.intellij.formatting.FormattingContext;
import com.intellij.formatting.service.AbstractDocumentFormattingService;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.segfault03.ideadb.sql.binding.SqlBindingsState;
import com.segfault03.ideadb.sql.binding.SqlDialectResolver;
import com.segfault03.ideadb.sql.binding.SqlEmbeddedBinding;
import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;
import com.segfault03.ideadb.sql.lang.LatticeSqlLanguage;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Set;

/** Reformat Code for .sql files and the console, by {@link SqlFormatter}. */
public final class LatticeSqlFormattingService extends AbstractDocumentFormattingService {
    @Override public @NotNull Set<Feature> getFeatures() { return Set.of(Feature.FORMAT_FRAGMENTS); }
    @Override public boolean canFormat(@NotNull PsiFile file) { return formats(file); }

    /** SQL in a string goes by {@link SqlStringFormatter}; a filter field holds the end of a statement and stays on its line. */
    static boolean formats(@NotNull PsiFile file) {
        if (!file.getLanguage().isKindOf(LatticeSqlLanguage.INSTANCE) || InjectedLanguageManager.getInstance(file.getProject()).isInjectedFragment(file)) return false;
        SqlEmbeddedBinding embedded = SqlEmbeddedBinding.of(file.getViewProvider().getVirtualFile());
        return embedded == null || embedded.leadIn().isEmpty();
    }

    @Override
    public void formatDocument(@NotNull Document document, @NotNull List<TextRange> ranges, @NotNull FormattingContext context,
                               boolean canChangeWhiteSpaceOnly, boolean quickFormat) {
        PsiFile file = context.getContainingFile();
        VirtualFile virtual = file.getOriginalFile().getViewProvider().getVirtualFile();
        SqlDialectProfile profile = SqlDialectResolver.resolve(file.getProject(), SqlBindingsState.hostOf(virtual));
        SqlFormatOptions options = LatticeSqlCodeStyleSettings.options(context.getCodeStyleSettings());
        if (canChangeWhiteSpaceOnly) options = options.withKeywords(SqlFormatOptions.KeywordCase.AS_WRITTEN);
        // last first, so that the ranges before stay valid
        for (int i = ranges.size() - 1; i >= 0; i--) {
            TextRange range = ranges.get(i);
            write(document, SqlFormatter.format(document.getImmutableCharSequence(), range.getStartOffset(), range.getEndOffset(), profile, options).edits());
        }
    }

    static void write(Document document, List<SqlFormatter.Edit> edits) {
        for (int i = edits.size() - 1; i >= 0; i--) document.replaceString(edits.get(i).start(), edits.get(i).end(), edits.get(i).text());
    }
}
