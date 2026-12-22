package com.segfault03.ideadb.sql.card;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.editor.markup.CustomHighlighterOrder;
import com.intellij.openapi.editor.markup.CustomHighlighterRenderer;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.util.TextRange;
import com.intellij.ui.AnimatedIcon;
import com.segfault03.ideadb.sql.ReadActions;
import com.segfault03.ideadb.sql.run.SqlStatementRange;
import com.segfault03.ideadb.sql.view.SqlInput;
import com.segfault03.ideadb.ui.ConnectionArrival;
import com.segfault03.ideadb.ui.PasteArrival;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What a console draws on its statements: a run icon in the gutter beside each, a spinner in its place while one runs,
 * a frame around the one Run takes, and the accent tint of {@link PasteArrival} on one that has just run.
 */
public final class SqlRunMarks {
    private final Editor editor;
    private final List<RangeHighlighter> icons = new ArrayList<>();
    private @Nullable RangeHighlighter frame;
    private long framedStamp;
    private @Nullable RangeHighlighter tint;
    private long tintStarted;
    private final Timer fade = new Timer(16, event -> ReadActions.compute(() -> { fade(); return null; }));

    public SqlRunMarks(@NotNull Editor editor) { this.editor = editor; }

    /** Must run on the EDT with the document at rest. */
    public void show(@NotNull SqlInput.StatementMarks marks) {
        if (editor.isDisposed()) return;
        showIcons(marks);
        showFrame(marks.framed());
    }

    private void showIcons(SqlInput.StatementMarks marks) {
        Document document = editor.getDocument();
        List<RunIcon> wanted = new ArrayList<>();
        List<Integer> offsets = new ArrayList<>();
        int previousLine = -1;
        for (SqlStatementRange statement : marks.statements()) {
            if (statement.end() > document.getTextLength()) return; // of an older text; the marks of this one follow
            int line = document.getLineNumber(statement.start());
            boolean running = statement.equals(marks.running());
            // One icon a line: more would widen the gutter. It stands for the line's first statement.
            if (line == previousLine) {
                if (running) wanted.set(wanted.size() - 1, new RunIcon(true, marks));
                continue;
            }
            previousLine = line;
            wanted.add(new RunIcon(running, marks));
            offsets.add(statement.start());
        }
        boolean same = icons.size() == wanted.size();
        for (int i = 0; same && i < icons.size(); i++)
            same = icons.get(i).isValid() && icons.get(i).getStartOffset() == offsets.get(i) && wanted.get(i).equals(icons.get(i).getGutterIconRenderer());
        if (same) return;
        icons.forEach(RangeHighlighter::dispose);
        icons.clear();
        for (int i = 0; i < wanted.size(); i++) {
            RangeHighlighter icon = editor.getMarkupModel().addRangeHighlighter(null, offsets.get(i), offsets.get(i), HighlighterLayer.LAST, HighlighterTargetArea.EXACT_RANGE);
            wanted.get(i).at = icon;
            icon.setGutterIconRenderer(wanted.get(i));
            icons.add(icon);
        }
    }

    private void showFrame(@Nullable SqlStatementRange framed) {
        long stamp = editor.getDocument().getModificationStamp();
        if (framed != null && framed.end() > editor.getDocument().getTextLength()) return;
        if (frame == null ? framed == null : framed != null && stamp == framedStamp && frame.isValid()
                && frame.getStartOffset() == framed.start() && frame.getEndOffset() == framed.end()) return;
        remove(frame);
        frame = framed == null ? null : highlight(framed, HighlighterLayer.FIRST - 1, SqlCardRenderer.IN_CONSOLE);
        framedStamp = stamp;
    }

    /** Tints the statement for a moment; a new one replaces the last. */
    public void flash(@NotNull SqlStatementRange statement) {
        if (editor.isDisposed() || statement.end() > editor.getDocument().getTextLength()) return;
        remove(tint);
        // Of two highlighters that start together, the lower layer paints later: the tint must cover the opaque frame.
        tint = highlight(statement, HighlighterLayer.FIRST - 2, new Tint());
        tintStarted = System.nanoTime();
        fade.start();
    }

