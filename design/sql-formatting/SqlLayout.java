import com.intellij.psi.tree.IElementType;
import com.segfault03.ideadb.sql.completion.SqlToken;
import com.segfault03.ideadb.sql.completion.SqlTokenizer;
import com.segfault03.ideadb.sql.completion.SqlTokens;
import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;
import com.segfault03.ideadb.sql.lang.LatticeSqlTokens;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Prototype formatter for the concept frames: the three layouts over the production lexer. Whitespace and keyword case only. */
final class SqlLayout {
    enum Style { CLAUSES, RIVER, KEEP }
    enum Case { AS_WRITTEN, UPPER, LOWER }

    private static final Set<String> CONTINUES = Set.of("JOIN", "OUTER");
    private final CharSequence text;
    private final SqlDialectProfile profile;
    private final Style style;
    private final Case words;
    private final int step, width;
    private final List<SqlToken> tokens;
    private final SqlTokens t;
    private final int[] match;
    private StringBuilder out = new StringBuilder();

    private SqlLayout(CharSequence text, SqlDialectProfile profile, Style style, Case words, int step, int width) {
        this.text = text; this.profile = profile; this.style = style; this.words = words; this.step = step; this.width = width;
        tokens = SqlTokenizer.tokenize(text, profile);
        t = new SqlTokens(tokens, text);
        match = new int[tokens.size()];
        var open = new ArrayDequeInt();
        for (int i = 0; i < match.length; i++) {
            match[i] = -1;
            if (t.punct(i, '(')) open.push(i);
            else if (t.punct(i, ')') && !open.isEmpty()) { int from = open.pop(); match[from] = i; match[i] = from; }
        }
    }

    private static final class ArrayDequeInt extends java.util.ArrayDeque<Integer> {}

    static String format(CharSequence text, SqlDialectProfile profile, Style style, Case words, int step, int width) {
        SqlLayout layout = new SqlLayout(text, profile, style, words, step, width);
        String result = layout.script();
        if (!layout.same(result)) throw new IllegalStateException("The layout changed the SQL:\n" + result);
        return result;
    }

    /** The guard the real one keeps: nothing but whitespace and keyword case may differ. */
    private boolean same(String result) {
        return bare(text).equals(bare(result));
    }
    private static String bare(CharSequence sql) { return sql.toString().replaceAll("\\s+", "").toLowerCase(Locale.ROOT); }

    // ---- script and statements

    private String script() {
        int from = 0;
        while (from < tokens.size()) {
            int end = from;
            while (end < tokens.size() && !t.punct(end, ';')) end++;
            int start = from;
            if (from > 0) { out.append("\n"); if (blankBefore(from)) out.append("\n"); }
            while (start < end && comment(start)) {
                out.append(word(start)).append("\n");
                start++;
            }
            if (start < end) {
                if (style == Style.KEEP) keep(start, end);
                else statement(start, end);
            }
            if (end < tokens.size()) out.append(";");
            from = end + 1;
        }
        return out.toString();
    }

    private void statement(int from, int to) {
        if (!broken(from, to) && fits(from, to, 0)) { out.append(inline(from, to)); return; }
        int query = from;
        while (query < to && !t.keywordIn(query, Set.of("SELECT", "WITH", "INSERT", "UPDATE", "DELETE", "MERGE", "REPLACE", "VALUES"))) {
            if (match[query] > query) query = match[query];
            query++;
        }
        if (t.up(from).equals("CREATE") && query >= to) { create(from, to); return; }
        if (query >= to) { keep(from, to); return; }
        if (query > from) { out.append(inline(from, query)); newline(0); }
        query(query, to, 0);
    }

    private void create(int from, int to) {
        int open = from;
        while (open < to && match[open] <= open) open++;
        if (open >= to) { keep(from, to); return; }
        out.append(inline(from, open)).append(" (");
        for (int[] item : split(open + 1, match[open])) { newline(step); expression(item[0], item[1], step); }
        newline(0);
        out.append(")");
        if (match[open] + 1 < to) out.append(" ").append(inline(match[open] + 1, to));
    }

