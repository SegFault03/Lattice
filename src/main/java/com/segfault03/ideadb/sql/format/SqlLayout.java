package com.segfault03.ideadb.sql.format;

import com.intellij.psi.tree.IElementType;
import com.segfault03.ideadb.sql.completion.SqlToken;
import com.segfault03.ideadb.sql.completion.SqlTokens;
import com.segfault03.ideadb.sql.lang.LatticeSqlTokens;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Lays out one statement, the tokens {@code [from, to)} of a script. It writes every token once, in order. */
final class SqlLayout {
    private static final Set<String> STATEMENTS = Set.of("SELECT", "WITH", "INSERT", "UPDATE", "DELETE", "MERGE", "REPLACE", "VALUES");
    private static final Set<String> JOIN_WORDS = Set.of("NATURAL", "INNER", "LEFT", "RIGHT", "FULL", "CROSS", "OUTER");
    private static final Set<String> SET_OPERATIONS = Set.of("UNION", "INTERSECT", "EXCEPT");
    /** Keywords that stand apart from the bracket after them; any other keyword before one is read as a function's name. */
    private static final Set<String> APART = Set.of("IN", "EXISTS", "VALUES", "AS", "ON", "USING", "AND", "OR", "NOT", "WHERE", "HAVING", "SELECT", "DISTINCT",
            "FROM", "JOIN", "OVER", "FILTER", "WITHIN", "KEY", "UNIQUE", "CHECK", "WHEN", "THEN", "ELSE", "CASE", "BY", "SET", "LIKE", "BETWEEN", "UNION", "INTERSECT",
            "EXCEPT", "LATERAL", "INTO", "RETURNING", "LIMIT", "WITH");
    /** Operators with a space on each side; others, such as the % of a format string, are spaced as written. */
    private static final Set<String> SPACED = Set.of("=", "<>", "!=", "<", ">", "<=", ">=", "+", "-", "*", "/", "||", "<=>");
    /** Brackets up to this long are never opened up, wherever they stand on the line. */
    private static final int SMALL = 24;

    private final CharSequence text;
    private final List<SqlToken> tokens;
    private final SqlTokens t;
    private final int from, to;
    private final SqlFormatOptions options;
    private final int step;
    /** How each token is written, by its place in the statement. */
    private final String[] words;
    private final SqlWordCase names;
    /** The bracket that closes or opens the one at a token, -1 at any other token. */
    private final int[] match;
    private final boolean balanced;
    private final StringBuilder out = new StringBuilder();

    SqlLayout(CharSequence text, List<SqlToken> tokens, SqlTokens t, int from, int to, SqlFormatOptions options, String[] words) {
        this.text = text;
        this.tokens = tokens;
        this.t = t;
        this.from = from;
        this.to = to;
        this.options = options;
        this.words = words;
        step = options.indent();
        names = new SqlWordCase(t, from, to);
        match = new int[to - from];
        Arrays.fill(match, -1);
        Deque<Integer> open = new ArrayDeque<>();
        boolean stray = false;
        for (int i = from; i < to; i++) {
            if (t.punct(i, '(')) open.push(i);
            else if (t.punct(i, ')')) {
                if (open.isEmpty()) { stray = true; continue; }
                int start = open.pop();
                match[start - from] = i;
                match[i - from] = start;
            }
        }
        balanced = !stray && open.isEmpty();
        for (int i = from; i < to; i++) {
            String raw = tokens.get(i).text(text);
            words[i - from] = options.keywords() == SqlFormatOptions.KeywordCase.AS_WRITTEN || !names.isSyntax(i) ? raw
                    : options.keywords() == SqlFormatOptions.KeywordCase.UPPER ? raw.toUpperCase(Locale.ROOT) : raw.toLowerCase(Locale.ROOT);
        }
    }

    boolean isBalanced() { return balanced; }

    String format() {
        if (options.layout() == SqlFormatOptions.Layout.CLAUSES) statement();
        else keep();
        return out.toString();
    }

    // ---- statements

    private void statement() {
        if (!broken(from, to) && fits(from, to, 0)) { inline(from, to); return; }
        int query = queryStart();
        if (query == from) { query(from, to, 0); return; }
        if (query > from) {
            expression(from, query, 0);
            newline(0);
            query(query, to, 0);
        } else if (t.word(from, "CREATE") && definesTable()) table();
        else keep();
    }

