package com.segfault03.ideadb.sql.format;

import com.intellij.psi.tree.IElementType;
import com.segfault03.ideadb.sql.completion.SqlTokens;
import com.segfault03.ideadb.sql.lang.LatticeSqlTokens;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Tells the words of a statement that are syntax, and so may change case, from those that may be names. The lexer colors
 * {@code comment} or {@code date} the same whether it is a column or not, and the case of a name can matter: table names
 * and aliases are case-sensitive on many MySQL servers. A word that may be a name keeps its case.
 */
final class SqlWordCase {
    /** Words no dialect accepts as an unquoted name. */
    private static final Set<String> RESERVED = Set.of("ADD", "ALL", "ALTER", "AND", "ANY", "AS", "ASC", "BETWEEN", "BY", "CASE", "CAST", "CHECK",
            "COLUMN", "CONSTRAINT", "CREATE", "CROSS", "CURRENT", "DEFAULT", "DELETE", "DESC", "DISTINCT", "DROP", "ELSE", "END", "EXCEPT", "EXISTS",
            "FALSE", "FETCH", "FOR", "FOREIGN", "FROM", "FULL", "GRANT", "GROUP", "HAVING", "ILIKE", "IN", "INNER", "INSERT", "INTERSECT", "INTO", "IS",
            "JOIN", "LATERAL", "LEFT", "LIKE", "LIMIT", "MATERIALIZED", "NATURAL", "NOT", "NULL", "ON", "ONLY", "OR", "ORDER", "OUTER", "OVER",
            "PRIMARY", "REFERENCES", "REGEXP", "RETURNING", "REVOKE", "RIGHT", "RLIKE", "SELECT", "SET", "STRAIGHT_JOIN", "TABLE", "THEN", "TO", "TRUE",
            "UNBOUNDED", "UNION", "UNIQUE", "UPDATE", "USING", "VALUES", "WHEN", "WHERE", "WITH", "XOR");
    /** Words after which a table, a column or a value comes. */
    private static final Set<String> BEFORE_NAMES = Set.of("SELECT", "DISTINCT", "ALL", "WHERE", "AND", "OR", "XOR", "ON", "BY", "HAVING", "FROM", "JOIN",
            "STRAIGHT_JOIN", "INTO", "UPDATE", "AS", "SET", "CASE", "WHEN", "THEN", "ELSE", "TABLE", "COLUMN", "BETWEEN", "LIKE", "IN", "ONLY", "USING", "REFERENCES");
    /** Words that are syntax only after one of these, whether or not the dialect's list has them. */
    private static final Map<String, Set<String>> AFTER = Map.ofEntries(
            Map.entry("PRECISION", Set.of("DOUBLE")), Map.entry("VARYING", Set.of("CHARACTER", "CHAR", "BIT")), Map.entry("ZONE", Set.of("TIME")),
            Map.entry("TIME", Set.of("WITH", "WITHOUT")), Map.entry("MATCHED", Set.of("WHEN", "NOT")), Map.entry("KEY", Set.of("PRIMARY", "FOREIGN", "DUPLICATE")),
            Map.entry("CONFLICT", Set.of("ON")), Map.entry("DUPLICATE", Set.of("ON")), Map.entry("SKIP", Set.of("UPDATE", "SHARE")),
            Map.entry("LOCKED", Set.of("SKIP")), Map.entry("NOWAIT", Set.of("UPDATE", "SHARE")), Map.entry("SHARE", Set.of("FOR")), Map.entry("TIES", Set.of("WITH")));
    private static final Set<String> CLAUSES = Set.of("LIMIT", "OFFSET", "FETCH", "RETURNING", "WINDOW");

    private final SqlTokens t;
    private final int from;
    private final boolean definition;
    /** Words this statement uses as a name somewhere, such as an alias {@code first} in {@code first.id}. */
    private final Set<String> names = new HashSet<>();

    SqlWordCase(SqlTokens t, int from, int to) {
        this.t = t;
        this.from = from;
        definition = t.word(from, "CREATE") || t.word(from, "ALTER");
        for (int i = from; i < to; i++) if (t.isNameLike(i) && !RESERVED.contains(t.up(i)) && (qualified(i) || namePosition(i))) names.add(t.up(i));
    }

