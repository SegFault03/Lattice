package com.segfault03.ideadb.sql.format;

import com.intellij.openapi.progress.ProgressManager;
import com.segfault03.ideadb.sql.completion.SqlToken;
import com.segfault03.ideadb.sql.completion.SqlTokenizer;
import com.segfault03.ideadb.sql.completion.SqlTokens;
import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;
import com.segfault03.ideadb.sql.lang.LatticeSqlTokens;
import com.segfault03.ideadb.sql.validate.SqlScriptFacts;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Formats a script as a list of small edits, which keeps carets and markers in place and lets a string's edits be written
 * back through its escapes. Only whitespace and the case of keywords change: a statement whose tokens would come out any
 * different is left as written, and so are stored routines, templates and statements with unbalanced brackets.
 */
public final class SqlFormatter {
    /** Replaces {@code [start, end)} of the text. */
    public record Edit(int start, int end, @NotNull String text) {}

    /** The edits in text order, and how many statements were left as written. */
    public record Result(@NotNull List<Edit> edits, int skipped) {}

    private static final Set<String> COMPARISONS = Set.of("=", "<>", "!=", "<", ">", "<=", ">=");

    private final CharSequence text;
    private final SqlDialectProfile profile;
    private final SqlFormatOptions options;
    private final List<SqlToken> tokens;
    private final SqlTokens t;
    /** What goes before each token and how it is written; starts as the text has it. */
    private final String[] gaps, words;
    private final boolean[] laidOut;
    private int skipped;

    private SqlFormatter(CharSequence text, SqlDialectProfile profile, SqlFormatOptions options) {
        this.text = text;
        this.profile = profile;
        this.options = options;
        tokens = tokenize(text, profile);
        t = new SqlTokens(tokens, text);
        gaps = new String[tokens.size()];
        words = new String[tokens.size()];
        laidOut = new boolean[tokens.size()];
        for (int i = 0; i < gaps.length; i++) {
            gaps[i] = writtenGap(i);
            words[i] = tokens.get(i).text(text);
        }
    }

    public static @NotNull Result format(@NotNull CharSequence text, @NotNull SqlDialectProfile profile, @NotNull SqlFormatOptions options) {
        return format(text, 0, text.length(), profile, options);
    }

    /** Formats the statements that {@code [start, end)} touches, each as a whole. */
    public static @NotNull Result format(@NotNull CharSequence text, int start, int end, @NotNull SqlDialectProfile profile, @NotNull SqlFormatOptions options) {
        SqlFormatter formatter = new SqlFormatter(text, profile, options);
        formatter.script(start, end);
        return new Result(formatter.edits(start <= 0 && end >= text.length()), formatter.skipped);
    }

    public static @NotNull String apply(@NotNull CharSequence text, @NotNull List<Edit> edits) {
        StringBuilder result = new StringBuilder(text);
        for (int i = edits.size() - 1; i >= 0; i--) result.replace(edits.get(i).start(), edits.get(i).end(), edits.get(i).text());
        return result.toString();
    }

    /** The lexer reads {@code =-1} as one operator and a number; the sign belongs to the number. */
    private static List<SqlToken> tokenize(CharSequence text, SqlDialectProfile profile) {
        List<SqlToken> tokens = new ArrayList<>();
        for (SqlToken token : SqlTokenizer.tokenize(text, profile)) {
            int sign = token.end() - 1;
            if (token.type() == LatticeSqlTokens.OPERATOR && (text.charAt(sign) == '-' || text.charAt(sign) == '+')
                    && COMPARISONS.contains(text.subSequence(token.start(), sign).toString())) {
                tokens.add(new SqlToken(token.type(), token.start(), sign));
                tokens.add(new SqlToken(token.type(), sign, token.end()));
            } else tokens.add(token);
        }
        return tokens;
    }

