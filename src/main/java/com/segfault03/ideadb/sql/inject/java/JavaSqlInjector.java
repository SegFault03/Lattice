package com.segfault03.ideadb.sql.inject.java;

import com.intellij.lang.Language;
import com.intellij.lang.injection.ConcatenationAwareInjector;
import com.intellij.lang.injection.MultiHostInjector;
import com.intellij.lang.injection.MultiHostRegistrar;
import com.intellij.openapi.project.DumbAware;
import com.intellij.psi.*;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTreeUtil;
import com.segfault03.ideadb.sql.inject.SqlInjectionAssembler.Part;
import com.segfault03.ideadb.sql.inject.SqlInjectionDecision;
import com.segfault03.ideadb.sql.settings.SqlEditorSettings;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Makes the string literals of a Java expression SQL when the user's settings and the surroundings say they are.
 * A concatenation {@code "select * from t where a = " + a + " and b = ?"} is one injection over all its literals,
 * with a placeholder where {@code a} is.
 *
 * <p>A concatenation-aware injector rather than a {@code MultiHostInjector}: the platform runs those from an injector
 * of its own that goes first, and the first to inject a string keeps it. The IDE's SQL support and other plugins
 * inject through the same point, so only the first place there gives Lattice the strings it recognizes. That injector of
 * the platform's does not run while the project is indexing, so {@link WhileIndexing} covers that time.
 */
public final class JavaSqlInjector implements ConcatenationAwareInjector, DumbAware {
    @Override
    public void getLanguagesToInject(@NotNull MultiHostRegistrar registrar, PsiElement @NotNull ... operands) {
        SqlEditorSettings settings = SqlEditorSettings.getInstance();
        if (!settings.isInjectionEffective()) return;
        PsiLiteralExpression literal = null;
        for (PsiElement operand : operands) {
            if (operand instanceof PsiLiteralExpression candidate && candidate.getValue() instanceof String && isHost(candidate)) {
                literal = candidate;
                break;
            }
        }
        if (literal == null) return;

        PsiExpression top = topOfConcatenation(literal);
        if (isDomaStatement(top)) return;
        SqlInjectionDecision.inject(registrar, top, parts -> flatten(top, parts),
                (text, tiers) -> JavaSqlSurroundings.shouldInject(top, text, tiers));
    }

    /** The same injection for one literal at a time, which the platform also asks for during indexing. */
    public static final class WhileIndexing implements MultiHostInjector, DumbAware {
        @Override
        public void getLanguagesToInject(@NotNull MultiHostRegistrar registrar, @NotNull PsiElement context) {
            new JavaSqlInjector().getLanguagesToInject(registrar, new PsiElement[] {context});
        }

        @Override
        public @NotNull List<? extends Class<? extends PsiElement>> elementsToInjectIn() {
            return List.of(PsiLiteralExpression.class);
        }
    }

    /** Doma's {@code @Sql} holds its own template language, which its plugin injects; taking the string would lose that. */
    private static boolean isDomaStatement(PsiExpression top) {
        if (!(top.getParent() instanceof PsiNameValuePair pair) || Language.findLanguageByID("DomaSql") == null) return false;
        PsiAnnotation annotation = PsiTreeUtil.getParentOfType(pair, PsiAnnotation.class);
        return annotation != null && annotation.getNameReferenceElement() != null
                && "Sql".equals(annotation.getNameReferenceElement().getReferenceName());
    }

    private static boolean isHost(PsiLiteralExpression literal) {
        return literal instanceof PsiLanguageInjectionHost host && host.isValidHost();
    }

    static boolean isConcatenation(PsiElement element) {
        return element instanceof PsiPolyadicExpression poly && poly.getOperationTokenType() == JavaTokenType.PLUS;
    }

    static PsiExpression topOfConcatenation(PsiExpression literal) {
        PsiExpression current = literal;
        while (current.getParent() instanceof PsiParenthesizedExpression || isConcatenation(current.getParent())) {
            current = (PsiExpression) current.getParent();
        }
        return current;
    }

    private static void flatten(PsiExpression expression, List<Part<PsiLanguageInjectionHost>> parts) {
        if (expression instanceof PsiParenthesizedExpression parenthesized && parenthesized.getExpression() != null) {
            flatten(parenthesized.getExpression(), parts);
        } else if (isConcatenation(expression)) {
            for (PsiExpression operand : ((PsiPolyadicExpression) expression).getOperands()) flatten(operand, parts);
        } else if (expression instanceof PsiLiteralExpression literal && literal.getValue() instanceof String value && isHost(literal)) {
            var range = ElementManipulators.getValueTextRange(literal);
            parts.add(Part.literal((PsiLanguageInjectionHost) literal, range.getStartOffset(), range.getEndOffset(), value));
        } else {
            parts.add(Part.dynamic());
        }
    }
}
