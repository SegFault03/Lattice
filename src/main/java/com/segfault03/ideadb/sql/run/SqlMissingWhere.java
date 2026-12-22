package com.segfault03.ideadb.sql.run;

import com.segfault03.ideadb.sql.completion.SqlToken;
import com.segfault03.ideadb.sql.completion.SqlTokenizer;
import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;
import com.segfault03.ideadb.sql.lang.LatticeSqlTokens;
import com.segfault03.ideadb.sql.validate.SqlScriptFacts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The {@code UPDATE} and {@code DELETE} statements of a text that have no {@code WHERE} of their own, so each can reach
 * every row of its table. One that runs inside a {@code WITH} or under {@code EXPLAIN ANALYZE} counts; one that only names
 * the word ({@code FOR UPDATE}, {@code ON DELETE CASCADE}, a {@code MERGE} branch) does not. A row limit
 * ({@code LIMIT}, {@code FETCH FIRST}) bounds the statement as {@code WHERE} does, and {@code WHERE TRUE} says it is meant.
 */
public final class SqlMissingWhere {
    /** {@code table} is the name as written, without quotes; null when the statement does not start with a plain name. */
    public record Finding(boolean delete, @Nullable String table, int start) {}

    private static final Set<String> BEFORE_TABLE = Set.of("LOW_PRIORITY", "QUICK", "IGNORE", "FROM", "ONLY");
    private static final Set<String> BOUNDS = Set.of("WHERE", "LIMIT", "FETCH");

    private SqlMissingWhere() {}

    public static @NotNull List<Finding> find(@NotNull CharSequence sql, @NotNull SqlDialectProfile profile) {
        List<SqlToken> code = new ArrayList<>();
        for (SqlToken token : SqlTokenizer.tokenize(sql, profile)) if (!LatticeSqlTokens.COMMENTS.contains(token.type())) code.add(token);
        SqlScriptFacts facts = new SqlScriptFacts(sql, profile, null, List.of());
        List<Finding> findings = new ArrayList<>();
        for (int from = 0; from < code.size(); ) {
            int to = from;
            while (to < code.size() && !SqlStatementKind.isPunct(sql, code, to, ';')) to++;
            List<SqlToken> statement = code.subList(from, to);
            if (!statement.isEmpty()) {
                // The semicolons of a stored routine do not end statements that run now.
                if (facts.opaque(statement)) break;
                inStatement(sql, statement, findings);
            }
            from = to + 1;
        }
        return findings;
    }

    private static void inStatement(CharSequence sql, List<SqlToken> statement, List<Finding> findings) {
        String first = SqlStatementKind.word(sql, statement, 0);
        boolean explain = Set.of("EXPLAIN", "DESCRIBE", "DESC").contains(first);
        boolean analyze = false;
        for (int i = 0; i < statement.size(); i++) {
            String word = SqlStatementKind.word(sql, statement, i);
            if (word.equals("ANALYZE")) analyze = true;
            if (explain && !analyze || !word.equals("UPDATE") && !word.equals("DELETE") || !starts(sql, statement, i, first)) continue;
            if (!bounded(sql, statement, i)) findings.add(new Finding(word.equals("DELETE"), table(sql, statement, i + 1), statement.get(i).start()));
        }
    }

    /** Whether the verb at {@code i} begins a statement: the whole one, a WITH query, or what follows WITH or EXPLAIN ANALYZE. */
    private static boolean starts(CharSequence sql, List<SqlToken> statement, int i, String first) {
        if (i == 0) return true;
        String before = SqlStatementKind.word(sql, statement, i - 1);
        if (SqlStatementKind.isPunct(sql, statement, i - 1, '(')) {
            String opener = SqlStatementKind.word(sql, statement, i - 2);
            return opener.equals("AS") || opener.equals("MATERIALIZED");
        }
        if (SqlStatementKind.isPunct(sql, statement, i - 1, ')')) return first.equals("WITH") || first.equals("EXPLAIN");
        return first.equals("EXPLAIN") && (before.equals("ANALYZE") || before.equals("VERBOSE"));
    }

    private static boolean bounded(CharSequence sql, List<SqlToken> statement, int verb) {
        int depth = 0;
        for (int i = verb + 1; i < statement.size(); i++) {
            if (SqlStatementKind.isPunct(sql, statement, i, '(')) depth++;
            else if (SqlStatementKind.isPunct(sql, statement, i, ')') && --depth < 0) return false;
            else if (depth == 0 && BOUNDS.contains(SqlStatementKind.word(sql, statement, i))) return true;
        }
        return false;
    }

    private static @Nullable String table(CharSequence sql, List<SqlToken> statement, int at) {
        while (BEFORE_TABLE.contains(SqlStatementKind.word(sql, statement, at))) at++;
        StringBuilder name = new StringBuilder();
        while (at < statement.size() && LatticeSqlTokens.NAMES.contains(statement.get(at).type())) {
            name.append(SqlStatementKind.unquote(statement.get(at).text(sql)));
            if (!SqlStatementKind.isPunct(sql, statement, at + 1, '.')) return name.toString();
            name.append('.');
            at += 2;
        }
        return null;
    }

    /**
     * What the console says about them.
     *
     * @param firstLine the 1-based line of the console where {@code sql} starts
     * @param script    whether {@code sql} holds other statements too, so the message says where to look
     */
    public static @NotNull String message(@NotNull List<Finding> findings, @NotNull CharSequence sql, int firstLine, boolean script) {
        if (findings.size() == 1) {
            Finding only = findings.get(0);
            return "This " + verb(only) + (script ? " on line " + line(only, sql, firstLine) : "") + " has no WHERE and can "
                    + (only.delete() ? "delete" : "change") + " every row" + (only.table() == null ? "" : " in " + only.table());
        }
        StringBuilder text = new StringBuilder().append(findings.size()).append(" statements have no WHERE and can reach every row: ");
        int shown = Math.min(3, findings.size());
        for (int i = 0; i < shown; i++) {
            Finding finding = findings.get(i);
            if (i > 0) text.append(", ");
            text.append(verb(finding)).append(finding.table() == null ? "" : " " + finding.table()).append(" (line ").append(line(finding, sql, firstLine)).append(')');
        }
        if (shown < findings.size()) text.append(" and ").append(findings.size() - shown).append(" more");
        return text.toString();
    }

    private static String verb(Finding finding) { return finding.delete() ? "DELETE" : "UPDATE"; }

    private static int line(Finding finding, CharSequence sql, int firstLine) {
        int line = firstLine;
        for (int i = 0; i < finding.start(); i++) if (sql.charAt(i) == '\n') line++;
        return line;
    }
}
