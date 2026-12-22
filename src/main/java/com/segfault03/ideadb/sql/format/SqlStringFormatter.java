package com.segfault03.ideadb.sql.format;

import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.segfault03.ideadb.sql.binding.SqlBindingsState;
import com.segfault03.ideadb.sql.binding.SqlDialectResolver;
import com.segfault03.ideadb.sql.inject.SqlHostAdapter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Formats the SQL of a Java or Kotlin string in place. A text block or raw string is laid out over its lines; a string on
 * one line stays there, and so does each literal of a concatenation. The SQL is read through the escapes of the literals,
 * and an edit is dropped where it would change an escape, the edge of a literal, or the space around a part that is only
 * known at run time.
 */
final class SqlStringFormatter {
    /** The SQL as the program sees it, with the place of each character in the source; -1 for a run-time part. */
    private final StringBuilder sql = new StringBuilder();
    private final List<int[]> places = new ArrayList<>();
    private int literal;

    private SqlStringFormatter() {}

    /** The edits to the source file, or null when the string holds something that is not laid out. Must run in a read action. */
    static @Nullable SqlFormatter.Result edits(@NotNull PsiFile injected) {
        InjectedLanguageManager manager = InjectedLanguageManager.getInstance(injected.getProject());
        PsiLanguageInjectionHost first = manager.getInjectionHost(injected);
        if (first == null) return null;
        List<PsiLanguageInjectionHost.Shred> shreds = new ArrayList<>();
        manager.enumerate(first, (file, found) -> { if (file == injected && shreds.isEmpty()) shreds.addAll(found); });
        SqlStringFormatter string = new SqlStringFormatter();
        boolean oneHost = true;
        for (PsiLanguageInjectionHost.Shred shred : shreds) {
            PsiLanguageInjectionHost host = shred.getHost();
            if (host == null) return null;
            oneHost &= host == first;
            SqlHostAdapter adapter = SqlHostAdapter.EXTENSION.forLanguage(host.getLanguage());
            string.unknown(shred.getPrefix());
            int start = host.getTextRange().getStartOffset() + shred.getRangeInsideHost().getStartOffset();
            if (!string.read(shred.getRangeInsideHost().substring(host.getText()), start, adapter == null || adapter.hasEscapes(host))) return null;
            string.unknown(shred.getSuffix());
        }
        if (shreds.isEmpty()) return null;
        PsiFile hostFile = first.getContainingFile();
        VirtualFile virtual = hostFile.getOriginalFile().getViewProvider().getVirtualFile();
        SqlFormatOptions style = LatticeSqlCodeStyleSettings.options(hostFile);
        boolean lines = oneHost && first.getText().contains("\n");
        String base = lines ? string.base(hostFile.getText()) : "";
        if (base == null) return null;
        SqlFormatOptions options = style.inString(lines ? style.layout() : SqlFormatOptions.Layout.SPACING, base);
        SqlFormatter.Result result = SqlFormatter.format(string.sql, SqlDialectResolver.resolve(injected.getProject(), SqlBindingsState.hostOf(virtual)), options);
        return new SqlFormatter.Result(result.edits().stream().map(string::toSource).filter(edit -> edit != null).toList(), result.skipped());
    }

    private void unknown(@Nullable String text) {
        if (text == null) return;
        sql.append(text);
        for (int i = 0; i < text.length(); i++) places.add(new int[] {-1, -1, -1});
        literal++;
    }

    /** Adds the source text of a literal; false when it has an escape this does not know. */
    private boolean read(String raw, int start, boolean escapes) {
        literal++;
        for (int i = 0; i < raw.length(); ) {
            int from = i;
            char c = raw.charAt(i++);
            if (c == '\\' && escapes) {
                if (i == raw.length()) return false;
                char escaped = raw.charAt(i++);
                switch (escaped) {
                    case 'n' -> c = '\n';
                    case 't' -> c = '\t';
                    case 'r' -> c = '\r';
                    case 's' -> c = ' ';
                    case '"', '\'', '\\', '$' -> c = escaped;
                    case '\n' -> { continue; }
                    default -> { return false; }
                }
            }
            sql.append(c);
            places.add(new int[] {start + from, start + i, literal});
        }
        return true;
    }

    /**
     * The indentation all lines share, null when the lines have a margin of their own ({@code |} and trimMargin). The
     * first line counts only when the SQL starts with it, as in a Java text block, and not after the quotes.
     */
    private @Nullable String base(String source) {
        String[] lines = sql.toString().split("\n", -1);
        String base = null;
        boolean margin = true;
        int start = places.isEmpty() ? -1 : places.get(0)[0];
        for (int i = start > 0 && source.charAt(start - 1) == '\n' ? 0 : 1; i < lines.length; i++) {
            String code = lines[i].stripLeading();
            if (code.isEmpty()) continue;
            margin &= code.startsWith("|");
            String indent = lines[i].substring(0, lines[i].length() - code.length());
            if (base == null || indent.length() < base.length()) base = indent;
        }
        return base == null ? "" : margin ? null : base;
    }

    private @Nullable SqlFormatter.Edit toSource(SqlFormatter.Edit edit) {
        int start = edit.start(), end = edit.end();
        if (start == end) return inOneLiteral(start - 1, end + 1) ? new SqlFormatter.Edit(places.get(start)[0], places.get(start)[0], edit.text()) : null;
        if (!inOneLiteral(start, end) || edit.text().isEmpty() && !inOneLiteral(start - 1, end + 1)) return null;
        for (int i = start; i < end; i++) if (places.get(i)[1] - places.get(i)[0] != 1) return null;
        return new SqlFormatter.Edit(places.get(start)[0], places.get(end - 1)[1], edit.text());
    }

    /** Whether these characters stand next to each other in one literal. */
    private boolean inOneLiteral(int start, int end) {
        if (start < 0 || end > places.size() || places.get(start)[0] < 0) return false;
        for (int i = start + 1; i < end; i++) {
            if (places.get(i)[2] != places.get(start)[2] || places.get(i)[0] != places.get(i - 1)[1]) return false;
        }
        return true;
    }
}
