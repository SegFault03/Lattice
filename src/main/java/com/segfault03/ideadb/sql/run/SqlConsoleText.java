package com.segfault03.ideadb.sql.run;

import com.segfault03.ideadb.sql.completion.SqlToken;
import com.segfault03.ideadb.sql.completion.SqlTokenizer;
import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;
import com.segfault03.ideadb.sql.lang.LatticeSqlTokens;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The console's text, or a part of it, cut into the statements it runs one at a time: as {@link SqlScript} cuts a file,
 * except that the body of a stored routine stays in one piece without a {@code DELIMITER} line, because a console sends
 * it whole.
 */
public record SqlConsoleText(@NotNull String sql, @NotNull List<SqlStatementRange> statements) {
    private static final Set<String> ROUTINES = Set.of("FUNCTION", "PROCEDURE", "TRIGGER", "EVENT");
    /** What follows the END of a block that no BEGIN or CASE opened. */
    private static final Set<String> OTHER_BLOCKS = Set.of("IF", "LOOP", "WHILE", "REPEAT", "FOR");

    public static @NotNull SqlConsoleText of(@NotNull String sql, @NotNull SqlDialectProfile profile) {
        List<SqlStatementRange> statements = new ArrayList<>();
        List<SqlScript.Statement> parts = SqlScript.parse(sql, profile).statements();
        for (int i = 0; i < parts.size(); i++) {
            int start = parts.get(i).start();
            int open = openBlocks(parts.get(i).sql(), profile, 0, true);
            while (open > 0 && i + 1 < parts.size()) open = openBlocks(parts.get(++i).sql(), profile, open, false);
            statements.add(new SqlStatementRange(start, parts.get(i).end()));
        }
        return new SqlConsoleText(sql, List.copyOf(statements));
    }

    /**
     * The statement Run takes with the caret at {@code caret}: the one around it, else the closest one before it, else
     * the first. Null when there is none.
     */
    public @Nullable SqlStatementRange at(int caret) {
        SqlStatementRange found = statements.isEmpty() ? null : statements.get(0);
        for (SqlStatementRange statement : statements) if (statement.start() <= caret) found = statement;
        return found;
    }

    public @NotNull String text(@NotNull SqlStatementRange statement) { return sql.substring(statement.start(), statement.end()); }

    /** The 1-based line of an offset. */
    public int line(int offset) {
        int line = 1;
        for (int i = 0; i < Math.min(offset, sql.length()); i++) if (sql.charAt(i) == '\n') line++;
        return line;
    }

    /** How many blocks are open after {@code part}; a part that {@code starts} a statement opens some only as a routine. */
    private static int openBlocks(String part, SqlDialectProfile profile, int open, boolean starts) {
        if (starts && !part.regionMatches(true, 0, "CREATE", 0, 6) && !part.regionMatches(true, 0, "ALTER", 0, 5)) return 0;
        List<SqlToken> code = new ArrayList<>();
        for (SqlToken token : SqlTokenizer.tokenize(part, profile)) if (!LatticeSqlTokens.COMMENTS.contains(token.type())) code.add(token);
        boolean routine = !starts;
        for (int i = 0; i < code.size(); i++) {
            String word = SqlStatementKind.word(part, code, i);
            if (ROUTINES.contains(word)) routine = true;
            else if (word.equals("BEGIN") || word.equals("CASE")) open++;
            else if (word.equals("END")) {
                String next = SqlStatementKind.word(part, code, i + 1);
                if (!OTHER_BLOCKS.contains(next)) open--;
                if (OTHER_BLOCKS.contains(next) || next.equals("CASE")) i++;
            }
        }
        return routine ? Math.max(0, open) : 0;
    }
}
