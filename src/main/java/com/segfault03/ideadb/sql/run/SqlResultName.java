package com.segfault03.ideadb.sql.run;

import com.segfault03.ideadb.sql.completion.SqlToken;
import com.segfault03.ideadb.sql.completion.SqlTokenizer;
import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;
import com.segfault03.ideadb.sql.lang.LatticeSqlTokens;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What the console calls a statement's result: the comment written right above it, else its first table ("customers",
 * "Update customers"), else what it does ("Create table orders").
 */
public final class SqlResultName {
    private SqlResultName() {}

    /** One name for each of {@code statements} in {@code text}; a name used again gets a number. */
    public static @NotNull List<String> of(@NotNull SqlConsoleText text, @NotNull List<SqlStatementRange> statements, @NotNull SqlDialectProfile profile) {
        List<String> names = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (SqlStatementRange statement : statements) {
            int before = 0;
            for (SqlStatementRange other : text.statements()) if (other.end() <= statement.start()) before = Math.max(before, other.end());
            String name = comment(text.sql().substring(before, statement.start()), before > 0, profile);
            if (name.isEmpty()) name = described(text.text(statement), profile);
            String unique = name;
            for (int i = 2; !taken.add(unique.toLowerCase(Locale.ROOT)); i++) unique = name + " " + i;
            names.add(unique);
        }
        return names;
    }

    /** The first line of the comments that end on the line above the statement, with no blank line between. */
    private static String comment(String above, boolean afterStatement, SqlDialectProfile profile) {
        // What follows a statement on its own line is about that statement.
        if (afterStatement) above = above.indexOf('\n') < 0 ? "" : above.substring(above.indexOf('\n') + 1);
        SqlToken first = null;
        int next = above.length();
        List<SqlToken> tokens = SqlTokenizer.tokenize(above, profile);
        for (int i = tokens.size() - 1; i >= 0; i--) {
            SqlToken token = tokens.get(i);
            if (!LatticeSqlTokens.COMMENTS.contains(token.type())) continue;
            // A line comment's token may or may not hold its line break.
            String between = above.substring(token.start(), next);
            String trailing = between.substring(between.stripTrailing().length());
            if (trailing.chars().filter(c -> c == '\n').count() > 1) break;
            first = token;
            next = token.start();
        }
        if (first == null) return "";
        for (String line : first.text(above).lines().toList()) {
            String words = line.strip().replaceFirst("^(--|#|/\\*+|\\*(?!/))", "").replaceFirst("\\*/$", "").strip();
            if (words.chars().anyMatch(Character::isLetterOrDigit)) return words;
        }
        return "";
    }

    private static String described(String sql, SqlDialectProfile profile) {
        List<SqlToken> code = new ArrayList<>();
        for (SqlToken token : SqlTokenizer.tokenize(sql, profile)) if (!LatticeSqlTokens.COMMENTS.contains(token.type())) code.add(token);
        List<SqlStatementKind.QualifiedName> tables = SqlStatementKind.targetTableNames(sql, profile);
        String verb = SqlStatementKind.word(sql, code, 0);
        if (SqlStatementKind.of(sql, profile) == SqlStatementKind.QUERY || verb.equals("SELECT") || verb.isEmpty())
            return tables.isEmpty() ? "Result" : tables.getFirst().name();
        StringBuilder name = new StringBuilder(verb.charAt(0) + verb.substring(1).toLowerCase(Locale.ROOT));
        if (!tables.isEmpty()) return name.append(' ').append(tables.getFirst().name()).toString();
        for (int i = 1; i < code.size(); i++) {
            if (LatticeSqlTokens.NAMES.contains(code.get(i).type())) return name.append(' ').append(SqlStatementKind.unquote(code.get(i).text(sql))).toString();
            String word = SqlStatementKind.word(sql, code, i);
            if (i == 1 && !word.isEmpty()) name.append(' ').append(word.toLowerCase(Locale.ROOT));
        }
        return name.toString();
    }
}
