package com.segfault03.ideadb.sql.format;

import com.intellij.codeInsight.hint.HintManager;
import com.intellij.injected.editor.EditorWindow;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorModificationUtil;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.segfault03.ideadb.sql.ReadActions;
import com.segfault03.ideadb.sql.run.SqlPromotedAction;
import com.segfault03.ideadb.sql.run.SqlRunTarget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Formats the SQL string at the caret, on the shortcut of Reformat Code: with the caret in SQL that is what is meant.
 * Elsewhere, and with a selection that leaves the string, Reformat Code keeps the shortcut and does what it always does.
 */
public final class FormatSqlStringAction extends AnAction implements DumbAware, SqlPromotedAction {
    static final String FORMATTED = "SQL is already formatted";
    static final String LEFT_ALONE = "Lattice leaves stored routines, templates and SQL with unbalanced brackets as written";

    @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override public void update(@NotNull AnActionEvent event) { event.getPresentation().setEnabledAndVisible(target(event) != null); }

    @Override public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        Editor editor = host(event.getData(CommonDataKeys.EDITOR));
        if (project == null || editor == null || !EditorModificationUtil.checkModificationAllowed(editor)) return;
        PsiDocumentManager.getInstance(project).commitDocument(editor.getDocument());
        PsiFile injected = ReadActions.compute(() -> target(event));
        if (injected == null) return;
        SqlFormatter.Result result = ReadActions.compute(() -> SqlStringFormatter.edits(injected));
        if (result == null || result.edits().isEmpty()) {
            if (result == null || result.skipped() > 0) HintManager.getInstance().showErrorHint(editor, LEFT_ALONE);
            else HintManager.getInstance().showInformationHint(editor, FORMATTED);
            return;
        }
        WriteCommandAction.runWriteCommandAction(project, "Format SQL", null,
                () -> LatticeSqlFormattingService.write(editor.getDocument(), result.edits()));
    }

    /** The SQL of the string the caret and the whole selection are in. */
    private static @Nullable PsiFile target(AnActionEvent event) {
        Project project = event.getProject();
        Editor editor = host(event.getData(CommonDataKeys.EDITOR));
        PsiFile file = event.getData(CommonDataKeys.PSI_FILE);
        if (project == null || editor == null || file == null) return null;
        PsiFile injected = SqlRunTarget.injectedFile(project, file, editor.getCaretModel().getOffset());
        if (injected == null || !editor.getSelectionModel().hasSelection()) return injected;
        boolean inside = injected == SqlRunTarget.injectedFile(project, file, editor.getSelectionModel().getSelectionStart())
                && injected == SqlRunTarget.injectedFile(project, file, editor.getSelectionModel().getSelectionEnd());
        return inside ? injected : null;
    }

    private static @Nullable Editor host(@Nullable Editor editor) { return editor instanceof EditorWindow window ? window.getDelegate() : editor; }
}