    /** Where the query of the statement starts: at once, after EXPLAIN, or after the AS of a definition; -1 when it has none. */
    private int queryStart() {
        if (STATEMENTS.contains(t.up(from)) || t.punct(from, '(')) return from;
        boolean explain = t.word(from, "EXPLAIN"), create = t.word(from, "CREATE");
        if (!explain && !create) return -1;
        for (int i = from + 1; i < to; i = after(i)) {
            if (explain ? t.isNameLike(i) && STATEMENTS.contains(t.up(i)) : t.word(i - 1, "AS") && (t.word(i, "SELECT") || t.word(i, "WITH"))) return i;
        }
        return -1;
    }

    private boolean definesTable() {
        for (int i = from + 1; i < Math.min(to, from + 5); i++) if (t.word(i, "TABLE")) return true;
        return false;
    }

    /** One column or constraint per line. */
    private void table() {
        int open = from;
        while (open < to && !t.punct(open, '(')) open++;
        if (open == to) { keep(); return; }
        expression(from, open, 0);
        out.append(" (");
        for (int[] item : split(open + 1, close(open))) { newline(step); expression(item[0], item[1], step); }
        newline(0);
        out.append(")");
        if (close(open) + 1 < to) { out.append(" "); expression(close(open) + 1, to, 0); }
    }

    // ---- queries

    /** The words that name a clause are {@code [head, body)}, what it says is {@code [body, end)}. */
    private record Clause(int head, int body, int end, String name) {}

    private List<Clause> clauses(int start, int end) {
        List<Clause> found = new ArrayList<>();
        int head = start, body = start;
        for (int i = start; i < end; ) {
            int length = head(i, start, end);
            if (length == 0) { i = after(i); continue; }
            if (i > head) found.add(new Clause(head, body, i, body > head ? t.up(body - 1) : ""));
            head = i;
            i = body = i + length;
        }
        found.add(new Clause(head, body, end, body > head ? t.up(body - 1) : ""));
        return found;
    }

    /** How many tokens at {@code i} name a clause of the query that starts at {@code start}, 0 for none. */
    private int head(int i, int start, int end) {
        if (!t.isNameLike(i) || t.get(i).type() == LatticeSqlTokens.QUOTED_IDENTIFIER || !names.mayStartClause(i)) return 0;
        String next = i + 1 < end ? t.up(i + 1) : "", previous = i > start ? t.up(i - 1) : "";
        boolean merge = t.word(start, "MERGE");
        return switch (t.up(i)) {
            case "SELECT" -> next.equals("DISTINCT") || next.equals("ALL") ? 2 : 1;
            case "WITH" -> next.equals("RECURSIVE") ? 2 : i == start || i + 2 < end && t.isNameLike(i + 1) && (t.word(i + 2, "AS") || t.punct(i + 2, '(')) ? 1 : 0;
            case "FROM" -> previous.equals("DISTINCT") ? 0 : 1;
            case "WHERE", "HAVING", "LIMIT", "OFFSET", "RETURNING", "WINDOW", "FETCH" -> 1;
            case "GROUP", "ORDER" -> next.equals("BY") ? 2 : 0;
            case "UNION", "INTERSECT", "EXCEPT" -> next.equals("ALL") || next.equals("DISTINCT") ? 2 : 1;
            case "INSERT", "REPLACE", "MERGE" -> i == start ? into(i, end) : 0;
            case "DELETE" -> i == start ? next.equals("FROM") ? 2 : 1 : 0;
            case "UPDATE" -> i == start ? 1 : 0;
            case "VALUES", "SET" -> merge || previous.equals("=") ? 0 : 1;
            case "USING", "WHEN" -> merge ? 1 : 0;
            case "ON" -> next.equals("CONFLICT") ? 2 : next.equals("DUPLICATE") && i + 3 < end ? 4 : 0;
            case "DO" -> next.equals("UPDATE") && t.word(i + 2, "SET") ? 3 : 0;
            case "FOR" -> next.equals("UPDATE") || next.equals("SHARE") ? 1 : 0;
            case "JOIN", "STRAIGHT_JOIN" -> 1;
            case "NATURAL", "INNER", "LEFT", "RIGHT", "FULL", "CROSS" -> join(i, end);
            default -> 0;
        };
    }

    /** {@code INSERT IGNORE INTO} and its like. */
    private int into(int i, int end) {
        for (int at = i + 1; at < Math.min(end, i + 4) && t.isNameLike(at); at++) if (t.word(at, "INTO")) return at + 1 - i;
        return 1;
    }

