package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.RowDefaults;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Text forms of a grid selection (Copy, Copy As) and the reverse for Paste. In TSV and CSV, NULL is an empty field and
 * the empty string is {@code ""}, as CSV export writes them; Markdown and SQL write NULL and JSON writes null. A new row's DEFAULT is the DEFAULT
 * keyword in SQL and the grid's "(Default)" text elsewhere.
 */
public final class GridClipboard {
    public enum Format {
        TSV("TSV"), CSV("CSV"), MARKDOWN("Markdown Table"), JSON("JSON"), SQL_INSERT("SQL INSERT"), SQL_UPDATE("SQL UPDATE");

        private final String label;
        Format(String label) { this.label = label; }
        public String label() { return label; }
        /** Column names are optional in the text formats; SQL always names its columns. */
        public boolean optionalHeader() { return this != SQL_INSERT && this != SQL_UPDATE; }
    }

    /** How SQL names the table and columns and writes values, for the connection's database. */
    public interface Sql {
        String table();
        String identifier(String name);
        String literal(Object value, String type);
    }

    /**
     * Selected cells as a rectangle: column names and types in view order, one list of values per row ({@code null} is
     * SQL NULL), and for SQL UPDATE each row's loaded primary key.
     */
    public record Block(List<String> columns, List<String> types, List<List<Object>> rows,
                        List<Map<String, Object>> keys, Map<String, String> keyTypes) {
        public Block(List<String> columns, List<String> types, List<List<Object>> rows) { this(columns, types, rows, List.of(), Map.of()); }
    }

    private static final HexFormat HEX = HexFormat.of();

    private GridClipboard() {}

    /** @throws IllegalArgumentException when SQL UPDATE has no key for a row or nothing to set */
    public static String format(Format format, Block block, boolean header, Sql sql) {
        return switch (format) {
            case TSV -> delimited(block, header, '\t');
            case CSV -> delimited(block, header, ',');
            case MARKDOWN -> markdown(block, header);
            case JSON -> json(block, header);
            case SQL_INSERT -> inserts(block, sql);
            case SQL_UPDATE -> updates(block, sql);
        };
    }

    private static String delimited(Block block, boolean header, char separator) {
        StringBuilder out = new StringBuilder();
        if (header) line(out, new ArrayList<>(block.columns()), separator);
        for (List<Object> row : block.rows()) line(out, row.stream().map(value -> value == null ? null : text(value)).toList(), separator);
        return out.toString();
    }

