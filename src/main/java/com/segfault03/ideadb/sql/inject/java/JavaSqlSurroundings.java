package com.segfault03.ideadb.sql.inject.java;

import com.intellij.openapi.project.DumbService;
import com.intellij.psi.*;
import com.intellij.psi.util.PsiTreeUtil;
import com.segfault03.ideadb.sql.inject.SqlInjectionRules;
import com.segfault03.ideadb.sql.inject.SqlInjectionRules.Surroundings;
import com.segfault03.ideadb.sql.inject.SqlMarkers;
import com.segfault03.ideadb.sql.inject.SqlStatementComments;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** What surrounds a Java string expression: marker comments, {@code @Language}, the call it is passed to, native query annotations. */
final class JavaSqlSurroundings {
    /** Calls on a string that keep it the same SQL. */
    private static final Set<String> STRING_PASSTHROUGH = Set.of("trim", "strip", "stripIndent", "stripLeading", "stripTrailing", "intern", "toString");

    private JavaSqlSurroundings() {}

    /** Everything, including what needs resolving. */
    static @NotNull Surroundings of(@NotNull PsiExpression top) {
        Surroundings cheap = cheap(top, true);
        boolean annotated = cheap.annotatedSql() || resolvedAnnotation(top);
        return new Surroundings(cheap.mark(), annotated, cheap.callee(), cheap.nativeQuery(), variableCallees(top));
    }

    /** Whether the string is SQL, asking for what needs resolving only when nothing cheaper has decided. */
    static boolean shouldInject(@NotNull PsiExpression top, @NotNull String text, @NotNull SqlInjectionRules.Tiers tiers) {
        Surroundings cheap = cheap(top, tiers.explicit());
        return SqlInjectionRules.shouldInject(cheap, () -> resolvedAnnotation(top), text, tiers)
                || SqlInjectionRules.shouldInjectThroughVariable(cheap, () -> variableCallees(top), text, tiers);
    }

    /** The marker comment, the written name of the call and the annotations found by looking at the syntax alone. */
    private static @NotNull Surroundings cheap(@NotNull PsiExpression top, boolean annotations) {
        SqlMarkers.Mark mark = SqlStatementComments.markAbove(statementOf(top));
        boolean annotated = false;
        String callee = null;
        boolean nativeQuery = false;
        PsiElement parent = top.getParent();
        PsiExpression value = valueOf(top);
        if (value.getParent() instanceof PsiExpressionList list && list.getParent() instanceof PsiMethodCallExpression call) {
            if (list.getExpressions()[0] == value) callee = call.getMethodExpression().getReferenceName();
        } else if (parent instanceof PsiNameValuePair pair) {
            nativeQuery = isNativeQueryAttribute(pair);
        } else if (parent instanceof PsiVariable variable) {
            annotated = annotations && isSqlAnnotated(variable);
        } else if (parent instanceof PsiReturnStatement) {
            PsiMethod method = annotations ? PsiTreeUtil.getParentOfType(parent, PsiMethod.class, true, PsiLambdaExpression.class, PsiClass.class) : null;
            annotated = method != null && isSqlAnnotated(method);
        }
        return new Surroundings(mark, annotated, callee, nativeQuery);
    }

    /**
     * The expression that stands for the string where it is used: the string itself, or what wraps it without changing
     * it into something else (parentheses, a concatenation, a branch of {@code ?:}, {@code trim()} and the like).
     */
    private static @NotNull PsiExpression valueOf(@NotNull PsiExpression expression) {
        PsiExpression current = expression;
        while (true) {
            PsiElement parent = current.getParent();
            if (parent instanceof PsiParenthesizedExpression || JavaSqlInjector.isConcatenation(parent)) {
                current = (PsiExpression) parent;
            } else if (parent instanceof PsiConditionalExpression conditional && conditional.getCondition() != current) {
                current = conditional;
            } else if (parent instanceof PsiReferenceExpression reference && reference.getQualifierExpression() == current
                    && reference.getParent() instanceof PsiMethodCallExpression call && STRING_PASSTHROUGH.contains(reference.getReferenceName())) {
                current = call;
            } else {
                return current;
            }
        }
    }

