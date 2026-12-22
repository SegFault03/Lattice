package com.segfault03.ideadb.sql.lang;

import com.intellij.codeInsight.editorActions.SimpleTokenSetQuoteHandler;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;

/** Closes and types over the quotes of strings and quoted names, as the file's dialect reads them. */
public final class LatticeSqlQuoteHandler extends SimpleTokenSetQuoteHandler {
    public LatticeSqlQuoteHandler() { super(LatticeSqlTokens.STRING, LatticeSqlTokens.QUOTED_IDENTIFIER); }

    /** A string may open with a prefix, as in {@code E'...'}. */
    @Override public boolean isOpeningQuote(HighlighterIterator iterator, int offset) {
        if (!myLiteralTokenSet.contains(iterator.getTokenType())) return false;
        int start = iterator.getStart();
        return offset == start || offset == start + 1 && Character.isLetter(iterator.getDocument().getCharsSequence().charAt(start));
    }

    /**
     * SQL strings span lines, so a new opening quote always seems to be closed by the next string's, however far down.
     * It is taken as unclosed unless it was typed against another quote.
     */
    @Override public boolean hasNonClosedLiteral(Editor editor, HighlighterIterator iterator, int offset) {
        CharSequence text = editor.getDocument().getCharsSequence();
        return offset + 1 >= text.length() || text.charAt(offset + 1) != text.charAt(offset);
    }
}