    private void fade() {
        if (tint == null || editor.isDisposed() || PasteArrival.tint(tintAge()) <= 0) {
            fade.stop();
            if (!editor.isDisposed()) remove(tint);
            tint = null;
        } else repaint(tint);
    }

    private long tintAge() { return (System.nanoTime() - tintStarted) / 1_000_000; }

    public void dispose() { fade.stop(); }

    private RangeHighlighter highlight(SqlStatementRange range, int layer, CustomHighlighterRenderer renderer) {
        Document document = editor.getDocument();
        RangeHighlighter highlighter = editor.getMarkupModel().addRangeHighlighter(null, range.start(), range.end(), layer, HighlighterTargetArea.EXACT_RANGE);
        List<RangeMarker> segments = new ArrayList<>();
        for (TextRange line : SqlCardLocator.lines(document.getImmutableCharSequence(), new TextRange(range.start(), range.end())))
            segments.add(document.createRangeMarker(line));
        highlighter.putUserData(SqlCardPass.SEGMENTS, segments);
        highlighter.putUserData(SqlCardPass.HOVERED, true);
        highlighter.setCustomRenderer(renderer);
        repaint(highlighter);
        return highlighter;
    }

    private void remove(@Nullable RangeHighlighter highlighter) {
        if (highlighter == null) return;
        repaint(highlighter);
        SqlCardPass.dispose(highlighter);
    }

    /** The frame reaches past its text, which is all the editor repaints for a highlighter. */
    private void repaint(RangeHighlighter highlighter) {
        if (!highlighter.isValid()) return;
        Rectangle bounds = SqlCardRenderer.IN_CONSOLE.paintedBounds(editor, highlighter);
        bounds.grow(2, 2);
        editor.getContentComponent().repaint(bounds);
    }

    private final class Tint implements CustomHighlighterRenderer {
        @Override public @NotNull CustomHighlighterOrder getOrder() { return CustomHighlighterOrder.AFTER_BACKGROUND; }
        @Override public void paint(@NotNull Editor painted, @NotNull RangeHighlighter highlighter, @NotNull Graphics g) {
            Rectangle bounds = SqlCardRenderer.IN_CONSOLE.paintedBounds(painted, highlighter);
            float alpha = PasteArrival.tint(tintAge());
            if (bounds.isEmpty() || alpha <= 0) return;
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color accent = ConnectionArrival.ACCENT;
                g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), Math.round(255 * alpha)));
                g2.fill(new RoundRectangle2D.Float(bounds.x, bounds.y, bounds.width - 1, bounds.height - 1, SqlCardGeometry.ARC, SqlCardGeometry.ARC));
            } finally {
                g2.dispose();
            }
        }
    }

    /** Runs the statement it stands beside, wherever typing has moved it. */
    private static final class RunIcon extends GutterIconRenderer implements DumbAware {
        private final boolean running;
        private final SqlInput.StatementMarks marks;
        private RangeHighlighter at;

        private RunIcon(boolean running, SqlInput.StatementMarks marks) { this.running = running; this.marks = marks; }

        @Override public @NotNull Icon getIcon() { return running ? AnimatedIcon.Default.INSTANCE : AllIcons.RunConfigurations.TestState.Run; }
        @Override public @NotNull String getTooltipText() { return running ? "Running" : "Run statement"; }
        @Override public boolean isNavigateAction() { return !running; }
        @Override public @Nullable AnAction getClickAction() {
            if (running) return null;
            return new DumbAwareAction() {
                @Override public void actionPerformed(@NotNull AnActionEvent event) { if (at.isValid()) marks.runAt().accept(at.getStartOffset()); }
            };
        }
        @Override public boolean equals(Object other) { return other instanceof RunIcon icon && icon.running == running && icon.marks.runAt() == marks.runAt(); }
        @Override public int hashCode() { return Objects.hash(running, marks.runAt()); }
    }
}