    private static void line(StringBuilder out, List<?> fields, char separator) {
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) out.append(separator);
            if (fields.get(i) == null) continue;
            String field = String.valueOf(fields.get(i));
            // Spreadsheets quote a field only when it holds the separator, a quote or a line break; "" keeps an empty string.
            boolean quote = field.isEmpty() || field.indexOf(separator) >= 0 || field.indexOf('"') >= 0 || field.indexOf('\n') >= 0 || field.indexOf('\r') >= 0;
            out.append(quote ? '"' + field.replace("\"", "\"\"") + '"' : field);
        }
        out.append('\n');
    }

    private static String markdown(Block block, boolean header) {
        List<List<String>> cells = new ArrayList<>();
        List<String> names = block.columns().stream().map(GridClipboard::markdownCell).toList();
        for (List<Object> row : block.rows()) cells.add(row.stream().map(value -> markdownCell(value == null ? "NULL" : text(value))).toList());
        int[] widths = new int[names.size()];
        for (int c = 0; c < widths.length; c++) {
            widths[c] = Math.max(3, header ? names.get(c).length() : 0);
            for (List<String> row : cells) widths[c] = Math.max(widths[c], row.get(c).length());
        }
        StringBuilder out = new StringBuilder();
        // Markdown needs a header row; without column names it is left blank.
        markdownRow(out, header ? names : names.stream().map(name -> "").toList(), widths);
        StringBuilder rule = new StringBuilder("|");
        for (int width : widths) rule.append('-').append("-".repeat(width)).append("-|");
        out.append(rule).append('\n');
        for (List<String> row : cells) markdownRow(out, row, widths);
        return out.toString();
    }

    private static void markdownRow(StringBuilder out, List<String> row, int[] widths) {
        out.append('|');
        for (int c = 0; c < widths.length; c++) out.append(' ').append(row.get(c)).append(" ".repeat(widths[c] - row.get(c).length())).append(" |");
        out.append('\n');
    }

    private static String markdownCell(String text) {
        return text.replace("\\", "\\\\").replace("|", "\\|").replace("\r\n", "<br>").replace("\n", "<br>").replace("\r", "<br>");
    }

    private static String json(Block block, boolean header) {
        if (header && new java.util.HashSet<>(block.columns()).size() != block.columns().size())
            throw new IllegalArgumentException("JSON objects need unique column names; copy without column names for arrays");
        StringBuilder out = new StringBuilder("[");
        for (int r = 0; r < block.rows().size(); r++) {
            List<Object> row = block.rows().get(r);
            out.append(r == 0 ? "\n  " : ",\n  ").append(header ? '{' : '[');
            for (int c = 0; c < row.size(); c++) {
                if (c > 0) out.append(", ");
                if (header) out.append(jsonString(block.columns().get(c))).append(": ");
                out.append(jsonValue(row.get(c)));
            }
            out.append(header ? '}' : ']');
        }
        return out.append(block.rows().isEmpty() ? "]\n" : "\n]\n").toString();
    }

    private static String jsonValue(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean) return value.toString();
        if (value instanceof BigDecimal decimal) return decimal.toPlainString();
        if (value instanceof Number number && !(value instanceof Double d && !Double.isFinite(d)) && !(value instanceof Float f && !Float.isFinite(f)))
            return number.toString();
        return jsonString(text(value));
    }

    private static String jsonString(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (char ch : text.toCharArray()) {
            switch (ch) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> { if (ch < 0x20) out.append(String.format("\\u%04x", (int) ch)); else out.append(ch); }
            }
        }
        return out.append('"').toString();
    }

    private static String inserts(Block block, Sql sql) {
        String columns = String.join(", ", block.columns().stream().map(sql::identifier).toList());
        StringBuilder out = new StringBuilder();
        for (List<Object> row : block.rows()) {
            out.append("INSERT INTO ").append(sql.table()).append(" (").append(columns).append(") VALUES (");
            for (int c = 0; c < row.size(); c++) out.append(c > 0 ? ", " : "").append(sqlValue(sql, row.get(c), block.types().get(c)));
            out.append(");\n");
        }
        return out.toString();
    }

    /** One UPDATE per row: the selected columns other than the key, matched on the row's loaded key. */
    private static String updates(Block block, Sql sql) {
        if (block.keys().size() != block.rows().size()) throw new IllegalArgumentException("SQL UPDATE needs a primary key for every row");
        List<Integer> set = new ArrayList<>();
        for (int c = 0; c < block.columns().size(); c++) if (!block.keyTypes().containsKey(block.columns().get(c))) set.add(c);
        if (set.isEmpty()) throw new IllegalArgumentException("Select a column other than the primary key to copy as SQL UPDATE");
        StringBuilder out = new StringBuilder();
        for (int r = 0; r < block.rows().size(); r++) {
            List<Object> row = block.rows().get(r);
            out.append("UPDATE ").append(sql.table()).append(" SET ");
            for (int i = 0; i < set.size(); i++) {
                int c = set.get(i);
                out.append(i > 0 ? ", " : "").append(sql.identifier(block.columns().get(c))).append(" = ").append(sqlValue(sql, row.get(c), block.types().get(c)));
            }
            out.append(" WHERE ");
            int i = 0;
            for (Map.Entry<String, Object> key : block.keys().get(r).entrySet()) {
                out.append(i++ > 0 ? " AND " : "").append(sql.identifier(key.getKey()));
                out.append(key.getValue() == null ? " IS NULL" : " = " + sql.literal(key.getValue(), block.keyTypes().get(key.getKey())));
            }
            out.append(";\n");
        }
        return out.toString();
    }

    private static String sqlValue(Sql sql, Object value, String type) {
        if (value == null) return "NULL";
        if (value == RowDefaults.Value.USE_DEFAULT) return "DEFAULT";
        return sql.literal(value, type);
    }

    /** The grid's text for a non-NULL value. */
    private static String text(Object value) {
        if (value == RowDefaults.Value.USE_DEFAULT) return "(Default)";
        if (value instanceof byte[] bytes) return "0x" + HEX.formatHex(bytes);
        if (value instanceof BigDecimal decimal) return decimal.toPlainString();
        return String.valueOf(value);
    }

    /**
     * Clipboard text as rows of fields; an unquoted empty field is {@code null} (NULL where the column allows it) and a
     * quoted one the empty string. Tab-separated text (with spreadsheet quoting) is a table; so are two or more
     * lines that read as CSV with the same number of fields (more than one). Anything else is one field per line, and
     * one line is a single value. A trailing line break does not add a row.
     */
    public static List<List<String>> parse(String text) {
        if (text == null || text.isEmpty()) return List.of();
        String body = text.endsWith("\r\n") ? text.substring(0, text.length() - 2) : text.endsWith("\n") || text.endsWith("\r") ? text.substring(0, text.length() - 1) : text;
        if (body.indexOf('\t') >= 0) return split(body, '\t');
        List<List<String>> csv = split(body, ',');
        if (csv.size() > 1 && csv.getFirst().size() > 1 && csv.stream().allMatch(row -> row.size() == csv.getFirst().size())) return csv;
        return body.lines().map(line -> List.of(line)).toList();
    }

    private static void add(List<String> row, StringBuilder field, boolean quotedField) {
        row.add(field.isEmpty() && !quotedField ? null : field.toString());
        field.setLength(0);
    }

    private static List<List<String>> split(String body, char separator) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false, atStart = true, wasQuoted = false;
        for (int i = 0; i < body.length(); i++) {
            char ch = body.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < body.length() && body.charAt(i + 1) == '"') { field.append('"'); i++; }
                else if (ch == '"') quoted = false;
                else field.append(ch);
            } else if (ch == '"' && atStart) {
                quoted = wasQuoted = true;
                atStart = false;
            } else if (ch == separator) {
                add(row, field, wasQuoted); atStart = true; wasQuoted = false;
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < body.length() && body.charAt(i + 1) == '\n') i++;
                add(row, field, wasQuoted); atStart = true; wasQuoted = false;
                rows.add(row); row = new ArrayList<>();
            } else {
                field.append(ch);
                atStart = false;
            }
        }
        add(row, field, wasQuoted);
        rows.add(row);
        return rows;
    }
}
