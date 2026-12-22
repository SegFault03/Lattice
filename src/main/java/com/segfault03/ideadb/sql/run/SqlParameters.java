package com.segfault03.ideadb.sql.run;

import com.segfault03.ideadb.sql.completion.SqlToken;
import com.segfault03.ideadb.sql.completion.SqlTokenizer;
import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.lang.LatticeSqlTokens;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The parameters of one SQL statement, found from the dialect lexer's parameter tokens so strings, comments and
 * dollar-quoted bodies never contribute. {@code ?} is keyed by order ("1", "2", ...), {@code $n} by its number and
 * {@code :name} by the name as written (":name"). Session variables such as MySQL {@code @x} are not parameters.
 */
public final class SqlParameters {
    public static final String MIXED_STYLES = "Use either positional (?, $1) or named (:name) parameters, not both";

    public enum Style { NONE, POSITIONAL, NAMED }

    public record Occurrence(@NotNull String key, int start, int end) {}

    /** {@code keys} are distinct, in first-seen order. */
    public record Result(@NotNull Style style, @NotNull List<Occurrence> occurrences, @NotNull List<String> keys, @Nullable String error) {}

    private SqlParameters() {}

    /**
     * @param jdbcHost true for strings injected into host code that is bound through JDBC; in PostgreSQL a bare
     *                 {@code ?} is then a parameter, otherwise it is the jsonb operator ({@code ?}, {@code ?|}, {@code ?&}).
     */
    public static @NotNull Result of(@NotNull CharSequence sql, @NotNull SqlDialectProfile profile, boolean jdbcHost) {
        return of(sql, profile, jdbcHost || profile != SqlDialects.POSTGRESQL ? QuestionMarks.PARAMETERS : QuestionMarks.OPERATORS);
    }

    /**
     * The parameters of text typed in, or sent to, the console. PostgreSQL text can come from a {@code .sql} file or from
     * a JDBC string, so there a {@code ?} is an operator after an operand ({@code data ? 'key'}) and a parameter anywhere
     * else ({@code id = ?}).
     */
    static @NotNull Result ofConsole(@NotNull CharSequence sql, @NotNull SqlDialectProfile profile) {
        return of(sql, profile, profile == SqlDialects.POSTGRESQL ? QuestionMarks.BY_POSITION : QuestionMarks.PARAMETERS);
    }

    private enum QuestionMarks { PARAMETERS, OPERATORS, BY_POSITION }

    private static @NotNull Result of(CharSequence sql, SqlDialectProfile profile, QuestionMarks questionMarks) {
        List<Occurrence> occurrences = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>();
        boolean positional = false;
        boolean named = false;
        int question = 0;
        SqlToken previous = null;
        boolean afterOperand = false;
        for (SqlToken token : SqlTokenizer.tokenize(sql, profile)) {
            if (LatticeSqlTokens.COMMENTS.contains(token.type())) continue;
            String text = token.text(sql);
            // "@?" is one operator that the lexer reads as two tokens.
            boolean operator = text.equals("?") && (afterOperand || previous != null && previous.end() == token.start() && sql.charAt(token.start() - 1) == '@');
            previous = token;
            afterOperand = !operator && endsOperand(token, text);
            if (token.type() != LatticeSqlTokens.PARAMETER) continue;
            String key;
            if (text.equals("?")) {
                if (questionMarks == QuestionMarks.OPERATORS || questionMarks == QuestionMarks.BY_POSITION && operator) continue;
                key = String.valueOf(++question);
                positional = true;
            } else if (text.charAt(0) == '$') {
                key = text.substring(1);
                positional = true;
            } else if (text.charAt(0) == ':') {
                key = text;
                named = true;
            } else {
                continue;
            }
            occurrences.add(new Occurrence(key, token.start(), token.end()));
            keys.add(key);
        }
        Style style = positional ? Style.POSITIONAL : named ? Style.NAMED : Style.NONE;
        return new Result(style, occurrences, new ArrayList<>(keys), positional && named ? MIXED_STYLES : null);
    }

    private static boolean endsOperand(SqlToken token, String text) {
        return LatticeSqlTokens.NAMES.contains(token.type()) || token.type() == LatticeSqlTokens.STRING || token.type() == LatticeSqlTokens.NUMBER
                || token.type() == LatticeSqlTokens.PARAMETER || token.type() == LatticeSqlTokens.TYPE || text.equals(")") || text.equals("]");
    }
}
