package com.segfault03.ideadb.sql.format;

import com.intellij.application.options.CodeStyleAbstractPanel;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.lang.LatticeSqlFileType;
import com.segfault03.ideadb.sql.lang.LatticeSqlLanguage;
import com.segfault03.ideadb.sql.lang.LatticeSqlSyntaxHighlighter;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;

/** The options at the left and the sample, formatted with them, at the right. */
final class LatticeSqlCodeStylePanel extends CodeStyleAbstractPanel {
    private final ComboBox<SqlFormatOptions.KeywordCase> keywords = new ComboBox<>(SqlFormatOptions.KeywordCase.values());
    private final JBIntSpinner indent = new JBIntSpinner(4, 1, 16);
    private final JBIntSpinner width = new JBIntSpinner(80, 40, 500);
    private final JBCheckBox keepLineBreaks = new JBCheckBox("Keep line breaks");
    private final JBCheckBox keepOneLine = new JBCheckBox("Keep one-line statements that fit");
    private final JPanel panel = new JPanel(new BorderLayout(JBUI.scale(20), 0));

    LatticeSqlCodeStylePanel(CodeStyleSettings current, CodeStyleSettings settings) {
        super(LatticeSqlLanguage.INSTANCE, current, settings);
        JBLabel scope = new JBLabel("Applies to .sql files, the console and SQL strings", UIUtil.ComponentStyle.SMALL, UIUtil.FontColor.BRIGHTER);
        JPanel form = FormBuilder.createFormBuilder()
                .addLabeledComponent("Keyword case:", keywords)
                .addLabeledComponent("Indent:", indent)
                .addLabeledComponent("Line width:", width)
                .addComponent(keepLineBreaks)
                .addComponent(keepOneLine)
                .addComponent(scope, JBUI.scale(8))
                .getPanel();
        JPanel left = new JPanel(new BorderLayout());
        left.add(form, BorderLayout.NORTH);
        JPanel preview = new JPanel();
        installPreviewPanel(preview);
        panel.setBorder(JBUI.Borders.empty(10));
        panel.add(left, BorderLayout.WEST);
        panel.add(preview);

        keywords.addActionListener(event -> somethingChanged());
        indent.addChangeListener(event -> somethingChanged());
        width.addChangeListener(event -> somethingChanged());
        keepLineBreaks.addItemListener(event -> { enableOptions(); somethingChanged(); });
        keepOneLine.addItemListener(event -> somethingChanged());
    }

    /** Neither option moves a line break, so neither does anything while they are kept. */
    private void enableOptions() {
        width.setEnabled(!keepLineBreaks.isSelected());
        keepOneLine.setEnabled(!keepLineBreaks.isSelected());
    }

    private static CommonCodeStyleSettings common(CodeStyleSettings settings) { return settings.getCommonSettings(LatticeSqlLanguage.INSTANCE); }

    private static CommonCodeStyleSettings.IndentOptions indentOptions(CodeStyleSettings settings) {
        CommonCodeStyleSettings.IndentOptions options = common(settings).getIndentOptions();
        return options != null ? options : common(settings).initIndentOptions();
    }

    @Override public void apply(@NotNull CodeStyleSettings settings) {
        LatticeSqlCodeStyleSettings sql = settings.getCustomSettings(LatticeSqlCodeStyleSettings.class);
        sql.KEYWORD_CASE = keywords.getItem();
        sql.KEEP_SQL_LINE_BREAKS = keepLineBreaks.isSelected();
        sql.KEEP_ONE_LINE_STATEMENTS = keepOneLine.isSelected();
        if (indentOptions(settings).INDENT_SIZE != indent.getNumber()) {
            // the Tab key follows the indent of the formatter
            indentOptions(settings).INDENT_SIZE = indentOptions(settings).TAB_SIZE = indent.getNumber();
        }
        if (settings.getRightMargin(LatticeSqlLanguage.INSTANCE) != width.getNumber()) settings.setRightMargin(LatticeSqlLanguage.INSTANCE, width.getNumber());
    }

    @Override public boolean isModified(CodeStyleSettings settings) {
        LatticeSqlCodeStyleSettings sql = settings.getCustomSettings(LatticeSqlCodeStyleSettings.class);
        return sql.KEYWORD_CASE != keywords.getItem() || sql.KEEP_SQL_LINE_BREAKS != keepLineBreaks.isSelected()
                || sql.KEEP_ONE_LINE_STATEMENTS != keepOneLine.isSelected() || indentOptions(settings).INDENT_SIZE != indent.getNumber()
                || settings.getRightMargin(LatticeSqlLanguage.INSTANCE) != width.getNumber();
    }

    @Override protected void resetImpl(@NotNull CodeStyleSettings settings) {
        LatticeSqlCodeStyleSettings sql = settings.getCustomSettings(LatticeSqlCodeStyleSettings.class);
        keywords.setItem(sql.KEYWORD_CASE);
        keepLineBreaks.setSelected(sql.KEEP_SQL_LINE_BREAKS);
        keepOneLine.setSelected(sql.KEEP_ONE_LINE_STATEMENTS);
        indent.setNumber(indentOptions(settings).INDENT_SIZE);
        width.setNumber(settings.getRightMargin(LatticeSqlLanguage.INSTANCE));
        enableOptions();
    }

    @Override public @NotNull JComponent getPanel() { return panel; }
    @Override protected int getRightMargin() { return width.getNumber(); }
    @Override protected @NotNull FileType getFileType() { return LatticeSqlFileType.INSTANCE; }
    @Override protected @NotNull String getPreviewText() { return LatticeSqlCodeStyleSettingsProvider.SAMPLE; }
    /** The preview shows the text of the returned file, which a formatting service never writes to. */
    @Override protected @NotNull PsiFile doReformat(Project project, @NotNull PsiFile file) {
        String text = file.getText();
        SqlFormatOptions options = LatticeSqlCodeStyleSettings.options(file);
        return createFileFromText(project, SqlFormatter.apply(text, SqlFormatter.format(text, SqlDialects.POSTGRESQL, options).edits()));
    }
    @Override protected EditorHighlighter createHighlighter(@NotNull EditorColorsScheme scheme) {
        return new LexerEditorHighlighter(new LatticeSqlSyntaxHighlighter(SqlDialects.POSTGRESQL, true), scheme);
    }
}