    // ---- queries

    private record Clause(int head, int body, int end, String name) {}

    private List<Clause> clauses(int from, int to) {
        List<Clause> found = new ArrayList<>();
        int head = -1, body = -1; String name = "";
        for (int i = from; i < to; ) {
            int length = head(i, from, to);
            if (length > 0 || head < 0) {
                if (head >= 0) found.add(new Clause(head, body, i, name));
                head = i; body = i + length; name = t.up(length > 0 ? body - 1 : i);
                if (length > 0) { i = body; continue; }
            }
            i = match[i] > i ? match[i] + 1 : i + 1;
        }
        if (head >= 0) found.add(new Clause(head, body, to, name));
        return found;
    }

    /** How many tokens at {@code i} name a clause, 0 for none. */
    private int head(int i, int from, int to) {
        if (!t.isNameLike(i)) return 0;
        String next = i + 1 < to ? t.up(i + 1) : "", previous = i > from ? t.up(i - 1) : "";
        switch (t.up(i)) {
            case "SELECT": return next.equals("DISTINCT") || next.equals("ALL") ? 2 : 1;
            case "WITH": return i == from ? next.equals("RECURSIVE") ? 2 : 1 : 0;
            case "FROM": return previous.equals("DISTINCT") ? 0 : 1;
            case "WHERE", "HAVING", "LIMIT", "OFFSET", "RETURNING", "WINDOW", "FETCH": return 1;
            case "GROUP", "ORDER": return next.equals("BY") ? 2 : 0;
            case "UNION", "INTERSECT", "EXCEPT": return next.equals("ALL") || next.equals("DISTINCT") ? 2 : 1;
            case "INSERT", "REPLACE", "MERGE": return next.equals("INTO") ? 2 : 0;
            case "DELETE": return next.equals("FROM") ? 2 : 0;
            case "UPDATE": return i == from ? 1 : 0;
            case "VALUES": return previous.equals("=") || previous.equals(",") ? 0 : 1;
            case "SET": return 1;
            case "ON": return next.equals("CONFLICT") ? 2 : next.equals("DUPLICATE") ? 4 : 0;
            case "JOIN": return 1;
            case "NATURAL", "INNER", "LEFT", "RIGHT", "FULL", "CROSS": {
                int at = i + 1;
                while (at < to && (CONTINUES.contains(t.up(at)) || t.up(at).equals("LEFT") || t.up(at).equals("INNER"))) if (t.up(at++).equals("JOIN")) return at - i;
                return 0;
            }
            default: return 0;
        }
    }

    private void query(int from, int to, int indent) {
        boolean first = true;
        for (Clause clause : clauses(from, to)) {
            if (!first) newline(indent);
            first = false;
            if (style == Style.RIVER) river(clause, indent);
            else block(clause, indent);
        }
    }

    private void block(Clause c, int indent) {
        out.append(inline(c.head, c.body));
        if (c.body >= c.end) return;
        if (c.name.equals("JOIN")) { join(c, indent); return; }
        if (c.name.equals("WITH") || c.name.equals("RECURSIVE")) {
            boolean first = true;
            for (int[] item : split(c.body, c.end)) {
                if (first) out.append(" "); else newline(indent);
                first = false;
                expression(item[0], item[1], indent);
            }
            return;
        }
        if (fits(c.body, c.end, column() + 1)) { out.append(" ").append(inline(c.body, c.end)); return; }
        if (c.name.equals("WHERE") || c.name.equals("HAVING")) { out.append(" "); conditions(c.body, c.end, indent + step, false); return; }
        List<int[]> items = split(c.body, c.end);
        if (items.size() == 1 && !hasComment(c.body, c.end)) { out.append(" "); expression(c.body, c.end, indent); return; }
        for (int[] item : items) { newline(indent + step); expression(item[0], item[1], indent + step); }
    }

