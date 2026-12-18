package com.segfault03.ideadb.ui;

import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.model.TruncatedValue;

/** Text-only presentations for values in the cell details view. */
final class CellValuePresentation {
    private static final java.util.HexFormat HEX = java.util.HexFormat.of().withUpperCase();
    private static final int GRID_BINARY_CHARS = 64;
    private CellValuePresentation() {}

    static String raw(Object value) {
        if (value == null) return "NULL";
        if (value == RowDefaults.Value.USE_DEFAULT) return "(Default)";
        if (value instanceof byte[] bytes) {
            return "0x" + HEX.formatHex(bytes);
        }
        if (value instanceof TruncatedValue cut) return raw(cut.preview());
        return String.valueOf(value);
    }

    /** Grid form of an oversized LOB: the abbreviated preview followed by the truncation notice. */
    static String abbreviated(TruncatedValue cut) {
        return (cut.preview() instanceof byte[] bytes ? hexAbbreviation(bytes) : (String) cut.preview()) + cut.suffix();
    }

    /** Grid form of a binary value: its format and size when the bytes name one ("PNG · 5.5 KB"), else hex truncated to {@link #GRID_BINARY_CHARS} characters plus an ellipsis. */
    static String abbreviated(byte[] bytes) {
        String format = binaryFormat(bytes);
        return format == null ? hexAbbreviation(bytes) : format + " · " + size(bytes.length);
    }

    private static String hexAbbreviation(byte[] bytes) {
        int keep = (GRID_BINARY_CHARS - 2) / 2;
        if (bytes.length <= keep) return "0x" + HEX.formatHex(bytes);
        return "0x" + HEX.formatHex(bytes, 0, keep) + "…";
    }

    /** Editing a SQL sentinel begins with empty text; Apply can then stage an actual empty string. */
    static String editable(Object value) {
        return value == null || value == RowDefaults.Value.USE_DEFAULT ? "" : raw(value);
    }

    static boolean isStructured(Object value) {
        if (!(value instanceof String text)) return false;
        String trimmed = text.trim();
        if (trimmed.length() > 1_000_000 || !(trimmed.startsWith("{") || trimmed.startsWith("["))) return false;
        try {
            JsonFormatter formatter = new JsonFormatter(trimmed);
            formatter.value(0); formatter.space();
            return formatter.done();
        } catch (IllegalArgumentException ignored) { return false; }
    }

    static String formatted(Object value) {
        String raw = raw(value);
        String trimmed = raw.trim();
        if (!(trimmed.startsWith("{") || trimmed.startsWith("["))) return raw;
        if (trimmed.length() > 1_000_000) return raw;
        try {
            JsonFormatter formatter = new JsonFormatter(trimmed);
            String result = formatter.value(0);
            formatter.space();
            return formatter.done() ? result : raw;
        }
        catch (IllegalArgumentException ignored) { return raw; }
    }

    /** One way to show a value in the Cell tab. */
    enum View {
        JSON("JSON"), TEXT("Text"), IMAGE("Image"), HEX("Hex");
        final String label;
        View(String label) { this.label = label; }
    }

    /** The view a value opens in and the one beside it, chosen from its content; null when plain text needs no choice. */
    record Views(View first, View second) {}

    static Views views(Object value) {
        if (value instanceof byte[] bytes) return isImage(bytes) ? new Views(View.IMAGE, View.HEX) : new Views(View.HEX, View.TEXT);
        if (value instanceof TruncatedValue cut && cut.binary()) return new Views(View.HEX, View.TEXT);
        return isStructured(value) ? new Views(View.JSON, View.TEXT) : null;
    }