    boolean isSyntax(int i) {
        if (!t.isNameLike(i) || qualified(i)) return false;
        IElementType type = t.get(i).type();
        if (type == LatticeSqlTokens.FUNCTION || type == LatticeSqlTokens.QUOTED_IDENTIFIER) return false;
        String word = t.up(i);
        if (i > from && AFTER.getOrDefault(word, Set.of()).contains(t.up(i - 1))) return true;
        if (type == LatticeSqlTokens.TYPE) return isType(i);
        if (type == LatticeSqlTokens.IDENTIFIER) {
            return CLAUSES.contains(word) && !namePosition(i) && !names.contains(word)
                    || word.equals("WITHOUT") && t.word(i + 1, "TIME") || word.equals("MERGE") && t.word(i + 1, "INTO");
        }
        if (RESERVED.contains(word)) return !(t.punct(i + 1, '(') && (word.equals("LEFT") || word.equals("RIGHT")));
        return !names.contains(word);
    }

    /** Whether a clause may start with this word, which some dialects also accept as a name. */
    boolean mayStartClause(int i) { return !qualified(i) && (RESERVED.contains(t.up(i)) && !CLAUSES.contains(t.up(i)) || !namePosition(i)); }

    private boolean qualified(int i) { return i > from && t.punct(i - 1, '.') || t.punct(i + 1, '.'); }

    private boolean namePosition(int i) {
        if (i == from) return false;
        String word = t.up(i);
        switch (word) {
            case "PARTITION": if (t.word(i + 1, "BY")) return false; break;
            case "RANGE", "ROWS": if (t.word(i + 1, "BETWEEN") || t.word(i + 1, "UNBOUNDED") || t.word(i + 1, "CURRENT")) return false; break;
            case "IF": if (t.word(i + 1, "NOT") || t.word(i + 1, "EXISTS")) return false; break;
            case "KEY", "INDEX", "IDENTITY": if (definition) return false; break;
            case "CONFLICT", "DUPLICATE": if (t.word(i - 1, "ON")) return false; break;
            default: break;
        }
        if (t.punct(i - 1, ',') || t.punct(i - 1, '(')) return true;
        if (t.get(i - 1).type() == LatticeSqlTokens.OPERATOR) return !(t.operator(i - 1, "*") && !operand(i - 2));
        return t.isNameLike(i - 1) && BEFORE_NAMES.contains(t.up(i - 1));
    }

    /** Whether a value ends here, so that an operator after it is a binary one. */
    boolean operand(int i) {
        if (i < from || t.punct(i, '(') || t.punct(i, ',') || t.punct(i, '[') || t.punct(i, '.')) return false;
        IElementType type = t.get(i).type();
        return type != LatticeSqlTokens.OPERATOR && !(type == LatticeSqlTokens.KEYWORD && RESERVED.contains(t.up(i)) && !Set.of("END", "NULL", "TRUE", "FALSE", "DEFAULT").contains(t.up(i)));
    }

    /** A type name stands after a cast or, in a definition, after what it is the type of; before a literal it is part of it. */
    private boolean isType(int i) {
        if (t.in(i + 1) && (t.get(i + 1).type() == LatticeSqlTokens.STRING || t.up(i).equals("INTERVAL") && !t.isNameLike(i + 1) && operand(i + 1))) return true;
        if (i == from) return false;
        if (t.operator(i - 1, "::")) return true;
        if (t.word(i - 1, "AS")) return inCast(i);
        return definition && t.isNameLike(i - 1) && !BEFORE_NAMES.contains(t.up(i - 1));
    }

    private boolean inCast(int i) {
        int depth = 0;
        for (int at = i - 1; at >= from; at--) {
            if (t.punct(at, ')')) depth++;
            else if (t.punct(at, '(') && depth-- == 0) return t.isNameLike(at - 1) && t.up(at - 1).endsWith("CAST");
        }
        return false;
    }
}