    private void join(Clause c, int indent) {
        out.append(" ");
        if (fits(c.body, c.end, column())) { out.append(inline(c.body, c.end)); return; }
        int on = c.body;
        while (on < c.end && !t.word(on, "ON") && !t.word(on, "USING")) on = match[on] > on ? match[on] + 1 : on + 1;
        expression(c.body, on, indent);
        if (on >= c.end) return;
        int at = style == Style.RIVER ? indent : indent + step;
        newline(at);
        out.append(word(on)).append(" ");
        conditions(on + 1, c.end, style == Style.RIVER ? at : at + step, false);
    }

    private void river(Clause c, int indent) {
        boolean joins = c.name.equals("JOIN");
        int edge = indent + 6;
        if (joins) {
            out.append(" ".repeat(7)).append(inline(c.head, c.body));
            join(c, edge + 1);
            return;
        }
        String head = inline(c.head, c.body);
        int firstWord = head.indexOf(' ') < 0 ? head.length() : head.indexOf(' ');
        out.append(" ".repeat(Math.max(0, 6 - firstWord))).append(head);
        if (c.body >= c.end) return;
        out.append(" ");
        if (fits(c.body, c.end, column())) { out.append(inline(c.body, c.end)); return; }
        if (c.name.equals("WHERE") || c.name.equals("HAVING")) { conditions(c.body, c.end, edge, true); return; }
        boolean first = true;
        int at = c.name.equals("WITH") ? edge + 1 : column();
        for (int[] item : split(c.body, c.end)) {
            if (!first) newline(at);
            first = false;
            expression(item[0], item[1], at);
        }
    }

    /** AND and OR lead the lines after the first; in a river they end at its edge. */
    private void conditions(int from, int to, int indent, boolean toEdge) {
        int start = from; boolean between = false; int cases = 0; boolean first = true;
        for (int i = from; i <= to; i++) {
            boolean end = i == to;
            if (!end) {
                if (t.word(i, "CASE")) cases++;
                if (t.word(i, "END")) cases--;
                if (t.word(i, "BETWEEN")) between = true;
                boolean and = t.word(i, "AND"), or = t.word(i, "OR");
                if (and && between) { between = false; continue; }
                if (!and && !or || cases > 0 || i == from) { if (match[i] > i) i = match[i]; continue; }
            }
            if (!first) {
                int lead = tokens.get(start).end() - tokens.get(start).start();
                newline(toEdge ? Math.max(0, indent - lead) : indent);
            }
            first = false;
            expression(start, i, toEdge ? indent + 1 : indent);
            start = i;
        }
    }

    /** One item: on a line when it fits, else opened up at its brackets and CASE. */
    private void expression(int from, int to, int indent) {
        if (from >= to) return;
        if (!hasComment(from, to) && fits(from, to, column()) && !brokenQueryInside(from, to)) { out.append(inline(from, to)); return; }
        for (int i = from; i < to; i++) {
            if (comment(i) && ownLine(i) && i > from) newline(indent);
            else if (i > from && afterLineComment(i)) newline(indent);
            else if (i > from) out.append(gap(i));
            if (t.word(i, "CASE") && !fitsCase(i, to)) { i = cases(i, to, indent); continue; }
            out.append(word(i));
            if (match[i] <= i) continue;
            int close = match[i];
            boolean query = t.word(i + 1, "SELECT") || t.word(i + 1, "WITH");
            if (!hasComment(i, close) && fits(i, close + 1, column() - 1) && !(query && broken(i, close))) {
                out.append(inline(i + 1, close));
            } else if (query && style == Style.RIVER) {
                query(i + 1, close, column());
            } else {
                newline(indent + step);
                if (query) query(i + 1, close, indent + step);
                else if (split(i + 1, close).size() > 1) {
                    boolean first = true;
                    for (int[] item : split(i + 1, close)) { if (!first) newline(indent + step); first = false; expression(item[0], item[1], indent + step); }
                } else conditions(i + 1, close, indent + step, false);
                newline(indent);
            }
            out.append(")");
            i = close;
        }
    }

