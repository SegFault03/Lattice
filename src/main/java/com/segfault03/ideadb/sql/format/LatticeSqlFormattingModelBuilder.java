package com.segfault03.ideadb.sql.format;

import com.intellij.formatting.Alignment;
import com.intellij.formatting.Block;
import com.intellij.formatting.CustomFormattingModelBuilder;
import com.intellij.formatting.FormattingContext;
import com.intellij.formatting.FormattingModel;
import com.intellij.formatting.FormattingModelProvider;
import com.intellij.formatting.Spacing;
import com.intellij.formatting.Wrap;
import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.formatter.common.AbstractBlock;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Only says that SQL can be formatted: up to 2025.2 the IDE keeps Reformat Code disabled for a language without a model
 * builder. {@link LatticeSqlFormattingService} does the work. Not engaged for SQL in strings, which the formatter of the
 * code around it must leave alone.
 */
public final class LatticeSqlFormattingModelBuilder implements CustomFormattingModelBuilder {
    @Override public boolean isEngagedToFormat(@NotNull PsiElement context) {
        PsiFile file = context.getContainingFile();
        return file != null && LatticeSqlFormattingService.formats(file);
    }

    @Override public @NotNull FormattingModel createModel(@NotNull FormattingContext context) {
        PsiFile file = context.getContainingFile();
        return FormattingModelProvider.createFormattingModelForPsiFile(file, new Whole(file.getNode()), context.getCodeStyleSettings());
    }

    /** The file as one piece, with nothing in it to move. */
    private static final class Whole extends AbstractBlock {
        Whole(ASTNode node) { super(node, (Wrap) null, (Alignment) null); }
        @Override protected List<Block> buildChildren() { return List.of(); }
        @Override public @Nullable Spacing getSpacing(@Nullable Block before, @NotNull Block after) { return null; }
        @Override public boolean isLeaf() { return true; }
    }
}
