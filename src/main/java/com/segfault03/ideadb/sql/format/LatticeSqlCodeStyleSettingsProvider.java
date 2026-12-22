package com.segfault03.ideadb.sql.format;

import com.intellij.application.options.CodeStyleAbstractConfigurable;
import com.intellij.application.options.CodeStyleAbstractPanel;
import com.intellij.lang.Language;
import com.intellij.psi.codeStyle.CodeStyleConfigurable;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import com.intellij.psi.codeStyle.CustomCodeStyleSettings;
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider;
import com.segfault03.ideadb.sql.lang.LatticeSqlLanguage;
import org.jetbrains.annotations.NotNull;

/** Settings | Editor | Code Style | Lattice SQL. */
public final class LatticeSqlCodeStyleSettingsProvider extends LanguageCodeStyleSettingsProvider {
    static final String NAME = "Lattice SQL";
    static final String SAMPLE = """
            select o.id,o.placed_at,c.name,c.email,sum(i.price) as total from orders o
            join customers c on c.id=o.customer_id join order_items i on i.order_id=o.id
            where o.status='open' and c.country in ('DE','AT')
            group by o.id,o.placed_at,c.name,c.email order by total desc;

            update orders set status='shipped' where id=5012;
            """;

    @Override public @NotNull Language getLanguage() { return LatticeSqlLanguage.INSTANCE; }
    @Override public @NotNull String getLanguageName() { return NAME; }
    @Override public String getConfigurableDisplayName() { return NAME; }
    @Override public String getCodeSample(@NotNull SettingsType settingsType) { return SAMPLE; }
    @Override public CustomCodeStyleSettings createCustomSettings(@NotNull CodeStyleSettings settings) { return new LatticeSqlCodeStyleSettings(settings); }

    @Override protected void customizeDefaults(@NotNull CommonCodeStyleSettings common, @NotNull CommonCodeStyleSettings.IndentOptions indent) {
        common.RIGHT_MARGIN = 80;
    }

    @Override public @NotNull CodeStyleConfigurable createConfigurable(@NotNull CodeStyleSettings base, @NotNull CodeStyleSettings model) {
        return new CodeStyleAbstractConfigurable(base, model, NAME) {
            @Override protected @NotNull CodeStyleAbstractPanel createPanel(@NotNull CodeStyleSettings settings) {
                return new LatticeSqlCodeStylePanel(getCurrentSettings(), settings);
            }
        };
    }
}