    private int join(int i, int end) {
        for (int at = i + 1; at < end && t.isNameLike(at); at++) {
            if (t.word(at, "JOIN")) return at + 1 - i;
            if (!JOIN_WORDS.contains(t.up(at))) return 0;
        }
        return 0;
    }

    private void query(int start, int end, int indent) {
        boolean first = true;
        for (Clause clause : clauses(start, end)) {
            if (!first) newline(indent);
            first = false;
            clause(clause, indent);
        }
    }

    private void clause(Clause c, int indent) {
        inline(c.head, c.body);
        if (c.body == c.end) return;
        if (c.body > c.head) {
            if (!SET_OPERATIONS.contains(t.up(c.head)) && fits(c.body, c.end, column() + 1) && !c.name.equals("WITH") && !c.name.equals("RECURSIVE")) { out.append(" "); inline(c.body, c.end); return; }
            switch (c.name) {
                case "WITH", "RECURSIVE" -> {
                    out.append(" ");
                    items(split(c.body, c.end), indent, false);
                    return;
                }
                case "JOIN", "STRAIGHT_JOIN" -> { out.append(" "); joined(c, indent); return; }
                case "WHERE", "HAVING" -> { out.append(" "); conditions(c.body, c.end, indent, indent + step); return; }
                default -> { }
            }
            if (SET_OPERATIONS.contains(t.up(c.head))) { newline(indent); expression(c.body, c.end, indent); return; }
            List<int[]> items = split(c.body, c.end);
            if (items.size() > 1 || hasComment(c.body, lastCode(c.body, c.end))) { items(items, indent + step, true); return; }
            out.append(" ");
        }
        expression(c.body, c.end, indent);
    }

    /** The table, then its condition on a line of its own. */
    private void joined(Clause c, int indent) {
        int on = c.body;
        while (on < c.end && !t.word(on, "ON") && !t.word(on, "USING")) on = after(on);
        expression(c.body, on, indent);
        if (on == c.end) return;
        newline(indent + step);
        word(on);
        out.append(" ");
        conditions(on + 1, c.end, indent + step, indent + 2 * step);
    }

    private void items(List<int[]> items, int indent, boolean firstOnNewLine) {
        boolean first = !firstOnNewLine;
        for (int[] item : items) {
            if (!first) newline(indent);
            first = false;
            expression(item[0], item[1], indent);
        }
    }

    /** AND and OR lead the lines after the first; the AND of a BETWEEN stays with it. */
    private void conditions(int start, int end, int firstIndent, int indent) {
        int cases = 0;
        boolean between = false, first = true;
        for (int i = start; i <= end; i = i == end ? end + 1 : after(i)) {
            if (i < end) {
                if (t.word(i, "CASE")) cases++;
                if (t.word(i, "END")) cases--;
                if (cases > 0) continue;
                if (t.word(i, "BETWEEN")) between = true;
                boolean and = t.word(i, "AND");
                if (and && between) { between = false; continue; }
                if (!and && !t.word(i, "OR") || i == start) continue;
            }
            if (!first) newline(indent);
            expression(start, i, first ? firstIndent : indent);
            first = false;
            start = i;
        }
    }

    /** One item: on a line when it fits, else opened up at its brackets and CASE. */
    private void expression(int start, int end, int indent) {
        if (start >= end) return;
        if (fits(start, end, column())) { inline(start, end); return; }
        for (int i = start; i < end; i++) {
            if (i > start) {
                if (afterLineComment(i) || comment(i) && breakBefore(i)) newline(indent);
                else out.append(gap(i));
            }
            if (t.word(i, "CASE")) {
                int last = caseEnd(i, end);
                if (last > 0 && !fits(i, last + 1, column())) { cases(i, last, indent); i = last; continue; }
            }
            word(i);
            if (close(i) <= i) continue;
            int close = close(i);
            boolean query = t.word(i + 1, "SELECT") || t.word(i + 1, "WITH");
            if (close == i + 1 || !hasComment(i, close) && !brokenQuery(i, close + 1) && (length(i, close + 1, SMALL) <= SMALL || fits(i, close + 1, column() - 1))) {
                inline(i + 1, close);
            } else {
                List<int[]> items = split(i + 1, close);
                newline(indent + step);
                if (query) query(i + 1, close, indent + step);
                else if (i > start && t.word(i - 1, "OVER")) window(i + 1, close, indent + step);
                else if (items.size() == 1) conditions(i + 1, close, indent + step, indent + step);
                else if (plainValues(items)) values(items, indent + step);
                else items(items, indent + step, false);
                newline(indent);
            }
            out.append(")");
            i = close;
        }
    }