    /** The format named by a value's leading bytes, or null when none is known. */
    static String binaryFormat(byte[] bytes) {
        if (starts(bytes, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) return "PNG";
        if (starts(bytes, 0xFF, 0xD8, 0xFF)) return "JPEG";
        if (starts(bytes, 'G', 'I', 'F', '8')) return "GIF";
        if (starts(bytes, 'B', 'M') && bytes.length > 26) return "BMP";
        if (starts(bytes, 'R', 'I', 'F', 'F') && bytes.length > 12 && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') return "WebP";
        if (starts(bytes, '%', 'P', 'D', 'F', '-')) return "PDF";
        if (starts(bytes, 0x1F, 0x8B)) return "gzip";
        if (starts(bytes, 'P', 'K', 0x03, 0x04)) return "ZIP";
        return null;
    }

    /** Formats the JDK decodes without extra readers. */
    static boolean isImage(byte[] bytes) {
        String format = binaryFormat(bytes);
        return "PNG".equals(format) || "JPEG".equals(format) || "GIF".equals(format) || "BMP".equals(format);
    }

    private static boolean starts(byte[] bytes, int... prefix) {
        if (bytes.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if ((bytes[i] & 0xFF) != prefix[i]) return false;
        return true;
    }

    static String size(long bytes) {
        if (bytes < 1024) return String.format(java.util.Locale.ROOT, "%,d %s", bytes, bytes == 1 ? "byte" : "bytes");
        if (bytes < 1024 * 1024) return String.format(java.util.Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    /** At most this many bytes are dumped as hex; Save to File writes all of them. */
    static final int HEX_DUMP_LIMIT = 64 * 1024;

    /**
     * An xxd-style dump: offset, {@code perRow} bytes as hex in pairs, then the bytes as printable ASCII with a middle
     * dot for the rest. Stops after {@link #HEX_DUMP_LIMIT} bytes with a line that says how many were left out.
     */
    static String hexDump(byte[] bytes, int perRow) {
        int shown = Math.min(bytes.length, HEX_DUMP_LIMIT);
        int digits = Math.max(4, Integer.toHexString(Math.max(0, shown - 1)).length());
        StringBuilder out = new StringBuilder(shown * 4);
        for (int start = 0; start < shown; start += perRow) {
            if (start > 0) out.append('\n');
            String offset = Integer.toHexString(start).toUpperCase(java.util.Locale.ROOT);
            out.append("0".repeat(digits - offset.length())).append(offset).append(' ');
            StringBuilder text = new StringBuilder(perRow);
            for (int i = 0; i < perRow; i++) {
                if (start + i < shown) {
                    int b = bytes[start + i] & 0xFF;
                    out.append(HEX.toHexDigits((byte) b));
                    text.append(b >= 0x20 && b < 0x7F ? (char) b : '\u00B7');
                } else out.append("  ");
                if (i % 2 == 1) out.append(' ');
            }
            out.append(text);
        }
        if (shown < bytes.length) out.append("\n\u2026 ").append(String.format(java.util.Locale.ROOT, "%,d", bytes.length - shown)).append(" more bytes");
        return out.toString();
    }

    /** Bytes read as UTF-8, with control characters other than line breaks and tabs shown as a middle dot. */
    static String binaryText(byte[] bytes) {
        String text = new String(bytes, 0, Math.min(bytes.length, HEX_DUMP_LIMIT), java.nio.charset.StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            out.append(c < 0x20 && c != '\n' && c != '\t' || c == 0x7F ? '\u00B7' : c);
        }
        return out.toString();
    }

    /** Where a JSON document stops parsing: offset, 1-based line and column, and what was expected there. */
    record JsonProblem(int offset, int line, int column, String message) {
        String describe() { return "Not valid JSON · line " + line + ", column " + column + ": " + message; }
    }

    /** The first problem in a JSON document, or null when it parses. Texts past 1,000,000 characters are not checked. */
    static JsonProblem jsonProblem(String text) {
        if (text == null || text.length() > 1_000_000) return null;
        JsonFormatter formatter = new JsonFormatter(text);
        try {
            formatter.value(0); formatter.space();
            if (formatter.done()) return null;
            formatter.fail("unexpected text after the JSON value");
        } catch (JsonFormatter.Failure failure) {
            int offset = Math.min(failure.offset, text.length()), line = 1, lineStart = 0;
            for (int i = 0; i < offset; i++) if (text.charAt(i) == '\n') { line++; lineStart = i + 1; }
            return new JsonProblem(offset, line, offset - lineStart + 1, failure.getMessage());
        }
        return null;
    }

    /** A valid JSON document with the whitespace between tokens removed; anything else is returned as it is. */
    static String compact(String text) {
        if (jsonProblem(text) != null) return text;
        StringBuilder out = new StringBuilder(text.length());
        boolean string = false, escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (string) {
                out.append(c);
                if (escaped) escaped = false; else if (c == '\\') escaped = true; else if (c == '"') string = false;
            } else if (c == '"') { string = true; out.append(c); }
            else if (!Character.isWhitespace(c)) out.append(c);
        }
        return out.toString();
    }

    private static final class JsonFormatter {
        private final String input;
        private int index;
        private JsonFormatter(String input) { this.input = input; }
        /** A parse failure at {@link #offset}; an IllegalArgumentException, so callers that only ask "is it JSON" stay unchanged. */
        private static final class Failure extends IllegalArgumentException {
            final int offset;
            Failure(String message, int offset) { super(message); this.offset = offset; }
            @Override public synchronized Throwable fillInStackTrace() { return this; }
        }
        private void fail(String message) { throw new Failure(message, index); }
        private boolean done() { return index == input.length(); }
        private void space() { while (index < input.length() && Character.isWhitespace(input.charAt(index))) index++; }
        private String value(int depth) {
            if (depth > 128) fail("nested more than 128 levels deep");
            space();
            if (index >= input.length()) fail("expected a value");
            char c = input.charAt(index);
            if (c == '{') return object(depth);
            if (c == '[') return array(depth);
            if (c == '"') return string();
            int start = index;
            while (index < input.length() && ",]} \t\r\n".indexOf(input.charAt(index)) < 0) index++;
            String literal = input.substring(start, index);
            if (!(literal.equals("true") || literal.equals("false") || literal.equals("null") || literal.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?"))) {
                index = start;
                fail(literal.isEmpty() ? "expected a value" : "expected a value, not " + (literal.length() > 20 ? literal.substring(0, 20) + "…" : literal));
            }
            return literal;
        }
        private String object(int depth) {
            index++; space(); if (take('}')) return "{}";
            StringBuilder out = new StringBuilder("{"); int count = 0;
            while (true) {
                space(); if (peek() != '"') fail("expected a quoted key");
                String key = string(); space(); require(':', "expected : after the key");
                String item = value(depth + 1);
                if (count++ > 0) out.append(',');
                out.append('\n').append("  ".repeat(depth + 1)).append(key).append(": ").append(item);
                space(); if (take('}')) break; require(',', "expected , or }");
            }
            return out.append('\n').append("  ".repeat(depth)).append('}').toString();
        }
        private String array(int depth) {
            index++; space(); if (take(']')) return "[]";
            StringBuilder out = new StringBuilder("["); int count = 0;
            while (true) {
                String item = value(depth + 1);
                if (count++ > 0) out.append(',');
                out.append('\n').append("  ".repeat(depth + 1)).append(item);
                space(); if (take(']')) break; require(',', "expected , or ]");
            }
            return out.append('\n').append("  ".repeat(depth)).append(']').toString();
        }
        private String string() {
            int start = index++; boolean escaped = false;
            while (index < input.length()) {
                char c = input.charAt(index++);
                if (escaped) {
                    if (c == 'u') {
                        if (index + 4 > input.length()) fail("unfinished \\u escape");
                        for (int n = 0; n < 4; n++) if (Character.digit(input.charAt(index + n), 16) < 0) fail("unfinished \\u escape");
                        index += 4;
                    } else if ("\"\\/bfnrt".indexOf(c) < 0) { index--; fail("unknown escape \\" + c); }
                    escaped = false;
                }
                else if (c == '\\') escaped = true;
                else if (c == '"') return input.substring(start, index);
                else if (c < 0x20) { index--; fail(c == '\n' ? "line break inside a string" : "control character inside a string"); }
            }
            index = start;
            fail("string is never closed");
            return null;
        }
        private char peek() { return index < input.length() ? input.charAt(index) : '\0'; }
        private boolean take(char c) { if (peek() == c) { index++; return true; } return false; }
        private void require(char c, String message) { if (!take(c)) fail(message); }
    }
}