    private boolean fitsCase(int at, int to) { int end = caseEnd(at, to); return fits(at, end + 1, column()); }
    private int caseEnd(int at, int to) {
        int depth = 0;
        for (int i = at; i < to; i++) { if (t.word(i, "CASE")) depth++; if (t.word(i, "END") && --depth == 0) return i; }
        return to - 1;
    }
    private int cases(int at, int to, int indent) {
        int end = caseEnd(at, to), base = style == Style.RIVER ? column() : indent;
        out.append(word(at));
        int start = at + 1, depth = 0;
        boolean operand = true;
        for (int i = at + 1; i <= end; i++) {
            if (t.word(i, "CASE")) depth++;
            if (depth > 0) { if (t.word(i, "END")) depth--; continue; }
            if (t.word(i, "WHEN") || t.word(i, "ELSE") || i == end) {
                if (start < i) { if (operand) out.append(" "); out.append(inline(start, i)); }
                operand = false;
                newline(i == end ? base : base + step);
                start = i;
            }
        }
        out.append(word(end));
        return end;
    }

    // ---- the layout that keeps the writer's lines

    private void keep(int from, int to) {
        var indents = new java.util.ArrayDeque<int[]>();
        indents.push(new int[] {0, 1});
        int line = 0;
        for (int i = from; i < to; i++) {
            boolean breaks = i > from && newlineBefore(i);
            if (breaks) {
                int[] group = indents.peek();
                boolean close = t.punct(i, ')');
                line = close ? Math.max(0, group[0] - step) : group[0] + (group[1] == 1 && head(i, from, to) == 0 && !comment(i) ? step : 0);
                newline(line);
            } else if (i > from) out.append(gap(i));
            if (t.punct(i, ')') && indents.size() > 1) indents.pop();
            out.append(word(i));
            if (t.punct(i, '(')) indents.push(new int[] {line + step, t.word(i + 1, "SELECT") || t.word(i + 1, "WITH") ? 1 : 0});
        }
    }

    // ---- tokens

    private boolean comment(int i) { return i < tokens.size() && LatticeSqlTokens.COMMENTS.contains(tokens.get(i).type()); }
    private boolean afterLineComment(int i) { return i > 0 && tokens.get(i - 1).type() == LatticeSqlTokens.LINE_COMMENT; }
    private boolean newlineBefore(int i) { return i > 0 && text.subSequence(tokens.get(i - 1).end(), tokens.get(i).start()).toString().indexOf('\n') >= 0; }
    private boolean blankBefore(int i) { return text.subSequence(tokens.get(i - 1).end(), tokens.get(i).start()).chars().filter(c -> c == '\n').count() > 1; }
    private boolean ownLine(int i) { return newlineBefore(i); }
    private boolean broken(int from, int to) { return text.subSequence(tokens.get(from).start(), tokens.get(to - 1).end()).toString().indexOf('\n') >= 0; }
    private boolean hasComment(int from, int to) { for (int i = from; i < to; i++) if (comment(i)) return true; return false; }
    private boolean brokenQueryInside(int from, int to) {
        for (int i = from; i < to; i++) if (match[i] > i && t.word(i + 1, "SELECT") && broken(i, match[i])) return true;
        return false;
    }
    private int column() { return out.length() - 1 - out.lastIndexOf("\n"); }
    private void newline(int indent) {
        while (!out.isEmpty() && out.charAt(out.length() - 1) == ' ') out.setLength(out.length() - 1);
        out.append("\n").append(" ".repeat(indent));
    }
    private boolean fits(int from, int to, int column) { return !hasComment(from, to) && !brokenQueryInside(from, to) && column + inline(from, to).length() <= width; }

