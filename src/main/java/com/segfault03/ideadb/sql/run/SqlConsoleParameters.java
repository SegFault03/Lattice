package com.segfault03.ideadb.sql.run;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.view.SqlInput;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * The parameters of what the console is about to run, which can be several statements. The card shows only the statements
 * that have parameters; the values are written into the whole text. {@code :name} and {@code $n} are one value each
 * throughout the run, and every {@code ?} is its own.
 */
public final class SqlConsoleParameters {
    private static volatile BiFunction<String, Map<String, SqlParameterValue>, Map<String, SqlParameterValue>> valuesProvider;

    private final String sql;
    private final ConnectionConfig config;
    private final SqlParameters.Result parameters;
    /** The statements with parameters, and the parameters' places in that text. */
    private final String shown;
    private final SqlParameters.Result shownParameters;

    private SqlConsoleParameters(String sql, ConnectionConfig config, SqlParameters.Result parameters, String shown, SqlParameters.Result shownParameters) {
        this.sql = sql;
        this.config = config;
        this.parameters = parameters;
        this.shown = shown;
        this.shownParameters = shownParameters;
    }

    public static @NotNull SqlConsoleParameters of(@NotNull String sql, @NotNull ConnectionConfig config) {
        var profile = SqlDialects.of(config.getType());
        SqlParameters.Result found = SqlParameters.ofConsole(sql, profile);
        StringBuilder shown = new StringBuilder();
        List<SqlParameters.Occurrence> moved = new ArrayList<>();
        String error = null;
        if (!found.occurrences().isEmpty()) {
            for (SqlStatementRange range : SqlStatementRange.inSelection(sql, 0, sql.length(), profile)) {
                boolean named = false, positional = false;
                int at = -1;
                for (SqlParameters.Occurrence occurrence : found.occurrences()) {
                    if (occurrence.start() < range.start() || occurrence.end() > range.end()) continue;
                    if (at < 0) {
                        if (!shown.isEmpty()) shown.append(";\n");
                        at = shown.length();
                        shown.append(sql, range.start(), range.end());
                    }
                    moved.add(new SqlParameters.Occurrence(occurrence.key(), occurrence.start() - range.start() + at, occurrence.end() - range.start() + at));
                    if (occurrence.key().startsWith(":")) named = true; else positional = true;
                }
                // Statements may differ in style; one statement may not.
                if (named && positional) error = SqlParameters.MIXED_STYLES;
            }
        }
        return new SqlConsoleParameters(sql, config, new SqlParameters.Result(found.style(), found.occurrences(), found.keys(), error),
                shown.toString(), new SqlParameters.Result(found.style(), moved, found.keys(), error));
    }

    public boolean isEmpty() { return parameters.keys().isEmpty(); }

    /** Why the values cannot be asked for, or null. */
    public @Nullable String error() { return parameters.error(); }

    /** The whole text with the values written in exactly as entered. */
    @NotNull String render(@NotNull Map<String, SqlParameterValue> values) {
        return SqlLiteralRenderer.render(sql, parameters, values, config.getType());
    }

    /** The card with a field for each parameter, starting from {@code initial}. */
    public @NotNull SqlParameterForm form(@NotNull Map<String, SqlParameterValue> initial) {
        return new SqlParameterForm(shown, shownParameters, config.getType(), config, initial, "Run");
    }

    /**
     * Asks for the values in the card laid over {@code input} at {@code offset} and hands the SQL to run to {@code then};
     * never when the user cancels. The values last entered in this connection's console fill the fields.
     */
    public void ask(@Nullable Project project, @NotNull SqlInput input, int offset, @NotNull Consumer<String> then) {
        SqlRunState remembered = project == null ? null : SqlRunState.getInstance(project);
        String key = "console:" + config.getId();
        Map<String, SqlParameterValue> initial = remembered == null ? new LinkedHashMap<>() : remembered.values(key);
        initial.keySet().retainAll(parameters.keys());
        Consumer<Map<String, SqlParameterValue>> submit = values -> {
            if (remembered != null) remembered.remember(key, values);
            then.accept(render(values));
        };
        var provider = valuesProvider;
        if (provider != null) {
            Map<String, SqlParameterValue> values = provider.apply(shown, initial);
            if (values != null) submit.accept(values);
            return;
        }
        SqlInput.Place place = input.placeOf(offset);
        SqlParameterPopup.show(place.component(), place.visible(), place.line(), form(initial), submit);
    }

    /** Takes the place of the card; it is given the statements shown and the values filled in, and null cancels. */
    @TestOnly
    static void setValuesProviderForTests(@NotNull BiFunction<String, Map<String, SqlParameterValue>, Map<String, SqlParameterValue>> provider, @NotNull Disposable parent) {
        valuesProvider = provider;
        Disposer.register(parent, () -> valuesProvider = null);
    }
}
