package com.segfault03.ideadb.sql.inject.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.segfault03.ideadb.sql.inject.SqlInjectionRules;
import com.segfault03.ideadb.sql.inject.SqlInjectionRules.Surroundings;
import com.segfault03.ideadb.sql.inject.SqlMarkers;
import com.segfault03.ideadb.sql.inject.SqlStatementComments;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.*;

import java.util.List;
import java.util.Objects;

/**
 * What surrounds a Kotlin string expression. Kotlin PSI cannot resolve a call without the analysis API, so a call is
 * recognized by the name written at the call site and an annotation by its short name.
 */
final class KotlinSqlSurroundings {
    private KotlinSqlSurroundings() {}

    static @NotNull Surroundings of(@NotNull KtExpression top) {
        Surroundings cheap = cheap(top, true);
        return new Surroundings(cheap.mark(), cheap.annotatedSql(), cheap.callee(), cheap.nativeQuery(), variableCallees(top));
    }

    /** Whether the string is SQL, reading the annotations only when the explicit tier can use them. */
    static boolean shouldInject(@NotNull KtExpression top, @NotNull String text, @NotNull SqlInjectionRules.Tiers tiers) {
        Surroundings cheap = cheap(top, tiers.explicit());
        return SqlInjectionRules.shouldInject(cheap, text, tiers)
                || SqlInjectionRules.shouldInjectThroughVariable(cheap, () -> variableCallees(top), text, tiers);
    }

    /** Nothing here resolves: the marker comment is read first, the annotations only when asked for. */
    private static @NotNull Surroundings cheap(@NotNull KtExpression top, boolean annotations) {
        SqlMarkers.Mark mark = SqlStatementComments.markAbove(statementOf(top));
        boolean annotated = false;
        String callee = null;
        boolean nativeQuery = false;
        PsiElement parent = valueOf(top).getParent();
        if (parent instanceof KtValueArgument argument && argument.getParent() instanceof KtValueArgumentList list) {
            List<KtValueArgument> arguments = list.getArguments();
            boolean first = !arguments.isEmpty() && arguments.get(0) == argument;
            if (list.getParent() instanceof KtCallExpression call) {
                if (first) callee = nameOf(call);
            } else if (list.getParent() instanceof KtAnnotationEntry entry) {
                nativeQuery = isNativeQuery(entry, argument);
            }
        } else if (parent instanceof KtProperty property && property.getInitializer() == top) {
            annotated = annotations && isSqlAnnotated(property);
        } else if (parent instanceof KtParameter parameter && parameter.getDefaultValue() == top) {
            annotated = annotations && isSqlAnnotated(parameter);
        } else if (parent instanceof KtNamedFunction function && function.getBodyExpression() == top) {
            annotated = annotations && isSqlAnnotated(function);
        } else if (parent instanceof KtReturnExpression) {
            KtNamedFunction function = annotations ? PsiTreeUtil.getParentOfType(parent, KtNamedFunction.class, true, KtClass.class) : null;
            annotated = function != null && isSqlAnnotated(function);
        }
        return new Surroundings(mark, annotated, callee, nativeQuery);
    }

    /** The string itself, or what wraps it without changing it into something else: parentheses, {@code +}, an {@code if} branch, {@code trimIndent()}. */
    private static @NotNull KtExpression valueOf(@NotNull KtExpression expression) {
        KtExpression current = KotlinSqlInjector.topOfConcatenation(expression);
        while (current.getParent() instanceof KtContainerNodeForControlStructureBody branch && branch.getParent() instanceof KtIfExpression choice) {
            current = KotlinSqlInjector.topOfConcatenation(choice);
        }
        return current;
    }

