package com.segfault03.ideadb.sql.lang;

import com.intellij.lang.BracePair;
import com.intellij.lang.PairedBraceMatcher;
import com.intellij.psi.PsiFile;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Pairs parentheses and square brackets: highlighted at the caret, closed as they are typed, and jumped between. */
public final class LatticeSqlBraceMatcher implements PairedBraceMatcher {
    private static final BracePair[] PAIRS = {
            new BracePair(LatticeSqlTokens.LEFT_PARENTHESIS, LatticeSqlTokens.RIGHT_PARENTHESIS, false),
            new BracePair(LatticeSqlTokens.LEFT_BRACKET, LatticeSqlTokens.RIGHT_BRACKET, false)};

    @Override public BracePair @NotNull [] getPairs() { return PAIRS; }

    /** No closing brace is added right before a word or value, which is about to be wrapped. */
    @Override public boolean isPairedBracesAllowedBeforeType(@NotNull IElementType left, @Nullable IElementType next) {
        return next == null || next == TokenType.WHITE_SPACE || next == LatticeSqlTokens.PUNCTUATION
                || next == LatticeSqlTokens.RIGHT_PARENTHESIS || next == LatticeSqlTokens.RIGHT_BRACKET
                || LatticeSqlTokens.COMMENTS.contains(next);
    }

    @Override public int getCodeConstructStart(PsiFile file, int openingBraceOffset) { return openingBraceOffset; }
}
