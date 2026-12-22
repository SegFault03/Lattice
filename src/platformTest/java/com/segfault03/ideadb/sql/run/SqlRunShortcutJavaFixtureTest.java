package com.segfault03.ideadb.sql.run;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionPromoter;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.keymap.KeymapManager;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.ui.EditorTextField;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;
import com.segfault03.ideadb.sql.view.EmbeddedSqlInput;

import javax.swing.KeyStroke;
import java.util.ArrayList;
import java.util.List;

/** Which action a run shortcut reaches, chosen as the IDE does: each promoter moves its actions to the front, then the first enabled one runs. */
public class SqlRunShortcutJavaFixtureTest extends H2SqlFixtureTestCase {
    private static final String RUN = "com.segfault03.lattice.sql.run.";

    @Override protected String[] schemaStatements() { return new String[0]; }

    private String reached(String keys, Editor editor, PsiFile file) {
        ActionManager actions = ActionManager.getInstance();
        List<AnAction> candidates = new ArrayList<>();
        for (String id : KeymapManager.getInstance().getKeymap("$default").getActionIdList(new KeyboardShortcut(KeyStroke.getKeyStroke(keys), null))) {
            if (actions.getAction(id) != null) candidates.add(actions.getAction(id));
        }
        DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, getProject())
                .add(CommonDataKeys.EDITOR, editor).add(CommonDataKeys.PSI_FILE, file).build();
        List<AnAction> ordered = new ArrayList<>(candidates);
        for (ActionPromoter promoter : ActionPromoter.EP_NAME.getExtensionList()) {
            List<AnAction> promoted = promoter.promote(List.copyOf(ordered), context);
            if (promoted == null) continue;
            ordered.removeAll(promoted);
            ordered.addAll(0, promoted);
        }
        return ReadAction.compute(() -> {
            for (AnAction action : ordered) {
                AnActionEvent event = AnActionEvent.createEvent(action, context, null, ActionPlaces.KEYBOARD_SHORTCUT, ActionUiKind.NONE, null);
                action.update(event);
                if (event.getPresentation().isEnabled()) return actions.getId(action);
            }
            return null;
        });
    }

    private String reached(String keys, String fileName, String text) {
        myFixture.configureByText(fileName, text);
        return reached(keys, myFixture.getEditor(), myFixture.getFile());
    }

    public void testTheShortcutsReachTheRunActionsInAFileAndInAString() {
        for (String[] source : new String[][] {{"q.sql", "select <caret>1"}, {"A.java", "class A { String q = \"select * from <caret>t where id = 1\"; }"}}) {
            assertEquals(RUN + "run", reached("control ENTER", source[0], source[1]));
            assertEquals(RUN + "rollback", reached("control alt shift ENTER", source[0], source[1]));
            assertEquals(RUN + "explain", reached("control alt shift X", source[0], source[1]));
            assertEquals(RUN + "sendToConsole", reached("control alt shift G", source[0], source[1]));
        }
    }

    public void testReformatCodeFormatsTheStringAtTheCaretAndTheFileElsewhere() {
        assertEquals("com.segfault03.lattice.sql.format", reached("control alt L", "A.java", "class A { String q = \"select * from <caret>t where id = 1\"; }"));
        assertEquals("ReformatCode", reached("control alt L", "A.java", "class A { int <caret>x; String q = \"select * from t where id = 1\"; }"));
        assertEquals("ReformatCode", reached("control alt L", "A.java", "class A { <selection>int x; String q = \"select * from <caret></selection>t where id = 1\"; }"));
        assertEquals("ReformatCode", reached("control alt L", "q.sql", "select <caret>1"));
    }

    public void testCtrlEnterStillSplitsTheLineOutsideSql() {
        assertEquals("EditorSplitLine", reached("control ENTER", "A.java", "class A { int <caret>x; String q = \"select * from t where id = 1\"; }"));
        assertEquals("EditorSplitLine", reached("control ENTER", "A.java", "class A { String q = \"Select an item fr<caret>om the list\"; }"));
    }

    public void testCtrlEnterStillSplitsTheLineWithoutAConnection() {
        connections.removeConnection(h2.getId());
        connections.addConnection(new ConnectionConfig(DatabaseType.H2, "a"));
        connections.addConnection(new ConnectionConfig(DatabaseType.H2, "b"));
        assertEquals("EditorSplitLine", reached("control ENTER", "q.sql", "select <caret>1"));
    }

    public void testTheConsoleKeepsItsOwnCtrlEnter() {
        var input = EmbeddedSqlInput.create(getProject(), h2, null, "", true, "select 1", "test console");
        try {
            Editor editor = ((EditorTextField) input.component()).getEditor(true);
            assertNotNull(editor);
            PsiFile file = PsiDocumentManager.getInstance(getProject()).getPsiFile(editor.getDocument());
            assertNotNull(file);
            assertEquals("EditorSplitLine", reached("control ENTER", editor, file));
        } finally {
            input.dispose();
        }
    }
}