    /** Items between the commas of this level, each with its comma and a comment that trails it on the same line. */
    private List<int[]> split(int from, int to) {
        List<int[]> items = new ArrayList<>();
        int start = from;
        for (int i = from; i < to; i++) {
            if (match[i] > i) { i = match[i]; continue; }
            if (!t.punct(i, ',')) continue;
            int end = i + 1;
            while (end < to && comment(end) && !newlineBefore(end)) end++;
            items.add(new int[] {start, end});
            start = end; i = end - 1;
        }
        if (start < to) items.add(new int[] {start, to});
        return items;
    }

    private String inline(int from, int to) {
        StringBuilder line = new StringBuilder();
        for (int i = from; i < to; i++) { if (i > from) line.append(gap(i)); line.append(word(i)); }
        return line.toString();
    }

    private String word(int i) {
        String raw = tokens.get(i).text(text);
        IElementType type = tokens.get(i).type();
        if (type != LatticeSqlTokens.KEYWORD && type != LatticeSqlTokens.TYPE && type != LatticeSqlTokens.FUNCTION || words == Case.AS_WRITTEN) return raw;
        if (type == LatticeSqlTokens.FUNCTION) return raw;
        return words == Case.UPPER ? raw.toUpperCase(Locale.ROOT) : raw.toLowerCase(Locale.ROOT);
    }

    private String gap(int i) {
        SqlToken before = tokens.get(i - 1), token = tokens.get(i);
        boolean written = before.end() < token.start();
        IElementType left = before.type(), right = token.type();
        if (comment(i) || comment(i - 1)) return " ";
        if (t.punct(i, ',') || t.punct(i, ')') || t.punct(i, ']') || t.punct(i, '.') || t.punct(i - 1, '(') || t.punct(i - 1, '[') || t.punct(i - 1, '.')) return "";
        if (t.operator(i, "::") || t.operator(i - 1, "::")) return "";
        if (t.punct(i, '(')) {
            if (left == LatticeSqlTokens.FUNCTION || left == LatticeSqlTokens.TYPE) return "";
            return left == LatticeSqlTokens.IDENTIFIER || left == LatticeSqlTokens.QUOTED_IDENTIFIER ? written ? " " : "" : " ";
        }
        if (t.punct(i, '[')) return left == LatticeSqlTokens.OPERATOR || t.punct(i - 1, ',') ? " " : "";
        if (left == LatticeSqlTokens.PUNCTUATION && !t.punct(i - 1, ',') && !t.punct(i - 1, ')') && !t.punct(i - 1, ']')) return written ? " " : "";
        if (right == LatticeSqlTokens.PUNCTUATION) return written ? " " : "";
        if (t.operator(i - 1, "-") || t.operator(i - 1, "+")) {
            boolean sign = i < 2 || t.punct(i - 2, '(') || t.punct(i - 2, ',') || tokens.get(i - 2).type() == LatticeSqlTokens.OPERATOR || tokens.get(i - 2).type() == LatticeSqlTokens.KEYWORD;
            if (sign) return "";
        }
        return " ";
    }

    public static void main(String[] args) throws Exception {
        String sql = java.nio.file.Files.readString(java.nio.file.Path.of(args[0]));
        for (Style style : Style.values()) {
            System.out.println("===== " + style);
            String once = format(sql, com.segfault03.ideadb.sql.dialect.SqlDialects.POSTGRESQL, style, style == Style.KEEP ? Case.AS_WRITTEN : Case.UPPER, 4, 80);
            System.out.println(once);
            String twice = format(once, com.segfault03.ideadb.sql.dialect.SqlDialects.POSTGRESQL, style, style == Style.KEEP ? Case.AS_WRITTEN : Case.UPPER, 4, 80);
            if (!once.equals(twice)) System.out.println("NOT STABLE\n" + twice);
        }
    }
}