    /**
     * The names of the methods that take, as their first argument, the variable or constant the string is stored in.
     * Read from the syntax alone. A variable that is also built up with {@code +=} holds only part of a statement in
     * any one literal, so it is left to what the text itself says.
     */
    private static @NotNull List<String> variableCallees(@NotNull PsiExpression top) {
        PsiExpression value = valueOf(top);
        String name = null;
        PsiElement scope = null;
        PsiElement parent = value.getParent();
        PsiVariable variable = null;
        if (parent instanceof PsiVariable declared && declared.getInitializer() == value) {
            variable = declared;
            name = declared.getName();
        } else if (parent instanceof PsiAssignmentExpression assignment && assignment.getRExpression() == value
                && assignment.getOperationTokenType() == JavaTokenType.EQ
                && assignment.getLExpression() instanceof PsiReferenceExpression target) {
            name = target.getReferenceName();
        }
        if (name == null) return List.of();
        if (variable == null) variable = declarationOf(value, name);
        if (variable instanceof PsiLocalVariable local) {
            scope = PsiTreeUtil.getParentOfType(local, PsiCodeBlock.class);
        } else if (variable instanceof PsiField field) {
            scope = field.getContainingClass();
        }
        if (scope == null) return List.of();

        String variableName = name;
        List<String> callees = new ArrayList<>();
        boolean[] appended = {false};
        scope.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override public void visitAssignmentExpression(@NotNull PsiAssignmentExpression assignment) {
                super.visitAssignmentExpression(assignment);
                if (assignment.getOperationTokenType() == JavaTokenType.PLUSEQ && names(assignment.getLExpression(), variableName)) appended[0] = true;
            }

            @Override public void visitMethodCallExpression(@NotNull PsiMethodCallExpression call) {
                super.visitMethodCallExpression(call);
                PsiExpression[] arguments = call.getArgumentList().getExpressions();
                String callee = call.getMethodExpression().getReferenceName();
                if (arguments.length > 0 && callee != null && uses(arguments[0], variableName)) callees.add(callee);
            }
        });
        return appended[0] ? List.of() : callees;
    }

    /** The local or field that a plain name at {@code place} refers to, found by walking outwards, without the indexes. */
    private static PsiVariable declarationOf(@NotNull PsiElement place, @NotNull String name) {
        for (PsiElement scope = place.getParent(); scope != null && !(scope instanceof PsiFile); scope = scope.getParent()) {
            if (scope instanceof PsiCodeBlock block) {
                for (PsiStatement statement : block.getStatements()) {
                    if (!(statement instanceof PsiDeclarationStatement declaration)) continue;
                    for (PsiElement element : declaration.getDeclaredElements()) {
                        if (element instanceof PsiLocalVariable local && name.equals(local.getName())) return local;
                    }
                }
            } else if (scope instanceof PsiClass type) {
                for (PsiField field : type.getFields()) {
                    if (name.equals(field.getName())) return field;
                }
            }
        }
        return null;
    }

    private static boolean names(@NotNull PsiExpression expression, @NotNull String name) {
        return expression instanceof PsiReferenceExpression reference && name.equals(reference.getReferenceName());
    }

    private static boolean uses(PsiExpression expression, @NotNull String name) {
        if (expression == null) return false;
        if (names(expression, name)) return true;
        if (expression instanceof PsiParenthesizedExpression parenthesized) return uses(parenthesized.getExpression(), name);
        if (expression instanceof PsiConditionalExpression conditional) {
            return uses(conditional.getThenExpression(), name) || uses(conditional.getElseExpression(), name);
        }
        if (JavaSqlInjector.isConcatenation(expression)) {
            return Arrays.stream(((PsiPolyadicExpression) expression).getOperands()).anyMatch(operand -> uses(operand, name));
        }
        return expression instanceof PsiMethodCallExpression call && STRING_PASSTHROUGH.contains(call.getMethodExpression().getReferenceName())
                && uses(call.getMethodExpression().getQualifierExpression(), name);
    }

    /** Whether the parameter the string is passed to, or the variable it is assigned to, is annotated; both need resolving. */
    private static boolean resolvedAnnotation(@NotNull PsiExpression top) {
        PsiElement parent = top.getParent();
        if (parent instanceof PsiExpressionList list && list.getParent() instanceof PsiMethodCallExpression call) {
            return parameterIsSql(call, Arrays.asList(list.getExpressions()).indexOf(top));
        }
        return parent instanceof PsiAssignmentExpression assignment && assignment.getRExpression() == top
                && assignment.getLExpression() instanceof PsiReferenceExpression target && !DumbService.isDumb(target.getProject())
                && target.resolve() instanceof PsiVariable variable && isSqlAnnotated(variable);
    }

    /** The statement, declaration or member the expression belongs to: the thing a marker comment sits above. */
    static @NotNull PsiElement statementOf(@NotNull PsiElement expression) {
        return SqlStatementComments.statementOf(expression, parent -> parent instanceof PsiCodeBlock || parent instanceof PsiClass || parent instanceof PsiFile);
    }

    private static boolean parameterIsSql(PsiMethodCallExpression call, int index) {
        // Resolving a call needs the indexes, which are not there while the project is indexing: go by the written name only.
        if (index < 0 || DumbService.isDumb(call.getProject())) return false;
        PsiMethod method = call.resolveMethod();
        if (method == null) return false;
        PsiParameter[] parameters = method.getParameterList().getParameters();
        if (parameters.length == 0) return false;
        PsiParameter parameter = parameters[Math.min(index, parameters.length - 1)];
        return isSqlAnnotated(parameter);
    }

    private static boolean isSqlAnnotated(@NotNull PsiModifierListOwner owner) {
        PsiModifierList modifiers = owner.getModifierList();
        if (modifiers == null) return false;
        for (PsiAnnotation annotation : modifiers.getAnnotations()) {
            if (isLanguageSql(annotation)) return true;
        }
        return false;
    }

    private static boolean isLanguageSql(PsiAnnotation annotation) {
        PsiJavaCodeReferenceElement name = annotation.getNameReferenceElement();
        if (name == null || !SqlMarkers.LANGUAGE_ANNOTATION.equals(name.getReferenceName())) return false;
        PsiAnnotationMemberValue value = annotation.findAttributeValue("value");
        return value instanceof PsiLiteralExpression literal && literal.getValue() instanceof String text && SqlMarkers.isSqlLanguage(text);
    }

    /** {@code @Query(value = "...", nativeQuery = true)}, {@code @NativeQuery("...")} and {@code @NamedNativeQuery(query = "...")}. */
    private static boolean isNativeQueryAttribute(PsiNameValuePair pair) {
        PsiAnnotation annotation = PsiTreeUtil.getParentOfType(pair, PsiAnnotation.class);
        if (annotation == null || annotation.getNameReferenceElement() == null) return false;
        return SqlInjectionRules.isNativeQueryAttribute(annotation.getNameReferenceElement().getReferenceName(), pair.getName() == null ? "value" : pair.getName(),
                () -> annotation.findAttributeValue("nativeQuery") instanceof PsiLiteralExpression flag && Boolean.TRUE.equals(flag.getValue()));
    }
}