    /** PARTITION BY, ORDER BY and the frame, each on a line. */
    private void window(int start, int end, int indent) {
        int first = start;
        for (int i = start; i <= end; i = i == end ? end + 1 : after(i)) {
            boolean part = i < end && (t.word(i, "ORDER") && t.word(i + 1, "BY") || (t.word(i, "ROWS") || t.word(i, "RANGE")) && names.isSyntax(i));
            if (i < end && !part || i == start) continue;
            if (first > start) newline(indent);
            expression(first, i, indent);
            first = i;
        }
    }

    /** A list of numbers, strings or parameters fills its lines instead of taking one each. */
    private boolean plainValues(List<int[]> items) {
        for (int[] item : items) {
            IElementType type = tokens.get(item[0]).type();
            if (item[1] - item[0] > 2 || type != LatticeSqlTokens.NUMBER && type != LatticeSqlTokens.STRING && type != LatticeSqlTokens.PARAMETER
                    || item[1] - item[0] == 2 && !t.punct(item[1] - 1, ',')) return false;
        }
        return true;
    }

    private void values(List<int[]> items, int indent) {
        boolean first = true;
        for (int[] item : items) {
            if (!first) { if (fits(item[0], item[1], column() + 1)) out.append(" "); else newline(indent); }
            first = false;
            inline(item[0], item[1]);
        }
    }

    /** The END of the CASE at {@code at}, -1 when it has none. */
    private int caseEnd(int at, int end) {
        int depth = 0;
        for (int i = at; i < end; i++) {
            if (t.word(i, "CASE")) depth++;
            if (t.word(i, "END") && --depth == 0) return i;
        }
        return -1;
    }

    private void cases(int at, int end, int indent) {
        word(at);
        int start = at + 1, depth = 0;
        boolean operand = true;
        for (int i = at + 1; i <= end; i = after(i)) {
            if (i < end) {
                if (t.word(i, "CASE")) depth++;
                else if (depth > 0) { if (t.word(i, "END")) depth--; }
                if (depth > 0 || !t.word(i, "WHEN") && !t.word(i, "ELSE")) continue;
            }
            if (start < i) {
                if (operand) out.append(" ");
                expression(start, i, indent + step);
            }
            operand = false;
            newline(i == end ? indent : indent + step);
            start = i;
        }
        word(end);
    }

    // ---- the layout that keeps the writer's lines

    private void keep() {
        // for each open bracket, where its lines go and whether it holds a query, whose clauses go there and the rest a step in
        Deque<int[]> levels = new ArrayDeque<>();
        boolean clausal = STATEMENTS.contains(t.up(from)) || t.word(from, "EXPLAIN") || t.word(from, "CREATE");
        levels.push(new int[] {0, 1, from});
        int line = 0;
        for (int i = from; i < to; i++) {
            int[] level = levels.peek();
            if (i > from) {
                int breaks = breaksBefore(i);
                if (breaks == 0) out.append(gap(i));
                else {
                    if (t.punct(i, ')')) line = levels.size() > 1 ? level[3] : 0;
                    else line = level[0] + (level[1] == 0 || comment(i) || clausal && head(i, level[2], to) > 0 ? 0 : step);
                    out.append("\n".repeat(breaks - 1));
                    newline(line);
                }
            }
            if (t.punct(i, ')') && levels.size() > 1) levels.pop();
            word(i);
            if (t.punct(i, '(')) levels.push(new int[] {line + step, t.word(i + 1, "SELECT") || t.word(i + 1, "WITH") ? 1 : 0, i + 1, line});
        }
    }

    // ---- tokens

    private int close(int i) { return match[i - from]; }
    /** The token after this one, or after the brackets that open here. */
    private int after(int i) { return Math.max(i, close(i)) + 1; }
    private boolean comment(int i) { return LatticeSqlTokens.COMMENTS.contains(tokens.get(i).type()); }
    private boolean afterLineComment(int i) { return tokens.get(i - 1).type() == LatticeSqlTokens.LINE_COMMENT; }
    private boolean breakBefore(int i) { return i > from && breaksBefore(i) > 0; }
    private int breaksBefore(int i) { return (int) text.subSequence(tokens.get(i - 1).end(), tokens.get(i).start()).chars().filter(c -> c == '\n').count(); }
    private boolean hasComment(int start, int end) {
        for (int i = start; i < end; i++) if (comment(i)) return true;
        return false;
    }

