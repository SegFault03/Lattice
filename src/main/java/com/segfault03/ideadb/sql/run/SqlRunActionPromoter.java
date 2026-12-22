package com.segfault03.ideadb.sql.run;

import com.intellij.openapi.actionSystem.ActionPromoter;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Puts the run actions ahead of the IDE's own on a shared shortcut (Split Line has Ctrl+Enter too). The IDE performs the
 * first enabled action, and these are only enabled on Lattice SQL with a connection, so the shortcut keeps its usual
 * meaning everywhere else.
 */
public final class SqlRunActionPromoter implements ActionPromoter {
    /** Marks the actions to promote. */
    interface Promoted {}

    @Override public @NotNull List<AnAction> promote(@NotNull List<? extends AnAction> actions, @NotNull DataContext context) {
        if (context.getData(CommonDataKeys.EDITOR) == null) return List.of();
        return List.copyOf(actions.stream().filter(Promoted.class::isInstance).toList());
    }
}