    /**
     * The names of the calls that take, as their first argument, the property the string is stored in. A property that
     * is also built up with {@code +=} holds only part of a statement in any one literal, so it is left to the text.
     */
    private static @NotNull List<String> variableCallees(@NotNull KtExpression top) {
        KtExpression value = valueOf(top);
        PsiElement parent = value.getParent();
        KtProperty property = null;
        if (parent instanceof KtProperty declared && declared.getInitializer() == value) {
            property = declared;
        } else if (parent instanceof KtBinaryExpression assignment && assignment.getOperationToken() == KtTokens.EQ
                && assignment.getRight() == value && assignment.getLeft() instanceof KtNameReferenceExpression target) {
            property = declarationOf(value, target.getReferencedName());
        }
        if (property == null || property.getName() == null) return List.of();
        PsiElement scope = property.isLocal() ? property.getParent()
                : PsiTreeUtil.getParentOfType(property, KtClass.class, KtFile.class);
        if (scope == null) return List.of();

        String name = property.getName();
        if (PsiTreeUtil.findChildrenOfType(scope, KtBinaryExpression.class).stream()
                .anyMatch(binary -> binary.getOperationToken() == KtTokens.PLUSEQ && binary.getLeft() != null && name.equals(binary.getLeft().getText()))) {
            return List.of();
        }
        return PsiTreeUtil.findChildrenOfType(scope, KtCallExpression.class).stream()
                .filter(call -> !call.getValueArguments().isEmpty()
                        && uses(call.getValueArguments().get(0).getArgumentExpression(), name))
                .map(KotlinSqlSurroundings::nameOf)
                .filter(Objects::nonNull)
                .toList();
    }

    /** Whether the argument's text comes from the named property: {@link #valueOf} read downwards. */
    private static boolean uses(@Nullable KtExpression argument, @NotNull String name) {
        if (argument == null) return false;
        if (argument instanceof KtNameReferenceExpression reference) return name.equals(reference.getReferencedName());
        return PsiTreeUtil.findChildrenOfType(argument, KtNameReferenceExpression.class).stream()
                .anyMatch(reference -> name.equals(reference.getReferencedName()) && valueOf(reference) == argument);
    }

    private static @Nullable KtProperty declarationOf(@NotNull PsiElement place, @NotNull String name) {
        for (PsiElement scope = place.getParent(); scope != null; scope = scope.getParent()) {
            if (scope instanceof KtBlockExpression || scope instanceof KtClassBody || scope instanceof KtFile) {
                for (PsiElement child = scope.getFirstChild(); child != null; child = child.getNextSibling()) {
                    if (child instanceof KtProperty property && name.equals(property.getName())) return property;
                }
            }
            if (scope instanceof KtFile) break;
        }
        return null;
    }

    static @NotNull PsiElement statementOf(@NotNull PsiElement expression) {
        return SqlStatementComments.statementOf(expression, parent -> parent instanceof KtBlockExpression || parent instanceof KtClassBody || parent instanceof PsiFile);
    }

    private static @Nullable String nameOf(KtCallExpression call) {
        KtExpression callee = call.getCalleeExpression();
        return callee == null ? null : callee.getText();
    }

    private static boolean isSqlAnnotated(KtAnnotated owner) {
        for (KtAnnotationEntry entry : owner.getAnnotationEntries()) {
            if (entry.getShortName() == null || !SqlMarkers.LANGUAGE_ANNOTATION.equals(entry.getShortName().asString())) continue;
            List<? extends ValueArgument> arguments = entry.getValueArguments();
            if (arguments.isEmpty() || arguments.get(0).getArgumentExpression() == null) continue;
            if (arguments.get(0).getArgumentExpression() instanceof KtStringTemplateExpression value
                    && value.getEntries().length == 1 && SqlMarkers.isSqlLanguage(value.getEntries()[0].getText())) return true;
        }
        return false;
    }

    /** {@code @Query(value = "...", nativeQuery = true)}, {@code @NativeQuery("...")} and {@code @NamedNativeQuery(query = "...")}. */
    private static boolean isNativeQuery(KtAnnotationEntry entry, KtValueArgument argument) {
        String attribute = argument.isNamed() && argument.getArgumentName() != null ? argument.getArgumentName().getAsName().asString() : "value";
        return SqlInjectionRules.isNativeQueryAttribute(entry.getShortName() == null ? null : entry.getShortName().asString(), attribute,
                () -> entry.getValueArguments().stream().anyMatch(other -> other instanceof KtValueArgument named && named.isNamed()
                        && named.getArgumentName() != null && "nativeQuery".equals(named.getArgumentName().getAsName().asString())
                        && named.getArgumentExpression() != null && "true".equals(named.getArgumentExpression().getText())));
    }
}
