package com.segfault03.ideadb.ui;

import com.intellij.ui.JBColor;
import com.segfault03.ideadb.model.QueryResult;
import com.segfault03.ideadb.sql.run.SqlStatementRange;

import java.awt.Color;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** One statement of a console run: where it was, what was sent and what came of it. EDT only. */
final class ConsoleStatement {
    enum State { WAITING, RUNNING, DONE, SKIPPED }

    static final Color FAILED_INK = new JBColor(0xAD241D, 0xF2B8B5);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    final int index;
    /** As written in the console, and its place there while the console's text is still {@code version}. */
    final String written;
    final SqlStatementRange range;
    final int version;
    /** Which one it is among statements with the same text, to find it again after an edit elsewhere. */
    final int occurrence;
    final int line;
    /** As sent, with parameter values in it. */
    final String sql;
    final String database;
    String name;
    State state = State.WAITING;
    /** Null until it has run. */
    QueryResult result;
    private LocalTime ranAt;

    ConsoleStatement(int index, String name, String written, SqlStatementRange range, int version, int occurrence, int line, String sql, String database) {
        this.index = index;
        this.name = name;
        this.written = written;
        this.range = range;
        this.version = version;
        this.occurrence = occurrence;
        this.line = line;
        this.sql = sql;
        this.database = database;
    }

    void ended(QueryResult result) {
        this.result = result;
        state = State.DONE;
        ranAt = LocalTime.now();
    }

    boolean hasRows() { return result != null && result.isResultSet(); }
    boolean failed() { return result != null && result.hasError(); }
    String time() { return ranAt.format(TIME); }
    LocalTime ranAt() { return ranAt; }

    String count() { return result.getRows().size() + (result.isTruncated() ? "+" : ""); }

    String outcome() {
        return switch (state) {
            case WAITING -> "Waiting";
            case RUNNING -> "Running…";
            case SKIPPED -> "Not run";
            case DONE -> failed() ? "Failed" : result.isCancelled() ? "Cancelled"
                    : (hasRows() ? QueryResult.formatRowCount(result.getRows().size()) + (result.isTruncated() ? ", limit reached" : "")
                    : QueryResult.formatRowCount(result.getAffectedRows()) + " affected") + " · " + result.getExecutionTimeMs() + " ms";
        };
    }

    @Override public String toString() { return name; }

    /** The SQL on one line, cut to what a label could ever show. */
    String oneLine() {
        String line = sql.substring(0, Math.min(sql.length(), 1000)).replaceAll("\\s+", " ").strip();
        return line.length() > 400 ? line.substring(0, 400) + "…" : line;
    }
}