    private void script(int rangeStart, int rangeEnd) {
        SqlScriptFacts facts = new SqlScriptFacts(text, profile, null, List.of());
        boolean previousTouched = false;
        for (int from = 0; from < tokens.size(); ) {
            ProgressManager.checkCanceled();
            // a comment on the line of the last semicolon belongs to the statement before it
            while (from > 0 && from < tokens.size() && comment(from) && !gaps[from].contains("\n")) {
                if (previousTouched) gap(from, " ");
                from++;
            }
            if (from == tokens.size()) return;
            int end = from;
            while (end < tokens.size() && !t.punct(end, ';')) end++;
            int start = from;
            while (start < end && comment(start)) start++;
            List<SqlToken> code = tokens.subList(start, end).stream().filter(token -> !LatticeSqlTokens.COMMENTS.contains(token.type())).toList();
            // everything from a routine on may be its body
            if (!code.isEmpty() && facts.opaque(code)) { skipped++; return; }
            int last = Math.min(end, tokens.size() - 1);
            boolean touched = tokens.get(from).start() < rangeEnd && tokens.get(last).end() > rangeStart;
            if (touched) {
                if (previousTouched || from == 0) gap(from, between(from));
                for (int i = from + 1; i <= Math.min(start, end - 1); i++) gap(i, between(i));
                if (!code.isEmpty() && (facts.templated(code) || !statement(start, end))) skipped++;
                else if (end < tokens.size()) gap(end, end > from && tokens.get(end - 1).type() == LatticeSqlTokens.LINE_COMMENT ? "\n" : "");
            }
            previousTouched = touched;
            from = end + 1;
        }
    }

    /** The gap before a statement or a comment above it. */
    private String between(int i) {
        String written = gaps[i];
        long breaks = written.chars().filter(c -> c == '\n').count();
        if (i == 0) return options.fragment() ? breaks > 0 ? "\n".repeat((int) breaks) : written : "";
        if (options.layout() == SqlFormatOptions.Layout.SPACING) return breaks > 0 ? written : " ";
        if (options.layout() == SqlFormatOptions.Layout.KEEP_LINES) return breaks > 0 ? "\n".repeat((int) breaks) : " ";
        return breaks > 1 ? "\n\n" : "\n";
    }

    /** Lays the statement out and takes the result only when it holds the same tokens. */
    private boolean statement(int from, int to) {
        String[] cased = new String[to - from];
        SqlLayout layout = new SqlLayout(text, tokens, t, from, to, options, cased);
        if (!layout.isBalanced()) return false;
        String result = layout.format();
        List<SqlToken> again = tokenize(result, profile);
        if (again.size() != to - from) return false;
        for (int i = 0; i < again.size(); i++) {
            if (again.get(i).type() != tokens.get(from + i).type() || !again.get(i).text(result).equals(cased[i])) return false;
        }
        for (int i = 0; i < again.size(); i++) {
            words[from + i] = cased[i];
            if (i > 0 && !(options.layout() == SqlFormatOptions.Layout.SPACING && gaps[from + i].contains("\n"))) {
                gap(from + i, result.substring(again.get(i - 1).end(), again.get(i).start()));
            }
        }
        return true;
    }

    private List<Edit> edits(boolean whole) {
        List<Edit> edits = new ArrayList<>();
        for (int i = 0; i < gaps.length; i++) {
            String written = writtenGap(i), gap = laidOut[i] ? indented(gaps[i]) : written;
            SqlToken token = tokens.get(i);
            if (!gap.equals(written)) edits.add(new Edit(token.start() - written.length(), token.start(), gap));
            if (!words[i].contentEquals(token.text(text))) edits.add(new Edit(token.start(), token.end(), words[i]));
        }
        if (whole && !options.fragment() && !tokens.isEmpty()) {
            int end = tokens.get(tokens.size() - 1).end();
            String tail = text.subSequence(end, text.length()).toString(), clean = tail.contains("\n") ? "\n" : "";
            if (!tail.equals(clean)) edits.add(new Edit(end, text.length(), clean));
        }
        return edits;
    }

    /** The gap with the base indentation, and tabs where they are asked for. */
    private String indented(String gap) {
        int newline = gap.lastIndexOf('\n');
        if (newline < 0 || options.layout() == SqlFormatOptions.Layout.SPACING) return gap;
        int columns = gap.length() - newline - 1, tabs = options.tabs() ? columns / options.indent() : 0;
        return "\n".repeat((int) gap.chars().filter(c -> c == '\n').count()) + options.base() + "\t".repeat(tabs) + " ".repeat(columns - tabs * options.indent());
    }

    private void gap(int i, String gap) {
        gaps[i] = gap;
        laidOut[i] = true;
    }

    private String writtenGap(int i) { return text.subSequence(i == 0 ? 0 : tokens.get(i - 1).end(), tokens.get(i).start()).toString(); }
    private boolean comment(int i) { return LatticeSqlTokens.COMMENTS.contains(tokens.get(i).type()); }
}