    private int lastCode(int start, int end) {
        while (end > start + 1 && comment(end - 1)) end--;
        return end;
    }

    /** Whether something written over these tokens goes over several lines: it does already, or one line is never kept. */
    private boolean broken(int start, int end) {
        if (!options.keepOneLine()) return true;
        for (int i = start + 1; i < end; i++) if (breaksBefore(i) > 0) return true;
        return false;
    }

    private boolean brokenQuery(int start, int end) {
        for (int i = start; i < end; i++) if (close(i) > i && (t.word(i + 1, "SELECT") || t.word(i + 1, "WITH")) && broken(i, close(i))) return true;
        return false;
    }

    private boolean fits(int start, int end, int column) {
        return length(start, end, options.width() - column) <= options.width() - column && !hasComment(start, end) && !brokenQuery(start, end);
    }

    /** The length on one line, counted no further than just past {@code limit}. */
    private int length(int start, int end, int limit) {
        int length = 0;
        for (int i = start; i < end && length <= limit; i++) length += (i > start ? gap(i).length() : 0) + words[i - from].length();
        return length;
    }

    /** The items between the commas of this level, each with its comma and the comment that trails it. */
    private List<int[]> split(int start, int end) {
        List<int[]> items = new ArrayList<>();
        int first = start;
        for (int i = start; i < end; i = after(i)) {
            if (!t.punct(i, ',')) continue;
            while (i + 1 < end && comment(i + 1) && !breakBefore(i + 1)) i++;
            items.add(new int[] {first, i + 1});
            first = i + 1;
        }
        if (first < end) items.add(new int[] {first, end});
        return items;
    }

    private int column() { return out.length() - 1 - out.lastIndexOf("\n"); }
    private void word(int i) { out.append(words[i - from]); }

    private void newline(int indent) {
        while (!out.isEmpty() && out.charAt(out.length() - 1) == ' ') out.setLength(out.length() - 1);
        out.append("\n").append(" ".repeat(indent));
    }

    private void inline(int start, int end) {
        for (int i = start; i < end; i++) {
            if (i > start) out.append(gap(i));
            word(i);
        }
    }

    /** The space before a token on the same line. Where the meaning of a space is not certain, it stays as written. */
    private String gap(int i) {
        SqlToken before = tokens.get(i - 1), token = tokens.get(i);
        String written = before.end() < token.start() ? " " : "";
        IElementType left = before.type(), right = token.type();
        if (comment(i)) return " ";
        if (t.punct(i, ',') || t.punct(i, ')') || t.punct(i, ']') || t.punct(i, '.') || t.punct(i - 1, '(') || t.punct(i - 1, '[') || t.punct(i - 1, '.')) return "";
        if (comment(i - 1)) return " ";
        if (t.operator(i, "::") || t.operator(i - 1, "::")) return "";
        if (t.punct(i, '(')) {
            if (left == LatticeSqlTokens.FUNCTION || left == LatticeSqlTokens.TYPE) return "";
            if (left == LatticeSqlTokens.OPERATOR || left == LatticeSqlTokens.PUNCTUATION) return operatorGap(i, written);
            return t.isNameLike(i - 1) && APART.contains(t.up(i - 1)) && names.isSyntax(i - 1) ? " " : written;
        }
        return operatorGap(i, written);
    }

    private String operatorGap(int i, String written) {
        IElementType left = tokens.get(i - 1).type(), right = tokens.get(i).type();
        if (t.punct(i - 1, ',')) return " ";
        if (left == LatticeSqlTokens.PUNCTUATION && !t.punct(i - 1, ')') && !t.punct(i - 1, ']') || right == LatticeSqlTokens.PUNCTUATION && !t.punct(i, '(')) return written;
        if (left == LatticeSqlTokens.PARAMETER && right == LatticeSqlTokens.PARAMETER) return written;
        if (left == LatticeSqlTokens.OPERATOR) {
            String operator = t.up(i - 1);
            boolean sign = (operator.equals("-") || operator.equals("+")) && !names.operand(i - 2);
            return sign && right != LatticeSqlTokens.OPERATOR ? "" : SPACED.contains(operator) ? " " : written;
        }
        return right == LatticeSqlTokens.OPERATOR && !SPACED.contains(t.up(i)) ? written : " ";
    }
}
